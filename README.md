# Omega

Omega is an all-in-one emulator for Android, inspired by Delta. Games from many systems live on a single home screen that looks like an Android launcher, and each system runs on a recommended core that can be changed per platform or per game.

- Android 8.0 or later, arm64-v8a
- Distributed through [GitHub Releases](https://github.com/sinjunyoung/Omega/releases), not Google Play
- Korean-patched ROMs are matched by game ID, so they still get the right title and box art

## Systems

The first core listed is the default. Cores are downloaded on first use: libretro cores from the [libretro buildbot](https://buildbot.libretro.com/nightly/android/latest/) (arm64-v8a nightly), Omega builds from the [`cores`](https://github.com/sinjunyoung/Omega/releases/tag/cores) release. Downloads are checked with SHA-256 and the previous build is kept for rollback.

| System | Cores | BIOS |
|---|---|---|
| NES / Famicom | Mesen, FCEUmm | |
| SNES / Super Famicom | bsnes, Snes9x | |
| Game Boy / Game Boy Color | SameBoy, Gambatte | |
| Game Boy Advance | mGBA | |
| Nintendo 64 | Mupen64Plus-Next | |
| Nintendo DS | melonDS (Omega build), melonDS DS | |
| Nintendo 3DS | Azahar (Omega build), Citra, Panda3DS | |
| GameCube / Wii | Dolphin | |
| Mega Drive / Genesis | Genesis Plus GX | |
| Mega-CD / Sega CD | Genesis Plus GX, PicoDrive | Required |
| Saturn | YabaSanshiro, Beetle Saturn, Yabause | Required |
| Dreamcast | Flycast | |
| NAOMI / NAOMI 2 | Flycast | `naomi.zip` / `naomi2.zip` |
| PlayStation | Beetle PSX HW, SwanStation, PCSX-ReARMed | Required for Beetle PSX HW and SwanStation |
| PSP | PPSSPP (Omega build) | |
| Arcade | FinalBurn Neo (Omega build) | Neo Geo: UniBIOS by default |

The FinalBurn Neo build skips the ROM CRC check so patched (for example, Korean-translated) romsets still load.

## Features

- **Library**: add whole folders at once; the system is detected from the file extension, disc header (Saturn, Dreamcast, Mega-CD, GameCube/Wii game ID) or folder name. Favorites, recently played, custom collections, folders, random game, and restoring hidden games.
- **Box art**: downloaded in the background from libretro-thumbnails while idle; NDS and 3DS use the icon inside the ROM.
- **Settings at three levels**: global › platform › game. A game setting overrides the platform, and the platform overrides global.
- **Controls**: automatic layout for each system, per-button remapping (sticks and triggers too), and named key sets that can be saved and loaded on any game or platform.
- **Save states**: slot 0 is saved automatically on exit, plus slots 1–9.
- **Fast forward** with pitch-preserving audio that follows the real speed the device reaches.
- **Graphics**: RetroArch GLSL shader presets, CRT/LCD filters drawn at the original pixel size, resolution scale, Vulkan host, and custom Adreno GPU drivers for Vulkan cores.
- **NDS / 3DS**: custom placement of the two screens, a swap-screens hotkey (L3 by default), and second-display output.
- **Wii**: controller type per platform or game (Classic Controller Pro, Nunchuk, sideways or upright Wii Remote).
- **Backup**: save files can be backed up to Google Drive.
- **Updates**: the app, cores and game database update from GitHub Releases.
- **Themes**: follow the device, dark or light.

## Usage

### Adding games

Tap **+** on the home screen and choose **Add folder** (or **Add files**). Omega scans the folder and its subfolders and sorts the games into systems. For systems that need a BIOS, use **+ › Add BIOS** and pick the BIOS files; Omega recognizes known files by name and MD5.

### Playing

Tap a game tile. The core is downloaded the first time a system is played. While playing, press **SELECT + START** together to open the menu for save states, fast forward, shaders, graphics and controls.

### Settings

- **Global**: the **⋮** menu on the home screen.
- **Platform**: the **⋮** menu of a system folder.
- **Game**: long-press a game tile or tap its **⋮** button.

Every settings screen has tabs for the levels it applies to, so the same screen can change one game, a whole platform or everything.

## Game database

`data/gamedb.sqlite` is generated from the sources in `data/gamedb/` by `tools/gamedb/build_gamedb.py` and is not committed. It is not bundled in the APK: CI builds it on every run and publishes it to the [`gamedb`](https://github.com/sinjunyoung/Omega/releases/tag/gamedb) release when it changes, and Omega downloads it on first launch and keeps it updated.

ROMs are identified by the game code in their header or disc serial, so translated ROMs still match the original game. CRC32 is used only when a ROM has no game code. The database also holds Korean titles, developer, publisher, release year and genres.

## Building

- Android Studio with the Android NDK and CMake 3.22.1
- arm64-v8a only (CI also builds x86_64 for the emulator smoke test)
- Omega-built cores (`cores/`) are built by the `cores` workflow and published to the `cores` release; they are not part of the APK

Every push to `main` builds the app, runs it on an x86_64 emulator and, if the smoke test passes, publishes the APK as the `nightly` pre-release. Pushing a `v*` tag builds a release APK. Builds are signed with the committed `keystore/debug.keystore` so updates install over each other.

On Windows with `adb` in `PATH`, `tools\deploy.bat` installs the latest nightly on a connected device and captures its log.

## License

Omega is licensed under the [GNU General Public License v3.0](LICENSE).

Emulator sources under `cores/` keep their own licenses. Bundled third-party code: [libchdr](https://github.com/rtissera/libchdr) (BSD-3-Clause), [libadrenotools](https://github.com/bylaws/libadrenotools) (BSD-2-Clause), [volk](https://github.com/zeux/volk) (MIT). Shader presets come from [libretro/glsl-shaders](https://github.com/libretro/glsl-shaders), downloaded at runtime.
