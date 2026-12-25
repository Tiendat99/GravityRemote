<div align="center">

<img src="mobileSetup/app/src/main/res/drawable-nodpi/ic_brand_logo.png" alt="Gravity Remote Logo" width="96" height="96" />

# Gravity Remote

**Buồng lái Máy trạm AI Đa Hãng cho Windows — One Cockpit. Every AI CLI. Zero Cloud Lock-in.**
Điều phối song song **Claude Code, OpenAI Codex & Antigravity** (hướng tới mở rộng custom ACP/BYOK CLI) từ Android (`8.0+`) hoặc iOS/Web PWA qua **Wi-Fi LAN trực tiếp, Embedded Iroh E2EE (4G/5G), hoặc Tailscale Serve HTTPS**.

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Tiendat99/GravityRemote?label=Release&color=0ea5e9)](https://github.com/Tiendat99/GravityRemote/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11%20%7C%20Android%208.0%2B%20%7C%20iOS%2FWeb%20PWA-38bdf8)](#tải-trực-tiếp)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

[**English**](./README.md) | **Tiếng Việt**

</div>

---

## Tại sao vẫn cần Gravity Remote khi đã có Google Antigravity Mobile?

App chính chủ **Google Antigravity Mobile** (21/12/2026) rất tốt nếu bạn chỉ dùng Gemini/Antigravity cloud agent trên Android 14+/iOS 26+. **Gravity Remote** phục vụ một bài toán khác — **buồng lái máy trạm Windows đa hãng, local-first, không khóa hệ sinh thái**:

| Khả năng | Gravity Remote | App chính chủ đơn hãng |
| :--- | :--- | :--- |
| **Đa hãng AI CLI (`Claude Code` + `Codex` + `Antigravity`)** | **Có** — chạy song song, **Session Handoff** & **Turn Fork** chéo CLI | Chỉ 1 hãng duy nhất |
| **PowerShell Terminal & Smart Run (`localhost:<port>` + Stdin)** | **Có** — ConPTY OSC 133 + backpressure + MCP terminal tools | Không có terminal / service launcher |
| **Git Panel, Partial Hunk Commit & Worktree cô lập** | **Có** — scratch `GIT_INDEX_FILE`, worktree, push recovery | Chỉ xem diff |
| **Time Machine Rewind & Undo tin nhắn** | **Có** — snapshot byte-offset + FR-34 Provenance Gate | Chưa hỗ trợ |
| **Scheduled Tasks (`/loop` & Cron) + Điều phối `#session`** | **Có** — chạy nền tự động kèm hồi phục sau sleep | Không có |
| **Zero-Server E2EE & Điều khiển phần cứng Windows** | **Có** — LAN + Embedded Iroh QUIC, Focus Mode Anti-S0ix, Gaming Mode, WoL, Portable ZIP | Cloud relay / PC phải tự thức |
| **Thiết bị, Khu vực & Tài khoản** | **Android 8.0+ (`minSdk 26`)**, PWA mọi iOS, không chặn EEA/UK/CH hay Enterprise | Android 14+, iOS 26+, giới hạn vùng/gói |

> **Mẹo dùng song song:** Nếu vẫn dùng Google Antigravity Mobile, hãy giữ **Gravity Remote** làm **sidekick vận hành máy trạm** (PowerShell, Git/Worktree, Smart Run) và **phao cứu sinh chuyển context sang Claude Code / Codex** ngay khi hết quota tuần.

---

## Tải Trực Tiếp

Nhấn trực tiếp vào các liên kết bên dưới để tải bộ cài đặt mới nhất từ [GitHub Releases](https://github.com/Tiendat99/GravityRemote/releases/latest):

| Nền tảng | Tệp cài đặt | Yêu cầu hệ thống | Tải xuống trực tiếp |
| :--- | :--- | :--- | :--- |
| **Windows PC** | `GravityRemote-PC-v3.0.0-win64-portable.zip` | Windows 10 / 11 (`x86_64`), **Không cần Runtime phụ (Native GPU GPUI)** | [**Tải Portable `.zip`**](https://github.com/Tiendat99/GravityRemote/releases/latest) |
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
- **Đa CLI trên 1 Agent duy nhất (`Antigravity` + `Claude Code` + `OpenAI Codex`)**: Chạy song song cả 3 AI CLI trên cùng 1 `GravityRemoteAgent.exe`, tự động nhận diện qua Win32 Registry PATH, bảng điều khiển 3 thẻ Guided Install/Login, hot-plug không cần restart, đọc lịch sử 0-subprocess (SQLite `conversation_summaries.db` + JSONL) và **Bàn giao phiên (Session Handoff)** chéo CLI (`POST /api/sessions/{id}/handoff`).
- **Focus Mode (Chống ngủ S0ix) & Chế độ Chơi game Không Lag**: Bật **Focus Mode** từ Android hoặc System Tray để giữ PC thức hoàn toàn qua Modern Standby S0ix (`PowerCreateRequest` + nhịp tim 45s), tùy chọn bật **Màn hình đen đa màn hình** (chạm phím/chuột tự thoát), hiển thị cảnh báo nguồn/pin, nâng độ ưu tiên AI (`NORMAL_PRIORITY_CLASS`) và tạm dừng quét nền thừa. Hỗ trợ **Chế độ Chơi game** tự động (`SHQueryUserNotificationState`), Win32 native IP/MAC, `ProcessJobObject` và tự ngủ phiên nhàn rỗi.
- **Đồng bộ Tức thì & Stream Realtime**: Win32 FileSystem Watcher (`config.json`, 3 kho lịch sử CLI, `.git/HEAD`), đồng bộ delta `/ws/events` (`sync_hello`), stream terminal tác vụ ANSI + dừng `Ctrl+C`, nút **Desktop Handoff** trên Tray và phục vụ ảnh `/api/media` an toàn.
- **Full Commercial PWA (iOS/iPad/Web) & Tailscale Serve HTTPS**: Nút 1 chạm bật `tailscale serve --bg https / http://127.0.0.1:8765` trong PC Setup kèm cách ly loopback chặt chẽ; ứng dụng PWA 100% DOM-safe (`assets/web_ui/`) hỗ trợ offline app-shell, Web Push (VAPID P-256), Multi-CLI Switcher/Handoff, Math/Mermaid SVG/Lightbox/`file:///` Code Viewer, Diff + Git Checkout/Commit/Pull/Push, ANSI Task Terminal, nhập giọng nói Web Speech và khóa **WebAuthn (Face ID / Touch ID)**.
- **Zero-Payload Push & Local Whisper (`push_service.rs`, `transcribe.rs`)**: Tích hợp sẵn RFC 8291/8188 E2EE Web Push & UnifiedPush/`ntfy` (0 byte mã nguồn/prompt/đường dẫn gửi qua bên thứ 3), dedup chuỗi lỗi & chu kỳ quota, lưu subscription bằng DPAPI gắn theo `token_id`, cùng tùy chọn Local Whisper (`POST /api/transcribe`, `<= 5 MiB`).
- **Git Worktree Isolation Pro (`git_service.rs`, `session_manager/`, `server/worktree.rs`)**: Chạy song song nhiều AI agent trên worktree cô lập tại `%LOCALAPPDATA%\GravityRemote\worktrees` (kiểm tra trống đĩa `>= 500 MiB`, seed `.worktreeinclude`, `carryChanges` bằng UUID stash có tự rollback `giveBack`, `git merge-tree` dry-run trước khi merge, bàn giao quyền sở hữu phiên con & tự dọn `git worktree prune`).
- **Đường hầm 4G/5G Độc lập & Bảo mật Chuyên sâu**: Tích hợp sẵn **Embedded Iroh** (`QUIC/TLS 1.3` Ed25519 mTLS) không cần mở port, ghép đôi QR `gravity://pair/v2` (OTPT 120s + đối chiếu mã SAS 6 ký tự), mã hóa khóa/token bằng **Windows DPAPI**, **Server-Side Danger Clamp** (chặn nâng quyền `allow-always` trên 14 nhóm lệnh nguy hiểm + khóa `.mcp.json` chưa duyệt), `ws-ticket` 30s dùng 1 lần, nhật ký `audit.jsonl`, nút Kill-Switch (**Tạm dừng Remote** / **Thu hồi tất cả**) trên Tray và Strict CSP.
- **Tối ưu 3-CLI, Warm Pool & Quota thực (`v2.3.0`)**: Harden 3 driver `agy`/`claude`/`codex` (tự retry stall 30s, `auth_verification`, Claude 6 boot kill-switches + `McpReadinessGate`, Codex 27 `optOutNotificationMethods` + backoff `-32001` + mẹo dừng `thread/archive -> unarchive` trên Windows), `DeltaCoalescer` (16ms/50ms), `CrashLoopBreaker`, `WarmPoolManager` + `corpse-adopt` + Idle Auto-Compact + `BurnForecast`, headroom 3 CLI thật + Near-Limit Triage, và thống kê Warm/Cold Cost Insights (`stats.rs`).
- **In-App MCP Server (`127.0.0.1:0`), Time Machine & Pro Git (`v2.3.0`)**: Streamable-HTTP MCP server (`wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`) bảo vệ bằng Origin/Host/Bearer 32-byte constant-time & giới hạn tool sub-agent; `StatusMachine` + `PromptMirror` đồng bộ khi reconnect; Read-Only Side Chats (`Asides`), `SteerFloat`/`QueueTail`/Early-Stop Unsend, Cross-Engine Turn Fork (`<= 8 KB` ngữ cảnh); Time Machine JSONL Byte-Offset (`timeline.rs`) + Two-Tier Rewind (**FR-34 Provenance Gate** `409`), Scratch `GIT_INDEX_FILE` Partial Hunk Commit (+ cảnh báo Build-Break), và chẩn đoán 7 lỗi `git push` kèm khôi phục 1 chạm.
- **Smart Run, PowerShell OSC 133, Schedules `/loop`, Orchestration, Tìm kiếm 3 CLI & Local Proxy (`v2.4.0`)**: **Smart Run Engine** tự fingerprint (Task/Service, tự bắt URL `localhost:<port>`, Stdin Quick-Reply sau `1.2s`, chẩn đoán lỗi memoized, MCP `read_run_output`); Windows **PowerShell ConPTY OSC 133** ẩn (`133;A/B/C/D;<exit>;gravity`) + Credit Backpressure `200KB/20KB` + `typing-guard` & 5 tool terminal MCP; **Scheduler** cron/`/loop` (hồi phục sau sleep `5p` chờ `60s`, `EngineHolds`, Bypass Safety, Unattended `45m` Latch); điều phối **`#session` & Depth-1** (`PeerLoopGuard` + `ask-gate`); **Tìm kiếm toàn văn 3 CLI** đọc delta anchor 256B + raw pre-filter; và tùy chọn **Local Provider Proxy** (Anthropic <-> OpenAI SSE/tools + Windows DPAPI + HTTPS-only ra Internet).
- **Tự cập nhật Portable ZIP từ xa & tại chỗ (`v2.5.0`)**: Kích hoạt cập nhật PC Host trực tiếp từ Android (**Máy tính → Cập nhật Host**) hoặc qua `GravityRemote.exe` (**Native Rust GPUI → Chẩn đoán & Cập nhật**) — tải `.zip` Portable HTTPS từ GitHub Releases, xác thực **SHA-256 + chữ ký Ed25519**, kiểm tra chống Zip-Slip/symlink, dừng gọn tiến trình nền, bảo toàn thư mục `data/`, thay thế nhị phân và tự khởi chạy lại.
- **Buồng lái Đa Hãng, Worktree Arena & Thiết lập 1 chạm (`v3.0.0`)**: Tự chọn AI mặc định trung lập (`effective_default_provider`), gợi ý chuyển AI khi hết quota, **Worktree Arena** (chạy song song 2–3 AI CLI với `dry_run` & tự dọn tiến trình thua cuộc), schema `custom_providers.json` thử nghiệm chống SSRF, và **Thiết lập 1 chạm** tự mở ngay mã QR khi sẵn sàng.

</td>
<td width="50%" valign="top">

### Ứng dụng Android (`mobileSetup/`)
- **Sub-Account 2 Tầng (`PC -> CLI`), Smart Startup & Chuyển mạch Thông minh**: Chuyển nhanh `PC -> Antigravity / Claude Code / Codex` (`AGY`/`CLD`/`CDX`) với Model, Mode, Reasoning Effort cô lập và bàn giao phiên chéo CLI. **Tự động chuyển mạch `Direct LAN -> Iroh P2P -> Iroh Relay`** kèm hysteresis 10s & badge trạng thái đường truyền, **Deterministic Smart Startup** (grace `1.5s`, ưu tiên #0 Deep-Link, tự chuyển mềm kèm Banner Quay lại/WoL & Anti-Surprise chip), quét Wi-Fi `/24`, mDNS, quét QR `gravity://pair/v2` + SAS, Tailscale và Wake-on-LAN.
- **Điều khiển Focus Mode & Cập nhật Host từ xa**: Bật/tắt **Focus Mode** cho PC, nút 1 chạm **Tắt màn hình PC**, và kiểm tra / kích hoạt **Cập nhật PC Host từ GitHub Releases** kèm tiến trình realtime & cảnh báo phiên AI đang chạy ngay trên `PcFleetScreen` và `WorkspaceScreen`.
- **Nav Bar Thông minh & Quản lý Đa PC**: Quản lý nhiều máy tính, CRUD dự án qua `ProjectManagerSheet` (nhập hợp nhất 3 CLI từ Desktop, `git init`), và `HistoryDrawer` hỗ trợ chuyển Sub-Account, công tắc *"Tất cả CLI"*, **Thu gọn/Mở rộng theo Dự án** và 3 chế độ lọc.
- **Bộ Render Chat Thế hệ mới (AST + LaTeX + Mermaid) & Điều khiển Turn**: Parser CommonMark/GFM AST (`org.jetbrains:markdown`) kèm Incremental Block Cache & Streaming Closure Buffer, bảng GFM 2-pass, danh sách lồng nhau, **LaTeX Native Compose**, **sơ đồ Mermaid Native**, HTML `<details>`, Callout GitHub, liên kết `file:///` mở Code Viewer highlight cú pháp, ảnh Coil 3 + Lightbox Pro, Camera full-res EXIF & chọn nhiều ảnh, Long-Press Action Sheet + Chọn văn bản, Tìm trong chat (`1/N`), xếp hàng prompt, thẻ lựa chọn & duyệt lệnh retry-safe, Quick Reply chips và Xuất `.md`.
- **Zero-Payload Push, Tiết kiệm pin & Voice Inline**: Thông báo đánh thức 0-byte qua UnifiedPush/`ntfy` + sắp xếp ưu tiên *"Cần bạn duyệt"* + tự ngủ WebSocket nền sau 5 phút tắt màn hình khi rảnh (`PUSH_SLEEP`), kèm **Android `SpeechRecognizer` inline** hiển thị sóng âm trực tiếp và stream text Việt–Anh vào `composerDraftByScope`.
- **Git Worktree Pro, Terminal Stream, Bảo mật & Hệ sinh thái**: Tạo/chuyển sửa dở (`carryChanges`)/Diff/Merge 2 bước Dry-Run/xóa **Git Worktree** ngay trên `SessionControlSheet`/`WorkspaceScreen`/`DiffScreen`, xem diff tô màu + **Stage / Commit (AI gợi ý) / Pull / Push / Chuyển nhánh**, terminal tác vụ ANSI + `Ctrl+C`, mã hóa token **fail-closed** Android Keystore (`AES-256-GCM`), **Khóa & Xác thực Bước 2 Sinh trắc học (Step-Up Biometric)** cho lệnh nguy hiểm & chế độ `auto`, và **Widget Màn hình chính Android**.
- **Turn UX Pro, Side Chats, Time Machine & Code Review (`v2.3.0`)**: Hội thoại phụ Chỉ đọc `SideChatSheet` (chế độ `Simple` + *Break down* + thẻ *"Cần bạn quyết định"*), thẻ Next-Step `wrap_up`, `PlanCard` thu gọn được, `TurnSticky`, `EditRollup`, `SteerFloat` & `QueueTail` tương tác, khôi phục prompt khi dừng sớm, Cross-Engine Turn Fork, `BurnForecast` + Warm/Cold Cost Insights + Near-Limit Triage, Time Machine & Two-Tier Rewind (cảnh báo xung đột FR-34), Guided Code Review (`FindingsBar` + `Branch-Safety Guard`), Commit từng phần theo Hunk và khôi phục `git push` 1 chạm.
- **Smart Run, PowerShell PTY, Lịch `/loop`, Orchestration & Tìm kiếm 3 CLI (`v2.4.0`)**: `SmartRunSheet` (Tasks/Services, badge URL `ready`, chip trả lời nhanh Stdin, *"Đưa lỗi vào Chat"* không tự gửi) + tab PowerShell OSC 133 hiển thị trạng thái backpressure; chip `$terminal` và `#session` ngay trong Composer; màn hình `SchedulesScreen` (`EngineHolds`, cron/`/loop`, tùy chọn Worktree); kết quả tìm kiếm toàn văn 3 CLI ±60 ký tự hủy ngang trong `HistoryDrawer`; và thẻ cấu hình Local Provider Proxy trong `SetupScreen`.
- **Failover Quota, Arena, File Explorer, MCP Studio & UX Tối giản (`v3.0.0`)**: Banner chuyển nhanh AI 1 chạm khi chạm giới hạn quota, **Đua đa AI (`ArenaSheet`)** (chỉ hiện khi có ≥ 2 CLI), **Duyệt tệp (`FileExplorerSheet`)** chèn đường dẫn không ghi đè nháp, **Nâng cao → MCP & Rules Studio**, chạm mở trực tiếp kết quả tìm kiếm trong `HistoryDrawer`, hộp thoại xác nhận cho thao tác xóa/đóng/ghi đè, và loại bỏ thuật ngữ kỹ thuật rườm rà.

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
        Auth["AuthManager<br/>Thuần QR v2 + SAS + Token SHA-256"]
        Sess["SessionManager + HistoryStore (WAL)"]
        ACP["AcpProcess (agy acp --stdio)"]
        Setup["GravityRemote.exe<br/>Native Rust GPUI + Portable Updater"]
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

1. **Trên PC Windows (100% Portable ZIP)**:
   - Tải và giải nén `GravityRemote-PC-v3.0.0-win64-portable.zip` vào bất kỳ thư mục có quyền ghi nào, sau đó chạy `GravityRemote.exe` (mọi cấu hình & lịch sử nằm gọn trong `data/`).
   - Bấm **Thiết lập 1 chạm** để tự cấu hình, chạy dịch vụ nền và tự mở ngay mã QR — **không cần WebView2 hay cài đặt vào Windows Registry**.
   - Giữ thẻ **QR v2** mở trên giao diện GPUI (`LAN` / `Tailscale` / `PWA Magic-Link`) — phương thức nhập tay & PIN 6 số đã bị loại bỏ hoàn toàn (`POST /api/pair` trả `410 Gone`).
2. **Trên điện thoại Android**:
   - Tải và cài đặt [`GravityRemote.apk`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) (bật *Cài đặt ứng dụng không xác định* nếu hệ thống hỏi).
   - Mở **Gravity Remote** và bấm **Quét QR** (camera trực tiếp hoặc **Chọn ảnh QR từ thư viện**) để ghép đôi qua `gravity://pair/v2`, rồi xác nhận khớp **mã SAS 6 ký tự** trên PC.
3. **Trên iPhone / iPad / Trình duyệt Web PWA (Tùy chọn)**:
   - Trong GPUI (`GravityRemote.exe`), vào **Bảo mật & Cài đặt** → **Bật Tailscale Serve HTTPS**, rồi dùng camera điện thoại quét **QR Magic-Link PWA** (`#pair=...`) và bấm xác nhận SAS 6 ký tự trên PC. Mở bằng Safari/Chrome → **Thêm vào Màn hình chính** để dùng PWA, Web Push và khóa Face ID / Touch ID.
4. **Truy cập từ xa ngoài Wi-Fi**:
   - Dùng **Embedded Iroh 4G/5G** có sẵn (Android) hoặc **Tailscale Serve HTTPS** (iOS PWA / Web) mà không cần mở port router.

---

## Tính Năng Tự Cập Nhật (GitHub Releases)

Cả ứng dụng **PC** và **Android** kiểm tra phiên bản mới trực tiếp qua GitHub Releases API của [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Kiểm tra chủ động (Manual-Only Check)**: Ứng dụng **không tự động gọi API khi khởi động**. Việc kiểm tra chỉ chạy khi bạn chủ động bấm nút:
  - **Trên PC**: Mở `GravityRemote.exe` (GPUI) → **Chẩn đoán & Cập nhật → Kiểm tra cập nhật**, menu System Tray (**Kiểm tra cập nhật...**), chạy CLI `GravityRemote.exe --check-update`, hoặc bấm trực tiếp từ Android (**Máy tính → Cập nhật Host**).
  - **Trên Android**: Mở **Cài đặt → Cập nhật ứng dụng (GitHub Releases) → Kiểm tra cập nhật**.
- **Xác thực toàn vẹn**:
  - Chỉ cho phép tải qua `HTTPS` từ GitHub Releases.
  - Đối chiếu mã băm **SHA-256** + chữ ký **Ed25519** từ `SHA256SUMS.txt` / tệp `.sig` và kiểm tra cấu trúc gói (chống Zip-Slip & symlink trên Portable `.zip`; `PK` ZIP + `applicationId` `com.gravity.remote` trên Android).
- **Nâng cấp liền mạch trên PC Portable**:
  - Khi cập nhật từ gói Portable `.zip` mới hơn (qua GPUI, `--apply-portable-update` hoặc kích hoạt từ Android), trình cập nhật tự kiểm tra chữ ký, dừng listener nền an toàn, bảo toàn thư mục `data/` (`config.json`, `host_status.json`, `history_index.db`, token DPAPI), thay `GravityRemote.exe` và tự khởi chạy lại agent.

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
│   ├── crates/{core,agent,setup,mobile-bridge}/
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

Workflow [`.github/workflows/release.yml`](./.github/workflows/release.yml) tự động build **`GravityRemote-PC-vX.Y.Z-win64-portable.zip`**, **`GravityRemote.apk`**, **`SHA256SUMS.txt`** và chữ ký Ed25519 `.sig` khi đẩy tag `vX.Y.Z` (hoặc chạy thủ công qua `workflow_dispatch`).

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
