cmake_minimum_required(VERSION 3.22.1)
project(cadi_llama C CXX)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)
include(FetchContent)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE ON CACHE BOOL "" FORCE)
# Snapdragon 865 and newer: ARMv8.2 with dot product and fp16
set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)

FetchContent_Declare(
    llama
    GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
    GIT_TAG 0a78c1a33c0ad28446f8ae33df7dde43aa2d6901
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(llama)

add_library(cadi_llama SHARED cadi_llama.cpp)
target_compile_options(cadi_llama PRIVATE -Wno-deprecated-declarations)
target_link_libraries(cadi_llama llama ggml)
if(ANDROID)
    target_link_libraries(cadi_llama android log)
    # No debug data in the app; it made this library eight times larger.
    target_link_options(cadi_llama PRIVATE -Wl,--strip-all)
endif()
