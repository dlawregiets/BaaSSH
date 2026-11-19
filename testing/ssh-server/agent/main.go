// Minimal SSH server that exercises agent forwarding: when the client asks
// for forwarding it opens an auth-agent@openssh.com channel back to the client,
// requests identities, and reports what came back on the session channel.
package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"encoding/binary"
	"encoding/pem"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"

	xssh "golang.org/x/crypto/ssh"
)

var status atomic.Value

func init() {
	status.Store("waiting")
}

func setStatus(value string) {
	status.Store(value)
}

func main() {
	addr := flag.String("addr", "0.0.0.0:2224", "listen address")
	httpAddr := flag.String("http-addr", "127.0.0.1:2225", "status endpoint address")
	hostKeyPath := flag.String("host-key", "/tmp/baassh-agent-hostkey", "host key path")
	authorizedKeysPath := flag.String("authorized-keys", "", "authorized_keys path")
	shellDelay := flag.Duration("shell-delay", 0, "delay before replying to the shell request")
	flag.Parse()

	go func() {
		http.HandleFunc("/status", func(w http.ResponseWriter, _ *http.Request) {
			_, _ = fmt.Fprintln(w, status.Load().(string))
		})
		_ = http.ListenAndServe(*httpAddr, nil)
	}()

	signer := loadOrCreateHostKey(*hostKeyPath)

	var allowed []xssh.PublicKey
	if *authorizedKeysPath != "" {
		data, err := os.ReadFile(*authorizedKeysPath)
		if err != nil {
			log.Fatal(err)
		}
		for len(data) > 0 {
			key, _, _, rest, err := xssh.ParseAuthorizedKey(data)
			if err != nil {
				break
			}
			allowed = append(allowed, key)
			data = rest
		}
	}

	cfg := &xssh.ServerConfig{
		PublicKeyCallback: func(_ xssh.ConnMetadata, key xssh.PublicKey) (*xssh.Permissions, error) {
			for _, candidate := range allowed {
				if bytes.Equal(candidate.Marshal(), key.Marshal()) {
					return nil, nil
				}
			}
			return nil, fmt.Errorf("key not allowed")
		},
		PasswordCallback: func(_ xssh.ConnMetadata, pass []byte) (*xssh.Permissions, error) {
			if string(pass) == "baassh-test-password" {
				return nil, nil
			}
			return nil, fmt.Errorf("bad password")
		},
	}
	cfg.AddHostKey(signer)

	listener, err := net.Listen("tcp", *addr)
	if err != nil {
		log.Fatal(err)
	}
	log.Printf("listening on %s", *addr)
	for {
		conn, err := listener.Accept()
		if err != nil {
			log.Fatal(err)
		}
		go serve(conn, cfg, *shellDelay)
	}
}

func serve(raw net.Conn, cfg *xssh.ServerConfig, shellDelay time.Duration) {
	defer raw.Close()
	conn, channels, requests, err := xssh.NewServerConn(raw, cfg)
	if err != nil {
		log.Printf("handshake: %v", err)
		return
	}
	defer conn.Close()
	go func() {
		for request := range requests {
			if request.WantReply {
				_ = request.Reply(false, nil)
			}
		}
	}()

	for newChannel := range channels {
		if newChannel.ChannelType() != "session" {
			_ = newChannel.Reject(xssh.UnknownChannelType, "session only")
			continue
		}
		channel, channelRequests, err := newChannel.Accept()
		if err != nil {
			continue
		}
		go handleSession(conn, channel, channelRequests, shellDelay)
	}
}

func handleSession(conn *xssh.ServerConn, channel xssh.Channel, requests <-chan *xssh.Request, shellDelay time.Duration) {
	go io.Copy(io.Discard, channel)
	for request := range requests {
		switch request.Type {
		case "pty-req", "shell", "exec", "window-change", "env":
			if shellDelay > 0 && (request.Type == "shell" || request.Type == "exec") {
				go func(req *xssh.Request) {
					time.Sleep(shellDelay)
					_ = req.Reply(true, nil)
					log.Printf("session started")
				}(request)
				continue
			}
			_ = request.Reply(true, nil)
			if request.Type == "shell" || request.Type == "exec" {
				log.Printf("session started")
			}
		case "auth-agent-req@openssh.com":
			_ = request.Reply(true, nil)
			log.Printf("agent forwarding requested")
			go func() {
				probeAgent(conn, channel)
				if strings.HasPrefix(status.Load().(string), "ok") {
					channel.Close()
				}
			}()
		default:
			_ = request.Reply(false, nil)
		}
	}
}

func probeAgent(conn *xssh.ServerConn, session xssh.Channel) {
	agent, agentRequests, err := conn.OpenChannel("auth-agent@openssh.com", nil)
	if err != nil {
		log.Printf("open agent channel: %v", err)
		setStatus(fmt.Sprintf("fail: open: %v", err))
		fmt.Fprintf(session, "\r\nAGENT_OPEN_FAIL=%v\r\n", err)
		return
	}
	defer agent.Close()
	go xssh.DiscardRequests(agentRequests)

	if _, err := agent.Write([]byte{0, 0, 0, 1, 11}); err != nil {
		log.Printf("write identities request: %v", err)
		setStatus(fmt.Sprintf("fail: write identities: %v", err))
		return
	}
	reply, err := readFrame(agent)
	if err != nil {
		log.Printf("read identities reply: %v", err)
		setStatus(fmt.Sprintf("fail: read identities: %v", err))
		fmt.Fprintf(session, "\r\nAGENT_READ_FAIL=%v\r\n", err)
		return
	}
	if len(reply) < 5 || reply[0] != 12 {
		log.Printf("unexpected agent reply: %x", reply)
		setStatus(fmt.Sprintf("fail: identities reply %x", reply))
		fmt.Fprintf(session, "\r\nAGENT_BAD_REPLY=%x\r\n", reply)
		return
	}
	count := binary.BigEndian.Uint32(reply[1:5])
	log.Printf("agent identities: %d", count)
	setStatus(fmt.Sprintf("identities=%d", count))
	fmt.Fprintf(session, "\r\nAGENT_IDENTITIES=%d\r\n", count)
	if count != 1 || len(reply) < 9 {
		setStatus(fmt.Sprintf("fail: identities count %d", count))
		return
	}
	blobLen := binary.BigEndian.Uint32(reply[5:9])
	if uint32(len(reply)) < 9+blobLen {
		setStatus("fail: identities blob truncated")
		return
	}
	blob := reply[9 : 9+blobLen]

	// Ask the forwarded agent to sign a known payload.
	data := []byte("baassh-agent-probe")
	request := append([]byte{13}, sshString(blob)...)
	request = append(request, sshString(data)...)
	request = binary.BigEndian.AppendUint32(request, 0)
	frame := binary.BigEndian.AppendUint32(nil, uint32(len(request)))
	if _, err := agent.Write(append(frame, request...)); err != nil {
		log.Printf("write sign request: %v", err)
		setStatus(fmt.Sprintf("fail: write sign: %v", err))
		return
	}
	reply, err = readFrame(agent)
	if err != nil {
		log.Printf("read sign reply: %v", err)
		setStatus(fmt.Sprintf("fail: read sign: %v", err))
		fmt.Fprintf(session, "\r\nAGENT_SIGN_READ_FAIL=%v\r\n", err)
		return
	}
	if len(reply) < 6 || reply[0] != 14 {
		log.Printf("unexpected sign reply: %x", reply)
		setStatus(fmt.Sprintf("fail: sign reply %x", reply))
		fmt.Fprintf(session, "\r\nAGENT_SIGN_BAD_REPLY=%x\r\n", reply)
		return
	}
	sigLen := binary.BigEndian.Uint32(reply[1:5])
	if uint32(len(reply)) < 5+sigLen {
		setStatus("fail: signature truncated")
		return
	}
	publicKey, err := xssh.ParsePublicKey(blob)
	if err != nil {
		log.Printf("parse public key: %v", err)
		setStatus(fmt.Sprintf("fail: parse public key: %v", err))
		return
	}
	signature, err := parseSignature(reply[5 : 5+sigLen])
	if err != nil {
		log.Printf("parse signature: %v", err)
		setStatus(fmt.Sprintf("fail: parse signature: %v", err))
		return
	}
	if err := publicKey.Verify(data, signature); err != nil {
		log.Printf("signature does not verify: %v", err)
		setStatus(fmt.Sprintf("fail: verify: %v", err))
		fmt.Fprintf(session, "\r\nAGENT_SIGN_BAD=%v\r\n", err)
		return
	}
	log.Printf("agent signature verified")
	setStatus("ok identities=1 sign=ok")
	fmt.Fprintf(session, "\r\nAGENT_SIGN=ok\r\n")
}

func sshString(value []byte) []byte {
	out := binary.BigEndian.AppendUint32(nil, uint32(len(value)))
	return append(out, value...)
}

// parseSignature decodes the agent signature blob: string format, string blob.
func parseSignature(value []byte) (*xssh.Signature, error) {
	format, rest, err := parseString(value)
	if err != nil {
		return nil, err
	}
	blob, _, err := parseString(rest)
	if err != nil {
		return nil, err
	}
	return &xssh.Signature{Format: string(format), Blob: blob}, nil
}

func parseString(value []byte) ([]byte, []byte, error) {
	if len(value) < 4 {
		return nil, nil, fmt.Errorf("short string")
	}
	length := binary.BigEndian.Uint32(value[:4])
	if uint32(len(value)) < 4+length {
		return nil, nil, fmt.Errorf("truncated string")
	}
	return value[4 : 4+length], value[4+length:], nil
}

func readFrame(r io.Reader) ([]byte, error) {
	var header [4]byte
	if _, err := io.ReadFull(r, header[:]); err != nil {
		return nil, err
	}
	length := binary.BigEndian.Uint32(header[:])
	if length == 0 || length > 1<<20 {
		return nil, fmt.Errorf("invalid frame length %d", length)
	}
	payload := make([]byte, length)
	if _, err := io.ReadFull(r, payload); err != nil {
		return nil, err
	}
	return payload, nil
}

func loadOrCreateHostKey(path string) xssh.Signer {
	if data, err := os.ReadFile(path); err == nil {
		signer, err := xssh.ParsePrivateKey(data)
		if err == nil {
			return signer
		}
	}
	_, privateKey, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		log.Fatal(err)
	}
	block, err := xssh.MarshalPrivateKey(privateKey, "")
	if err != nil {
		log.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		log.Fatal(err)
	}
	if err := os.WriteFile(path, pem.EncodeToMemory(block), 0o600); err != nil {
		log.Fatal(err)
	}
	signer, err := xssh.NewSignerFromKey(privateKey)
	if err != nil {
		log.Fatal(err)
	}
	return signer
}
