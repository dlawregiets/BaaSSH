#!/usr/bin/env bash
set -euo pipefail

# P1 native build. Dependency archives are expected under BAASSH_TOOLS_BUILD.
# Override the roots if your toolchain lives elsewhere.
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ABI="${1:-x86_64}"
TOOLS_BUILD="${BAASSH_TOOLS_BUILD:-$ROOT/.toolchains/build}"
NDK="${ANDROID_NDK_HOME:-$ROOT/.toolchains/ndk}"
JAVA_HOME="${JAVA_HOME:-$ROOT/.toolchains/jdk-21}"
export JAVA_HOME
export ANDROID_NDK_HOME="$NDK"
export ANDROID_NDK_ROOT="$NDK"
CMAKE="${CMAKE:-$ROOT/.toolchains/cmake/bin/cmake}"
NINJA="${NINJA:-$ROOT/.toolchains/ninja/ninja.bin}"
export PATH="$ROOT/.toolchains/cmake/bin:$ROOT/.toolchains/ninja:$PATH"

case "$ABI" in
  x86_64)
    ANDROID_ABI="x86_64"
    GHOSTTY_LIB="$TOOLS_BUILD/ghostty-vt-x86_64/lib/libghostty-vt.a"
    GHOSTTY_INCLUDE="$TOOLS_BUILD/ghostty-vt-x86_64/include"
    LIBSSH2_LIB="$TOOLS_BUILD/libssh2-install-x86_64/lib/libssh2.a"
    LIBSSH2_INCLUDE="$TOOLS_BUILD/libssh2-install-x86_64/include"
    OPENSSL_LIB="$TOOLS_BUILD/openssl-install-x86_64/lib/libcrypto.a"
    OPENSSL_INCLUDE="$TOOLS_BUILD/openssl-install-x86_64/include"
    ;;
  arm64-v8a|arm64)
    ABI="arm64-v8a"
    ANDROID_ABI="arm64-v8a"
    GHOSTTY_LIB="$TOOLS_BUILD/ghostty-vt-arm64/lib/libghostty-vt.a"
    GHOSTTY_INCLUDE="$TOOLS_BUILD/ghostty-vt-arm64/include"
    LIBSSH2_LIB="$TOOLS_BUILD/libssh2-install-arm64/lib/libssh2.a"
    LIBSSH2_INCLUDE="$TOOLS_BUILD/libssh2-install-arm64/include"
    OPENSSL_LIB="$TOOLS_BUILD/openssl-install-arm64/lib/libcrypto.a"
    OPENSSL_INCLUDE="$TOOLS_BUILD/openssl-install-arm64/include"
    ;;
  *)
    echo "usage: $0 [x86_64|arm64-v8a]" >&2
    exit 2
    ;;
esac

if [[ ! -x "$CMAKE" || ! -x "$NINJA" ]]; then
  echo "missing CMake/Ninja in .toolchains (see README.md)" >&2
  exit 1
fi
if [[ ! -f "$GHOSTTY_LIB" ]]; then
  echo "missing libghostty-vt at $GHOSTTY_LIB" >&2
  echo "build it with Zig 0.17 first (see README.md)" >&2
  exit 1
fi
if [[ ! -f "$LIBSSH2_LIB" || ! -f "$OPENSSL_LIB" ]]; then
  echo "missing libssh2/OpenSSL archives for $ABI" >&2
  exit 1
fi

BUILD="$ROOT/build/native-$ABI"
"$CMAKE" -S "$ROOT/native" -B "$BUILD" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ANDROID_ABI" \
  -DANDROID_PLATFORM=android-28 \
  -DCMAKE_BUILD_TYPE=Release \
  -DGHOSTTY_VT_LIB="$GHOSTTY_LIB" \
  -DGHOSTTY_VT_INCLUDE="$GHOSTTY_INCLUDE" \
  -DLIBSSH2_LIB="$LIBSSH2_LIB" \
  -DLIBSSH2_INCLUDE="$LIBSSH2_INCLUDE" \
  -DOPENSSL_LIB="$OPENSSL_LIB" \
  -DOPENSSL_INCLUDE="$OPENSSL_INCLUDE" \
  -DJAVA_HOME="$JAVA_HOME"

"$CMAKE" --build "$BUILD" -j"$(nproc)"
mkdir -p "$ROOT/app/src/main/jniLibs/$ABI"
DEST="$ROOT/app/src/main/jniLibs/$ABI/libbaassh-core.so"
cp "$BUILD/libbaassh-core.so" "$DEST"

TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [[ -x "$TOOLCHAIN/llvm-strip" ]]; then
  "$TOOLCHAIN/llvm-strip" --strip-unneeded "$DEST"
fi
if [[ -x "$TOOLCHAIN/llvm-readelf" ]]; then
  if ! "$TOOLCHAIN/llvm-readelf" -l "$DEST" | awk '/LOAD/ {print $NF}' | grep -q '0x4000'; then
    echo "16 KB LOAD alignment check failed for $DEST" >&2
    exit 1
  fi
fi
echo "built $DEST"
