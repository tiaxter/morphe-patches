#!/usr/bin/env bash
# Rebuilds the prebuilt libtinyasr_jni.so files bundled with the patches.
# Needs ANDROID_HOME with the NDK and CMake below, and Rust 1.85 or newer.
set -euo pipefail

: "${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}"
ndk="$ANDROID_HOME/ndk/${NDK_VERSION:-28.2.13676358}"
cmake_bin="$ANDROID_HOME/cmake/${CMAKE_VERSION:-3.22.1}/bin"
root="$(cd "$(dirname "$0")/.." && pwd)"
build="$root/native/build"
output="$root/patches/src/main/resources/whatsposed/tinyasr/lib"

for abi in arm64-v8a armeabi-v7a x86_64; do
    "$cmake_bin/cmake" -S "$root/native" -B "$build/$abi" -G Ninja \
        -DCMAKE_MAKE_PROGRAM="$cmake_bin/ninja" \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-28 \
        -DCMAKE_BUILD_TYPE=RelWithDebInfo
    "$cmake_bin/cmake" --build "$build/$abi"
    mkdir -p "$output/$abi"
    "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip --strip-unneeded \
        -o "$output/$abi/libtinyasr_jni.so" "$build/$abi/tinyasr/libtinyasr_jni.so"
done
