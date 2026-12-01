# One-click Windows tool installer for Peanuts Native's desktop builder.
# Installs the three Windows dependencies not covered by scripts\bananative.bat:
#   1. .NET SDK 10 (for the first-time desktop shader translator build)
#   2. MSYS2 UCRT64 (gcc, cmake, static zlib -- for building nximport_cli.exe)
#   3. Android Platform Tools / adb (optional, for --push to phone)
# Usage: powershell -NoProfile -ExecutionPolicy Bypass -File peanuts\scripts\peanuts-setup-win.ps1 [-NoAdb]
param(
    [switch]$NoAdb
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Say([string]$m) { Write-Host "[peanuts-setup] $m" }
function Die([string]$m) { Write-Host "[RED] $m"; exit 1 }

if (-not (Get-Command winget -ErrorAction SilentlyContinue)) {
    Die "winget was not found. Install 'App Installer' from the Microsoft Store, or install .NET SDK 10 and MSYS2 manually (see peanuts\docs\BUILDER.md)."
}

function Install-Winget([string]$Id, [string]$Label) {
    Say "Installing $Label ($Id)..."
    & winget install --id $Id -e --accept-package-agreements --accept-source-agreements
    if ($LASTEXITCODE -ne 0 -and $LASTEXITCODE -ne -1978335189) {
        Die "winget install $Id failed with exit code $LASTEXITCODE"
    }
}

# 1. .NET SDK 10
$hasSdk10 = $false
$savedDotnetRoot = $env:DOTNET_ROOT
$env:DOTNET_ROOT = $null
foreach ($cand in @('C:\Program Files\dotnet\dotnet.exe', (Get-Command dotnet -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source))) {
    if ($cand -and (Test-Path $cand)) {
        $sdks = & $cand --list-sdks 2>$null
        if ($sdks -match '^10\.0\.114\b') { $hasSdk10 = $true; break }
    }
}
$env:DOTNET_ROOT = $savedDotnetRoot
if ($hasSdk10) {
    Say ".NET SDK 10 is already installed."
} else {
    Say 'Installing .NET SDK 10.0.114 (Microsoft.DotNet.SDK.10)...'
    & winget install --id Microsoft.DotNet.SDK.10 --version 10.0.114 -e --accept-package-agreements --accept-source-agreements
    if ($LASTEXITCODE -ne 0 -and $LASTEXITCODE -ne -1978335189) { Die "winget install Microsoft.DotNet.SDK.10 10.0.114 failed with exit code $LASTEXITCODE" }
}

# 2. MSYS2 UCRT64 (gcc, cmake, zlib)
$msysBash = 'C:\msys64\usr\bin\bash.exe'
if (-not (Test-Path $msysBash)) {
    Install-Winget 'MSYS2.MSYS2' 'MSYS2'
}
if (-not (Test-Path $msysBash)) {
    Die "MSYS2 bash was not found at $msysBash after install."
}
Say "Installing MSYS2 UCRT64 build packages (gcc, cmake, zlib)..."
& $msysBash -lc 'pacman -Sy --noconfirm --needed mingw-w64-ucrt-x86_64-gcc mingw-w64-ucrt-x86_64-cmake mingw-w64-ucrt-x86_64-make mingw-w64-ucrt-x86_64-zlib'
if ($LASTEXITCODE -ne 0) {
    Die "MSYS2 pacman failed with exit code $LASTEXITCODE"
}

# 3. Android Platform Tools (adb)
if (-not $NoAdb) {
    if (Get-Command adb -ErrorAction SilentlyContinue) {
        Say "adb is already installed."
    } else {
        Install-Winget 'Google.PlatformTools' 'Android Platform Tools (adb)'
    }
}

Say "Windows tool setup finished. You can now click Build in the Peanuts Native window."
