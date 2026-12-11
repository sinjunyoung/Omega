cmake_minimum_required(VERSION 3.22.1)
project(omega_libretro C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(CMAKE_C_FLAGS_DEBUG "-O2 -g" CACHE STRING "" FORCE)
set(CMAKE_CXX_FLAGS_DEBUG "-O2 -g" CACHE STRING "" FORCE)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CHDR_WANT_TESTS OFF CACHE BOOL "" FORCE)
set(INSTALL_STATIC_LIBS OFF CACHE BOOL "" FORCE)
add_subdirectory(third_party/libchdr EXCLUDE_FROM_ALL)

add_library(omega_libretro SHARED
    libretro_host.cpp
    audio_output.cpp
    video_output.cpp
    time_stretch.cpp
    chd_reader.c
    chd_jni.cpp
)

target_include_directories(omega_libretro PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/libretro)

target_link_libraries(omega_libretro
    chdr-static
    android
    EGL
    GLESv3
    aaudio
    log
    dl
)

set(BUILD_QT_SDL OFF CACHE BOOL "" FORCE)
set(ENABLE_GDBSTUB OFF CACHE BOOL "" FORCE)
set(ENABLE_OGLRENDERER ON CACHE BOOL "" FORCE)
set(ENABLE_LTO_RELEASE OFF CACHE BOOL "" FORCE)
add_compile_definitions(MELONDS_GL_HEADER=<GLES3/gl32.h> EGL_EGLEXT_PROTOTYPES)
add_subdirectory(third_party/melonDS-android-lib EXCLUDE_FROM_ALL)

add_library(omega_melonds SHARED
    melonds/omega_melonds.cpp
    melonds/platform.cpp
)

target_include_directories(omega_melonds PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/libretro
    ${CMAKE_CURRENT_SOURCE_DIR}/melonds
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/melonDS-android-lib/src
)

target_link_libraries(omega_melonds core GLESv3 EGL log dl)
