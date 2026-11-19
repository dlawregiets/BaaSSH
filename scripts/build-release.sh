#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

for arg in "$@"; do
    case "$arg" in
        --release) : ;;
        -h|--help)
            echo "Usage: $0"
            echo
            echo "Bumps versionCode and the patch part of versionName, then builds an unsigned"
            echo "release APK. Sign it separately before distribution."
            exit 0
            ;;
        *)
            echo "Unknown option: $arg" >&2
            echo "Usage: $0" >&2
            exit 2
            ;;
    esac
done

if [[ ! -x ./gradlew ]]; then
    echo "gradlew not found in $ROOT" >&2
    exit 1
fi
if [[ -z "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" ]] && ! grep -q '^sdk.dir=' local.properties 2>/dev/null; then
    echo "Set ANDROID_HOME or ANDROID_SDK_ROOT before running this script." >&2
    exit 1
fi

java_major() {
    "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1
}

supported_java() {
    local major
    major="$(java_major "$1")"
    [[ -n "$major" ]] && (( major >= 17 && major <= 23 ))
}

JDK=""
if [[ -n "${JAVA_HOME:-}" ]] && supported_java "$JAVA_HOME"; then
    JDK="$JAVA_HOME"
else
    for candidate in \
        "$ROOT/.toolchains/jdk-21" \
        "$HOME/tools/jdk-21" \
        "$HOME"/tools/jdk-21.* \
        "$HOME"/.jdks/*21* \
        /usr/lib/jvm/java-21-* \
        /usr/lib/jvm/java-17-* \
        /opt/android-studio/jbr \
        "$HOME/android-studio/jbr"; do
        if [[ -x "$candidate/bin/java" ]] && supported_java "$candidate"; then
            JDK="$candidate"
            break
        fi
    done
fi

if [[ -z "$JDK" ]]; then
    echo "Gradle 8.13 needs JDK 17-23; Java 25 is not supported." >&2
    echo "Install JDK 21 and run again, for example:" >&2
    echo "  export JAVA_HOME=/path/to/jdk-21" >&2
    exit 1
fi

export JAVA_HOME="$JDK"
export PATH="$JAVA_HOME/bin:$PATH"
echo "Using JDK $JDK (Java $(java_major "$JDK"))"

GRADLE_FILE="app/build.gradle.kts"
read -r VERSION_CODE VERSION_NAME < <(
    python3 - "$GRADLE_FILE" <<'PY'
import re, sys
text = open(sys.argv[1]).read()
code = re.search(r'versionCode\s*=\s*(\d+)', text).group(1)
name = re.search(r'versionName\s*=\s*"([^"]+)"', text).group(1)
print(code, name)
PY
)

read -r VERSION_CODE VERSION_NAME < <(
    python3 - "$GRADLE_FILE" "$VERSION_CODE" "$VERSION_NAME" <<'PY'
import re, sys
path, code, name = sys.argv[1], int(sys.argv[2]), sys.argv[3]
parts = name.split(".")
if len(parts) != 3 or not parts[2].isdigit():
    sys.exit(f"Cannot bump non-semver versionName: {name}")
parts[2] = str(int(parts[2]) + 1)
new_name = ".".join(parts)
new_code = code + 1
text = open(path).read()
text = re.sub(r'versionCode\s*=\s*\d+', f"versionCode = {new_code}", text, count=1)
text = re.sub(r'versionName\s*=\s*"[^"]+"', f'versionName = "{new_name}"', text, count=1)
open(path, "w").write(text)
print(new_code, new_name)
PY
)
echo "Version bumped to ${VERSION_NAME} (${VERSION_CODE})"

# Never sign here. Clear any signing environment so Gradle emits an unsigned APK.
unset KEYSTORE KEYSTORE_PASSWORD KEY_ALIAS KEY_PASSWORD

echo "Building unsigned release ${VERSION_NAME} (${VERSION_CODE})..."
./gradlew :app:assembleRelease --no-daemon --console=plain

APK="app/build/outputs/apk/release/app-release-unsigned.apk"
if [[ ! -f "$APK" ]]; then
    echo "Unsigned APK not found: $APK" >&2
    echo "Check that release signing is not configured through another mechanism." >&2
    exit 1
fi

unzip -t "$APK" >/dev/null

mkdir -p apks
TARGET="apks/baassh-${VERSION_NAME}-${VERSION_CODE}-unsigned.apk"
cp "$APK" "$TARGET"

echo
echo "Unsigned APK: $TARGET"
echo "SHA-256: $(sha256sum "$TARGET" | cut -d' ' -f1)"
echo "Version: ${VERSION_NAME} (${VERSION_CODE})"
echo "Sign this APK separately before distribution."
