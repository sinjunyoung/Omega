set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(BUILD_QT_SDL OFF CACHE BOOL "" FORCE)
set(ENABLE_GDBSTUB OFF CACHE BOOL "" FORCE)
set(ENABLE_OGLRENDERER ON CACHE BOOL "" FORCE)
set(ENABLE_LTO_RELEASE OFF CACHE BOOL "" FORCE)
add_compile_definitions(MELONDS_GL_HEADER=<GLES3/gl32.h> EGL_EGLEXT_PROTOTYPES)
add_subdirectory(melonDS-android-lib EXCLUDE_FROM_ALL)

add_library(omega_melonds SHARED
    src/omega_melonds.cpp
    src/platform.cpp
)

target_include_directories(omega_melonds PRIVATE
    ${OMEGA_LIBRETRO_INCLUDE}
    ${CMAKE_CURRENT_SOURCE_DIR}/src
    ${CMAKE_CURRENT_SOURCE_DIR}/melonDS-android-lib/src
)

target_link_libraries(omega_melonds core GLESv3 EGL log dl)
