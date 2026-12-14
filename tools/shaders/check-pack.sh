#!/usr/bin/env bash
set -u
PACK=${1:?glsl-shaders checkout}
HERE=$(cd "$(dirname "$0")" && pwd)
WORK=${2:-/tmp/omega-shader-check}
mkdir -p "$WORK/build" "$WORK/specs" "$WORK/out"
cp "$HERE/../../app/src/main/cpp/shader_chain.cpp" "$HERE/../../app/src/main/cpp/shader_chain.h" "$HERE/harness.cpp" "$WORK/build/"
cp "$HERE/log_stub.h" "$WORK/build/log.h"
g++ -std=c++17 -O1 -I"$WORK/build" "$WORK/build/harness.cpp" "$WORK/build/shader_chain.cpp" -o "$WORK/harness" -lEGL -lGLESv2 || exit 1
ok=0
failed=0
while read -r preset; do
    id=$(echo "${preset#"$PACK"/}" | tr '/ ' '__')
    if python3 "$HERE/spec.py" "$preset" "$WORK/specs/$id.spec" 2>/dev/null \
        && timeout 25 "$WORK/harness" "$WORK/specs/$id.spec" "$WORK/out/$id.ppm" 3 640 480 2>&1 | grep -q OK; then
        ok=$((ok + 1))
    else
        failed=$((failed + 1))
        echo "FAIL ${preset#"$PACK"/}"
    fi
done < <(find "$PACK" -name "*.glslp" | sort)
echo "ok=$ok failed=$failed"
