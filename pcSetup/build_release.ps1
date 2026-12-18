param(
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$cargoToml = Join-Path $PSScriptRoot 'Cargo.toml'
$cargoText = Get-Content -Path $cargoToml -Raw
if ($cargoText -notmatch '(?m)^version = "([^"]+)"') {
    throw "Could not parse version from pcSetup/Cargo.toml"
}
$ver = $Matches[1]

Push-Location $PSScriptRoot
try {
    if (-not $SkipTests) {
        cargo test --workspace --locked
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        cargo clippy --workspace --all-targets --locked -- -D warnings
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
    cargo build --release --locked
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

$distDir = Join-Path $repoRoot 'dist'
$pkgName = "GravityRemote-PC-v$ver-win64-portable"
$stageDir = Join-Path $distDir $pkgName
if (Test-Path $stageDir) {
    Remove-Item -Path $stageDir -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $stageDir | Out-Null

$builtExe = Join-Path $PSScriptRoot 'target\release\gravity-remote-setup.exe'
Copy-Item -Path $builtExe -Destination (Join-Path $stageDir 'GravityRemote.exe') -Force

@"
Gravity Remote Portable v$ver (Windows 10/11 x64 — Native GPUI)
===============================================================
1. Extract this entire ZIP into a writable folder (e.g. D:\GravityRemote or Desktop).
   Do NOT extract into C:\Program Files\ or run directly inside a temporary ZIP viewer.
2. Run GravityRemote.exe -> opens the Native GPUI Setup & Control dashboard.
3. Click "Add Android (QR 120s)" or "Add iPhone / Web PWA (QR 120s)" and scan the QR code.
4. All config, DPAPI keys, paired devices, logs, and chat history index stay inside ./data/.
   Back up ./data/ or transfer the folder cleanly (foreign PCs auto-archive unreadable .dpapi and prompt re-pair).
"@ | Set-Content -Path (Join-Path $stageDir 'README-PORTABLE.txt') -Encoding UTF8

$zipPath = Join-Path $distDir "$pkgName.zip"
if (Test-Path $zipPath) {
    Remove-Item -Path $zipPath -Force
}
Compress-Archive -Path "$stageDir\*" -DestinationPath $zipPath -Force
Write-Host "Built Portable ZIP: $zipPath"
