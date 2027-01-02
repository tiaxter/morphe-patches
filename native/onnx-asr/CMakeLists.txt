# The JNI bridge to ONNX Runtime, with its headers in ONNX_RUNTIME_INCLUDE and its library in ONNX_RUNTIME_LIBRARY.
cmake_minimum_required(VERSION 3.22.1)
project(whatsposed_onnx_asr CXX)

add_library(onnx_asr_jni SHARED onnx_asr_jni.cpp)
target_compile_features(onnx_asr_jni PRIVATE cxx_std_17)
target_compile_options(onnx_asr_jni PRIVATE -fvisibility=hidden)
target_include_directories(onnx_asr_jni PRIVATE "${ONNX_RUNTIME_INCLUDE}")
target_link_libraries(onnx_asr_jni PRIVATE "${ONNX_RUNTIME_LIBRARY}")
target_link_options(onnx_asr_jni PRIVATE -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
