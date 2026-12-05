#!/bin/sh
# Validate a built APK: manifest components, dex classes, and the pure-Java
# formatting test run on the JVM (Snapshot has no Android dependencies).
#
# Works with the local cache (~/.cache/sysbar-android) or with a CI-style
# environment that only provides $ANDROID_SDK_ROOT and $JAVA_HOME.
#
# Usage: tools/validate.sh [path/to/app.apk]
set -eu
cd "$(dirname "$0")/.."

CACHE="${SYSBAR_TOOLCHAIN:-$HOME/.cache/sysbar-android}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$CACHE/sdk}}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-34/android.jar"

if [ -z "${JAVA_HOME:-}" ] && [ -x "$CACHE/jdk/bin/java" ]; then
    JAVA_HOME="$CACHE/jdk"
fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    PATH="$JAVA_HOME/bin:$PATH"
    export PATH
fi

if [ -n "${1:-}" ]; then
    APK="$1"
else
    APK=$(ls build/sysbar-mobile-*.apk 2>/dev/null | head -1 || true)
fi
OUT="${TMPDIR:-/tmp}/sysbar-validate"
mkdir -p "$OUT"

if [ -z "${APK:-}" ] || [ ! -f "$APK" ]; then
    echo "validate.sh: no APK found - run ./build.sh first" >&2
    exit 1
fi

{
    echo "=== aapt2 dump badging ==="
    "$BT/aapt2" dump badging "$APK"
    echo
    echo "=== classes inside classes.dex ==="
    "$BT/dexdump" -f "$APK" 2>/dev/null | grep "Class descriptor" || true
    echo
    echo "=== components ==="
    "$BT/aapt2" dump xmltree --file AndroidManifest.xml "$APK" \
        | grep -E "E: (service|receiver|activity|property)" || true
} | tee "$OUT/apkinfo.txt"

{
    rm -rf "$OUT/classes"
    javac -nowarn -d "$OUT/classes" \
        -classpath "$PLATFORM" \
        src/main/java/io/github/devm75/sysbarmobile/Snapshot.java \
        tools/TestSnapshot.java
    java -cp "$OUT/classes" io.github.devm75.sysbarmobile.TestSnapshot
} | tee "$OUT/fmt.txt"

echo
echo "validation output saved to $OUT/apkinfo.txt and $OUT/fmt.txt"
