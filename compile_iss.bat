@echo off
setlocal
set "ISCC=%LocalAppData%\Programs\Inno Setup 6\ISCC.exe"
if not exist "%ISCC%" (
    echo ISCC not found
    pause
    exit /b 1
)
"%ISCC%" "MyGamepadServerInstaller.iss"
pause