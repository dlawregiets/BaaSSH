#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SO="${1:-}"
if [[ -z "$SO" ]]; then
  echo "usage: $0 <libbaassh-core.so>" >&2
  exit 2
fi
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-$ROOT/.toolchains/ndk}}"
TOOLCHAIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
READELF="$TOOLCHAIN/llvm-readelf"
NM="$TOOLCHAIN/llvm-nm"

fail() {
  echo "check-native: $1 failed" >&2
  exit 1
}

[[ -f "$SO" ]] || fail "file exists"
[[ -x "$READELF" ]] || fail "llvm-readelf is available"
[[ -x "$NM" ]] || fail "llvm-nm is available"

"$READELF" -h "$SO" | grep -q 'Type:.*DYN' || fail "ELF type is DYN (PIE)"

STACK_FLAGS="$("$READELF" -l "$SO" | awk '$1 == "GNU_STACK" {print $7}')"
[[ -n "$STACK_FLAGS" ]] || fail "GNU_STACK is present"
[[ "$STACK_FLAGS" != *E* ]] || fail "GNU_STACK is non-executable"

"$READELF" -l "$SO" | grep -q 'GNU_RELRO' || fail "GNU_RELRO is present"
"$READELF" -d "$SO" | grep -q 'BIND_NOW' || fail "BIND_NOW is present"

ALIGNS="$("$READELF" -l "$SO" | awk '$1 == "LOAD" {print $NF}')"
[[ -n "$ALIGNS" ]] || fail "LOAD segments are present"
if grep -qv '^0x4000$' <<<"$ALIGNS"; then
  fail "every LOAD segment is aligned to 0x4000"
fi

EXPORTS="$("$NM" -D --defined-only "$SO" | awk 'NF >= 3 {print $3}' | grep -vE '^(Java_|JNI_OnLoad$)' || true)"
[[ -z "$EXPORTS" ]] || fail "exports only JNI entry points"

echo "check-native: ok ($SO)"
