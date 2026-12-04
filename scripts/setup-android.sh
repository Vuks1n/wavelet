#!/usr/bin/env bash
# Sets up a Linux box (GitHub Codespace, devcontainer, plain Ubuntu) to build Wavelet:
# Android SDK (platform 35, build-tools 35.0.0), local.properties, and the Gradle wrapper.
# Safe to run more than once.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/android-sdk}"
GRADLE_VERSION="8.11.1"
TOOLS_ZIP="commandlinetools-linux-11076708_latest.zip"

need() { command -v "$1" >/dev/null 2>&1; }

if ! need unzip || ! need curl; then
  sudo apt-get update -y && sudo apt-get install -y unzip curl
fi

if ! need java; then
  echo "Java is missing. Install JDK 17 or 21 (for example: sudo apt-get install -y openjdk-17-jdk) and run this again." >&2
  exit 1
fi

# Android command-line tools
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "Installing Android command-line tools into $SDK"
  tmp="$(mktemp -d)"
  curl -fsSL "https://dl.google.com/android/repository/$TOOLS_ZIP" -o "$tmp/tools.zip"
  unzip -q "$tmp/tools.zip" -d "$tmp"
  mkdir -p "$SDK/cmdline-tools"
  rm -rf "$SDK/cmdline-tools/latest"
  mv "$tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rm -rf "$tmp"
fi
export PATH="$SDK/cmdline-tools/latest/bin:$SDK/platform-tools:$PATH"

yes | sdkmanager --sdk_root="$SDK" --licenses >/dev/null || true
sdkmanager --sdk_root="$SDK" "platform-tools" "platforms;android-35" "build-tools;35.0.0"

echo "sdk.dir=$SDK" > "$ROOT/local.properties"

# Gradle wrapper (generated in an empty folder so it doesn't need to configure the Android project)
if [ ! -f "$ROOT/gradlew" ]; then
  tmp="$(mktemp -d)"
  if need gradle; then
    GRADLE=gradle
  else
    echo "Downloading Gradle $GRADLE_VERSION"
    curl -fsSL "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" -o "$tmp/gradle.zip"
    unzip -q "$tmp/gradle.zip" -d "$tmp"
    GRADLE="$tmp/gradle-$GRADLE_VERSION/bin/gradle"
  fi
  mkdir -p "$tmp/w" && touch "$tmp/w/settings.gradle"
  (cd "$tmp/w" && "$GRADLE" wrapper --gradle-version "$GRADLE_VERSION" -q)
  cp -r "$tmp/w/gradlew" "$tmp/w/gradlew.bat" "$tmp/w/gradle" "$ROOT/"
  rm -rf "$tmp"
fi
chmod +x "$ROOT/gradlew"

echo
echo "Ready. Build the APK with:"
echo "  ./gradlew assembleDebug"
echo "Output: app/build/outputs/apk/debug/app-debug.apk"
