#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/fbneo"

"$ANDROID_NDK_LATEST_HOME/ndk-build" -C "$source_dir/src/burner/libretro/jni" \
    APP_ABI="$abi" APP_PLATFORM=android-21 GIT_VERSION=unknown -j"$(nproc)"

stage="$(mktemp -d)"
cp "$source_dir/src/burner/libretro/libs/$abi/libretro.so" "$stage/libomega_fbneo.so"
"$ANDROID_NDK_LATEST_HOME"/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip --strip-unneeded "$stage/libomega_fbneo.so"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_fbneo.so.zip" libomega_fbneo.so)
ls -l "$stage/libomega_fbneo.so" "$out/${abi}_libomega_fbneo.so.zip"
