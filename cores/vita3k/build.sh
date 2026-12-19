#!/usr/bin/env bash
set -euo pipefail

# Vita3K Plus (nckstwrt/Vita3K-Plus, the all-enhancements branch: its game fixes and speed-ups on Vita3K)
# made a libretro core with WizzardSK/vita3k-libretro's libretro layer: libretro/ is that layer's
# folder, vita3k.patch the changes to Vita3K's own files it needs, merged with Plus's.

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/vita3k"
repository="https://github.com/nckstwrt/Vita3K-Plus"
commit="5581fb1151451fbedc64265d01742483908b87b4"
ndk_version="29.0.14206865"

if [ "$abi" != "arm64-v8a" ]; then
    echo "Vita3K only builds for arm64-v8a" >&2
    exit 1
fi

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
git -C "$source_dir" clean -qfdx -e external
git -C "$source_dir" submodule update -q --init --recursive --depth 1 --jobs 8
rm -rf "$source_dir/vita3k/libretro"
cp -r "$here/libretro" "$source_dir/vita3k/libretro"
git -C "$source_dir" apply "$here/vita3k.patch"
# psvpfstools' parser, a submodule of a submodule: asks the core for a title's files that are not on the disk
git -C "$source_dir/external/psvpfstools/psvpfsparser" checkout -q -- .
git -C "$source_dir/external/psvpfstools/psvpfsparser" apply "$here/psvpfsparser.patch"

sdk="${ANDROID_SDK_ROOT:-$ANDROID_HOME}"
ndk="$sdk/ndk/$ndk_version"
if [ ! -d "$ndk" ]; then
    yes | "$sdk/cmdline-tools/latest/bin/sdkmanager" "ndk;$ndk_version" >/dev/null
fi
export ANDROID_NDK_HOME="$ndk"
# Boost, curl and OpenSSL come from vcpkg (vcpkg.json), built when CMake configures; the binary
# cache keeps them between runs
export VCPKG_ROOT="${VCPKG_ROOT:-${VCPKG_INSTALLATION_ROOT:?VCPKG_ROOT or VCPKG_INSTALLATION_ROOT must be set}}"
export VCPKG_DEFAULT_BINARY_CACHE="${VCPKG_DEFAULT_BINARY_CACHE:-$HOME/.cache/omega-vcpkg}"
mkdir -p "$VCPKG_DEFAULT_BINARY_CACHE"

build="$(mktemp -d)"
cmake -S "$source_dir" -B "$build" -G Ninja \
    -DCMAKE_SYSTEM_NAME=Android -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-28 \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON -DCMAKE_BUILD_TYPE=Release -DBUILD_LIBRETRO=ON
cmake --build "$build" --target vita3k_libretro -j"$(nproc)"

core="$(find "$build" -name vita3k_libretro.so | head -1)"
stage="$(mktemp -d)"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded -o "$stage/libomega_vita3k.so" "$core"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_vita3k.so.zip" libomega_vita3k.so)
mkdir -p "$out/symbols"
cp "$core" "$out/symbols/libomega_vita3k.so"
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -n "$core" | grep "Build ID" || true
"$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -d "$stage/libomega_vita3k.so" | grep NEEDED || true
if [ -f "$here/addresses.txt" ]; then
    "$ndk"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-addr2line -f -C -i -e "$core" $(cat "$here/addresses.txt")
fi
ls -l "$stage/libomega_vita3k.so" "$out/${abi}_libomega_vita3k.so.zip"
