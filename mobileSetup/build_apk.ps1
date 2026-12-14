param(
    [switch]$SkipTests,
    [switch]$SkipNativeBuild,
    [switch]$AbiSplits
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

# 1. Locate JDK 17/21 required by AGP 8.7 + Gradle 8.11 (avoid JDK 25)
$jdkCandidates = @(
    "C:\Program Files\Android\openjdk\jdk-21.0.8",
    "C:\Program Files\Eclipse Adoptium\jdk-21.0.4.101-hotspot",
    "C:\Program Files\Eclipse Adoptium\jdk-17",
    $env:JAVA_HOME
) | Where-Object { $_ -and (Test-Path (Join-Path $_ "bin\java.exe")) }

if (-not $jdkCandidates) {
    throw "Could not find JDK 17/21. Set JAVA_HOME to JDK 17 or 21."
}
$env:JAVA_HOME = @($jdkCandidates)[0].TrimEnd('\')
Write-Host "[JDK] Using $($env:JAVA_HOME)"

# 2. Locate Android SDK and write local.properties
$sdkCandidates = @(
    $env:ANDROID_HOME,
    $env:ANDROID_SDK_ROOT,
    "D:\Android\Sdk",
    (Join-Path $env:LOCALAPPDATA "Android\Sdk")
) | Where-Object { $_ -and (Test-Path $_) }

if (-not $sdkCandidates) {
    throw "Android SDK not found. Set ANDROID_HOME or install SDK at D:\Android\Sdk."
}
$sdkPath = @($sdkCandidates)[0].TrimEnd('\')
$env:ANDROID_HOME = $sdkPath
$env:ANDROID_SDK_ROOT = $sdkPath
$escapedSdk = $sdkPath -replace '\\', '\\'
"sdk.dir=$escapedSdk" | Set-Content -Path (Join-Path $PSScriptRoot "local.properties") -Encoding ASCII
Write-Host "[SDK] Using $sdkPath"

# 2b. Optional Rust -> Android NDK native build (libgravity_tunnel.so + UniFFI Kotlin bindings)
if (-not $SkipNativeBuild) {
    $cargoNdk = Get-Command cargo-ndk -ErrorAction SilentlyContinue
    if (-not $cargoNdk) {
        Write-Warning "[NATIVE] cargo-ndk not found; skipping native build (pass -SkipNativeBuild to silence). Install with: cargo install cargo-ndk"
    } else {
        $pcRoot = Resolve-Path (Join-Path $PSScriptRoot "..\pcSetup")
        $jniDir = Join-Path $PSScriptRoot "app\src\main\jniLibs"
        $uniffiOut = Join-Path $PSScriptRoot "app\build\generated\uniffi\kotlin"
        New-Item -ItemType Directory -Force -Path $jniDir | Out-Null
        New-Item -ItemType Directory -Force -Path $uniffiOut | Out-Null

        Write-Host "[NATIVE] Building libgravity_tunnel.so (arm64-v8a, armeabi-v7a, API 26)..."
        Push-Location $pcRoot
        try {
            & cargo ndk -t arm64-v8a -t armeabi-v7a -P 26 -o $jniDir build -p gravity-mobile-bridge --release --locked
            if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

            Write-Host "[NATIVE] Building unstripped host cdylib for UniFFI metadata extraction..."
            & cargo build -p gravity-mobile-bridge --lib --locked
            if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

            $hostLibPath = Join-Path $pcRoot "target\debug\gravity_tunnel.dll"
            Write-Host "[NATIVE] Generating UniFFI Kotlin bindings..."
            & cargo run --manifest-path (Join-Path $pcRoot "Cargo.toml") -p gravity-mobile-bridge --features bindgen-cli --bin uniffi-bindgen --locked -- generate $hostLibPath --language kotlin --no-format --out-dir $uniffiOut
            if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        } finally {
            Pop-Location
        }
    }
} else {
    Write-Host "[NATIVE] -SkipNativeBuild enabled: skipping libgravity_tunnel.so rebuild."
}

# 3. Ensure release keystore exists for direct APK installation
$ksFile = Join-Path $PSScriptRoot "gravity-remote-release.jks"
$ksProps = Join-Path $PSScriptRoot "keystore.properties"
if (-not (Test-Path $ksFile)) {
    $keytool = Join-Path $env:JAVA_HOME "bin\keytool.exe"
    Write-Host "[KEYSTORE] Generating local release signing key..."
    & $keytool -genkeypair -v -keystore $ksFile -storepass gravityremote -keypass gravityremote `
        -alias gravityremote -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Gravity Remote, OU=Mobile, O=RemoteAntigravity, L=Local, S=Local, C=VN" | Out-Null
}
if (-not (Test-Path $ksProps)) {
@"
storeFile=gravity-remote-release.jks
storePassword=gravityremote
keyAlias=gravityremote
keyPassword=gravityremote
"@ | Set-Content -Path $ksProps -Encoding ASCII
}

# 4. Run unit & MockWebServer integration tests
$gradlew = Join-Path $PSScriptRoot "gradlew.bat"
$extraGradleArgs = @("--no-daemon")
if ($AbiSplits) {
    $extraGradleArgs += "-PabiSplits=true"
}
if (-not $SkipTests) {
    Write-Host "[TEST] Running unit tests..."
    & $gradlew testDebugUnitTest @extraGradleArgs
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

# 5. Assemble signed release APK
Write-Host "[BUILD] Building signed release APK..."
& $gradlew assembleRelease @extraGradleArgs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$apkSrcCandidates = @(
    (Join-Path $PSScriptRoot "app\build\outputs\apk\release\app-release.apk"),
    (Join-Path $PSScriptRoot "app\build\outputs\apk\release\app-arm64-v8a-release.apk"),
    (Join-Path $PSScriptRoot "app\build\outputs\apk\release\app-universal-release.apk")
) | Where-Object { Test-Path $_ }
if (-not $apkSrcCandidates) {
    throw "Expected release APK not found under app\build\outputs\apk\release\"
}
$apkSrc = @($apkSrcCandidates)[0]
$apkDst = Join-Path $PSScriptRoot "GravityRemote.apk"
Copy-Item $apkSrc $apkDst -Force

$sizeMb = [math]::Round((Get-Item $apkDst).Length / 1MB, 2)
Write-Host "[OK] Built APK: $apkDst ($sizeMb MB)"
