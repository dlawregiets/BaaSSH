#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APK="${1:-}"
EXPECTED="${2:-}"

fail() {
  echo "verify-release-apk: $1" >&2
  exit 1
}

[[ -n "$APK" ]] || fail "usage: $0 <apk> [expected-sha256]"
[[ -f "$APK" ]] || fail "APK does not exist: $APK"

if [[ -z "$EXPECTED" ]]; then
  EXPECTED="$(sed -n 's/.*const val EXPECTED_SHA256 = "\([0-9a-fA-F]\{64\}\)".*/\1/p' \
    "$ROOT/core/update/src/main/kotlin/com/dlawregiets/baassh/core/update/ReleaseSigner.kt" | head -n1)"
  [[ -n "$EXPECTED" ]] || fail "EXPECTED_SHA256 is missing from ReleaseSigner.kt"
fi

EXPECTED="$(printf '%s' "$EXPECTED" | tr -d ':' | tr 'A-F' 'a-f')"
[[ "$EXPECTED" =~ ^[0-9a-f]{64}$ ]] || fail "expected SHA-256 is not 64 hex characters"
[[ "$EXPECTED" != "0000000000000000000000000000000000000000000000000000000000000000" ]] || \
  fail "EXPECTED_SHA256 is still the dev placeholder; fill it from the release keystore"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK" && -f "$ROOT/local.properties" ]]; then
  SDK="$(sed -n 's/^sdk\.dir=//p' "$ROOT/local.properties" | head -n1)"
fi
APKSIGNER="${APKSIGNER:-}"
if [[ -z "$APKSIGNER" ]]; then
  for candidate in \
    "${SDK:-}/build-tools/35.0.0/apksigner" \
    "$(command -v apksigner || true)"; do
    if [[ -n "$candidate" && -x "$candidate" ]]; then
      APKSIGNER="$candidate"
      break
    fi
  done
fi
[[ -n "$APKSIGNER" && -x "$APKSIGNER" ]] || fail "apksigner not found"

OUTPUT="$("$APKSIGNER" verify --print-certs "$APK")" || fail "apksigner verify failed"
SIGNER_COUNT="$(grep -oE '^Signer #[0-9]+' <<<"$OUTPUT" | sort -u | wc -l | tr -d ' ')"
[[ "$SIGNER_COUNT" -eq 1 ]] || fail "expected exactly one signer, found $SIGNER_COUNT"
ACTUAL="$(awk -F': ' '/^Signer #1 certificate SHA-256 digest:/ {print $2}' <<<"$OUTPUT" | tr -d ':' | tr 'A-F' 'a-f')"
[[ "$ACTUAL" =~ ^[0-9a-f]{64}$ ]] || fail "could not read the signer SHA-256 digest"
[[ "$ACTUAL" == "$EXPECTED" ]] || fail "APK signer does not match EXPECTED_SHA256"
echo "verify-release-apk: ok (signer matches EXPECTED_SHA256)"
