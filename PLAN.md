# KẾ HOẠCH TỐI ƯU & MỞ RỘNG DỰ ÁN: **REMOTE-ANTIGRAVITY (GRAVITY REMOTE v2)**

> **Trạng thái hiện tại của repository (đã kiểm chứng trực tiếp từ mã nguồn tại `D:\remote-antigravity`):**
> - **Kiến trúc thực tế đã vượt qua bản v1 (`pc_bridge/` + `mobile_apk/`):** Hai thư mục `pc_bridge/` và `mobile_apk/` hiện chỉ còn `.gitkeep` (di sản của kế hoạch cũ). Hệ thống đang chạy thực tế gồm:
>   - **PC (`pcSetup/` — Rust Workspace):** 3 crates `crates/core`, `crates/agent`, `crates/setup` (`Gravity Remote Setup.exe`, `GravityRemoteAgent.exe` đang chạy nền với tray icon, HTTP + WebSocket tại port `8765`, `assets/web_ui/` fallback, bộ self-tests + diagnostics).
>   - **Mobile (`mobileSetup/` — Native Kotlin + Jetpack Compose):** Ứng dụng `Gravity Remote` (`com.gravity.remote`, đã build ra `GravityRemote.apk`) với 5 màn hình (`PcFleetScreen`, `WorkspaceScreen`, `DiffScreen`, `QuotaSessionsScreen`, `SetupScreen`), `LanScanner`, `NsdHelper`, CameraX + ZXing QR offline, `WsSessionClient`, `MultiPcCoordinator`, `AgentMonitorService` (`ForegroundService`) + notification action duyệt lệnh trực tiếp.
> - **Vệ sinh Repo & Git:** Thư mục `D:\remote-antigravity` **chưa khởi tạo Git** (`not a git repository`), đang chứa cache runtime WebView2 (`pcSetup/Gravity Remote Setup.exe.WebView2/`), file keystore (`mobileSetup/gravity-remote-release.jks`, `keystore.properties`), và `local.properties` cần được bảo vệ bởi `.gitignore` trước khi commit.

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
