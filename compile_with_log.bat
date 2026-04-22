@echo off
echo Starting compilation...
"C:\Users\fury\AppData\Local\Programs\Inno Setup 6\ISCC.exe" "C:\Users\fury\MyGamepadServer\MyGamepadServerInstaller.iss" > compile_log.txt 2>&1
echo Compilation finished. Check compile_log.txt for details.
pause