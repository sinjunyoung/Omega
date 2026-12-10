@echo off
setlocal
chcp 65001 > nul

set "URL=https://github.com/sinjunyoung/Omega/releases/download/nightly/omega-debug.apk"
set "HERE=%~dp0"
set "APK=%HERE%omega-debug.apk"
set "LOGDIR=%HERE%logs"
if not exist "%LOGDIR%" mkdir "%LOGDIR%"

where adb > nul 2>&1
if errorlevel 1 (
    echo adb not found in PATH.
    goto :fail
)

echo [1/4] Downloading the latest Omega build...
curl -fL -o "%APK%" "%URL%"
if errorlevel 1 goto :fail

echo [2/4] Installing on the device...
adb install -r "%APK%"
if errorlevel 1 goto :fail

echo [3/4] Starting Omega...
adb logcat -c
adb shell am start -n com.sinjunyoung.omega/.MainActivity

echo [4/4] Recording log to logs\latest.txt  (close this window or press Ctrl+C to stop)
adb logcat -v time OmegaLibretro:V OmegaCore:V OmegaCores:V OmegaGame:V OmegaInput:V AndroidRuntime:E DEBUG:V libc:F *:S > "%LOGDIR%\latest.txt"
goto :eof

:fail
echo.
echo Failed. See the message above.
pause
exit /b 1
