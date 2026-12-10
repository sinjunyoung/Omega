#!/usr/bin/env bash
set -u

PACKAGE=com.sinjunyoung.omega
APK=app/build/outputs/apk/debug/app-debug.apk
ROM=test/rom/omega_test.zip
OUT=test-output
mkdir -p "$OUT"

fail() {
    echo "SMOKE FAIL: $1"
    adb logcat -d > "$OUT/logcat.txt"
    grep -E "OmegaLibretro|OmegaCore|OmegaCores|OmegaGame|OmegaInput|OmegaLibrary|AndroidRuntime|FATAL" "$OUT/logcat.txt" | tail -120
    adb exec-out screencap -p > "$OUT/failure.png" || true
    python3 test/screenshot-report.py "$OUT/failure.png" || true
    exit 1
}

adb install -r "$APK" || fail "install"
adb push "$ROM" /data/local/tmp/omega_test.zip || fail "push rom"
adb shell "run-as $PACKAGE mkdir -p files/roms" || fail "mkdir roms"
adb shell "cat /data/local/tmp/omega_test.zip | run-as $PACKAGE sh -c 'cat > files/roms/omega_test.zip'" || fail "copy rom"

adb logcat -c
adb shell am start -n "$PACKAGE/.MainActivity" --es omega.autoplay omega_test.zip || fail "start activity"

loaded=0
for _ in $(seq 1 150); do
    if adb logcat -d | grep -q "Loaded .*omega_test.gba"; then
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

(
    for _ in $(seq 1 12); do
        adb shell input gamepad keyevent --longpress KEYCODE_BUTTON_B
    done
) > "$OUT/input.txt" 2>&1 &
PRESS_PID=$!
sleep 2
for i in 1 2 3 4 5 6; do
    adb exec-out screencap -p > "$OUT/button-a-$i.png"
    sleep 0.3
done
cp "$OUT/button-a-1.png" "$OUT/button-a.png"
wait "$PRESS_PID"
echo "::group::input command output"
cat "$OUT/input.txt"
echo "::endgroup::"
sleep 1
adb exec-out screencap -p > "$OUT/button-released.png"

adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 4
adb exec-out screencap -p > "$OUT/landscape.png"

adb shell settings put system user_rotation 0
sleep 2
adb shell input keyevent KEYCODE_BACK
sleep 4
adb exec-out screencap -p > "$OUT/library.png"

adb shell pidof "$PACKAGE" > /dev/null || fail "app died"
adb logcat -d > "$OUT/logcat.txt"
grep -q "OmegaLibrary: omega_test.zip: code=OMEG" "$OUT/logcat.txt" || fail "library did not identify the test ROM header"

echo "::group::Omega log"
grep -E "OmegaLibretro|OmegaCore|OmegaCores|OmegaGame|OmegaInput|OmegaLibrary|AndroidRuntime|FATAL" "$OUT/logcat.txt" | tail -80
echo "::endgroup::"

python3 test/screenshot-report.py "$OUT/running-1.png" "$OUT/running-2.png" "$OUT/button-a.png" "$OUT/landscape.png" "$OUT/library.png"
python3 test/screenshot-check.py white "$OUT/running-1.png" || fail "box not white before input"
grep -E "OmegaInput" "$OUT/logcat.txt" | head -20
python3 test/screenshot-check.py yellow "$OUT"/button-a-*.png || fail "gamepad A did not reach the core"
python3 test/screenshot-check.py white "$OUT/button-released.png" || fail "gamepad A stuck"
echo "SMOKE PASS"
