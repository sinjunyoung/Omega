#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/cemu"
repository="https://github.com/WizzardSK/cemu-libretro"
commit="e901dc58d3a0eb26cffc1d50c456cecd3cd0cddd"
ndk_version="29.0.14206865"
api_level="28"

if [ "$abi" != "arm64-v8a" ]; then
    echo "Cemu only builds for arm64-v8a" >&2
    exit 1
fi

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
git -C "$source_dir" apply "$here/static-data-mutex.patch"
git -C "$source_dir" apply "$here/keep-state-on-deinit.patch"
# vcpkg needs its history for the builtin baseline, the rest can be shallow.
git -C "$source_dir" submodule update -q --init --recursive --depth 1 \
    dependencies/ZArchive dependencies/Vulkan-Headers dependencies/imgui \
    dependencies/xbyak_aarch64 dependencies/cemu_graphic_packs
git -C "$source_dir" submodule update -q --init dependencies/vcpkg

missing=()
for tool in nasm autoconf automake libtool pkg-config ninja; do
    command -v "$tool" >/dev/null || missing+=("$tool")
done
if [ "${#missing[@]}" -gt 0 ]; then
    sudo apt-get update -qq
    sudo apt-get install -y --no-install-recommends nasm autoconf automake libtool pkg-config ninja-build
fi

ndk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "${ANDROID_SDK_ROOT:-$ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi

# The vcpkg ports are built with vcpkg's own android toolchain, which finds the
# NDK through these; CC/CXX would send openssl's makefile to the host compiler.
export ANDROID_NDK_HOME="$ndk"
export ANDROID_NDK_ROOT="$ndk"
export VCPKG_ROOT="$source_dir/dependencies/vcpkg"
export VCPKG_DEFAULT_BINARY_CACHE="${VCPKG_DEFAULT_BINARY_CACHE:-$HOME/.cache/omega-vcpkg}"
mkdir -p "$VCPKG_DEFAULT_BINARY_CACHE"
unset CC CXX VCPKG_FORCE_SYSTEM_BINARIES
bash "$VCPKG_ROOT/bootstrap-vcpkg.sh" -disableMetrics

build="$(mktemp -d)"
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="android-$api_level" \
    -DANDROID_STL=c++_static \
    -DVCPKG_TARGET_TRIPLET=arm64-android \
    -DVCPKG_HOST_TRIPLET=x64-linux \
    -DENABLE_LIBRETRO=ON \
    -DENABLE_BLUEZ=OFF \
    -DENABLE_FERAL_GAMEMODE=OFF \
    -DENABLE_WAYLAND=OFF \
    -DENABLE_DISCORD_RPC=OFF
cmake --build "$build" --target cemu_libretro -j"$(nproc)"

library="$source_dir/bin/cemu_libretro.so"
stage="$(mktemp -d)"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded -o "$stage/libomega_cemu.so" "$library"
mkdir -p "$stage/system/Cemu/gameProfiles" "$stage/system/Cemu/resources"
cp -r "$source_dir/bin/gameProfiles/default" "$stage/system/Cemu/gameProfiles/default"
cp -r "$source_dir/bin/resources/sharedFonts" "$stage/system/Cemu/resources/sharedFonts"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_cemu.so.zip" libomega_cemu.so system)
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -n "$library" | grep "Build ID" || true
if [ -f "$here/addresses.txt" ]; then
    "$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-addr2line -f -C -i -e "$library" $(cat "$here/addresses.txt")
fi
ls -l "$stage/libomega_cemu.so" "$out/${abi}_libomega_cemu.so.zip"
