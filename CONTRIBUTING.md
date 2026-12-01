# Contributing to Gravity Remote

**English** | [Tiếng Việt](#hướng-dẫn-đóng-góp-tiếng-việt)

Thank you for your interest in contributing to **Gravity Remote**!

## Project Structure

- `pcSetup/` — Windows PC Agent & Setup GUI/CLI (Rust Workspace: `crates/core`, `crates/agent`, `crates/setup`)
- `mobileSetup/` — Android App (Native Kotlin + Jetpack Compose + Gradle)
- `.github/` — GitHub Actions CI/CD workflows and Issue/PR templates

## Local Environment Requirements

### PC App (`pcSetup/`)
- Windows 10/11 (`x86_64`)
- Rust toolchain (`stable`, MSVC target)
- WebView2 Runtime (pre-installed on Windows 11)

### Android App (`mobileSetup/`)
- JDK 17 or JDK 21 (avoid JDK 25 with AGP 8.7 / Gradle 8.11)
- Android SDK (`compileSdk 35`, `minSdk 26`)

## Development & Testing Workflow

1. **Run PC tests & linter:**
   ```powershell
   cd pcSetup
   cargo test --workspace
   cargo clippy --workspace -- -D warnings
   ```
2. **Run Android unit tests:**
   ```powershell
   cd mobileSetup
   .\gradlew.bat testDebugUnitTest --no-daemon
   ```
3. **Local APK signing:**
   - Copy `mobileSetup/keystore.properties.example` to `mobileSetup/keystore.properties` (or run `powershell -ExecutionPolicy Bypass -File .\mobileSetup\build_apk.ps1` to generate a local keystore automatically).
   - **Never commit** `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, or `tokens.json`.
4. **Sync versions before a release:**
   ```powershell
   .\scripts\bump-version.ps1 -Version 1.0.1
   ```

## Pull Request Guidelines

- Keep changes focused by module (`pcSetup/` or `mobileSetup/`).
- Ensure all relevant unit tests and CI checks pass before opening a PR.
- Clearly describe the scope of your changes and attach screenshots or logs if modifying UI or the PC ↔ Mobile protocol.

---

# Hướng Dẫn Đóng Góp (Tiếng Việt)

Cảm ơn bạn đã quan tâm đóng góp cho **Gravity Remote**!

## Cấu trúc dự án

- `pcSetup/` — PC Windows Agent & Setup GUI/CLI (Rust Workspace: `crates/core`, `crates/agent`, `crates/setup`)
- `mobileSetup/` — Ứng dụng Android (Native Kotlin + Jetpack Compose + Gradle)
- `.github/` — GitHub Actions CI/CD workflows và Issue/PR templates

## Yêu cầu môi trường local

### PC App (`pcSetup/`)
- Windows 10/11 (`x86_64`)
- Rust toolchain (`stable`, MSVC target)
- WebView2 Runtime (có sẵn trên Windows 11)

### Android App (`mobileSetup/`)
- JDK 17 hoặc JDK 21 (không dùng JDK 25 với AGP 8.7 / Gradle 8.11)
- Android SDK (`compileSdk 35`, `minSdk 26`)

## Quy trình phát triển & Kiểm thử

1. **Chạy test & lint PC:**
   ```powershell
   cd pcSetup
   cargo test --workspace
   cargo clippy --workspace -- -D warnings
   ```
2. **Chạy test Android:**
   ```powershell
   cd mobileSetup
   .\gradlew.bat testDebugUnitTest --no-daemon
   ```
3. **Ký APK local:**
   - Copy `mobileSetup/keystore.properties.example` thành `mobileSetup/keystore.properties` (hoặc chạy `powershell -ExecutionPolicy Bypass -File .\mobileSetup\build_apk.ps1` để tự tạo keystore cục bộ).
   - **Tuyệt đối không commit** `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, hoặc `tokens.json`.
4. **Đồng bộ version khi chuẩn bị release:**
   ```powershell
   .\scripts\bump-version.ps1 -Version 1.0.1
   ```

## Quy tắc Pull Request

- Giữ thay đổi tập trung theo từng module (`pcSetup/` hoặc `mobileSetup/`).
- Đảm bảo cả unit tests liên quan và CI checks đều pass trước khi tạo PR.
- Mô tả rõ phạm vi thay đổi, đính kèm ảnh/log kiểm thử nếu chỉnh UI hoặc giao thức PC ↔ Mobile.
