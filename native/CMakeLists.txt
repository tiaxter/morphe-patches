cmake_minimum_required(VERSION 3.22.1)
project(whatsposed_native CXX)

add_subdirectory(tinyasr)
target_sources(tinyasr_jni PRIVATE "${CMAKE_CURRENT_LIST_DIR}/live_jni.cpp")
