> [!WARNING]
> **Vibe-coded project.** This app was built largely with AI assistance and has not been independently security-audited. Review the code before trusting it with credentials, and use it at your own risk.

# BaaSSH

<img src="doc/branding/baassh-icon-512.png" width="128" align="right" alt="BaaSSH sheep icon">

**BaaSSH - SSH Client for Android**

BaaSSH is an Android SSH client built on
[libghostty-vt](https://github.com/ghostty-org/ghostty). It combines a native
terminal renderer with a libssh2 transport, Keystore-backed credentials, and a
Compose UI.

License: Apache-2.0. See `LICENSE` and `NOTICE`.

## Screenshots

![BaaSSH demo](screenshots/demo.gif)

| Hosts | Terminal |
| --- | --- |
| ![Hosts](screenshots/hosts.png) | ![Terminal](screenshots/terminal.png) |

| Settings | Shortcut bar |
| --- | --- |
| ![Settings](screenshots/settings.png) | ![Shortcut bar](screenshots/shortcuts.png) |

| Onboarding | Empty terminal |
| --- | --- |
| ![Onboarding](screenshots/onboarding.png) | ![Empty terminal](screenshots/empty.png) |

### Kitty graphics

![Kitty graphics](screenshots/kitty.png)

## Features

- Native terminal rendering through libghostty-vt, including Kitty graphics
  images and animations.
- SSH through libssh2: password or public-key auth, host-key verification,
  multiple tabs, and a foreground service that keeps sessions alive.
- SSH agent forwarding backed by saved app keys, with a biometric unlock for
  each signature.
- Keys and passphrases wrapped by the Android Keystore; hosts, keys, and
  shortcuts stored in SQLCipher.
- Optional biometric app lock.
- Color themes, configurable font and size, scrollback, mouse and focus
  reporting, text selection and copy, and bracketed paste.
- Customizable shortcut bar with one-shot CTRL and ALT. Custom keys can send keystroke combos such as ctrl-a d.
- `minSdk 28`, `targetSdk 36`; `arm64-v8a` and `x86_64`.

## Requirements

- JDK 17–23 (JDK 21 recommended).
- Android SDK with platform 36 and build-tools 35.
- Android NDK 28.2.13676358.
- CMake 3.31 and Ninja.
- Zig 0.17.1 to build libghostty-vt.
- Static builds of libghostty-vt 1.0.2, OpenSSL 3.5.9, and libssh2 1.11.1.

Set `ANDROID_HOME` (or `ANDROID_SDK_ROOT`) before running Gradle.

## Native dependencies

`scripts/build-native.sh` links the terminal and SSH libraries into
`libbaassh-core.so` for `x86_64` and `arm64-v8a`, then copies the result into
the app's JNI directory. Generated `.so` files are ignored by Git.

The script expects the following layout under `.toolchains/build` (override
the root with `BAASSH_TOOLS_BUILD`):

| Dependency | Directory |
| --- | --- |
| libghostty-vt (x86_64) | `ghostty-vt-x86_64/{lib,include}` |
| libghostty-vt (arm64) | `ghostty-vt-arm64/{lib,include}` |
| OpenSSL (x86_64) | `openssl-install-x86_64/{lib,include}` |
| OpenSSL (arm64) | `openssl-install-arm64/{lib,include}` |
| libssh2 (x86_64) | `libssh2-install-x86_64/{lib,include}` |
| libssh2 (arm64) | `libssh2-install-arm64/{lib,include}` |

The script also looks for `.toolchains/cmake`, `.toolchains/ninja`,
`.toolchains/ndk`, and `.toolchains/jdk-21` when the matching environment
variables are not set. Everything under `.toolchains/` is git-ignored.

`scripts/build-toolchains.sh` builds these archives from pinned sources into
the expected layout. It verifies the OpenSSL and libssh2 checksums, pins
libghostty-vt to a commit, and skips outputs that already exist. Set
`ANDROID_NDK_HOME` to NDK 28.2.13676358 before running it.

## Build

```bash
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

./scripts/build-native.sh x86_64
./scripts/build-native.sh arm64-v8a
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Test

The instrumentation tests use a local Go SSH fixture on port 2222 and an
optional agent-forwarding fixture on port 2224.

```bash
./scripts/test-ssh-server.sh start
./gradlew test :app:connectedDebugAndroidTest
./scripts/test-ssh-server.sh stop
```

`testing/ssh-server/test_client_ed25519` is a disposable fixture key. It is
authorized only by the local test server.

The agent fixture tests skip when the server is absent:

```bash
cd testing/ssh-server
go run ./agent -authorized-keys test_client_ed25519.pub
```

## Release

```bash
./scripts/build-release.sh
```

The script increments `versionCode` and the patch version, builds an unsigned
APK, and writes it to `apks/`. Sign it separately before distribution, or set
`KEYSTORE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` to let Gradle sign the release build.

## Releasing

Push a tag that matches `versionName` (for example `v0.6.14`). The Release
workflow builds the native toolchains, signs the APK, and opens a draft GitHub
release with the APK attached.

Add these repository secrets before the first release:

- `KEYSTORE_BASE64` — base64-encoded PKCS#12 keystore
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

## Contributing

See `CONTRIBUTING.md`. Report vulnerabilities privately as described in
`SECURITY.md`.
