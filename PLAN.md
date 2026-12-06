# KẾ HOẠCH TỐI ƯU & MỞ RỘNG DỰ ÁN: **REMOTE-ANTIGRAVITY (GRAVITY REMOTE v2)**

> **Trạng thái hiện tại (`v1.5.0` — đã triển khai & kiểm chứng Giai đoạn 1–6 / Sprint 1–12):**
> - **Repository chính thức (`Tiendat99/GravityRemote`):** Hoàn tất Sprint 1–12, CI/CD GitHub Actions (`pc-ci.yml`, `android-ci.yml`, `release.yml`), kiểm thử tự động (`cargo test --workspace`: **33/33 đạt**; `gradlew testDebugUnitTest` với JDK 21: **54/54 đạt**) và cơ chế phát hành OTA qua GitHub Releases.
> - **PC (`pcSetup/` — Rust Workspace):** 3 crates `crates/core` (`i18n.rs`, `updater.rs`, `config.rs`, `win.rs` với `ProcessJobObject` + `SingleInstanceGuard` + `SHQueryUserNotificationState`, `network.rs` Win32 `GetAdaptersAddresses`), `crates/agent` (Axum HTTP/WS, ReplayBuffer, mDNS native, Win32 FileWatcher `watcher.rs`, `/ws/events` SyncClock + `sync_hello`, `/ws/projects/{id}/tasks/stream` ANSI + `Ctrl+C`, `/api/media`, Git Stage/Commit/Pull/Push/Branches/SuggestCommit, Idle ACP Reaper + Game Mode, Tray) và `crates/setup` (WebView2 Dashboard VI/EN 3 trang + Loading Spinner/Toast + nâng cấp in-place). *(Tồn đọng nhẹ: `acp.rs::list_all_acp_conversations` vẫn spawn 2 tiến trình `agy acp --stdio` khi hết cache; `web_ui/app.js` vẫn ghép chuỗi HTML + `.innerHTML` cho Markdown — sẽ xử lý triệt để ở Mục 9 và Mục 11).*
> - **Mobile (`mobileSetup/` — Native Kotlin + Jetpack Compose):** Ứng dụng `Gravity Remote` (`com.gravity.remote`) hỗ trợ VI/EN, **Chat Engine AST thế hệ mới** (`org.jetbrains:markdown` + Incremental Cache + Streaming Closure Buffer + bảng 2-pass + Nested Lists + LaTeX Native + Mermaid Card + `<details>`), **Media Pro** (Coil 3 RAM/Disk cache + Lightbox Pro + Camera full-res EXIF + Multi-Pick), **UX chuẩn 3 app chính chủ** (bottom_anchor auto-scroll, scoped Flows, serialized `HistoryReplace`, Long-Press Sheet + Select Text, Search `1/N`, Queue song song nút Stop, Approval retry-safe, WS backoff 30s), **fail-closed `CryptoTokenVault.kt`** + `dataExtractionRules`, tách 3 store (`SessionStreamStore`, `WorkspaceStateStore`, `PcFleetStore`), Nav Bar thông minh, `WorkspaceSessionState` + Deep-Link, Terminal ANSI, Khóa Sinh trắc học và Home Screen Widget.
> - *(Mục 1–8 bên dưới lưu giữ phân tích kiến trúc & lịch sử triển khai `v1.0–v1.5.0`).*
>
> **Lộ trình Hợp nhất Tiếp theo (3 Giai đoạn · 8 Sprint: `Sprint 13 → Sprint 20` · `EC-43 → EC-79`):**
> 1. **Giai đoạn 6 / `v1.5.0` — Mục 8 (`Sprint 10–12` — ĐÃ HOÀN THÀNH):** Đã vá xong toàn bộ 21 lỗi Mobile (`BUG-01..BUG-21`), fail-closed `CryptoTokenVault.kt` (`SEC-00`), nâng cấp Chat Engine AST + LaTeX + Mermaid + `<details>` + Coil 3, và tách `MultiPcCoordinator.kt` thành 3 domain store (`54/54` Android tests đạt).
> 2. **Giai đoạn 7 / `v2.0.0` — Mục 9 (`Sprint 13–15`):** Kiến trúc **Đa CLI Provider** (`Antigravity` + `Claude Code` + `OpenAI Codex`) chung 1 PC Agent, mô hình **Sub-Account 2 tầng** (`PC -> CLI`), **Auto-Detect + Guided Install/Login** trên PC Setup, Handoff giữa các CLI và **Smart Startup Resolver** (`grace 1.5s` + Soft Auto-Switch sang PC online gần nhất).
> 3. **Giai đoạn 8 / `v2.1.0` — Mục 10 (`Sprint 16–17`):** **Security Hardening nền tảng** (Windows DPAPI, Pairing Window 120s + OTPT 256-bit constant-time + SAS 6 ký tự, Dual Rate-Limit + Global Circuit Breaker, `POST /api/auth/ws-ticket` thay `?token=`, Kill-Switch trên Tray, `audit.jsonl`, Step-Up Biometric) và **Standalone Remote 4G/5G Zero-Trust** chốt dùng **Embedded Iroh (QUIC + Ed25519 mTLS + NAT Hole-Punching + Default Blind Relay)** ưu tiên **LAN trực tiếp (`<2ms`)** khi cùng Wi-Fi (giữ tương thích `tailscaleUrl`).
> 4. **Giai đoạn 9 / `v2.2.0` — Mục 11 (`Sprint 18–20`):** Hệ sinh thái hoàn thiện — **Push Notification Zero-Payload** (VAPID RFC 8291 + UnifiedPush/`ntfy` + Adaptive Battery), **Full PWA cho iOS/Web** (DOM-safe chống XSS + `Tailscale Serve HTTPS`), **Git Worktree Isolation** cho đa agent song song, và **nâng cấp Voice-to-Prompt** (inline streaming + Web Speech API + tùy chọn Local Whisper).

---

## 1. Tổng quan kiến trúc hiện tại & Điểm nghẽn đã phát hiện

```mermaid
flowchart LR
    subgraph Phone["Mobile App (mobileSetup - Kotlin Compose)"]
        UI["5 Screens + Cross-PC Banner"]
        Coord["MultiPcCoordinator + WsSessionClient"]
        Disc["LanScanner (/24) + NsdHelper (mDNS) + QR"]
        Svc["AgentMonitorService + ApprovalNotifier"]
    end

    subgraph PC["PC Windows (pcSetup - Rust)"]
        Axum["Axum Server (:8765)<br/>REST + WS + ReplayBuffer"]
        Auth["AuthManager<br/>PIN 429 Lockout + SHA-256 Tokens"]
        Sess["SessionManager<br/>HashMap in-RAM + Mutex"]
        Git["git_service (git.exe)"]
        ACP["AcpProcess (agy acp --stdio)"]
    end

    UI <--> Coord
    Coord <-->|"HTTP + WS /ws/sessions/{id}?token=..."| Axum
    Disc -->|"GET /api/health (sweep /24)"| Axum
    Svc <--> Coord
    Axum --> Auth
    Axum --> Sess
    Axum --> Git
    Sess <-->|"JSON-RPC 2.0 stdin/stdout"| ACP
```

Qua đối chiếu trực tiếp mã nguồn `pcSetup/` và `mobileSetup/`, các vấn đề cần **tối ưu ngay** gồm:

| Nhóm | Phát hiện cụ thể trong code | Tác động thực tế |
| :--- | :--- | :--- |
| **ACP Model & Mode** | `session_manager.rs` (`run_acp_session_loop`) lưu `model` & `mode` trong `SessionInner`, nhưng chỉ dùng `mode == "auto"` để truyền `--dangerously-skip-permissions`; không truyền/đổi `model` hay `mode` (`plan`, `accept-edits`, `default`) xuống `agy acp`, và chưa có `PATCH /api/sessions/{id}`. | Đổi Model/Mode trên điện thoại không tác động thực sự tới `agy acp`, hoặc phải tạo session mới mất ngữ cảnh chat. |
| **Health Latency** | `server.rs` (`api_health`) gọi `agy::agy_version(&exe)` qua `spawn_blocking` trên **mỗi request `GET /api/health`**. | Khi `LanScanner` quét `/24` hoặc nhiều máy probe liên tục, PC bị spawn tiến trình `agy --version` thừa và tăng độ trễ. |
| **ACP Loop & Stderr** | `acp.rs` đọc `stderr` rồi bỏ trống (`while let Ok(Some(_))`); `session_manager.rs` chỉ pop 1 prompt trong `pending_prompt_queue` sau `session/new`, `Cancel` set `status = "idle"` trước khi có `turn_complete`. | Lỗi đăng nhập/quota/CLI từ `stderr` biến mất im lặng; gửi nhiều prompt nhanh dễ kẹt queue; trạng thái `idle`/`running` lệch nhịp khi Cancel. |
| **RAM & Persistence** | `SessionManager.sessions` giữ toàn bộ session và `replay_buffer` trong RAM mãi mãi (kể cả session `closed`); restart `GravityRemoteAgent.exe` làm mất toàn bộ phiên. | Rò rỉ bộ nhớ dần theo thời gian và mất toàn bộ phiên đang làm việc khi reboot/restart agent. |
| **mDNS Bất đối xứng** | Android đã có `NsdHelper` lắng nghe `_gravity-remote._tcp.`, nhưng PC `pcSetup` chưa phát mDNS broadcast. | Mobile luôn phải quét 254 IP `/24` (`LanScanner`) chậm hơn và tốn pin hơn. |
| **Bảo mật Token & WS** | Token truyền qua query `?token=` trên WebSocket (dễ lộ vào log); `tokens.json` ghi trực tiếp `fs::write` chưa atomic; chưa có quản lý/thu hồi từng thiết bị đã pair. | Khó thu hồi riêng 1 điện thoại bị mất; rủi ro file `tokens.json` lỗi nếu tắt máy đột ngột. |
| **Git Diff Payload** | `git_service.rs` (`get_project_diff`) trả toàn bộ `git diff HEAD` 1 lần không giới hạn dung lượng, và không đọc nội dung file mới chưa track (`??`). | Project có file lock/asset lớn làm lag UI Compose hoặc timeout HTTP; không xem trước được file mới AI vừa tạo. |
| **WebSocket Đa PC** | `AgentMonitorService` giữ kết nối WS tới từng session riêng lẻ thay vì 1 kênh notification chung theo PC. | Mở nhiều session trên nhiều PC gây tốn pin và nhiều socket song song ở chế độ nền. |

---

## 2. Giai đoạn 1 — Tối ưu cốt lõi & Độ tin cậy (Optimization Sprint)

### 2.1. Tối ưu PC Agent (`pcSetup/crates/core` & `crates/agent`)

1. **Hoàn thiện vòng đời ACP & hỗ trợ đổi Model/Mode thật (`acp.rs`, `session_manager.rs`, `server.rs`):**
   - Kiểm tra capabilities trả về từ `initialize` / `session/new` của `agy acp --stdio` (tận dụng các phương thức ACP chính thức như `session/set_model`, `session/set_mode`, `session/load` nếu `agy` hỗ trợ; tham khảo flags thực tế của `agy acp --help` gồm `--agent`, `--sandbox`, `--add-dir`, `--dangerously-skip-permissions`, `--process-per-session`).
   - Thêm endpoint `PATCH /api/sessions/{id}` (`{ "model"?: string, "mode"?: string }`) và sự kiện WS `session_config_updated` để đổi Model/Mode ngay trong phiên hiện tại khi ACP hỗ trợ (fallback tạo phiên kèm summary context nếu model bắt buộc khởi tạo lại).
   - Chuẩn hóa state machine của turn: `Initializing -> Idle -> Running -> Cancelling -> Idle -> Closed`. Đảm bảo `pending_prompt_queue` được rút tuần tự mỗi khi nhận `turn_complete`, và chỉ chuyển về `Idle` sau khi `session/prompt` response kết thúc.
   - Bắt ring-buffer 50 dòng `stderr` cuối của `AcpProcess`: khi process thoát bất thường (`Exited(code)`) hoặc lỗi handshake, gửi `error` event kèm thông báo rõ ràng (ví dụ chưa `agy acp --login`, hết quota, sai workspace).

2. **Cache `/api/health` & Tối ưu băng thông (`server.rs`, `git_service.rs`):**
   - Cache `agy_version` trong `AppState` (làm mới nền mỗi 5 phút hoặc khi có request `?refresh=1`) để `GET /api/health` trả về trong `< 1 ms`. Bổ sung trường `protocol_version`, `capabilities` (`["mdns", "patch_session", "multiplex_ws", "file_upload"]`), và `active_sessions`.
   - Nâng cấp `GET /api/projects/{id}/diff`:
     - Hỗ trợ query `?file=<path>&max_bytes=200000` để Mobile tải chi tiết diff theo từng file khi diff tổng quá lớn.
     - Hỗ trợ xem preview an toàn cho file mới untracked (`??`) với kiểm tra binary/UTF-8 và giới hạn dòng.
     - Bỏ qua các file nhiễu mặc định hoặc gắn cờ `truncated: true` khi vượt ngưỡng.

3. **Persistence & Dọn dẹp bộ nhớ (`session_manager.rs`, `config.rs`):**
   - Lưu metadata session + lịch sử sự kiện gần nhất xuống `%LOCALAPPDATA%\GravityRemote\sessions\<id>.jsonl` (có giới hạn dung lượng/retention, ví dụ giữ 7 ngày hoặc 50 phiên gần nhất).
   - Khi `GravityRemoteAgent` khởi động lại, khôi phục danh sách session gần nhất ở trạng thái `dormant`/`resumable` để Mobile vẫn đọc lại được lịch sử và bấm **Resume** khi cần.
   - Tự động dọn các session `closed` khỏi RAM `HashMap` sau TTL (ví dụ 15 phút) để tránh phình bộ nhớ.

4. **Phát mDNS/DNS-SD tự động (`pcSetup/crates/agent`):**
   - Tích hợp crate mDNS-SD nhẹ (quảng bá `_gravity-remote._tcp.local.` với `host_name`, `port`, `protocol_version`).
   - `NsdHelper.kt` trên Android đã sẵn sàng — khi PC phát mDNS, điện thoại tìm thấy PC trong `< 100 ms` ngay khi mở app mà không cần chờ quét 254 IP.

5. **Bảo mật & Quản lý thiết bị (`auth.rs`, `server.rs`, `setup/gui.rs`):**
   - Ghi `tokens.json` theo cơ chế atomic (`write .tmp` + `rename` giống `save_config`).
   - Mở rộng schema `StoredToken` thêm `token_id`, `device_name`, `created_at`, `last_used_at`, `last_ip`.
   - Thêm API quản lý phiên thiết bị: `GET /api/devices` (xem các điện thoại đã ghép đôi), `DELETE /api/devices/{token_id}` (thu hồi quyền từ xa hoặc từ Tray/Setup UI), `POST /api/auth/refresh` (gia hạn token trước khi hết hạn).
   - Hỗ trợ xác thực WebSocket qua frame đầu tiên `{"type":"auth","token":"..."}` (giữ `?token=` cho tương thích ngược nhưng ưu tiên frame auth để không lộ token vào URL).
   - Chuẩn bị tùy chọn **LAN TLS (self-signed cert + SHA-256 fingerprint trong QR)** hoặc **Tailscale HTTPS** cho môi trường Wi-Fi công cộng/công ty.

### 2.2. Tối ưu Mobile App (`mobileSetup/`)

1. **Coalescing Stream & Hiệu năng Compose (`WorkspaceScreen.kt`, `MultiPcCoordinator.kt`):**
   - Gom nhóm (`buffer/throttle ~32–50 ms`) các `text_delta` và `thought_delta` trước khi phát ra `StateFlow` UI để tránh recompose liên tục trên từng token nhỏ, giúp cuộn mượt 60/120fps khi AI xuất code dài.
   - Giới hạn/lazy-expand các `ToolCall` args JSON lớn (> 4 KB) để không lag UI.

2. **Tối ưu kết nối nền & Pin (`AgentMonitorService.kt`, `WsSessionClient.kt`):**
   - Bổ sung kênh **PC Event Multiplexer WebSocket** (`/ws/events` trên PC): khi app chạy nền (`AgentMonitorService`), chỉ giữ **1 WebSocket nhẹ/PC** để nhận `approval_required`, `turn_complete`, `session_error`, thay vì giữ hàng loạt socket `ws/sessions/{id}`.
   - Tự động xử lý chuyển mạng mượt mà giữa **Wi-Fi LAN** <-> **4G/5G + Tailscale** thông qua `ConnectivityManager.NetworkCallback`: khi mất mạng Wi-Fi, tự probe `tailscaleUrl` của các PC đã lưu và reconnect ngay.

3. **Chính xác hóa Luồng Chat & Sync (`MultiPcCoordinator.kt`):**
   - Thêm hàng đợi tin nhắn cục bộ (Optimistic Pending Message với icon đồng hồ) khi Wi-Fi vừa rớt, tự gửi khi `WsSessionClient` vừa `ONLINE` trở lại.
   - Bổ sung nút **Sync/Reload History** và phân biệt rõ tin nhắn từ `ReplayBuffer` với tin nhắn mới.

---

## 3. Giai đoạn 2 — Mở rộng tính năng (Feature Expansion Roadmap)

### 3.1. Nhóm A: Điều khiển Workspace & Code toàn diện từ điện thoại (Ưu tiên cao)

1. **Đính kèm Ảnh / Screenshot từ điện thoại (`Multimodal Prompt`):**
   - Cho phép chọn ảnh từ thư viện hoặc chụp ảnh màn hình/ảnh lỗi trực tiếp trong `WorkspaceScreen` -> upload lên PC (`POST /api/sessions/{id}/attachments`) -> lưu tạm trong thư mục session an toàn -> truyền vào ACP `session/prompt` (block `image` hoặc đường dẫn file đính kèm).
2. **File Explorer & Quick `@file` Autocomplete:**
   - Thêm API `GET /api/projects/{id}/tree` và `GET /api/projects/{id}/file?path=...` (kiểm tra chặt `allowed_roots` + chặn traversal/symlink escape).
   - Trên Mobile, gõ `@` trong Composer để tìm nhanh tên file trong project; chạm vào tên file trong Chat/Diff để mở **Code Viewer** có đánh số dòng & syntax highlight.
3. **Quick Git Actions (Có xác nhận an toàn):**
   - Trên tab `DiffScreen`, bổ sung thao tác có xác nhận 2 bước: **Stage file**, **Commit** (nhập hoặc nhờ AI sinh commit message), **Pull / Push** (tùy chọn bật trong PC Setup để tránh thao tác nhầm).
4. **Quick Command Runner (Task Buttons theo Project):**
   - Tự nhận diện script phổ biến của project (`cargo test`, `gradlew test`, `pytest`, `npm test`, `git status`) hoặc preset người dùng lưu, bấm 1 chạm trên điện thoại để chạy nhanh và xem log stream.

### 3.2. Nhóm B: Đồng bộ sâu hệ sinh thái Antigravity (`~/.gemini/` & ACP Capabilities)

1. **Dynamic Skills, Workflows & Slash Commands Sync:**
   - PC Agent quét `~/.gemini/config/skills/`, project `AGENTS.md`, và danh sách slash commands/MCP servers đang bật (`GET /api/projects/{id}/capabilities`) để Mobile Composer tự động hiển thị menu `/...` và trạng thái MCP server thực tế (không còn hardcode tĩnh ở Mobile).
2. **Hiển thị Subagent / Swarm / Background Tasks:**
   - Phân tách `tool_call` dạng `invoke_subagent`, `run_command` chạy nền, hoặc `update_steps` thành **Live Task Checklist Card** ghim gọn trên đầu `WorkspaceScreen` để theo dõi tiến độ các tác vụ dài từ xa.
3. **Lên lịch & Chế độ giám sát tác vụ dài (`/goal` Mobile Monitor):**
   - Cho phép đánh dấu 1 session là **Watch Mode**: đẩy thông báo tiến độ theo mốc (mỗi step xong / khi cần duyệt / khi hoàn tất hoặc lỗi) kèm âm thanh/rung tùy biến.

### 3.3. Nhóm C: Kết nối từ xa, Phần cứng & Trải nghiệm hệ sinh thái

1. **Tailscale Auto-Integration trong `Gravity Remote Setup.exe`:**
   - Tự phát hiện Tailscale IP / MagicDNS trên Windows, hiển thị song song 2 tab QR (**LAN Wi-Fi** và **Tailscale Remote**) hoặc QR hợp nhất chứa cả `lan` + `ts` URL để Mobile lưu cả 2 địa chỉ trong 1 lần quét.
2. **Wake-on-LAN (WoL):**
   - `/api/health` hoặc `/api/pair` trả kèm **MAC Address** của card mạng chính trên PC.
   - Mobile lưu MAC Address vào `PcProfile`: khi PC đang `Offline`/Sleep trong LAN, hiện nút **Đánh thức PC (Wake-on-LAN)** gửi UDP Magic Packet (port `9`) và tự chờ PC boot lên kết nối lại.
3. **Android Home Screen Widget & Quick Settings Tile:**
   - Widget nhỏ hiển thị: Trạng thái PC (`Online/Offline`), số Approval đang chờ duyệt, % Quota nhóm model chính, và nút mở nhanh Workspace.
4. **Desktop <-> Mobile Handoff:**
   - Trên Tray Menu của PC (`tray.rs`), thêm danh sách các session đang chạy từ điện thoại để mở nhanh Terminal/IDE đúng `cwd` của session đó khi quay lại bàn làm việc.
5. **Làm mới `web_ui/` fallback (`pcSetup/assets/web_ui/`):**
   - Đồng bộ nhẹ giao diện Web UI dự phòng trên trình duyệt để người dùng vẫn điều khiển được từ iPhone/iPad/máy tính khác mà không cần cài APK.

---

## 4. Giai đoạn 3 — Vệ sinh Repository, CI/CD & Chuẩn hóa Kiểm thử

1. **Khởi tạo Git & Bảo mật khóa ký:**
   - Chạy `git init` tại `D:\remote-antigravity`, tạo `.gitignore` loại trừ triệt để:
     - `pcSetup/target/`, `pcSetup/*.WebView2/`, `*.exe` build artifact tạm.
     - `mobileSetup/.gradle/`, `mobileSetup/app/build/`, `mobileSetup/local.properties`, `mobileSetup/*.jks`, `mobileSetup/keystore.properties`.
   - Chuyển `mobileSetup/gravity-remote-release.jks` và `keystore.properties` ra ngoài repo (hoặc giữ local untracked) và dùng template `keystore.properties.example`.
   - Dọn dẹp hoặc ghi chú rõ trong `README.md` về `pc_bridge/` & `mobile_apk/` (legacy placeholders) để tránh nhầm lẫn cho người đóng góp mới.
2. **Cập nhật `README.md` đồng bộ với thực tế:**
   - Hướng dẫn build PC (`pcSetup/build_release.ps1` / `cargo test`), build Android (`mobileSetup/build_apk.ps1` / `./gradlew testDebugUnitTest`), và sơ đồ kiến trúc `pcSetup` + `mobileSetup`.
3. **Mở rộng bộ kiểm thử tự động (Regression & Contract Tests):**
   - **Contract Test PC <-> Mobile:** Khóa chặt JSON schema chung cho `/api/health`, `/api/pair`, `/api/projects`, `/api/sessions`, `/api/usage`, và WebSocket events để thay đổi ở Rust không vô tình làm gãy Kotlin `kotlinx-serialization`.
   - **PC (`cargo test` + `self_tests.rs`):** Bổ sung test cho `PATCH /api/sessions/{id}`, prompt queue tuần tự, `stderr` capture khi `agy` lỗi, token revocation, và `/ws/events` multiplexer.
   - **Mobile (`./gradlew testDebugUnitTest`):** Bổ sung test cho coalescing stream, LAN <-> Tailscale failover, WoL packet builder, và file-diff lazy loader.

---

## 5. Lộ trình thực thi đề xuất (Priority Roadmap)

| Phase | Trọng tâm công việc | Phạm vi chính | Tiêu chí hoàn thành (Verification) |
| :--- | :--- | :--- | :--- |
| **Sprint 0 — Hygiene & Git** | Khởi tạo `.gitignore` + Git repo, cập nhật `README.md`, dọn legacy note. | Root repo, `README.md` | `git status` sạch sẽ, không track `target/`, `WebView2/`, `.jks`, `keystore.properties`. |
| **Sprint 1 — P0 Core Fixes** | Truyền/đổi `model` & `mode` thật cho `agy acp` (`PATCH /api/sessions/{id}`), cache `agy_version` ở `/api/health`, sửa prompt queue + cancel state + bắt `stderr`. | `pcSetup/crates/core`, `pcSetup/crates/agent`, `mobileSetup/.../MultiPcCoordinator.kt` | `cargo test` pass; đổi model/mode từ ĐT tác động thật lên phiên `agy acp`; `/api/health` `< 5ms`. |
| **Sprint 2 — Discovery, Security & Persistence** | PC phát mDNS `_gravity-remote._tcp.`, atomic `tokens.json` + device list/revoke + WS first-frame auth, lưu session JSONL + TTL cleanup, phân trang Git diff + untracked preview. | `pcSetup/crates/agent`, `pcSetup/crates/setup`, `mobileSetup/.../discovery` | Mobile nhận diện PC qua NSD `< 200ms`; restart agent vẫn giữ lịch sử session; thu hồi token từ PC chặn Mobile ngay (`401`). |
| **Sprint 3 — Mobile UX & Battery** | Multiplex WS `/ws/events` cho `AgentMonitorService`, stream coalescing 60fps, Wi-Fi <-> Tailscale auto-failover, dual-QR trong Setup PC. | `pcSetup/crates/agent`, `pcSetup/assets/setup_ui`, `mobileSetup/` | `./gradlew testDebugUnitTest` pass; chuyển từ Wi-Fi sang 4G+Tailscale tự nối lại WS không mất event. |
| **Sprint 4 — Feature Expansion** | Gửi ảnh/screenshot từ ĐT, File Tree + `@file` + Code Viewer, Quick Git Actions, Sync Skills/MCP `~/.gemini/`, Live Subagent Checklist, Wake-on-LAN & Widget. | Full-stack (`pcSetup/` + `mobileSetup/`) | E2E test qua Wi-Fi thật: gửi ảnh + `@file` -> duyệt lệnh -> xem diff -> commit/test -> WoL hoạt động. |

---

## 6. Giai đoạn 4 — Antigravity Desktop Sync, Quản lý Project, Quick Switcher & Tối ưu Contrast/Hiệu năng (Đã triển khai)

### 6.1. Antigravity Desktop Deep Sync & Quản lý Project hai chiều (`pcSetup/` + `mobileSetup/`)
- **Đồng bộ đúng nguồn Antigravity Desktop (`acp.rs`, `session_manager.rs`):**
  - Giải mã đường dẫn Windows percent-encoded trả về từ `agy acp --app-data-dir antigravity` (ví dụ `/e%3A/Anti/gravity-remote` -> `E:\Anti\gravity-remote`), đọc đồng thời phiên từ cả `--app-data-dir antigravity` (Desktop) và `--app-data-dir antigravity-cli` (CLI), gắn `app_data_dir` & `source` chuẩn xác để phân biệt rõ ràng hội thoại **Desktop**, **CLI**, và **Mobile**.
  - `GET /api/desktop/projects`: Tự quét và gom nhóm workspace từ lịch sử Antigravity Desktop (`conversation_count`, `last_active_at`, `is_managed`, `is_git`) để nhập 1 chạm vào danh sách quản lý.
- **CRUD Quản lý Project không cần khởi động lại Agent (`config.rs`, `server.rs`, `setup/gui.rs`, `setup_ui/index.html`):**
  - Mở rộng `BridgeConfig` với `managed_projects` (`ManagedProjectConfig`: `id`, `name`, `path`, `source`, `pinned`, `default_model`, `default_mode`) & `hidden_project_ids`, cập nhật hot-reload `Arc<RwLock<BridgeConfig>>` và phát sự kiện WS `projects_updated`.
  - API REST có xác thực Bearer + chống path traversal: `POST /api/projects` (hỗ trợ tạo thư mục + `git init`), `PATCH /api/projects/{id}` (đổi tên, đổi đường dẫn, ghim, đặt model/mode mặc định), `DELETE /api/projects/{id}`.
  - Trên **PC Setup UI (`Gravity Remote Setup.exe`)**: bổ sung mục Quản lý Project với **Chọn thư mục (Native Folder Picker)**, **Quét từ Antigravity Desktop**, thêm/đổi tên/xóa trực tiếp.
- **Quick Switcher & Phân biệt rạch ròi Desktop / Project / Conversation (`mobileSetup/`):**
  - **`QuickSwitcherSheet` (`⚡`) & Context Attribution Ribbon**: Chuyển nhanh 1-2 chạm giữa mọi Desktop (PC), Project (hiện ghim, branch, số hội thoại), và Conversation (nhãn `DesktopIdentityBadge` mã màu riêng từng PC + nhãn Project + `OriginSourceBadge` `Desktop`/`CLI`/`Mobile`).
  - **`ProjectManagerSheet`**: Thêm, sửa, ghim, đặt model/mode mặc định, xóa project và quét/nhập workspace từ Antigravity Desktop ngay trên điện thoại.
  - **`MultiPcCoordinator` Scope Isolation**: Sửa lỗi rò phiên chéo PC/Project qua `lastSessionByScope` (`pcId:projectId`), bổ sung `openConversationWithAutoProject(conv)`, cache `refreshProjectContext` 25s + in-flight dedupe.
  - **`HistoryDrawerContent` & `QuotaSessionsScreen`**: Nhóm/lọc theo **PC / Project** hoặc **Ngày**, khôi phục danh sách **Phiên ACP đang mở** đa PC kèm nút mở nhanh & đóng phiên.

### 6.2. Sửa lỗi Contrast UI (Light/Dark Mode) & Triệt tiêu Lag/Khựng trên Mobile
- **Hệ thống màu WCAG Semantic (`Theme.kt`, `GravityComponents.kt`):**
  - Bổ sung bộ token semantic đầy đủ (`okContainer`/`onOkContainer`/`okBorder`, `warnContainer`/`onWarnContainer`/`warnBorder`, `dangerContainer`/`onDangerContainer`/`dangerBorder`, `infoContainer`/`onInfoContainer`/`infoBorder`, `accentContainer`/`onAccentContainer`/`accentBorder`, `snackbarBg`/`snackbarText`/`snackbarAction`).
  - Chuẩn hóa **`GravitySwitch`** với màu track/thumb/border rõ nét cho cả trạng thái Bật và Tắt trên nền Light & Dark; sửa triệt để độ tương phản cho Banner cảnh báo chéo PC (`MainActivity`), `ApprovalBannerCard`, `SystemNotice`, `SetupScreen` Update status cards, `PcFleetScreen` badges, và `web_ui/style.css`.
- **Tối ưu hiệu năng 60/120fps (`mobileSetup/`):**
  - `AppPreferencesRepository`: Thêm `.distinctUntilChanged()` trên raw DataStore keys trước khi giải mã Android Keystore AES-GCM khi cập nhật các setting không liên quan.
  - `AgentMonitorService`: Thêm `.distinctUntilChanged()` tránh spam `NotificationManager.notify` mỗi 40ms khi text stream.
  - `GravityApiClient` & `MultiPcCoordinator`: Cache `OkHttpClient` theo timeout khi quét LAN (thay vì tạo 254 client mỗi lần quét) và khử trùng lặp `reconcileOnlineSavedPc` theo phiên quét.
  - `NsdHelper`: Tuần tự hóa `nsd.resolveService` bằng queue an toàn, tránh drop sự kiện `FAILURE_ALREADY_ACTIVE`.
  - `WorkspaceScreen` & `MarkdownCodeView`: Cô lập trạng thái nhập liệu vào `WorkspaceComposer`, bật `shouldAutoScroll` thông minh (không giằng cuộn khi người dùng đọc tin cũ) + nút `"Xuống cuối"`, tắt `SelectionContainer` trong lúc `isStreaming = true` và `key()` theo segment.
  - `PcFleetScreen`, `DiffScreen`, `SetupScreen`: Chỉ chạy `rememberInfiniteTransition` khi `scanState.isScanning`, pre-classify `DiffLine` kèm `key` ổn định trong `LazyColumn`, và debounce `Slider` xuống `onValueChangeFinished`.

---

## 7. Giai đoạn 5 — Kế hoạch Cải thiện Toàn diện (v1.4.0+ Roadmap)

> **Trạng thái:** Đã triển khai hoàn tất toàn bộ 5 Sprint (Sprint 5–9) trên PC (`pcSetup/`) và Android (`mobileSetup/`) + Fallback Web UI. Kiểm thử tự động đạt 100% (`cargo test --workspace`: 33/33 đạt; `gradlew testDebugUnitTest`: 36/36 đạt). Còn lại bước kiểm thử thực tế trên thiết bị thật (game fullscreen DirectX & chuyển mạng Wi-Fi/4G trên điện thoại).

### 7.1. Chẩn đoán Nguyên nhân Gốc rễ (Evidence-Based Audit)

| Vấn đề người dùng gặp phải | Nguyên nhân gốc rễ xác định trực tiếp trong mã nguồn | Mức độ |
| :--- | :--- | :--- |
| **Chat thiếu định dạng** (ảnh, hyperlink, option lựa chọn, bảng, v.v.) | 1. `MarkdownCodeView.kt` chỉ tách ` ``` ` code block + prose cơ bản (`#`, `>`, `-`, `**bold**`, `` `code` ``), **chưa parse** `[label](url)` / `file:///` (hiển thị thô `[CHANGELOG.md](file:///...)`), chưa có GFM Table, chưa có ảnh `![alt](src)`, italic, strikethrough, ordered/task list, callout `[!NOTE]`.<br/>2. `session_manager.rs` (`collect_history_update`, `translate_session_update`) chỉ đọc `content.text`, **bỏ rơi hoàn toàn** ACP content blocks kiểu `image`, `resource_link`, `embedded_resource`, cũng như `locations`, `diff`, `rawOutput` của `tool_call_update`.<br/>3. `ApprovalBannerCard.kt` **hardcode 3 nút cố định** (`allow_once`, `allow_always`, `deny`), bỏ qua mảng `approval.options` động; chưa có thẻ lựa chọn tương tác cho `ask_question` / multiple-choice.<br/>4. `UserMessage` chỉ hiện dòng chữ `"Ảnh đính kèm"` thay vì thumbnail ảnh thực.<br/>5. `web_ui/app.js` gán thẳng `textContent +=`, hoàn toàn không render Markdown. | **P0** |
| **App PC & Android thiếu Loading Spinner (cảm giác bị đơ)** | 1. **PC Setup UI (`setup_ui/index.html` + `gui.rs`)**: Không có CSS spinner; toàn bộ nút IPC (`Lưu & Áp dụng`, `Khởi động lại dịch vụ`, `Kiểm tra lại`, `Đồng bộ từ Antigravity`, `Thêm/Đổi tên/Gỡ dự án`, `Quét chẩn đoán`, `Chạy kiểm thử`, `Xuất báo cáo`, `Gỡ cài đặt`, `Chọn thư mục`) không khóa nút / không xoay spinner trong lúc chờ Rust xử lý 3–15s; màn hình khởi động (`send("init")`) gọi đồng bộ `agy` + PowerShell mà không có skeleton/loader.<br/>2. **Android (`mobileSetup/`)**: `PcRuntimeState.isLoading` đã có trong model nhưng **chưa hiển thị ở bất kỳ UI nào**; mở hội thoại (`openConversation`), tạo phiên mới (`createSession`), đổi Model/Mode (`SessionControlSheet`), nút Sync trong `HistoryDrawer`, các nút Git (`Stage`/`Commit`/`Pull`/`Push`) & mở tệp trong `DiffScreen`, làm mới Quota/Models & đóng phiên trong `QuotaSessionsScreen`, quét Desktop Workspace / ghim / nhập / xóa dự án trong `ProjectManagerSheet`, Wake-on-LAN / xóa thiết bị / ghép đôi QR trong `PcFleetScreen` đều thiếu `CircularProgressIndicator` và thiếu trạng thái disabled chống bấm đúp. | **P0** |
| **PC vẫn mở cửa sổ / giật lag khi đang chơi game mà mở app Android** | 1. **`mdns.rs` chạy PowerShell ngầm mỗi 30 giây 24/7**: `discover_lan_ipv4s()` gọi `network::inspect_network()` -> spawn `powershell.exe` chạy 5 lệnh WMI/CIM (`Get-NetIPAddress`, `Get-NetFirewallRule`, `Get-NetAdapter`...) định kỳ 30s một lần!<br/>2. **Cơn bão tiến trình khi Android vừa mở (`MultiPcCoordinator.refreshPcWorkspace`)**: Gọi song song `/api/projects` (spawn `2×N` tiến trình `git.exe` tuần tự), `/api/models` (spawn `agy models`), `/api/usage` (spawn `agy --print /usage` khởi động **cả phiên agent + toàn bộ MCP/hooks** thay vì dùng `agy usage --json`), và `/api/conversations` (spawn **2 tiến trình `agy.exe acp --stdio` song song** mỗi khi hết cache 15s!).<br/>3. **Mỗi `agy.exe acp --stdio` kéo theo cả cụm tiến trình con + `conhost.exe`**: Kiểm tra thực tế `Win32_Process` ghi nhận **4 tiến trình `agy.exe`** cùng tồn tại dưới `GravityRemoteAgent.exe`, mỗi tiến trình lại mở `conhost.exe`, `cadcraft-cli.exe mcp`, `node.exe` (`agy-fast`), và PowerShell `SessionStart` hook — các tiến trình con này **không kế thừa `CREATE_NO_WINDOW`**, gây chớp cửa sổ console/mất focus game fullscreen (DirectX) và ăn CPU/RAM.<br/>4. **Không có Idle Session Reaper & Game Mode**: `SessionManager` giữ phiên `agy.exe` sống mãi mãi không tự ngủ khi nhàn rỗi; chưa phát hiện trạng thái game toàn màn hình (`SHQueryUserNotificationState`). | **P0** |
| **Nav Bar bên trái (`HistoryDrawer.kt`) thiếu tổ chức & bộ lọc nhanh** | 1. Hiện `HistoryDrawer.kt` trải phẳng toàn bộ hội thoại dưới mỗi nhóm Project mà **không thể thu gọn/mở rộng (Expand/Collapse)** từng Project, khiến danh sách dài khó cuộn khi có nhiều dự án.<br/>2. Chưa có chế độ lọc nhanh **Chỉ hiển thị phiên đang chạy (`Đang chạy`)** hay sắp xếp phẳng **Theo lần tương tác cuối (`Gần đây`)**.<br/>3. Chưa có nút tạo chat nhanh trực tiếp trong từng Project và nút xóa hội thoại thực thi ngay lập tức không có Undo/xác nhận an toàn. | **P0** |
| **Đồng bộ PC <-> Android chưa hoàn toàn tự động (vẫn phải bấm Sync thủ công)** | 1. Kênh `/ws/events` hiện chỉ đẩy một số sự kiện phiên ACP (`approval_required`, `turn_complete`, `session_state`, `projects_updated`), **không đẩy** thay đổi khi Antigravity Desktop/CLI trên PC tạo/cập nhật/đổi tên hội thoại mới, khi PC Setup GUI sửa `config.json` (chỉ kiểm tra `config_mtime` thụ động khi có HTTP call), khi trạng thái Git/Diff thay đổi, hay khi phiên bị đóng từ thiết bị khác.<br/>2. **Lỗi dead-code ở `MultiPcCoordinator.kt:1366`:** Chỉ xử lý `ev is WsEvent.PcEventEnvelope` nên sự kiện top-level `WsEvent.ProjectsUpdated` bị nuốt mất hoàn toàn; ngoài ra `ensurePcEventsSocketConnected()` (`:1352`) return sớm nếu đã có key `pcId` mà **không tạo lại socket khi `baseUrl` đổi** (LAN <-> Tailscale/DHCP IP mới).<br/>3. Khi Android quay lại foreground (`ON_RESUME`) hoặc đổi mạng, chưa có cơ chế `sync_hello` (version cursor) để tự bắt kịp delta. | **P0** |
| **Android quên PC / Project / Conversation / Model cuối khi tắt mở lại app** | 1. **Race condition trong `MultiPcCoordinator.init` (`:197-218`):** `profilesFlow` và `activePcIdFlow` collect trên 2 coroutine tách rời; nếu `activePcIdFlow` phát trước khi `_pcStates` được nạp -> `containsKey(savedActive)` trả `false` và rớt mất, sau đó `profilesFlow` ép `_activePcId = profiles.firstOrNull()?.id` (luôn quay về PC đầu tiên!).<br/>2. `openConversation`, `selectProject`, `selectSession`, `createSession` **không lưu** `activePcId` xuống DataStore (chỉ duy nhất `selectPc` gọi `setActivePcId`).<br/>3. `lastSessionByScope` (`:173`) chỉ nằm trong RAM (`ConcurrentHashMap`), mất sạch khi tắt app -> mở lại luôn rơi vào màn hình New Chat trống thay vì cuộc trò chuyện cuối; `activeProjectId` & `model`/`mode` cuối chưa được khôi phục tức thì từ storage trước khi mạng phản hồi. | **P0** |
| **Bấm vào thông báo chỉ mở app, không nhảy đúng PC & Conversation** | 1. **`ApprovalNotifier.notifyTurnComplete()` (`:157-177`)** không nhận `pcId`/`sessionId`/`projectId` và **không gọi `.setContentIntent(...)`**, lại dùng hash `(pcName + projectName)` gây đè thông báo giữa các hội thoại cùng project.<br/>2. **`MainActivity.handleNotificationIntent()` (`:171-175`):** Không chuyển `currentView = SecondaryView.CHAT` và không đóng `drawerOpen`/`projectManagerPcId` khi đang ở màn hình phụ.<br/>3. **Lỗi Cold-Start Deep-Link:** Khi app bị tắt rồi mới bấm thông báo, `onCreate()` gọi `selectSession()` trước khi `profilesFlow`/`pcStates` kịp nạp -> `st` và `summary` đều `null` nên bị bỏ qua, sau đó `profilesFlow` ghi đè về PC #1!<br/>4. Nếu phiên đến từ `/ws/events` chưa nằm trong `sessionStates`, `selectSession()` không fallback sang `openConversation()`; xoay màn hình có thể kích hoạt lại `intent` cũ; nút duyệt nhanh trên thông báo (`ApprovalActionReceiver`) thất bại im lặng nếu WS đang ngắt. | **P0** |

---

### 7.2. Trụ cột 1 (P0) — Nâng cấp Toàn diện Bộ Hiển thị Chat Giàu Định dạng (Rich Chat Engine)

#### A. Lớp Protocol & Backend PC (`pcSetup/crates/agent/src/session_manager.rs`, `server.rs`)
1. **Bảo toàn đầy đủ ACP Content Blocks (chuẩn `agentclientprotocol`):**
   - Mở rộng `collect_history_update` và `translate_session_update` để xử lý mảng/đối tượng `content` theo trường `type`:
     - `"text"` -> `text_delta` / `thought_delta` / `user_message`.
     - `"image"` (`data` base64, `mimeType`, `uri`) -> lưu file tạm vào `attachments/<session_id>/` (tránh phình JSONL/WS frame nhiều MB) và phát sự kiện `media_block` kèm `media_id`, `url: "/api/sessions/{id}/media/{media_id}"`, `mime_type`, `alt`, `width`/`height` (giữ `thumbnail_base64` nhỏ <= 24 KB nếu cần preview tức thì).
     - `"resource_link"` / `"resource"` -> phát sự kiện `resource_card` (`uri`, `name`, `mime_type`, `preview_text`).
   - Lưu kèm `attachments` (danh sách `media_id` + `filename`) trong sự kiện `user_message` để ảnh người dùng gửi lên hiển thị được **thumbnail thật** cả lúc mới gửi lẫn khi tải lại lịch sử.
2. **Endpoint phục vụ ảnh & tệp an toàn (`GET /api/media` & `GET /api/sessions/{id}/media/{media_id}`):**
   - Cho phép Mobile tải ảnh nhúng trong Markdown dạng `![alt](file:///...)` hoặc đường dẫn tuyệt đối nằm trong `allowed_roots`, `attachments_dir`, hoặc `~/.gemini/antigravity*/brain/<conv_id>/` (artifact ảnh do AI chụp/tạo).
   - Bảo mật nghiêm ngặt: xác thực Bearer token, canonicalize đường dẫn, chặn path traversal/symlink escape, whitelist MIME ảnh (`image/png`, `image/jpeg`, `image/webp`, `image/gif`), giới hạn kích thước tối đa (10 MB) và hỗ trợ query `?max_width=1080` (hoặc nén nhẹ) để tiết kiệm băng thông 4G/Tailscale.
3. **Mở rộng `tool_call` / `tool_call_update` & Tùy chọn tương tác (`ask_question` / `request_permission`):**
   - Bổ sung các trường `kind` (`read`, `edit`, `execute`, `search`, `think`), `locations` (đường dẫn file + dòng), `diff` (`oldText`/`newText`), và `output_preview` vào sự kiện WS `tool_call`.
   - Khi nhận `session/request_permission`, truyền nguyên vẹn danh sách `options` (`optionId`, `name`, `kind`, `description`) sang Mobile; cập nhật `map_decision_to_acp_outcome()` ưu tiên khớp trực tiếp `optionId` trước khi fallback theo `kind`.
   - Hỗ trợ nhận diện `tool_call` dạng `update_steps` (trích xuất danh sách `steps` để phát sự kiện `plan_updated`) và `ask_question` / interactive choice request (phát sự kiện `choice_prompt` với câu hỏi, chế độ `single`/`multi`, danh sách lựa chọn, cho phép trả lời tự do).

#### B. Lớp Render Chat trên Android (`mobileSetup/`)
1. **Kiến trúc Markdown Renderer thế hệ mới (`MarkdownCodeView.kt` + `RichChatComponents.kt`):**
   - **Đánh giá 2 phương án kỹ thuật:**
     - *Phương án khuyến nghị:* Tích hợp **`com.mikepenz:multiplatform-markdown-renderer-m3`** (thuần Jetpack Compose, parser GFM chuẩn AST bằng `jetbrains/markdown`, hỗ trợ `rememberMarkdownState` parse bất đồng bộ trên background thread chống jank khi streaming, cho phép ghi đè từng `MarkdownComponents` cho Table, CodeBlock, Image, Link) + **`io.coil-kt.coil3:coil-compose`** (tải ảnh bất đồng bộ kèm `OkHttp` Bearer token + disk/memory cache).
     - *Phương án dự phòng (zero extra dependency nếu muốn APK siêu nhẹ):* Nâng cấp bộ tách block nội bộ `MarkdownBlock` gồm `Heading`, `Paragraph`, `CodeBlock`, `TableBlock`, `ImageBlock`, `CalloutBlock`, `BulletList`, `OrderedList`, `TaskList`, `Divider`, `QuoteBlock`.
   - **Chi tiết từng định dạng bắt buộc hỗ trợ:**
     - **Hyperlink (`[text](url)`, bare `https://...`, và `file:///...`):**
       - Sử dụng `LinkAnnotation.Clickable` (Compose BOM `2024.12.01`) có gạch chân/màu `palette.accent` rõ ràng, hỗ trợ chạm ngay cả khi bật `SelectionContainer`.
       - Liên kết `https://` / `http://`: mở bằng Android Custom Tabs / trình duyệt mặc định (có kiểm tra scheme an toàn, chặn `javascript:`).
       - Liên kết `file:///D:/...#L10-L20` hoặc tên tệp trong project: nhận diện đường dẫn thuộc workspace hiện tại -> mở trực tiếp **In-App Code & File Preview Sheet** (có đánh số dòng, highlight đúng dải dòng `#L10-L20`, nút "Hỏi AI về tệp này", nút "Sao chép đường dẫn"); nếu là tệp ảnh thì mở **Image Lightbox**!
     - **Hình ảnh (`![alt](src)` + ACP `image` block + ảnh User gửi):**
       - Hiển thị ảnh bo góc trong bong bóng chat với placeholder shimmer khi đang tải, badge lỗi + nút "Thử lại" nếu mất mạng.
       - Chạm vào ảnh mở **Fullscreen Pinch-to-Zoom Lightbox** (phóng to/thu nhỏ, hiển thị caption/alt, nút Lưu về thư viện & Chia sẻ).
       - Bong bóng `UserMessage`: hiển thị hàng thumbnail ngang các ảnh người dùng đã đính kèm (từ cache local hoặc `/api/sessions/{id}/media/...`).
     - **Bảng dữ liệu (GFM Tables `| Col A | Col B |`):**
       - Component `MarkdownTableView`: cuộn ngang mượt mà với thanh chỉ báo cuộn khi bảng rộng hơn màn hình điện thoại; hàng tiêu đề có nền nổi bật (`panelElevated`), hỗ trợ căn lề trái/giữa/phải (`:---`, `:---:`, `---:`), đường viền rõ trên cả Light & Dark mode, render đầy đủ inline markdown bên trong ô (bold, inline code, link), kèm nút **"Mở rộng toàn màn hình"** và **"Chép bảng (CSV/MD)"**.
     - **Option lựa chọn tương tác (`InteractiveChoiceCard` & `ApprovalBannerCard` động):**
       - **`ApprovalBannerCard.kt`:** Thay thế 3 nút cứng bằng danh sách nút/chip sinh động từ `approval.options` (giữ fallback 3 nút mặc định khi `options` rỗng), gắn màu semantic theo `kind` (`allow*` xanh/accent, `reject*` đỏ, custom trung tính) và gửi đúng `optionId`.
       - **`InteractiveChoiceCard`:** Khi AI gọi `ask_question` hoặc gửi danh sách lựa chọn cấu trúc, hiển thị thẻ câu hỏi với nút chọn dạng pill/card (hỗ trợ chọn 1 hoặc chọn nhiều + ô `"Nhập lựa chọn khác..."` + nút `"Gửi lựa chọn"`), sau khi gửi chuyển sang trạng thái đã chọn (hiển thị dấu tích xanh, khóa sửa tránh gửi trùng).
       - **Quick Reply Suggestion Chips:** Khi câu trả lời cuối của AI kết thúc bằng câu hỏi xác nhận hoặc danh sách lựa chọn đánh số ngắn (ví dụ `1. ... / 2. ...` hoặc `Có / Không`), hiển thị tùy chọn các chip gợi ý chạm 1 lần phía trên ô nhập liệu (có thể tắt trong Cài đặt).
     - **Các định dạng bổ sung ("vv"):**
       - Callout/Alert chuẩn GitHub (`> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`) với thanh viền màu semantic + icon tương ứng.
       - Task List (`- [ ]` / `- [x]`), Ordered List (`1.`, `2.`), Nested Lists, Horizontal Rule (`---`), Strikethrough (`~~...~~`), Italic (`*...*`), Bold+Italic (`***...***`).
       - **Code Block nâng cao:** Nút chuyển đổi *Xuống dòng (Wrap)* / *Cuộn ngang*, nút *Mở toàn màn hình*, nút *Sao chép* đổi icon sang dấu `✓` trong 1.5s, và tô màu cú pháp nhẹ (keyword/string/comment) cho các ngôn ngữ phổ biến (Kotlin, Rust, TypeScript, Python, JSON, Bash, SQL).
       - **Live Plan / Checklist Card (`update_steps`):** Thẻ thu gọn ghim ở đầu luồng chat hiển thị tiến độ bước (`3/5 bước`, step đang chạy có spinner xoay, chạm để bung toàn bộ danh sách).
       - **Inline Tool Locations & Diff Preview:** Trong `ActivityDetailsSheet`, hiển thị chip tệp có thể chạm mở File Viewer và diff màu xanh/đỏ ngay trên từng bước `edit`.
2. **Đồng bộ Fallback Web UI (`pcSetup/assets/web_ui/app.js`, `style.css`):**
   - Nâng cấp `text_delta` từ `textContent +=` sang bộ render Markdown an toàn (escape HTML trước, hỗ trợ heading, bold/italic/code, code block có nút Copy, bảng GFM có wrapper `overflow-x: auto`, hyperlink `https://` & badge tệp `file:///`, hình ảnh `<img>`, và nút duyệt lệnh động theo `ev.options`).

---

### 7.3. Trụ cột 2 (P0) — Hệ thống Loading Spinner & Trạng thái Đang xử lý (PC + Android)

#### A. Nguyên tắc Thiết kế UX Đồng nhất
- **Quy tắc 100ms:** Mọi hành động gọi mạng, gọi IPC hoặc chạy lệnh hệ thống đều phải phản hồi thị giác ngay lập tức (`< 100ms`): hiện **spinner xoay**, khóa nút chống bấm đúp (idempotent), và hiển thị trạng thái hoàn tất hoặc lỗi rõ ràng.
- **Không bao giờ để màn hình trống câm:** Mọi màn hình tải dữ liệu đều dùng Skeleton / Shimmer hoặc `CircularProgressIndicator` kèm nhãn mô tả cụ thể (VD: *"Đang tải lịch sử hội thoại..."*, *"Đang đồng bộ danh sách dự án..."*).

#### B. PC Setup Dashboard & Web UI (`pcSetup/assets/setup_ui/index.html`, `crates/setup/src/gui.rs`, `assets/web_ui/`)
1. **Hệ thống CSS Spinner & IPC Action Tracking (`gui.rs` + `setup_ui/index.html`):**
   - Thêm component `.gr-spinner` (`14px` cho nút, `20px` cho thẻ) + lớp `.btn.is-loading` tự động disable và chèn spinner cạnh nhãn nút.
   - Bổ sung giao thức phản hồi IPC `{ "type": "action_status", "action": "...", "status": "running" | "done" | "error", "message": "..." }` từ `gui.rs` để UI biết chính xác thời điểm tác vụ kết thúc (kể cả khi lỗi).
   - **Phủ đầy đủ mọi nút/hành động trên PC Setup:**
     - Khởi động trang (`init`): hiển thị thanh tiến độ/spinner *"Đang kiểm tra trạng thái hệ thống..."* thay vì đứng yên với chữ `"Đang kiểm tra..."` tĩnh.
     - Trang 1: `Thiết lập tự động` (spinner ở nút + spinner xoay tại bước `running` thay cho chấm tĩnh), `Đăng nhập Google` (spinner chờ trình duyệt), `Kiểm tra lại`, `Khởi động lại dịch vụ`, `Thu nhỏ xuống khay hệ thống`.
     - Trang 2 (Dự án): `Đồng bộ từ Antigravity` (spinner + disable vì quét ACP mất vài giây), `Chọn thư mục` (spinner trạng thái *"Đang mở hộp thoại Windows..."*), `Thêm`, `Lưu` (đổi tên), `Gỡ`, `+ Nhập` (theo từng hàng dự án).
     - Trang 3 (Cài đặt): `Lưu & Áp dụng`, `Kiểm tra cập nhật`, `Tải & Cài đặt`, `Quét chẩn đoán hệ thống`, `Chạy bộ kiểm thử`, `Xuất báo cáo JSON`, `Gỡ cài đặt`.
   - Thêm **Toast notification** gọn ở góc dưới phải PC Setup khi hoàn tất lưu/cài đặt/đồng bộ/lỗi.
2. **Fallback Web UI (`pcSetup/assets/web_ui/`):**
   - Bổ sung spinner trên nút `Kết nối (PIN)`, mục hội thoại đang mở trong drawer, nút gửi khi đang tạo phiên mới, tab `Thay đổi (Diff)` và `Hạn mức (Usage)`, và select Model/Mode khi gọi `PATCH /api/sessions/{id}`.

#### C. Ứng dụng Android (`mobileSetup/`)
1. **Thành phần dùng chung trong `GravityComponents.kt`:**
   - Nâng cấp `GravityPrimaryButton`, `GravityTonalButton`, `GravityOutlinedButton`, `GravityDangerButton` thêm tham số `loading: Boolean = false` (tự động set `enabled = enabled && !loading` và hiển thị `CircularProgressIndicator(16.dp, strokeWidth = 2.dp)`).
   - Thêm `GravityIconLoadingButton(loading: Boolean, icon, onClick)` cho các nút icon Refresh / Sync / Delete.
   - Thêm `InlineLoadingBanner` / `ShimmerPlaceholder` cho danh sách & vùng chat.
2. **Bản đồ Action Loading State trong `MultiPcCoordinator.kt`:**
   - Quản lý `StateFlow<Set<String>>` (`busyActions`, ví dụ `"sync_convs:$pcId"`, `"open_conv:$convId"`, `"patch_cfg:$sessionId"`, `"refresh_usage:$pcId"`, `"refresh_models:$pcId"`, `"refresh_desktop_proj:$pcId"`, `"wake:$pcId"`, `"delete_conv:$convId"`, `"close_sess:$sessionId"`, `"pair_qr"`) kết hợp với `SessionLiveState.isHistoryLoading` / `isConnecting` / `isSendingApproval` và `PcRuntimeState.isLoading`.
3. **Phủ spinner toàn diện trên tất cả màn hình Android:**
   - **`WorkspaceScreen.kt`:**
     - Thanh trạng thái kết nối/tải lịch sử ở đầu chat khi `openConversation` đang chờ `POST /open` + `history_replace` (thay vì màn hình trắng).
     - Hiệu ứng *Đang khởi tạo phiên...* / *Đang chờ phản hồi đầu tiên...* (spinner + 3 chấm nhịp nhẹ) ngay sau khi bấm gửi và trước khi token đầu tiên về.
     - Spinner ở nút đính kèm ảnh trong lúc nén/mã hóa ảnh từ Camera/Thư viện.
     - Dialog spinner nhẹ khi đang ghép đôi ngay sau khi quét mã QR.
   - **`SessionControlSheet.kt`:** Spinner cạnh mục Model / Mode đang áp dụng `PATCH /api/sessions/{id}` (khóa chọn lại cho tới khi PC xác nhận).
   - **`ApprovalBannerCard.kt`:** Spinner trên nút quyết định vừa bấm + disable các nút khác cho đến khi nhận `approval_resolved`.
   - **`HistoryDrawer.kt`:**
     - Xoay mượt icon `Sync` khi đang đồng bộ lịch sử.
     - Hiển thị spinner nhỏ bên cạnh PC trong Header/Account Switcher khi `pc.isLoading == true`.
     - Hiển thị spinner thay cho icon thùng rác trên đúng dòng hội thoại đang mở (`openConversation`) hoặc đang xóa (`deleteConversation`).
   - **`DiffScreen.kt`:**
     - Thay chữ `"Đang tải diff..."` bằng `CircularProgressIndicator` + nhãn rõ ràng; nút Refresh xoay khi đang tải.
     - Nâng cấp `SmallGitBtn` hỗ trợ `loading: Boolean` cho `Stage`, `Commit`, `Pull`, `Push` (khóa bấm đúp trong lúc chạy git!).
     - Spinner khi tải nội dung file trong tab *Tệp* (`fetchProjectFile`).
   - **`QuotaSessionsScreen.kt`:**
     - Spinner trên 2 nút Refresh (Quota & Models) và khung skeleton khi chưa có dữ liệu Quota.
     - Spinner trên nút `Đóng phiên` và `Chat ngay` theo từng item.
   - **`PcFleetScreen.kt`:**
     - Hiển thị spinner thật (`CircularProgressIndicator`) trong nút xác nhận của `PairPinDialog`, `ManualPcDialog`, khi quét QR, khi gửi `Wake-on-LAN`, khi tải/thu hồi `Thiết bị đã ghép đôi`, và badge spinner trên `PcDeviceCard` khi `runtime.isLoading == true`.
   - **`ProjectManagerSheet.kt`:**
     - Spinner khi đang tải danh sách dự án & quét workspace Antigravity Desktop; spinner trên từng nút `Ghim`, `Xóa`, `+ Nhập`, và trong nút lưu của `AddProjectDialog` / `EditProjectDialog`.
   - **`SetupScreen.kt`:** Spinner inline bên trong nút `Kiểm tra cập nhật` và nút `Lưu cổng & Quét`.

---

### 7.4. Trụ cột 3 (P0) — Triệt tiêu Mở Cửa sổ & Giật Lag khi Chơi game trên PC (Zero-Impact Background Agent)

#### A. Diệt tận gốc nguồn gây Lag & Chớp Cửa sổ
1. **Loại bỏ hoàn toàn PowerShell 30 giây/lần trong `mdns.rs` & `network.rs`:**
   - Thay lời gọi `network::inspect_network()` (spawn `powershell.exe` mỗi 30s!) trong `mdns.rs` và `api_health` bằng **Win32 Native IP Helper API** (`GetAdaptersAddresses` qua `windows-sys` hoặc crate thuần Rust gọn nhẹ `if-addrs`) để lấy danh sách LAN IPv4 + Tailscale IP + MAC Address trực tiếp trong RAM (`< 0.5ms`, **0 subprocess**, **0 PowerShell**, **0 CPU spike**).
   - Giữ PowerShell chỉ cho các thao tác hiếm khi chạy theo yêu cầu người dùng trong Setup GUI (mở tường lửa UAC, tạo Scheduled Task).
2. **Cắt bỏ "Cơn bão tiến trình" khi Android vừa mở app (`MultiPcCoordinator.kt`, `server.rs`, `session_manager.rs`, `agy.rs`, `acp.rs`):**
   - **Thay `agy --print /usage --output-format json` bằng `agy usage --json`:** Tránh khởi chạy cả runtime agent + MCP servers + hooks chỉ để đọc quota; tăng TTL cache usage lên 5 phút và **chỉ gọi lazy khi người dùng mở màn hình Hạn mức** (không gọi sẵn trong `refreshPcWorkspace` mỗi khi mở app Android!).
   - **Tối ưu `/api/conversations` (hết spawn 2 `agy acp --stdio` mỗi 15 giây):**
     - Đọc danh sách hội thoại trực tiếp từ kho cục bộ gọn nhẹ (metadata `conversation_summaries.db` / `agy conversations list` + `sessions/*.meta.json` của Gravity Remote) với cache 120s + `in-flight singleflight dedupe` (nhiều request tới cùng lúc chỉ chạy 1 lần, không nhân đôi tiến trình!).
     - Chỉ dùng `agy acp` khi người dùng **thực sự mở hoặc gửi tin nhắn** vào một hội thoại, hoặc bấm nút *Đồng bộ sâu* (Force Refresh).
   - **Tối ưu `/api/projects` (0 tiến trình `git.exe` khi mở app):**
     - Đọc nhánh hiện tại trực tiếp từ file `.git/HEAD` bằng `std::fs::read_to_string` (`< 0.1ms`, 0 subprocess!).
     - Cache trạng thái `dirty` theo project với TTL 60s (hoặc chỉ kiểm tra `git status` cho project đang active / khi mở màn hình Diff), không chạy `2×N` tiến trình `git.exe` mỗi lần Android mở lên.
   - **Mobile mở app siêu nhẹ (`MultiPcCoordinator.kt`):**
     - Khi khởi động app Android và đã có PC đã lưu: ưu tiên **probe trực tiếp PC đã lưu + lắng nghe mDNS thụ động** trước; chỉ chạy quét toàn mạng `/24` (`startLanScan`) khi người dùng mở màn hình *Máy tính & Kết nối* hoặc khi không tìm thấy PC đã lưu nào.
3. **Cách ly tiến trình con, Ngăn 100% cửa sổ console/focus-steal & Dọn tiến trình mồ côi (`win.rs`, `acp.rs`, `session_manager.rs`):**
   - **Windows Startup Flags chuẩn tuyệt đối:** Khi spawn mọi tiến trình nền, thiết lập đồng thời `CREATE_NO_WINDOW | CREATE_NEW_PROCESS_GROUP | BELOW_NORMAL_PRIORITY_CLASS` cùng `STARTUPINFOW` có `dwFlags = STARTF_USESHOWWINDOW` và `wShowWindow = SW_HIDE` (để cả tiến trình cha lẫn tiến trình con kế thừa ẩn cửa sổ và không tranh chấp CPU với game!).
   - **Windows Job Object (`JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`):** Gắn mỗi `AcpProcess` (và toàn bộ cây con: `agy.exe`, `conhost.exe`, MCP servers, hooks) vào một Job Object riêng — khi đóng phiên hoặc tắt/restart Agent, hệ điều hành đảm bảo **diệt sạch 100% tiến trình con**, không bao giờ để rò rỉ tiến trình zombie.
   - **Tắt tính năng nặng không cần thiết cho phiên probe ngắn:** Khi buộc phải gọi `agy` chỉ để lấy metadata (`models`, `version`, `usage`), luôn truyền env `AGY_CLI_DISABLE_AUTO_UPDATE=1` + `--disable-telemetry` + cờ hạn chế nạp MCP/plugin nếu CLI hỗ trợ, ngăn tuyệt đối việc kích hoạt `cadcraft-cli.exe` hoặc script hook bên thứ ba khi chỉ liệt kê danh sách.
   - **Idle ACP Session Reaper & Cap giới hạn:**
     - Tự động đưa các phiên `agy acp --stdio` không hoạt động quá **10 phút** (cấu hình được, mặc định 10 phút) về trạng thái `dormant` (giải phóng hoàn toàn `agy.exe` + MCP servers khỏi RAM/CPU nhưng vẫn giữ nguyên lịch sử JSONL trên đĩa để mở lại tức thì).
     - Giới hạn số phiên ACP sống đồng thời tối đa (VD: mặc định `2` phiên theo chính sách LRU — phiên cũ nhất đang `idle` tự ngủ khi mở phiên thứ 3).
   - **Single-Instance Guard & Zero-GUI Guarantee (`main.rs`, `tray.rs`):**
     - Dùng Windows Named Mutex (`Local\GravityRemoteAgent_SingleInstance` & `Local\GravityRemoteSetup_SingleInstance`).
     - Đảm bảo `GravityRemoteAgent.exe` **tuyệt đối không bao giờ** khởi tạo cửa sổ WebView2/Win32 GUI hay kích hoạt `Gravity Remote Setup.exe` tự động khi có kết nối từ Android.
4. **Chế độ Chơi game / Im lặng Tự động (Gaming / Quiet Mode):**
   - **Tự nhận diện ứng dụng toàn màn hình DirectX/Game trên Windows:** Gọi Win32 API nhẹ `SHQueryUserNotificationState()` (kiểm tra `QUNS_RUNNING_D3D_FULL_SCREEN` / `QUNS_BUSY`, tốn ~0.05ms, 0 subprocess) kết hợp tùy chọn bật/tắt thủ công **"Chế độ Chơi game (Tiết kiệm CPU/GPU)"** ngay trên menu System Tray & PC Setup Settings.
   - Khi Game Mode đang kích hoạt:
     - Trả về dữ liệu cache ngay cho các request đọc thụ động (`/api/health`, `/api/projects`, `/api/conversations`, `/api/models`, `/api/usage`) kèm cờ `"gaming_mode": true` để Mobile hiển thị badge trạng thái nhẹ (VD: *"PC đang ở Chế độ Chơi game — dùng bộ nhớ đệm"*).
     - Hạ mức ưu tiên tiến trình agent/child xuống `IDLE_PRIORITY_CLASS` / `BELOW_NORMAL_PRIORITY_CLASS` và rút ngắn thời gian tự ngủ phiên ACP nhàn rỗi xuống 3 phút.
     - Vẫn cho phép người dùng từ Android chủ động gửi prompt nếu cần (chỉ chạy đúng 1 phiên ACP đang chat), nhưng không chạy bất kỳ tác vụ nền thừa nào gây drop FPS.

---

### 7.5. Trụ cột 4 (P0) — Nav Bar Bên Trái Thông minh (Expand/Collapse & Filter) + Đồng bộ Tự động Tức thì PC <-> Android

#### A. Thiết kế lại Nav Bar bên trái (`HistoryDrawer.kt` + `AppSettings` + `web_ui/`)
1. **Expand / Collapse mượt mà theo từng Project:**
   - Mỗi nhóm Project hiển thị hàng header rõ nét gồm: mũi tên chevron xoay mượt (`0° -> 90°`), icon thư mục (tô màu `palette.accent` cho project đang active), tên Project, **badge số lượng hội thoại**, **chấm trạng thái xanh/vàng nhấp nháy ngay cả khi đang thu gọn** (nếu bên trong có phiên đang chạy hoặc đang chờ phê duyệt!), và nút `+` nhỏ ở cuối hàng để mở ngay **Cuộc trò chuyện mới đúng trong Project đó**.
   - Chạm vào header để đóng/mở danh sách hội thoại bằng animation mượt (`AnimatedVisibility` / `animateContentSize`); bổ sung nút nhỏ *"Thu gọn tất cả / Mở rộng tất cả"* khi có nhiều hơn 2 Project.
   - **Ghi nhớ thông minh:** Lưu `collapsedProjectIds` trong `AppPreferencesRepository` (`AppSettings`); mặc định luôn tự mở sẵn Project đang active và mọi Project đang có phiên `running` hoặc `pendingApproval`.
2. **Thanh chọn chế độ hiển thị ngay trên Nav Bar (Segmented View Switcher — 3 chế độ gọn đẹp, không rối mắt):**
   - **`Theo dự án` (`BY_PROJECT`):** Gom nhóm theo Project có **Expand/Collapse**, bên trong mỗi Project sắp xếp theo lần tương tác cuối mới nhất; Project đang active & Project có phiên chạy nổi lên đầu.
   - **`Đang chạy` (`RUNNING_ONLY`):** Chỉ hiển thị các phiên chat đang thực thi (`running`), đang khởi tạo (`initializing`), đang chờ duyệt (`pendingApproval`), hoặc phiên ACP đang mở hoạt động — kèm **live counter badge** (VD: `Đang chạy · 2`) và chấm xanh/vàng pulsing. Nếu không có phiên nào đang chạy, hiển thị empty state gọn đẹp kèm nút *"Xem tất cả gần đây"*.
   - **`Gần đây` (`RECENT`):** Sắp xếp phẳng thuần theo **thời điểm tương tác cuối cùng (`lastInteractionAt` / `updatedAt` giảm dần)** trên toàn bộ PC hiện tại, phân nhóm thời gian thông minh (*Hôm nay*, *Hôm qua*, *7 ngày qua*, *Cũ hơn*), mỗi dòng có pill tên Project siêu gọn dưới tiêu đề để nhận diện ngữ cảnh ngay lập tức.
   - Ghi nhớ chế độ người dùng chọn (`drawerViewMode` trong `AppSettings`) giữa các lần mở app; khi gõ tìm kiếm, tự động mở rộng các Project có kết quả khớp.
3. **An toàn thao tác & Tương tác 10/10 trong Drawer:**
   - Thay xóa tức thì không hoàn tác bằng **Undo Snackbar (5 giây)** hoặc hộp thoại xác nhận nhẹ khi xóa phiên đang chạy.
   - Hiển thị trạng thái live sync tinh tế ngay dưới tên PC (VD: `Trực tuyến · 7ms · Đã đồng bộ`) thay vì bắt người dùng phải bấm nút Sync; giữ thao tác **kéo để làm mới (Pull-to-Refresh)** như phương án dự phòng vô hình.
   - Đồng bộ đầy đủ tính năng Expand/Collapse theo Project và 3 bộ lọc (`Theo dự án` / `Đang chạy` / `Gần đây`) lên cả **Fallback Web UI (`pcSetup/assets/web_ui/`)**.

#### B. Kiến trúc Đồng bộ Tự động Tức thì PC <-> Android (Zero Manual Sync, Zero Gaming Lag)
Mục tiêu: **Mọi thay đổi phát sinh từ PC (Antigravity Desktop, CLI, PC Setup GUI, Git, Terminal) hoặc từ điện thoại / thiết bị thứ 2 đều tự động cập nhật sang toàn bộ thiết bị còn lại trong `< 1 giây` mà không bao giờ cần bấm nút Sync thủ công**, đồng thời giữ nguyên tiêu chuẩn **0% CPU lãng phí khi chơi game**.

```mermaid
flowchart LR
    subgraph Sources["Nguồn thay đổi trên PC (Event-Driven, 0% CPU Idle)"]
        FS1["config.json<br/>(Setup GUI / API)"]
        FS2["~/.gemini/antigravity*/<br/>conversation_summaries.db"]
        FS3[".git/HEAD & .git/index<br/>(Active Project)"]
        ACP["SessionManager<br/>(ACP Live Sessions)"]
    end

    Watch["Native Win32 FileWatcher<br/>(ReadDirectoryChangesW + Debounce)"]
    Bus["PC State Sync Bus<br/>(Monotonic Version + /ws/events)"]
    Android["Android MultiPcCoordinator<br/>(Persistent /ws/events + ON_RESUME sync_hello)"]
    Web["Fallback Web UI & PC Setup UI"]

    FS1 --> Watch
    FS2 --> Watch
    FS3 --> Watch
    Watch --> Bus
    ACP --> Bus
    Bus <-->|"Delta Events + sync_hello"| Android
    Bus <-->|"Live Events"| Web
```

1. **Event-Driven FileSystem Watcher trên PC (`notify` crate — Win32 `ReadDirectoryChangesW`, ~0% CPU khi idle):**
   - **Theo dõi `config.json`:** Khi người dùng thêm/sửa/xóa Project, đổi PIN, đổi ngôn ngữ hoặc cài đặt trong **PC Setup GUI**, `GravityRemoteAgent` lập tức nạp lại cấu hình và phát `projects_updated` + `pc_config_updated` qua `/ws/events` tới mọi điện thoại đang kết nối.
   - **Theo dõi lịch sử Antigravity Desktop & CLI (`~/.gemini/antigravity*/conversation_summaries.db`, `-wal`, `sessions/*.meta.json`):** Debounce `600ms` -> đọc metadata nhẹ trực tiếp (**không spawn `agy acp`**) -> phát sự kiện delta `conversations_updated` (kèm `updated_items` / `removed_ids` / `sync_version`) qua `/ws/events`. Nhờ vậy, vừa mở/nhắn tin trên Antigravity Desktop là trên Android tự nhảy lên đầu danh sách *Gần đây* tức thì!
   - **Theo dõi `.git/HEAD` & `.git/index` của Project đang mở:** Debounce `1000ms` (tạm hoãn nếu PC đang ở Game Mode) -> phát `project_git_updated` (`project_id`, `branch`, `dirty`, `changed_count`) để dấu chấm thay đổi ở thanh công cụ và màn hình Diff luôn chính xác tuyệt đối.
2. **Mở rộng Giao thức `/ws/events` với Version Cursor (`sync_hello` / Catch-up Delta):**
   - PC duy trì bộ đếm phiên bản đơn điệu (`SyncClock { projects_v, conversations_v, sessions_v, config_v }`) và phát đầy đủ các sự kiện realtime:
     - `conversations_updated`, `session_created`, `session_state`, `session_closed`, `session_config_updated`
     - `projects_updated`, `project_git_updated`, `pc_status_updated` (kèm `gaming_mode`, `active_sessions_count`), `devices_updated`, `usage_updated`.
   - Khi Android mở lại từ nền (`ProcessLifecycleOwner` / `ON_RESUME`), vừa kết nối lại WebSocket, hoặc vừa chuyển mạng Wi-Fi <-> 4G/Tailscale: Android gửi frame `{"type": "sync_hello", "versions": {...}}`. PC đối chiếu và **chỉ trả về phần chênh lệch (delta)** ngay lập tức — loại bỏ hoàn toàn trạng thái dữ liệu cũ và không tốn băng thông tải lại toàn bộ!
3. **Đồng bộ nội dung hội thoại đang mở hai chiều (Desktop <-> Android Continuity):**
   - Nếu hội thoại người dùng đang mở trên Android nhận thêm tin nhắn mới từ PC Desktop/CLI (nhận biết qua `conversations_updated` hoặc `last_event_id` tăng), `MultiPcCoordinator` tự động nối/cập nhật tin nhắn mới mượt mà vào `LazyColumn` mà **không nhảy mất vị trí đang đọc** và **không làm mất văn bản đang gõ dở** trong Composer.
   - Khi mở từ nhiều thiết bị (2 điện thoại hoặc điện thoại + Web UI): gửi tin nhắn, đổi Model/Mode, duyệt lệnh (`approval_resolved`), hay đóng phiên ở một máy đều phản chiếu tức thì trên máy kia.
4. **Cơ chế chống trễ & Heartbeat thông minh trên Android:**
   - Gắn `ProcessLifecycleOwner` để khi app lên foreground tự kiểm tra socket `/ws/events` (reconnect trong `< 200ms` nếu bị Android Doze đóng ngủ).
   - Ping/Pong nhẹ (25s khi foreground) để phát hiện kết nối "chết ngầm" (half-open TCP khi đổi Wi-Fi) và failover sang Tailscale ngay lập tức.

---

### 7.6. Trụ cột 5 (P0) — Ghi nhớ Ngữ cảnh Phiên, Deep-Link Thông báo Chuẩn xác & Ma trận Edge Cases

#### A. Ghi nhớ Trọn vẹn Ngữ cảnh Làm việc qua Cold Start (`AppPreferencesRepository.kt` + `MultiPcCoordinator.kt`)
1. **Schema `WorkspaceSessionState` lưu bền vững trong DataStore:**
   - Mở rộng `AppPreferencesRepository` lưu nguyên tử (atomic) đối tượng JSON `last_workspace_state`:
     - `lastActivePcId: String?`
     - `lastProjectByPc: Map<String, String>` (nhớ Project cuối của **từng PC**)
     - `lastConversationByScope: Map<String, String>` (`"pcId:projectId"` -> `conversationId` / `sessionId`)
     - `lastActiveConversationId: String?` (cuộc trò chuyện cuối cùng người dùng đang đứng)
     - `lastModelByScope: Map<String, String>` & `lastModeByScope: Map<String, String>` (nhớ Model/Mode cuối kể cả ở màn hình New Chat trước khi tạo phiên)
     - `drawerViewMode: DrawerViewMode` (`BY_PROJECT`, `RUNNING_ONLY`, `RECENT`) & `collapsedProjectIdsByPc: Map<String, Set<String>>`
     - `composerDraftByScope: Map<String, String>` (giữ văn bản gõ dở).
2. **Triệt tiêu Race Condition khi Khởi động (`MultiPcCoordinator.init`):**
   - Hợp nhất `combine(prefs.profilesFlow, prefs.workspaceStateFlow)` thành một luồng khởi tạo **xác định (deterministic)** có cờ `isHydrated: StateFlow<Boolean>`:
     1. Khôi phục ngay lập tức `activePcId` = `lastActivePcId` (nếu còn tồn tại trong `profiles`), chỉ fallback `profiles.firstOrNull()?.id` khi `lastActivePcId` thực sự null hoặc PC đó đã bị xóa.
     2. Khôi phục tức thì `activeProjectId`, `selectedModel`, `selectedMode`, và nạp tin nhắn cache cục bộ từ `ConversationCacheRepository` của `lastActiveConversationId` ngay ở frame đầu tiên (kể cả khi đang Offline!).
     3. Khi PC vừa kết nối Online (`refreshPcWorkspace` hoàn tất), âm thầm đối chiếu và nối lại WebSocket cho `lastActiveConversationId` (nếu không có deep-link thông báo nào đang ưu tiên ghi đè).
   - Mọi điểm thay đổi ngữ cảnh (`selectPc`, `selectProject`, `openConversation`, `openConversationWithAutoProject`, `selectSession`, `createSession`, `startNewChat`, `updateSessionConfig`, bấm thông báo) đều gọi helper thống nhất `persistCurrentWorkspaceScope()`.

#### B. Kiến trúc Deep-Link Thông báo Chuẩn 100% (`ApprovalNotifier.kt`, `ApprovalActionReceiver.kt`, `MainActivity.kt`, `MultiPcCoordinator.kt`)
1. **Đầy đủ Payload & `PendingIntent` riêng biệt cho mọi loại thông báo:**
   - Nâng cấp `notifyTurnComplete()` nhận đủ `(pcId, pcName, sessionId, conversationId, projectId, projectName, title)` và gắn `ContentIntent` trỏ tới `MainActivity` kèm extras: `EXTRA_PC_ID`, `EXTRA_SESSION_ID`, `EXTRA_CONVERSATION_ID`, `EXTRA_PROJECT_ID`, `EXTRA_NAV_NONCE` (UUID duy nhất để chống kích hoạt lại khi xoay màn hình).
   - Sửa notification ID của `notifyTurnComplete()` từ hash `(pcName + projectName)` sang hash `(pcId + ":" + sessionId)` + `PendingIntent` requestCode duy nhất cho từng hội thoại, nhóm thông báo bằng `setGroup("gravity_events")` để nhiều hội thoại hoàn tất cùng lúc **không ghi đè lẫn nhau**.
   - Bổ sung `ContentIntent` thông minh cho `AgentMonitorService` notification: nếu có đúng 1 lệnh đang chờ duyệt, bấm vào nhảy thẳng tới PC & hội thoại đó.
2. **Bộ định tuyến `PendingNotificationTarget` chống lỗi Cold-Start & Warm-Start:**
   - Trong `MainActivity`: khi `onCreate()` hoặc `onNewIntent()` nhận Intent có `EXTRA_PC_ID` + (`EXTRA_SESSION_ID` / `EXTRA_CONVERSATION_ID`):
     - Kiểm tra `EXTRA_NAV_NONCE` chưa từng xử lý (tránh nhảy lại khi xoay màn hình / đổi Dark-Light theme), sau đó xóa extra khỏi Intent (`intent.removeExtra(...)`).
     - Gọi `coordinator.requestDeepLinkNavigation(DeepLinkTarget(...))` phát qua `StateFlow<DeepLinkTarget?>`.
   - Trong `GravityMainShell` (`MainActivity.kt`): lắng nghe `coordinator.navigationEvents` -> lập tức **đóng `drawerOpen = false`, đóng `projectManagerPcId = null`, đóng mọi sheet/dialog đang mở, chuyển `currentView = SecondaryView.CHAT`**.
   - Trong `MultiPcCoordinator`:
     - Chờ `isHydrated == true` (nếu là Cold Start, giữ `pendingDeepLink` trong hàng đợi — **tuyệt đối không để `lastActivePcId` hay `profilesFlow` ghi đè lên target của thông báo!**).
     - Chuyển `activePcId = target.pcId`, `activeProjectId = target.projectId`, lưu xuống DataStore.
     - Nạp ngay tin nhắn cache cục bộ (nếu có) -> mở/nối WebSocket phiên theo chuỗi ưu tiên: (1) đã có trong `sessionStates` -> kích hoạt & nối WS; (2) tìm thấy trong `conversations` hoặc `pcState.sessions` -> gọi `openConversation()`; (3) PC vừa online hoặc phiên dormant -> tự `probeSinglePc`/chờ online tối đa 5s rồi gọi `POST /api/conversations/{id}/open` (nếu PC offline, hiển thị tin cache + banner trạng thái offline & nút *Đánh thức PC*).
3. **Nút Duyệt nhanh trên Thông báo bền vững cả khi WS ngắt (`ApprovalActionReceiver.kt` + PC REST API):**
   - Thêm endpoint REST dự phòng trên PC: `POST /api/sessions/{id}/approvals/{request_id}` (`{ "decision": "..." }`).
   - Trong `ApprovalActionReceiver`, dùng `goAsync()`: ưu tiên gửi qua WS nếu đang `ONLINE`; nếu WS ngắt hoặc app vừa khởi động nền, gọi thẳng REST endpoint trên PC để duyệt lệnh thành công 100%, đồng thời cập nhật/hủy thông báo hoặc báo lỗi rõ nếu đã hết hạn.

#### C. Ma trận Kiểm tra Edge Cases Toàn diện (27 Edge Cases Bắt buộc Kiểm chứng)

| Mã | Nhóm | Tình huống Edge Case | Hành vi chuẩn bắt buộc & Cách kiểm chứng |
| :--- | :--- | :--- | :--- |
| **EC-01** | State Persist | Tắt hẳn app Android (Force Stop / Swipe Kill) khi đang ở PC #2, Project B, Conversation X, Model M, Mode Plan -> mở lại | Khôi phục chính xác 100% PC #2, Project B, Conversation X, Model M, Mode Plan; không bao giờ nhảy về PC #1 hay New Chat. (Unit + Robolectric test) |
| **EC-02** | State Persist | PC/Project/Conversation cuối đã bị xóa trên PC trong lúc tắt app Android | Fallback an toàn theo tầng (`Conversation` -> `New Chat trong Project` -> `Project đầu của PC` -> `Danh sách PC`), dọn pointer cũ, không crash, hiện toast nhẹ nếu cần. |
| **EC-03** | State Persist | Tắt app -> tắt Wi-Fi / PC tắt nguồn -> mở lại app Android | Vẫn mở đúng PC cuối, Project cuối, Model/Mode cuối và **hiện đầy đủ tin nhắn cache** của Conversation cuối ở chế độ xem offline + nút Wake-on-LAN. |
| **EC-04** | State Persist | Đổi Model/Mode ở màn hình New Chat (chưa gửi tin) rồi tắt mở lại app hoặc có background refresh | Giữ đúng Model/Mode vừa chọn theo ưu tiên `activeSession > scopeSelected > projectDefault > pcPreferred > globalDefault`, không bị background sync reset. |
| **EC-05** | State Persist | Đổi PC/Conversation từ nhiều lối vào (Drawer, Notification, ProjectManager, QuotaSessions *"Chat ngay"*, Diff *"Hỏi AI về tệp"*) | Mọi lối vào đều ghi bền vững `lastWorkspaceState` xuống DataStore. |
| **EC-06** | Notification | Bấm thông báo **Turn Complete** hoặc **Approval Required** khi app đã bị tắt hoàn toàn (Cold Start) | Đợi hydrate -> nhảy thẳng vào `CHAT` của đúng PC, đúng Project, đúng Conversation; không bị `profilesFlow` ghi đè sang PC #1. |
| **EC-07** | Notification | App đang mở ở màn hình `Diff`, `Settings`, `PcFleet` hoặc đang mở `HistoryDrawer` / `ProjectManagerSheet` -> bấm thông báo | Tự đóng toàn bộ Drawer/Sheet, chuyển `currentView = CHAT`, nhảy đúng PC & Conversation của thông báo. |
| **EC-08** | Notification | Đang xem PC A, nhận thông báo từ PC B (qua `/ws/events`) -> bấm thông báo | Tự đổi tài khoản sang PC B, lưu `lastActivePcId = PC B`, mở đúng Conversation trên PC B và kết nối WS. |
| **EC-09** | Notification | Sau khi bấm thông báo mở Conversation X, người dùng tự chuyển sang Conversation Y rồi **xoay màn hình** hoặc đổi Dark/Light theme | `EXTRA_NAV_NONCE` đã tiêu thụ -> **không** bị giật ngược về Conversation X. |
| **EC-10** | Notification | Bấm thông báo cũ sau 10 phút khi lệnh duyệt đã hết hạn hoặc đã duyệt từ máy tính | Vẫn nhảy đúng PC & Conversation, tự xóa thông báo cũ, hiển thị trạng thái mới nhất (không kẹt thẻ Approval giả). |
| **EC-11** | Notification | Bấm nút `Cho phép` / `Từ chối` trực tiếp trên màn hình khóa khi WS vừa rớt hoặc tiến trình vừa tỉnh dậy | `ApprovalActionReceiver` dùng `goAsync()` fallback sang `POST /api/sessions/{id}/approvals/{reqId}` -> duyệt thành công, báo thông báo lỗi nếu quá hạn. |
| **EC-12** | Notification | 2 cuộc trò chuyện khác nhau trong cùng 1 Project hoàn tất gần nhau | Hiện **2 thông báo độc lập** (ID theo `pcId:sessionId`), gom nhóm Android Notification Group; bấm thông báo nào nhảy đúng cuộc trò chuyện đó. |
| **EC-13** | Notification | Bấm vào thông báo nền của `AgentMonitorService` khi có đúng 1 lệnh chờ duyệt | Nhảy thẳng vào PC & Conversation đang chờ duyệt đó thay vì chỉ mở màn hình chung. |
| **EC-14** | Auto-Sync | PC phát `projects_updated` / `conversations_updated` (top-level trên `/ws/events`) | Sửa bug dead-code `MultiPcCoordinator.kt:1366`; Android nhận cả top-level events lẫn `PcEventEnvelope` và cập nhật UI trong `< 1s`. |
| **EC-15** | Auto-Sync | Đang stream câu trả lời thì điện thoại rời Wi-Fi sang 4G + Tailscale | `NetworkMonitor` tự failover sang `tailscaleUrl`, reconnect WS kèm `last_event_id` -> phát lại đúng phần thiếu, không lặp tin, không mất approval. |
| **EC-16** | Auto-Sync | Tắt màn hình 20 phút (Android Doze gây kết nối TCP chết ngầm) -> mở khóa lại | `ProcessLifecycleOwner` (`ON_RESUME`) ping WS (timeout 2s), tự reconnect và gửi `sync_hello` nhận delta ngay lập tức. |
| **EC-17** | Auto-Sync | Router DHCP cấp IP LAN mới cho PC hoặc đổi giữa LAN <-> Tailscale | Sửa bug `ensurePcEventsSocketConnected()` (`:1352`): so sánh `activeUrl` hiện tại với `newBaseUrl`; nếu khác -> đóng socket cũ và mở socket mới tới URL mới! |
| **EC-18** | Auto-Sync | Nhắn tin / duyệt lệnh / đổi tên Project từ PC Desktop, Web UI hoặc điện thoại thứ 2 | Điện thoại thứ 1 tự cập nhật tức thì (xóa banner duyệt, hủy notification, nối tin nhắn mới mà không nhảy scroll, không nhân đôi user bubble nhờ `client_msg_id`). |
| **EC-19** | Security | Đổi mã PIN hoặc thu hồi thiết bị từ PC khi Android đang mở | Nhận `401` -> dừng ngay vòng lặp reconnect (không tốn pin), giữ lịch sử cache ở chế độ đọc và hiện nút 1 chạm *"Ghép đôi lại"*. |
| **EC-20** | Rich Chat | Markdown chưa đóng khi đang stream (` ``` `, bảng thiếu cột, link đang gõ dở `[file](file:///...`, `**bold`) | Render an toàn không crash, không vỡ khung, không nhảy layout giật khung hình. |
| **EC-21** | Rich Chat | Bảng 15+ cột, code 500 dòng, ảnh 4K (>5MB), hoặc Diff hàng chục nghìn dòng | Bảng cuộn ngang mượt + nút mở toàn màn hình; PC downsample ảnh (`?max_width=1080`) + Android sample decode chống OOM; Diff cắt ngưỡng + tải từng file. |
| **EC-22** | Rich Chat | Link `file:///` chứa dấu cách (`%20`), tiếng Việt có dấu, `#L10-L25`, chữ hoa/thường ổ đĩa Windows, hoặc file ngoài `allowed_roots` | Giải mã percent-encoding chuẩn, highlight đúng dòng `#L10-L25` trong Code Viewer, báo rõ khi `403 Forbidden` (ngoài workspace). |
| **EC-23** | Composer | Bộ gõ tiếng Việt (Telex/VNI) đang composing, bấm đúp nút Gửi, gửi khi session đang `initializing`, đổi tab khi đang gõ dở | Không cắt mất dấu tiếng Việt, khóa chống gửi đúp, hàng đợi prompt chạy tuần tự không rớt, giữ nguyên bản nháp theo từng scope. |
| **EC-24** | PC Lifecycle | PC Sleep/Hibernate rồi bật lại (hoặc bật bằng Wake-on-LAN) | Win32 native network refresh + FileWatcher tự hồi phục, Android tự kết nối lại trong `< 3s` không cần khởi động lại Agent. |
| **EC-25** | PC Lifecycle | Agent bị tắt đột ngột / nâng cấp bản mới in-place | Windows Job Object tự diệt sạch toàn bộ tiến trình con `agy.exe` + MCP; không rò rỉ port `8765`, không nhân đôi icon khay hệ thống. |
| **EC-26** | PC Lifecycle | Mở đúp `Gravity Remote Setup.exe` khi cửa sổ Setup đang mở | Named Mutex tập trung cửa sổ hiện có lên trước thay vì mở 2 cửa sổ WebView2 tốn RAM. |
| **EC-27** | PC Gaming | Đang chơi game DirectX Fullscreen hoặc Borderless trong lúc người khác mở app Android | Game Mode tự kích hoạt (`SHQueryUserNotificationState`) / nút bật trên Tray: **0 cửa sổ console/GUI**, **0 PowerShell định kỳ**, trả cache tức thì, hạ priority tiến trình nền. |

---

### 7.7. Tiêu chuẩn Chất lượng UX/UI 10/10 (Design Craftsmanship Gate)

Mọi Sprint triển khai phải vượt qua bộ tiêu chí UX/UI 10/10 sau đây trước khi chốt hoàn thành:

| Hạng mục | Tiêu chuẩn bắt buộc (10/10 Bar) |
| :--- | :--- |
| **Hệ thống Thiết kế & Thị giác** | Nhịp khoảng cách thống nhất `4/8/12/16dp`, phân cấp bo góc nhất quán (`12dp` nội dung, `16dp` card, `20–24dp` sheet/drawer, `99dp` pill), phân cấp chữ rõ (Title / Body / Mono / Meta), đạt tương phản **WCAG AA >= 4.5:1** trên cả **Light Mode & Dark Mode** (kiểm chứng cả Android & PC Setup). |
| **Chuyển động & Phản hồi tức thì** | Mọi chuyển trạng thái (Expand/Collapse Project, lọc Drawer, hiện/ẩn Approval, nút Send <-> Stop, hiện ảnh, mở sheet) đều có animation mượt `150–240ms`; **100% hành động > 100ms có Loading Spinner + khóa chống bấm đúp**; dùng Skeleton/Shimmer thay cho màn hình trắng; tích hợp **Haptic Feedback** tinh tế trên Android. |
| **Công thái học 1 tay (Mobile Ergonomics)** | Vùng bấm tối thiểu `44–48dp`, thao tác chính nằm trong tầm ngón cái, vuốt mép trái mở Drawer tự nhiên, `imePadding()` mượt không giật khung hình khi bật/tắt bàn phím, cuộn chat thông minh không giằng tay người dùng khi đang đọc lại tin cũ. |
| **Tính dễ đọc của Nội dung AI** | Code dài/Bảng rộng không bao giờ làm vỡ layout hay cắt chữ; link tệp bấm mở trực tiếp Code Viewer đúng số dòng; ảnh hiển thị sắc nét và phóng to/thu nhỏ mượt 60/120fps; lựa chọn tương tác rõ ràng trạng thái *chưa chọn / đang gửi / đã chọn*. |
| **Trải nghiệm Không gián đoạn (Zero-Friction)** | **0 lần bấm Sync thủ công** trong luồng sử dụng bình thường; giữ nguyên PC/Project/Conversation/Model/Mode cuối sau khi tắt mở lại app; bấm thông báo nhảy trúng đích cả Cold/Warm Start; giữ nguyên bản nháp đang gõ; PC chạy nền vô hình (**0 cửa sổ bật lên, 0 lag game**); thông báo lỗi luôn kèm nút hành động khắc phục (*"Thử lại"*, *"Đánh thức PC"*, *"Ghép đôi lại"*). |

---

### 7.8. Trụ cột 6 (P1–P2) — Các Cải tiến Chọn lọc từ Những Repo Mã nguồn mở Hàng đầu

Tham chiếu kiến trúc và UX từ các dự án dẫn đầu hệ sinh thái AI Agent & Remote Companion (**Zed ACP**, **Happy Coder `slopus/happy`**, **VibeTunnel `amantus-ai/vibetunnel`**, **Open WebUI**, **LobeChat**, **LibreChat**, **RustDesk**):

| Nguồn cảm hứng | Tính năng đề xuất cho Gravity Remote | Giá trị mang lại | Ưu tiên |
| :--- | :--- | :--- | :--- |
| **Open WebUI & LobeChat** | **Thanh thao tác tin nhắn & Tìm kiếm trong Chat:** Nút *Chép Markdown*, *Chép văn bản thuần*, *Thử lại (Regenerate)*, *Chỉnh sửa & gửi lại prompt trước*, *Xuất hội thoại ra `.md`*, và thanh **Tìm kiếm nội dung ngay trong cuộc trò chuyện hiện tại**. | Quản lý các phiên debug dài hàng trăm tin nhắn mượt như ứng dụng chat cao cấp. | **P1** |
| **Open WebUI & LibreChat** | **Artifact / Fullscreen Sheet cho Code, Bảng & Kế hoạch dài:** Nút mở rộng toàn màn hình cho code block dài, bảng rộng hoặc file `.md` artifact (như `PLAN.md`) có thanh cuộn & tìm kiếm riêng. | Khắc phục hạn chế màn hình dọc trên điện thoại khi đọc bảng/code dài. | **P1** |
| **Happy Coder (`slopus/happy`)** | **Lưu nháp tin nhắn theo từng Scope (`Draft Persistence`) & Haptic Feedback:** Tự động lưu văn bản đang gõ dở theo `pcId:projectId:convId` (chuyển màn hình không mất chữ); phản hồi rung nhẹ (Haptic) khi gửi, khi có yêu cầu duyệt, và khi AI xong bước. | Trải nghiệm gõ và điều khiển 1 tay trên điện thoại cực kỳ tự nhiên, không bao giờ mất prompt dài. | **P1** |
| **VibeTunnel (`amantus-ai/vibetunnel`)** | **Git Thông minh (AI Commit Message, Branch Switcher, Discard/Stash có xác nhận) & Trạng thái Live Activity:** Nút 1 chạm *"Nhờ AI tạo Commit Message"* từ diff hiện tại; xem lịch sử commit gần đây; hiển thị chấm xanh nhấp nháy cạnh hội thoại đang chạy thật trên PC trong Drawer. | Đẩy trọn vòng lặp *Code -> Review Diff -> Commit -> Push* ngay trên điện thoại. | **P1** |
| **Happy Coder & Zed ACP** | **Đồng bộ Phiên Desktop trực tiếp (Live Session Mirror) & Thống kê Token/Thời gian Turn:** Hiển thị thời gian phản hồi (`4.2s`), tốc độ stream, và cho phép theo dõi trực tiếp khi phiên đang chạy song song trên Desktop. | Minh bạch hiệu năng model và dễ kiểm soát chi phí/thời gian xử lý. | **P2** |
| **Open WebUI & VibeTunnel** | **Remote Task Terminal Stream:** Chạy nhanh các lệnh dự án (`cargo test`, `gradlew test`, `npm test`, `git log`) từ menu công cụ với khung log stream thời gian thực hỗ trợ màu ANSI và nút dừng (`Ctrl+C`) mà không cần tốn token LLM cho lệnh đơn giản. | Tiết kiệm quota AI và chạy kiểm thử/build cực nhanh từ xa. | **P2** |
| **RustDesk & Happy Coder** | **Bảo mật & Tiện ích Hệ sinh thái:** Tùy chọn khóa app Android bằng **Vân tay/Sinh trắc học** (BiometricPrompt), hỗ trợ **TLS/HTTPS (`wss://`)** qua Tailscale Serve / self-signed cert pin trong QR, **Android Home Screen Widget (Glance)** xem trạng thái PC + số lệnh chờ duyệt + nút mở nhanh Voice Prompt. | An toàn hơn khi dùng Wi-Fi công cộng và truy cập 1 chạm từ màn hình chính. | **P2** |

---

### 7.9. Lộ trình Triển khai Đề xuất (Sprint 5 – Sprint 9)

| Sprint | Trọng tâm | Các tệp mục tiêu chính | Tiêu chí kiểm chứng (Verification) |
| :--- | :--- | :--- | :--- |
| **Sprint 5 (P0) — Zero-Lag PC & Game Mode** | Thay PowerShell 30s trong `mdns.rs` bằng Win32 native IP/MAC; thay `agy --print /usage` bằng `agy usage --json`; lazy load `/api/usage`; đọc `.git/HEAD` không spawn `git.exe`; tối ưu `/api/conversations` + singleflight cache; Job Object + `SW_HIDE` + `BELOW_NORMAL_PRIORITY_CLASS`; Idle ACP Reaper (10 phút, max 2 phiên); Named Single-Instance Mutex; Auto Fullscreen Game Mode (`SHQueryUserNotificationState`) + toggle trên Tray. | `pcSetup/crates/core/src/{win.rs, network.rs, agy.rs, acp.rs}`, `pcSetup/crates/agent/src/{mdns.rs, server.rs, session_manager.rs, git_service.rs, tray.rs}`, `pcSetup/crates/setup/src/main.rs`, `mobileSetup/.../MultiPcCoordinator.kt` | `cargo test` pass; kiểm chứng **EC-24..EC-27**: mở app Android lúc chơi game fullscreen **0 cửa sổ console/GUI**, **0 PowerShell định kỳ**, `agy.exe` nhàn rỗi tự giải phóng, FPS không tụt. |
| **Sprint 6 (P0) — Zero-Manual Auto-Sync, State Restore, Notification Deep-Link & Nav Bar 10/10** | PC tích hợp Win32 FileSystem Watcher (`config.json`, `conversation_summaries.db`, active `.git/HEAD`) + Sync Bus `/ws/events` có version cursor `sync_hello` + REST `POST /api/sessions/{id}/approvals/{reqId}`; Android sửa race condition `activePcId` + lưu bền vững `WorkspaceSessionState` (last PC/Project/Conversation/Model/Mode/DrawerMode/CollapsedProjects), sửa bug `ProjectsUpdated` dead-code & reconnect URL đổi, hoàn thiện `PendingNotificationTarget` + `notifyTurnComplete` `ContentIntent` + `ApprovalActionReceiver` REST fallback; nâng cấp `HistoryDrawer.kt` + `web_ui/` (**Expand/Collapse theo Project**, **3 chế độ lọc** `Theo dự án` / `Đang chạy` / `Gần đây`, Undo xóa an toàn, Pull-to-Refresh). | `pcSetup/crates/agent/src/{server.rs, session_manager.rs, watcher.rs}`, `pcSetup/assets/web_ui/{app.js, index.html, style.css}`, `mobileSetup/.../{AppPreferencesRepository.kt, DomainModels.kt, WsModels.kt, MultiPcCoordinator.kt, MainActivity.kt, ApprovalNotifier.kt, ApprovalActionReceiver.kt, HistoryDrawer.kt, AccountDrawerUiTest.kt, StartupAndUiTest.kt}` | `cargo test` + `./gradlew testDebugUnitTest` pass toàn bộ bộ test **EC-01..EC-19**: tắt mở lại app nhớ đúng PC/Project/Conv/Model/Mode; bấm thông báo (cả Cold & Warm Start, cả Turn Complete & Approval) nhảy trúng máy & trúng hội thoại; sửa project/chat trên PC tự đồng bộ Android `< 1s` không cần bấm Sync. |
| **Sprint 7 (P0) — Rich Chat Engine** | PC chuyển tiếp ACP `image`/`resource_link`/`locations`/`diff`/`update_steps`/dynamic `options` + API `/api/media` an toàn; Android nâng cấp `MarkdownCodeView` (hyperlink `https://` + `file:///` mở Code Viewer đúng dòng, bảng GFM cuộn ngang + copy CSV/MD, ảnh inline + Lightbox pinch-to-zoom, callout, checklist, ordered/task list, code wrap & syntax highlight), `ApprovalBannerCard` nút động, `InteractiveChoiceCard`, thumbnail ảnh `UserMessage`, đồng bộ `web_ui/app.js`. | `pcSetup/crates/agent/src/{session_manager.rs, server.rs}`, `pcSetup/assets/web_ui/{app.js, style.css}`, `mobileSetup/app/build.gradle.kts`, `mobileSetup/.../{WsModels.kt, DomainModels.kt, MarkdownCodeView.kt, ApprovalBannerCard.kt, WorkspaceScreen.kt, MultiPcCoordinator.kt}` | `cargo test` + `./gradlew testDebugUnitTest` pass **EC-20..EC-23**: `[CHANGELOG.md](file:///...)` bấm mở Code Viewer đúng dòng, bảng GFM căn cột đẹp, ảnh hiển thị & zoom mượt, option lựa chọn bấm gửi đúng `optionId`, markdown streaming dở dang không vỡ. |
| **Sprint 8 (P0) — Unified Loading Spinners & Nghiệm thu UX/UI 10/10 (PC + Android)** | PC Setup thêm CSS `.gr-spinner`, IPC `action_status`, khóa nút & xoay spinner cho mọi thao tác + initial loader + toast; Android thêm `loading: Boolean` cho `Gravity*Button` + `busyActions` trong `MultiPcCoordinator`, gắn spinner & shimmer đầy đủ trên tất cả 8 màn hình/sheet + `web_ui`; nghiệm thu toàn bộ bảng **UX/UI 10/10** (WCAG Light/Dark, Haptics, Animation, Touch Targets). | `pcSetup/assets/setup_ui/index.html`, `pcSetup/crates/setup/src/gui.rs`, `pcSetup/assets/web_ui/app.js`, `mobileSetup/.../{GravityComponents.kt, MultiPcCoordinator.kt, WorkspaceScreen.kt, HistoryDrawer.kt, DiffScreen.kt, QuotaSessionsScreen.kt, PcFleetScreen.kt, ProjectManagerSheet.kt, SessionControlSheet.kt, SetupScreen.kt}` | Kiểm thử toàn bộ hành động chậm (giả lập độ trễ 2s): 100% nút hiển thị spinner ngay lập tức, không thể bấm đúp gửi trùng, không có màn hình trống câm; đạt 100% tiêu chí UX/UI 10/10. |
| **Sprint 9 (P1–P2) — Top-Repo UX & Power Features** | Message action bar (Copy MD/Plain, Retry, Export `.md`, In-chat Search), Artifact/Table Fullscreen Sheet, Composer Draft Persistence, AI Commit Message & Branch Switcher, Remote Task Terminal Stream, Biometric Lock & Glance Widget. | `pcSetup/crates/agent/src/{server.rs, git_service.rs}`, `mobileSetup/app/src/main/java/com/gravity/remote/...` | Unit/UI tests pass; E2E kiểm chứng draft không mất khi chuyển tab, tìm kiếm trong chat mượt, chạy `cargo test` qua Remote Terminal stream realtime. |

---

## 8. Giai đoạn 6 — Hoàn thiện Chat Engine, Vá 21 Lỗi Mobile, Fail-Closed Vault & Refactor (`v1.5.0` · Sprint 10–12)

> **Ưu tiên triển khai số #1 (làm NGAY trước khi mở rộng Multi-Provider / Tunnel):**
> Toàn bộ hạng mục trong mục này độc lập với backend Đa Provider & Iroh, giải quyết trực tiếp **21 lỗi/điểm nghẽn thực tế** ghi nhận từ [issues.md](file:///D:/remote-antigravity/issues.md) và kiểm toán trực tiếp `mobileSetup/`, đồng thời **vá ngay lỗi bảo mật fail-open** tại `CryptoTokenVault.kt:31` và **tách nhỏ `MultiPcCoordinator.kt` (3.034 dòng)** để nền mã nguồn sạch trước khi bước vào `v2.0`.

---

### 8.1. Tổng hợp Toàn bộ 21 Lỗi & Điểm nghẽn Đã Xác minh trong `mobileSetup/`

#### A. Nhóm Rendering & Rich Markdown (`MarkdownCodeView.kt`, `RichChatComponents.kt`)

| Mã | Mức độ | Vấn đề & Vị trí Mã nguồn | Nguyên nhân Gốc rễ & Hậu quả Thực tế |
| :--- | :---: | :--- | :--- |
| **BUG-01** | **P0** | **Bảng GFM lệch cột, bị cắt 2 bên & Fullscreen hiện raw text** (`MarkdownCodeView.kt:182, 322, 481-532`) | Mỗi `Row` tự đo chiều rộng ô độc lập (`widthIn(110.dp, 240.dp)`), khiến hàng có ô dài (`240.dp`) lệch cột so với header và hàng ngắn (`110.dp`). `HorizontalDivider` nằm trong `Column.horizontalScroll` bị collapse chiều rộng. Nút phóng to gọi `FullscreenContentDialog(..., isCode = true)` in thô `\|---\|` thay vì bảng đã render. |
| **BUG-02** | **P0** | **Danh sách lồng nhau (Nested Lists) bị san phẳng** (`MarkdownCodeView.kt:579-581, 719-756`) | Regex `BULLET_LINE_REGEX` / `ORDERED_LINE_REGEX` / `TASK_LINE_REGEX` bỏ qua khoảng trắng thụt lề đầu dòng (`^\\s*`); `BulletListBlock` không có `indentLevel`. Mọi cấp cha–con–cháu hiển thị ngang bằng 1 cột; danh sách hỗn hợp bị bẻ gãy thành các block rời rạc. |
| **BUG-03** | **P1** | **Blockquote mất thanh viền dọc bên trái** (`MarkdownCodeView.kt:275-287`) | `Box` vẽ thanh dọc dùng `Modifier.height(IntrinsicSize.Max)` thay vì `Modifier.fillMaxHeight()`. Một `Box` rỗng có `IntrinsicSize.Max == 0.dp` nên thanh nhấn màu bên trái hoàn toàn biến mất trên màn hình thật. |
| **BUG-04** | **P1** | **Thiếu Heading H4–H6** (`MarkdownCodeView.kt:671-688`) | Parser chỉ kiểm tra `# `, `## `, `### `. Các tiêu đề `#### `, `##### `, `###### ` rơi xuống thành đoạn văn thô giữ nguyên ký tự `####`. |
| **BUG-05** | **P0** | **Inline Parser không đệ quy & vỡ nhiều cú pháp phổ biến** (`MarkdownCodeView.kt:766-900`) | 1. Không hỗ trợ lồng nhau (`**bold với \`code\`**`, `**[bold link](url)**`, `[**bold** label](url)`, `~~**strike**~~`).<br/>2. Thiếu `_italic_`, `__bold__`, escape (`\*`, `\|`, `\\`), double backtick (`` ``a ` b`` ``).<br/>3. Link chứa ngoặc đơn (Wikipedia/MDN `..._(programming_language)`) bị cắt cụt tại `)` đầu tiên (`L799`).<br/>4. `splitTableRow` (`s.split("|")` `L770`) phá vỡ cột khi ô chứa union type (`` `"a" \| "b"` ``) hoặc `\|`.<br/>5. Ảnh inline `![alt](src)` trong đoạn văn/bảng bị khớp nhầm thành link và dư dấu `!`.<br/>6. Inline code chèn space thật (`" ${...} "` `L890`) gây dư khoảng trắng khi copy và tách dấu chấm khi xuống dòng.<br/>7. Ký tự `*` trong biểu thức (`a*b*c`) dễ bị nhận nhầm thành in nghiêng. |
| **BUG-06** | **P1** | **Fence 4 backticks / `~~~` vỡ & Highlight cú pháp yếu** (`MarkdownCodeView.kt:612-624, 909-953`) | Khối ` ````markdown ` chứa ` ``` ` bên trong bị đóng sớm; chưa hỗ trợ fence `~~~`. `highlightCodeLightweight` bỏ sót inline comment (`val x = 1 // cmt`), block comment `/* */`, số, annotation `@Composable`, JSON key, và chạy đồng bộ trên Main Thread. |
| **BUG-07** | **P1** | **Chưa render LaTeX/Math, Mermaid Diagram & HTML `<details>`/`<br>`** (`MarkdownCodeView.kt:588-764`) | Công thức `$...$`, `$$...$$`, `\(...\)`, `\[...\]` hiện raw text; ` ```mermaid ` hiện như code block thô; `<details><summary>` in nguyên thẻ HTML; `<br>` trong ô bảng không xuống dòng. |

#### B. Nhóm Streaming, Cuộn (Scrolling), Đồng bộ & Hiệu năng Compose

| Mã | Mức độ | Vấn đề & Vị trí Mã nguồn | Nguyên nhân Gốc rễ & Hậu quả Thực tế |
| :--- | :---: | :--- | :--- |
| **BUG-08** | **P0** | **Auto-scroll giật ngược lên ĐẦU tin nhắn khi AI stream dài > 1 màn hình** (`WorkspaceScreen.kt:352-379`) | `listState.scrollToItem(displayRows.lastIndex)` cuộn về `offset = 0` (**đầu** item cuối) thay vì đáy; `isAtBottom` chỉ kiểm tra `lastVisible >= total - 2` nên vẫn trả `true` khi item cuối mới ló 10px đầu -> cứ mỗi 50ms có token mới màn hình bị giật ngược lên đầu câu trả lời. |
| **BUG-09** | **P0** | **Recomposition Storm khi nhiều phiên chạy song song** (`WorkspaceScreen.kt:233-234`, `MultiPcCoordinator.kt`) | `WorkspaceScreen` gọi `collectAsState()` trên toàn bộ Map `sessionStates` và `pcStates`. Mỗi khi phiên nền nhận `text_delta` mỗi 50ms, toàn bộ `WorkspaceScreen` đang mở bị recompose thừa. |
| **BUG-10** | **P0** | **Re-parse toàn bộ Markdown đồng bộ trên UI Thread lúc đang stream** (`MarkdownCodeView.kt:101, 117`) | `remember(markdown) { parseMarkdownBlocks(markdown) }` chạy lại từ đầu trên Main Thread cho toàn chuỗi 15–30 KB ở mỗi flush; lambda `openHref`/`openUrl` không được `remember` làm mất khả năng skip recompose. |
| **BUG-11** | **P0** | **Race Condition `HistoryReplace` ghi đè mất token đang stream** (`MultiPcCoordinator.kt:2564-2580`) | `HistoryReplace` đẩy `buildChatItemsFromEvents` sang coroutine `Dispatchers.Default` tách rời mà không tuần tự hóa với `TextDelta`/`UserMessageEvent` đến sau -> ghi đè làm mất các token mới nhất. |
| **BUG-12** | **P1** | **Nhấp nháy cú pháp Markdown chưa đóng (Chunk Flicker)** (`MarkdownCodeView.kt`, `MultiPcCoordinator.kt:2515-2547`) | Khi đang stream dở `**chữ đậm` hoặc `[link](https://...`, ký tự thô chớp tắt liên tục trước khi token đóng kịp tới. |
| **BUG-13** | **P1** | **WebSocket Reconnect hao pin khi PC tắt nguồn** (`WsSessionClient.kt:182-201`) | `reconnectDelayMs` chặn trần ở `5000ms` và không có jitter -> khi PC tắt qua đêm, điện thoại mở socket lỗi ~720 lần/giờ gây tốn pin. |

#### C. Nhóm Tương tác Chat, Media, Composer & Bảo mật Cấp bách

| Mã | Mức độ | Vấn đề & Vị trí Mã nguồn | Nguyên nhân Gốc rễ & Hậu quả Thực tế |
| :--- | :---: | :--- | :--- |
| **BUG-14** | **P0** | **Nút Approval bị khóa chết khi gửi lỗi mạng & màu hardcode** (`ApprovalBannerCard.kt:180, 216-217`) | `val busy = isSubmitting \|\| chosenOptionId != null`. Nếu gọi mạng thất bại, `isSubmitting` về `false` nhưng `chosenOptionId` không reset -> toàn bộ nút bị khóa cứng không thể thử lại. Màu nút hardcode `Color(0xFF0B57D0)` / `0xFF146C2E` thay vì token `Theme.kt`. |
| **BUG-15** | **P1** | **Nút Retry gửi nhầm tin nhắn & rơi ảnh đính kèm** (`WorkspaceScreen.kt:673-684`) | Bấm Retry ở câu trả lời phía trên luôn tìm `rawItems.lastOrNull { it is UserMessage }` (gửi nhầm câu hỏi cuối cùng của hội thoại thay vì câu hỏi ngay trước câu trả lời đó) và bỏ rơi ảnh đính kèm. |
| **BUG-16** | **P1** | **Chạm 1 lần vào bong bóng User tự Copy ngoài ý muốn** (`WorkspaceScreen.kt:1834`) | `.clickable { onCopy(item.text) }` bao trùm cả bong bóng User -> chạm nhầm lúc cuộn/chọn chữ ghi đè clipboard liên tục. |
| **BUG-17** | **P1** | **In-Chat Search xóa ngữ cảnh & không highlight từ khóa** (`WorkspaceScreen.kt:322-340`) | `.filter` ẩn toàn bộ tin nhắn không khớp thay vì giữ luồng chat, tô sáng từ khóa và cung cấp bộ nhảy `1/N` (`▲` / `▼`). |
| **BUG-18** | **P1** | **File Preview Sheet không tự cuộn tới dòng `#L` & thiếu cuộn ngang** (`RichChatComponents.kt:720-756`) | Bấm `[foo.kt](file:///...#L250-L270)` vẫn mở ở dòng `1` (chưa dùng `LazyListState`); dòng code dài bị wrap và không có syntax highlighting. |
| **BUG-19** | **P0** | **Camera mờ, rò ảnh giữa phiên, thiếu Disk Cache / EXIF & Lightbox thiếu giới hạn pan** (`WorkspaceScreen.kt:1232-1275`, `RichChatComponents.kt:186-405`, `file_paths.xml`) | 1. `TakePicturePreview()` trả thumbnail ~200px (cần `TakePicture(Uri)` qua `FileProvider` và bổ sung path `camera_temp` vào `file_paths.xml`).<br/>2. `PickVisualMedia()` chỉ chọn 1 ảnh (nên dùng `PickMultipleVisualMedia`).<br/>3. `attachedImages` không key theo `draftScopeKey` -> đổi hội thoại mang theo ảnh phiên cũ.<br/>4. Thiếu xử lý EXIF orientation; `BitmapMemCache` chỉ có RAM 16 MB không disk cache; Lightbox thiếu double-tap zoom, thiếu giới hạn pan bounds và thiếu nút Lưu/Chia sẻ. |
| **BUG-20** | **P1** | **Không thể xếp hàng (Queue / Steer) prompt mới khi AI đang chạy** (`WorkspaceScreen.kt:1518-1556`) | Nút Send bị thay thế hoàn toàn bởi nút Stop khi `isRunning == true`, dù PC backend (`session_manager.rs:1840`) đã có sẵn `pending_prompt_queue`. |
| **BUG-21** | **P1** | **Touch target < 48dp & Activity/Thinking UX thiếu thông tin sống** (`MarkdownCodeView.kt:373-478`, `WorkspaceScreen.kt:1022-1199, 1896-1930`) | Nhiều `IconButton` chỉ `26–28dp` (dưới chuẩn Material 3 `48dp`). `ActivityLineItem` chỉ hiện `"Đang thực thi..."` chung chung và ẩn chevron lúc đang chạy; `ActivityDetailsSheet` cắt `argsPretty` ở 6 dòng, chưa cho bung đầy đủ hay xem inline diff. |
| **SEC-00** | **P0** | **Lỗi Fail-Open lưu Token plaintext** (`CryptoTokenVault.kt:31`) | `.getOrElse { plainText }` rơi về lưu token không mã hóa nếu Android Keystore lỗi tạm thời. Cần vá fail-closed **ngay trong Sprint 10** (cùng cấu hình `dataExtractionRules` bổ sung cho `allowBackup="false"` đã có sẵn ở `AndroidManifest.xml:23`). |

---

### 8.2. Đối chuẩn UX/UI với 3 App Chính Chủ (Gemini · ChatGPT · Claude) & Thư viện Open-Source

| Tiêu chí | Điểm chuẩn từ Gemini / ChatGPT / Claude & Open-Source | Áp dụng cụ thể vào Gravity Remote |
| :--- | :--- | :--- |
| **Bố cục & Cử chỉ tin nhắn** | Edge-to-edge cho AI, User pill phải; Long-Press mở Action Sheet + chế độ **Select Text** tách biệt khỏi thao tác cuộn/bấm link. | Gỡ single-tap copy User; thêm `combinedClickable(onLongClick)` mở Action Sheet (`Copy MD`, `Copy Plain`, `Select Text Dialog`, `Edit & Resend`, `Quote`, `Export .md`). |
| **Streaming & AST Engine** | Tham chiếu `mikepenz/multiplatform-markdown-renderer`, `adamglin0/compose-markdown`, `rikkahub`: **CommonMark/GFM AST** + **Incremental Block Cache** + **Streaming Closure Buffer**. | Dùng `org.jetbrains:markdown` AST parse trên `Dispatchers.Default`; đóng băng `blocks[0..N-2]`, chỉ re-parse `blocks[N-1]` kèm `closeUnfinishedSyntax()`. |
| **Auto-Scroll chuẩn** | Bottom-anchor scrolling ổn định kể cả tin nhắn dài 5 màn hình; nhả cuộn tức thì ngay khi ngón tay vuốt lên. | Item `key = "bottom_anchor"` cuối `LazyColumn` + `NestedScrollConnection` (`onPreScroll`) -> triệt tiêu 100% giật ngược đầu tin. |
| **Bảng, Code & Artifacts** | Bảng căn thẳng từng cột + Fullscreen Table thật; Artifacts Bottom Sheet cho code/bảng/sơ đồ dài. | `MarkdownTableView` dùng **Custom 2-Pass Column Measure Layout** (`min 72dp..max 260dp`, divider rộng bằng tổng bảng, fade-edge cuộn ngang) + Fullscreen Rendered Table Dialog (`Copy MD` / `Copy CSV`). |
| **LaTeX & Mermaid** | LaTeX native không WebView (`huarangmeng/Compose-Latex`); Mermaid hỗ trợ xem sơ đồ + mã nguồn (không nhúng WebView nặng vào `LazyColumn`). | Tích hợp `Compose-Latex` (kiểm tra tương thích Compose BOM `2024.12.01`, fallback raw text nếu lỗi cú pháp). Với Mermaid: **Mermaid Card** có tab *Sơ đồ / Mã nguồn* + nút mở **Fullscreen Artifact Preview** (thử nghiệm renderer native gọn nhẹ cho flowchart/sequence cơ bản, fallback WebView sandboxed chỉ bật trong Artifact Sheet khi mở phóng to — giữ `LazyColumn` 100% Pure Compose!). |
| **Thinking / Tool Timeline** | Tham chiếu Claude & `slopus/happy` / `K9i-0/ccpocket`: hiện tên tool + file sống (`Reading MarkdownCodeView.kt · 3.2s`) và inline Diff. | Nâng cấp `ActivityLineItem` (tên công cụ/file sống + timer + chevron luôn mở) & `ActivityDetailsSheet` (bung full args + chip mở `FilePreviewBottomSheet` + inline Diff xanh/đỏ). |
| **Composer & Media** | Camera full-res, chọn nhiều ảnh, dải thumbnail thật, **Queue/Steer prompt** song song nút Stop. | Coil 3 (`coil-compose` + `coil-network-okhttp` + `coil-svg` + `coil-gif`, RAM+Disk cache, Bearer Auth, EXIF), `TakePicture(FileProvider)` + `PickMultipleVisualMedia(5)`, giữ nút **Stop** riêng và nút **Queue/Send** song song. |

```mermaid
flowchart TB
    WS["WsSessionClient (Backoff 1s..30s + Jitter)"]
    ORD["Ordered Session Event Processor<br/>(Tuần tự hóa HistoryReplace & Live Delta — 0 Race)"]
    BUF["Streaming Coalescer (32–50ms) +<br/>Markdown Closure Buffer (Chống Flicker)"]
    SCOPED["Scoped StateFlow (activeSessionFlow / activePcFlow)<br/>+ Tách MultiPcCoordinator thành các Store nhỏ"]

    subgraph RenderPipeline["Pure-Compose Incremental Chat Engine (Dispatchers.Default)"]
        CACHE["Block-Level AST Cache (@Immutable)<br/>Đóng băng Block 0..N-2 · Chỉ re-parse Block N-1"]
        AST["CommonMark + GFM AST (org.jetbrains:markdown)<br/>Recursive Inline · Nested Lists · 4-Tick Fence · Escapes"]
        TBL["2-Pass Column-Synced Table Layout<br/>(Fade-Edge · Fullscreen Table thật · CSV/MD)"]
        MATH["Native Compose LaTeX<br/>($...$ · $$...$$ · \(...\) · \[...\])"]
        MMD["Mermaid Card (Sơ đồ / Mã nguồn + Artifact Sheet)"]
        DTL["Collapsible &lt;details&gt; + &lt;br&gt; + Coil 3 Media"]
    end

    UI["LazyColumn Bottom Anchor + NestedScroll<br/>(0 Giật cuộn · Touch >= 48dp · Long-Press · Queue Composer)"]

    WS --> ORD --> BUF --> SCOPED --> CACHE
    CACHE --> AST
    AST --> TBL & MATH & MMD & DTL
    TBL & MATH & MMD & DTL --> UI
```

---

### 8.3. Ma trận Kiểm chứng Chat Engine, Mobile UX & Fail-Closed Vault (`EC-28..EC-42`)

| Mã | Nhóm | Tình huống Edge Case | Hành vi chuẩn bắt buộc & Cách kiểm chứng |
| :--- | :--- | :--- | :--- |
| **EC-28** | Table | Bảng GFM 4–6 cột có ô dài 150 ký tự, inline code chứa `\|` (`` `"a" \| "b"` ``) và `<br>` | Tất cả các hàng căn thẳng cột (sai số 0px); không tách nhầm cột vì `\|`; `<br>` xuống dòng gọn; bấm phóng to mở bảng đã render (không in raw markdown). |
| **EC-29** | Nested List | Danh sách 3–4 tầng (bullet lồng ordered lồng task list, mục list chứa code block thụt lề) | Mỗi cấp thụt lề tăng đều (`+16dp/cấp`) với bullet phân tầng (`•`, `◦`, `▪`); giữ đúng phân cấp cha–con–cháu. |
| **EC-30** | Recursive Inline | `**bold với \`code\` và [link (wiki)](https://en.wikipedia.org/wiki/Kotlin_(programming_language))**`, `_italic_`, `\*escaped\*`, ảnh inline | Parse đúng 100%, không cắt cụt link có `)`, không dư space khi copy inline code, không in ký tự markdown thừa. |
| **EC-31** | LaTeX Math | Inline `$E = mc^2$`, `$\sum_{i=1}^n ...$`, block `$$...$$` và 1 công thức LaTeX sai cú pháp | Công thức hợp lệ render sắc nét cả Light & Dark Mode; công thức dài tự xuống dòng/cuộn ngang; công thức lỗi fallback raw text không crash. |
| **EC-32** | Mermaid | Khối ` ```mermaid ` (`flowchart LR`, `sequenceDiagram`, nhãn tiếng Việt có ngoặc/dấu) | Hiển thị Mermaid Card có tab *Sơ đồ / Mã nguồn* và mở Artifact Preview phóng to/kéo mượt mà không làm nặng `LazyColumn`. |
| **EC-33** | HTML `<details>` | `<details><summary>Mở rộng</summary>Nội dung có **markdown** và `code`</details>` | Thẻ thu gọn mặc định (không lộ HTML thô), bấm bung/đóng mượt bằng `AnimatedVisibility`, render đủ markdown bên trong. |
| **EC-34** | Auto-Scroll | AI stream câu trả lời dài tương đương 4 màn hình (nhiều code block + bảng) | Đang ở đáy -> tự bám sát dòng cuối, **0 giật ngược lên đầu tin**; vuốt tay lên -> nhả cuộn tức thì và hiện nút `"Xuống cuối"`. |
| **EC-35** | Multi-Session Perf | Session A (nền) stream 60 token/s trong khi người dùng xem & cuộn Session B | `WorkspaceScreen` của Session B đạt `0` recomposition thừa từ Session A; FPS ổn định 60/120fps. |
| **EC-36** | Stream Ordering | `HistoryReplace` (100 sự kiện) về đúng lúc `TextDelta` mới đẩy liên tục | Hàng đợi tuần tự đảm bảo `HistoryReplace` không ghi đè làm mất các token mới nhất. |
| **EC-37** | Approval Retry | Mất mạng đúng lúc bấm `Cho phép` trên `ApprovalBannerCard` | Báo lỗi rõ ràng, `chosenOptionId` tự reset mở khóa để bấm thử lại ngay khi có mạng; màu dùng semantic token `Theme.kt`. |
| **EC-38** | Retry & Gestures | Hội thoại 5 lượt; bấm Retry ở lượt #2 (có đính kèm ảnh); chạm 1 lần vào bong bóng User | Retry gửi đúng prompt + ảnh của lượt #2; single-tap bong bóng User không copy nhầm, long-press mở Message Action Sheet. |
| **EC-39** | Media & Camera | Chụp màn hình code bằng Camera -> chọn thêm 2 ảnh Gallery -> đổi hội thoại rồi quay lại | Ảnh Camera full-res đúng hướng EXIF; strip thumbnail hiển thị ảnh thật; không rò ảnh sang hội thoại khác; mở lại app ảnh load tức thì từ Coil Disk Cache. |
| **EC-40** | In-Chat Search | Tìm từ khóa xuất hiện ở 6 vị trí trong cuộc trò chuyện 40 tin nhắn | Giữ nguyên ngữ cảnh chat, highlight từ khóa trùng khớp, bộ đếm `1/6` + nút `▲`/`▼` cuộn trúng từng tin. |
| **EC-41** | File Link Jump | Bấm `[MarkdownCodeView.kt](file:///.../MarkdownCodeView.kt#L480-L500)` | `FilePreviewBottomSheet` tự cuộn tới `L477–L500`, highlight rõ, có cuộn ngang và syntax highlight. |
| **EC-42** | Queue, Backoff & Vault | (a) Gửi tin #2 khi AI đang chạy tin #1; (b) PC tắt 10 phút; (c) Mô phỏng lỗi Android Keystore trong `CryptoTokenVault` | (a) Nút Stop & Queue/Send hoạt động độc lập, tin #2 xếp hàng chạy nối tiếp; (b) WS backoff lên 30s + jitter, reconnect `< 1s` khi có mạng; (c) `CryptoTokenVault` **fail-closed** trả lỗi tường minh, tuyệt đối không ghi plaintext. |

---

### 8.4. Lộ trình Triển khai Giai đoạn 6 (`Sprint 10 – Sprint 12`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 10 (P0 — Làm NGAY!) — Hotfix Hiển thị, Auto-Scroll, Approval & Fail-Closed Vault** | Vá fail-open `CryptoTokenVault.kt` + thêm `dataExtractionRules`; sửa **BUG-01..04** (2-pass `MarkdownTableView` + Fullscreen Table thật + `\|`/`<br>`, Nested Lists `indentLevel`, Blockquote `fillMaxHeight`, H4–H6, Callout icons); sửa **BUG-08, 09, 11, 13, 14** (`bottom_anchor` + `NestedScrollConnection`, `activeSessionFlow`/`activePcFlow`, tuần tự hóa `HistoryReplace`, Approval Retry-safe + semantic colors, WS backoff 30s + jitter). | `mobileSetup/.../data/local/CryptoTokenVault.kt`, `mobileSetup/.../ui/components/{MarkdownCodeView.kt, RichChatComponents.kt, ApprovalBannerCard.kt}`, `mobileSetup/.../ui/screens/WorkspaceScreen.kt`, `mobileSetup/.../data/remote/{MultiPcCoordinator.kt, WsSessionClient.kt}` | `./gradlew testDebugUnitTest` pass 100% + thêm tests cho **EC-28, EC-29, EC-34..EC-37, EC-42c**; kiểm chứng lại mẫu `issues.md` trên Android thật: bảng thẳng cột, list lồng nhau chuẩn, stream dài không giật. |
| **Sprint 11 (P0–P1) — AST Markdown Engine, Native LaTeX, Mermaid & HTML `<details>`** | Chuyển lõi parse sang `org.jetbrains:markdown` AST (recursive inline, `_italic_`/`__bold__`, link chứa `()`, 4-tick/`~~~` fence, escape, inline images, bỏ space giả inline code) + **Incremental Block Cache** trên `Dispatchers.Default` + **Streaming Closure Buffer**; tích hợp `Compose-Latex` (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`), **Mermaid Card** (tab Sơ đồ/Mã nguồn + Artifact Preview) và `<details><summary>`. | `mobileSetup/app/build.gradle.kts`, `mobileSetup/.../ui/components/{MarkdownCodeView.kt, MarkdownAstParser.kt, MathMermaidViews.kt, RichChatComponents.kt}` | Unit + Compose UI test vượt qua **EC-30..EC-33**; bài test đa định dạng 9 mục đạt **9/9 PASS** trên cả Light & Dark Mode. |
| **Sprint 12 (P1) — Media Pro (Coil 3), UX Chuẩn 3 App Chính Chủ & Refactor `MultiPcCoordinator`** | Tích hợp **Coil 3** (RAM+Disk cache, Bearer auth, SVG/GIF, EXIF); `TakePicture(FileProvider)` (cập nhật `file_paths.xml`) + `PickMultipleVisualMedia` + `attachedImages` theo `draftScopeKey` + strip thumbnail thật; Lightbox double-tap/pan bounds/Lưu-Chia sẻ; `FilePreviewBottomSheet` cuộn `#L` + syntax highlight; Long-Press Action Sheet + Select Text; sửa Retry đúng cặp; In-Chat Search highlight `1/N`; Queue/Steer song song nút Stop; Live Tool Ticker + Diff trong Activity Sheet; Touch Target `>= 48dp`; **Refactor bắt buộc: tách `MultiPcCoordinator.kt` (3.034 dòng) thành `PcFleetStore`, `SessionStreamStore`, `WorkspaceStateStore`**. | `mobileSetup/app/build.gradle.kts`, `mobileSetup/app/src/main/res/xml/file_paths.xml`, `mobileSetup/.../ui/components/RichChatComponents.kt`, `mobileSetup/.../ui/screens/WorkspaceScreen.kt`, `mobileSetup/.../data/remote/{MultiPcCoordinator.kt, PcFleetStore.kt, SessionStreamStore.kt, WorkspaceStateStore.kt}` | `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-38..EC-42**; Layout Inspector 60/120fps, WCAG AA & Touch Target 48dp; `MultiPcCoordinator` gọn rõ ràng sẵn sàng cho `v2.0`. |

---

## 9. Giai đoạn 7 — Kiến trúc Đa CLI Provider: Antigravity (`agy`) + Claude Code (`claude`) + OpenAI Codex (`codex`) (`v2.0.0` · Sprint 13–15)

> **Mục tiêu:** Cho phép **1 PC duy nhất** gắn song song và điều khiển đồng thời **Antigravity (`agy`)**, **Claude Code (`claude`)**, và **OpenAI Codex (`codex`)** chung **1 `GravityRemoteAgent.exe`**, 1 cổng kết nối, 1 app Android và 1 Fallback Web UI — tuân thủ tuyệt đối tương thích ngược, chuẩn Zero-Lag/Gaming Mode (`ProcessJobObject` + `SW_HIDE`), và mô hình **Sub-Account 2 tầng (`PC -> CLI`)**.

---

### 9.1. Kiến trúc Tổng thể Đa Provider

```mermaid
flowchart LR
    subgraph Clients["Clients (Mobile Android + Fallback Web UI)"]
        UI["Workspace / Drawer / Quota<br/>Sub-Account Switcher + Filter + Handoff"]
        Coord["WorkspaceStateStore + SessionStreamStore<br/>Scope: pcId:providerId:projectId"]
    end

    subgraph Agent["PC Agent (GravityRemoteAgent.exe :8765)"]
        API["Axum REST + /ws/sessions + /ws/events"]
        Reg["ProviderRegistry<br/>Auto-Detect + Auth + Health Cache"]
        SM["SessionManager<br/>ReplayBuffer + JSONL + Approval + LRU Reaper"]
        Watch["Win32 FileWatcher (0% CPU Idle)<br/>config.json + 3 History Stores + .git"]
    end

    subgraph Drivers["ProviderDriver Trait (Normalized ProviderEvent)"]
        D1["AntigravityDriver<br/>agy acp --stdio (ACP JSON-RPC)"]
        D2["ClaudeCodeDriver<br/>claude -p stream-json (Bidirectional)"]
        D3["CodexDriver<br/>codex app-server (JSON-RPC) / exec --json"]
    end

    subgraph Stores["Local CLI Stores (Read-Only, 0 Subprocess)"]
        S1["~/.gemini/antigravity*/"]
        S2["~/.claude/projects/ & .credentials.json"]
        S3["~/.codex/sessions/ & auth.json"]
    end

    UI <--> Coord
    Coord <-->|"HTTP + WS"| API
    API --> Reg
    API --> SM
    SM <--> D1 & D2 & D3
    Watch --> S1 & S2 & S3
    Watch -->|"conversations_updated"| SM
```

**4 Nguyên tắc Bất biến:**
1. **Single Agent, Multi-Driver:** Không chạy 3 server, không mở 3 cổng, không bắt pair lại.
2. **Tương thích ngược 100%:** Mọi trường `provider` đều có `#[serde(default = "default_provider")]` = `"antigravity"`. Mobile cũ kết nối PC v2.0 hoặc Mobile v2.0 kết nối PC v1.4 đều hoạt động không lỗi parse (`ignoreUnknownKeys = true`).
3. **Zero-Lag & Gaming Mode kế thừa 100%:** Mọi tiến trình con (`agy.exe`, `claude.exe`/`claude.cmd`, `codex.exe`/`codex.cmd`, `node.exe`, MCP, hooks) chạy với `HIDDEN_BG_CREATION_FLAGS` + `SW_HIDE` + `ProcessJobObject` (`KILL_ON_JOB_CLOSE`), dùng chung LRU `max_live_sessions` và Gaming Mode chặn mọi probe nền.
4. **Cô lập Scope (`pcId : providerId : projectId`):** Model ID, Mode, Reasoning Effort, Slash Commands, MCP và Quota tách biệt tuyệt đối theo từng Provider.

---

### 9.2. Đặc tả Giao thức Chi tiết 3 CLI trên Windows

| Tiêu chí | Antigravity (`antigravity`) | Claude Code (`claude_code`) | OpenAI Codex (`codex`) |
| :--- | :--- | :--- | :--- |
| **Executable Windows** | `agy.exe` / `agy.cmd` | `claude.exe` / `claude.cmd` | `codex.exe` / `codex.cmd` |
| **Đường dẫn tìm kiếm** | `PATH`, `%LOCALAPPDATA%\agy\bin`, `%LOCALAPPDATA%\Programs\agy`, `%USERPROFILE%\.local\bin`, `%APPDATA%\npm`, Registry PATH | `PATH`, `%USERPROFILE%\.local\bin\claude.exe`, `%LOCALAPPDATA%\Programs\claude\`, `%LOCALAPPDATA%\AnthropicClaude\`, `%APPDATA%\npm\claude.cmd`, Registry PATH | `PATH`, `%APPDATA%\npm\codex.cmd`, `%USERPROFILE%\.local\bin\codex.exe`, `%USERPROFILE%\.cargo\bin\codex.exe`, `%LOCALAPPDATA%\Programs\codex\`, Registry PATH |
| **Kiểm tra Auth (0-cost ưu tiên)** | `agy` local state / `agy usage --json` | `~/.claude/.credentials.json`, `~/.claude.json`, env `ANTHROPIC_API_KEY`; xác minh sâu qua `claude auth status` khi bấm Kiểm tra | `~/.codex/auth.json` (OAuth/API key), env `OPENAI_API_KEY`; xác minh sâu qua `codex login status` |
| **Giao thức Runtime** | `agy acp --stdio` (JSON-RPC 2.0 ACP) | `claude -p --input-format stream-json --output-format stream-json --verbose --include-partial-messages --permission-prompt-tool stdio` (NDJSON hai chiều) | `codex app-server` (JSON-RPC 2.0 NDJSON); fallback `codex exec --json` cho bản CLI cũ |
| **Interactive Approval** | ACP `session/request_permission` | `control_request` (`subtype: "can_use_tool"`) -> trả `control_response` qua stdin | Server Request `item/commandExecution/requestApproval` & `item/fileChange/requestApproval` -> JSON-RPC response |
| **Thinking Stream** | `agent_thought_chunk` -> `thought_delta` | `stream_event` (`thinking_delta`) -> `thought_delta` | `item/reasoning/summaryTextDelta` & `textDelta` -> `thought_delta` |
| **Tool Call + Diff** | `tool_call` / `tool_call_update` | `assistant` (`tool_use`: `Read`/`Edit`/`Write`/`Bash`/`TodoWrite`) + `user` (`tool_result`); `Edit` trích `old_string`/`new_string` -> inline Diff | `item/started` & `item/completed` (`commandExecution`, `fileChange`, `mcpToolCall`, `webSearch`) |
| **Interactive Choice** | Tool `ask_question` -> `choice_prompt` | `AskUserQuestion` qua `control_request` -> `choice_prompt` -> `control_response` | `item/requestUserInput` (nếu có) hoặc Quick Reply fallback |
| **Ảnh (Multimodal)** | ACP block `image` (base64) | JSON `user` message block `{"type":"image","source":{"type":"base64",...}}` | Lưu `attachments/<session_id>/` -> `{"type":"localImage","path":"..."}` (hoặc `-i` ở `exec`) |
| **Cancel Turn** | `session/cancel` | `control_request` (`subtype: "interrupt"`, timeout 3s fallback kill & resume) | JSON-RPC `turn/interrupt` |
| **Đổi Model / Mode** | `session/set_model`, `session/set_mode` | `control_request` (`set_model`, `set_permission_mode`), fallback `--resume` | Truyền `model`, `effort`, `approvalPolicy`, `sandboxPolicy` ngay trên mỗi `turn/start` |
| **Kho Lịch sử (0 subprocess)** | `~/.gemini/antigravity*/` *(tối ưu cache + giảm spawn `acp.rs`)* | `~/.claude/projects/<encoded-cwd>/*.jsonl` (đọc `cwd` thật trong JSONL) | `~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl` (`session_meta`) |
| **Skills / Rules / MCP** | `~/.gemini/config/skills/`, `AGENTS.md` | `CLAUDE.md`, `.claude/commands/`, `.claude/skills/`, `.mcp.json`, `~/.claude.json` | `AGENTS.md`, `.agents/skills/`, `~/.codex/skills/`, `~/.codex/config.toml` |

**Mapping `AgentMode` sang 3 Provider:**
- **`default`:** `agy: default` | `claude: --permission-mode default` + `can_use_tool` | `codex: approvalPolicy="on-request", sandbox="workspace-write"`.
- **`plan`:** `agy: plan` | `claude: --permission-mode plan` | `codex: approvalPolicy="on-request", sandbox="read-only"`.
- **`accept-edits`:** `agy: accept-edits` | `claude: --permission-mode acceptEdits` | `codex: auto-approve fileChange trong cwd, hỏi commandExecution`.
- **`auto`:** `agy: --dangerously-skip-permissions` | `claude: --permission-mode bypassPermissions` | `codex: approvalPolicy="never", sandbox="workspace-write"` (chỉ cho `danger-full-access` khi user bật cờ riêng trong PC Setup).

---

### 9.3. Backend PC (`crates/core/src/providers/` & `crates/agent/`) + REST/WS Contract

1. **Module `pcSetup/crates/core/src/providers/`:**
   - `mod.rs`: `ProviderId` (`antigravity` | `claude_code` | `codex`), `ProviderCapabilities`, `ProviderEvent` chuẩn hóa (`SessionReady`, `TextDelta`, `ThoughtDelta`, `ToolCall`, `MediaBlock`, `ResourceCard`, `PlanUpdated`, `ChoicePrompt`, `ApprovalRequired`, `ContextUsage`, `TurnComplete`, `Error`, `Exited`), trait `ProviderDriver` & `ProviderSessionHandle`.
   - `registry.rs`: Auto-Detect song song 3 CLI (đọc Registry PATH mới nhất không cần restart Windows/Agent), cache version/auth + singleflight, capability detection + Golden Fixture Contract Tests chống CLI version drift.
   - `antigravity.rs` (bọc `acp.rs` + `agy.rs`, thêm singleflight/TTL cache dài hơn cho `list_all_acp_conversations`), `claude.rs` (xử lý `.cmd` shim qua `cmd.exe /C` ẩn cửa sổ + `ProcessJobObject`), `codex.rs` (`app-server` + fallback `exec --json`).
2. **Mở rộng `BridgeConfig` & `SessionManager` & `watcher.rs`:**
   - `BridgeConfig`: `default_provider`, `providers: ProvidersConfig` (đồng bộ ngược với `agy_executable`), `max_live_sessions` (alias `max_live_acp_sessions`); `ManagedProjectConfig.default_provider`.
   - `SessionManager`: refactor `run_acp_session_loop` -> `run_provider_session_loop`, thêm `provider`, `provider_session_id`, `reasoning_effort`, hợp nhất `list_conversations`, và `create_handoff_session` (tóm tắt 6–8 KB + `git status`).
   - `watcher.rs`: theo dõi thêm `~/.claude/projects` và `~/.codex/sessions` (chỉ mở handle khi thư mục tồn tại, 0 subprocess, debounce 600ms, tắt khi Gaming Mode).
3. **Mở rộng API (`server.rs` — tương thích ngược 100%):**
   - `GET /api/health`: thêm `capabilities: [..., "multi_provider"]`, `default_provider`, `last_activity_at`, `running_sessions_count`, `providers: [...]` (`< 1ms` từ cache).
   - `GET /api/providers`, `POST /api/providers/{id}/refresh`.
   - `GET /api/models?provider=<id|all>` (thêm `models_by_provider`, `default_model_by_provider`), `GET /api/usage?provider=<id|all>` (thêm `by_provider`), `GET /api/conversations?provider=...`, `GET /api/desktop/projects` (quét hợp nhất cả 3 nguồn), `GET /api/projects/{id}/capabilities?provider=...`.
   - `POST /api/sessions` & `PATCH /api/sessions/{id}` (thêm `provider`, `reasoning_effort`), `POST /api/sessions/{id}/handoff`.
   - WS `/ws/events`: thêm `provider`, sự kiện `providers_updated` và `providers_v` trong `sync_hello`.
4. **PC Setup UI (`setup_ui/index.html` + `gui.rs`) — Auto-Detect & Guided Install/Login (Thực dụng & Bền vững):**
   - Hiển thị 3 thẻ **AI CLI Engines** (Antigravity / Claude Code / OpenAI Codex) với badge trạng thái WCAG AA (*Sẵn sàng / Chưa đăng nhập / Chưa cài đặt / Đang tắt*), version, auth type, toggle Bật/Tắt, nút Kiểm tra lại & chọn `.exe`/`.cmd`.
   - **Chiến lược cài đặt an toàn (tránh phụ thuộc mong manh vào installer tự động mù 100%):**
     - **Antigravity (`agy`):** giữ nguyên luồng 1-click đã kiểm chứng trong `installer.rs`.
     - **Claude Code & Codex:** cung cấp **Guided Install / Login** (kiểm tra tự động prerequisite Git/Node, hiển thị rõ lệnh chính chủ Anthropic `irm https://claude.ai/install.ps1 | iex` / OpenAI `npm install -g @openai/codex`, mở cửa sổ Terminal Windows để người dùng thấy trực tiếp tiến trình & hoàn tất OAuth login, sau đó bấm **"Xác minh & Đồng bộ"** — `ProviderRegistry` tự đọc Registry PATH mới, bật Sub-Account và đẩy `providers_updated` lên Mobile ngay lập tức).
   - **System Tray (`tray.rs`):** tooltip gọn theo engine (`Active: 2 (AGY: 1, Claude: 1)`), thêm nút mở nhanh Terminal/IDE đúng `cwd` của phiên đang chạy (**Desktop Handoff**).

---

### 9.4. Mobile Android: Mô hình Sub-Account 2 Tầng & Smart Startup Auto-Failover

1. **Cây Tài khoản 2 Tầng (`PC Host -> CLI Sub-Account`):**
   ```text
   💻 PC-Work  (Trực tuyến · 6ms · 2 phiên đang chạy)
      ├─ 🟣 Antigravity   [● 1 đang chạy]  [Quota 82%]
      ├─ 🟠 Claude Code   [Sẵn sàng]       [Pro / Max]
      └─ 🟢 OpenAI Codex  [● 1 chờ duyệt]  [Rate 95%]
   💻 PC-Home  (Ngoại tuyến)               [⚡ Đánh thức WoL]
   ```
   - `AiProvider` (`ANTIGRAVITY`, `CLAUDE_CODE`, `CODEX`) với bộ màu semantic WCAG AA Light/Dark trong `Theme.kt`; khóa hợp nhất `CliAccountKey(pcId, providerId)`.
   - `HistoryDrawer.kt`: switcher PC -> Sub-Account + công tắc *"Chỉ CLI này / Tất cả CLI trên PC"*, micro-badge `AGY`/`CLD`/`CDX`.
   - `WorkspaceScreen.kt`: Context Ribbon `[PC] · [Sub-Account] · [Project]`; New Chat có Sub-Account Pill (ẩn nếu PC chỉ có 1 CLI); Cross-Account Alert Banner nếu Sub-Account khác đang chờ duyệt.
   - `SessionControlSheet.kt`: hỗ trợ `reasoningEffort` & nút **Bàn giao sang Sub-Account khác (Handoff)**; `QuotaSessionsScreen.kt`, `PcFleetScreen.kt`, `ProjectManagerSheet.kt`, `ApprovalNotifier.kt` (đính `EXTRA_PROVIDER_ID`) & Widget đều hiển thị theo Sub-Account.

2. **Deterministic Smart Startup Resolver (Chống giật màn hình & tự chuyển PC Online):**
   ```mermaid
   flowchart TD
       Start["Mở App Android (Cold / Warm Start)"] --> DeepLink{"Có Notification Deep-Link?"}
       DeepLink -- "Có (Ưu tiên #0)" --> NavNotif["Nhảy thẳng (pcId, providerId, projectId, sessionId)<br/>Không bao giờ bị auto-switch ghi đè"]
       DeepLink -- "Không" --> Hydrate["Bước 1 (0ms): Hydrate Cache Cục bộ<br/>Hiện ngay (lastPc, lastProvider, lastProject, lastConv)"]
       Hydrate --> Probe["Bước 2: Probe song song tất cả PC đã lưu<br/>(Grace Window 1.5s ưu tiên chờ lastPc)"]
       Probe --> CheckLastPc{"lastPc ONLINE?"}
       CheckLastPc -- "CÓ" --> OpenLast["Vào thẳng lastPc · lastProvider · lastConv<br/>(fallback Sub-Account gần nhất cùng PC nếu CLI đã tắt)"]
       CheckLastPc -- "KHÔNG (PC tắt)" --> CheckOther{"autoSwitchToOnlinePcOnStart<br/>VÀ có PC khác ONLINE?"}
       CheckOther -- "CÓ" --> PickBest["Chọn PC ONLINE có lastActivityAt gần nhất<br/>(ưu tiên phiên running/approval) -> Mở thẳng Sub-Account gần nhất<br/>+ Banner 5s [Quay lại / Đánh thức PC cũ (WoL)]<br/>KHÔNG ghi đè preferredLastPcId trước khi user thao tác"]
       CheckOther -- "KHÔNG" --> StayOffline["Giữ nguyên (lastPc, lastConv) chế độ Cache Offline + WoL"]
   ```
   - Mở rộng `WorkspaceSessionState`: `lastActiveProviderId`, `lastProjectBySubAccount`, `lastConversationByScope` (`pcId:providerId:projectId`), `lastEffortByScope`, `lastInteractionAtByPc`, `lastInteractionAtBySubAccount`, `drawerScopeAllProviders`, `autoSwitchToOnlinePcOnStart = true`.
   - **Anti-Surprise Rule:** Khi đã auto-switch sang `PC-Home`, nếu 30 giây sau `PC-Work` bật lại -> **không** giật màn hình ngược về `PC-Work`, chỉ hiện chip gợi ý *"PC-Work vừa trực tuyến · Quay lại"*.

---

### 9.5. Ma trận Kiểm chứng Đa CLI Provider, Sub-Account & Smart Startup (`EC-43..EC-63`)

| Mã | Nhóm | Tình huống Edge Case | Tiêu chí Đạt Bắt buộc |
| :--- | :--- | :--- | :--- |
| **EC-43** | Auto-Detect | PC chỉ cài 1 hoặc 2 trong 3 CLI (VD: có `agy` + `claude`, chưa cài `codex`) | PC tự bật CLI đã cài, báo `installed: false` cho `codex` kèm nút Guided Install; Mobile chỉ hiện Sub-Account khả dụng, Agent khởi động bình thường. |
| **EC-44** | Auth | PC có cài `claude`/`codex` nhưng chưa login hoặc token OAuth hết hạn | PC Setup đổi nút sang *Đăng nhập & Đồng bộ*; Mobile hiện badge cảnh báo; tạo phiên lỗi auth báo `error` rõ ràng không treo spinner. |
| **EC-45** | Isolation | Chuyển qua lại `PC-Work · AGY` <-> `Claude` <-> `Codex` | Danh sách Model, Mode, Effort, Slash Commands, MCP và lịch sử đổi tức thì; không gửi nhầm model ID chéo hãng. |
| **EC-46** | Concurrency | Mở đồng thời 1 phiên AGY + 1 Claude + 1 Codex trên cùng 1 Project | Tách biệt `session_id`, `ReplayBuffer`, `PendingApproval`, `attachments`; áp dụng LRU `max_live_sessions` không tràn RAM. |
| **EC-47** | Cleanup | Đóng phiên hoặc tắt/nâng cấp Agent khi cả 3 CLI đang chạy | `ProcessJobObject` diệt sạch `agy.exe`, `claude.exe`/`node.exe`, `codex.exe` và toàn cây con; 0 zombie, không kẹt port. |
| **EC-48** | Gaming | Mở app Android hoặc tạo phiên `claude.cmd`/`codex.cmd` lúc chơi game fullscreen | `HIDDEN_BG_CREATION_FLAGS` + `SW_HIDE` -> **0 cửa sổ console nhấp nháy**, Gaming Mode bỏ qua mọi probe định kỳ. |
| **EC-49** | Approval | Duyệt lệnh Bash của Claude, command/fileChange của Codex, tool ACP của AGY từ màn hình khóa khi WS rớt | Dùng chung `PendingApproval` + REST fallback `POST /api/sessions/{id}/approvals/{reqId}` -> gửi đúng định dạng response từng CLI. |
| **EC-50** | Cancel | Bấm Stop giữa lúc Claude hoặc Codex đang chạy lệnh dài | Gửi `interrupt` (`control_request` / `turn/interrupt`), timeout 3s dọn sạch và về `idle`. |
| **EC-51** | Cold Start | Tắt hẳn app khi đang ở `PC #2 · Claude Code · Project B · Conv X` (PC #2 đang bật) -> mở lại | Khôi phục chính xác 100% PC #2, Claude Code, Project B, Model/Mode và vào thẳng Conv X. |
| **EC-52** | Deep-Link | Bấm thông báo của `PC #2 · Codex` lúc Cold Start khi `PC #1` là PC cuối | Ưu tiên #0 nhảy thẳng `PC #2 · Codex`; Smart Startup Auto-Switch tuyệt đối không ghi đè. |
| **EC-53** | Desktop Sync | Chat trực tiếp với `claude` / `codex` trong Terminal trên PC | `watcher.rs` bắt thay đổi `~/.claude/projects` / `~/.codex/sessions` (0 subprocess, debounce 600ms) -> Android cập nhật `< 1s`. |
| **EC-54** | Win Paths | Project ở đường dẫn có dấu cách, tiếng Việt, ổ đĩa khác (`D:\Dự án\My App`) | Escape chuẩn cho `cmd.exe /C`, đọc `cwd` thật bên trong JSONL của Claude/Codex. |
| **EC-55** | Version Drift | PC cài `codex` cũ thiếu `app-server` hoặc `claude` thiếu cờ partial | Tự phát hiện capability khi probe, fallback an toàn (`codex exec --json`), hiện banner thông báo thay vì crash. |
| **EC-56** | Mixed Ver | Mobile v1.5 kết nối PC v2.0 hoặc Mobile v2.0 kết nối PC v1.4 | Parse JSON an toàn 2 chiều (`#[serde(default)]` / `ignoreUnknownKeys`), tự ẩn tính năng bên kia chưa hỗ trợ. |
| **EC-57** | Handoff | Bấm Handoff từ Antigravity sang Claude Code / Codex trên cùng Project | Tạo phiên mới kèm tóm tắt ngữ cảnh cắt ngưỡng an toàn + `git status`, giữ nguyên phiên gốc. |
| **EC-58** | Smart Startup | `PC-Work` (PC cuối) tắt nguồn; `PC-Home` (lịch sử 10 phút trước) & `PC-Lab` (2 ngày trước) đang bật -> mở app | Đợi grace `1.5s` xác nhận `PC-Work` tắt -> nhảy sang `PC-Home`, hiện Banner 5s [Quay lại / WoL], không ghi đè sớm `preferredLastPcId`. |
| **EC-59** | Slow Wi-Fi | `PC-Work` (PC cuối) phản hồi `700ms` qua Tailscale, `PC-Home` phản hồi `10ms` qua LAN | Grace window `1.5s` giữ chờ -> vào đúng `PC-Work`, không nhảy nhầm `PC-Home`. |
| **EC-60** | All Offline | Tất cả PC đều tắt / chế độ máy bay -> mở app | Giữ nguyên `(lastPc, lastProvider, lastProject, lastConv)` chế độ cache offline + nút Thử lại & WoL. |
| **EC-61** | Late Online | Đã auto-switch sang `PC-Home`; 30s sau `PC-Work` online trở lại | Không tự giật màn hình về `PC-Work`, chỉ hiện chip gợi ý nhẹ *"PC-Work vừa trực tuyến · Quay lại"*. |
| **EC-62** | Guided Setup | Bấm Guided Install / Login cho Claude hoặc Codex trên Windows sạch -> bấm *Xác minh & Đồng bộ* | Mở terminal lệnh chính chủ, kiểm tra Git/Node, đọc Registry PATH mới không cần restart PC, tự bật Sub-Account & đẩy `providers_updated`. |
| **EC-63** | Hot-Plug | Người dùng tự cài thêm `claude`/`codex` bằng tay khi Agent đang chạy -> bấm *Kiểm tra lại* | `ProviderRegistry` quét Registry PATH mới nhất không cần khởi động lại Agent, đẩy realtime lên Mobile. |

---

### 9.6. Lộ trình Triển khai Giai đoạn 7 (`Sprint 13 – Sprint 15`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 13 (P0) — PC Provider Abstraction, Auto-Detect & Zero-Regression** | Tạo `crates/core/src/providers/{mod.rs, registry.rs, antigravity.rs}`; tối ưu cache `list_all_acp_conversations`; mở rộng `BridgeConfig`, `SessionManager`, `server.rs` (`/api/health` thêm `providers` + `last_activity_at`, `/api/providers`, `/api/models`, `/api/usage`, `/api/conversations`, `/ws/events`) tương thích ngược 100%. | `pcSetup/crates/core/src/{lib.rs, config.rs, acp.rs, providers/*}`, `pcSetup/crates/agent/src/{session_manager.rs, server.rs}` | `cargo test --workspace` pass 100%; 0 regression với Antigravity v1.4/v1.5; kiểm chứng **EC-43, EC-56, EC-63**. |
| **Sprint 14 (P0) — Claude Code & OpenAI Codex Drivers (PC End-to-End)** | Triển khai `providers/claude.rs` (`stream-json` bidirectional, `control_request`, `AskUserQuestion`, `Edit` diff, `TodoWrite` plan, base64 image, `~/.claude/projects` 0-subprocess + `watcher.rs`, `CLAUDE.md`/`.claude/commands`) và `providers/codex.rs` (`app-server` JSON-RPC + fallback `exec --json`, command/fileChange approval, `localImage`, `~/.codex/sessions` + `watcher.rs`, `config.toml`); bổ sung Golden Fixture Contract Tests. | `pcSetup/crates/core/src/providers/{claude.rs, codex.rs}`, `pcSetup/crates/core/src/config.rs`, `pcSetup/crates/agent/src/{session_manager.rs, watcher.rs}` | Unit test + mock NDJSON / JSON-RPC stream test cho cả 2 driver; kiểm chứng **EC-44..EC-50, EC-53..EC-55**. |
| **Sprint 15 (P0–P1) — PC Setup Guided CLI Dashboard, Handoff & Android Sub-Accounts + Smart Startup** | PC Setup UI 3 thẻ CLI (Auto-Detect + Guided Install/Login), `POST /api/sessions/{id}/handoff`, `diagnostics.rs`, `tray.rs` (kèm Desktop Terminal/IDE Handoff), `web_ui/*`; Android `AiProvider` + `CliAccountKey`, cây `PC -> CLI Sub-Account` trên `HistoryDrawer`/`WorkspaceScreen`/`QuotaSessionsScreen`/`PcFleetScreen`/`ProjectManagerSheet`/`ApprovalNotifier`, **Deterministic Smart Startup Resolver** (`grace 1.5s`, Soft Auto-Switch + Undo/WoL Banner). | `pcSetup/crates/setup/src/{installer.rs, gui.rs}`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/crates/agent/src/{tray.rs, server.rs, self_tests.rs}`, `mobileSetup/app/src/main/java/com/gravity/remote/{data/*, ui/*, service/ApprovalNotifier.kt, widget/*}` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; E2E 2 PC & 3 CLI vượt qua **EC-51, EC-52, EC-57..EC-62**. |

---

## 10. Giai đoạn 8 — Security Hardening & Standalone Remote 4G/5G Zero-Trust: Embedded Iroh + LAN Direct Priority (`v2.1.0` · Sprint 16–17)

> **Quyết định Kiến trúc Đã Chốt (Loại bỏ trùng lặp Tunnel):**
> - **Android ↔ PC (Kênh chính Standalone Zero-Config):** **Ưu tiên LAN trực tiếp (`< 2ms`)** bất cứ khi nào cùng Wi-Fi (tắt được qua `allow_lan = false`) → tự chuyển sang **Embedded Iroh P2P Direct (QUIC/UDP + Ed25519 mTLS 1.3)** → tự dự phòng qua **Default Iroh Blind Relay (HTTPS/443)** khi 4G/5G CGNAT chặn UDP. Cài `.exe` + `.apk` là dùng ngay 100% qua 4G/5G không cần Tailscale/VPN ngoài, không mở port WAN. Có ô **Custom Relay URL** trong Settings để tự host `iroh-relay` sau này nếu muốn.
> - **Tương thích ngược & Mở rộng iOS/Web PWA:** Giữ nguyên trường `tailscaleUrl` đang hoạt động và dùng **Tailscale Serve HTTPS** ở Mục 11 cho iOS/Web PWA. **Không** triển khai trùng lặp `Self-Hosted X25519 Relay` hay `Cloudflare Tunnel` ở giai đoạn lõi để giảm bề mặt tấn công và chi phí bảo trì.

---

### 10.1. Bảy Bất biến Bảo mật Bắt buộc (Non-Negotiable Security Invariants)

Vì PC Agent điều khiển trực tiếp AI CLI, chạy terminal task và thao tác Git trên Windows (mức rủi ro tương đương **RCE**), thiết kế tuân thủ tuyệt đối 7 bất biến sau:

1. **Zero Public Attack Surface:** PC **không bao giờ mở port WAN**, không Port Forwarding, không UPnP.
2. **Don't Roll Your Own Crypto:** Toàn bộ mã hóa đường truyền dùng chuẩn **TLS 1.3 Mutual Authentication trên QUIC** của crate `iroh` (`quinn` + `rustls`), định danh thiết bị bằng **Ed25519**.
3. **Zero-Knowledge (Blind) Relay:** Iroh Relay chỉ hỗ trợ bắt tay NAT hole-punching và chuyển tiếp QUIC/TLS 1.3 ciphertext. Ngay cả khi Relay bị xâm nhập hoàn toàn, kẻ tấn công không thể giải mã prompt/code/token và không thể giả mạo thiết bị.
4. **Default-Deny Handshake:** PC duy trì `allowlist` gồm các `mobile_node_id` (Ed25519 Public Key) đã duyệt. Kết nối từ Public Key lạ bị ngắt ngay tại tầng QUIC handshake (`403`), không bao giờ chạm tới Axum HTTP router.
5. **Ephemeral Out-of-Band Pairing + Hardening:** Bỏ phụ thuộc PIN 6 số tĩnh cho remote ([config.rs](file:///D:/remote-antigravity/pcSetup/crates/core/src/config.rs#L36-L37) giữ PIN chỉ như tùy chọn legacy trên LAN nội bộ). Cổng ghép đôi mặc định **ĐÓNG**, chỉ mở **120 giây** khi bấm nút trên PC, yêu cầu QR chứa **OTPT 256-bit** (`OsRng`) + so sánh **constant-time (`subtle`)** + đối chiếu mã **SAS 6 ký tự** + bấm **Chấp nhận** vật lý trên PC.
6. **Fail-Closed Secret Storage:** Khóa riêng PC + allowlist bọc bằng **Windows DPAPI** (`CryptProtectData`, `CurrentUser`); Android dùng **Android Keystore (StrongBox / AES-256-GCM)** đã vá fail-closed từ Sprint 10 + `allowBackup="false"` (đã có sẵn ở [AndroidManifest.xml](file:///D:/remote-antigravity/mobileSetup/app/src/main/AndroidManifest.xml#L23)) kèm `dataExtractionRules`.
7. **Defense-in-Depth ở Tầng Ứng dụng:** Cấm `?token=` dài hạn qua remote (thay bằng `POST /api/auth/ws-ticket` 30s 1-use & First-Frame Auth), Dual Rate Limit + Global Circuit Breaker, redacted `/api/health` khi chưa xác thực trên remote, Scoped Tokens + Refresh Rotation, **Step-Up Biometric Auth** cho lệnh nguy hiểm (`rm -rf`, `del /s`, `git push --force`, bật `auto`), HTTP Security Headers / Host+Origin check, Kill-Switch (`Pause Remote` / `Revoke All`), và nhật ký kiểm toán append-only `audit.jsonl` (tự xoay vòng 10 MB).

---

### 10.2. Mô hình Đe dọa (STRIDE Threat Model: T1 – T8)

| # | Kịch bản tấn công (Threat Vector) | Tác động nếu không chặn | Biện pháp triệt tiêu bắt buộc |
| :-: | :--- | :--- | :--- |
| **T1** | **Botnet quét IP / brute-force cổng `:8765`** | Chiếm quyền PC nếu lộ/dò PIN | PC chỉ nối outbound tới Iroh; không có cổng WAN. LAN listener giới hạn Private Network và tắt được qua `allow_lan = false`. |
| **T2** | **Relay Server bị hacker chiếm quyền hoàn toàn** | Đọc trộm code/prompt, chèn lệnh | Relay chỉ thấy QUIC/TLS 1.3 ciphertext (E2EE). Không giữ private key của PC hay Android -> không giải mã, không MITM, không spoof. |
| **T3** | **MITM trên Wi-Fi công cộng / 4G giả mạo** | Đánh cắp token, nghe lén phiên | Android ghim cứng `pc_node_id` (Ed25519 Public Key) nhận từ QR -> TLS 1.3 xác minh chữ ký PC, rớt ngay nếu sai khóa. |
| **T4** | **Kẻ lạ biết `pc_node_id` cố tình ghép đôi / brute-force** | Tự thêm thiết bị trái phép | ALPN `gravity-remote/pair/1` **đóng mặc định**. Mở 120s cần `256-bit secret`, constant-time compare, tối đa 3 lần sai hủy window + Global Circuit Breaker + bắt buộc bấm **Accept** trên PC. |
| **T5** | **Mất điện thoại / người lạ cầm máy đang mở** | Chạy lệnh độc hại / đẩy code Git | Bắt buộc Biometric Lock trên Remote + **Step-Up Biometric** cho lệnh nguy hiểm + Windows Toast báo kết nối mới + **1-click Kill-Switch (`Pause Remote` / `Revoke All`)** trên Tray. |
| **T6** | **App độc hại khác trên cùng Android gọi ké Local Proxy** | Lợi dụng tunnel đang mở gửi lệnh | Local proxy `127.0.0.1:<ephemeral>` của `mobile-bridge` bắt buộc header `X-Gravity-Local-Secret` (256-bit RAM-only mỗi lần mở app); thiếu/sai đóng TCP (`RST`) tức thì. |
| **T7** | **Malware cấp user / backup đọc trộm khóa cục bộ** | Đánh cắp khóa PC hoặc token | PC lưu `pc_identity.dpapi` & allowlist qua **Windows DPAPI**; Android fail-closed Keystore + `allowBackup="false"` + `dataExtractionRules`; thay `?token=` bằng `ws-ticket` 30s. |
| **T8** | **Quá tải / gián đoạn Iroh public relay** | Không nối được khi bị CGNAT | P2P UDP vẫn chạy trực tiếp không qua relay; cho phép nhập **Custom Relay URL** (`iroh-relay` tự host trên VPS $5/tháng) trong Settings. |

---

### 10.3. Kiến trúc Tổng thể, Giao thức `gravity://pair/v2` & Chuyển mạch Thông minh

```mermaid
flowchart LR
    subgraph Android["Android Client (mobileSetup - Kotlin + UniFFI)"]
        UI["Compose UI + Stores"]
        HTTP["OkHttp (GravityApiClient / WsSessionClient)<br/>+ Interceptor: X-Gravity-Local-Secret"]
        Vault["Android Keystore (Fail-Closed AES-256-GCM)"]
        Bridge["libgravity_tunnel.so (Rust iroh + UniFFI)<br/>Authenticated Local Proxy 127.0.0.1:ephemeral"]
        UI <--> HTTP
        HTTP <-->|"HTTP/WS + 256-bit RAM Secret"| Bridge
        Vault -.->|"Unwrap Ed25519 Seed"| Bridge
    end

    subgraph Transport["Hybrid Transport Layer (Auto-Failover + 10s Hysteresis)"]
        LAN["1. Direct LAN Wi-Fi (<2ms)<br/>Ưu tiên số 1 khi cùng mạng"]
        P2P["2. Iroh P2P Direct (QUIC/UDP)<br/>NAT Hole-Punching — E2EE mTLS 1.3"]
        Relay["3. Default Iroh Blind Relay (HTTPS/443)<br/>Fallback 4G/5G CGNAT — E2EE mTLS 1.3"]
    end

    subgraph PC["Windows PC Host (pcSetup - Rust Workspace)"]
        DPAPI["Windows DPAPI<br/>(pc_identity.dpapi + allowlist)"]
        TunnelPC["remote_tunnel.rs (iroh::Endpoint)<br/>ALPN: tunnel/1 (Allowlist) & pair/1 (120s)"]
        Axum["Axum Router (server.rs)<br/>Security Middleware + REST + WS + Multi-CLI"]
        LANListener["LAN TcpListener (:8765, Private Profile)"]
        DPAPI -.->|"Unprotect Ed25519 Key"| TunnelPC
        TunnelPC <-->|"In-Process Authenticated Bridge"| Axum
        LANListener <--> Axum
    end

    HTTP -.->|"Ưu tiên khi cùng Wi-Fi"| LAN
    LAN -.-> LANListener
    Bridge <==>|"Ưu tiên P2P"| P2P
    P2P <==>|"Ed25519 mTLS"| TunnelPC
    Bridge <==>|"CGNAT Fallback"| Relay
    Relay <==>|"Ed25519 mTLS"| TunnelPC
```

**Định dạng QR mới (`gravity://pair/v2`) & Luồng bắt tay:**
```text
gravity://pair/v2?nid=<pc_node_id_base32>&sec=<32byte_base64url>&exp=<unix_ts>&lan=http%3A%2F%2F192.168.1.10%3A8765&relay=<optional_custom_relay>&name=Workstation-PC
```
1. Người dùng bấm **"Thêm thiết bị (120s)"** trên PC Setup / Tray -> sinh `sec` 256-bit chỉ lưu RAM, mở ALPN `gravity-remote/pair/1`.
2. Android quét QR -> nối Iroh tới `nid` (mTLS chứng minh sở hữu `mobile_node_id`) -> gửi `PairHello { proof: HMAC-SHA256(sec, pc_nid || mobile_nid || "pair-v2"), device_name }`.
3. PC kiểm tra cửa sổ 120s & HMAC (constant-time) -> cả 2 màn hình hiển thị cùng mã **SAS 6 ký tự** (`SHA-256(sec || pc_nid || mobile_nid)`) -> người dùng đối chiếu khớp và bấm **[Chấp nhận]** trên PC.
4. PC lưu `mobile_node_id` vào Allowlist (DPAPI), sinh `device_token` 32-byte, đóng ngay Pairing Window & xóa `sec` -> Android nối phiên chính qua ALPN `gravity-remote/tunnel/1`.

**Quy tắc Chuyển mạch Thông minh (Smart Failover + Hysteresis):**
- `WIFI_OR_LAN` (khi `allow_lan = true`): probe `lanUrl` (`600ms`) -> thành công dùng **Direct LAN** (`< 2ms`).
- LAN thất bại hoặc sang `CELLULAR_OR_VPN`: `NetworkMonitor` gọi `bridge.notifyNetworkChanged()` -> chuyển ngay sang **Embedded Iroh** (mở song song Relay ~150–300ms + P2P UDP hole-punching nền tự nâng cấp không đứt WS).
- **Hysteresis 10 giây:** Đang ổn định trên Remote Tunnel mà Wi-Fi chập chờn -> giữ Remote tối thiểu `10s` trước khi thử quay lại LAN để không cắt ngang luồng stream AI.

---

### 10.4. Cấu trúc Module, Rủi ro Thực tế & CI/CD Native Build

- **PC (`pcSetup/`):**
  - `crates/core/src/dpapi.rs` *(mới)*: Wrapper Windows DPAPI (`windows-sys` feature `Win32_Security_Cryptography`).
  - `crates/core/src/config.rs`: Bổ sung `RemoteConfig { enabled, allow_lan, relay_mode: "default"|"custom"|"disabled", custom_relay_url, notify_on_remote_connect, remote_paused }`.
  - `crates/agent/src/remote_tunnel.rs` *(mới)*: Quản lý `iroh::Endpoint`, `ActivePairing` (120s RAM-only), strict allowlist, in-process bridge vào Axum `Router` (`hyper_util` + `tower::Service`, gắn `PeerTransportContext { is_remote_mtls, peer_node_id }`), Windows Toast báo kết nối remote (rate-limit 5 phút/thiết bị).
  - `crates/agent/src/{auth.rs, server.rs, tray.rs}`: OTPT 256-bit, `subtle` constant-time, Dual Rate-Limit + Global Circuit Breaker, Scoped Tokens + Refresh Rotation, `POST /api/auth/ws-ticket` (30s 1-use), redacted `/api/health` khi chưa auth trên remote, `audit.jsonl`, `mobile_node_id` trong `StoredToken`, Revoke cắt QUIC `< 1s`, Kill-Switch (`Pause Remote` / `Revoke All`).
- **Android (`pcSetup/crates/mobile-bridge` + `mobileSetup/`):**
  - `pcSetup/crates/mobile-bridge` *(crate Rust mới, UniFFI)*: Biên dịch ra `libgravity_tunnel.so` (`arm64-v8a`, `armeabi-v7a`, `x86_64`) qua `cargo-ndk` + `uniffi-bindgen`.
  - API tối giản: `start(seed32, customRelayUrl?)`, `stop()`, `pairWithPc(...)`, `openLocalProxyForPc(...) -> { port, localSecretHex }`, `closeLocalProxy(...)`, `getPeerStatus(...)`, `notifyNetworkChanged()`.
  - OkHttp Interceptor chèn `X-Gravity-Local-Secret` khi gọi `127.0.0.1:<proxy_port>`; `mobile-bridge` xác minh constant-time rồi tước header trước khi đẩy qua QUIC.
  - **Lưu ý rủi ro & tối ưu dung lượng APK:** Tích hợp `iroh` native sẽ tăng APK ~8–15 MB theo ABI -> dùng ABI split (`arm64-v8a` ưu tiên cho release) và thêm cờ `-SkipNativeBuild` vào `mobileSetup/build_apk.ps1` để dev UI Kotlin không phải rebuild Rust mỗi lần. Bắt đầu Sprint 17 bằng **PoC đo ổn định Android Doze + đổi mạng Wi-Fi ↔ 4G** trước khi nối toàn bộ UI.

---

### 10.5. Ma trận Kiểm chứng Bảo mật & Standalone Remote 4G/5G (`EC-64..EC-75`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-64** | Access Control | Thiết bị lạ biết `pc_node_id` thử kết nối ALPN `gravity-remote/tunnel/1` | Ngắt ngay tại QUIC handshake (`403`), **0 request** chạm Axum router. |
| **EC-65** | Pairing Gate | Gửi `PairHello` khi chưa mở Pairing Window, sau 120s, dùng lại QR đã pair, hoặc brute-force | Từ chối 100%; 3 lần sai hủy window ngay; Global Circuit Breaker khóa 15 phút + cảnh báo đỏ trên Tray. |
| **EC-66** | Local Proxy | Chạy `adb shell curl http://127.0.0.1:<proxy_port>/api/health` từ ngoài app (thiếu `X-Gravity-Local-Secret`) | `mobile-bridge` đóng TCP tức thì (`RST`), 0 byte forward sang PC. |
| **EC-67** | E2EE Integrity | Bắt gói tin (Wireshark/tcpdump) giữa Android 4G/5G và Iroh Relay | 100% QUIC/TLS 1.3 ciphertext; không lộ HTTP header, token, tên file hay prompt. |
| **EC-68** | Instant Revoke | Đang stream chat 4G -> bấm **Revoke** hoặc **Pause Remote** trên PC Tray | QUIC & WebSocket cắt trong `< 1s`; mọi reconnect đều bị từ chối. |
| **EC-69** | DPAPI Storage | Đọc `%LOCALAPPDATA%\GravityRemote\pc_identity.dpapi` từ tài khoản khác / text editor | Không đọc được khóa riêng dạng rõ; chỉ giải mã trong đúng phiên Windows User tạo ra. |
| **EC-70** | Seamless Roaming | Đang stream AI trên Wi-Fi (LAN) -> tắt Wi-Fi sang 4G/5G -> bật lại Wi-Fi | Chuyển mạch `LAN -> Iroh (Relay/P2P) -> LAN` mượt, `sync_hello` + `last_event_id` không mất/lặp tin, không flapping nhờ hysteresis 10s. |
| **EC-71** | Strict LAN-Off | Bật `allow_lan = false` trong PC Settings | PC không mở cổng `:8765` trên card mạng LAN; chỉ hoạt động qua Iroh E2EE mTLS. |
| **EC-72** | Zero Info Leak | Request từ remote chưa xác thực gọi `GET /api/health` hoặc truyền `?token=...` trên URL WS | `/api/health` chỉ trả `{"status":"ok"}` (0 lộ hostname/MAC/providers); WS từ chối `?token=` dài hạn, yêu cầu `ws-ticket` / First-Frame Auth. |
| **EC-73** | Step-Up Auth | Bật chế độ `auto` hoặc duyệt lệnh nguy hiểm (`rm -rf`, `del /s`, `git push --force`) trên Android | Bắt buộc xác nhận `BiometricPrompt` trước khi gửi về PC; hủy sinh trắc học -> không gửi request. |
| **EC-74** | Header Spoofing | Thiết bị trên LAN gửi giả mạo `X-Forwarded-For` / `CF-Connecting-IP` để vượt rate limit | Cổng LAN `:8765` bỏ qua hoàn toàn mọi header proxy; xác thực Host/Origin chống CSWSH. |
| **EC-75** | Gaming + Iroh | Chơi game DirectX Fullscreen khi Iroh Tunnel đang hoạt động | **0 cửa sổ console**, 0 tiến trình ngoài phụ thuộc (`iroh` nhúng in-process trong `GravityRemoteAgent.exe`), FPS ổn định tuyệt đối. |

---

### 10.6. Lộ trình Triển khai Giai đoạn 8 (`Sprint 16 – Sprint 17`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 16 (P0) — Security Hardening Nền tảng (PC + Android)** | Tạo `crates/core/src/dpapi.rs` bọc khóa/allowlist PC; nâng cấp `auth.rs` & `server.rs` (Pairing Window 120s + OTPT 256-bit `subtle` constant-time + SAS 6 ký tự + popup Accept PC, Dual Rate-Limit + Global Circuit Breaker, Scoped Tokens + Refresh Rotation, `POST /api/auth/ws-ticket` 30s thay `?token=`, redacted `/api/health`, Host/Origin/Security Headers, `audit.jsonl`, Kill-Switch `Pause Remote`/`Revoke All` trên Tray & Setup); Android cập nhật `QrPayloadParser.kt` (`gravity://pair/v2`) & **Step-Up Biometric Auth** trên `ApprovalBannerCard`/`SessionControlSheet`/`DiffScreen`. | `pcSetup/crates/core/src/{dpapi.rs, config.rs}`, `pcSetup/crates/agent/src/{auth.rs, server.rs, tray.rs}`, `pcSetup/assets/setup_ui/index.html`, `mobileSetup/.../{QrPayloadParser.kt, BiometricLockHelper.kt, ApprovalBannerCard.kt, DiffScreen.kt}` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-65, EC-69, EC-72..EC-74**. |
| **Sprint 17 (P0–P1) — Embedded Iroh Core (PC + Android) & CI Native Build** | **Bước 1 (PoC):** Kiểm chứng `iroh` PC ↔ Android qua 4G/5G CGNAT & Android Doze.<br/>**Bước 2 (Production):** Xây dựng `crates/agent/src/remote_tunnel.rs` (ALPN `pair/1` & `tunnel/1`, strict allowlist, in-process Axum bridge, Default + Custom Relay URL, `allow_lan`, Windows Toast) và `pcSetup/crates/mobile-bridge` (UniFFI + Authenticated Local Proxy `X-Gravity-Local-Secret`); tích hợp OkHttp Interceptor, `NetworkMonitor`, failover `LAN -> P2P -> Relay` (hysteresis 10s), badge kết nối trên `PcFleetScreen`/`WorkspaceScreen`; cập nhật `android-ci.yml`, `release.yml`, `build_apk.ps1` (`-SkipNativeBuild`, ABI split). | `pcSetup/crates/agent/src/remote_tunnel.rs`, `pcSetup/crates/mobile-bridge/*`, `mobileSetup/.../{GravityApiClient.kt, WsSessionClient.kt, NetworkMonitor.kt, DomainModels.kt, PcFleetScreen.kt, WorkspaceScreen.kt, SetupScreen.kt}`, `.github/workflows/{android-ci.yml, release.yml}`, `mobileSetup/build_apk.ps1` | CI xanh cả Windows & Android (APK release có đủ `arm64-v8a` + `armeabi-v7a`); test thật Wi-Fi ↔ 4G vượt qua **EC-64, EC-66..EC-68, EC-70, EC-71, EC-75**. |

---

## 11. Giai đoạn 9 — Hệ sinh thái Hoàn thiện: Zero-Payload Push, Full PWA cho iOS/Web, Git Worktree & Voice Nâng cao (`v2.2.0` · Sprint 18–20)

> **Mục tiêu:** Hấp thụ nốt các thế mạnh hàng đầu của ứng dụng chính chủ Google / Anthropic / OpenAI mà không làm phình kiến trúc lõi: (1) Push Notification không tốn pin nền chuẩn Zero-Leak, (2) Full PWA mượt cho iPhone/iPad/Web chạy qua **Tailscale Serve HTTPS**, (3) Git Worktree Isolation chạy song song nhiều AI agent không đè file nhau, và (4) nâng cấp nút Voice sẵn có lên streaming + đa nền tảng.

---

### 11.1. Trụ cột A — Push Notification Zero-Payload & Adaptive Battery (`push_service.rs`)
- **Nguyên tắc Zero-Leak:** Tuyệt đối **0 byte** prompt, mã nguồn, tên file hay lệnh shell gửi qua server push bên thứ 3. Chỉ đẩy Wakeup Envelope tối giản:
  `{ "v": 1, "kind": "approval_required | turn_complete | session_error", "pc_fp": "<12-hex>", "session_id": "<uuid>", "provider": "...", "ts": ... }`
- Khi nhận Push (kể cả lúc Android Doze / MIUI ngủ sâu hoặc iPhone khóa màn hình), thiết bị thức dậy `< 1s`, gọi thẳng về PC qua kênh mã hóa (Iroh / LAN / Tailscale) để kéo chi tiết thật và hiển thị thông báo kèm nút duyệt nhanh.
- **2 Kênh Push ưu tiên (0 server phải tự vận hành):**
  1. **Web Push API chuẩn RFC 8291 (VAPID + E2EE P-256 tích hợp sẵn trên PC):** Tự sinh khóa VAPID tại `%LOCALAPPDATA%\GravityRemote\vapid.json`; gắn `PushSubscription` theo `token_id` (thu hồi thiết bị = xóa subscription); hoạt động native trên iOS 16.4+ Safari PWA & Chrome.
  2. **UnifiedPush / `ntfy` (Privacy-First cho Android):** Hỗ trợ distributor UnifiedPush hoặc topic ngẫu nhiên 256-bit có auth token cho máy MIUI/HyperOS hoặc không có Google Play Services *(tùy chọn mở rộng stateless FCM wakeup sau nếu phát hành Play Store)*.
- **Adaptive Power Mode (`AgentMonitorService.kt`):** Khi đã bật Push Channel và không có phiên nào đang `running`, sau 5 phút tắt màn hình tự đóng WS nền (tiêu thụ pin nền ~0%).

### 11.2. Trụ cột B — Full Commercial-Grade PWA cho iOS / iPad / Web + Tailscale Serve HTTPS
- **Hạ tầng kết nối HTTPS cho iOS/Web:** Tích hợp nút 1 chạm trong PC Setup dò `tailscale.exe` và bật `tailscale serve --bg https / http://127.0.0.1:8765` (cấp HTTPS hợp lệ `https://<pc>.<tailnet>.ts.net` chỉ truy cập được trong Tailnet riêng — đủ điều kiện cho iOS PWA + Web Push + WebAuthn mà không lộ ra Internet công cộng).
- **Nâng cấp `pcSetup/assets/web_ui/`:**
  - Bổ sung `/manifest.json`, `/sw.js` (offline shell `< 200ms`, xử lý `push` & `notificationclick` deep-link), bộ icon + iOS safe-area (`viewport-fit=cover`, `env(safe-area-inset-*)`).
  - **Viết lại Markdown renderer trong `web_ui/app.js` sang DOM-safe (`document.createElement` + `textContent`)**, loại bỏ hoàn toàn `.innerHTML` cho nội dung AI (chống XSS 100% kết hợp Strict CSP `default-src 'self'; script-src 'self'; frame-ancestors 'none'`).
  - Đồng bộ đủ tính năng: Multi-Provider Switcher & Handoff, Nested Lists / GFM Table / KaTeX nhẹ / Mermaid / Lightbox / `file:///` Code Viewer, Diff + Git Actions, Quota đa Provider, Remote Task Terminal ANSI, và khóa **WebAuthn (Face ID / Touch ID)**.

### 11.3. Trụ cột C — Git Worktree Isolation & Nâng cấp Voice-to-Prompt
1. **Git Worktree Isolation (`git_service.rs`, `session_manager.rs`, `server.rs`):**
   - `POST /api/sessions` hỗ trợ `use_worktree: true` -> tạo thư mục cô lập tại `%LOCALAPPDATA%\GravityRemote\worktrees\<project_id>\<session_id>` (kiểm tra dung lượng trống >= 500 MB) với nhánh `gr/<provider>/<short_id>` (`git worktree add`, chạy ẩn `HIDDEN_BG_CREATION_FLAGS`).
   - Cho phép chạy song song Antigravity + Claude Code + Codex trên **cùng 1 repo** mà không bao giờ ghi đè file nhau.
   - `GET /api/sessions/{id}/diff`, `POST /api/sessions/{id}/worktree/merge` (bắt buộc chạy `git merge-tree` dry-run kiểm tra conflict trước, xác nhận 2 bước, tuyệt đối không force-merge), `DELETE /api/sessions/{id}/worktree` (dọn sạch worktree + nhánh tạm, cảnh báo worktree quá 7 ngày).
2. **Nâng cấp Voice-to-Prompt (mở rộng từ nút Micro `RecognizerIntent` đã có tại `WorkspaceScreen.kt:1501-1515`):**
   - **Android:** Nâng cấp từ popup `RecognizerIntent` sang **inline `android.speech.SpeechRecognizer`** (sóng âm trực tiếp trong `WorkspaceComposer`, streaming text song ngữ Việt–Anh vào ô nhập để kiểm tra thuật ngữ code trước khi bấm Gửi, tự lưu vào `composerDraftByScope`).
   - **Web PWA:** Dùng Web Speech API (`SpeechRecognition` / `webkitSpeechRecognition`).
   - **Tùy chọn Local Whisper trên PC (`POST /api/transcribe`, <= 5 MB):** Nhận diện chính xác thuật ngữ code tiếng Anh xen tiếng Việt 100% offline khi PC có cài `whisper.cpp` / `faster-whisper`.

---

### 11.4. Ma trận Kiểm chứng & Lộ trình Giai đoạn 9 (`EC-76..EC-79` · `Sprint 18 – Sprint 20`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-76** | Push & Battery | Android tắt màn hình 2 giờ (Doze / MIUI), PC phát Approval / Turn Complete | Server push nhận **0 byte** code/prompt; Android thức dậy `< 2s`, kéo chi tiết trực tiếp từ PC và duyệt lệnh thành công. |
| **EC-77** | iOS PWA & XSS | Mở trên iPhone Safari (Add to Home Screen) qua Tailscale Serve HTTPS; AI trả về `<script>alert(1)</script>`, `<img src=x onerror=...>`, `[x](javascript:alert(1))` | Web Push & Deep-Link chạy chuẩn trên iOS; DOM-safe renderer + Strict CSP chặn 100% XSS test vectors. |
| **EC-78** | Git Worktree | Chạy song song Antigravity + Claude Code ở chế độ Worktree trên cùng 1 repo | 2 phiên sửa file độc lập không đè nhau; `merge-tree` dry-run báo rõ conflict trước khi merge; xóa worktree dọn sạch thư mục & nhánh tạm. |
| **EC-79** | Voice Streaming | Đọc prompt tiếng Việt pha từ khóa code tiếng Anh qua Micro inline trên Android / PWA khi mạng chập chờn | Text stream trực tiếp vào ô nhập để soát trước khi gửi; rớt mạng vẫn giữ nguyên trong `composerDraftByScope`. |

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 18 (P0–P1) — Zero-Payload Push & Adaptive Battery** | Tạo `crates/agent/src/push_service.rs` (VAPID RFC 8291 + UnifiedPush/`ntfy` Zero-Payload Wakeup, gắn theo `token_id`); Android Push Wakeup receiver + Adaptive Power Mode trên `AgentMonitorService`. | `pcSetup/crates/agent/src/{push_service.rs, server.rs, session_manager.rs, auth.rs}`, `mobileSetup/.../{AgentMonitorService.kt, ApprovalNotifier.kt, SetupScreen.kt}` | Unit + E2E kiểm chứng **EC-76** (0 byte code trên server push, thông báo nổ `< 2s` sau 2 giờ Doze). |
| **Sprint 19 (P1) — Full Commercial-Grade PWA (iOS/Web) & Tailscale Serve** | Viết lại Markdown trong `web_ui/app.js` sang DOM-safe (bỏ `.innerHTML` cho nội dung AI); thêm `manifest.json`, `sw.js`, Multi-Provider/Handoff/Diff/Terminal/WebAuthn + Strict CSP; nút 1 chạm `tailscale serve --bg` trên PC Setup. | `pcSetup/assets/web_ui/{index.html, app.js, style.css, manifest.json, sw.js, icons/*}`, `pcSetup/crates/agent/src/server.rs`, `pcSetup/crates/setup/src/gui.rs` | Test trên iPhone Safari (A2HS), Android Chrome & Desktop vượt qua **EC-77** (100% XSS blocked, WCAG AA Light/Dark). |
| **Sprint 20 (P1–P2) — Git Worktree Isolation & Voice-to-Prompt Nâng cao** | Quản lý Git Worktree trong `git_service.rs`/`session_manager.rs`/`server.rs` + UI tạo/diff/merge/dọn trên Android & PWA; nâng cấp Voice sang inline `SpeechRecognizer` (Android), Web Speech API (PWA) và tùy chọn `POST /api/transcribe` Local Whisper. | `pcSetup/crates/agent/src/{git_service.rs, session_manager.rs, server.rs}`, `mobileSetup/.../{WorkspaceScreen.kt, DiffScreen.kt, SessionControlSheet.kt}`, `pcSetup/assets/web_ui/*` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-78, EC-79**. |

---

## 12. Bản đồ Tổng hợp Lộ trình Hợp nhất (`Sprint 10 → Sprint 20`)

| Phiên bản | Giai đoạn | Sprint | Trọng tâm chính | Phạm vi Edge Cases |
| :--- | :--- | :---: | :--- | :---: |
| **`v1.4.0`** *(Đã xong)* | Giai đoạn 1–5 (Mục 1–7) | `Sprint 1–9` | Nền tảng PC + Android, Zero-Lag Gaming Mode, Auto-Sync, State Restore, Deep-Link, Rich Chat v1, Spinner, Task Terminal, Biometric, Widget. | `EC-01..EC-27` |
| **`v1.5.0`** *(Đã xong)* | Giai đoạn 6 (Mục 8) | `Sprint 10–12` | Vá 21 lỗi Mobile (`issues.md` + code audit), Chat Engine AST + LaTeX + Mermaid + `<details>`, Coil 3 + Camera full-res, **vá fail-open `CryptoTokenVault.kt`**, **refactor tách `MultiPcCoordinator.kt`** (`54/54` Android tests đạt). | `EC-28..EC-42` |
| **`v2.0.0`** | Giai đoạn 7 (Mục 9) | `Sprint 13–15` | Đa CLI Provider (`Antigravity` + `Claude Code` + `Codex`), Guided Setup, Handoff, Sub-Account 2 tầng (`PC -> CLI`), Smart Startup Auto-Failover (`grace 1.5s`). | `EC-43..EC-63` |
| **`v2.1.0`** | Giai đoạn 8 (Mục 10) | `Sprint 16–17` | Security Hardening nền tảng (DPAPI, OTPT 256-bit 120s + SAS, Circuit Breaker, `ws-ticket`, Step-Up Biometric, `audit.jsonl`) & **Embedded Iroh** Standalone 4G/5G + LAN Priority. | `EC-64..EC-75` |
| **`v2.2.0`** | Giai đoạn 9 (Mục 11) | `Sprint 18–20` | Push Zero-Payload (VAPID RFC 8291 + UnifiedPush/`ntfy`), Full DOM-safe PWA cho iOS/Web qua Tailscale Serve HTTPS, Git Worktree Isolation, Voice Streaming & Local Whisper. | `EC-76..EC-79` |
