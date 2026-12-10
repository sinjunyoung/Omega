#!/usr/bin/env bash
set -u

PACKAGE=com.sinjunyoung.omni
APK=app/build/outputs/apk/debug/app-debug.apk
ROM=test/rom/omni_test.gba
OUT=test-output
mkdir -p "$OUT"

fail() {
    echo "SMOKE FAIL: $1"
    adb logcat -d > "$OUT/logcat.txt"
    grep -E "OmniLibretro|OmniCore|AndroidRuntime|FATAL|omni" "$OUT/logcat.txt" | tail -120
    adb exec-out screencap -p > "$OUT/failure.png" || true
    python3 test/screenshot-report.py "$OUT/failure.png" || true
    exit 1
}

adb install -r "$APK" || fail "install"
adb push "$ROM" /data/local/tmp/omni_test.gba || fail "push rom"
adb shell "run-as $PACKAGE mkdir -p files/roms" || fail "mkdir roms"
adb shell "cat /data/local/tmp/omni_test.gba | run-as $PACKAGE sh -c 'cat > files/roms/omni_test.gba'" || fail "copy rom"

adb logcat -c
adb shell am start -n "$PACKAGE/.MainActivity" --es omni.autoplay omni_test.gba || fail "start activity"

loaded=0
for _ in $(seq 1 90); do
    if adb logcat -d | grep -q "Loaded .*omni_test.gba"; then
        loaded=1
        break
    fi
    if adb logcat -d | grep -q "FATAL EXCEPTION"; then
        fail "crash"
    fi
    sleep 2
done
[ "$loaded" = 1 ] || fail "game did not load"

sleep 3
adb exec-out screencap -p > "$OUT/running-1.png"
sleep 1
adb exec-out screencap -p > "$OUT/running-2.png"

adb shell pidof "$PACKAGE" > /dev/null || fail "app died"
adb logcat -d > "$OUT/logcat.txt"

echo "::group::Omni log"
grep -E "OmniLibretro|OmniCore|AndroidRuntime|FATAL" "$OUT/logcat.txt" | tail -80
echo "::endgroup::"

python3 test/screenshot-report.py "$OUT/running-1.png" "$OUT/running-2.png"
echo "SMOKE PASS"
