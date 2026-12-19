#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/armsx2"
repository="https://github.com/ARMSX2/ARMSX2"
commit="c0346fd71e5ded7833b31010f0b0d05f530c708a"
ndk_version="29.0.14206865"
api_level="28"

if [ "$abi" != "arm64-v8a" ]; then
    echo "ARMSX2 only builds for arm64-v8a" >&2
    exit 1
fi

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
git -C "$source_dir" apply "$here/microvu-shutdown-once.patch"
git -C "$source_dir" apply "$here/vm-shutdown-on-unload.patch"
git -C "$source_dir" apply "$here/fast-forward-limiter.patch"
git -C "$source_dir" apply "$here/folder-memory-card.patch"
git -C "$source_dir" apply "$here/game-frames.patch"
git -C "$source_dir" apply "$here/settings-layers-on-unload.patch"

ndk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "${ANDROID_SDK_ROOT:-$ANDROID_HOME}/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi

deps="$(mktemp -d)"
deps_build="$(mktemp -d)"
(cd "$deps_build" && ANDROID_NDK="$ndk" ANDROID_ABI="$abi" ANDROID_API="$api_level" \
    bash "$source_dir/.github/workflows/scripts/android/build-dependencies.sh" "$deps")

build="$(mktemp -d)"
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DCMAKE_BUILD_TYPE=Release \
    -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM="android-$api_level" \
    -DANDROID_STL=c++_static \
    -DCMAKE_PREFIX_PATH="$deps" \
    -DCMAKE_FIND_ROOT_PATH="$deps" \
    -DENABLE_LIBRETRO=ON \
    -DENABLE_QT_UI=OFF \
    -DENABLE_SDL_FRONTEND=OFF \
    -DENABLE_GSRUNNER=OFF \
    -DENABLE_TESTS=OFF \
    -DENABLE_RECOMPILER_TEST_HOOKS=OFF \
    -DENABLE_SETCAP=OFF \
    -DUSE_BACKTRACE=OFF \
    -DX11_API=OFF \
    -DWAYLAND_API=OFF \
    -DDISABLE_ADVANCE_SIMD=TRUE \
    -DCMAKE_DISABLE_PRECOMPILE_HEADERS=ON
cmake --build "$build" --target armsx2_libretro -j"$(nproc)"

stage="$(mktemp -d)"
cp "$(find "$build" -name 'armsx2_libretro*.so' | head -n 1)" "$stage/libomega_armsx2.so"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$stage/libomega_armsx2.so"
mkdir -p "$stage/system/pcsx2"
cp -r "$source_dir/bin/resources" "$stage/system/pcsx2/resources"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_armsx2.so.zip" libomega_armsx2.so system)
ls -l "$stage/libomega_armsx2.so" "$out/${abi}_libomega_armsx2.so.zip"
