#!/usr/bin/env bash
set -u

PACKAGE=com.sinjunyoung.omega
APK=app/build/outputs/apk/debug/app-debug.apk
ROM=test/rom/omega_test.zip
OUT=test-output
mkdir -p "$OUT"

warn() {
    echo "::warning::SMOKE WARN: $1"
}

fail() {
    echo "SMOKE FAIL: $1"
    adb logcat -d > "$OUT/logcat.txt"
    grep -E "OmegaLibretro|OmegaCore|OmegaCores|OmegaGame|OmegaInput|OmegaLibrary|OmegaUpdate|AndroidRuntime|FATAL" "$OUT/logcat.txt" | tail -120
    adb exec-out screencap -p > "$OUT/failure.png" || true
    shots="$OUT/failure.png"
    for extra in menu.png menu-save.png menu-exit.png library.png; do
        [ -f "$OUT/$extra" ] && shots="$shots $OUT/$extra"
    done
    python3 test/screenshot-report.py $shots || true
    exit 1
}

echo "::group::native symbols"
NM=$(ls "$ANDROID_HOME"/ndk/*/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-nm 2>/dev/null | head -1)
unzip -l "$APK" | grep "\.so"
unzip -o -q "$APK" "lib/x86_64/libomega_libretro.so" -d "$OUT/apk" && [ -n "$NM" ] && "$NM" -D --defined-only "$OUT/apk/lib/x86_64/libomega_libretro.so" | grep -E "Java_|omega_chd" || true
echo "::endgroup::"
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
sleep 2
adb exec-out screencap -p > "$OUT/menu.png"
adb shell input keyevent KEYCODE_DPAD_DOWN
sleep 0.5
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 2
adb exec-out screencap -p > "$OUT/menu-save.png"
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 3
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
    adb shell input keyevent KEYCODE_DPAD_DOWN
done
sleep 0.5
adb exec-out screencap -p > "$OUT/menu-exit.png"
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 4
adb exec-out screencap -p > "$OUT/library.png"
states=$(adb shell run-as "$PACKAGE" ls -R files/states 2>&1)
echo "states: $states"
echo "$states" | grep -q "slot1.state" || fail "save state was not written"
# Auto save is off by default: closing the game must not write the auto slot
echo "$states" | grep -q "auto.state" && fail "auto save state was written with Auto save off (the default)"

adb shell pidof "$PACKAGE" > /dev/null || fail "app died"
adb logcat -d > "$OUT/logcat.txt"
header=0
for _ in $(seq 1 60); do
    if adb logcat -d | grep -q "OmegaLibrary: omega_test.zip: code=OMEG"; then
        header=1
        break
    fi
    sleep 2
done
adb logcat -d > "$OUT/logcat.txt"
[ "$header" = 1 ] || fail "library did not read the test ROM header"

# The app log goes to files/logs while the app has no access to shared storage.
logs=$(adb shell "run-as $PACKAGE find files/logs -name '*.log.txt' -size +0" 2>&1)
echo "app logs: $logs"
echo "$logs" | grep -q "\.log\.txt" || fail "app log file was not written (internal storage)"

# In-game save: the test ROM wrote "OMG1" to cartridge SRAM when A was held, and closing the game must have left it
# in the .srm file. Without save states (no auto load), the next run must get it back: the ROM then draws a magenta
# square in the top left corner.
saves=$(adb shell run-as "$PACKAGE" ls files/saves 2>&1)
echo "saves: $saves"
srm=$(echo "$saves" | tr -d '\r' | grep "\.srm$" | head -1)
[ -n "$srm" ] || fail "in-game save (.srm) was not written when the game was closed"
mark=$(adb shell run-as "$PACKAGE" head -c 4 "files/saves/$srm" 2>&1)
echo "srm mark: $mark"
[ "$mark" = "OMG1" ] || fail "in-game save does not hold what the game wrote"
adb shell run-as "$PACKAGE" rm -rf files/states
adb logcat -c
adb shell am start -S -n "$PACKAGE/.MainActivity" --es omega.autoplay omega_test.zip || fail "restart for save check"
reloaded=0
for _ in $(seq 1 90); do
    if adb logcat -d | grep -q "Loaded .*omega_test.gba"; then
        reloaded=1
        break
    fi
    if adb logcat -d | grep -q "FATAL EXCEPTION"; then
        fail "crash on save check"
    fi
    sleep 2
done
[ "$reloaded" = 1 ] || fail "game did not load for the save check"
sleep 4
adb exec-out screencap -p > "$OUT/save-loaded.png"
python3 test/screenshot-check.py magenta "$OUT/save-loaded.png" || fail "in-game save was not loaded back into the game"
adb shell am force-stop "$PACKAGE"

# Start and close the game 10 times in one process (debug hook omega.cycles: each start runs 3 s, then the game closes):
# every load, run and unload is on the one core thread, and the next start waits behind the last close.
echo "::group::Start and close 10 times"
adb logcat -c
adb shell am start -S -n "$PACKAGE/.MainActivity" --es omega.autoplay omega_test.zip --ei omega.cycles 10 || fail "start cycles"
cycled=0
for _ in $(seq 1 150); do
    log=$(adb logcat -d)
    if echo "$log" | grep -q "FATAL EXCEPTION"; then
        adb logcat -d > "$OUT/logcat-cycles.txt"
        fail "crash while starting and closing the game"
    fi
    if [ "$(echo "$log" | grep -c "Cycle: closed")" -ge 10 ]; then
        cycled=1
        break
    fi
    sleep 2
done
sleep 3
adb logcat -d > "$OUT/logcat-cycles.txt"
grep -E "Cycle:|Game state|Game closed|OmegaCoreThread|not the core thread" "$OUT/logcat-cycles.txt" | tail -60
[ "$cycled" = 1 ] || fail "the game was not started and closed 10 times ($(grep -c "Cycle: closed" "$OUT/logcat-cycles.txt") closes)"
loads=$(grep -c "Loaded .*omega_test.gba" "$OUT/logcat-cycles.txt")
closes=$(grep -c "Game closed in" "$OUT/logcat-cycles.txt")
echo "cycles: $loads loads, $closes closes"
[ "$loads" -ge 10 ] || fail "only $loads of 10 starts loaded the game"
[ "$closes" -ge 10 ] || fail "only $closes of 10 closes finished"
grep -q "not the core thread" "$OUT/logcat-cycles.txt" && fail "a core-thread call was made on another thread"
adb shell pidof "$PACKAGE" > /dev/null || fail "app died after the start and close cycles"
adb shell am force-stop "$PACKAGE"
echo "::endgroup::"

echo "::group::Omega log"
grep -E "OmegaLibretro|OmegaCore|OmegaCores|OmegaGame|OmegaInput|OmegaLibrary|OmegaUpdate|AndroidRuntime|FATAL" "$OUT/logcat.txt" | tail -80
echo "::endgroup::"

adb shell mkdir -p /sdcard/Roms/GBA/sub /sdcard/Roms/Empty || fail "mkdir sdcard"
adb push test/rom/omega_test.gba "/sdcard/Roms/GBA/sub/Omega Folder Test (J).gba" || fail "push folder rom"
adb push test/rom/omega_test.zip /sdcard/Roms/omega_zip_copy.zip || fail "push folder zip"
adb shell "echo not a rom > /sdcard/Roms/readme.txt"
adb shell mkdir -p /sdcard/Roms/Disc
for disc in test/rom/disc/*; do
    adb push "$disc" /sdcard/Roms/Disc/ > /dev/null || fail "push $disc"
done
adb shell mkdir -p /sdcard/Roms/SFC
adb shell "dd if=/dev/zero of='/sdcard/Roms/SFC/Super Mario World (USA).sfc' bs=1024 count=64" 2>/dev/null || fail "dummy sfc"
adb shell "dd if=/dev/zero of='/sdcard/Roms/SFC/Legend of Zelda, The - A Link to the Past (USA).sfc' bs=1024 count=64" 2>/dev/null || fail "dummy sfc 2"
adb shell appops set "$PACKAGE" MANAGE_EXTERNAL_STORAGE allow || fail "grant storage"
adb shell am force-stop "$PACKAGE"
adb logcat -c
adb shell am start -n "$PACKAGE/.MainActivity" --es omega.addSource /sdcard/Roms || fail "start with folder"
scanned=0
for _ in $(seq 1 60); do
    if adb logcat -d | grep -q "OmegaLibrary: scan done"; then
        scanned=1
        break
    fi
    if adb logcat -d | grep -q "FATAL EXCEPTION"; then
        fail "crash during folder scan"
    fi
    sleep 2
done
[ "$scanned" = 1 ] || fail "folder scan did not finish"
sleep 3
adb exec-out screencap -p > "$OUT/library-folder.png"
adb logcat -d > "$OUT/logcat-folder.txt"
grep -E "OmegaLibrary|OmegaThumbs" "$OUT/logcat-folder.txt" | tail -20
grep -q "OmegaLibrary: scan done: 9 roms" "$OUT/logcat-folder.txt" || fail "folder scan should find 9 roms (bin behind cue excluded)"
grep -q "omega_ps1.cue: code=SLPS01234" "$OUT/logcat-folder.txt" || fail "PS1 cue serial"
grep -q "omega_ps1_chd.chd: code=SLPS01234" "$OUT/logcat-folder.txt" || fail "PS1 CHD serial"
grep -q "omega_psp.iso: code=ULJM05001" "$OUT/logcat-folder.txt" || fail "PSP ISO serial"
grep -q "omega_psp_chd.chd: code=ULJM05001" "$OUT/logcat-folder.txt" || fail "PSP CHD serial"
grep -q "Super Mario World (USA).sfc: .*Super Mario World (USA) (NAME)" "$OUT/logcat-folder.txt" || fail "SFC file name match"
thumbs=0
for _ in $(seq 1 30); do
    if adb logcat -d | grep -q "OmegaThumbs: downloaded: SNES/"; then
        thumbs=1
        break
    fi
    sleep 2
done
[ "$thumbs" = 1 ] || warn "box art was not downloaded (network)"
sleep 4
adb exec-out screencap -p > "$OUT/library-boxart.png"
grep -E "OmegaCores" "$OUT/logcat-folder.txt" | tail -5
adb shell input tap 60 133
sleep 3
adb exec-out screencap -p > "$OUT/folder-open.png"
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 1
adb shell input keyevent KEYCODE_DPAD_LEFT
sleep 1
adb exec-out screencap -p > "$OUT/folder-focus.png"
adb shell input keyevent KEYCODE_BACK
sleep 2
adb shell input keyevent KEYCODE_DPAD_RIGHT
sleep 1
adb exec-out screencap -p > "$OUT/home-focus.png"
grep -q "Omega Folder Test (J).gba: code=OMEG" "$OUT/logcat-folder.txt" || fail "sub folder ROM not identified by header"

# Broken files among the games: each is skipped (logged) or listed, and the scan still ends with the good ones found.
echo "::group::Scan with broken ROMs"
adb shell mkdir -p /sdcard/Roms/Broken || fail "mkdir broken"
adb shell "dd if=/dev/urandom of=/sdcard/Roms/Broken/broken.zip bs=1024 count=8" 2>/dev/null || fail "broken zip"
adb shell "printf 'MComprHD' > /sdcard/Roms/Broken/broken.chd && dd if=/dev/urandom bs=1024 count=4 >> /sdcard/Roms/Broken/broken.chd" 2>/dev/null || fail "broken chd"
adb shell "dd if=/dev/zero of=/sdcard/Roms/Broken/broken.iso bs=100 count=1" 2>/dev/null || fail "broken iso"
adb shell "printf 'FILE \"missing.bin\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n' > /sdcard/Roms/Broken/broken.cue" || fail "broken cue"
adb shell "printf 'x' > /sdcard/Roms/Broken/broken.gba" || fail "broken gba"
adb shell "dd if=/dev/urandom of=/sdcard/Roms/Broken/broken.7z bs=1024 count=2" 2>/dev/null || fail "broken 7z"
adb shell am force-stop "$PACKAGE"
adb logcat -c
adb shell am start -n "$PACKAGE/.MainActivity" --es omega.addSource /sdcard/Roms || fail "start with broken roms"
broken_scanned=0
for _ in $(seq 1 60); do
    if adb logcat -d | grep -q "OmegaLibrary: scan done"; then
        broken_scanned=1
        break
    fi
    if adb logcat -d | grep -q "FATAL EXCEPTION"; then
        adb logcat -d > "$OUT/logcat-broken.txt"
        fail "crash scanning a folder with broken ROMs"
    fi
    sleep 2
done
adb logcat -d > "$OUT/logcat-broken.txt"
grep -E "OmegaLibrary|scan failed|skipped" "$OUT/logcat-broken.txt" | tail -30
[ "$broken_scanned" = 1 ] || fail "the scan with broken ROMs did not finish"
found=$(grep -o "OmegaLibrary: scan done: [0-9]* roms" "$OUT/logcat-broken.txt" | tail -1 | grep -o "[0-9]*" | head -1)
echo "scan with broken ROMs: ${found:-?} roms"
[ -n "$found" ] && [ "$found" -ge 9 ] || fail "the scan with broken ROMs lost good games (${found:-none} roms, 9 expected at least)"
sleep 3
adb shell pidof "$PACKAGE" > /dev/null || fail "app died after scanning broken ROMs"
echo "::endgroup::"

# With access to shared storage the app log goes to /Omega/logs, where the user can open it.
shared_logs=$(adb shell 'ls -l /sdcard/Omega/logs' 2>&1)
echo "shared logs: $shared_logs"
latest=$(adb shell 'ls -t /sdcard/Omega/logs/*.log.txt' 2>/dev/null | tr -d '\r' | head -1)
[ -n "$latest" ] || fail "app log file was not written to /sdcard/Omega/logs"
adb shell "grep -q OmegaLibrary '$latest'" || fail "app log file in /sdcard/Omega/logs has no app lines"

python3 test/screenshot-report.py "$OUT/running-1.png" "$OUT/running-2.png" "$OUT/button-a.png" "$OUT/landscape.png" "$OUT/menu.png" "$OUT/menu-save.png" "$OUT/menu-exit.png" "$OUT/library.png" "$OUT/library-folder.png" "$OUT/library-boxart.png" "$OUT/folder-open.png" "$OUT/folder-focus.png" "$OUT/home-focus.png"
python3 test/screenshot-check.py white "$OUT/running-1.png" || fail "box not white before input"
grep -E "OmegaInput" "$OUT/logcat.txt" | head -20
python3 test/screenshot-check.py yellow "$OUT"/button-a-*.png || fail "gamepad A did not reach the core"
python3 test/screenshot-check.py white "$OUT/button-released.png" || fail "gamepad A stuck"
NDS_ROM="$OUT/omega_ds_test.nds"
if curl -fsSL -o "$NDS_ROM" "https://raw.githubusercontent.com/JesseTG/melonds-ds/main/test/nds/tests_sys_mem_regions.nds"; then
    adb shell settings put global overlay_display_devices 640x480/160
    sleep 3
    adb push "$NDS_ROM" /data/local/tmp/omega_ds_test.nds > /dev/null || fail "push ds rom"
    adb shell "cat /data/local/tmp/omega_ds_test.nds | run-as $PACKAGE sh -c 'cat > files/roms/omega_ds_test.nds'" || fail "copy ds rom"
    adb logcat -c
    adb shell am start -S -n "$PACKAGE/.MainActivity" --es omega.autoplay omega_ds_test.nds --ez omega.dualScreen true || fail "start ds"
    ds_loaded=0
    for _ in $(seq 1 150); do
        if adb logcat -d | grep -q "Loaded .*omega_ds_test.nds"; then
            ds_loaded=1
            break
        fi
        if adb logcat -d | grep -q "FATAL EXCEPTION"; then
            fail "ds crash"
        fi
        sleep 2
    done
    adb logcat -d > "$OUT/logcat-ds.txt"
    grep -E "OmegaDualScreen|OmegaLibretro|OmegaGame" "$OUT/logcat-ds.txt" | tail -20
    [ "$ds_loaded" = 1 ] || fail "ds game did not load"
    sleep 6
    adb exec-out screencap -p > "$OUT/ds-dual.png"
    python3 test/screenshot-report.py "$OUT/ds-dual.png"
    grep -q "OmegaDualScreen: Secondary display .*shown=true" "$OUT/logcat-ds.txt" || fail "secondary display not used"
    adb shell settings put global overlay_display_devices none
else
    echo "DS test ROM download failed; skipping dual screen check"
fi

echo "::group::GPU driver download"
adb logcat -c
adb shell am start -S -n "$PACKAGE/.MainActivity" --ez omega.gpuTest true || fail "start gpu test"
gpu_done=0
for _ in $(seq 1 60); do
    if adb logcat -d | grep -qE "OmegaGpu: test (installed|failed)"; then
        gpu_done=1
        break
    fi
    sleep 2
done
adb logcat -d | grep -A12 "OmegaGpu" | head -40
[ "$gpu_done" = 1 ] || fail "gpu driver test did not finish"
adb logcat -d | grep -q "OmegaGpu: test installed" || warn "gpu driver download failed (network)"
echo "::endgroup::"

echo "::group::Shaders"
for preset in crt/crt-easymode-halation.glslp handheld/gameboy.glslp; do
    adb logcat -c
    adb shell am start -S -n "$PACKAGE/.MainActivity" --es omega.autoplay omega_test.zip --es omega.shader "$preset" || fail "start shader $preset"
    shader_ready=0
    for _ in $(seq 1 120); do
        log=$(adb logcat -d)
        if echo "$log" | grep -q "Shader ready:"; then
            shader_ready=1
            break
        fi
        if echo "$log" | grep -qE "Shader pass|loaded=false"; then
            break
        fi
        if echo "$log" | grep -q "FATAL EXCEPTION"; then
            fail "crash with shader $preset"
        fi
        sleep 2
    done
    adb logcat -d > "$OUT/logcat-shader.txt"
    grep -E "Shader|OmegaGame: Game state" "$OUT/logcat-shader.txt" | tail -10
    if [ "$shader_ready" != 1 ] && grep -q "Shader pack download failed" "$OUT/logcat-shader.txt"; then
        warn "shader pack download failed (network), shaders not checked"
        break
    fi
    [ "$shader_ready" = 1 ] || fail "shader $preset did not compile"
    sleep 4
    shot="$OUT/shader-$(basename "$preset" .glslp).png"
    adb exec-out screencap -p > "$shot"
    python3 test/screenshot-report.py "$shot" || true
    adb logcat -d | grep -q "FATAL EXCEPTION" && fail "crash after shader $preset"
done
echo "::endgroup::"

echo "SMOKE PASS"
