param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^\d+\.\d+\.\d+(-[0-9A-Za-z.-]+)?$')]
    [string]$Version,

    [int]$AndroidVersionCode = 0
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot

# 1. Update pcSetup/Cargo.toml workspace version
$cargoToml = Join-Path $root 'pcSetup\Cargo.toml'
$cargoText = Get-Content -Path $cargoToml -Raw
$cargoUpdated = $cargoText -replace '(?m)^version = "[^"]+"', "version = `"$Version`""
[System.IO.File]::WriteAllText($cargoToml, $cargoUpdated, [System.Text.UTF8Encoding]::new($false))

# 2. Update pcSetup/assets/app.manifest assemblyIdentity version (4-part numeric)
$coreVer = ($Version -split '-')[0]
$manifestPath = Join-Path $root 'pcSetup\assets\app.manifest'
$manifestText = Get-Content -Path $manifestPath -Raw
$manifestUpdated = $manifestText -replace '(?m)(<assemblyIdentity[\s\S]*?version=")[^"]+(")', "`${1}$coreVer.0`${2}"
[System.IO.File]::WriteAllText($manifestPath, $manifestUpdated, [System.Text.UTF8Encoding]::new($false))

# 3. Update mobileSetup/app/build.gradle.kts versionName and increment versionCode
$gradleFile = Join-Path $root 'mobileSetup\app\build.gradle.kts'
$gradleText = Get-Content -Path $gradleFile -Raw
if ($AndroidVersionCode -le 0) {
    if ($gradleText -match 'versionCode\s*=\s*(\d+)') {
        $AndroidVersionCode = ([int]$Matches[1]) + 1
    } else {
        $AndroidVersionCode = 1
    }
}
$gradleUpdated = $gradleText -replace '(?m)versionCode\s*=\s*\d+', "versionCode = $AndroidVersionCode"
$gradleUpdated = $gradleUpdated -replace '(?m)versionName\s*=\s*"[^"]+"', "versionName = `"$Version`""
[System.IO.File]::WriteAllText($gradleFile, $gradleUpdated, [System.Text.UTF8Encoding]::new($false))

# 4. Refresh pcSetup/Cargo.lock workspace package entries
Push-Location (Join-Path $root 'pcSetup')
try {
    $cargo = "$env:USERPROFILE\.cargo\bin\cargo.exe"
    if (-not (Test-Path $cargo)) { $cargo = "cargo" }
    & $cargo metadata --offline --format-version 1 | Out-Null
} finally {
    Pop-Location
}

Write-Host "Updated version to $Version (Android versionCode=$AndroidVersionCode)"
Write-Host "Next steps: review git diff, commit, then tag 'v$Version' and push."
