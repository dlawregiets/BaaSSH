# Native build notes

This directory builds one `libbaassh-core.so` per ABI. The Android Gradle build does
not compile native code; run `scripts/build-native.sh` first.

## Pinned versions

- libghostty-vt 1.0.1 (MIT)
- Zig 0.17.1
- OpenSSL 3.5.9 (Apache-2.0)
- libssh2 1.11.1 (BSD-3-Clause)
- stb_image 2.32 (public domain / MIT)
- Android NDK 28.2.13676358

## Layout

```
src/terminal_jni.c   libghostty terminal + render state + Kitty images
src/ssh_jni.c        libssh2 blocking P1 SSH session
third_party/stb_image.h
CMakeLists.txt
```

## Build

```bash
export ANDROID_NDK_HOME=/path/to/ndk/28.2.13676358
export JAVA_HOME=/path/to/jdk-21
./scripts/build-native.sh x86_64
./scripts/build-native.sh arm64-v8a
```

The script expects dependency archives under `BAASSH_TOOLS_BUILD`
(default `/home/ds/tools/build`):

```
ghostty-vt-x86_64/lib/libghostty-vt.a
ghostty-vt-x86_64/include
ghostty-vt-arm64/lib/libghostty-vt.a
ghostty-vt-arm64/include
openssl-install-x86_64/lib/libcrypto.a
openssl-install-arm64/lib/libcrypto.a
libssh2-install-x86_64/lib/libssh2.a
libssh2-install-arm64/lib/libssh2.a
```

Build libghostty-vt with:

```bash
zig build -Demit-lib-vt -Dtarget=x86_64-linux-android -Doptimize=ReleaseFast -p <prefix>
zig build -Demit-lib-vt -Dtarget=aarch64-linux-android -Doptimize=ReleaseFast -p <prefix>
```

Build OpenSSL with `android-x86_64`/`android-arm64`, `no-shared no-tests no-apps
no-docs no-engine no-async`, and libssh2 with the NDK CMake toolchain,
`CRYPTO_BACKEND=OpenSSL`, static libs, no zlib.

## P1 limitations

- The SSH JNI path is blocking and test-focused. P3 replaces it with the
  event-loop transport.
- Kitty images are drawn above text; P3 adds exact layer/z compositing.
- The PNG decoder uses `stb_image` and is bounded/fuzzed in P3; it currently
  has dimension/byte caps.
- The `.so` outputs are git-ignored. A clean checkout must run the native build.
