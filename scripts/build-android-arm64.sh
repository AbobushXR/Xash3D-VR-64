#!/usr/bin/env bash
# Build Xash3D VR for Android (arm64-v8a)
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"

# NDK path — требуем 29+
ANDROID_NDK_ROOT="${ANDROID_NDK_ROOT:-$(ls -d $ANDROID_HOME/ndk/29* 2>/dev/null | head -1)}"
if [[ -z "$ANDROID_NDK_ROOT" ]]; then
  echo "ERROR: NDK 29+ not found. Set ANDROID_NDK_ROOT or install it."
  exit 1
fi

# Toolchain
TOOLCHAIN="$ANDROID_NDK_ROOT/toolchains/llvm/prebuilt/*/bin"
export PATH="$TOOLCHAIN:$PATH"

# Target — arm64-v8a
TARGET_ARCH="arm64-v8a"
ANDROID_PLATFORM="android-21"

# Configure with waf, passing target
cd "$PROJECT_DIR"
mkdir -p build
cd build
unset CFLAGS CXXFLAGS
cmake .. \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_ROOT/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$TARGET_ARCH" \
  -DANDROID_PLATFORM="$ANDROID_PLATFORM" \
  -DCMAKE_BUILD_TYPE=Release

# Build
ninja -j$(nproc)
