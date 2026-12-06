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
- **Cài đặt & Chạy nền 1 chạm**: Bảng điều khiển WebView2 song ngữ (`VI` / `EN`) 3 trang (**Bắt đầu & Kết nối**, **Dự án**, **Cài đặt**) với Loading Spinner đồng nhất, Toast phản hồi, 3 bước hướng dẫn trực quan, System Tray và Windows Scheduled Task.
- **Chạy nền Không Lag & Chế độ Chơi game Tự động**: Lấy IP/MAC bằng Win32 native (không gọi PowerShell định kỳ), đọc `.git/HEAD` trực tiếp, Windows Job Object diệt sạch tiến trình con, tự ngủ phiên ACP nhàn rỗi, khóa chạy đơn (Named Mutex) và tự kích hoạt **Chế độ Chơi game** khi chạy game DirectX toàn màn hình (`SHQueryUserNotificationState`) + nút bật/tắt trên Tray.
- **Đồng bộ Tự động Tức thì & Cầu nối ACP (`agy acp --stdio`)**: Win32 FileSystem Watcher theo dõi `config.json`, lịch sử Antigravity và `.git/HEAD`, đẩy delta realtime qua `/ws/events` (`sync_hello`), stream terminal tác vụ dự án hỗ trợ ANSI & dừng `Ctrl+C` (`/ws/projects/{id}/tasks/stream`) và phục vụ ảnh `/api/media` an toàn.
- **Web UI dự phòng**: Giao diện web song ngữ (`VI` / `EN`) Sáng/Tối tại `assets/web_ui/` hỗ trợ render Markdown/bảng an toàn, Drawer thu gọn/mở rộng kèm 3 bộ lọc, nút duyệt lệnh động và ghép đôi nhanh qua `?pin=`.
- **Nâng cấp an toàn**: Khi chạy `Gravity Remote Setup.exe` bản mới hơn, trình cài đặt dừng gọn các listener đang chạy, giữ nguyên `config.json` & `tokens.json`, cập nhật tệp thực thi và khởi động lại agent.

</td>
<td width="50%" valign="top">

### Ứng dụng Android (`mobileSetup/`)
- **Tìm PC tức thì, Ghi nhớ Ngữ cảnh & Deep-Link**: Quét Wi-Fi `/24`, mDNS (`NsdHelper`), quét QR offline (CameraX + ZXing), chuyển mạng Tailscale tự động, Wake-on-LAN (`WoL`), khôi phục trọn vẹn PC/Project/Hội thoại/Model/Mode/Bản nháp sau Cold Start và bấm thông báo nhảy đúng máy & hội thoại.
- **Nav Bar Thông minh & Quản lý Đa PC**: Quản lý nhiều máy tính, CRUD dự án qua `ProjectManagerSheet` (nhập từ Desktop, `git init`), và `HistoryDrawer` hỗ trợ **Thu gọn/Mở rộng theo Dự án** cùng 3 chế độ lọc (**Theo dự án**, **Đang chạy**, **Gần đây**).
- **Bộ Render Chat Thế hệ mới (AST + LaTeX + Mermaid) & Điều khiển Turn**: Parser CommonMark/GFM AST (`org.jetbrains:markdown`) kèm Incremental Block Cache & Streaming Closure Buffer, bảng GFM đồng bộ cột 2-pass (cuộn ngang + bảng toàn màn hình thật + chép CSV/MD), danh sách lồng nhau nhiều cấp, **LaTeX toán học Native Compose** (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`), thẻ **sơ đồ Mermaid Native** (`flowchart`, `sequence`, `state` + phóng to toàn màn hình), thẻ thu gọn HTML `<details>`, Callout GitHub có icon semantic, liên kết `https://` & `file:///` mở Code Viewer tự cuộn tới `#L` + highlight cú pháp, ảnh Coil 3 RAM/Disk cache + Lightbox Pro (double-tap zoom, Lưu & Chia sẻ), Camera full-res EXIF & chọn nhiều ảnh, Long-Press Action Sheet + Chọn văn bản, Tìm trong chat giữ ngữ cảnh (`1/N`), xếp hàng gửi prompt lúc AI đang chạy, thẻ lựa chọn & duyệt lệnh retry-safe, Quick Reply chips, Xuất `.md` và thống kê Turn.
- **Git Thông minh & Terminal Tác vụ Stream**: Xem diff tô màu, thực hiện **Stage / Commit (gợi ý Commit Message) / Pull / Push / Chuyển nhánh Git**, và chạy tác vụ dự án với log ANSI thời gian thực + nút **Dừng (Ctrl+C)**.
- **Bảo mật & Hệ sinh thái**: Tương phản chuẩn WCAG Sáng/Tối, mã hóa token **fail-closed** bằng Android Keystore (`AES-256-GCM`) + chặn sao lưu dữ liệu Android 12+, **Khóa ứng dụng bằng Sinh trắc học / Mã khóa**, và **Widget Màn hình chính Android** (trạng thái PC, lệnh chờ duyệt, % Quota, mở nhanh Workspace & Giọng nói).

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
  - **Trên PC**: Mở `Gravity Remote Setup.exe` → **Cài đặt → Cập nhật ứng dụng → Kiểm tra cập nhật**, menu System Tray (**Kiểm tra cập nhật...**), hoặc chạy CLI `Gravity Remote Setup.exe --check-update`.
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
.\scripts\bump-version.ps1 -Version 1.2.0
git add -A
git commit -m "chore(release): prepare v1.2.0"
git tag v1.2.0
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
