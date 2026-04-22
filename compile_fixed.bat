@echo off
setlocal
set "ISCC=C:\Users\fury\AppData\Local\Programs\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" (
    echo ISCC not found at %ISCC%
    pause
    exit /b 1
)
echo Compiling installer...
"%ISCC%" "C:\Users\fury\MyGamepadServer\MyGamepadServerInstaller.iss"
if errorlevel 1 (
    echo Build failed
    pause
    exit /b 1
)
echo Build successful
pause