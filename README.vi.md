<div align="center">

<img src="mobileSetup/app/src/main/res/drawable-nodpi/ic_brand_logo.png" alt="Gravity Remote Logo" width="96" height="96" />

# Gravity Remote

**Điều khiển và giám sát các phiên làm việc Antigravity trên PC Windows từ điện thoại Android qua Wi-Fi LAN hoặc Tailscale.**

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Tiendat99/GravityRemote?label=Release&color=0ea5e9)](https://github.com/Tiendat99/GravityRemote/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11%20%7C%20Android%208.0%2B-38bdf8)](#tải-trực-tiếp)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

[**English**](./README.md) | **Tiếng Việt**

</div>

---

## Tải Trực Tiếp

Nhấn trực tiếp vào các liên kết bên dưới để tải bộ cài đặt mới nhất từ [GitHub Releases](https://github.com/Tiendat99/GravityRemote/releases/latest):

| Nền tảng | Tệp cài đặt | Yêu cầu hệ thống | Tải xuống trực tiếp |
| :--- | :--- | :--- | :--- |
| **Windows PC** | `Gravity-Remote-Setup.exe` | Windows 10 / 11 (`x86_64`), WebView2 Runtime | [**Tải `.exe`**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/Gravity-Remote-Setup.exe) |
| **Android Mobile** | `GravityRemote.apk` | Android 8.0+ (`minSdk 26`, `targetSdk 35`) | [**Tải `.apk`**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) |
| **Mã kiểm tra** | `SHA256SUMS.txt` | Kiểm tra toàn vẹn tệp tải về (tùy chọn) | [**Xem SHA-256**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/SHA256SUMS.txt) |

> [!TIP]
> Bạn cũng có thể xem toàn bộ các phiên bản và ghi chú phát hành tại trang [Releases](https://github.com/Tiendat99/GravityRemote/releases).

---

## Tính Năng Nổi Bật

<table>
<tr>
<td width="50%" valign="top">

### Ứng dụng PC Windows (`pcSetup/`)
- **Cài đặt & Chạy nền 1 chạm**: `Gravity Remote Setup.exe` tự động cài đặt và khởi chạy `GravityRemoteAgent.exe` kèm icon System Tray và Windows Scheduled Task.
- **Cầu nối ACP (`agy acp --stdio`)**: Quản lý phiên JSON-RPC 2.0 đầy đủ qua HTTP & WebSocket trên cổng `8765`.
- **Tự động phát hiện không cần cấu hình**: Tích hợp phát sóng mDNS (`_gravity-remote._tcp.local.`), mã QR ghép đôi và quy tắc Windows Firewall chỉ cho phép mạng Private.
- **Web UI dự phòng**: Giao diện web gọn nhẹ tại `assets/web_ui/` khi cần truy cập từ trình duyệt.
- **Nâng cấp an toàn**: Khi chạy `Gravity Remote Setup.exe` bản mới hơn, trình cài đặt sẽ dừng gọn các listener đang chạy, giữ nguyên `config.json` & `tokens.json`, cập nhật tệp thực thi và khởi động lại agent.

</td>
<td width="50%" valign="top">

### Ứng dụng Android (`mobileSetup/`)
- **Tìm PC tức thì**: Quét song song subnet Wi-Fi `/24`, lắng nghe mDNS (`NsdHelper`), quét mã QR offline (CameraX + ZXing, không cần Google Play Services) và hỗ trợ Tailscale.
- **Điều khiển đa PC**: Quản lý nhiều máy tính cùng lúc, chuyển nhanh project (`allowed_roots`) và chạy nhiều phiên ACP song song.
- **Chat Streaming & Duyệt lệnh**: Theo dõi suy nghĩ (Thinking) thu gọn, code block tô màu kèm nút Copy, Slash commands và thông báo nền `ForegroundService` với 3 nút **Allow Once / Allow Always / Deny**.
- **Xem Git Diff & Quota**: Kiểm tra danh sách tệp thay đổi, xem Git diff trực quan, chuyển đổi Model/Mode và theo dõi hạn mức quota.
- **Bảo mật phần cứng**: Token xác thực được mã hóa bằng Android Keystore (`AES-256-GCM`).

</td>
</tr>
</table>

---

## Kiến Trúc Tổng Quan

```mermaid
flowchart LR
    subgraph Mobile["Ứng dụng Android (Kotlin + Jetpack Compose)"]
        UI["5 Màn hình (Fleet, Workspace, Diff, Quota, Setup)"]
        Coord["MultiPcCoordinator + WsSessionClient"]
        Disc["LanScanner + NsdHelper (mDNS) + QR (CameraX/ZXing)"]
        Svc["AgentMonitorService + ApprovalNotifier"]
    end

    subgraph PC["PC Windows (Rust Workspace)"]
        Axum["GravityRemoteAgent (:8765)<br/>Axum REST + WebSocket"]
        Auth["AuthManager<br/>PIN Rate-Limit + SHA-256 Tokens"]
        Sess["SessionManager + Git Service"]
        ACP["AcpProcess (agy acp --stdio)"]
        Setup["Gravity Remote Setup.exe<br/>WebView2 Wizard + Updater"]
    end

    UI <--> Coord
    Coord <-->|"HTTP + WS /ws/sessions/{id}"| Axum
    Disc -->|"GET /api/health & mDNS"| Axum
    Svc <--> Coord
    Axum --> Auth
    Axum --> Sess
    Sess <-->|"JSON-RPC 2.0"| ACP
    Setup -.->|"Cài đặt & Nâng cấp"| Axum
```

---

## Bắt Đầu Nhanh

1. **Trên PC Windows**:
   - Tải và chạy [`Gravity-Remote-Setup.exe`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/Gravity-Remote-Setup.exe).
   - Làm theo trình hướng dẫn để chọn thư mục dự án (`allowed_roots`), đặt mã PIN 6 số, mở Firewall và khởi chạy dịch vụ nền (`GravityRemoteAgent.exe --agent --tray`).
   - Giữ sẵn mã QR hoặc mã PIN trên màn hình.
2. **Trên điện thoại Android**:
   - Tải và cài đặt [`GravityRemote.apk`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) (bật *Cài đặt ứng dụng không xác định* nếu hệ thống hỏi).
   - Mở **Gravity Remote** — ứng dụng sẽ tự động quét mạng Wi-Fi LAN / mDNS để tìm PC, hoặc bấm **Quét QR** để ghép đôi ngay lập tức.
3. **Truy cập từ xa qua Tailscale (Tùy chọn)**:
   - Cài đặt Tailscale trên cả PC và Android, sau đó thêm IP/hostname Tailscale của PC vào ứng dụng để điều khiển mượt mà khi ra ngoài mạng Wi-Fi nội bộ.

---

## Tính Năng Tự Cập Nhật (GitHub Releases)

Cả ứng dụng **PC** và **Android** kiểm tra phiên bản mới trực tiếp qua GitHub Releases API của [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Kiểm tra chủ động (Manual-Only Check)**: Ứng dụng **không tự động gọi API khi khởi động**. Việc kiểm tra chỉ chạy khi bạn chủ động bấm nút:
  - **Trên PC**: Mở `Gravity Remote Setup.exe` → tab **5. Cập nhật → Kiểm tra cập nhật**, menu System Tray (**Kiểm tra cập nhật...**), hoặc chạy CLI `Gravity Remote Setup.exe --check-update`.
  - **Trên Android**: Mở **Cài đặt → Cập nhật ứng dụng (GitHub Releases) → Kiểm tra cập nhật**.
- **Xác thực toàn vẹn**:
  - Chỉ cho phép tải qua `HTTPS` từ GitHub Releases.
  - Đối chiếu mã băm **SHA-256** từ `SHA256SUMS.txt` / release asset digest và kiểm tra chữ ký định dạng tệp (`MZ` PE executable trên Windows; `PK` ZIP + `applicationId` `com.gravity.remote` trên Android).
- **Nâng cấp liền mạch trên PC**:
  - Khi chạy `Gravity Remote Setup.exe` phiên bản mới hơn (qua GUI, `--auto-update` hoặc cập nhật trong app), trình cài đặt tự động dừng `GravityRemoteAgent.exe` và Scheduled Task, giữ nguyên `%LOCALAPPDATA%\GravityRemote\` (`config.json`, `tokens.json`, lịch sử phiên), cập nhật tệp nhị phân trong `%LOCALAPPDATA%\Programs\GravityRemote\`, rồi khởi chạy lại `GravityRemoteAgent.exe --agent --tray` và kiểm tra `/api/health`.

---

## Cấu Trúc Repository

```text
GravityRemote/
├── .github/
│   ├── ISSUE_TEMPLATE/         # Biểu mẫu báo lỗi & đề xuất tính năng
│   ├── workflows/              # CI cho PC (Windows/Rust), Android (Gradle) & Release Publish
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── dependabot.yml          # Tự động kiểm tra cập nhật dependencies hàng tuần
├── pcSetup/                    # Ứng dụng PC (Rust Workspace)
│   ├── .cargo/config.toml
│   ├── assets/                 # Giao diện Setup, Web UI dự phòng, icon & manifest
│   ├── crates/{core,agent,setup}/
│   ├── Cargo.toml & Cargo.lock
│   └── build_release.ps1
├── mobileSetup/                # Ứng dụng Android (Kotlin + Jetpack Compose)
│   ├── app/
│   ├── gradle/wrapper/
│   ├── build.gradle.kts & settings.gradle.kts
│   ├── keystore.properties.example
│   ├── PLAN.md                 # Thiết kế chi tiết app Android
│   └── build_apk.ps1
├── scripts/
│   └── bump-version.ps1        # Đồng bộ version giữa Cargo.toml và Gradle
├── CHANGELOG.md
├── CONTRIBUTING.md
├── LICENSE
├── PLAN.md                     # Kiến trúc & lộ trình tổng thể
├── README.md                   # Tài liệu tiếng Anh
├── README.vi.md                # Tài liệu tiếng Việt
└── SECURITY.md
```

---

## Hướng Dẫn Build Từ Mã Nguồn & Kiểm Thử

### 1. PC App (`pcSetup/`)

**Yêu cầu**: Windows 10/11 (`x86_64`), Rust toolchain (`stable`, MSVC).

```powershell
cd pcSetup
powershell -ExecutionPolicy Bypass -File .\build_release.ps1
```

Hoặc chỉ chạy kiểm thử & lint workspace:

```powershell
cd pcSetup
cargo test --offline --workspace
cargo clippy --offline --workspace -- -D warnings
```

### 2. Android App (`mobileSetup/`)

**Yêu cầu**: JDK 17 hoặc JDK 21, Android SDK (`compileSdk 35`).

```powershell
cd mobileSetup
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

Hoặc chỉ chạy unit tests:

```powershell
cd mobileSetup
.\gradlew.bat testDebugUnitTest --no-daemon
```

> [!IMPORTANT]
> Các tệp khóa ký (`*.jks`, `keystore.properties`), cấu hình SDK cục bộ (`local.properties`), token runtime (`tokens.json`) và tệp build (`target/`, `app/build/`, `*.exe`, `*.apk`, `*.WebView2/`) đều đã được loại trừ trong [`.gitignore`](./.gitignore). Tham khảo [`mobileSetup/keystore.properties.example`](./mobileSetup/keystore.properties.example) khi cấu hình ký release thủ công.

---

## Quy Trình Phát Hành Bản Mới (GitHub Actions CI/CD)

Workflow [`.github/workflows/release.yml`](./.github/workflows/release.yml) tự động build **`Gravity-Remote-Setup.exe`**, **`GravityRemote.apk`** và tệp kiểm tra **`SHA256SUMS.txt`** khi đẩy tag `vX.Y.Z` (hoặc chạy thủ công qua `workflow_dispatch`).

### 1. Cấu hình Secret ký APK trên GitHub (làm 1 lần)

Để APK tải từ GitHub Releases cài đè mượt mà lên bản đã cài trước đó, xuất keystore local sang Base64 trên PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("mobileSetup\gravity-remote-release.jks")) | Set-Clipboard
```

Vào **Settings → Secrets and variables → Actions** trên GitHub và thêm các Repository Secrets:

| Secret Name | Giá trị |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Chuỗi Base64 của `gravity-remote-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Mật khẩu keystore (`storePassword`) |
| `ANDROID_KEY_ALIAS` | Alias khóa (`gravityremote`) |
| `ANDROID_KEY_PASSWORD` | Mật khẩu khóa (`keyPassword`) |

### 2. Tăng phiên bản & Đẩy Tag

```powershell
.\scripts\bump-version.ps1 -Version 1.0.1
git add -A
git commit -m "chore(release): bump version to v1.0.1"
git tag v1.0.1
git push origin main --tags
```

---

## Tài Liệu & Đóng Góp

- Lộ trình kỹ thuật tổng thể: [`PLAN.md`](./PLAN.md)
- Thiết kế ứng dụng Android: [`mobileSetup/PLAN.md`](./mobileSetup/PLAN.md)
- Lịch sử thay đổi: [`CHANGELOG.md`](./CHANGELOG.md)
- Hướng dẫn đóng góp: [`CONTRIBUTING.md`](./CONTRIBUTING.md)
- Chính sách bảo mật: [`SECURITY.md`](./SECURITY.md)
- Giấy phép mã nguồn mở: [`LICENSE`](./LICENSE)
