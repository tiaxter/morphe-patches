# llama.cpp with only what a summary needs, linked into one library. LLAMA_CPP_DIR is its source.
cmake_minimum_required(VERSION 3.22.1)
project(whatsposed_summary C CXX)

set(BUILD_SHARED_LIBS OFF)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(LLAMA_BUILD_COMMON OFF)
set(GGML_NATIVE OFF)
# The threads of ggml are enough, and OpenMP would be one more library to ship
set(GGML_OPENMP OFF)
set(GGML_LLAMAFILE OFF)
add_subdirectory("${LLAMA_CPP_DIR}" llama EXCLUDE_FROM_ALL)

set(SUMMARY_LIBRARY summary_jni CACHE STRING "Name of the library")
add_library(${SUMMARY_LIBRARY} SHARED summary_jni.cpp)
target_compile_features(${SUMMARY_LIBRARY} PRIVATE cxx_std_17)
target_compile_options(${SUMMARY_LIBRARY} PRIVATE -fvisibility=hidden)
target_link_libraries(${SUMMARY_LIBRARY} PRIVATE llama)
if (ANDROID)
    target_link_libraries(${SUMMARY_LIBRARY} PRIVATE log)
endif ()
target_link_options(${SUMMARY_LIBRARY} PRIVATE
    -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,-z,max-page-size=16384)
