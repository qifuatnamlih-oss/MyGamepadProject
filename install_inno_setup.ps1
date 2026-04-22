$url = 'https://github.com/jrsoftware/issrc/releases/download/is-6_7_1/innosetup-6.7.1.exe'
$out = Join-Path $env:USERPROFILE 'Downloads\innosetup-6.7.1.exe'
if (-not (Test-Path $out)) {
    Write-Host "Downloading Inno Setup installer..."
    Invoke-WebRequest -Uri $url -OutFile $out -UseBasicParsing
}
Write-Host "Installing Inno Setup silently..."
Start-Process -FilePath $out -ArgumentList '/VERYSILENT','/NORESTART','/SP-' -Wait -NoNewWindow
Write-Host "Done."
