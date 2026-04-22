@echo off
setlocal enabledelayedexpansion

:: Ambil path folder saat ini sebagai ROOT
set "ROOT_DIR=%~dp0"
set "ROOT_DIR=%ROOT_DIR:~0,-1%"

echo ===================================================
echo ROOT PROYEK: %ROOT_DIR%
echo [1/4] Menutup Proses MyGamepad dan ADB...
echo ===================================================
taskkill /F /IM MyGamepadServer.exe /T 2>nul
taskkill /F /IM MyGamepadLauncher.exe /T 2>nul
taskkill /F /IM adb.exe /T 2>nul
timeout /t 2 /nobreak >nul

echo.
echo ===================================================
echo [2/4] Publishing Server...
echo ===================================================
set "DIST_DIR=%ROOT_DIR%\dist"
if exist "%DIST_DIR%" rd /s /q "%DIST_DIR%"
mkdir "%DIST_DIR%"

cd /d "%ROOT_DIR%"
dotnet publish MyGamepadServer.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:PublishReadyToRun=true -p:IncludeNativeLibrariesForSelfExtract=true -p:DebugType=none -p:DebugSymbols=false -p:EnableCompressionInSingleFile=true -o "%DIST_DIR%"
if %errorlevel% neq 0 (
    echo [ERROR] Gagal build Server!
    pause
    exit /b %errorlevel%
)

if exist "%ROOT_DIR%\wwwroot" (
    echo Menyalin wwwroot...
    xcopy /s /e /y "%ROOT_DIR%\wwwroot" "%DIST_DIR%\wwwroot\"
)

echo.
echo ===================================================
echo [3/4] Publishing Launcher...
echo ===================================================

:: Pindah ke folder Launcher dengan path yang pasti
cd /d "%ROOT_DIR%\MyGamepadLauncher\MyGamepadLauncher"
dotnet publish MyGamepadLauncher.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:DebugType=none -p:DebugSymbols=false -o "%DIST_DIR%"
if %errorlevel% neq 0 (
    echo [ERROR] Gagal build Launcher!
    echo Pastikan file MyGamepadLauncher.csproj ada di: %ROOT_DIR%\MyGamepadLauncher\MyGamepadLauncher
    pause
    exit /b %errorlevel%
)

:: Salin file pendukung lainnya ke folder dist
copy "%ROOT_DIR%\setup_adb.bat" "%DIST_DIR%\"
if exist "%ROOT_DIR%\adb" xcopy /s /e /y "%ROOT_DIR%\adb" "%DIST_DIR%\adb\"
if exist "%ROOT_DIR%\InstallerResources\adb" xcopy /s /e /y "%ROOT_DIR%\InstallerResources\adb" "%DIST_DIR%\adb\"

echo.
echo ===================================================
echo [4/4] Membuat Installer (Inno Setup)...
echo ===================================================
cd /d "%ROOT_DIR%"
set "ISCC=C:\Program Files (x86)\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" set "ISCC=C:\Program Files\Inno Setup 6\ISCC.exe"

if exist "%ISCC%" (
    "%ISCC%" MyGamepadServerInstaller.iss
) else (
    echo [ERROR] ISCC.exe tidak ditemukan!
)

echo.
echo ===================================================
echo SELESAI! Silakan jalankan MyGamepadServer_Setup_ROG.exe
echo ===================================================
pause
