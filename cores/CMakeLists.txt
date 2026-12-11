cmake_minimum_required(VERSION 3.22.1)
project(omega_cores C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_compile_options(-O2)

set(OMEGA_LIBRETRO_INCLUDE ${CMAKE_CURRENT_SOURCE_DIR}/../app/src/main/cpp/libretro)

set(OMEGA_CORE "" CACHE STRING "Core to build; empty builds every core")

foreach(core melonds)
    if(OMEGA_CORE STREQUAL "" OR OMEGA_CORE STREQUAL core)
        add_subdirectory(${core})
    endif()
endforeach()
