# Tests

- `rom/`: homebrew GBA test ROM (`omega_test.gba`, also zipped as `omega_test.zip` to exercise archive loading) built from source with clang + lld (`rom/build.sh`). Draws red/green/blue bars and a moving box; the box turns yellow while A is held.
- `emulator-smoke.sh`: installs the debug APK on an emulator, copies the test ROM into the app, launches it with the `omega.autoplay` extra, waits for the core to load and captures screenshots and logcat into `test-output/`.
- `host/run.sh <core.so>`: builds the native libretro host on desktop Linux with stubbed Android APIs and checks load, video output, input, savestates and audio against a libretro core (e.g. a Linux build of mGBA).
- The smoke test also holds the gamepad button on the right (`KEYCODE_BUTTON_B`, mapped to the core's A) and checks that the box turns yellow, then rotates to landscape for a layout screenshot.
