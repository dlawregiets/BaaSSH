# BaaSSH 1.0 Security Design

**Status:** Draft, 2026-12-21
**Applies to:** BaaSSH 0.9.0 → 1.0.0

## 1. Goal

Ship BaaSSH 1.0.0 with a documented, tested security baseline instead of a
version bump on top of the current warning banner.

1.0.0 means:

- a written threat model and audit scope;
- every security requirement in section 4 has a test, a CI gate, or a written
  audit result;
- no open Critical or High findings;
- README and SECURITY.md state exactly what was and was not audited.

An independent third-party audit is optional. If one is booked, it receives the
threat model before it starts. If not, the docs say "self-assessed, not
independently audited".

### Non-goals

- Non-arm64 ABIs, iOS, or desktop.
- Root/jailbreak resistance.
- Preventing a user who unlocks the device and the app from reading their own
  data.
- Formal verification of libssh2, OpenSSL, SQLCipher, or libghostty-vt.

## 2. Current posture (verified in 0.9.0 code)

These controls already exist and the audit starts from them, not from zero.

| Area | Control | Where |
| --- | --- | --- |
| Secrets at rest | AES-256-GCM vault key, `setUnlockedDeviceRequired(true)` on API 28+, credential key requires user auth and is invalidated by biometric enrollment, generated EC keys stay in Keystore | `core/security/.../KeystoreSecretStore.kt`, `KeystoreEcKeys.kt` |
| Database | SQLCipher with a 32-byte random passphrase wrapped by the vault key | `core/data/.../DatabaseFactory.kt`, `KeystoreSecretStore.databasePassphrase()` |
| Host keys | `HostKeyCheck.evaluate` blocks `Missing`, `Mismatch`, `TypeChanged`; prompts only for `Unknown`; `TerminalController.connect` evaluates the verdict before any auth call | `feature/terminal/.../HostKeyCheck.kt`, `TerminalController.kt` |
| Update metadata | draft/pre-release skipped, `vX.Y.Z` tag only, exactly one `.apk`, `github.com/` URL prefix, size cap 100 MiB, `sha256:` digest required | `core/update/.../Release.kt` |
| Update install | size and SHA-256 checked while downloading, before the `PackageInstaller` session commits | `core/update/.../ApkInstaller.kt` |
| App surface | `allowBackup=false`, all backup/device-transfer domains excluded, cleartext off, only the launcher activity exported, service and receiver private, `FLAG_SECURE` on MainActivity and private input dialog | `app/src/main/AndroidManifest.xml`, `res/xml/data_extraction_rules.xml`, `MainActivity.kt` |
| Native | `-fstack-protector-strong`, `-D_FORTIFY_SOURCE=2`, `-fvisibility=hidden`, RELRO/NOW, 16 KB LOAD alignment checked by the build script | `native/CMakeLists.txt`, `scripts/build-native.sh` |
| Release workflow | actions pinned by SHA, tag must equal `appVersion`, `apksigner verify` before upload, draft release only | `.github/workflows/release.yml` |
| CI | unit tests and debug build only | `.github/workflows/ci.yml` |

## 3. Threat model

Full document: `doc/security/threat-model.md` (created by Task 1).

### Assets

- SSH passwords, imported private keys and passphrases, generated Keystore keys.
- Agent-forwarding signing ability.
- Known-host trust decisions.
- Terminal contents, clipboard, terminal titles and notifications.
- App lock state and the update signing identity.

### Adversaries

- **Network attacker / hostile server:** MITM, algorithm downgrade, host key
  substitution, malicious terminal output, hostile agent-channel requests.
- **Quantum-capable attacker recording traffic today:** harvest-now-decrypt-later
  against the SSH key exchange. (Dec 2026 NSA advisory accelerates the move to
  post-quantum cryptography.)
- **Malicious update source:** compromised GitHub release, tampered JSON, URL
  redirect, APK signed by a different key.
- **On-device attacker:** another app on the phone, a stolen unlocked phone,
  screenshots/recents, backup or device-transfer extraction, clipboard reader.
- **Supply chain:** compromised Gradle or native dependency, leaked release
  secrets.

### Trust boundaries

1. Compose UI → Keystore and SQLCipher.
2. Kotlin → JNI → libssh2/OpenSSL/libghostty-vt.
3. App → network → SSH server.
4. App → GitHub API/asset hosts → `PackageInstaller`.
5. App → other apps via clipboard, intents, notifications, recents.

### Assumptions

- Android Keystore and SQLCipher are not broken.
- The release signing key and GitHub account are not both compromised; the
  signer pin protects the case where only the GitHub side is compromised.
- The user confirms unknown host keys and biometric prompts honestly.

## 4. Security requirements

Each requirement names its verification. Tasks in the implementation plan map
to these IDs.

| ID | Requirement | Verification |
| --- | --- | --- |
| SR-1 | No credential is sent before the host key verdict is `Trusted`, or `Unknown` and explicitly accepted. `Mismatch`, `TypeChanged` and `Missing` close the connection with zero auth attempts. | Instrumentation test against the Go fixture with an auth-attempt counter; existing `HostKeyCheckTest` verdicts. |
| SR-2 | Only modern SSH algorithms are negotiated. The KEX preference list starts with the post-quantum hybrid `mlkem768x25519-sha256` and then curve25519/ecdh/DH-SHA2; no `ssh-rsa` (SHA-1), `ssh-dss`, `hmac-sha1`, `hmac-md5`, `3des-*`, `arcfour*`, or `diffie-hellman-group1/14-sha1`. Preferences are set before the handshake. libssh2 strips names it does not support, so a build without ML-KEM falls back to classical KEX instead of failing. | `ssh_jni.c` sets preferences; instrumentation test reads `libssh2_session_methods` for kex, hostkey, crypt, mac and asserts the negotiated kex is in the allowed list. |
| SR-11 | Post-quantum readiness is known and recorded. With libssh2 built with ML-KEM (`LIBSSH2_MLKEM=1`, OpenSSL >= 3.5), BaaSSH negotiates `mlkem768x25519-sha256` against a PQ-capable server such as GitHub; with libssh2 1.11.1 it cannot, and the audit register records that limitation and the upgrade path. | `libssh2_session_supported_algs` exposure + conditional test against GitHub; audit register row. |
| SR-3 | Agent forwarding fails closed: frames over 256 KiB are rejected, sign data over 32 KiB is rejected, unknown message types get `SSH_AGENT_FAILURE`, and every signature requires user authorization. | JVM tests in `SshAgentProtocolTest`; audit check of `TerminalController` signer path. |
| SR-4 | A downloaded update installs only when its signer certificate SHA-256 equals the pinned release certificate and its `versionCode` equals the release version. | JVM `ReleaseSignerTest` and `DownloadedApkVerifierTest`; instrumentation `ApkSignerTest` on the installed APK. |
| SR-5 | Release download URLs must point at `https://github.com/dlawregiets/BaaSSH/releases/download/v<version>/`. Redirects are followed only to GitHub HTTPS hosts, at most 5 hops. | JVM `ReleaseTest` URL cases and `RedirectPolicyTest`. |
| SR-6 | Secrets and personal data (password, passphrase, private key, host, username, key id) never appear in logs, crash messages, notifications, or recents previews. | Manual sweep recorded in the audit register; grep check in the audit task; existing `FLAG_SECURE` tests. |
| SR-7 | App lock cannot be bypassed. Backgrounding relocks immediately unless an explicit external flow is active; the external-flow grace window is 5 minutes and expiry relocks. | JVM `LockWindowTest`; existing `AppLockExternalFlowTest`. |
| SR-8 | `libbaassh-core.so` is PIE, has NX stack, RELRO + BIND_NOW, 16 KB LOAD alignment, and exports only JNI entry points. | `scripts/check-native.sh` run locally and in CI. |
| SR-9 | CI runs unit tests, Android lint, native build + SR-8 check, and a dependency vulnerability scan on pushes to main, release tag pushes, and pull requests. | `.github/workflows/ci.yml`. |
| SR-10 | Release publishes the APK, a SHA-256 checksum file, and an SBOM, and the workflow refuses an APK whose signer does not match the pinned certificate. | `.github/workflows/release.yml`, `scripts/verify-release-apk.sh`. |

## 5. Audit process

### Severity

| Severity | Meaning | 1.0.0 gate |
| --- | --- | --- |
| Critical | Remote credential theft, update takeover, or bypass of host-key or app-lock controls | Blocks release |
| High | Local secret disclosure, agent-forwarding abuse, downgrade, install of a wrongly signed APK | Blocks release |
| Medium | Hardening gap with a plausible precondition, or privacy leak of non-secret data | Fix, or list under Known limitations |
| Low | Defense in depth, cleanup | Issue |

### Register

`doc/security/audit-register.md` holds one row per finding:

`ID | Requirement | Finding | Severity | Status | Test or reason`

Status is `open`, `fixed`, `accepted` (with reason), or `not-a-finding`.
Every `fixed` row names the test that pins it.

### Workstreams, in order

1. **Update channel** — `Release.kt`, `UpdateChecker.kt`, `ApkInstaller.kt`,
   `release.yml`.
2. **SSH transport** — `native/src/ssh_jni.c`, `NativeSsh.kt`,
   `SshTransport.kt`, `TerminalController.kt` connect/auth/agent paths, including
   the PQ KEX status (SR-11).
3. **Keystore and app lock** — `KeystoreSecretStore.kt`, `KeystoreEcKeys.kt`,
   `KeyService.kt`, `SecretBytes.kt`, `AppLockManager.kt`, `DatabaseFactory.kt`.
4. **Terminal and native surface** — `native/src/terminal_jni.c`, libghostty-vt
   usage, OSC/clipboard/title handling, notifications, `PrivateInputDialog.kt`.
5. **Supply chain and release** — Gradle dependencies, toolchain pins,
   `build-native.sh`, `build-toolchains.sh`, workflows.

Each workstream is done when every requirement it owns has its verification and
every finding is entered in the register.

### Exit criteria for 1.0.0

- No `open` Critical or High rows.
- Every SR-1..SR-10 verification exists and passes.
- Full gate run recorded in the register: unit tests, lint, native build +
  `check-native.sh`, instrumentation suite on the fixture server, release
  workflow dry run.
- README and SECURITY.md updated to match what was actually done.

## 6. Design of the changes

### 6.1 Update signer pin and policy

New pure helpers in `core/update` so they run as JVM tests:

- `ReleaseSigner.matches(certDer: ByteArray, expectedSha256Hex: String): Boolean`
  and `ReleaseSigner.isTrusted(certDer: ByteArray): Boolean`, with
  `EXPECTED_SHA256` holding the lowercase hex SHA-256 of the release signing
  certificate DER (from `apksigner verify --print-certs`).
- `DownloadedApkVerifier.verify(update: Update, versionCode: Long, signerCertDer: ByteArray?): String?`
  returns `null` when the APK is acceptable, or an error string. It checks the
  signer with `ReleaseSigner.isTrusted` and `versionCode == update.versionCode`.
- `ReleaseDownloadPolicy.allowedDownloadUrl(url: String, tag: String): Boolean`
  requires the exact prefix
  `https://github.com/dlawregiets/BaaSSH/releases/download/<tag>/`, an `.apk`
  path segment, and no query or fragment.
- `RedirectPolicy.next(currentUrl: String, location: String?): String?` resolves
  a redirect and returns it only when it is HTTPS and the host is `github.com`,
  `objects.githubusercontent.com`, or `release-assets.githubusercontent.com`.

`ApkInstaller.install` downloads with a manual redirect loop using
`RedirectPolicy` (max 5 hops), then reads the archive with
`PackageManager.getPackageArchiveInfo(path, GET_SIGNING_CERTIFICATES)`, passes
the first signer certificate and `longVersionCode` to
`DownloadedApkVerifier.verify`, and only then commits the `PackageInstaller`
session. `UpdateChecker` keeps its fixed GitHub API URL and disables automatic
redirects.

The release workflow extracts `EXPECTED_SHA256` from `ReleaseSigner.kt` and
compares it with `apksigner verify --print-certs` output before uploading. One
source of truth, checked by the release job.

### 6.2 SSH algorithm preferences

`ssh_jni.c` sets `libssh2_session_method_pref` before
`libssh2_session_handshake` for `LIBSSH2_METHOD_KEX`, `HOSTKEY`, `CRYPT_CS`,
`CRYPT_SC`, `MAC_CS`, `MAC_SC`. A failed preference call fails the connect.

Preference lists:

- kex: `mlkem768x25519-sha256,curve25519-sha256,curve25519-sha256@libssh.org,ecdh-sha2-nistp256,ecdh-sha2-nistp384,ecdh-sha2-nistp521,diffie-hellman-group16-sha512,diffie-hellman-group14-sha256`
- hostkey: `ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256`
- crypt: `chacha20-poly1305@openssh.com,aes256-gcm@openssh.com,aes128-gcm@openssh.com,aes256-ctr,aes192-ctr,aes128-ctr`
- mac: `hmac-sha2-512-etm@openssh.com,hmac-sha2-256-etm@openssh.com,hmac-sha2-512,hmac-sha2-256`

`libssh2_session_method_pref` removes names the linked libssh2 does not
implement (verified in `src/kex.c`), and fails only if no name remains. So the
same list works on 1.11.1 and on a future ML-KEM-enabled libssh2.

`NativeSsh.negotiatedMethods(handle)` returns the negotiated names from
`libssh2_session_methods` as `kex=..;hostkey=..;crypt=..;mac=..` for tests.
`NativeSsh.supportedKex(handle)` wraps `libssh2_session_supported_algs` for
`LIBSSH2_METHOD_KEX` so a test can report whether `mlkem768x25519-sha256` is
available in the linked library.

### 6.2.1 PQ status as of 2026-12-21

- **OpenSSH:** 9.0 made `sntrup761x25519-sha512@openssh.com` the default KEX;
  9.9 added `mlkem768x25519-sha256`; 10.0 made `mlkem768x25519-sha256` the
  default. OpenSSH 10.4 added experimental composite ML-DSA-44 + Ed25519
  signatures (`mldsa44-ed25519`), off by default. OpenSSH 10.5 still defaults to
  `mlkem768x25519-sha256`.
- **GitHub:** `github.com:22` and `ssh.github.com:443` advertise
  `mlkem768x25519-sha256`, `sntrup761x25519-sha512`, and
  `sntrup761x25519-sha512@openssh.com`; an OpenSSH 10.5 client negotiates
  `mlkem768x25519-sha256`. GitHub host keys remain classical (`ssh-ed25519`,
  `ecdsa-sha2-nistp256`, `rsa-sha2-256/512`); no PQ host key or user auth key is
  advertised.
- **libssh2 1.11.1 (pinned by BaaSSH):** no PQ KEX. Supported KEX are
  curve25519, ecdh-nistp, and DH groups only. So BaaSSH 0.9.0/1.0 negotiates
  classical KEX with GitHub, and SSH transport confidentiality is exposed to
  harvest-now-decrypt-later.
- **libssh2 master (`1.11.2_DEV`, unreleased as of 2026-12-21):** ML-KEM
  hybrids merged 2026-04-03 (`mlkem768x25519-sha256`,
  `mlkem768nistp256-sha256`, `mlkem1024nistp384-sha384`). Enabled automatically
  when built against OpenSSL >= 3.5 (`LIBSSH2_MLKEM=1` in `src/openssl.h`).
  BaaSSH already pins OpenSSL 3.5.9, so a libssh2 upgrade enables
  `mlkem768x25519-sha256`, which GitHub supports.

Decision for 1.0: do not ship an unreleased libssh2 master snapshot in the
release without pinning a commit and checksum and recording the audit impact.
1.0 keeps 1.11.1, passes SR-2 (classical allowlist, PQ name present in prefs
and stripped by 1.11.1), and records SR-11 as a known limitation. Upgrade
libssh2 in a follow-up (preferred: the next release containing ML-KEM; fallback:
pin a specific commit and checksum) and re-run the PQ negotiation test.

### 6.3 Agent forwarding bounds

`SshAgentProtocol` gains `MAX_AGENT_MESSAGE = 256 * 1024`,
`MAX_SIGN_DATA = 32 * 1024`, and `frameLength(prefix: ByteArray): Int?`.
`parseSignRequest` rejects data longer than `MAX_SIGN_DATA`. Unknown message
types continue to get `SSH_AGENT_FAILURE`.

### 6.4 App lock state machine

Extract the external-flow deadline from `AppLockManager` into a pure
`LockWindow(timeoutMs, now)` in `core/security`:

- `begin()` records `now() + timeoutMs`;
- `end()` clears it;
- `isActive()` is true while a deadline is set and not expired;
- `relock()` returns true when a deadline had expired, clears it, and lets
  `onForeground()` set locked.

`AppLockManager` keeps the same public API and the 5-minute default.

### 6.5 Native and CI checks

`scripts/check-native.sh <so>` runs the NDK `llvm-readelf`/`llvm-nm` checks for
SR-8 and exits non-zero with a named failure. CI builds the toolchains (same
steps as the release workflow, cached), builds the native library, and runs the
script. CI also runs `./gradlew lint` and an OSV dependency scan.

## 7. Open questions

- Book an independent audit, or ship 1.0.0 with the self-assessment wording?
- Value of `EXPECTED_SHA256`: read it from the existing release keystore on the
  release machine; do not commit the keystore or its password.
- Which physical devices cover the API 28 / API 33+ / API 36 matrix for the
  manual checks (biometric prompt, notification, app lock)?
- libssh2 ML-KEM upgrade: wait for a release containing PR #1644, or pin a
  commit and checksum for 1.1.0? A pinned commit needs its own review pass.
- User auth keys: BaaSSH generates ECDSA P-384, which matches the Dec 2026 NSA
  advisory interim guidance; imported Ed25519 keys stay allowed. No PQ SSH
  authentication key scheme is supported by GitHub or usable in the Keystore
  today. Track it as a future item, not a 1.0 blocker.
