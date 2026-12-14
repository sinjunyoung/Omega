#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
build="$(mktemp -d)"
source_dir="$here/melonDS-android-lib"

for patch in "$here"/*.patch; do
    if ! git -C "$source_dir" apply --reverse --check "$patch" 2>/dev/null; then
        git -C "$source_dir" apply "$patch"
    fi
done

cmake -S "$here/.." -B "$build" -G Ninja \
    -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_LATEST_HOME/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI="$abi" \
    -DANDROID_PLATFORM=android-26 \
    -DCMAKE_BUILD_TYPE=Release \
    -DOMEGA_CORE=melonds
cmake --build "$build" --target omega_melonds -j"$(nproc)"

library="$(find "$build" -name libomega_melonds.so | head -1)"
"$ANDROID_NDK_LATEST_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$library"
mkdir -p "$out"
zip -qj "$out/${abi}_libomega_melonds.so.zip" "$library"
ls -l "$library" "$out/${abi}_libomega_melonds.so.zip"
