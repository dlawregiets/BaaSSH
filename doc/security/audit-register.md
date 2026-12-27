# BaaSSH 1.0 Audit Register

Status values: `open`, `fixed`, `accepted` (with reason), or `not-a-finding`.
Every `fixed` row names the test that pins it.

The audit started from the 0.9.0 posture described in the security design.

| ID | Requirement | Finding | Severity | Status | Test or reason |
| --- | --- | --- | --- | --- | --- |
| SR-1 | Host key verdict blocks auth | `HostKeyCheckTest` passes; `HostKeyBlockTest` exists and compiles, but no adb device was available to run it | High | open | `HostKeyCheckTest`; device run of `HostKeyBlockTest` pending |
| SR-2 | Modern SSH algorithm preferences | `ssh_jni.c` sets all six preference lists before handshake; native build and `check-native.sh` pass; `SshAlgorithmTest` asserts exact configured list/order and rejects per-category legacy fixtures on ports 2225-2228 (KEX, cipher, MAC, hostkey); compiles, not run (no device) | High | open | `SshAlgorithmTest` on device pending |
| SR-11 | Post-quantum readiness recorded | Pinned libssh2 1.11.1 has no `mlkem768x25519-sha256` in its archive or source (0 matches in `strings libssh2.a`). Preferences still name the hybrid first; `supportedKex()` exposes the compiled list | Medium | accepted | Known limitation: upgrade libssh2 to the next release with ML-KEM (or pin a reviewed commit with checksum) and re-run the PQ test; until then SSH transport is classical KEX and exposed to harvest-now-decrypt-later |
| SR-3 | Bounded, authorized agent forwarding | `SshAgentProtocolTest` passes: frameLength bounds 1..256 KiB, sign data bounded at 32 KiB, unknown message types return failure, non-sign requests parse to null. Audit of `TerminalController.agentReply`: every sign request calls `hardwareSigner` or `privateKey` per request; no controller-level signer-gate instrumentation test exists | High | fixed | `SshAgentProtocolTest`; code audit of `TerminalController` signer path |
| SR-4 | Installer verifies signer and versionCode | `ReleaseSignerTest` and `DownloadedApkVerifierTest` pass; `ApkInstaller.downloadAndVerify` (the path `install` uses before opening a session) rejects an untrusted signer, wrong versionCode and disallowed redirect in `ApkInstallGateTest`; compiles, not run (no device) | High | open | `ReleaseSignerTest`, `DownloadedApkVerifierTest`; `ApkInstallGateTest` and `ApkSignerTest` device runs pending; `EXPECTED_SHA256` is 64 zeros in dev and must be filled from the release keystore before release |
| SR-5 | Download URL and redirect allow-list | `ReleaseTest`, `RedirectPolicyTest`, `UpdateCheckerTest` pass: exact GitHub release prefix, no query/fragment/userinfo, HTTPS GitHub hosts only, max 5 hops, API redirects disabled | High | fixed | `ReleaseTest`, `RedirectPolicyTest`, `UpdateCheckerTest` |
| SR-6 | No secrets or identifiers in logs, notifications, or recents | Log sweep clean: host/user/keyId removed from Kotlin logs, libssh2 `errmsg` and `ExceptionDescribe` output removed, notification text is generic, `FLAG_SECURE` set unconditionally on MainActivity and on the private input dialog | Medium | fixed | Multiline log grep sweep; `AppNavigationTest.mainActivityContentIsSecure`; code inspection; device recents/notification manual check pending |
| SR-7 | App lock cannot be bypassed | `LockWindowTest` passes; `AppLockManager` delegates to `LockWindow`; `MainActivity.onStop` locks unless configuration change and `onStart` calls `onForeground()` | High | open | `LockWindowTest`; `AppLockExternalFlowTest` device run pending |
| SR-8 | Native binary hardening | `build-native.sh` and `check-native.sh` pass: PIE, NX stack, RELRO + BIND_NOW, 0x4000 LOAD alignment, JNI-only exports | High | fixed | `scripts/check-native.sh` |
| SR-9 | CI gates | `ci.yml` runs on pushes to main, `v*` release tags, and pull requests, and adds Android lint, native build + hardening check, and OSV scan of `build/reports/cyclonedx/bom.json`. Local OSV scan of the 205-package release-only SBOM reports no issues; a GitHub run has not happened yet | Medium | fixed | `.github/workflows/ci.yml`; local lint/native/SBOM/OSV pass |
| SR-10 | Release checksum, SBOM, signer verification | `verify-release-apk.sh` refuses a placeholder hash, a mismatched signer, and a missing file; release workflow runs it, writes `.apk.sha256`, builds `baassh-sbom.json`, and uploads all three to the draft release | High | fixed | `verify-release-apk.sh` local checks (placeholder/mismatch/match); release workflow YAML parsed |

## Gate run (2026-12-22, worktree `feat/v1-security`)

Passed locally:

```text
./gradlew test lint :app:assembleDebug          exit 0 (BUILD SUCCESSFUL)
./scripts/build-native.sh arm64-v8a             exit 0 (built .../libbaassh-core.so)
./scripts/check-native.sh .../libbaassh-core.so exit 0 (check-native: ok)
./scripts/sbom.sh                               exit 0 (bomFormat=CycloneDX, 205 release-runtime components)
~/toolchains/osv-scanner/osv-scanner --sbom build/reports/cyclonedx/bom.json  exit 0 (No issues found, 205 packages)
./gradlew :app:compileDebugAndroidTestKotlin    exit 0
./gradlew :core:security:compileDebugAndroidTestKotlin exit 0
./gradlew :app:compileDebugAndroidTestKotlin (after review fixes) exit 0
./scripts/test-ssh-server.sh restart/stop           legacy category fixtures 2225-2228 start; OpenSSH confirms offers
./scripts/verify-release-apk.sh /bin/true             exit 1 (placeholder hash refused)
./scripts/verify-release-apk.sh <debug apk> <wrong>   exit 1 (signer mismatch refused)
./scripts/verify-release-apk.sh <debug apk> <actual>  exit 0 (signer matches)
python3 yaml parse ci.yml/release.yml                  ok
```

SBOM scope: `cyclonedxDirectBom` includes only `^releaseRuntimeClasspath$`
and skips anything matching `(?i).*(test|debug).*`. The 205-component SBOM
excludes test/debug artifacts (JUnit, Espresso, Compose ui-test/ui-tooling,
kotlinx-coroutines-test, org.json) and build-tooling internals (AGP test
platform Netty/Guava/Protobuf, Kotlin BouncyCastle/SwiftExport tooling).
`org.json` (test-only) was upgraded to 20261213 to clear GHSA-ghc9-756g-vrcv.

Not run locally:

- `./scripts/test-ssh-server.sh start && ./gradlew :app:connectedDebugAndroidTest`
  — no adb device or emulator is available. The Go fixture's control endpoint
  was verified manually: after one wrong-password attempt
  `GET /auth-attempts` returned `{"count":1}` and `POST /reset` returned
  `{"count":0}`.
- Release workflow dry run and publish — requires a real release signing
  keystore and GitHub Actions.

## Known limitations

- **PQ KEX (SR-11):** libssh2 1.11.1 does not implement ML-KEM. The hybrid
  `mlkem768x25519-sha256` preference is stripped by libssh2 until the dependency
  is upgraded to a release (or reviewed pinned commit) containing PR #1644 and
  built against OpenSSL >= 3.5. BaaSSH pins OpenSSL 3.5.9.

## Manual checks (pending device)

- Biometric unlock, notification content, recents preview, clipboard copy,
  document-picker grace window, and self-update from 0.9.0 to 1.0.0.

## Exit criteria for 1.0.0

- [ ] No `open` Critical or High rows.
- [ ] Every SR-1..SR-11 verification exists and passes.
- [ ] Full gate run recorded: unit tests, lint, native build +
      `check-native.sh`, instrumentation suite on the fixture server, release
      workflow dry run.
- [x] README and SECURITY.md updated to match what was actually done.
