cmake_minimum_required(VERSION 3.22.1)
project(stagemic_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(DSP_CORE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../dsp_core)

add_library(stagemic_native SHARED
    OboeAudioEngine.cpp
    jni_bridge.cpp
    ${DSP_CORE_DIR}/src/DspChain.cpp
)

target_include_directories(stagemic_native PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${DSP_CORE_DIR}/include
    ${DSP_CORE_DIR}/src
)

find_package(oboe REQUIRED CONFIG)

target_compile_options(stagemic_native PRIVATE -O3 -Wall -Wextra)

target_link_libraries(stagemic_native
    log
    android
    oboe::oboe
)
