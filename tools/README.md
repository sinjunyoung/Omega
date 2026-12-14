# Tools

- `deploy.bat` (Windows): downloads the latest nightly APK from GitHub Releases, installs it on the connected device with `adb install -r`, starts Omega and records Omega's log to `logs\latest.txt` next to the script.
- `shaders/check-pack.sh <glsl-shaders checkout>` (Linux with Mesa EGL/GLES): builds `shader_chain.cpp` into a small EGL harness and renders every `.glslp` of a libretro/glsl-shaders checkout through it, listing the presets that fail. Needs `libegl-dev libgles-dev libegl-mesa0` and Pillow.
