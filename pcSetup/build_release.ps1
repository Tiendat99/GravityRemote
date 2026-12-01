$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$cargo = "$env:USERPROFILE\.cargo\bin\cargo.exe"
if (-not (Test-Path $cargo)) { $cargo = "cargo" }

& $cargo test --offline --workspace
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& $cargo build --release --offline
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$src = Join-Path $PSScriptRoot "target\release\gravity-remote-setup.exe"
$dst = Join-Path $PSScriptRoot "Gravity Remote Setup.exe"
Copy-Item $src $dst -Force
Write-Output "Built: $dst ($((Get-Item $dst).Length) bytes)"
