#!/bin/sh
# Fetch a portable JDK 17 + Android SDK (platform-34, build-tools 34.0.0) into
# ~/.cache/sysbar-android so build.sh works without root and without Gradle.
#
# Usage: scripts/fetch-toolchain.sh
set -eu

ROOT="${SYSBAR_TOOLCHAIN:-$HOME/.cache/sysbar-android}"
DL="$ROOT/dl"
SDK="$ROOT/sdk"
mkdir -p "$DL"

JDK_URL="https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.11%2B9/OpenJDK17U-jdk_x64_linux_hotspot_17.0.11_9.tar.gz"
TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"

echo "== JDK 17 (Temurin, ~190 MB) =="
if [ ! -s "$DL/jdk17.tar.gz" ]; then
    curl -sSL --retry 3 -o "$DL/jdk17.tar.gz.part" "$JDK_URL"
    mv "$DL/jdk17.tar.gz.part" "$DL/jdk17.tar.gz"
fi

echo "== Android command-line tools (~150 MB) =="
if [ ! -s "$DL/cmdline-tools.zip" ]; then
    curl -sSL --retry 3 -o "$DL/cmdline-tools.zip.part" "$TOOLS_URL"
    mv "$DL/cmdline-tools.zip.part" "$DL/cmdline-tools.zip"
fi

echo "== extract =="
rm -rf "$ROOT/jdk"
mkdir -p "$ROOT/jdk"
tar xzf "$DL/jdk17.tar.gz" -C "$ROOT/jdk" --strip-components=1

rm -rf "$ROOT/sdk-step" "$SDK/cmdline-tools/latest"
mkdir -p "$ROOT/sdk-step" "$SDK/cmdline-tools"
if command -v unzip >/dev/null 2>&1; then
    unzip -q -o "$DL/cmdline-tools.zip" -d "$ROOT/sdk-step"
else
    ( cd "$ROOT/sdk-step" && "$ROOT/jdk/bin/jar" xf "$DL/cmdline-tools.zip" )
fi
mv "$ROOT/sdk-step/cmdline-tools" "$SDK/cmdline-tools/latest"

export JAVA_HOME="$ROOT/jdk"
export PATH="$JAVA_HOME/bin:$SDK/cmdline-tools/latest/bin:$PATH"

echo "== licenses + platform-34 + build-tools 34.0.0 =="
yes 2>/dev/null | sdkmanager --sdk_root="$SDK" --licenses >/dev/null 2>&1 || true
sdkmanager --sdk_root="$SDK" "platforms;android-34" "build-tools;34.0.0"

echo
echo "ready: JAVA_HOME=$JAVA_HOME  ANDROID_SDK_ROOT=$SDK"
echo "now run: ./build.sh"
