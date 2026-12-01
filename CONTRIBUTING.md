# Contributing to Gravity Remote

Cảm ơn bạn đã quan tâm đóng góp cho **Gravity Remote**!

## Cấu trúc dự án

- `pcSetup/` — PC Windows Agent & Setup GUI/CLI (Rust Workspace: `crates/core`, `crates/agent`, `crates/setup`)
- `mobileSetup/` — Ứng dụng Android (Native Kotlin + Jetpack Compose + Gradle)
- `.github/` — GitHub Actions CI workflows và Issue/PR templates

## Yêu cầu môi trường local

### PC App (`pcSetup/`)
- Windows 10/11 (x86_64)
- Rust toolchain (`stable`, MSVC target)
- WebView2 Runtime (có sẵn trên Windows 11)

### Android App (`mobileSetup/`)
- JDK 17 hoặc JDK 21 (không dùng JDK 25 với AGP 8.7 / Gradle 8.11)
- Android SDK (compileSdk 35, minSdk 26)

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
   - Copy `mobileSetup/keystore.properties.example` thành `mobileSetup/keystore.properties` (hoặc chạy `mobileSetup/build_apk.ps1` để tự tạo keystore cục bộ).
   - **Tuyệt đối không commit** `*.jks`, `*.keystore`, `keystore.properties`, `local.properties`, hoặc `tokens.json`.
4. **Đồng bộ version khi chuẩn bị release:**
   ```powershell
   .\scripts\bump-version.ps1 -Version 1.0.1
   ```

## Quy tắc Pull Request

- Giữ thay đổi tập trung theo từng module (`pcSetup/` hoặc `mobileSetup/`).
- Đảm bảo cả unit tests liên quan và CI checks đều pass trước khi tạo PR.
- Mô tả rõ phạm vi thay đổi, ảnh/log kiểm thử nếu chỉnh UI hoặc giao thức PC <-> Mobile.
