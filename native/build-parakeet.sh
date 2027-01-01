#!/usr/bin/env bash
# Builds the libraries of the "Parakeet transcription" patch, which are not in git: the release workflow runs this.
# Needs curl, CMake, Ninja and ANDROID_HOME with an NDK (28 or newer).
set -euo pipefail

version=v2.0.4
libraries_sha256=f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305
header_sha256=584fab7e0a2e5efc2655fcf181f5949bf2fb506fbec0994c042cdf57b3ed277b

root="$(cd "$(dirname "$0")/.." && pwd)"
build="$root/native/build/parakeet"
output="$root/patches/src/main/resources/whatsposed/parakeet/lib/arm64-v8a"

if [ -n "${NDK_VERSION:-}" ]; then
    ndk="$ANDROID_HOME/ndk/$NDK_VERSION"
else
    ndk="$ANDROID_HOME/ndk/$(ls "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/ndk" | sort -V | tail -1)"
fi

# sherpa-onnx with ONNX Runtime, as its authors build them
sherpa="$build/sherpa-onnx"
rm -rf "$sherpa"
mkdir -p "$sherpa/include/sherpa-onnx/c-api" "$output"
curl -fsSL --retry 5 -o "$sherpa/libraries.tar.bz2" \
    "https://github.com/k2-fsa/sherpa-onnx/releases/download/$version/sherpa-onnx-$version-android.tar.bz2"
echo "$libraries_sha256  $sherpa/libraries.tar.bz2" | sha256sum -c -
header="$sherpa/include/sherpa-onnx/c-api/c-api.h"
curl -fsSL --retry 5 -o "$header" \
    "https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/$version/sherpa-onnx/c-api/c-api.h"
echo "$header_sha256  $header" | sha256sum -c -
tar -xjf "$sherpa/libraries.tar.bz2" -C "$sherpa" ./jniLibs/arm64-v8a

cmake -S "$root/native/parakeet" -B "$build/jni" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DSHERPA_ONNX_DIR="$sherpa"
cmake --build "$build/jni"

strip="$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip)"
"$strip" --strip-unneeded -o "$output/libparakeet_jni.so" "$build/jni/libparakeet_jni.so"
for library in libonnxruntime.so libsherpa-onnx-c-api.so; do
    "$strip" --strip-unneeded -o "$output/$library" "$sherpa/jniLibs/arm64-v8a/$library"
done
