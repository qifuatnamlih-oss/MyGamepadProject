@echo off
setlocal enabledelayedexpansion

echo.
echo ===== MyGamepad ADB Bridge Service =====
echo.

echo [SYSTEM] Locating ADB...
set "ADB_EXE="
if exist "%~dp0adb\adb.exe" (
    set "ADB_EXE=%~dp0adb\adb.exe"
) else (
    where adb >nul 2>&1
    if not errorlevel 1 (set "ADB_EXE=adb")
)

if not defined ADB_EXE (
    echo [ERROR] adb.exe not found. Please install Android Platform Tools.
    exit /b 1
)

:: Pastikan server ADB berjalan
"%ADB_EXE%" start-server >nul 2>&1

echo [SYSTEM] Waiting for device...
echo [HINT] Connect your phone via USB and enable USB Debugging.

:: Tunggu sampai ada perangkat terdeteksi
"%ADB_EXE%" wait-for-device

:: Cek apakah perangkat "unauthorized" (belum klik 'Allow' di HP)
for /f "tokens=2" %%i in ('"%ADB_EXE%" devices ^| findstr /v "List" ^| findstr "."') do (
    if "%%i"=="unauthorized" (
        echo [ERROR] Device is UNAUTHORIZED.
        echo [FIX] Please check your phone screen and allow USB Debugging.
        exit /b 1
    )
)

:: Cek apakah reverse sudah aktif untuk port 5000 agar tidak terjadi blip koneksi
"%ADB_EXE%" reverse --list | findstr "tcp:5000" >nul 2>&1
if !errorlevel! equ 0 (
    echo [SUCCESS] ADB Bridge is already active.
    echo [STATUS] CONNECTED
    exit /b 0
)

echo [SYSTEM] Establishing bridge: PC:5000 ^<---^> Android:5000
:: Hapus rule lama untuk port 5000 agar tidak konflik
"%ADB_EXE%" reverse --remove tcp:5000 >nul 2>&1

:: Terapkan reverse port forwarding
"%ADB_EXE%" reverse tcp:5000 tcp:5000

if errorlevel 1 (
    echo [ERROR] Failed to setup port forwarding.
    exit /b 1
)

echo.
echo ===== BRIDGE ESTABLISHED =====
echo [STATUS] CONNECTED
echo URL: http://localhost:5000
echo.
