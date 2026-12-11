#!/usr/bin/env bash
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$HERE/../.."
CORE="$(readlink -f "${1:?usage: game_check.sh <core.so> <rom> <out-prefix> [system-dir]}")"
ROM="$(readlink -f "${2:?rom}")"
OUT="$(readlink -f "$(dirname "${3:?out-prefix}")")/$(basename "$3")"
SYSTEM_DIR="$(readlink -f "${4:-$(mktemp -d)}")"
JNI_INCLUDE="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(which java)")")")}/include"
SRC="$ROOT/app/src/main/cpp"
BIN="${GAME_CHECK_BIN:-/tmp/omega_game_check}"
if [ ! -x "$BIN" ] || [ -n "$REBUILD" ]; then
    g++ -std=c++17 -O2 -I"$HERE/stubs" -I"$JNI_INCLUDE" -I"$JNI_INCLUDE/linux" -I"$SRC/libretro" \
        "$SRC/libretro_host.cpp" "$SRC/audio_output.cpp" "$SRC/video_output.cpp" "$SRC/time_stretch.cpp" \
        "$HERE/android_stubs.cpp" "$HERE/game_check.cpp" -lEGL -lGLESv2 -ldl -o "$BIN"
fi
WORK="$(mktemp -d)"
mkdir -p "$WORK/save"
cd "$WORK"
EGL_PLATFORM=surfaceless OMEGA_OFFSCREEN_PRESENT=1 "$BIN" "$CORE" "$ROM" "$OUT" "$SYSTEM_DIR"
