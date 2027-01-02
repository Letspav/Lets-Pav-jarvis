cmake_minimum_required(VERSION 3.31.6)
project(jarvis_llama_android LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LLAMA_SRC "${CMAKE_CURRENT_LIST_DIR}/../../third_party/llama.cpp")
if(NOT EXISTS "${LLAMA_SRC}/CMakeLists.txt")
    message(FATAL_ERROR "Pinned llama.cpp submodule is missing. Clone with --recurse-submodules.")
endif()

# Keep the Android package self-contained: link llama/ggml statically into the JNI
# shared library rather than requiring separate backend .so files at runtime.
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# Build portable Arm KleidiAI microkernels; llama.cpp selects only CPU-compatible kernels at runtime.
set(GGML_CPU_KLEIDIAI ON CACHE BOOL "" FORCE)
# Keep the generic arm64 baseline: KleidiAI performs runtime CPU-feature dispatch for safe fallback.
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)

add_subdirectory("${LLAMA_SRC}" llama-build)

add_library(jarvis-llama SHARED jarvis_llama_jni.cpp)
target_include_directories(jarvis-llama PRIVATE
    "${LLAMA_SRC}/include"
    "${LLAMA_SRC}/ggml/include")
target_link_libraries(jarvis-llama PRIVATE llama android log)
set_target_properties(jarvis-llama PROPERTIES
    LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/bin")
