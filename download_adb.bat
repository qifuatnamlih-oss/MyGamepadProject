@echo off
echo Downloading ADB tools...
powershell -NoProfile -Command "& { try { $url = 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip'; $out = 'InstallerResources\platform-tools.zip'; if (-not (Test-Path $out)) { Invoke-WebRequest -Uri $url -OutFile $out -UseBasicParsing; Write-Host 'Downloaded successfully' } else { Write-Host 'ADB tools already exist' } } catch { Write-Host 'Download failed, please download manually from https://developer.android.com/tools/releases/platform-tools' } }"
if not exist "InstallerResources\platform-tools.zip" (
    echo.
    echo Download gagal. Silakan download manual:
    echo https://dl.google.com/android/repository/platform-tools-latest-windows.zip
    echo Simpan sebagai InstallerResources\platform-tools.zip
    pause
    exit /b 1
)

echo Extracting ADB tools...
powershell -NoProfile -Command "& { try { Expand-Archive -Path 'InstallerResources\platform-tools.zip' -DestinationPath 'InstallerResources\adb' -Force; Write-Host 'Extracted successfully' } catch { Write-Host 'Extraction failed' } }"
if not exist "InstallerResources\adb\platform-tools\adb.exe" (
    echo Extraction gagal.
    pause
    exit /b 1
)

echo ADB tools ready!
pause