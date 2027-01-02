#!/usr/bin/env bash
# Builds the libraries of the "Parakeet transcription" and "Cohere and GigaAM transcription" patches, which are not in git: the release workflow runs this.
# Needs curl, CMake, Ninja and ANDROID_HOME with an NDK (28 or newer).
set -euo pipefail

version=v2.0.4
libraries_sha256=f173fd0253aba5a2258816a72dc2789e34f9a7ac27d29994e347adb9bdfe7305
header_sha256=584fab7e0a2e5efc2655fcf181f5949bf2fb506fbec0994c042cdf57b3ed277b
# The version of ONNX Runtime in these libraries
runtime_version=v1.28.2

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

# The bridge to ONNX Runtime alone, for the models that sherpa-onnx does not run
runtime="$build/onnxruntime"
rm -rf "$runtime"
mkdir -p "$runtime"
while read -r sha256 name; do
    curl -fsSL --retry 5 -o "$runtime/$name" \
        "https://raw.githubusercontent.com/microsoft/onnxruntime/$runtime_version/include/onnxruntime/core/session/$name"
    echo "$sha256  $runtime/$name" | sha256sum -c -
done <<'HEADERS'
b69a133143c0da61782b2b02cc8a620d21ac139231fd211719776d10385135c1 onnxruntime_c_api.h
c6bf005e4063b7db911d0a6b030452bcb9d4fc5e87530a39d94c4a5fcd311b61 onnxruntime_cxx_api.h
97f960b1bc4a372918893ef4c77102dee725ccfce0d76607f4570b03e7e28325 onnxruntime_cxx_inline.h
db86df0f846b8d3bdbf429a5c76c5805293196575ca3c475878612591cd18e51 onnxruntime_ep_c_api.h
5ce3b054e798eced8d14f5b86e98692fd33470463f96194ce0700a2d53dd8721 onnxruntime_error_code.h
88b242845d25981633a0bbd1c148e273cf8bfb016ea3f57c4af41a06530f72b0 onnxruntime_float16.h
HEADERS
cmake -S "$root/native/onnx-asr" -B "$build/onnx-asr" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
    -DCMAKE_BUILD_TYPE=Release -DONNX_RUNTIME_INCLUDE="$runtime" \
    -DONNX_RUNTIME_LIBRARY="$sherpa/jniLibs/arm64-v8a/libonnxruntime.so"
cmake --build "$build/onnx-asr"

strip="$(echo "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip)"
"$strip" --strip-unneeded -o "$output/libparakeet_jni.so" "$build/jni/libparakeet_jni.so"
"$strip" --strip-unneeded -o "$output/libonnx_asr_jni.so" "$build/onnx-asr/libonnx_asr_jni.so"
for library in libonnxruntime.so libsherpa-onnx-c-api.so; do
    "$strip" --strip-unneeded -o "$output/$library" "$sherpa/jniLibs/arm64-v8a/$library"
done
