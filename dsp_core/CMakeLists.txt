cmake_minimum_required(VERSION 3.22.1)
project(stagemic_dsp_core LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(stagemic_dsp_core STATIC
    src/DspChain.cpp
)

target_include_directories(stagemic_dsp_core
    PUBLIC ${CMAKE_CURRENT_SOURCE_DIR}/include
    PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/src
)

if(MSVC)
    target_compile_options(stagemic_dsp_core PRIVATE /O2)
else()
    target_compile_options(stagemic_dsp_core PRIVATE -O3 -ffast-math -Wall -Wextra)
endif()

option(STAGEMIC_BUILD_TESTS "Build standalone C++ DSP tests" OFF)
if(STAGEMIC_BUILD_TESTS)
    enable_testing()
    add_executable(dsp_core_test tests/dsp_core_test.cpp)
    target_link_libraries(dsp_core_test PRIVATE stagemic_dsp_core)
    target_include_directories(dsp_core_test PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/src)
    add_test(NAME dsp_core_test COMMAND dsp_core_test)
endif()
