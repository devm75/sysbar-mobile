#!/bin/sh
# Build sysbar-mobile without Gradle.
#
#   ./build.sh                # uses $ANDROID_SDK_ROOT, $ANDROID_HOME or
#                             # ~/.cache/sysbar-android/sdk, and $JAVA_HOME or
#                             # the portable JDK in the same cache directory
#
# Pipeline: aapt2 (resources + R.java) -> javac -> d8 (dex) -> zipalign ->
# apksigner. No network access, no Gradle and no AndroidX dependency needed.
set -eu

APP_ID=io.github.devm75.sysbarmobile
VERSION_NAME=1.0.0
VERSION_CODE=1
MIN_SDK=24
TARGET_SDK=34

CACHE="${SYSBAR_TOOLCHAIN:-$HOME/.cache/sysbar-android}"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$CACHE/sdk}}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-$TARGET_SDK/android.jar"

if [ -z "${JAVA_HOME:-}" ] && [ -x "$CACHE/jdk/bin/javac" ]; then
    JAVA_HOME="$CACHE/jdk"
fi
JAVAC="${JAVA_HOME:-}/bin/javac"
KEYTOOL="${JAVA_HOME:-}/bin/keytool"
if [ ! -x "$JAVAC" ]; then
    JAVAC=$(command -v javac || true)
    KEYTOOL=$(command -v keytool || true)
fi

# d8 / apksigner are wrappers that call plain "java", so it must be on PATH.
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    PATH="$JAVA_HOME/bin:$PATH"
    export PATH
fi

for tool in "$BT/aapt2" "$BT/d8" "$BT/zipalign" "$BT/apksigner" "$PLATFORM" "$JAVAC"; do
    if [ ! -x "$tool" ] && [ ! -f "$tool" ]; then
        echo "build.sh: missing $tool" >&2
        echo "build.sh: set ANDROID_SDK_ROOT/JAVA_HOME, or run scripts/fetch-toolchain.sh" >&2
        exit 1
    fi
done

OUT=build
rm -rf "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/res" "$OUT/AndroidManifest.xml"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "== 1/6 manifest (inject package for the Gradle-less pipeline) =="
sed "s|<manifest |<manifest package=\"$APP_ID\" |" src/main/AndroidManifest.xml > "$OUT/AndroidManifest.xml"

echo "== 2/6 resources =="
"$BT/aapt2" compile --dir src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link \
    -o "$OUT/app-unsigned.apk" \
    -I "$PLATFORM" \
    --manifest "$OUT/AndroidManifest.xml" \
    -R "$OUT/res.zip" \
    --java "$OUT/gen" \
    --min-sdk-version "$MIN_SDK" \
    --target-sdk-version "$TARGET_SDK" \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    --auto-add-overlay

echo "== 3/6 javac =="
find src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
"$JAVAC" -nowarn -Xlint:-options -source 8 -target 8 \
    -bootclasspath "$PLATFORM" \
    -d "$OUT/classes" \
    @"$OUT/sources.txt"

echo "== 4/6 dex =="
# shellcheck disable=SC2046
"$BT/d8" --lib "$PLATFORM" --min-api "$MIN_SDK" --debug \
    --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "== 5/6 add classes.dex to the apk =="
if command -v zip >/dev/null 2>&1; then
    ( cd "$OUT/dex" && zip -q -X "$(pwd)/../app-unsigned.apk" classes.dex )
elif command -v python3 >/dev/null 2>&1; then
    python3 - "$OUT/app-unsigned.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY
else
    ( cd "$OUT/dex" && "${JAVA_HOME:-}/bin/jar" uf "../app-unsigned.apk" classes.dex )
fi
"$BT/zipalign" -f 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"

echo "== 6/6 sign =="
KEYSTORE="${SYSBAR_KEYSTORE:-$HOME/.android/debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
    echo "   created $KEYSTORE (debug key, not for store uploads)"
fi
APK="$OUT/sysbar-mobile-$VERSION_NAME.apk"
"$BT/apksigner" sign \
    --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
    --ks-key-alias androiddebugkey \
    --min-sdk-version "$MIN_SDK" \
    --out "$APK" "$OUT/app-aligned.apk"
"$BT/apksigner" verify --print-certs "$APK" | head -4

echo
echo "built: $APK  ($(du -h "$APK" | cut -f1))"
echo "install: adb install -r $APK"
