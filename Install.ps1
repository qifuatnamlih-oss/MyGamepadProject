# MyGamepadServer Installer Script
# Run as Administrator

param(
    [string]$InstallPath = "C:\Program Files\MyGamepadServer"
)

# Check if running as administrator
if (-NOT ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) {
    Write-Host "This script must be run as Administrator. Restarting..."
    Start-Process powershell -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -InstallPath `"$InstallPath`"" -Verb RunAs
    exit
}

Write-Host "========================================" -ForegroundColor Cyan
Write-Host "MyGamepadServer Installer" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan
Write-Host ""

# Detect if running on 64-bit or 32-bit Windows
$is64Bit = [Environment]::Is64BitOperatingSystem
$publishDir = if ($is64Bit) {
    "bin\Release\net10.0\win-x64\publish"
} else {
    "bin\Release\net10.0\win-x86\publish"
}

$projectRoot = Split-Path $PSCommandPath
$sourceDir = Join-Path $projectRoot $publishDir

# Verify source exists
if (-NOT (Test-Path $sourceDir)) {
    Write-Host "ERROR: Published application not found at $sourceDir" -ForegroundColor Red
    Write-Host "Please run 'dotnet publish' first." -ForegroundColor Red
    exit 1
}

Write-Host "Installation Path: $InstallPath" -ForegroundColor Green
Write-Host ""

# Stop any running instances
Write-Host "Checking for running instances..."
$proc = Get-Process MyGamepadServer -ErrorAction SilentlyContinue
if ($proc) {
    Write-Host "Stopping MyGamepadServer..."
    $proc | Stop-Process -Force
    Start-Sleep -Seconds 1
}

# Create installation directory
Write-Host "Creating installation directory..."
if (Test-Path $InstallPath) {
    Remove-Item -Path $InstallPath -Recurse -Force -ErrorAction SilentlyContinue
}
New-Item -ItemType Directory -Path $InstallPath | Out-Null

# Copy application files
Write-Host "Copying application files..."
Copy-Item -Path "$sourceDir\*" -Destination $InstallPath -Recurse -Force

# Create Start Menu shortcuts
$startMenuPath = "$env:ProgramData\Microsoft\Windows\Start Menu\Programs\MyGamepadServer"
if (-NOT (Test-Path $startMenuPath)) {
    New-Item -ItemType Directory -Path $startMenuPath | Out-Null
}

$exePath = Join-Path $InstallPath "MyGamepadServer.exe"
$wshShell = New-Object -ComObject WScript.Shell

# Create application shortcut
$shortcut = $wshShell.CreateShortcut("$startMenuPath\MyGamepadServer.lnk")
$shortcut.TargetPath = $exePath
$shortcut.WorkingDirectory = $InstallPath
$shortcut.Description = "MyGamepadServer - Android Phone Gamepad"
$shortcut.Save()
Write-Host "Created Start Menu shortcut"

# Create desktop shortcut
$desktopPath = [System.Environment]::GetFolderPath([System.Environment+SpecialFolder]::Desktop)
$shortcut = $wshShell.CreateShortcut("$desktopPath\MyGamepadServer.lnk")
$shortcut.TargetPath = $exePath
$shortcut.WorkingDirectory = $InstallPath
$shortcut.Description = "MyGamepadServer - Android Phone Gamepad"
$shortcut.Save()
Write-Host "Created Desktop shortcut"

# Create uninstaller script
$uninstallerPath = Join-Path $InstallPath "Uninstall.ps1"
$uninstallerContent = @"
# MyGamepadServer Uninstaller
Write-Host "Uninstalling MyGamepadServer..."
`$$InstallPath = "$InstallPath"

# Stop running instance
`$$proc = Get-Process MyGamepadServer -ErrorAction SilentlyContinue
if (`$$proc) {
    `$$proc | Stop-Process -Force
    Start-Sleep -Seconds 1
}

# Remove shortcuts
`$$startMenuPath = "`$env:ProgramData\Microsoft\Windows\Start Menu\Programs\MyGamepadServer"
if (Test-Path `$$startMenuPath) {
    Remove-Item -Path `$$startMenuPath -Recurse -Force
}

`$$desktopPath = [System.Environment]::GetFolderPath([System.Environment+SpecialFolder]::Desktop)
Remove-Item -Path "`$$desktopPath\MyGamepadServer.lnk" -Force -ErrorAction SilentlyContinue

# Remove application directory
Remove-Item -Path `$$InstallPath -Recurse -Force -ErrorAction SilentlyContinue

Write-Host "MyGamepadServer uninstalled successfully."
"@
$uninstallerContent | Set-Content -Path "$uninstallerPath"

Write-Host ""
Write-Host "========================================" -ForegroundColor Cyan
Write-Host "Installation Complete!" -ForegroundColor Green
Write-Host "========================================" -ForegroundColor Cyan
Write-Host ""
Write-Host "MyGamepadServer has been installed to:" -ForegroundColor Green
Write-Host "$InstallPath" -ForegroundColor Green
Write-Host ""
Write-Host "Shortcuts created:" -ForegroundColor Green
Write-Host "  - Start Menu: $startMenuPath\MyGamepadServer.lnk"
Write-Host "  - Desktop: $desktopPath\MyGamepadServer.lnk"
Write-Host ""
Write-Host "To start the server, click on the desktop shortcut or"
Write-Host "navigate to: $InstallPath and run MyGamepadServer.exe"
Write-Host ""
Write-Host "To uninstall, run: $uninstallerPath"
Write-Host ""
