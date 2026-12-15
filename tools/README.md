# Tools

- `deploy.bat` (Windows): downloads the latest nightly APK from GitHub Releases, installs it on the connected device with `adb install -r`, starts Omega and records Omega's log to `logs\latest.txt` next to the script.
- `shaders/check-pack.sh <glsl-shaders checkout>` (Linux with Mesa EGL/GLES): builds `shader_chain.cpp` into a small EGL harness and renders every `.glslp` of a libretro/glsl-shaders checkout through it, listing the presets that fail. Needs `libegl-dev libgles-dev libegl-mesa0` and Pillow.
- `gamedb/extract_metadat.py <libretro-database checkout>`: reads developer, publisher, release year and genre from libretro-database `metadat/` and writes `data/gamedb/meta/libretro/<SYSTEM>.tsv`, which `build_gamedb.py` links by CRC or serial. Genres are normalized through `data/gamedb/meta/genre_map.tsv` into the codes of `data/gamedb/meta/genres.tsv`; the build stops on any genre term that the map does not list.
