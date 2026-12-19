#!/usr/bin/env bash
set -euo pipefail

abi="$1"
out="$(realpath -m "$2")"
here="$(cd "$(dirname "$0")" && pwd)"
source_dir="$here/mkxp-z"
repository="https://github.com/white-axe/mkxp-z"
commit="cef67ec40cf3440a9fa6bb17c552f0f8d9a543e8"
ndk="${ANDROID_NDK_LATEST_HOME}"
tools="$(mktemp -d)"

case "$abi" in
    arm64-v8a)
        triple="aarch64-linux-android21"
        cpu_family="aarch64"
        cpu="aarch64"
        ;;
    x86_64)
        triple="x86_64-linux-android21"
        cpu_family="x86_64"
        cpu="x86_64"
        ;;
    *)
        echo "Unsupported ABI $abi" >&2
        exit 1
        ;;
esac

sudo apt-get update
sudo apt-get install -y git curl build-essential automake libtool zip universal-ctags ruby meson ninja-build cmake

if [ ! -d "$source_dir/.git" ]; then
    git init -q "$source_dir"
    git -C "$source_dir" remote add origin "$repository"
fi
git -C "$source_dir" fetch -q --depth 1 origin "$commit"
git -C "$source_dir" checkout -q --force FETCH_HEAD
git -C "$source_dir" apply "$here/text-input.patch"
git -C "$source_dir" apply "$here/input-ex-names.patch"
git -C "$source_dir" apply "$here/path-cache.patch"
git -C "$source_dir" apply "$here/ruby18-escapes.patch"
cp "$here/physfs-legacy-names.patch" "$source_dir/subprojects/packagefiles/"
python3 "$here/gen_cp949.py" "$source_dir/subprojects/packagefiles/physfs/src/physfs_cp949.h"
sed -i 's/^    end-of-diff-files.patch$/    physfs-legacy-names.patch,\n    end-of-diff-files.patch/' "$source_dir/subprojects/physfs.wrap"
grep -q physfs-legacy-names.patch "$source_dir/subprojects/physfs.wrap"

curl -sSLo "$tools/wasi-sdk.tar.gz" https://github.com/WebAssembly/wasi-sdk/releases/download/wasi-sdk-30/wasi-sdk-30.0-x86_64-linux.tar.gz
mkdir "$tools/wasi-sdk"
tar -xzf "$tools/wasi-sdk.tar.gz" -C "$tools/wasi-sdk" --strip-components=1
curl -sSLo "$tools/binaryen.tar.gz" https://github.com/WebAssembly/binaryen/releases/download/version_126/binaryen-version_126-x86_64-linux.tar.gz
mkdir "$tools/binaryen"
tar -xzf "$tools/binaryen.tar.gz" -C "$tools/binaryen" --strip-components=1

(cd "$source_dir/libretro" && make -j"$(nproc)" WASI_SDK="$tools/wasi-sdk" WASM_OPT="$tools/binaryen/bin/wasm-opt")

bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
cat > "$tools/cross.toml" <<EOF
[binaries]
c = ['$bin/clang', '--target=$triple']
cpp = ['$bin/clang++', '--target=$triple']
ar = '$bin/llvm-ar'
strip = '$bin/llvm-strip'
cmake = 'cmake'

[host_machine]
system = 'android'
cpu_family = '$cpu_family'
cpu = '$cpu'
endian = 'little'

[cmake]
CMAKE_SYSTEM_PROCESSOR = '$cpu'
EOF

build="$source_dir/build-$abi"
rm -rf "$build"
(cd "$source_dir" && meson setup "$build" --cross-file "$tools/cross.toml" --buildtype release -Db_lto=true -Dlibretro=true -Dlibretro_save_states=true)
ninja -C "$build"

stage="$(mktemp -d)"
cp "$build/mkxp-z_libretro.so" "$stage/libomega_mkxpz.so"
"$bin/llvm-strip" --strip-unneeded "$stage/libomega_mkxpz.so"

mkdir -p "$out"
(cd "$stage" && zip -qr "$out/${abi}_libomega_mkxpz.so.zip" libomega_mkxpz.so)
ls -l "$stage/libomega_mkxpz.so" "$out/${abi}_libomega_mkxpz.so.zip"
