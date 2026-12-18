#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/hakux"
repository="https://github.com/portare-ch/hakuX-lr"
commit="fab4aacd7533f6c3d284305dde1e20946465287e"
ndk_version="29.0.14206865"

if [ "$abi" != "arm64-v8a" ]; then
    echo "hakuX-lr only builds for arm64-v8a" >&2
    exit 1
fi

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD

ndk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "${ANDROID_SDK_ROOT:-$ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi

(cd "$source_dir" && python3 tools/native/linux-deps.py)

deps="$source_dir/build/deps"
build="$(mktemp -d)"
cmake -S "$source_dir/native" -B "$build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_CXX_SCAN_FOR_MODULES=OFF \
    -DNC_DEPS="$deps" -DHAKUX_FEX_DIR="$deps/fex" \
    -DHAKUX_BUILD_TESTS=OFF -DHAKUX_BUILD_LIBRETRO=ON -DHAKUX_DSP_JIT=OFF \
    -DHAKUX_VERSION="omega-${commit::7}"
cmake --build "$build" --target hakux_libretro -j"$(nproc)"

stage="$(mktemp -d)"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip -o "$stage/libomega_hakux.so" "$build/hakux-lr_libretro_android.so"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_hakux.so.zip" libomega_hakux.so)
mkdir -p "$out/symbols"
cp "$build/hakux-lr_libretro_android.so" "$out/symbols/libomega_hakux.so"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -n "$build/hakux-lr_libretro_android.so" | grep "Build ID" || true
if [ -f "$here/addresses.txt" ]; then
    "$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-addr2line -f -C -i -e "$build/hakux-lr_libretro_android.so" $(cat "$here/addresses.txt")
fi
ls -l "$stage/libomega_hakux.so" "$out/${abi}_libomega_hakux.so.zip"
