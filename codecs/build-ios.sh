#!/bin/sh
# Builds the codecs for iOS: build-ios.sh <iphoneos|iphonesimulator> <build folder>
# Leaves libcatcodecs-merged.a in the build folder. Gradle runs this.
set -eu

here="$(cd "$(dirname "$0")" && pwd)"
sdk="$1"
build="$2"

for tool in cmake ninja; do
  if ! command -v "$tool" >/dev/null; then
    echo "$tool is not installed. Run 'mise install', then start this build with mise." >&2
    exit 1
  fi
done

# Keep the version in sync with IPHONEOS_DEPLOYMENT_TARGET in the Xcode project.
target=arm64-apple-ios16.0
[ "$sdk" = iphoneos ] || target="$target-simulator"

# Xcode sets variables for its own target that would confuse the compilers here.
unset SDKROOT IPHONEOS_DEPLOYMENT_TARGET MACOSX_DEPLOYMENT_TARGET 2>/dev/null || true

cmake -S "$here" -B "$build" -G Ninja \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_SYSTEM_NAME=iOS \
  -DCMAKE_SYSTEM_PROCESSOR=arm64 \
  -DCMAKE_OSX_SYSROOT="$(xcrun --sdk "$sdk" --show-sdk-path)" \
  -DCMAKE_OSX_ARCHITECTURES=arm64 \
  -DCMAKE_OSX_DEPLOYMENT_TARGET=16.0 \
  -DCAT_TARGET="$target"
cmake --build "$build"
