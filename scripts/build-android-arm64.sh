#!/usr/bin/env bash
# Build Xash3D VR Source for Android (arm64-v8a)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
SOURCE_ENGINE_DIR="${SOURCE_ENGINE_DIR:-$PROJECT_DIR/source_engine}"

ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-$(ls -d $ANDROID_HOME/ndk/29* 2>/dev/null | head -1)}"
if [[ -z "$ANDROID_NDK_ROOT" ]]; then
  echo "ERROR: NDK 29+ not found."
  exit 1
fi
export ANDROID_NDK_ROOT

echo "=== Cloning Source engine ==="
if [[ ! -d "$SOURCE_ENGINE_DIR/.git" ]]; then
  rm -rf "$SOURCE_ENGINE_DIR"
  git clone --branch sourcevr --depth 1 https://github.com/nillerusr/source-engine.git "$SOURCE_ENGINE_DIR"
fi

echo "=== Entering $SOURCE_ENGINE_DIR ==="
cd "$SOURCE_ENGINE_DIR"

if grep -q "armeabi-v7a-hard" scripts/build-android-armv7a.sh 2>/dev/null; then
  sed -i 's/armeabi-v7a-hard/arm64-v8a/g' scripts/build-android-armv7a.sh
fi

echo "=== Running Source waf build ==="
chmod +x scripts/build-android-armv7a.sh
./scripts/build-android-armv7a.sh

echo "=== Copying APK ==="
mkdir -p "$PROJECT_DIR/src/android/app/build/outputs/apk/arm64-v8a/debug"
find "$SOURCE_ENGINE_DIR" -name "*.apk" -type f | while read apk; do
  echo "Copying $apk"
  cp "$apk" "$PROJECT_DIR/src/android/app/build/outputs/apk/arm64-v8a/debug/" || true
done

echo "=== Done ==="
ls -la "$PROJECT_DIR/src/android/app/build/outputs/apk/arm64-v8a/debug/" || true