#!/usr/bin/env bash
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$HERE/../.."
CORE="$(readlink -f "${1:?usage: run.sh <libretro core .so> [rom]}")"
ROM="$(readlink -f "${2:-$ROOT/test/rom/omega_test.gba}")"
JNI_INCLUDE="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(which java)")")")}/include"
SRC="$ROOT/app/src/main/cpp"
WORK="$(mktemp -d)"
mkdir -p "$WORK/sys" "$WORK/save"
g++ -std=c++17 -O1 -g -I"$HERE/stubs" -I"$JNI_INCLUDE" -I"$JNI_INCLUDE/linux" -I"$SRC/libretro" \
    "$SRC/libretro_host.cpp" "$SRC/audio_output.cpp" "$SRC/video_output.cpp" "$SRC/time_stretch.cpp" \
    "$HERE/android_stubs.cpp" "$HERE/harness.cpp" -lEGL -lGLESv2 -ldl -o "$WORK/harness"
cd "$WORK"
EGL_PLATFORM=surfaceless "$WORK/harness" "$CORE" "$ROM"
