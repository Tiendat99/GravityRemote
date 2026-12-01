# Gravity Remote

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

Điều khiển và giám sát các phiên làm việc **Antigravity** trên PC Windows từ điện thoại Android qua Wi-Fi LAN hoặc Tailscale.

---

## Kiến trúc tổng quan

- **PC Agent & Setup ([`pcSetup/`](./pcSetup)) — Rust Workspace**
  - `crates/core` — Client giao tiếp `agy acp --stdio`, quản lý cấu hình, mạng, startup/service, chẩn đoán hệ thống và GitHub updater (`updater.rs`).
  - `crates/agent` — Dịch vụ chạy nền (`GravityRemoteAgent.exe`, HTTP/WebSocket server cổng `8765`, quản lý session, xác thực PIN/token, Git service, mDNS, tray icon).
  - `crates/setup` — Trình cài đặt, nâng cấp tự động & cấu hình GUI/CLI (`Gravity Remote Setup.exe`).
  - `assets/` — Giao diện setup (`setup_ui/`), Web UI dự phòng (`web_ui/`) và icon/manifest.
- **Android Client ([`mobileSetup/`](./mobileSetup)) — Native Kotlin + Jetpack Compose**
  - `com.gravity.remote` (`minSdk 26`, `targetSdk 35`, Gradle `8.11.1`).
  - Quét LAN/mDNS/QR offline (CameraX + ZXing), điều khiển đa PC, xem Git diff, theo dõi quota/session, duyệt lệnh nền qua `ForegroundService`, và tự cập nhật APK từ GitHub Releases (`update/AppUpdateManager.kt`).

---

## Tính năng Cập nhật & Nâng cấp Tự động (GitHub Releases)

Cả ứng dụng **PC** và **Android** kiểm tra phiên bản trực tiếp qua GitHub Releases API của repository [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Kiểm tra chủ động (Manual-Only Check):** Ứng dụng **không tự động gọi API cập nhật khi khởi động**. Việc kiểm tra chỉ chạy khi người dùng chủ động bấm nút:
  - **Trên PC:** Tab **5. Cập nhật → Kiểm tra cập nhật** trong `Gravity Remote Setup.exe`, menu System Tray (**Kiểm tra cập nhật...**), hoặc CLI `Gravity Remote Setup.exe --check-update`.
  - **Trên Android:** Mở **Cài đặt → Cập nhật ứng dụng (GitHub Releases) → Kiểm tra cập nhật**.
- **Xác thực toàn vẹn (Security Best Practices):**
  - Chỉ cho phép tải qua `HTTPS` từ GitHub Releases.
  - Tự động đối chiếu mã băm **SHA-256** từ `SHA256SUMS.txt` / release asset digest và kiểm tra chữ ký định dạng tệp (`MZ` PE executable trên Windows; `PK` ZIP + `applicationId` `com.gravity.remote` trên Android).
- **Tự động nâng cấp Listener & Dịch vụ trên PC:**
  - Khi chạy `Gravity Remote Setup.exe` phiên bản mới hơn bản đã cài đặt (từ cửa sổ Setup, dòng lệnh `--auto-update`, hoặc sau khi tải bản mới trong tab Cập nhật), trình cài đặt sẽ tự động:
    1. Dừng an toàn toàn bộ `GravityRemoteAgent.exe`, Scheduled Task `GravityRemoteAgent`, và các listener/dịch vụ đang chạy.
    2. Giữ nguyên `config.json` (PIN, port, `allowed_roots`), `tokens.json` và lịch sử phiên tại `%LOCALAPPDATA%\GravityRemote\`.
    3. Cập nhật file nhị phân trong `%LOCALAPPDATA%\Programs\GravityRemote\`, cập nhật `version.txt`, Scheduled Task và Registry phiên bản.
    4. Khởi chạy lại `GravityRemoteAgent.exe --agent --tray` và xác thực `/api/health` hoạt động bình thường.
- **Cập nhật APK trên Android:**
  - Tải APK vào bộ nhớ cache nội bộ an toàn (`cache/updates/`), kiểm tra quyền `REQUEST_INSTALL_PACKAGES` (hướng dẫn bật nếu chưa cấp), rồi mở trình cài đặt hệ thống qua `FileProvider`.

---

## Cấu trúc Repository

```text
GravityRemote/
├── .github/
│   ├── ISSUE_TEMPLATE/         # Bug report & Feature request forms
│   ├── workflows/              # CI cho PC (Windows/Rust), Android (Gradle) & Release Publish
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── dependabot.yml          # Tự động kiểm tra cập nhật dependencies hàng tuần
├── pcSetup/                    # Ứng dụng PC (Rust Workspace)
│   ├── .cargo/config.toml
│   ├── assets/
│   ├── crates/{core,agent,setup}/
│   ├── Cargo.toml & Cargo.lock
│   └── build_release.ps1
├── mobileSetup/                # Ứng dụng Android (Kotlin + Compose)
│   ├── app/
│   ├── gradle/wrapper/
│   ├── build.gradle.kts & settings.gradle.kts
│   ├── keystore.properties.example
│   ├── PLAN.md                 # Thiết kế chi tiết app Android
│   └── build_apk.ps1
├── scripts/
│   └── bump-version.ps1        # Đồng bộ version giữa PC (Cargo.toml/manifest) và Android (Gradle)
├── .editorconfig
├── .gitattributes
├── .gitignore
├── CHANGELOG.md
├── CONTRIBUTING.md
├── LICENSE
├── PLAN.md                     # Kiến trúc & lộ trình phát triển tổng thể
├── README.md
└── SECURITY.md
```

---

## Hướng dẫn Build & Kiểm thử

### 1. PC App (`pcSetup/`)

Yêu cầu: Windows 10/11 (`x86_64`), Rust toolchain (`stable`, MSVC).

```powershell
cd pcSetup
./build_release.ps1
```

Hoặc chỉ chạy kiểm thử & lint workspace:

```powershell
cd pcSetup
cargo test --offline --workspace
cargo clippy --offline --workspace -- -D warnings
```

### 2. Android App (`mobileSetup/`)

Yêu cầu: JDK 17 hoặc JDK 21, Android SDK (`compileSdk 35`).

```powershell
cd mobileSetup
./build_apk.ps1
```

Hoặc chỉ chạy unit tests:

```powershell
cd mobileSetup
.\gradlew.bat testDebugUnitTest --no-daemon
```

> **Lưu ý bảo mật:** Các tệp khóa ký (`*.jks`, `keystore.properties`), cấu hình SDK cục bộ (`local.properties`), token runtime (`tokens.json`) và file build (`target/`, `app/build/`, `*.exe`, `*.apk`, `*.WebView2/`) đều đã được loại trừ trong [`.gitignore`](./.gitignore). Tham khảo [`mobileSetup/keystore.properties.example`](./mobileSetup/keystore.properties.example) khi cấu hình ký release thủ công.

---

## Quy trình phát hành bản mới (GitHub Release CI/CD)

Workflow [`.github/workflows/release.yml`](./.github/workflows/release.yml) tự động build cả **PC Setup (`Gravity-Remote-Setup.exe`)**, **Android APK (`GravityRemote.apk`)** và tệp kiểm tra **`SHA256SUMS.txt`** khi bạn đẩy tag `vX.Y.Z`.

### Bước 1: Cấu hình Secret ký APK trên GitHub (làm 1 lần để Android nâng cấp đè mượt mà)

Để APK tải từ GitHub Releases cài đè được lên bản đã cài trước đó mà không bị lỗi khác chữ ký, xuất keystore local sang Base64 trên PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("mobileSetup\gravity-remote-release.jks")) | Set-Clipboard
```

Sau đó vào **GitHub Repo → Settings → Secrets and variables → Actions** và thêm các Repository Secrets:

| Secret Name | Giá trị |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Chuỗi Base64 vừa copy |
| `ANDROID_KEYSTORE_PASSWORD` | Mật khẩu keystore (`storePassword`) |
| `ANDROID_KEY_ALIAS` | Alias khóa (`gravityremote`) |
| `ANDROID_KEY_PASSWORD` | Mật khẩu khóa (`keyPassword`) |

### Bước 2: Tăng phiên bản & đẩy Tag

```powershell
.\scripts\bump-version.ps1 -Version 1.0.1
git add -A
git commit -m "chore(release): bump version to v1.0.1"
git tag v1.0.1
git push origin main --tags
```

---

## Tài liệu & Đóng góp

- Lộ trình kỹ thuật tổng thể: [`PLAN.md`](./PLAN.md)
- Thiết kế ứng dụng Android: [`mobileSetup/PLAN.md`](./mobileSetup/PLAN.md)
- Lịch sử thay đổi: [`CHANGELOG.md`](./CHANGELOG.md)
- Hướng dẫn đóng góp: [`CONTRIBUTING.md`](./CONTRIBUTING.md)
- Chính sách bảo mật: [`SECURITY.md`](./SECURITY.md)
- Giấy phép mã nguồn mở: [`LICENSE`](./LICENSE)
