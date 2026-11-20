#!/usr/bin/env bash
set -euo pipefail

# Builds the pinned native toolchains used by scripts/build-native.sh.
# Outputs land in BAASSH_TOOLS_BUILD (default .toolchains/build) and are
# skipped when already present.

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS_BUILD="${BAASSH_TOOLS_BUILD:-$ROOT/.toolchains/build}"
SRC="${BAASSH_TOOLS_SRC:-$ROOT/.toolchains/src}"
JOBS="${JOBS:-$(nproc)}"
API=28

OPENSSL_VERSION=3.5.9
OPENSSL_SHA256=603f5602e2eef00d77fbd429d34dcd5822bb301757a1bc9cdb24c670f1eb859a
LIBSSH2_VERSION=1.11.1
LIBSSH2_SHA256=d9ec76cbe34db98eec3539fe2c899d26b0c837cb3eb466a56b0f109cabf658f7
ZIG_VERSION=0.17.1
ZIG_SHA256=3581863e3cbcfd0fce0efc682ce7e9e93da96668a977791d356a26d2a7e9b17a
GHOSTTY_COMMIT=7a8ff4d992edd2aad7537e5bef73ec911aa126bf

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$ROOT/.toolchains/ndk}}"
ZIG="${ZIG:-$ROOT/.toolchains/zig-$ZIG_VERSION/zig}"
if [[ -z "${CMAKE:-}" ]]; then
    if [[ -x "$ROOT/.toolchains/cmake/bin/cmake" ]]; then
        CMAKE="$ROOT/.toolchains/cmake/bin/cmake"
    else
        CMAKE="$(command -v cmake || true)"
    fi
fi
if [[ -z "${NINJA:-}" ]]; then
    if [[ -x "$ROOT/.toolchains/ninja/ninja.bin" ]]; then
        NINJA="$ROOT/.toolchains/ninja/ninja.bin"
    else
        NINJA="$(command -v ninja || true)"
    fi
fi

die() { echo "$*" >&2; exit 1; }

[[ -x "$CMAKE" ]] || die "cmake not found; set CMAKE or install cmake"
[[ -x "$NINJA" ]] || die "ninja not found; set NINJA or install ninja-build"
[[ -d "$NDK" ]] || die "Android NDK not found at $NDK; set ANDROID_NDK_HOME"
if ! grep -q '^Pkg.Revision = 28.2.13676358' "$NDK/source.properties" 2>/dev/null; then
    die "expected NDK 28.2.13676358 at $NDK"
fi

export ANDROID_NDK_HOME="$NDK"
export ANDROID_NDK_ROOT="$NDK"
export PATH="$ROOT/.toolchains/cmake/bin:$ROOT/.toolchains/ninja:$PATH"

# OpenSSL's Android config only uses NDK clang when it finds it on PATH.
NDK_BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
if [[ -d "$NDK_BIN" ]]; then
    export PATH="$NDK_BIN:$PATH"
fi

mkdir -p "$TOOLS_BUILD" "$SRC"

download() {
    local url="$1" dest="$2" sha="$3"
    if [[ ! -f "$dest" ]]; then
        echo "Downloading $(basename "$dest")..."
        curl -fL --retry 3 -o "$dest" "$url"
    fi
    echo "$sha  $dest" | sha256sum -c -
}

ensure_zig() {
    # Zig finds its lib/ relative to the executable, so the whole install tree
    # must sit at the canonical path. A lone binary fails with "unable to find
    # zig installation directory from executable path".
    if [[ -x "$ZIG" && -d "$(dirname "$ZIG")/lib" ]]; then
        return
    fi
    local archive="$SRC/zig-$ZIG_VERSION.tar.xz"
    download "https://ziglang.org/download/$ZIG_VERSION/zig-x86_64-linux-$ZIG_VERSION.tar.xz" \
        "$archive" "$ZIG_SHA256"
    # The archive's top dir is zig-<arch>-linux-<version>/, not zig-<version>/,
    # so extract aside and install the whole tree at the canonical directory.
    local dest_dir
    dest_dir="$(dirname "$ZIG")"
    local tmp_dir
    tmp_dir="$(mktemp -d)"
    tar -xJf "$archive" -C "$tmp_dir"
    local zig_bin
    zig_bin="$(find "$tmp_dir" -maxdepth 2 -name zig -type f | head -n 1)"
    [[ -n "$zig_bin" ]] || die "Zig archive did not contain a zig binary"
    rm -rf "$dest_dir"
    mkdir -p "$dest_dir"
    cp -a "$(dirname "$zig_bin")/." "$dest_dir/"
    rm -rf "$tmp_dir"
    [[ -x "$ZIG" ]] || die "Zig extraction did not produce $ZIG"
}

prepare_openssl() {
    local archive="$SRC/openssl-$OPENSSL_VERSION.tar.gz"
    download "https://www.openssl.org/source/openssl-$OPENSSL_VERSION.tar.gz" \
        "$archive" "$OPENSSL_SHA256"
    if [[ ! -d "$SRC/openssl-$OPENSSL_VERSION" ]]; then
        tar -xzf "$archive" -C "$SRC"
    fi
}

prepare_libssh2() {
    local archive="$SRC/libssh2-$LIBSSH2_VERSION.tar.gz"
    download "https://www.libssh2.org/download/libssh2-$LIBSSH2_VERSION.tar.gz" \
        "$archive" "$LIBSSH2_SHA256"
    if [[ ! -d "$SRC/libssh2-$LIBSSH2_VERSION" ]]; then
        tar -xzf "$archive" -C "$SRC"
    fi
}

prepare_ghostty() {
    local dest="$SRC/ghostty-$GHOSTTY_COMMIT"
    if [[ -f "$dest/build.zig" ]]; then
        return
    fi
    rm -rf "$dest"
    git clone -q --filter=blob:none --no-checkout \
        https://github.com/ghostty-org/ghostty.git "$dest"
    git -C "$dest" checkout -q --detach "$GHOSTTY_COMMIT"
}

build_openssl() {
    local arch="$1"
    local install="$TOOLS_BUILD/openssl-install-$arch"
    if [[ -f "$install/lib/libcrypto.a" ]]; then
        echo "OpenSSL $arch already built"
        return
    fi
    prepare_openssl
    local work="$TOOLS_BUILD/openssl-src-$arch"
    rm -rf "$work"
    cp -a "$SRC/openssl-$OPENSSL_VERSION" "$work"
    (
        cd "$work"
        ./Configure "android-$arch" "-D__ANDROID_API__=$API" \
            no-shared no-tests no-legacy \
            --prefix="$install" --openssldir="$install/ssl"
        make -j"$JOBS"
        make install_sw
    )
    rm -rf "$work"
}

build_libssh2() {
    local arch="$1"
    local abi="$2"
    local install="$TOOLS_BUILD/libssh2-install-$arch"
    if [[ -f "$install/lib/libssh2.a" ]]; then
        echo "libssh2 $arch already built"
        return
    fi
    prepare_libssh2
    local build="$TOOLS_BUILD/libssh2-$abi"
    rm -rf "$build"
    "$CMAKE" -S "$SRC/libssh2-$LIBSSH2_VERSION" -B "$build" -G Ninja \
        -DCMAKE_MAKE_PROGRAM="$NINJA" \
        -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" \
        -DANDROID_PLATFORM="android-$API" \
        -DCMAKE_BUILD_TYPE=Release \
        -DCMAKE_INSTALL_PREFIX="$install" \
        -DBUILD_SHARED_LIBS=OFF \
        -DBUILD_TESTING=OFF \
        -DCRYPTO_BACKEND=OpenSSL \
        -DOPENSSL_ROOT_DIR="$TOOLS_BUILD/openssl-install-$arch" \
        -DOPENSSL_INCLUDE_DIR="$TOOLS_BUILD/openssl-install-$arch/include" \
        -DOPENSSL_CRYPTO_LIBRARY="$TOOLS_BUILD/openssl-install-$arch/lib/libcrypto.a" \
        -DOPENSSL_SSL_LIBRARY="$TOOLS_BUILD/openssl-install-$arch/lib/libssl.a"
    "$CMAKE" --build "$build" --parallel "$JOBS"
    "$CMAKE" --install "$build"
}

build_ghostty() {
    local arch="$1"
    local zig_arch="$2"
    local install="$TOOLS_BUILD/ghostty-vt-$arch"
    if [[ -f "$install/lib/libghostty-vt.a" ]]; then
        echo "libghostty-vt $arch already built"
        return
    fi
    prepare_ghostty
    local src="$SRC/ghostty-$GHOSTTY_COMMIT"
    mkdir -p "$install"
    (
        cd "$src"
        ZIG_GLOBAL_CACHE_DIR="$TOOLS_BUILD/zig-global-cache" \
        ZIG_LOCAL_CACHE_DIR="$src/.zig-cache" \
            "$ZIG" build \
            -Demit-lib-vt \
            -Dapp-runtime=none \
            -Doptimize=ReleaseFast \
            -Dtarget="$zig_arch-linux-android.$API" \
            --prefix "$install"
    )
    [[ -f "$install/lib/libghostty-vt.a" ]] || die "libghostty-vt build produced no archive"
}

ensure_zig
echo "Using Zig $("$ZIG" version)"

build_openssl x86_64
build_openssl arm64
build_libssh2 x86_64 x86_64
build_libssh2 arm64 arm64-v8a
build_ghostty x86_64 x86_64
build_ghostty arm64 aarch64

echo "Toolchains ready in $TOOLS_BUILD"
