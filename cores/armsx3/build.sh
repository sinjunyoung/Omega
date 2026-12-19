#!/usr/bin/env bash
set -euo pipefail

# ARMSX3 (ARMSX2/ARMSX3, RPCS3 for Android) made a libretro core with WizzardSK/rpcs3-libretro's
# libretro layer. The layer's folder (rpcs3/libretro) and its Vulkan context code (VKLibretro.*) are
# taken from rpcs3-libretro as they are; armsx3-libretro.patch is everything changed on top of the
# two: the layer's hooks merged into ARMSX3's own renderer, pad thread and fault handling, the
# dialog callbacks ARMSX3 still asks for, Vulkan bound to the frontend's driver, and the
# armsx3_libretro target (android/CMakeLists.txt).
#
# LLVM is built from ARMSX3's submodule, as ARMSX3's own CI does: a first build takes hours. With
# ccache on the PATH (the Cores workflow keeps its cache) a later one takes a fraction of that.

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/armsx3"
repository="https://github.com/ARMSX2/ARMSX3"
commit="2833f8ecadb88b2962e9f06745d9d585f031370c"
libretro_dir="$here/rpcs3-libretro"
libretro_repository="https://github.com/WizzardSK/rpcs3-libretro"
libretro_commit="b21dfcafec286cf0919e2bc59611ac50cf091c1a"
# librashader's header only (ARMSX3's ios/scripts/build-librashader-ios.sh pins it); the upscaler
# loads the library at run time and Omega ships none, so that upscaler is simply not offered
librashader_commit="87e8a97b50516d997defeaa168173dcd185d4022"
ndk_version="29.0.14206865"
cmake_version="3.30.5"
api_level="29"

if [ "$abi" != "arm64-v8a" ]; then
    echo "ARMSX3 only builds for arm64-v8a" >&2
    exit 1
fi

retry() {
    for attempt in 1 2 3; do
        "$@" && return 0
        [ "$attempt" = 3 ] && return 1
        sleep 30
    done
}

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
retry git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
# build-ffmpeg/ is ffmpeg built at configure (android/ffmpeg.cmake); the workflow caches it
git -C "$source_dir" clean -qfdx -e build-ffmpeg
retry git -C "$source_dir" submodule update -q --init --recursive --depth 1 --jobs 8

if [ ! -d "$libretro_dir/.git" ]; then
    git init -q "$libretro_dir"
    git -C "$libretro_dir" remote add origin "$libretro_repository"
fi
retry git -C "$libretro_dir" fetch -q --depth 1 origin "$libretro_commit"
git -C "$libretro_dir" checkout -q --force FETCH_HEAD
rm -rf "$source_dir/rpcs3/libretro"
cp -r "$libretro_dir/rpcs3/libretro" "$source_dir/rpcs3/libretro"
cp "$libretro_dir/rpcs3/Emu/RSX/VK/VKLibretro.h" "$libretro_dir/rpcs3/Emu/RSX/VK/VKLibretro.cpp" "$source_dir/rpcs3/Emu/RSX/VK/"
git -C "$source_dir" apply "$here/armsx3-libretro.patch"

if [ ! -d "$source_dir/3rdparty/librashader/.git" ]; then
    git init -q "$source_dir/3rdparty/librashader"
fi
retry git -C "$source_dir/3rdparty/librashader" fetch -q --depth 1 https://github.com/SnowflakePowered/librashader.git "$librashader_commit"
git -C "$source_dir/3rdparty/librashader" checkout -q --force FETCH_HEAD

sdk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
ndk="$sdk/ndk/$ndk_version"
if [ ! -d "$ndk" ] || [ ! -x "$sdk/cmake/$cmake_version/bin/cmake" ]; then
    # yes dies of SIGPIPE once sdkmanager is done reading, which pipefail would take for a failure of the
    # install and end this script on (as ARMSX3's own CI, which installs the same two, lets it pass)
    yes 2>/dev/null | "$sdk/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" "cmake;$cmake_version" >/dev/null || true
fi
if [ ! -d "$ndk" ] || [ ! -x "$sdk/cmake/$cmake_version/bin/cmake" ]; then
    echo "NDK $ndk_version or CMake $cmake_version is not installed" >&2
    exit 1
fi
cmake_bin="$sdk/cmake/$cmake_version/bin"
export PATH="$cmake_bin:$PATH"

(cd "$source_dir" && bash android/stamp-git-version.sh)

launcher=()
if command -v ccache >/dev/null; then
    launcher=(-DCMAKE_C_COMPILER_LAUNCHER=ccache -DCMAKE_CXX_COMPILER_LAUNCHER=ccache)
    ccache --zero-stats >/dev/null || true
fi

# The options of ARMSX3's android/configure.sh, for the libretro core
build="${ARMSX3_BUILD_DIR:-$here/build-$abi}"
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="android-$api_level" \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_MAKE_PROGRAM="$cmake_bin/ninja" \
    "${launcher[@]}" \
    -DUSE_NATIVE_INSTRUCTIONS=OFF \
    -DUSE_SDL=OFF \
    -DUSE_SYSTEM_SDL=OFF \
    -DUSE_GAMEMODE=OFF \
    -DUSE_SYSTEM_LIBUSB=OFF \
    -DUSE_SYSTEM_CURL=OFF \
    -DUSE_SYSTEM_OPENCV=OFF \
    -DUSE_SYSTEM_FFMPEG=OFF \
    -DUSE_SYSTEM_ZLIB=ON \
    -DUSE_DISCORD_RPC=OFF \
    -DUSE_FAUDIO=OFF \
    -DUSE_LIBEVDEV=OFF \
    -DWITH_LLVM=ON \
    -DBUILD_LLVM=ON \
    -DSTATIC_LINK_LLVM=ON \
    -DUSE_LTO=OFF \
    -DASMJIT_NO_SHM_OPEN=ON \
    -DARMSX3_ENABLE_ZEROFG=OFF \
    -DARMSX3_LIBRETRO=ON \
    -DARMSX3_LIBRETRO_SOURCE_COMMIT="${commit::7}"

# The libretro sources and the emulator's files the patch changed first: their objects need only
# LLVM's generated headers, not LLVM, so a mistake in them fails here in minutes rather than after
# LLVM has been built
mapfile -t early < <(ninja -C "$build" -t targets all |
    sed -n 's/^\(.*\(armsx3_libretro\.dir\/.*\|rpcs3_emu\.dir\/\(RSX\/VK\/\(VKPresent\|VKGSRender\|VKLibretro\|VKCommandStream\|vk_android_loader\|vkutils\/\(instance\|device\|swapchain\)\)\|RSX\/Core\/RSXDisplayEngine\|Cell\/Modules\/cellSaveData\)\.cpp\.o\)\): .*/\1/p')
if [ "${#early[@]}" -gt 0 ]; then
    ninja -C "$build" "${early[@]}"
fi
ninja -C "$build" armsx3_libretro

if command -v ccache >/dev/null; then
    ccache --show-stats || true
fi

core="$(find "$build" -name libarmsx3_libretro.so | head -1)"
stage="$(mktemp -d)"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded -o "$stage/libomega_armsx3.so" "$core"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_armsx3.so.zip" libomega_armsx3.so)
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -d "$stage/libomega_armsx3.so" | grep NEEDED || true
ls -l "$stage/libomega_armsx3.so" "$out/${abi}_libomega_armsx3.so.zip"
