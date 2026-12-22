#include <jni.h>
#include <android/log.h>
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <libssh2.h>
#include <netdb.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#define LOG_TAG "BaasshSsh"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef struct {
  int fd;
  LIBSSH2_SESSION *session;
  LIBSSH2_CHANNEL *channel;
  char host_key[512];
  JavaVM *vm;
  jobject agent_callback;
  /* Agent channels whose non-blocking free returned EAGAIN; retried later
   * so agentClose never waits while the caller holds the session lock. */
  LIBSSH2_CHANNEL *pending_free[32];
  int pending_count;
} SshHandle;

static void on_auth_agent(LIBSSH2_SESSION *session, LIBSSH2_CHANNEL *channel, void **abstract) {
  (void)session;
  SshHandle *h = abstract ? (SshHandle *)*abstract : NULL;
  if (!h || !h->vm || !h->agent_callback || !channel) return;
  JNIEnv *env = NULL;
  int attached = 0;
  if ((*h->vm)->GetEnv(h->vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
    if ((*h->vm)->AttachCurrentThread(h->vm, (void **)&env, NULL) != JNI_OK) return;
    attached = 1;
  }
  jclass cls = (*env)->GetObjectClass(env, h->agent_callback);
  if (cls) {
    jmethodID mid = (*env)->GetMethodID(env, cls, "onAgentChannel", "(J)V");
    if (mid) {
      (*env)->CallVoidMethod(env, h->agent_callback, mid, (jlong)(intptr_t)channel);
    } else {
      LOGE("onAgentChannel(J)V not found; forwarded agent channel will not be served");
    }
    (*env)->DeleteLocalRef(env, cls);
  }
  if ((*env)->ExceptionCheck(env)) {
    LOGE("agent channel callback raised an exception");
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
  }
  if (attached) (*h->vm)->DetachCurrentThread(h->vm);
}


static const char *KEX_PREFS =
    "mlkem768x25519-sha256,curve25519-sha256,curve25519-sha256@libssh.org,"
    "ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,"
    "diffie-hellman-group16-sha512,diffie-hellman-group14-sha256";
static const char *HOSTKEY_PREFS =
    "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,"
    "rsa-sha2-512,rsa-sha2-256";
static const char *CRYPT_PREFS =
    "chacha20-poly1305@openssh.com,aes256-gcm@openssh.com,aes128-gcm@openssh.com,"
    "aes256-ctr,aes192-ctr,aes128-ctr";
static const char *MAC_PREFS =
    "hmac-sha2-512-etm@openssh.com,hmac-sha2-256-etm@openssh.com,"
    "hmac-sha2-512,hmac-sha2-256";

static int apply_algorithm_prefs(LIBSSH2_SESSION *session) {
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_KEX, KEX_PREFS) != 0) return -1;
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_HOSTKEY, HOSTKEY_PREFS) != 0) return -1;
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_CRYPT_CS, CRYPT_PREFS) != 0) return -1;
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_CRYPT_SC, CRYPT_PREFS) != 0) return -1;
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_MAC_CS, MAC_PREFS) != 0) return -1;
  if (libssh2_session_method_pref(session, LIBSSH2_METHOD_MAC_SC, MAC_PREFS) != 0) return -1;
  return 0;
}

static int wait_session(SshHandle *h, int timeout_ms) {
  struct pollfd pfd;
  pfd.fd = h->fd;
  pfd.events = 0;
  pfd.revents = 0;
  int dirs = libssh2_session_block_directions(h->session);
  if (dirs & LIBSSH2_SESSION_BLOCK_INBOUND) pfd.events |= POLLIN;
  if (dirs & LIBSSH2_SESSION_BLOCK_OUTBOUND) pfd.events |= POLLOUT;
  if (pfd.events == 0) pfd.events = POLLIN | POLLOUT;
  int rc = poll(&pfd, 1, timeout_ms);
  if (rc < 0 && errno == EINTR) return 0;
  return rc;
}

static long now_ms(void) {
  struct timespec ts;
  clock_gettime(CLOCK_MONOTONIC, &ts);
  return (long)ts.tv_sec * 1000L + ts.tv_nsec / 1000000L;
}

/* The non-blocking loops below have no deadline, so a permanent EAGAIN leaves
 * the tab on "connecting" with nothing logged. Wait, and say so once per
 * phase after ten seconds, so a stall is never silent. */
static void wait_or_report(SshHandle *h, long started, int *warned, const char *phase) {
  if (!*warned && now_ms() - started > 10000) {
    LOGE("%s still EAGAIN after %ld ms", phase, now_ms() - started);
    *warned = 1;
  }
  wait_session(h, 500);
}

/* A mobile link that dies without a FIN/RST (network switch, NAT timeout) leaves
 * a socket that still accepts writes. Without keepalives the session looks
 * connected forever and every keystroke is swallowed, so let the kernel surface
 * the dead link: probes while idle, and TCP_USER_TIMEOUT for unacknowledged
 * data so the next write fails instead of vanishing. */
static void enable_link_watchdog(int fd, int seconds) {
  if (seconds < 10) seconds = 10;
  int on = 1;
  if (setsockopt(fd, SOL_SOCKET, SO_KEEPALIVE, &on, sizeof(on)) != 0) {
    LOGE("SO_KEEPALIVE failed: %s", strerror(errno));
  }
#ifdef TCP_KEEPIDLE
  int idle = seconds;
  int interval = 10;
  int count = 3;
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPIDLE, &idle, sizeof(idle));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPINTVL, &interval, sizeof(interval));
  setsockopt(fd, IPPROTO_TCP, TCP_KEEPCNT, &count, sizeof(count));
#endif
#ifdef TCP_USER_TIMEOUT
  unsigned int unacked_ms = (unsigned int)seconds * 1000u;
  if (setsockopt(fd, IPPROTO_TCP, TCP_USER_TIMEOUT, &unacked_ms, sizeof(unacked_ms)) != 0) {
    LOGE("TCP_USER_TIMEOUT failed: %s", strerror(errno));
  }
#endif
}

/* Retry deferred agent channel frees without blocking. */
static void drain_pending_frees(SshHandle *h) {
  int kept = 0;
  for (int i = 0; i < h->pending_count; i++) {
    LIBSSH2_CHANNEL *c = h->pending_free[i];
    int rc = libssh2_channel_free(c);
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      h->pending_free[kept++] = c;
    } else if (rc != 0) {
      LOGE("deferred agent channel free failed: %d", rc);
    }
  }
  h->pending_count = kept;
}

static const char *base64_sha256(const unsigned char *hash, char *out, size_t cap) {
  static const char tbl[] =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
  size_t o = 0;
  for (size_t i = 0; i < 32; i += 3) {
    unsigned int v = (unsigned int)hash[i] << 16;
    if (i + 1 < 32) v |= (unsigned int)hash[i + 1] << 8;
    if (i + 2 < 32) v |= hash[i + 2];
    if (o + 4 >= cap) break;
    out[o++] = tbl[(v >> 18) & 0x3f];
    out[o++] = tbl[(v >> 12) & 0x3f];
    out[o++] = i + 1 < 32 ? tbl[(v >> 6) & 0x3f] : '=';
    out[o++] = i + 2 < 32 ? tbl[v & 0x3f] : '=';
  }
  out[o] = '\0';
  return out;
}

static void close_handle(SshHandle *h) {
  if (!h) return;
  if (h->session) {
    /* Teardown must finish: a non-blocking free that returns EAGAIN would
     * leak the channel and the whole session. Block, but bounded. */
    libssh2_session_set_timeout(h->session, 2000);
    libssh2_session_set_blocking(h->session, 1);
    h->pending_count = 0; /* still linked; libssh2_session_free frees them */
  }
  if (h->channel) {
    libssh2_channel_free(h->channel);
    h->channel = NULL;
  }
  if (h->session) {
    libssh2_session_disconnect(h->session, "bye");
    libssh2_session_free(h->session);
    h->session = NULL;
  }
  if (h->agent_callback && h->vm) {
    JNIEnv *env = NULL;
    if ((*h->vm)->GetEnv(h->vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) {
      (*env)->DeleteGlobalRef(env, h->agent_callback);
    }
    h->agent_callback = NULL;
  }
  if (h->fd >= 0) {
    close(h->fd);
    h->fd = -1;
  }
  free(h);
}

JNIEXPORT jlong JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_create(JNIEnv *env, jobject thiz) {
  (void)env;
  (void)thiz;
  SshHandle *h = calloc(1, sizeof(SshHandle));
  if (!h) return 0;
  h->fd = -1;
  (*env)->GetJavaVM(env, &h->vm);
  if (libssh2_init(0) != 0) {
    free(h);
    return 0;
  }
  return (jlong)(intptr_t)h;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_connect(
    JNIEnv *env, jobject thiz, jlong handle, jstring host, jint port, jint keep_alive_seconds) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !host) return -1;
  const char *host_c = (*env)->GetStringUTFChars(env, host, NULL);
  if (!host_c) return -1;

  struct addrinfo hints;
  struct addrinfo *res = NULL;
  memset(&hints, 0, sizeof(hints));
  hints.ai_family = AF_UNSPEC;
  hints.ai_socktype = SOCK_STREAM;
  char port_s[16];
  snprintf(port_s, sizeof(port_s), "%d", (int)port);
  int gai = getaddrinfo(host_c, port_s, &hints, &res);
  (*env)->ReleaseStringUTFChars(env, host, host_c);
  if (gai != 0 || !res) return -1;

  for (struct addrinfo *ai = res; ai; ai = ai->ai_next) {
    int fd = socket(ai->ai_family, ai->ai_socktype, ai->ai_protocol);
    if (fd < 0) continue;
    if (connect(fd, ai->ai_addr, ai->ai_addrlen) == 0) {
      h->fd = fd;
      break;
    }
    close(fd);
  }
  freeaddrinfo(res);
  if (h->fd < 0) return -1;
  enable_link_watchdog(h->fd, (int)keep_alive_seconds);

  int flags = fcntl(h->fd, F_GETFL, 0);
  if (flags >= 0) fcntl(h->fd, F_SETFL, flags | O_NONBLOCK);

  h->session = libssh2_session_init_ex(NULL, NULL, NULL, h);
  if (!h->session) return -1;
  if (apply_algorithm_prefs(h->session) != 0) {
    LOGE("algorithm preference setup failed");
    libssh2_session_free(h->session);
    h->session = NULL;
    close(h->fd);
    h->fd = -1;
    return -1;
  }
  libssh2_session_set_blocking(h->session, 0);

  int rc;
  long deadline = now_ms() + 8000;
  while ((rc = libssh2_session_handshake(h->session, h->fd)) == LIBSSH2_ERROR_EAGAIN &&
         now_ms() < deadline) {
    wait_session(h, 100);
  }
  if (rc != 0) {
    /* Keep the handle alive: the caller still calls close(). Freeing it here
     * would leave SshSession holding a dangling pointer (double free). */
    LOGE("handshake failed %d", rc);
    libssh2_session_free(h->session);
    h->session = NULL;
    close(h->fd);
    h->fd = -1;
    return -1;
  }
  libssh2_keepalive_config(h->session, 1,
                           (unsigned int)(keep_alive_seconds < 10 ? 10 : keep_alive_seconds));

  size_t key_len = 0;
  int key_type = 0;
  const char *key = libssh2_session_hostkey(h->session, &key_len, &key_type);
  const char *hash = libssh2_hostkey_hash(h->session, LIBSSH2_HOSTKEY_HASH_SHA256);
  if (key && hash) {
    char b64[128];
    base64_sha256((const unsigned char *)hash, b64, sizeof(b64));
    const char *type = "ssh-unknown";
    if (key_type == LIBSSH2_HOSTKEY_TYPE_RSA) type = "ssh-rsa";
    else if (key_type == LIBSSH2_HOSTKEY_TYPE_DSS) type = "ssh-dss";
    else if (key_type == LIBSSH2_HOSTKEY_TYPE_ECDSA_256) type = "ecdsa-sha2-nistp256";
    else if (key_type == LIBSSH2_HOSTKEY_TYPE_ECDSA_384) type = "ecdsa-sha2-nistp384";
    else if (key_type == LIBSSH2_HOSTKEY_TYPE_ECDSA_521) type = "ecdsa-sha2-nistp521";
    else if (key_type == LIBSSH2_HOSTKEY_TYPE_ED25519) type = "ssh-ed25519";
    snprintf(h->host_key, sizeof(h->host_key), "%s SHA256:%s", type, b64);
  } else {
    snprintf(h->host_key, sizeof(h->host_key), "unknown");
  }
  return 0;
}

JNIEXPORT jstring JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_hostKey(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h) return NULL;
  return (*env)->NewStringUTF(env, h->host_key);
}


JNIEXPORT jstring JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_negotiatedMethods(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session) return NULL;
  const char *kex = libssh2_session_methods(h->session, LIBSSH2_METHOD_KEX);
  const char *hostkey = libssh2_session_methods(h->session, LIBSSH2_METHOD_HOSTKEY);
  const char *crypt = libssh2_session_methods(h->session, LIBSSH2_METHOD_CRYPT_CS);
  const char *mac = libssh2_session_methods(h->session, LIBSSH2_METHOD_MAC_CS);
  char buf[512];
  snprintf(buf, sizeof(buf), "kex=%s;hostkey=%s;crypt=%s;mac=%s",
           kex ? kex : "none", hostkey ? hostkey : "none",
           crypt ? crypt : "none", mac ? mac : "none");
  return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jstring JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_supportedKex(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session) return NULL;
  const char **algs = NULL;
  int count = libssh2_session_supported_algs(h->session, LIBSSH2_METHOD_KEX, &algs);
  if (count <= 0 || !algs) {
    if (algs) libssh2_free(h->session, (void *)algs);
    return NULL;
  }
  char buf[1024];
  size_t used = 0;
  buf[0] = '\0';
  for (int i = 0; i < count; i++) {
    int n = snprintf(buf + used, sizeof(buf) - used, "%s%s",
                     i == 0 ? "" : ",", algs[i] ? algs[i] : "");
    if (n < 0 || (size_t)n >= sizeof(buf) - used) break;
    used += (size_t)n;
  }
  libssh2_free(h->session, (void *)algs);
  return (*env)->NewStringUTF(env, buf);
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_authPassword(
    JNIEnv *env, jobject thiz, jlong handle, jstring user, jbyteArray password) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session || !user || !password) return -1;
  const char *user_c = (*env)->GetStringUTFChars(env, user, NULL);
  jsize len = (*env)->GetArrayLength(env, password);
  jbyte *pass = (*env)->GetByteArrayElements(env, password, NULL);
  if (!user_c || !pass) return -1;
  for (;;) {
    int rc = libssh2_userauth_password_ex(h->session, user_c, (unsigned int)strlen(user_c),
                                          (const char *)pass, (unsigned int)len, NULL);
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      wait_session(h, 500);
      continue;
    }
    char *errmsg = NULL;
    int errlen = 0;
    int errcode = libssh2_session_last_error(h->session, &errmsg, &errlen, 0);
    LOGE("userauth_password rc=%d errno=%d msg=%s", rc, errcode,
         errmsg ? errmsg : "(none)");
    (*env)->ReleaseByteArrayElements(env, password, pass, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, user, user_c);
    return rc == 0 ? 0 : -1;
  }
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_authPublicKey(
    JNIEnv *env, jobject thiz, jlong handle, jstring user, jbyteArray private_key,
    jstring passphrase) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session || !user || !private_key) return -1;
  const char *user_c = (*env)->GetStringUTFChars(env, user, NULL);
  const char *pass_c = passphrase ? (*env)->GetStringUTFChars(env, passphrase, NULL) : NULL;
  jsize key_len = (*env)->GetArrayLength(env, private_key);
  jbyte *key = (*env)->GetByteArrayElements(env, private_key, NULL);
  if (!user_c || !key) return -1;

  long started = now_ms();
  int warned = 0;

  for (;;) {
    int rc = libssh2_userauth_publickey_frommemory(
        h->session, user_c, (size_t)strlen(user_c), NULL, 0,
        (const char *)key, (size_t)key_len, pass_c);
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      wait_or_report(h, started, &warned, "userauth_publickey");
      continue;
    }
    if (rc != 0) {
      char *errmsg = NULL;
      int errlen = 0;
      int errcode = libssh2_session_last_error(h->session, &errmsg, &errlen, 0);
      /* Key bytes and passphrase stay out of the log; length plus the libssh2
       * error separates a PEM parse failure from a server-side rejection. */
      LOGE("userauth_publickey rc=%d errno=%d key_len=%d passphrase=%s msg=%s", rc,
           errcode, (int)key_len, pass_c ? "yes" : "no", errmsg ? errmsg : "(none)");
    }
    (*env)->ReleaseByteArrayElements(env, private_key, key, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, user, user_c);
    if (passphrase) (*env)->ReleaseStringUTFChars(env, passphrase, pass_c);
    return rc == 0 ? 0 : -1;
  }
}

/* Context for libssh2's sign callback. libssh2 invokes the callback from inside
 * libssh2_userauth_publickey on the thread that made the JNI call, so env stays valid. */
typedef struct {
  JNIEnv *env;
  jobject signer;
  jmethodID sign;
} SignContext;

/* Asks the Java signer (NativeSsh.SshSigner) to sign `data`. The Java side returns the SSH
 * signature blob (for ecdsa: mpint r || mpint s); libssh2 wraps it with the algorithm
 * name itself. libssh2 releases *sig with LIBSSH2_FREE, which is free() because the
 * session is created with default allocators (libssh2_session_init_ex(NULL, ...)). */
static int sign_with_java(LIBSSH2_SESSION *session, unsigned char **sig, size_t *sig_len,
                          const unsigned char *data, size_t data_len, void **abstract) {
  (void)session;
  SignContext *ctx = abstract ? (SignContext *)*abstract : NULL;
  if (!ctx || !ctx->env || !sig || !sig_len || data_len > (size_t)INT32_MAX) return -1;
  JNIEnv *env = ctx->env;
  jbyteArray input = (*env)->NewByteArray(env, (jsize)data_len);
  if (!input) return -1;
  (*env)->SetByteArrayRegion(env, input, 0, (jsize)data_len, (const jbyte *)data);
  jbyteArray output = (jbyteArray)(*env)->CallObjectMethod(env, ctx->signer, ctx->sign, input);
  (*env)->DeleteLocalRef(env, input);
  if ((*env)->ExceptionCheck(env)) {
    LOGE("signer raised an exception");
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
    return -1;
  }
  if (!output) return -1;
  jsize n = (*env)->GetArrayLength(env, output);
  unsigned char *buf = n > 0 ? (unsigned char *)malloc((size_t)n) : NULL;
  if (!buf) {
    (*env)->DeleteLocalRef(env, output);
    return -1;
  }
  (*env)->GetByteArrayRegion(env, output, 0, n, (jbyte *)buf);
  (*env)->DeleteLocalRef(env, output);
  *sig = buf;
  *sig_len = (size_t)n;
  return 0;
}

/* Public-key auth where the private key never enters this process: the signature comes
 * from the Java signer (the Android Keystore). public_key is the SSH wire-format blob. */
JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_authPublicKeySigner(
    JNIEnv *env, jobject thiz, jlong handle, jstring user, jbyteArray public_key,
    jobject signer) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session || !user || !public_key || !signer) return -1;
  const char *user_c = (*env)->GetStringUTFChars(env, user, NULL);
  if (!user_c) return -1;
  jsize pub_len = (*env)->GetArrayLength(env, public_key);
  jbyte *pub = (*env)->GetByteArrayElements(env, public_key, NULL);
  jclass cls = (*env)->GetObjectClass(env, signer);
  jmethodID mid = cls ? (*env)->GetMethodID(env, cls, "sign", "([B)[B") : NULL;
  if (!pub || !mid) {
    LOGE("authPublicKeySigner: bad key blob or signer without sign([B)[B");
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (pub) (*env)->ReleaseByteArrayElements(env, public_key, pub, JNI_ABORT);
    if (cls) (*env)->DeleteLocalRef(env, cls);
    (*env)->ReleaseStringUTFChars(env, user, user_c);
    return -1;
  }

  SignContext ctx = {env, signer, mid};
  void *abstract = &ctx;
  long started = now_ms();
  int warned = 0;
  int rc;
  for (;;) {
    rc = libssh2_userauth_publickey(h->session, user_c, (const unsigned char *)pub,
                                    (size_t)pub_len, sign_with_java, &abstract);
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      wait_or_report(h, started, &warned, "userauth_publickey(signer)");
      continue;
    }
    break;
  }
  if (rc != 0) {
    char *errmsg = NULL;
    int errlen = 0;
    int errcode = libssh2_session_last_error(h->session, &errmsg, &errlen, 0);
    LOGE("userauth_publickey(signer) rc=%d errno=%d msg=%s", rc, errcode,
         errmsg ? errmsg : "(none)");
  }
  (*env)->ReleaseByteArrayElements(env, public_key, pub, JNI_ABORT);
  (*env)->DeleteLocalRef(env, cls);
  (*env)->ReleaseStringUTFChars(env, user, user_c);
  return rc == 0 ? 0 : -1;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_openShell(
    JNIEnv *env, jobject thiz, jlong handle, jint cols, jint rows, jint px_width, jint px_height,
    jboolean forward_agent) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session) return -1;
  long started = now_ms();
  int warned = 0;
  for (;;) {
    h->channel = libssh2_channel_open_session(h->session);
    if (h->channel) break;
    int err = libssh2_session_last_errno(h->session);
    if (err == LIBSSH2_ERROR_EAGAIN) {
      wait_or_report(h, started, &warned, "channel open");
      continue;
    }
    LOGE("channel open failed: %d", err);
    return -1;
  }
  started = now_ms();
  warned = 0;
  for (;;) {
    int rc = libssh2_channel_request_pty_ex(h->channel, "xterm-256color",
                                            (unsigned int)strlen("xterm-256color"),
                                            NULL, 0, (int)cols, (int)rows,
                                            (int)px_width, (int)px_height);
    if (rc == 0) break;
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      wait_or_report(h, started, &warned, "pty request");
      continue;
    }
    LOGE("pty request failed: %d", rc);
    return -1;
  }
  if (forward_agent) {
    started = now_ms();
    warned = 0;
    for (;;) {
      int rc = libssh2_channel_request_auth_agent(h->channel);
      if (rc == 0) break;
      if (rc == LIBSSH2_ERROR_EAGAIN) {
        wait_or_report(h, started, &warned, "agent forwarding request");
        continue;
      }
      LOGE("auth agent request failed: %d", rc);
      break;
    }
  }
  started = now_ms();
  warned = 0;
  for (;;) {
    int rc = libssh2_channel_shell(h->channel);
    if (rc == 0) return 0;
    if (rc == LIBSSH2_ERROR_EAGAIN) {
      wait_or_report(h, started, &warned, "shell request");
      continue;
    }
    LOGE("shell request failed: %d", rc);
    return -1;
  }
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_read(
    JNIEnv *env, jobject thiz, jlong handle, jbyteArray out, jint timeout_ms) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->channel || !out) return -1;
  if (h->pending_count > 0) drain_pending_frees(h);
  jsize cap = (*env)->GetArrayLength(env, out);
  if (cap <= 0) return 0;
  jbyte *buf = (*env)->GetByteArrayElements(env, out, NULL);
  if (!buf) return -1;
  long deadline = now_ms() + timeout_ms;
  int result = 0;
  for (;;) {
    ssize_t n = libssh2_channel_read(h->channel, (char *)buf, (size_t)cap);
    if (n > 0) {
      result = (int)n;
      break;
    }
    if (n == 0) {
      if (libssh2_channel_eof(h->channel)) {
        result = 0;
        break;
      }
    } else if (n != LIBSSH2_ERROR_EAGAIN) {
      result = -1;
      break;
    }
    if (timeout_ms <= 0 || now_ms() >= deadline) break;
    wait_session(h, 50);
  }
  (*env)->ReleaseByteArrayElements(env, out, buf, result > 0 ? 0 : JNI_ABORT);
  return result;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_keepalive(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session) return -1;
  int seconds_to_next = 0;
  int rc = libssh2_keepalive_send(h->session, &seconds_to_next);
  return rc == LIBSSH2_ERROR_EAGAIN ? 0 : rc;
}

JNIEXPORT jboolean JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_isEof(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->channel) return JNI_TRUE;
  return libssh2_channel_eof(h->channel) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_write(
    JNIEnv *env, jobject thiz, jlong handle, jbyteArray data) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->channel || !data) return -1;
  jsize len = (*env)->GetArrayLength(env, data);
  jbyte *buf = (*env)->GetByteArrayElements(env, data, NULL);
  if (!buf) return -1;
  jsize written = 0;
  while (written < len) {
    ssize_t n = libssh2_channel_write(h->channel, (const char *)buf + written,
                                      (size_t)(len - written));
    if (n > 0) {
      written += (jsize)n;
      continue;
    }
    if (n == LIBSSH2_ERROR_EAGAIN) {
      wait_session(h, 100);
      continue;
    }
    (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
    return -1;
  }
  (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
  return written;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_resize(
    JNIEnv *env, jobject thiz, jlong handle, jint cols, jint rows, jint px_width, jint px_height) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->channel) return -1;
  return libssh2_channel_request_pty_size_ex(h->channel, (int)cols, (int)rows,
                                             (int)px_width, (int)px_height) == 0 ? 0 : -1;
}

JNIEXPORT void JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_close(
    JNIEnv *env, jobject thiz, jlong handle) {
  (void)env;
  (void)thiz;
  close_handle((SshHandle *)(intptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_setAgentCallback(
    JNIEnv *env, jobject thiz, jlong handle, jobject callback) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  if (!h || !h->session) return -1;
  if (h->agent_callback) {
    (*env)->DeleteGlobalRef(env, h->agent_callback);
    h->agent_callback = NULL;
  }
  if (callback) {
    h->agent_callback = (*env)->NewGlobalRef(env, callback);
    if (!h->agent_callback) return -1;
    libssh2_session_callback_set2(
        h->session, LIBSSH2_CALLBACK_AUTHAGENT, (libssh2_cb_generic *)on_auth_agent);
  }
  return 0;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_agentRead(
    JNIEnv *env, jobject thiz, jlong handle, jlong channel_ptr, jbyteArray out, jint timeout_ms) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  LIBSSH2_CHANNEL *channel = (LIBSSH2_CHANNEL *)(intptr_t)channel_ptr;
  if (!h || !h->session || !channel || !out) return -1;
  jsize cap = (*env)->GetArrayLength(env, out);
  if (cap <= 0) return 0;
  jbyte *buf = (*env)->GetByteArrayElements(env, out, NULL);
  if (!buf) return -1;
  long deadline = now_ms() + timeout_ms;
  int result = 0;
  for (;;) {
    ssize_t n = libssh2_channel_read(channel, (char *)buf, (size_t)cap);
    if (n > 0) {
      result = (int)n;
      break;
    }
    if (n == 0 && libssh2_channel_eof(channel)) {
      result = 0;
      break;
    }
    if (n != 0 && n != LIBSSH2_ERROR_EAGAIN) {
      result = -1;
      break;
    }
    if (timeout_ms <= 0 || now_ms() >= deadline) break;
    wait_session(h, 20);
  }
  (*env)->ReleaseByteArrayElements(env, out, buf, result > 0 ? 0 : JNI_ABORT);
  return result;
}

JNIEXPORT jboolean JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_agentEof(
    JNIEnv *env, jobject thiz, jlong handle, jlong channel_ptr) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  LIBSSH2_CHANNEL *channel = (LIBSSH2_CHANNEL *)(intptr_t)channel_ptr;
  if (!h || !channel) return JNI_TRUE;
  return libssh2_channel_eof(channel) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_agentWrite(
    JNIEnv *env, jobject thiz, jlong handle, jlong channel_ptr, jbyteArray data) {
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  LIBSSH2_CHANNEL *channel = (LIBSSH2_CHANNEL *)(intptr_t)channel_ptr;
  if (!h || !channel || !data) return -1;
  jsize len = (*env)->GetArrayLength(env, data);
  jbyte *buf = (*env)->GetByteArrayElements(env, data, NULL);
  if (!buf) return -1;
  jsize written = 0;
  while (written < len) {
    ssize_t n = libssh2_channel_write(channel, (const char *)buf + written,
                                      (size_t)(len - written));
    if (n > 0) {
      written += (jsize)n;
      continue;
    }
    if (n == LIBSSH2_ERROR_EAGAIN) {
      wait_session(h, 100);
      continue;
    }
    (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
    return -1;
  }
  (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
  return written;
}

JNIEXPORT void JNICALL
Java_com_dlawregiets_baassh_core_transport_NativeSsh_agentClose(
    JNIEnv *env, jobject thiz, jlong handle, jlong channel_ptr) {
  (void)env;
  (void)thiz;
  SshHandle *h = (SshHandle *)(intptr_t)handle;
  LIBSSH2_CHANNEL *channel = (LIBSSH2_CHANNEL *)(intptr_t)channel_ptr;
  if (!h || !channel) return;
  /* The session is non-blocking: libssh2_channel_free returns EAGAIN while it
   * waits for the peer's CHANNEL_CLOSE. Defer the rest to the shell read loop
   * instead of waiting here with the session lock held. */
  int rc = libssh2_channel_free(channel);
  if (rc == LIBSSH2_ERROR_EAGAIN) {
    if (h->pending_count < (int)(sizeof(h->pending_free) / sizeof(h->pending_free[0]))) {
      h->pending_free[h->pending_count++] = channel;
    } else {
      LOGE("too many pending agent channel frees; freed at disconnect");
    }
  } else if (rc != 0) {
    LOGE("agent channel free failed: %d", rc);
  }
}
