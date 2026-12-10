# Omega

Android all-in-one emulator frontend inspired by Delta.

## Cores

| System | Core | Source |
|---|---|---|
| NES | FCEUmm | libretro (buildbot) |
| SNES | Snes9x | libretro (buildbot) |
| GB / GBC | Gambatte | libretro (buildbot) |
| GBA | mGBA | libretro (buildbot) |
| N64 | Mupen64Plus-Next | libretro (buildbot) |
| Mega Drive / Genesis | Genesis Plus GX | libretro (buildbot) |
| PlayStation | SwanStation, PCSX-ReARMed, Beetle PSX HW | libretro (buildbot) |
| Nintendo DS | melonDS | bundled standalone emulator |
| PSP | PPSSPP | bundled standalone emulator |

libretro cores are downloaded on demand from `buildbot.libretro.com` (arm64-v8a nightly), cached with a SHA-256 manifest, and the previous build is kept for rollback.

## Build

- Android Studio with NDK and CMake 3.22.1
- arm64-v8a only
- Distributed via GitHub Releases (not Google Play)

## License

GPLv3

## Testing on a device

Every push to `main` builds the app, runs it on an x86_64 emulator and, if the smoke test passes, publishes the APK as the `nightly` pre-release. On Windows with `adb` in `PATH`, run `tools\deploy.bat` to install the latest nightly on a connected device and capture its log.

Debug builds are signed with the committed `keystore/debug.keystore` so updates install over each other.
