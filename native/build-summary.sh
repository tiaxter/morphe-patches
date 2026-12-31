#!/usr/bin/env bash
# Builds the libraries of the "Voice message summary" patch, which are not in git: the release workflow runs this.
# Needs git, CMake, Ninja and ANDROID_HOME with an NDK (28 or newer).
set -euo pipefail

# v1.2.0
llama_commit=7b923e60af99239b876f33c192b736623ab573cf

root="$(cd "$(dirname "$0")/.." && pwd)"
build="$root/native/build/summary"
output="$root/patches/src/main/resources/whatsposed/summary/lib/arm64-v8a"

if [ -n "${NDK_VERSION:-}" ]; then
    ndk="$ANDROID_HOME/ndk/$NDK_VERSION"
else
    ndk="$ANDROID_HOME/ndk/$(ls "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/ndk" | sort -V | tail -1)"
fi

source="$build/llama.cpp"
if [ "$(git -C "$source" rev-parse HEAD 2>/dev/null)" != "$llama_commit" ]; then
    rm -rf "$source"
    git init -q "$source"
    git -C "$source" fetch -q --depth 1 https://github.com/ggml-org/llama.cpp "$llama_commit"
    git -C "$source" checkout -q FETCH_HEAD
fi

mkdir -p "$output"
# The second one is faster, on phones from about 2022 on. SummaryNative.kt chooses.
for variant in "summary_jni armv8.2-a+dotprod+fp16" "summary_i8mm_jni armv8.2-a+dotprod+fp16+i8mm"; do
    read -r library architecture <<< "$variant"
    cmake -S "$root/native/summary" -B "$build/$library" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DANDROID_STL=c++_static \
        -DCMAKE_BUILD_TYPE=Release \
        -DLLAMA_CPP_DIR="$source" -DGGML_CPU_ARM_ARCH="$architecture" -DSUMMARY_LIBRARY="$library"
    cmake --build "$build/$library" --target "$library"
    "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded \
        -o "$output/lib$library.so" "$build/$library/lib$library.so"
done

"$root/native/fetch-litert.sh"
