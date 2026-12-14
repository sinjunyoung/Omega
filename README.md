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

Bundled third-party code: [libchdr](https://github.com/rtissera/libchdr) (BSD-3-Clause), [libadrenotools](https://github.com/bylaws/libadrenotools) (BSD-2-Clause, custom Vulkan drivers on Adreno), [volk](https://github.com/zeux/volk) (MIT, Vulkan loader). Shader presets come from [libretro/glsl-shaders](https://github.com/libretro/glsl-shaders), downloaded at runtime.

## Testing on a device

Every push to `main` builds the app, runs it on an x86_64 emulator and, if the smoke test passes, publishes the APK as the `nightly` pre-release. On Windows with `adb` in `PATH`, run `tools\deploy.bat` to install the latest nightly on a connected device and capture its log.

Debug builds are signed with the committed `keystore/debug.keystore` so updates install over each other.

## Game database

`data/gamedb.sqlite` is generated from the sources in `data/gamedb/` by `tools/gamedb/build_gamedb.py` (`pip install openpyxl`). It is not bundled in the APK: CI publishes it to the `gamedb` release when it changes, and Omega downloads it on first launch and keeps it updated. When a ROM is added, Omega reads its header game code (GBA/NDS/GBC) and looks it up by that code, so Korean-patched ROMs still match the original game; CRC32 is used only when the ROM has no game code (older GB titles) and shows the matched title and region. Korean local titles are preferred when available.

| System | Source | Match |
|---|---|---|
| GB / GBC / GBA | `gb_gbc_gba.xlsx`, `nointro_gba.db` | header game code (CRC32 only without a code) |
| NDS | `nds_dstdb.xlsx` | header game code |
| PS1 | `ps1.csv` | disc serial |
| PSP | `redump_psp.csv` | UMD serial |

Korean titles come from `korean_titles.xlsx` (PSP, NDS, PS1 sheets) and override the local title for the matching game code.
