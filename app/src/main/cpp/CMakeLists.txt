cmake_minimum_required(VERSION 3.22.1)
project(omega_libretro CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(omega_libretro SHARED
    libretro_host.cpp
    audio_output.cpp
    video_output.cpp
)

target_include_directories(omega_libretro PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/libretro)

target_link_libraries(omega_libretro
    android
    aaudio
    log
    dl
)
