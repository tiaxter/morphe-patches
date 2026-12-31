#!/usr/bin/env bash
# Downloads the libraries of LiteRT-LM, by Google, for the "Voice message summary" patch. They are not in git.
# Called by build-summary.sh. The version is also in gradle/libs.versions.toml and GpuState.kt.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
output="$root/patches/src/main/resources/whatsposed/summary/lib/arm64-v8a"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$output"

while read -r sha256 path; do
    file="$work/$(basename "$path")"
    curl -fsSL --retry 5 -o "$file" "https://dl.google.com/android/maven2/com/google/ai/edge/$path"
    echo "$sha256  $file" | sha256sum -c -
    unzip -qo -j "$file" 'jni/arm64-v8a/*.so' -d "$output"
done << 'END'
d1a875b6087d9eacbc9bc08a8e516f3a4165184ab65b0a31cb4dfc22f086650b litertlm/litertlm-android/0.21.0/litertlm-android-0.21.0.aar
65caeba494f78e7e7181a708eb670a4cd8ac7366b4e136e5f0ffbe1f0ce9aff4 litert/litert-ynnpack/2.5.0/litert-ynnpack-2.5.0.aar
9556fb717c5b250be58ec49ddfc7f8e50b987ebc085ccaa11ee0a05b57a77cd6 litert/litert-gpu/2.5.0/litert-gpu-2.5.0.aar
END
