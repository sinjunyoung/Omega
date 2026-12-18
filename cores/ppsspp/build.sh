#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/ppsspp"

git -C "$source_dir" submodule update --init --recursive --depth 1 -- \
    libretro/libretro-common \
    ext/armips ext/glslang ext/SPIRV-Cross ext/rapidjson ext/miniupnp ext/zstd \
    ext/cpu_features ext/rcheevos ext/libchdr ext/libadrenotools ext/OpenXR-SDK \
    ext/lua ext/freetype ext/nanosvg ext/aemu_postoffice

for patch in "$here"/*.patch; do
    if ! git -C "$source_dir" apply --reverse --check "$patch" 2>/dev/null; then
        git -C "$source_dir" apply "$patch"
    fi
done

"$ANDROID_NDK_LATEST_HOME/ndk-build" -C "$source_dir/libretro/jni" \
    APP_ABI="$abi" APP_PLATFORM=android-26 APP_CFLAGS="-DPNG_ARM_NEON_OPT=0" APP_CPPFLAGS="-frtti -fexceptions -DPNG_ARM_NEON_OPT=0" -j"$(nproc)"

stage="$(mktemp -d)"
cp "$source_dir/libretro/libs/$abi/libretro.so" "$stage/libomega_ppsspp.so"
"$ANDROID_NDK_LATEST_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$stage/libomega_ppsspp.so"
mkdir -p "$stage/system/PPSSPP"
cp -r "$source_dir/assets/." "$stage/system/PPSSPP/"
rm -rf "$stage/system/PPSSPP/debugger"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_ppsspp.so.zip" libomega_ppsspp.so system)
ls -l "$stage/libomega_ppsspp.so" "$out/${abi}_libomega_ppsspp.so.zip"
