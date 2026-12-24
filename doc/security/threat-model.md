# BaaSSH 1.0 Threat Model

This document is the threat model and audit scope for BaaSSH 1.0.0. It applies
to BaaSSH 0.9.0 → 1.0.0.

## Assets

- SSH passwords, imported private keys and passphrases, generated Keystore keys.
- Agent-forwarding signing ability.
- Known-host trust decisions.
- Terminal contents, clipboard, terminal titles and notifications.
- App lock state and the update signing identity.

## Adversaries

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

## Trust boundaries

1. Compose UI → Keystore and SQLCipher.
2. Kotlin → JNI → libssh2/OpenSSL/libghostty-vt.
3. App → network → SSH server.
4. App → GitHub API/asset hosts → `PackageInstaller`.
5. App → other apps via clipboard, intents, notifications, recents.

## Assumptions

- Android Keystore and SQLCipher are not broken.
- The release signing key and GitHub account are not both compromised; the
  signer pin protects the case where only the GitHub side is compromised.
- The user confirms unknown host keys and biometric prompts honestly.

## Security requirements

Each requirement names its verification. The implementation plan maps to these
IDs.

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

## Manual checks

Record each check and the API level of the device used in
`doc/security/audit-register.md`.

- Biometric unlock: enabling app lock, locking, unlocking, and a cancelled
  prompt.
- Notification content: no host, username, key, or secret text.
- Recents preview: `FLAG_SECURE` hides terminal and prompt contents.
- Clipboard copy: only public key text and terminal selection can be copied;
  no secrets are copied implicitly.
- Document-picker grace window: backgrounding during the picker defers the lock
  for at most 5 minutes; returning later relocks.
- Self-update from 0.9.0 to 1.0.0: the update installs, the database and saved
  keys survive, and a second check reports up to date.
