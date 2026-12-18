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
(cd "$source_dir" && ANDROID_NDK="$ndk" JOBS="$(nproc)" sh tools/native/android-libretro.sh "omega-${commit::7}")

stage="$(mktemp -d)"
cp "$source_dir/build/package/hakux-lr-omega-${commit::7}-android-arm64/hakux-lr_libretro_android.so" "$stage/libomega_hakux.so"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_hakux.so.zip" libomega_hakux.so)
ls -l "$stage/libomega_hakux.so" "$out/${abi}_libomega_hakux.so.zip"
