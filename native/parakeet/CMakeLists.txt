# The JNI bridge to sherpa-onnx, whose headers and libraries are in SHERPA_ONNX_DIR.
cmake_minimum_required(VERSION 3.22.1)
project(whatsposed_parakeet CXX)

add_library(parakeet_jni SHARED parakeet_jni.cpp)
target_compile_features(parakeet_jni PRIVATE cxx_std_17)
target_compile_options(parakeet_jni PRIVATE -fvisibility=hidden)
target_include_directories(parakeet_jni PRIVATE "${SHERPA_ONNX_DIR}/include")
target_link_libraries(parakeet_jni PRIVATE "${SHERPA_ONNX_DIR}/jniLibs/arm64-v8a/libsherpa-onnx-c-api.so")
target_link_options(parakeet_jni PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384
    # libsherpa-onnx-c-api.so needs ONNX Runtime, which is only there on the phone
    -Wl,--allow-shlib-undefined)
