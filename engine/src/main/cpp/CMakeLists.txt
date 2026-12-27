cmake_minimum_required(VERSION 3.22.1)
project(morsa7z C CXX ASM)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(SEVENZIP_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/7zip ABSOLUTE)
if(NOT EXISTS ${SEVENZIP_DIR}/CPP)
    message(FATAL_ERROR "7-Zip sources are missing. Run: git submodule update --init")
endif()

include(sevenzip_sources.cmake)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    list(APPEND SEVENZIP_SOURCES ${SEVENZIP_DIR}/Asm/arm64/LzmaDecOpt.S)
    set_source_files_properties(${SEVENZIP_DIR}/C/LzmaDec.c PROPERTIES COMPILE_DEFINITIONS Z7_LZMA_DEC_OPT)
endif()

add_library(morsa7z SHARED ${SEVENZIP_SOURCES} sevenzip_jni.cpp)

# The codecs are unusably slow without optimization, even in debug builds.
target_compile_options(morsa7z PRIVATE -O2 -w)
set_source_files_properties(sevenzip_jni.cpp PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra")

target_compile_definitions(morsa7z PRIVATE NDEBUG _REENTRANT _FILE_OFFSET_BITS=64 _LARGEFILE_SOURCE Z7_EXTERNAL_CODECS)
target_include_directories(morsa7z PRIVATE ${SEVENZIP_DIR}/CPP)
target_link_options(morsa7z PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/exports.map)
