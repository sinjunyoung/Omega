#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/azahar-rf"
ndk_version="29.0.14206865"

git -C "$source_dir" submodule update --init --recursive --depth 1

for patch in "$here"/*.patch; do
    if ! git -C "$source_dir" apply --reverse --check "$patch" 2>/dev/null; then
        git -C "$source_dir" apply "$patch"
    fi
done

ndk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "${ANDROID_SDK_ROOT:-$ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi

build="$(mktemp -d)"
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DENABLE_LIBRETRO=ON \
    -DENABLE_OPENGL=OFF \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM=android-21 \
    -DANDROID_STL=c++_static \
    -DCITRA_WARNINGS_AS_ERRORS=OFF
cmake --build "$build" --target citra_libretro -j"$(nproc)"

stage="$(mktemp -d)"
cp "$(find "$build" -name azahar_libretro_android.so -o -name azahar_libretro.so | head -n 1)" "$stage/libomega_azahar_rf.so"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$stage/libomega_azahar_rf.so"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_azahar_rf.so.zip" libomega_azahar_rf.so)
ls -l "$stage/libomega_azahar_rf.so" "$out/${abi}_libomega_azahar_rf.so.zip"
