cmake_minimum_required(VERSION 3.22.1)
project(omega_libretro C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_compile_options(-O2)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(CHDR_WANT_TESTS OFF CACHE BOOL "" FORCE)
set(INSTALL_STATIC_LIBS OFF CACHE BOOL "" FORCE)
add_subdirectory(third_party/libchdr EXCLUDE_FROM_ALL)

add_library(omega_libretro SHARED
    libretro_host.cpp
    audio_output.cpp
    video_output.cpp
    shader_chain.cpp
    time_stretch.cpp
    chd_reader.c
    chd_jni.cpp
    zstd_jni.cpp
    state_file.cpp
    vulkan_bridge.cpp
    third_party/volk/volk.c
)

add_library(omega_tmpfile SHARED tmpfile_shim.c)
target_link_options(omega_tmpfile PRIVATE "-Wl,-z,global")

add_library(omega_netfs SHARED netfs_shim.c)
target_compile_options(omega_netfs PRIVATE -U_FORTIFY_SOURCE)
target_link_options(omega_netfs PRIVATE "-Wl,-z,global")
target_link_libraries(omega_netfs PRIVATE log)

add_dependencies(omega_libretro omega_tmpfile omega_netfs)

target_compile_definitions(omega_libretro PRIVATE VK_USE_PLATFORM_ANDROID_KHR VK_NO_PROTOTYPES)

target_include_directories(omega_libretro PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}/libretro
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/volk
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/libchdr/deps/zstd-1.6.0
)

target_link_libraries(omega_libretro
    chdr-static
    zstd
    android
    EGL
    GLESv3
    nativewindow
    aaudio
    mediandk
    log
    dl
    z
)

if(ANDROID_ABI STREQUAL "arm64-v8a")
    add_subdirectory(third_party/libadrenotools)
    target_link_libraries(omega_libretro adrenotools)
    target_compile_definitions(omega_libretro PRIVATE OMEGA_ADRENOTOOLS)
endif()
