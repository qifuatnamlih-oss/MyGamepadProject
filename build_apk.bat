@echo off
setlocal enabledelayedexpansion

:: Ambil path folder saat ini sebagai ROOT
set "ROOT_DIR=%~dp0"
set "ROOT_DIR=%ROOT_DIR:~0,-1%"
set "ANDROID_DIR=%ROOT_DIR%\AndroidClient"
set "OUTPUT_DIR=%ROOT_DIR%\dist"

echo ===================================================
echo ROG APK BUILDER: INITIALIZING CORE COMPILATION
echo ===================================================

if not exist "%ANDROID_DIR%" (
    echo [ERROR] Android project folder not found at: %ANDROID_DIR%
    pause
    exit /b 1
)

cd /d "%ANDROID_DIR%"

echo.
echo [1/2] CLEANING AND COMPILING ARMOR (DEBUG APK - AUTO-SIGNED)...
echo.

:: Menghentikan Gradle Daemon yang mungkin tersangkut untuk menghindari port conflict
echo [INFO] Terminating existing Gradle daemons...
call gradlew.bat --stop

:: Menjalankan Gradle Wrapper
:: Menggunakan 'assembleDebug' karena APK Debug otomatis ditandatangani dan bisa diinstall langsung
call gradlew.bat clean assembleDebug

if %errorlevel% neq 0 (
    echo.
    echo [ERROR] COMPILATION TERMINATED! 
    echo Check if JAVA_HOME and Android SDK are properly configured.
    pause
    exit /b %errorlevel%
)

echo.
echo [2/2] EXPORTING ROG NEURAL LINK PACKAGE...
echo.

if not exist "%OUTPUT_DIR%" mkdir "%OUTPUT_DIR%"

:: Salin APK hasil build ke folder dist
copy "%ANDROID_DIR%\app\build\outputs\apk\debug\app-debug.apk" "%OUTPUT_DIR%\ROG_Gamepad_Client.apk" >nul 2>&1

echo ===================================================
echo SUCCESS! APK DEPLOYED TO: %OUTPUT_DIR%\ROG_Gamepad_Client.apk
echo ===================================================
pause