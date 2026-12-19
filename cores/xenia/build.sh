#!/usr/bin/env bash
set -euo pipefail

# Xbox 360: Xenia Edge (has207/xenia-edge) as WizzardSK/xenia-libretro's libretro core, built as that
# repository's own CI builds it for Android: xenia-shader-cc built for the host first, which compiles the
# GPU shaders while the core is cross-built.

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/xenia"
repository="https://github.com/WizzardSK/xenia-libretro"
commit="c5adee84011d2275bfcac04d51c46c93d68b374f"
ndk_version="29.0.14206865"
api_level="28"

if [ "$abi" != "arm64-v8a" ]; then
    echo "Xenia only builds for arm64-v8a" >&2
    exit 1
fi

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
git -C "$source_dir" apply "$here/content-in-save-dir.patch"
git -C "$source_dir" apply "$here/config-folder.patch"
git -C "$source_dir" apply "$here/android-init.patch"
git -C "$source_dir" apply "$here/android-unwind.patch"
# Every submodule but the ones only other platforms use (as the core's own Android build does)
submodules="$(grep -oP '(?<=path = )(?!third_party\/(mesa|MoltenVK|SPIRV-Cross|DirectX-Headers|DirectXShaderCompiler|libusb)).+' "$source_dir/.gitmodules")"
for attempt in 1 2 3; do
    git -C "$source_dir" submodule update -q --init --depth 1 --jobs 8 $submodules && break
    [ "$attempt" = 3 ] && exit 1
    sleep 30
done

missing=()
command -v ninja >/dev/null || missing+=(ninja-build)
if [ "${#missing[@]}" -gt 0 ]; then
    sudo apt-get update -qq
    sudo apt-get install -y --no-install-recommends "${missing[@]}"
fi

sdk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
ndk="$sdk/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "$sdk/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi

# The Slang shader compiler and the data the core carries inside (game patches, the game list)
(cd "$source_dir" && python3 xenia-build.py slang && python3 xenia-build.py fetchdata)

host="$(mktemp -d)"
cmake -S "$source_dir" -B "$host" -G Ninja -DCMAKE_BUILD_TYPE=Release -DXENIA_ENABLE_LTO=OFF
ninja -C "$host" xenia-shader-cc
shader_cc="$(find "$host" -name xenia-shader-cc -type f | head -1)"

build="$source_dir/build-android"
rm -rf "$build"
(cd "$source_dir" && python3 -c "import importlib.util as u; s=u.spec_from_file_location('xb','xenia-build.py'); m=u.module_from_spec(s); s.loader.exec_module(m); m.generate_version_h('build-android')")
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="android-$api_level" \
    -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DXENIA_HOST_SHADER_CC="$shader_cc" \
    -DXENIA_ENABLE_LTO=OFF
ninja -C "$build" xenia-libretro

core="$(find "$build" -name xenia_edge_libretro_android.so | head -1)"
stage="$(mktemp -d)"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded -o "$stage/libomega_xenia.so" "$core"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_xenia.so.zip" libomega_xenia.so)
