package main

import (
	"bytes"
	"crypto/ed25519"
	"crypto/rand"
	"crypto/rsa"
	"encoding/json"
	"encoding/pem"
	"flag"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"

	"github.com/creack/pty"
	"github.com/gliderlabs/ssh"
	xssh "golang.org/x/crypto/ssh"
)

func main() {
	addr := flag.String("addr", "0.0.0.0:2222", "listen address")
	hostKeyPath := flag.String("host-key", "", "host private key path (generated if missing)")
	authorizedKeysPath := flag.String("authorized-keys", "", "authorized_keys path (optional)")
	password := flag.String("password", "baassh-test-password", "test password")
	shell := flag.String("shell", "/bin/bash", "shell path")
	controlAddr := flag.String("control-addr", "", "optional control HTTP listen address")
	legacyKex := flag.Bool("legacy-kex", false, "offer only legacy kex")
	legacyCipher := flag.Bool("legacy-cipher", false, "offer only legacy cipher")
	legacyMac := flag.Bool("legacy-mac", false, "offer only legacy mac with aes256-ctr")
	legacyHostkey := flag.Bool("legacy-hostkey", false, "offer only ssh-rsa host key")
	flag.Parse()

	if *hostKeyPath == "" {
		log.Fatal("-host-key is required")
	}
	signer, hostKey, err := loadOrCreateHostKey(*hostKeyPath)
	if err != nil {
		log.Fatal(err)
	}
	log.Printf("host key: %s", xssh.FingerprintSHA256(hostKey))

	var authorizedKeys []xssh.PublicKey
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
			authorizedKeys = append(authorizedKeys, key)
			data = rest
		}
		log.Printf("authorized keys: %d", len(authorizedKeys))
	}

	var authAttempts atomic.Int64
	server := &ssh.Server{
		Addr:    *addr,
		Handler: handler(*shell),
		PasswordHandler: func(ctx ssh.Context, pass string) bool {
			authAttempts.Add(1)
			return pass == *password
		},
		PublicKeyHandler: func(ctx ssh.Context, key ssh.PublicKey) bool {
			authAttempts.Add(1)
			for _, allowed := range authorizedKeys {
				if bytes.Equal(key.Marshal(), allowed.Marshal()) {
					return true
				}
			}
			return false
		},
	}
	if *legacyKex || *legacyCipher || *legacyMac {
		server.ServerConfigCallback = func(ssh.Context) *xssh.ServerConfig {
			cfg := &xssh.ServerConfig{}
			if *legacyKex {
				cfg.KeyExchanges = []string{xssh.InsecureKeyExchangeDH14SHA1}
			}
			if *legacyCipher {
				cfg.Ciphers = []string{xssh.InsecureCipherAES128CBC}
			}
			if *legacyMac {
				cfg.Ciphers = []string{xssh.CipherAES256CTR}
				cfg.MACs = []string{xssh.HMACSHA1}
			}
			return cfg
		}
	}
	if *legacyHostkey {
		rsaKey, err := rsa.GenerateKey(rand.Reader, 2048)
		if err != nil {
			log.Fatal(err)
		}
		rsaSigner, err := xssh.NewSignerFromKey(rsaKey)
		if err != nil {
			log.Fatal(err)
		}
		restricted, err := xssh.NewSignerWithAlgorithms(
			rsaSigner.(xssh.AlgorithmSigner), []string{xssh.KeyAlgoRSA})
		if err != nil {
			log.Fatal(err)
		}
		server.AddHostKey(restricted)
		log.Printf("legacy host key: ssh-rsa only")
	} else {
		server.AddHostKey(signer)
	}
	if *controlAddr != "" {
		mux := http.NewServeMux()
		mux.HandleFunc("/auth-attempts", func(w http.ResponseWriter, r *http.Request) {
			w.Header().Set("Content-Type", "application/json")
			_ = json.NewEncoder(w).Encode(map[string]int64{"count": authAttempts.Load()})
		})
		mux.HandleFunc("/reset", func(w http.ResponseWriter, r *http.Request) {
			if r.Method != http.MethodPost {
				http.Error(w, "POST required", http.StatusMethodNotAllowed)
				return
			}
			authAttempts.Store(0)
			w.Header().Set("Content-Type", "application/json")
			_ = json.NewEncoder(w).Encode(map[string]int64{"count": 0})
		})
		go func() {
			log.Printf("control listening on %s", *controlAddr)
			if err := http.ListenAndServe(*controlAddr, mux); err != nil {
				log.Printf("control server stopped: %v", err)
			}
		}()
	}
	log.Printf("listening on %s", *addr)
	log.Fatal(server.ListenAndServe())
}

func loadOrCreateHostKey(path string) (xssh.Signer, xssh.PublicKey, error) {
	if data, err := os.ReadFile(path); err == nil {
		signer, err := xssh.ParsePrivateKey(data)
		if err != nil {
			return nil, nil, err
		}
		return signer, signer.PublicKey(), nil
	}
	_, privateKey, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		return nil, nil, err
	}
	block, err := xssh.MarshalPrivateKey(privateKey, "")
	if err != nil {
		return nil, nil, err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		return nil, nil, err
	}
	if err := os.WriteFile(path, pem.EncodeToMemory(block), 0o600); err != nil {
		return nil, nil, err
	}
	signer, err := xssh.NewSignerFromKey(privateKey)
	if err != nil {
		return nil, nil, err
	}
	return signer, signer.PublicKey(), nil
}

func handler(shellPath string) ssh.Handler {
	return func(sess ssh.Session) {
		ptyReq, winCh, hasPty := sess.Pty()
		cmd := exec.Command(shellPath, "-l")
		if len(sess.Command()) > 0 {
			cmd = exec.Command(shellPath, "-lc", strings.Join(sess.Command(), " "))
		}
		term := "xterm-256color"
		if hasPty && ptyReq.Term != "" {
			term = ptyReq.Term
		}
		cmd.Env = append(os.Environ(), "TERM="+term)
		ptmx, err := pty.Start(cmd)
		if err != nil {
			fmt.Fprintln(sess, "pty error:", err)
			sess.Exit(1)
			return
		}
		defer ptmx.Close()

		if hasPty {
			_ = pty.Setsize(ptmx, &pty.Winsize{Rows: 24, Cols: 80})
			go func() {
				for win := range winCh {
					_ = pty.Setsize(ptmx, &pty.Winsize{Rows: uint16(win.Height), Cols: uint16(win.Width)})
				}
			}()
		}

		go func() {
			_, _ = io.Copy(ptmx, sess)
		}()
		_, _ = io.Copy(sess, ptmx)

		done := make(chan error, 1)
		go func() { done <- cmd.Wait() }()
		select {
		case <-done:
		case <-time.After(500 * time.Millisecond):
		}
		sess.Exit(0)
	}
}
