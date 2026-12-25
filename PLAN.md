# KẾ HOẠCH CHIẾN LƯỢC & LỘ TRÌNH DỰ ÁN: **GRAVITY REMOTE — CROSS-VENDOR AI WORKSTATION COCKPIT (`v3.0.0`)**

> **Trạng thái hiện tại (`v2.5.0` ✅ Đã hoàn tất 6/6 Giai đoạn `v2.0.0 → v2.5.0` · `Sprint 13–29` · `EC-43..EC-124` · Đang xoay trục sang `v3.0.0` / `Sprint 30`):**
> - **Repository chính thức (`Tiendat99/GravityRemote`):** Đã hoàn tất toàn bộ 12 Giai đoạn (`v1.0.0 → v2.5.0` / `Sprint 1–29` / `EC-01..EC-124`), CI/CD GitHub Actions (`pc-ci.yml`, `android-ci.yml`, `release.yml`), phát hành PC Portable ZIP + Android APK qua GitHub Releases.
> - **PC (`pcSetup/` — Rust Workspace):**
>   - `crates/core`: `i18n.rs`, `updater.rs`, `diagnostics.rs` (kèm trạng thái 3 CLI `providers`), `config.rs` (`default_provider`, `providers`, `max_live_sessions` alias, `default_provider` trên project), `win.rs` (`ProcessJobObject` + `SingleInstanceGuard` + `SHQueryUserNotificationState` + Win32 native Registry PATH reader không dùng PowerShell + **`FocusPowerGuard` thread-affine `SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)` & `SC_MONITORPOWER` *(nâng cấp ở `v2.5.0` / Sprint 26: bỏ `SC_MONITORPOWER` gây Modern Standby S0ix Sleep, thay bằng `PowerCreateRequest` + Black Screen Overlay tùy chọn)* + `ProcessPriorityMode`**), `network.rs` (Win32 `GetAdaptersAddresses`), `acp.rs` (**đọc trực tiếp `conversation_summaries.db` qua `rusqlite` in-process < 3ms, 0 subprocess**), `agy.rs`, và đầy đủ tầng **`providers/{mod,antigravity,claude,codex,registry}.rs`** (`ProviderId`, `ProviderEvent`, `ProviderDriver`, `ProviderRegistry`, `ClaudeProcess` stream-json hai chiều, `CodexAppServerProcess` JSON-RPC 2.0 + fallback `codex exec --json`, đọc lịch sử 0-subprocess và quét capabilities cho cả 3 CLI).
>   - `crates/agent`: Axum HTTP/WS đã mô-đun hóa (`server/{mod,projects,providers,host_control,ws,media,tasks}.rs`) với `GET /api/providers`, `POST /api/providers/{id}/refresh`, `POST /api/sessions/{id}/handoff`, **`GET/POST /api/focus-mode`, `POST /api/focus-mode/display-off`, `GET /api/host/update`, `POST /api/host/update/apply`**, mở rộng `/api/health`, `/api/models`, `/api/usage`, `/api/conversations`, `/api/projects/{id}/capabilities?provider=...`, `/api/sessions` và `/ws/events`; `session_manager/{mod,acp_loop,acp_codec,provider_loops}.rs` chạy đồng thời cả 3 CLI dùng chung `ReplayBuffer` + JSONL + `PendingApproval` + LRU Reaper + Gaming Mode / **Focus Mode** + `create_handoff_session`; `watcher.rs` theo dõi cả `~/.gemini/antigravity*`, `~/.claude/projects` và `~/.codex/sessions` (tự tạm dừng quét nền khi Gaming/Focus Mode); `tray.rs` hiển thị phân rã phiên theo engine + nút **Focus Mode** + nút **Desktop Handoff** mở Terminal tại project gần nhất.
>   - `crates/setup`: **Native Rust GPUI (`0.3.0`)** UI (`1080×720`, DirectX 11 / DirectWrite, không dùng WebView2) VI/EN 4 trang + thẻ QR v2 thuần GPU (`LAN`/`Tailscale`/`PWA Magic-Link`) + xác nhận SAS 6 ký tự + chọn thư mục gốc & cổng +/- + chuyển dữ liệu Portable 1 chạm + nâng cấp In-Place ZIP.
> - **Mobile (`mobileSetup/` — Native Kotlin + Jetpack Compose):**
>   - Ứng dụng `Gravity Remote` (`com.gravity.remote`) song ngữ VI/EN, **Chat Engine AST thế hệ mới** (`org.jetbrains:markdown:0.7.3` + Incremental Cache + Streaming Closure Buffer + `parseSafe()` fallback + 2-pass Table + oversized table guard + Nested Lists + **100% Native Pure-Compose LaTeX & Mermaid** tại `MathMermaidViews.kt` + `<details>`).
>   - **Đa CLI Sub-Account 2 tầng & Smart Startup (`v2.0.0`):** `AiProvider` (`AGY`/`CLD`/`CDX`) với bảng màu WCAG AA Light/Dark (`Theme.kt`), `CliAccountKey`, bộ chuyển Sub-Account 2 tầng + bộ lọc *"Tất cả CLI"* trong `HistoryDrawer.kt`, Context Ribbon + **Smart Startup Banner** (`SmartStartupResolver.kt`, grace window `1.5s`, Soft Auto-Switch không ghi đè `lastActivePcId`, Anti-Surprise chip khi PC cũ online lại) trong `WorkspaceScreen.kt`, chọn Reasoning Effort + nút **Handoff** sang CLI khác trong `SessionControlSheet.kt`, và Deep-Link đính `EXTRA_PROVIDER_ID` (`ApprovalNotifier.kt`, `MainActivity.kt`).
>   - **Media Pro:** Coil 3 RAM/Disk cache (`GravityMediaLoader`) + Lightbox Pro + Camera full-res EXIF + Multi-Pick (`PickMultipleVisualMedia`).
>   - **UX & An toàn:** Bottom-anchor auto-scroll, scoped Flows, serialized `HistoryReplace`, Long-Press Sheet + Select Text, Search `1/N`, Queue song song nút Stop, Approval retry-safe, WS backoff 30s, **fail-closed `CryptoTokenVault.kt`** + `dataExtractionRules`, Nav Bar thông minh, `WorkspaceSessionState` + Deep-Link, Terminal ANSI, Khóa Sinh trắc học, Home Screen Widget, và tách gọn các module lớn (`WorkspaceScreen.kt` / `WorkspaceComposer.kt` / `WorkspaceChatComponents.kt`, `MultiPcCoordinator.kt` + domain stores).
> - **Lịch sử triển khai `v1.0.0 → v1.5.1` (Giai đoạn 1–6 / `Sprint 1–12`):** Được lưu trữ đầy đủ tại [docs/PLAN_ARCHIVE_V1.md](./docs/PLAN_ARCHIVE_V1.md).
>
> **Nợ kỹ thuật & khoảng trống kỹ thuật cần giải quyết trong lộ trình sắp tới:**
> 1. ~~`acp.rs::list_all_acp_conversations` spawn 2 tiến trình `agy acp --stdio`~~ → **ĐÃ XỬ LÝ XONG ở Sprint 13** (chuyển sang đọc trực tiếp SQLite `conversation_summaries.db` in-process `< 3ms`, 0 subprocess; thay `read_process_path_from_registry()` từ PowerShell sang Win32 Registry API).
> 2. ~~`web_ui/app.js` vẫn dùng `.innerHTML` ở ~15 vị trí (kể cả nội dung Markdown AI)~~ → **ĐÃ XỬ LÝ XONG ở Sprint 16** (chuyển 100% sang DOM-safe `renderMarkdownDom` + `replaceChildren` + Strict CSP; test tự động chặn tái phát `.innerHTML`/`insertAdjacentHTML`).
> 3. ~~**Harden 3-CLI Drivers & Streaming (phát hiện qua đối chiếu kiến trúc đa-engine):** Hiện `provider_loops.rs` chưa gộp delta (`16ms/50ms`) trước khi đẩy WS, chưa có `CrashLoop` breaker & `Warm Park` giữ Prompt Cache; `claude.rs` chưa gắn boot kill-switches & MCP Readiness Gate; `codex.rs` chưa bật `optOutNotificationMethods` & fallback `thread/archive -> unarchive` khi lệnh con treo trên Windows~~ → **ĐÃ XỬ LÝ XONG ở Sprint 21**.
> 4. ~~**Focus Mode kích hoạt nhầm Sleep / Modern Standby S0ix (`win.rs`, `PcFleetScreen.kt`)**~~ → **ĐÃ XỬ LÝ XONG ở Sprint 26** (`PowerCreateRequest` + Black Screen Overlay đa màn hình + Power Telemetry).
> 5. ~~**Đồng bộ lịch sử PC ↔ Android chưa nhất quán & lỗi nối lại chat cũ**~~ → **ĐÃ XỬ LÝ XONG ở Sprint 27** (`history_index.db` WAL SQLite trên PC, đọc 3-CLI JSONL 0-subprocess, live-tailer `history_sync_delta`, xóa hoàn toàn `ConversationCacheRepository` trên Android).
> 6. ~~**Phân phối Host PC dạng `.exe` cài vào `%LOCALAPPDATA%` thay vì Portable ZIP tự chứa**~~ → **ĐÃ XỬ LÝ XONG ở Sprint 26** (`GravityRemote-PC-v2.5.0-win64-portable.zip`, `data/host_status.json`, In-Place ZIP Self-Update).
> 7. ~~**Vẫn tồn tại luồng kết nối nhập tay / PIN 6 số & PC Setup chưa phát QR v2**~~ → **ĐÃ XỬ LÝ XONG ở Sprint 28** (khóa `POST /api/pair` trả `410 Gone`, thuần QR `gravity://pair/v2` + chọn ảnh từ thư viện, Web PWA `#pair=` Magic-Link + SAS 6 ký tự).
> 8. ~~**Selection Option bị trùng lặp (dup) & lỗi hiển thị + UI Mobile/PC cần tối giản chuẩn thực chiến**~~ → **ĐÃ XỬ LÝ XONG ở Sprint 29** (`InteractiveChoiceCard` + `InlineMarkdownChoiceBar` chống dup, OLED Obsidian UI tối giản, Native GPUI PC App).
> 9. **Google phát hành Antigravity Mobile chính chủ (21/12/2026):** Xoay trục toàn diện sang **“Cross-Vendor AI Workstation Cockpit” (`v3.0.0` · Giai đoạn 13 / `Sprint 30–33`)** — `Sprint 30` đang triển khai.

---

## Tổng quan Lộ trình Tiếp theo (7 Giai đoạn · `Sprint 13 → Sprint 33` · `EC-43 → EC-136`)

> **Lưu ý bản quyền tham chiếu:** Các nâng cấp kiến trúc từ `Sprint 16–33` được thiết kế **clean-room bằng Rust + Kotlin** dựa trên giao thức chuẩn mở (ACP, Claude `stream-json`, Codex `app-server`, MCP Streamable HTTP, PowerShell OSC 133, Win32 Power Requests, GPUI DirectX 11/DirectWrite, Git plumbing, RFC 8291) và nguyên lý UX thực chiến — không sao chép mã nguồn dự án ngoài.

| Phiên bản | Giai đoạn | Sprint | Trọng tâm chính | Phạm vi Edge Cases |
| :--- | :--- | :---: | :--- | :---: |
| **`v1.4.0`** *(Đã xong)* | Giai đoạn 1–5 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 1–9` | Nền tảng PC + Android, Zero-Lag Gaming Mode, Auto-Sync, State Restore, Deep-Link, Rich Chat v1, Spinner, Task Terminal, Biometric, Widget. | `EC-01..EC-27` |
| **`v1.5.1`** *(Đã xong)* | Giai đoạn 6 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 10–12` | Vá 21 lỗi Mobile, Chat Engine AST + Pure-Compose LaTeX/Mermaid + `<details>` + Resilience guards (`v1.5.1`), Coil 3 + Camera full-res, fail-closed `CryptoTokenVault.kt`, dọn dẹp & mô-đun hóa mã nguồn (`33/33` Rust + `56/56` Android tests đạt). | `EC-28..EC-42` |
| **`v2.0.0`** *(Đã xong)* | **Giai đoạn 7 (Mục 1)** | `Sprint 13–15` ✅ | Đa CLI Provider (`Antigravity` + `Claude Code` + `Codex`), cắt spawn `list_all_acp_conversations`, Guided Setup 3 CLI, Session Handoff, Sub-Account 2 tầng (`PC -> CLI`), Smart Startup Auto-Failover (`grace 1.5s`), kèm Focus Mode & Remote Host Self-Update (`51/51` Rust + `67/67` Android tests khi phát hành `v2.0.0`). | `EC-43..EC-63` |
| **`v2.1.0`** *(Đã xong)* | **Giai đoạn 8 (Mục 2)** | `Sprint 16–17b` ✅ | Security Hardening nền tảng (DPAPI, OTPT 256-bit 120s + SAS, Circuit Breaker, `ws-ticket`, DOM-safe `web_ui` + CSP, Step-Up Biometric, **Server-Side Danger Clamp 14 nhóm**, `.mcp.json` fail-closed, Error Scrubber, Ed25519 Update Sig, `renameRetrying`, `audit.jsonl`) & **Embedded Iroh** Standalone 4G/5G + LAN Priority (`17a` & `17b`). | `EC-64..EC-75` |
| **`v2.2.0`** *(Đã xong)* | **Giai đoạn 9 (Mục 3)** | `Sprint 18–20` ✅ | Push Zero-Payload (VAPID RFC 8291 + UnifiedPush/`ntfy` + Streak Dedup + *"Needs You"* Priority + Adaptive 5m Sleep ✅), Full PWA cho iOS/Web qua Tailscale Serve HTTPS ✅, **Git Worktree Isolation Pro** (`.worktreeinclude`, stash `carryChanges` có rollback, ownership handover), Voice Streaming & Local Whisper (`79/79` Rust + `83/83` Android tests). | `EC-76..EC-79` |
| **`v2.3.0`** *(Đã xong)* | **Giai đoạn 10 (Mục 4)** | `Sprint 21–23` ✅ | **Engine Intelligence & Mobile UX Pro:** 3-CLI Driver Hardening, Warm Pool + `corpse-adopt` + Idle Auto-Compact + `BurnForecast`, Real 3-CLI Quota + Near-Limit Triage + Warm/Cold Cost Insights, **In-App MCP Server (`127.0.0.1:0`: `wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`)**, `StatusMachine` + `PromptMirror`, **Side Chats (Asides `Simple`)**, Steer Float/Queue/Unsend, Sticky Prompt + ActionFolds, Cross-Engine Turn Fork, **Time Machine JSONL Byte-Offset + Two-Tier Rewind (FR-34 Provenance Gate)**, Guided Code Review Walk-Through (`FindingsBar` + `Branch-Safety Guard`), Scratch `GIT_INDEX_FILE` Partial Hunk Commit & Push Diagnosis (`93/93` Rust + `93/93` Android tests across 20 suites). | `EC-80..EC-91` |
| **`v2.4.0`** *(Đã xong)* | **Giai đoạn 11 (Mục 5)** | `Sprint 24–25` ✅ | **Automation, Smart Terminal & Multi-Session Orchestration:** Smart Run Launcher (Task/Service, URL `localhost:<port>`, `1.2s` Stdin Quick-Reply, AI Failure Diagnosis memoized), **PowerShell OSC 133 Shell Integration** (Windows ConPTY ẩn + `133;A/B/C/D;<exit>;gravity`) + Credit-Based Backpressure (`200KB/20KB`) + `$terminal` chip/MCP (`typing-guard`), **Scheduled Tasks & `/loop`** (Sleep/Wake Catch-up, `EngineHolds`, Unattended 45m Latch, Bypass Safety), Cross-Session Messaging (`#session`), Depth-1 Nested Sessions (`PeerLoopGuard` + `ask-gate`), 3-CLI Anchor-Verified Full-Text Search & Local Loopback Provider Proxy DPAPI (`103/103` Rust + `97/97` Android tests across 22 suites). | `EC-92..EC-98` |
| **`v2.5.0`** *(Đã xong)* | **Giai đoạn 12 (Mục 6)** | `Sprint 26–29` ✅ | **Ổn định Thực chiến, Chuẩn hóa Vận hành & Tái thiết kế UI/UX Đỉnh cao:** Focus Mode chống Sleep/Modern Standby S0ix (`PowerCreateRequest` + `Black Screen Overlay` tùy chọn, bỏ `SC_MONITORPOWER`), Host PC **100% Portable ZIP** trên GitHub Releases (`GravityRemote.exe` + `data/host_status.json` + In-Place ZIP Self-Update), **PC-Authoritative Canonical History & 2-Way Sync** (xóa cache đĩa Android, đọc đủ 3 CLI + phân trang cursor + nối chat cũ & live-tail `< 1s`), **Thuần QR v2 + PWA Magic-Link**, kèm **Sprint 29**: Vá Selection Options dup + Tối giản Mobile UI (Gemini · ChatGPT · Claude Mobile) & nâng cấp PC Setup lên **Native Rust GPUI**. | `EC-99..EC-124` |
| **`v3.0.0`** *(Đang làm Sprint 30)* | **Giai đoạn 13 (Mục 7)** | `Sprint 30–33` | **Xoay trục Chiến lược: Cross-Vendor AI Workstation Cockpit** — Trung lập hóa default provider (`effective_default_provider`), bảng so sánh vs Google Antigravity Mobile, đưa Workstation Ops lên mặt tiền, **Quota-Aware Smart Failover + Custom ACP/BYOK**, **Worktree Arena**, **Mobile File Explorer & Remote MCP Studio**. | `EC-125..EC-136` |

---

## 1. Giai đoạn 7 — Kiến trúc Đa CLI Provider: Antigravity (`agy`) + Claude Code (`claude`) + OpenAI Codex (`codex`) (`v2.0.0` · Sprint 13–15)

> **Mục tiêu:** Cho phép **1 PC duy nhất** gắn song song và điều khiển đồng thời **Antigravity (`agy`)**, **Claude Code (`claude`)**, và **OpenAI Codex (`codex`)** chung **1 `GravityRemoteAgent.exe`**, 1 cổng kết nối, 1 app Android và 1 Fallback Web UI — tuân thủ tuyệt đối tương thích ngược, chuẩn Zero-Lag/Gaming Mode (`ProcessJobObject` + `SW_HIDE`), và mô hình **Sub-Account 2 tầng (`PC -> CLI`)**.

### 1.1. Kiến trúc Tổng thể Đa Provider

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
2. **Tương thích ngược 100%:** Mọi trường `provider` đều có `#[serde(default = "default_provider")]` = `"antigravity"`. Mobile cũ kết nối PC v2.0 hoặc Mobile v2.0 kết nối PC v1.5 đều hoạt động không lỗi parse (`ignoreUnknownKeys = true`).
3. **Zero-Lag & Gaming Mode kế thừa 100%:** Mọi tiến trình con (`agy.exe`, `claude.exe`/`claude.cmd`, `codex.exe`/`codex.cmd`, `node.exe`, MCP, hooks) chạy với `HIDDEN_BG_CREATION_FLAGS` + `SW_HIDE` + `ProcessJobObject` (`KILL_ON_JOB_CLOSE`), dùng chung LRU `max_live_sessions` và Gaming Mode chặn mọi probe nền.
4. **Cô lập Scope (`pcId : providerId : projectId`):** Model ID, Mode, Reasoning Effort, Slash Commands, MCP và Quota tách biệt tuyệt đối theo từng Provider.

---

### 1.2. Đặc tả Giao thức Chi tiết 3 CLI trên Windows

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
| **Kho Lịch sử (0 subprocess)** | `~/.gemini/antigravity*/` *(cắt spawn `acp.rs` bằng đọc metadata/cache trực tiếp ở Sprint 13)* | `~/.claude/projects/<encoded-cwd>/*.jsonl` (đọc `cwd` thật trong JSONL) | `~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl` (`session_meta`) |
| **Skills / Rules / MCP** | `~/.gemini/config/skills/`, `AGENTS.md` | `CLAUDE.md`, `.claude/commands/`, `.claude/skills/`, `.mcp.json`, `~/.claude.json` | `AGENTS.md`, `.agents/skills/`, `~/.codex/skills/`, `~/.codex/config.toml` |

**Mapping `AgentMode` sang 3 Provider:**
- **`default`:** `agy: default` | `claude: --permission-mode default` + `can_use_tool` | `codex: approvalPolicy="on-request", sandbox="workspace-write"`.
- **`plan`:** `agy: plan` | `claude: --permission-mode plan` | `codex: approvalPolicy="on-request", sandbox="read-only"`.
- **`accept-edits`:** `agy: accept-edits` | `claude: --permission-mode acceptEdits` | `codex: auto-approve fileChange trong cwd, hỏi commandExecution`.
- **`auto`:** `agy: --dangerously-skip-permissions` | `claude: --permission-mode bypassPermissions` | `codex: approvalPolicy="never", sandbox="workspace-write"` (chỉ cho `danger-full-access` khi user bật cờ riêng trong PC Setup).

---

### 1.3. Backend PC (`crates/core/src/providers/` & `crates/agent/`) + REST/WS Contract

1. **Module `pcSetup/crates/core/src/providers/`:**
   - `mod.rs`: `ProviderId` (`antigravity` | `claude_code` | `codex`), `ProviderCapabilities`, `min_supported_version`, `ProviderEvent` chuẩn hóa (`SessionReady`, `TextDelta`, `ThoughtDelta`, `ToolCall`, `MediaBlock`, `ResourceCard`, `PlanUpdated`, `ChoicePrompt`, `ApprovalRequired`, `ContextUsage`, `TurnComplete`, `Error`, `Exited`), trait `ProviderDriver` & `ProviderSessionHandle`.
   - `registry.rs`: Auto-Detect song song 3 CLI (đọc Registry PATH mới nhất không cần restart Windows/Agent), cache version/auth + singleflight, capability detection + Golden Fixture Contract Tests chống CLI version drift.
   - `antigravity.rs` (bọc `acp.rs` + `agy.rs`; **Gate Sprint 13:** tối ưu triệt để `list_all_acp_conversations` bằng đọc metadata kho cục bộ + singleflight/TTL cache dài, chỉ fallback spawn ACP khi người dùng bấm *Đồng bộ sâu*), `claude.rs` (xử lý `.cmd` shim qua `cmd.exe /C` ẩn cửa sổ + `ProcessJobObject`), `codex.rs` (`app-server` + fallback `exec --json`).
2. **Mở rộng `BridgeConfig`, `SessionManager` (`session_manager/`) & `watcher.rs`:**
   - `BridgeConfig`: `default_provider`, `providers: ProvidersConfig` (đồng bộ ngược với `agy_executable`), `max_live_sessions` (alias `max_live_acp_sessions`); `ManagedProjectConfig.default_provider`.
   - `SessionManager`: thay thế `session_manager/acp_loop.rs` bằng `provider_loop.rs` tổng quát cho mọi `ProviderDriver`, thêm `provider`, `provider_session_id`, `reasoning_effort`, hợp nhất `list_conversations`, và `create_handoff_session` (tóm tắt 6–8 KB + `git status`).
   - `watcher.rs`: theo dõi thêm `~/.claude/projects` và `~/.codex/sessions` (chỉ mở handle khi thư mục tồn tại, 0 subprocess, debounce 600ms, tắt khi Gaming Mode).
3. **Mở rộng API (`server/` — tương thích ngược 100%):**
   - `GET /api/health`: thêm `capabilities: [..., "multi_provider"]`, `default_provider`, `last_activity_at`, `running_sessions_count`, `providers: [...]` (`< 1ms` từ cache).
   - `GET /api/providers`, `POST /api/providers/{id}/refresh`.
   - `GET /api/models?provider=<id|all>` (thêm `models_by_provider`, `default_model_by_provider`), `GET /api/usage?provider=<id|all>` (thêm `by_provider`), `GET /api/conversations?provider=...`, `GET /api/desktop/projects` (quét hợp nhất cả 3 nguồn), `GET /api/projects/{id}/capabilities?provider=...`.
   - `POST /api/sessions` & `PATCH /api/sessions/{id}` (thêm `provider`, `reasoning_effort`), `POST /api/sessions/{id}/handoff`.
   - WS `/ws/events`: thêm `provider`, sự kiện `providers_updated` và `providers_v` trong `sync_hello`.
4. **PC Setup UI (`setup_ui/index.html` + `gui.rs`) — Auto-Detect & Guided Install/Login:**
   - Hiển thị 3 thẻ **AI CLI Engines** (Antigravity / Claude Code / OpenAI Codex) với badge trạng thái WCAG AA (*Sẵn sàng / Chưa đăng nhập / Chưa cài đặt / Đang tắt*), version, auth type, toggle Bật/Tắt, nút Kiểm tra lại & chọn `.exe`/`.cmd`.
   - **Chiến lược cài đặt thực dụng & bền vững:**
     - **Antigravity (`agy`):** giữ nguyên luồng 1-click đã kiểm chứng trong `installer.rs`.
     - **Claude Code & Codex:** cung cấp **Guided Install / Login** (kiểm tra tự động prerequisite Git/Node, hiển thị rõ lệnh chính chủ Anthropic `irm https://claude.ai/install.ps1 | iex` / OpenAI `npm install -g @openai/codex`, mở cửa sổ Terminal Windows để người dùng thấy trực tiếp tiến trình & hoàn tất OAuth login, sau đó bấm **"Xác minh & Đồng bộ"** — `ProviderRegistry` tự đọc Registry PATH mới, bật Sub-Account và đẩy `providers_updated` lên Mobile ngay lập tức).
   - **System Tray (`tray.rs`):** tooltip gọn theo engine (`Active: 2 (AGY: 1, Claude: 1)`), thêm nút mở nhanh Terminal/IDE đúng `cwd` của phiên đang chạy (**Desktop Handoff**).

---

### 1.4. Mobile Android: Mô hình Sub-Account 2 Tầng & Smart Startup Auto-Failover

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
   > *(Cập nhật từ `v2.5.0` / Giai đoạn 12: xóa bỏ hoàn toàn lưu trữ lịch sử chat cục bộ `ConversationCacheRepository` trên Android; Bước 1 chỉ nạp profile PC đã pair + con trỏ ID phiên gần nhất, khi tất cả PC đều tắt hiển thị màn hình Offline + nút Thử lại & WoL thay cho Cache Offline.)*
   - Mở rộng `WorkspaceSessionState`: `lastActiveProviderId`, `lastProjectBySubAccount`, `lastConversationByScope` (`pcId:providerId:projectId`), `lastEffortByScope`, `lastInteractionAtByPc`, `lastInteractionAtBySubAccount`, `drawerScopeAllProviders`, `autoSwitchToOnlinePcOnStart = true`.
   - **Anti-Surprise Rule:** Khi đã auto-switch sang `PC-Home`, nếu 30 giây sau `PC-Work` bật lại -> **không** giật màn hình ngược về `PC-Work`, chỉ hiện chip gợi ý *"PC-Work vừa trực tuyến · Quay lại"*.

---

### 1.5. Ma trận Kiểm chứng Đa CLI Provider, Sub-Account & Smart Startup (`EC-43..EC-63`)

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
| **EC-56** | Mixed Ver | Mobile v1.5 kết nối PC v2.0 hoặc Mobile v2.0 kết nối PC v1.5 | Parse JSON an toàn 2 chiều (`#[serde(default)]` / `ignoreUnknownKeys`), tự ẩn tính năng bên kia chưa hỗ trợ. |
| **EC-57** | Handoff | Bấm Handoff từ Antigravity sang Claude Code / Codex trên cùng Project | Tạo phiên mới kèm tóm tắt ngữ cảnh cắt ngưỡng an toàn + `git status`, giữ nguyên phiên gốc. |
| **EC-58** | Smart Startup | `PC-Work` (PC cuối) tắt nguồn; `PC-Home` (lịch sử 10 phút trước) & `PC-Lab` (2 ngày trước) đang bật -> mở app | Đợi grace `1.5s` xác nhận `PC-Work` tắt -> nhảy sang `PC-Home`, hiện Banner 5s [Quay lại / WoL], không ghi đè sớm `preferredLastPcId`. |
| **EC-59** | Slow Wi-Fi | `PC-Work` (PC cuối) phản hồi `700ms` qua Tailscale, `PC-Home` phản hồi `10ms` qua LAN | Grace window `1.5s` giữ chờ -> vào đúng `PC-Work`, không nhảy nhầm `PC-Home`. |
| **EC-60** | All Offline | Tất cả PC đều tắt / chế độ máy bay -> mở app | Giữ nguyên `(lastPc, lastProvider, lastProject, lastConv)` chế độ cache offline + nút Thử lại & WoL. *(Cập nhật từ `v2.5.0` / Giai đoạn 12: bỏ Cache Offline lịch sử tin nhắn trên đĩa Android, chỉ giữ con trỏ ID phiên + màn hình Offline + Thử lại & WoL.)* |
| **EC-61** | Late Online | Đã auto-switch sang `PC-Home`; 30s sau `PC-Work` online trở lại | Không tự giật màn hình về `PC-Work`, chỉ hiện chip gợi ý nhẹ *"PC-Work vừa trực tuyến · Quay lại"*. |
| **EC-62** | Guided Setup | Bấm Guided Install / Login cho Claude hoặc Codex trên Windows sạch -> bấm *Xác minh & Đồng bộ* | Mở terminal lệnh chính chủ, kiểm tra Git/Node, đọc Registry PATH mới không cần restart PC, tự bật Sub-Account & đẩy `providers_updated`. |
| **EC-63** | Hot-Plug | Người dùng tự cài thêm `claude`/`codex` bằng tay khi Agent đang chạy -> bấm *Kiểm tra lại* | `ProviderRegistry` quét Registry PATH mới nhất không cần khởi động lại Agent, đẩy realtime lên Mobile. |

---

### 1.6. Lộ trình Triển khai Giai đoạn 7 (`Sprint 13 – Sprint 15`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 13 (P0) ✅ ĐÃ HOÀN THÀNH — PC Provider Abstraction, Auto-Detect & Cắt Spawn ACP** | Đã tạo `crates/core/src/providers/{mod.rs, registry.rs, antigravity.rs}`, thay Registry PATH sang Win32 API native (0 PowerShell), đọc trực tiếp `conversation_summaries.db` qua `rusqlite` (< 3ms, cắt spawn 2 tiến trình `agy acp --stdio`), mở rộng `BridgeConfig`, `session_manager/`, `server/{mod,providers,ws}.rs` tương thích ngược 100%. | `pcSetup/crates/core/src/{lib.rs, config.rs, win.rs, acp.rs, providers/*}`, `pcSetup/crates/agent/src/{session_manager/*, server/*}` | `cargo clippy --workspace --all-targets -- -D warnings` (0 warnings) + `cargo test --workspace` (**38/38 đạt**); đã kiểm chứng **EC-43, EC-56, EC-63** và zero-spawn SQLite reader. |
| **Sprint 14 (P0) ✅ ĐÃ HOÀN THÀNH — Claude Code & OpenAI Codex Drivers (PC End-to-End)** | Đã hoàn thiện `providers/claude.rs` (`stream-json` hai chiều, `control_request`, `AskUserQuestion`, inline `Edit` diff, `TodoWrite` plan, base64 image, `~/.claude/projects` 0-subprocess, `CLAUDE.md`/`.claude/commands`/`.mcp.json`) và `providers/codex.rs` (`app-server` JSON-RPC 2.0 + fallback `codex exec --json`, command/fileChange approval, `localImage`, `~/.codex/sessions` 0-subprocess, `AGENTS.md`/`config.toml`), nối vòng lặp sống `session_manager/provider_loops.rs`, mở rộng `watcher.rs` & `/api/models`, `/api/usage`, `/api/projects/{id}/capabilities?provider=...`. *(Lưu ý: máy dev chưa cài sẵn binary `claude`/`codex` thật nên đã kiểm chứng bằng Golden Fixture + mock stdio E2E tests; cần smoke test thêm với binary thật khi cài trên máy đích.)* | `pcSetup/crates/core/src/providers/{claude.rs, codex.rs}`, `pcSetup/crates/agent/src/{session_manager/{mod.rs, provider_loops.rs}, server/{mod.rs, projects.rs}, watcher.rs}` | `cargo clippy --workspace --all-targets -- -D warnings` (0 warnings) + `cargo test --workspace` (**47/47 đạt**); vượt qua Golden Fixture & mock stdio E2E tests cho **EC-44..EC-50, EC-53..EC-55**. |
| **Sprint 15 (P0–P1) ✅ ĐÃ HOÀN THÀNH — PC Setup Guided CLI Dashboard, Handoff & Android Sub-Accounts + Smart Startup** | Đã hoàn thiện PC Setup UI 3 thẻ **AI CLI Engines** (Auto-Detect, toggle bật/tắt, Guided Install/Login mở Terminal chính chủ, *Xác minh & Đồng bộ*, quét project hợp nhất 3 CLI 0-subprocess), `POST /api/sessions/{id}/handoff` (`create_handoff_session` giữ phiên gốc + tóm tắt 6–8 KB + `git status`), `diagnostics.rs` (`providers`), `tray.rs` (phân rã engine + nút Desktop Handoff Terminal); Android `AiProvider` + `CliAccountKey` + bảng màu WCAG AA (`Theme.kt`), 2-tier Sub-Account switcher & filter *"Tất cả CLI"* (`HistoryDrawer.kt`), Context Ribbon + **Deterministic Smart Startup Resolver** (`SmartStartupResolver.kt`, grace `1.5s`, Soft Auto-Switch + Undo/WoL Banner + Anti-Surprise chip), `SessionControlSheet` (model theo CLI, `reasoningEffort`, nút Handoff) và Deep-Link `EXTRA_PROVIDER_ID` (`ApprovalNotifier.kt`, `MainActivity.kt`). *(Lưu ý: `web_ui/*` sẽ được nâng cấp DOM-safe + CSP đồng bộ ở Sprint 16; smoke test live binary `claude`/`codex` cần thực hiện trên máy có cài sẵn 2 CLI này.)* | `pcSetup/crates/core/src/diagnostics.rs`, `pcSetup/crates/setup/src/gui.rs`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/crates/agent/src/{tray.rs, session_manager/mod.rs, server/{mod.rs, providers.rs}}`, `mobileSetup/app/src/main/java/com/gravity/remote/{data/*, ui/*, service/ApprovalNotifier.kt, MainActivity.kt}`, `Sprint15MultiProviderSmartStartupTest.kt` | `cargo clippy --workspace --all-targets -- -D warnings` (0 warnings) + `cargo test --workspace` (**48/48 đạt**) + `gradlew testDebugUnitTest` với JDK 21 (**64/64 đạt**); đã kiểm chứng **EC-51, EC-52, EC-56..EC-63**. |

---

## 2. Giai đoạn 8 — Security Hardening & Standalone Remote 4G/5G Zero-Trust: Embedded Iroh + LAN Direct Priority (`v2.1.0` · Sprint 16–17b)

> **Quyết định Kiến trúc Đã Chốt (Loại bỏ trùng lặp Tunnel):**
> - **Android ↔ PC (Kênh chính Standalone Zero-Config):** **Ưu tiên LAN trực tiếp (`< 2ms`)** bất cứ khi nào cùng Wi-Fi (tắt được qua `allow_lan = false`) → tự chuyển sang **Embedded Iroh P2P Direct (QUIC/UDP + Ed25519 mTLS 1.3)** → tự dự phòng qua **Default Iroh Blind Relay (HTTPS/443)** khi 4G/5G CGNAT chặn UDP. Cài `.exe` + `.apk` là dùng ngay 100% qua 4G/5G không cần Tailscale/VPN ngoài, không mở port WAN. Có ô **Custom Relay URL** trong Settings để tự host `iroh-relay` sau này nếu muốn.
> - **Tương thích ngược & Mở rộng iOS/Web PWA:** Giữ nguyên trường `tailscaleUrl` đang hoạt động và dùng **Tailscale Serve HTTPS** ở Mục 3 cho iOS/Web PWA. **Không** triển khai trùng lặp `Self-Hosted X25519 Relay` hay `Cloudflare Tunnel` ở giai đoạn lõi.

### 2.1. Bảy Bất biến Bảo mật Bắt buộc (Non-Negotiable Security Invariants)

Vì PC Agent điều khiển trực tiếp AI CLI, chạy terminal task và thao tác Git trên Windows (mức rủi ro tương đương **RCE**), thiết kế tuân thủ tuyệt đối 7 bất biến sau:

1. **Zero Public Attack Surface:** PC **không bao giờ mở port WAN**, không Port Forwarding, không UPnP.
2. **Don't Roll Your Own Crypto:** Toàn bộ mã hóa đường truyền dùng chuẩn **TLS 1.3 Mutual Authentication trên QUIC** của crate `iroh` (`quinn` + `rustls`), định danh thiết bị bằng **Ed25519**.
3. **Zero-Knowledge (Blind) Relay:** Iroh Relay chỉ hỗ trợ bắt tay NAT hole-punching và chuyển tiếp QUIC/TLS 1.3 ciphertext. Ngay cả khi Relay bị xâm nhập hoàn toàn, kẻ tấn công không thể giải mã prompt/code/token và không thể giả mạo thiết bị.
4. **Default-Deny Handshake:** PC duy trì `allowlist` gồm các `mobile_node_id` (Ed25519 Public Key) đã duyệt. Kết nối từ Public Key lạ bị ngắt ngay tại tầng QUIC handshake (`403`), không bao giờ chạm tới Axum HTTP router.
5. **Ephemeral Out-of-Band Pairing + Hardening:** Bỏ phụ thuộc PIN 6 số tĩnh cho remote (`config.rs` giữ PIN chỉ như tùy chọn legacy trên LAN nội bộ). Cổng ghép đôi mặc định **ĐÓNG**, chỉ mở **120 giây** khi bấm nút trên PC, yêu cầu QR chứa **OTPT 256-bit** (`OsRng`) + so sánh **constant-time (`subtle`)** + đối chiếu mã **SAS 6 ký tự** + bấm **Chấp nhận** vật lý trên PC. *(Cập nhật từ `v2.5.0` / Giai đoạn 12: xóa bỏ hoàn toàn cả PIN 6 số legacy trên LAN và `POST /api/pair`; 100% Android dùng QR `gravity://pair/v2` và Web PWA dùng 1-time QR Magic-Link `#pair=`.)*
6. **Fail-Closed Secret Storage:** Khóa riêng PC + allowlist bọc bằng **Windows DPAPI** (`CryptProtectData`, `CurrentUser`); Android dùng **Android Keystore (StrongBox / AES-256-GCM)** đã vá fail-closed từ `v1.5.0` + `allowBackup="false"` kèm `dataExtractionRules`.
7. **Defense-in-Depth ở Tầng Ứng dụng:** Cấm `?token=` dài hạn qua remote (thay bằng `POST /api/auth/ws-ticket` 30s 1-use & First-Frame Auth), Dual Rate Limit + Global Circuit Breaker, redacted `/api/health` khi chưa xác thực trên remote, Scoped Tokens + Refresh Rotation, **Step-Up Biometric Auth + Server-Side Danger Clamp** (phân loại **14 nhóm rủi ro `DangerKind`**: `deletes-files`, `rewrites-history`, `runs-as-root`, `egress`, `writes-outside-project`, ...; PC Agent **tự ép về `allow-once`** bất kể client gửi `allow-always`, hạ grant `Edit`/`Write` từ session xuống turn, khóa Bash grant theo `commandPrefix`, và chặn fail-closed mọi `.mcp.json` project server chưa được user phê duyệt), **loại bỏ toàn bộ `.innerHTML` trong `web_ui/app.js` + Strict CSP**, HTTP Security Headers / Host+Origin check, **Privacy-Safe Error Scrubber (`error_scrub.rs`)** lọc sạch đường dẫn/username/token (`sk-`, `gh*_`, `AKIA*`, JWT `eyJ...`, `Bearer`) khỏi mọi gói log chẩn đoán, **Ed25519 Signature Verification** cho Host Self-Update kèm **`renameRetrying` (5×200ms chống Windows Defender lock)**, Kill-Switch (`Pause Remote` / `Revoke All`), và nhật ký kiểm toán append-only `audit.jsonl` (tự xoay vòng 10 MB).

---

### 2.2. Mô hình Đe dọa (STRIDE Threat Model: T1 – T8)

| # | Kịch bản tấn công (Threat Vector) | Tác động nếu không chặn | Biện pháp triệt tiêu bắt buộc |
| :-: | :--- | :--- | :--- |
| **T1** | **Botnet quét IP / brute-force cổng `:8765`** | Chiếm quyền PC nếu lộ/dò PIN | PC chỉ nối outbound tới Iroh; không có cổng WAN. LAN listener giới hạn Private Network và tắt được qua `allow_lan = false`. |
| **T2** | **Relay Server bị hacker chiếm quyền hoàn toàn** | Đọc trộm code/prompt, chèn lệnh | Relay chỉ thấy QUIC/TLS 1.3 ciphertext (E2EE). Không giữ private key của PC hay Android -> không giải mã, không MITM, không spoof. |
| **T3** | **MITM trên Wi-Fi công cộng / 4G giả mạo** | Đánh cắp token, nghe lén phiên | Android ghim cứng `pc_node_id` (Ed25519 Public Key) nhận từ QR -> TLS 1.3 xác minh chữ ký PC, rớt ngay nếu sai khóa. |
| **T4** | **Kẻ lạ biết `pc_node_id` cố tình ghép đôi / brute-force** | Tự thêm thiết bị trái phép | ALPN `gravity-remote/pair/1` **đóng mặc định**. Mở 120s cần `256-bit secret`, constant-time compare, tối đa 3 lần sai hủy window + Global Circuit Breaker + bắt buộc bấm **Accept** trên PC. |
| **T5** | **Mất điện thoại / người lạ cầm máy đang mở** | Chạy lệnh độc hại / đẩy code Git | Bắt buộc Biometric Lock trên Remote + **Step-Up Biometric** cho lệnh nguy hiểm + Windows Toast báo kết nối mới + **1-click Kill-Switch (`Pause Remote` / `Revoke All`)** trên Tray. |
| **T6** | **App độc hại khác trên cùng Android gọi ké Local Proxy** | Lợi dụng tunnel đang mở gửi lệnh | Local proxy `127.0.0.1:<ephemeral>` của `mobile-bridge` bắt buộc header `X-Gravity-Local-Secret` (256-bit RAM-only mỗi lần mở app) trên **cả `GravityApiClient`, `WsSessionClient`, và Coil 3 `GravityMediaLoader`**; thiếu/sai đóng TCP (`RST`) tức thì. |
| **T7** | **Malware cấp user / backup đọc trộm khóa cục bộ** | Đánh cắp khóa PC hoặc token | PC lưu `pc_identity.dpapi` & allowlist qua **Windows DPAPI**; Android fail-closed Keystore + `allowBackup="false"` + `dataExtractionRules`; thay `?token=` bằng `ws-ticket` 30s. |
| **T8** | **Quá tải / gián đoạn Iroh public relay** | Không nối được khi bị CGNAT | P2P UDP vẫn chạy trực tiếp không qua relay; cho phép nhập **Custom Relay URL** (`iroh-relay` tự host trên VPS $5/tháng) trong Settings. |

---

### 2.3. Kiến trúc Tổng thể, Giao thức `gravity://pair/v2` & Chuyển mạch Thông minh

```mermaid
flowchart LR
    subgraph Android["Android Client (mobileSetup - Kotlin + UniFFI)"]
        UI["Compose UI + Stores"]
        HTTP["OkHttp (GravityApiClient / WsSessionClient / Coil GravityMediaLoader)<br/>+ Interceptor: X-Gravity-Local-Secret"]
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
        Axum["Axum Router (server/)<br/>Security Middleware + REST + WS + Multi-CLI"]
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

### 2.4. Cấu trúc Module, Rủi ro Thực tế & CI/CD Native Build

- **PC (`pcSetup/`):**
  - `crates/core/src/dpapi.rs` *(mới)*: Wrapper Windows DPAPI (`windows-sys` feature `Win32_Security_Cryptography`).
  - `crates/core/src/config.rs`: Bổ sung `RemoteConfig { enabled, allow_lan, relay_mode: "default"|"custom"|"disabled", custom_relay_url, notify_on_remote_connect, remote_paused }`.
  - `crates/agent/src/remote_tunnel.rs` *(mới)*: Quản lý `iroh::Endpoint`, `ActivePairing` (120s RAM-only), strict allowlist, in-process bridge vào Axum `Router` (`hyper_util` + `tower::Service`, gắn `PeerTransportContext { is_remote_mtls, peer_node_id }`), Windows Toast báo kết nối remote (rate-limit 5 phút/thiết bị).
  - `crates/agent/src/{auth.rs, server/*, tray.rs}`: OTPT 256-bit, `subtle` constant-time, Dual Rate-Limit + Global Circuit Breaker, Scoped Tokens + Refresh Rotation, `POST /api/auth/ws-ticket` (30s 1-use), redacted `/api/health` khi chưa auth trên remote, `audit.jsonl`, `mobile_node_id` trong `StoredToken`, Revoke cắt QUIC `< 1s`, Kill-Switch (`Pause Remote` / `Revoke All`).
- **Android (`pcSetup/crates/mobile-bridge` + `mobileSetup/`):**
  - `pcSetup/crates/mobile-bridge` *(crate Rust mới, UniFFI)*: Biên dịch ra `libgravity_tunnel.so` (`arm64-v8a`, `armeabi-v7a`, `x86_64`) qua `cargo-ndk` + `uniffi-bindgen` (bổ sung ProGuard keep rules cho JNA/UniFFI).
  - API tối giản: `start(seed32, customRelayUrl?)`, `stop()`, `pairWithPc(...)`, `openLocalProxyForPc(...) -> { port, localSecretHex }`, `closeLocalProxy(...)`, `getPeerStatus(...)`, `notifyNetworkChanged()`.
  - **OkHttp Interceptor dùng chung** chèn `X-Gravity-Local-Secret` khi gọi `127.0.0.1:<proxy_port>` cho **cả `GravityApiClient`, `WsSessionClient`, và Coil 3 `GravityMediaLoader`** (tránh ảnh/media bị local proxy `RST` khi chạy qua Iroh); `mobile-bridge` xác minh constant-time rồi tước header trước khi đẩy qua QUIC.
  - **Tối ưu dung lượng APK & tốc độ dev:** Tích hợp `iroh` native sẽ tăng APK ~8–15 MB theo ABI -> dùng ABI split (`arm64-v8a` ưu tiên cho release) và thêm cờ `-SkipNativeBuild` vào `mobileSetup/build_apk.ps1` để dev UI Kotlin không phải rebuild Rust mỗi lần.

---

### 2.5. Ma trận Kiểm chứng Bảo mật & Standalone Remote 4G/5G (`EC-64..EC-75`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-64** | Access Control | Thiết bị lạ biết `pc_node_id` thử kết nối ALPN `gravity-remote/tunnel/1` | Ngắt ngay tại QUIC handshake (`403`), **0 request** chạm Axum router. |
| **EC-65** | Pairing Gate | Gửi `PairHello` khi chưa mở Pairing Window, sau 120s, dùng lại QR đã pair, hoặc brute-force | Từ chối 100%; 3 lần sai hủy window ngay; Global Circuit Breaker khóa 15 phút + cảnh báo đỏ trên Tray. |
| **EC-66** | Local Proxy | Chạy `adb shell curl http://127.0.0.1:<proxy_port>/api/health` từ ngoài app (thiếu `X-Gravity-Local-Secret`) | `mobile-bridge` đóng TCP tức thì (`RST`), 0 byte forward sang PC; ảnh tải qua Coil 3 `GravityMediaLoader` trong app vẫn hiển thị bình thường. |
| **EC-67** | E2EE Integrity | Bắt gói tin (Wireshark/tcpdump) giữa Android 4G/5G và Iroh Relay | 100% QUIC/TLS 1.3 ciphertext; không lộ HTTP header, token, tên file hay prompt. |
| **EC-68** | Instant Revoke | Đang stream chat 4G -> bấm **Revoke** hoặc **Pause Remote** trên PC Tray | QUIC & WebSocket cắt trong `< 1s`; mọi reconnect đều bị từ chối. |
| **EC-69** | DPAPI Storage | Đọc `%LOCALAPPDATA%\GravityRemote\pc_identity.dpapi` *(từ `v2.5.0` Portable chuyển sang `<portable_dir>\data\pc_identity.dpapi`)* từ tài khoản khác / text editor | Không đọc được khóa riêng dạng rõ; chỉ giải mã trong đúng phiên Windows User tạo ra. |
| **EC-70** | Seamless Roaming | Đang stream AI trên Wi-Fi (LAN) -> tắt Wi-Fi sang 4G/5G -> bật lại Wi-Fi | Chuyển mạch `LAN -> Iroh (Relay/P2P) -> LAN` mượt, `sync_hello` + `last_event_id` không mất/lặp tin, không flapping nhờ hysteresis 10s. |
| **EC-71** | Strict LAN-Off | Bật `allow_lan = false` trong PC Settings | PC không mở cổng `:8765` trên card mạng LAN; chỉ hoạt động qua Iroh E2EE mTLS. |
| **EC-72** | Zero Info Leak | Request từ remote chưa xác thực gọi `GET /api/health` hoặc truyền `?token=...` trên URL WS | `/api/health` chỉ trả `{"status":"ok"}` (0 lộ hostname/MAC/providers); WS từ chối `?token=` dài hạn, yêu cầu `ws-ticket` / First-Frame Auth. |
| **EC-73** | Step-Up & Clamp | Bật chế độ `auto`, duyệt lệnh thuộc 14 `DangerKind` (`rm -rf`, `del /s`, `git push --force`, ghi ngoài workspace), hoặc mở project chứa `.mcp.json` lạ | Android bắt buộc `BiometricPrompt`; PC Agent **server-side clamp** ép về `allow-once` (từ chối nâng lên `allow-always`), khóa `.mcp.json` chưa duyệt (fail-closed); hủy sinh trắc học -> không gửi request. |
| **EC-74** | Header Spoofing | Thiết bị trên LAN gửi giả mạo `X-Forwarded-For` / `CF-Connecting-IP` để vượt rate limit | Cổng LAN `:8765` bỏ qua hoàn toàn mọi header proxy; xác thực Host/Origin chống CSWSH. |
| **EC-75** | Gaming + Iroh | Chơi game DirectX Fullscreen khi Iroh Tunnel đang hoạt động | **0 cửa sổ console**, 0 tiến trình ngoài phụ thuộc (`iroh` nhúng in-process trong `GravityRemoteAgent.exe`), FPS ổn định tuyệt đối. |

---

### 2.6. Lộ trình Triển khai Giai đoạn 8 (`Sprint 16 – Sprint 17b`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 16 (P0) ✅ ĐÃ HOÀN THÀNH — Security Hardening Nền tảng (PC + Android + DOM-Safe `web_ui`)** | Đã tạo `crates/core/src/{dpapi.rs, error_scrub.rs}` (Windows DPAPI `CryptProtectData`/`CryptUnprotectData` + `pc_identity.dpapi` + `tokens.dpapi`, privacy-safe scrubber cho log & báo cáo chẩn đoán) & `atomic_write_bytes` + `rename_retrying` (5×200ms chống AV lock); nâng cấp `updater.rs` & `release.yml` xác minh **chữ ký Ed25519** song song SHA-256; nâng cấp `auth.rs`, `audit.rs`, `danger.rs`, `server/{mod,security,ws,projects,tasks}.rs`, `session_manager/*` & `tray.rs` (Pairing Window 120s + OTPT 256-bit `subtle` constant-time + SAS 6 ký tự + physical Accept loopback-only, Dual Rate-Limit + Global Circuit Breaker 15p, Scoped Tokens + Refresh Rotation, `POST /api/auth/ws-ticket` 30s 1-use & chặn `?token=` trên `/ws/*`, redacted `/api/health` cho remote chưa auth, Host/Origin anti-CSWSH + bỏ qua `X-Forwarded-For`/`CF-Connecting-IP` + Strict CSP, **Server-Side Danger Clamp 14 `DangerKind` + `Edit`/`Write` session->turn downgrade + `commandPrefix` + `.mcp.json` fail-closed approval**, `audit.jsonl` xoay vòng 10 MB, Kill-Switch `Pause Remote`/`Revoke All` trên Tray & Setup); **viết lại 100% `web_ui/app.js` DOM-safe không còn `.innerHTML`/`insertAdjacentHTML`**; Android cập nhật `QrPayloadParser.kt` (`gravity://pair/v2` + HMAC/SAS), `GravityApiClient.kt` (`ws-ticket`, `mcp/approve`), `WsModels.kt` & **Step-Up Biometric Auth** (`BiometricLockHelper.kt`, `ApprovalBannerCard.kt`, `SessionControlSheet.kt`, `DiffScreen.kt`). | `pcSetup/crates/core/src/{dpapi.rs, error_scrub.rs, updater.rs, config.rs, win.rs, network.rs}`, `pcSetup/crates/agent/src/{auth.rs, audit.rs, danger.rs, server/*, session_manager/*, tray.rs, self_tests.rs}`, `pcSetup/crates/setup/src/gui.rs`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/assets/web_ui/app.js`, `.github/workflows/release.yml`, `mobileSetup/.../{QrPayloadParser.kt, BiometricLockHelper.kt, WsModels.kt, ApiModels.kt, GravityApiClient.kt, ApprovalBannerCard.kt, SessionControlSheet.kt, DiffScreen.kt, Sprint16SecurityHardeningTest.kt}` | `cargo clippy --workspace --all-targets -- -D warnings` (0 warnings) + `cargo test --workspace --locked` (**64/64 đạt**) + `gradlew testDebugUnitTest` trên JDK 21 (**71/71 đạt**); đã kiểm chứng **EC-65, EC-69, EC-72..EC-74**, XSS/DOM-safe `web_ui`, Ed25519 verify & server-side danger clamp. |
| **Sprint 17a (P0) ✅ ĐÃ HOÀN THÀNH — Embedded Iroh PC `remote_tunnel.rs`, `mobile-bridge` Local Proxy & CI Native Toolchain** | Đã xây dựng `crates/agent/src/remote_tunnel.rs` (Iroh 1.6.0 in-process ALPN `gravity-remote/pair/1` & `gravity-remote/tunnel/1`, default-deny QUIC handshake qua `EndpointHooks::after_handshake`, `http1().half_close(true)` + `AutoHttpBuilder` in-process Axum bridge gắn `PeerTransportContext`, `build_relay_mode` Default/Custom/Disabled, Windows Toast rate-limit 5p/thiết bị, thu hồi kết nối QUIC `< 1s` khi revoke / Pause Remote / Revoke All, và giữ `allow_lan = false` loopback-only + bỏ qua mDNS), thêm helper `pc_identity_seed_bytes` / `is_endpoint_id_allowed` trong `auth.rs`; dựng crate `pcSetup/crates/mobile-bridge` (UniFFI 0.33 `GravityTunnelBridge` + `uniffi_bindgen` + Authenticated Local Proxy `127.0.0.1:0` bắt buộc header `X-Gravity-Local-Secret` kiểm tra constant-time `subtle` & `RST` ngay nếu sai/thiếu); bổ sung `NativeTunnelBridge.kt` + `Sprint17aNativeBridgeTest.kt`, ProGuard keep rules JNA/UniFFI, `-SkipNativeBuild` & `-AbiSplits` trong `build_apk.ps1`, và cấu hình `cargo-ndk` + `uniffi-bindgen` trong `android-ci.yml`, `release.yml`, `pc-ci.yml`. *Lưu ý môi trường:* host Windows chưa cài `cargo-ndk` nên cross-build `.so` Android được chạy trên GitHub Actions CI (`build_apk.ps1` mặc định fallback `-SkipNativeBuild` tại local). | `pcSetup/crates/agent/src/remote_tunnel.rs`, `pcSetup/crates/agent/src/{auth.rs, tray.rs, server/mod.rs, server/security.rs}`, `pcSetup/crates/mobile-bridge/{Cargo.toml, src/lib.rs, src/bin/uniffi_bindgen.rs}`, `mobileSetup/app/{build.gradle.kts, proguard-rules.pro}`, `mobileSetup/build_apk.ps1`, `mobileSetup/.../{NativeTunnelBridge.kt, Sprint17aNativeBridgeTest.kt}`, `.github/workflows/{android-ci.yml, release.yml, pc-ci.yml}` | `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings) + `cargo test --workspace --locked` (**68/68 đạt**: core 39/39, agent 26/26, mobile-bridge 2/2, setup 1/1) + `gradlew testDebugUnitTest assembleDebug` trên JDK 21 (**73/73 đạt** trên 14 suite, Debug APK build xanh); đã kiểm chứng **EC-64, EC-65 (ALPN Pair path gate), EC-66 (Local Proxy auth/RST), EC-68 (revoke QUIC `< 1s`), EC-71, EC-75**; CI cross-build `libgravity_tunnel.so` xác minh trên GitHub Actions. |
| **Sprint 17b (P0–P1) ✅ ĐÃ HOÀN THÀNH — Android `mobile-bridge` Integration, Local Proxy & Smart Failover UI** | Đã nối `mobile-bridge` Authenticated Local Proxy (`X-Gravity-Local-Secret`) vào **OkHttp Interceptor dùng chung** (`GravityApiClient`, `WsSessionClient`, và **Coil 3 `GravityMediaLoader`**); triển khai `TransportFailoverPolicy.kt` + `NetworkMonitor` failover `LAN -> P2P -> Relay` (hysteresis 10s), luồng QR `gravity://pair/v2` + SAS 6 ký tự trên Android, và badge kết nối trên `PcFleetScreen`/`WorkspaceScreen`/`SetupScreen`. | `mobileSetup/.../{TransportFailoverPolicy.kt, GravityApiClient.kt, MultiPcCoordinator.kt, DomainModels.kt, PcFleetScreen.kt, WorkspaceScreen.kt, SetupScreen.kt, RichChatComponents.kt, Sprint17bTunnelFailoverTest.kt}` | Kiểm chứng unit tests (`Sprint17bTunnelFailoverTest.kt`) & kiểm thử **EC-66, EC-67, EC-70** (ảnh inline + WS stream + failover mượt không mất/lặp tin). |

---

## 3. Giai đoạn 9 — Hệ sinh thái Hoàn thiện: Zero-Payload Push, Full PWA cho iOS/Web, Git Worktree & Voice Nâng cao (`v2.2.0` · Sprint 18–20)

> **Mục tiêu:** Hấp thụ nốt các thế mạnh hàng đầu của ứng dụng chính chủ Google / Anthropic / OpenAI mà không làm phình kiến trúc lõi: (1) Push Notification không tốn pin nền chuẩn Zero-Leak, (2) Full PWA mượt cho iPhone/iPad/Web chạy qua **Tailscale Serve HTTPS**, (3) Git Worktree Isolation chạy song song nhiều AI agent không đè file nhau, và (4) nâng cấp nút Voice sẵn có lên streaming + đa nền tảng.

### 3.1. Trụ cột A — Push Notification Zero-Payload & Adaptive Battery (`push_service.rs`)
- **Nguyên tắc Zero-Leak:** Tuyệt đối **0 byte** prompt, mã nguồn, tên file hay lệnh shell gửi qua server push bên thứ 3. Chỉ đẩy Wakeup Envelope tối giản:
  `{ "v": 1, "kind": "approval_required | turn_complete | session_error | quota_near_limit | schedule_attention", "pc_fp": "<12-hex>", "session_id": "<uuid>", "provider": "...", "ts": ... }`
- **Failure-Streak Dedup & *"Needs You"* Priority Sorting:** Giảm ồn thông báo bằng cách chỉ đẩy 1 lần cho mỗi chuỗi lỗi liên tiếp cùng nguyên nhân (tự reset khi chạy thành công) và chặn push trùng chu kỳ quota (`resetsAt` ±10p). Trên Android Drawer/Quick Switcher/Notification, luôn đưa các phiên `awaiting_permission` / `awaiting_input` lên đầu danh sách kèm nhãn thời gian chờ (*"Cần bạn duyệt · 2p"*).
- Khi nhận Push (kể cả lúc Android Doze / MIUI ngủ sâu hoặc iPhone khóa màn hình), thiết bị thức dậy `< 1s`, gọi thẳng về PC qua kênh mã hóa (Iroh / LAN / Tailscale) để kéo chi tiết thật và hiển thị thông báo kèm nút duyệt nhanh.
- **2 Kênh Push ưu tiên (0 server phải tự vận hành):**
  1. **Web Push API chuẩn RFC 8291 (VAPID + E2EE P-256 tích hợp sẵn trên PC):** Tự sinh khóa VAPID tại `%LOCALAPPDATA%\GravityRemote\vapid.json` *(từ `v2.5.0` Portable chuyển sang `<portable_dir>\data\vapid.json`)*; gắn `PushSubscription` theo `token_id` (thu hồi thiết bị = xóa subscription); hoạt động native trên iOS 16.4+ Safari PWA & Chrome.
  2. **UnifiedPush / `ntfy` (Privacy-First cho Android):** Hỗ trợ distributor UnifiedPush hoặc topic ngẫu nhiên 256-bit có auth token cho máy MIUI/HyperOS hoặc không có Google Play Services *(cung cấp màn hình hướng dẫn cài `ntfy` 1 bước; nếu người dùng không cài distributor, ứng dụng giữ nguyên chế độ WS nền `AgentMonitorService` hiện tại mà không giảm trải nghiệm)*.
- **Adaptive Power Mode (`AgentMonitorService.kt`):** Khi đã bật Push Channel và không có phiên nào đang `running`, sau 5 phút tắt màn hình tự đóng WS nền (tiêu thụ pin nền ~0%).

### 3.2. Trụ cột B — Full Commercial-Grade PWA cho iOS / iPad / Web + Tailscale Serve HTTPS
- **Hạ tầng kết nối HTTPS cho iOS/Web:** Tích hợp nút 1 chạm trong PC Setup dò `tailscale.exe` và bật `tailscale serve --bg https / http://127.0.0.1:8765` (cấp HTTPS hợp lệ `https://<pc>.<tailnet>.ts.net` chỉ truy cập được trong Tailnet riêng — đủ điều kiện cho iOS PWA + Web Push + WebAuthn mà không lộ ra Internet công cộng).
- **Nâng cấp `pcSetup/assets/web_ui/` (kế thừa DOM-safe + Strict CSP đã hoàn thiện ở Sprint 16):**
  - Bổ sung `/manifest.json`, `/sw.js` (offline shell `< 200ms`, xử lý `push` & `notificationclick` deep-link), bộ icon + iOS safe-area (`viewport-fit=cover`, `env(safe-area-inset-*)`).
  - Đồng bộ đủ tính năng: Multi-Provider Switcher & Handoff, Nested Lists / GFM Table / KaTeX nhẹ / Mermaid / Lightbox / `file:///` Code Viewer, Diff + Git Actions, Quota đa Provider, Remote Task Terminal ANSI, và khóa **WebAuthn (Face ID / Touch ID)** (đăng ký credential per-device trên origin HTTPS Tailnet).

### 3.3. Trụ cột C — Git Worktree Isolation & Nâng cấp Voice-to-Prompt
1. **Git Worktree Isolation Pro (`git_service.rs`, `session_manager/`, `server/`):**
   - `POST /api/sessions` hỗ trợ `use_worktree: true` -> tạo thư mục cô lập tại `%LOCALAPPDATA%\GravityRemote\worktrees\<project_id>\<session_id>` *(từ `v2.5.0` Portable chuyển sang `<portable_dir>\data\worktrees\<project_id>\<session_id>`)* (kiểm tra dung lượng trống >= 500 MB) với nhánh `gr/<provider>/<short_id>` (`git worktree add`, chạy ẩn `HIDDEN_BG_CREATION_FLAGS`).
   - **`.worktreeinclude` Seeding:** Tự đọc tệp `.worktreeinclude` (hỗ trợ đầy đủ cú pháp `.gitignore`, `!` negation, `**`) đối chiếu `git ls-files --others --ignored --exclude-standard` để tự động sao chép các tệp cấu hình cục bộ bị ignore (như `.env.local`, chứng chỉ dev) vào worktree mới tạo.
   - **1-Tap *"Chuyển sang Worktree mới"* (`carryChanges`):** Nếu người dùng đã có tệp sửa dở / untracked trên nhánh chính, đóng gói tạm bằng stash gắn UUID (`git stash push --include-untracked -m gravity-move-<uuid>`), `apply --index` sang worktree mới, **tự rollback (`giveBack`)** nếu apply lỗi, chỉ drop stash khi thành công 100%.
   - **An toàn Vòng đời & Ownership Handover:** `GET /api/sessions/{id}/worktree/facts` trả chính xác `uncommittedFiles`, `untrackedFiles`, `branchOnlyCommits` và số phiên đang sống trước khi xóa; nếu xóa phiên cha đang giữ worktree được phiên con mượn -> tự động bàn giao quyền sở hữu sang phiên con cũ nhất thay vì xóa mất code.
   - `GET /api/sessions/{id}/diff`, `POST /api/sessions/{id}/worktree/merge` (bắt buộc chạy `git merge-tree` dry-run kiểm tra conflict trước, xác nhận 2 bước, tuyệt đối không force-merge), `DELETE /api/sessions/{id}/worktree` (dọn sạch worktree + nhánh tạm với fallback `rm` + `git worktree prune`, cảnh báo worktree quá 7 ngày).
2. **Nâng cấp Voice-to-Prompt (mở rộng từ nút Micro `RecognizerIntent` đã có trong `WorkspaceComposer.kt`):**
   - **Android:** Nâng cấp từ popup `RecognizerIntent` sang **inline `android.speech.SpeechRecognizer`** (sóng âm trực tiếp trong `WorkspaceComposer`, streaming text song ngữ Việt–Anh vào ô nhập để kiểm tra thuật ngữ code trước khi bấm Gửi, tự lưu vào `composerDraftByScope`).
   - **Web PWA:** Dùng Web Speech API (`SpeechRecognition` / `webkitSpeechRecognition`).
   - **Tùy chọn Local Whisper trên PC (`POST /api/transcribe`, <= 5 MB):** Nhận diện chính xác thuật ngữ code tiếng Anh xen tiếng Việt 100% offline khi PC có cài `whisper.cpp` / `faster-whisper`.

---

### 3.4. Ma trận Kiểm chứng & Lộ trình Giai đoạn 9 (`EC-76..EC-79` · `Sprint 18 – Sprint 20`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-76** | Push & Battery | Android tắt màn hình 2 giờ (Doze / MIUI), PC phát Approval / Turn Complete | Server push nhận **0 byte** code/prompt; Android thức dậy `< 2s`, kéo chi tiết trực tiếp từ PC và duyệt lệnh thành công (nếu không cài UnifiedPush distributor thì WS nền vẫn hoạt động bình thường). |
| **EC-77** | iOS PWA & XSS | Mở trên iPhone Safari (Add to Home Screen) qua Tailscale Serve HTTPS; AI trả về `<script>alert(1)</script>`, `<img src=x onerror=...>`, `[x](javascript:alert(1))` | Web Push & Deep-Link chạy chuẩn trên iOS; DOM-safe renderer + Strict CSP chặn 100% XSS test vectors. |
| **EC-78** | Git Worktree | Chạy song song Antigravity + Claude Code ở chế độ Worktree trên cùng 1 repo; di chuyển file sửa dở (`carryChanges`) và repo có `.worktreeinclude` (`.env.local`) | 2 phiên sửa file độc lập không đè nhau; `.env.local` được seed tự động; `carryChanges` chuyển nguyên vẹn (và tự rollback nếu apply lỗi); `merge-tree` dry-run báo rõ conflict trước khi merge; xóa worktree hiển thị đủ `worktreeFacts` và dọn sạch thư mục & nhánh tạm. |
| **EC-79** | Voice Streaming | Đọc prompt tiếng Việt pha từ khóa code tiếng Anh qua Micro inline trên Android / PWA khi mạng chập chờn | Text stream trực tiếp vào ô nhập để soát trước khi gửi; rớt mạng vẫn giữ nguyên trong `composerDraftByScope`. |

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 18 (P0–P1) ✅ ĐÃ HOÀN THÀNH — Zero-Payload Push & Adaptive Battery** | Đã xây dựng `crates/agent/src/push_service.rs` (VAPID P-256 ES256 + RFC 8291/8188 `aes128gcm` E2EE + UnifiedPush/`ntfy` Zero-Payload Wakeup envelope 0 byte code/prompt, failure-streak dedup, 10m quota-cycle dedup, auto-prune 404/410, DPAPI `push_subscriptions.dpapi` gắn theo `token_id` + xóa tự động khi revoke), `crates/agent/src/server/push.rs` (`/api/push/{vapid-public-key,subscriptions,test}`, `pc_fingerprint` trong `/api/health`); Android `PushWakeupManager.kt` + `UnifiedPushReceiver.kt` + `AdaptivePowerPolicy.kt` (tự ngủ WS nền sau 5 phút tắt màn hình khi rảnh, thức dậy kéo chi tiết qua LAN/Iroh) + `NeedsYouPriority` trên `HistoryDrawer.kt` + thẻ cài đặt **Zero-Payload Push & Tiết kiệm pin** trên `SetupScreen.kt` (tạo topic `ntfy` 256-bit, mã hóa `pushAuthToken` qua `CryptoTokenVault`). | `pcSetup/crates/core/src/{dpapi.rs, config.rs}`, `pcSetup/crates/agent/src/{push_service.rs, server/push.rs, server/mod.rs, server/security.rs, session_manager/mod.rs, tray.rs}`, `mobileSetup/.../{DomainModels.kt, AppPreferencesRepository.kt, ApiModels.kt, GravityApiClient.kt, MultiPcCoordinator.kt, AdaptivePowerPolicy.kt, PushWakeupManager.kt, UnifiedPushReceiver.kt, AgentMonitorService.kt, ApprovalNotifier.kt, HistoryDrawer.kt, SetupScreen.kt, MainActivity.kt, AndroidManifest.xml, Sprint18PushAdaptiveBatteryTest.kt}` | `cargo test --workspace --locked` (**72/72 đạt**) + `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings) + `gradlew testDebugUnitTest` trên JDK 21 (**81/81 đạt** trên 16 suite); đã kiểm chứng **EC-76** (RFC 8291 roundtrip, 0 byte code trên push payload, streak/quota dedup, 410 prune, adaptive 5m sleep & Needs You hoisting). |
| **Sprint 19 (P1) ✅ ĐÃ HOÀN THÀNH — Full Commercial-Grade PWA (iOS/Web) & Tailscale Serve** | Đã hoàn thiện `manifest.json`, `sw.js` (offline app-shell cache + Web Push `ZeroPayloadEnvelope` + `notificationclick` deep-link), 3 icon SVG (`icon-192.svg`, `icon-512.svg`, `icon-maskable.svg`), iOS safe-area & nâng cấp toàn diện `web_ui/{index.html, style.css, app.js}` **100% DOM-safe** (Multi-Provider Switcher & Handoff, Nested Lists, `<details>`, DOM Math, Pure-SVG Mermaid + toggle Diagram/Source, Lightbox, `file:///` Code Viewer highlight `#L`, Diff + Git Checkout/Stage/Suggest/Commit/Pull/Push, Multi-Provider Quota, ANSI Task Terminal qua `ws-ticket`, Web Push VAPID subscribe, và khóa Face ID/Touch ID WebAuthn); bổ sung 1-tap `tailscale serve --bg https / http://127.0.0.1:<port>` trong `network.rs` + `gui.rs` + `setup_ui/index.html`, và chặn request proxy từ Tailscale Serve (`Tailscale-User-Login` / `X-Forwarded-Proto` / Host ngoài loopback) vượt cổng loopback vật lý trong `server/security.rs` kèm Strict CSP (`worker-src 'self'`, `manifest-src 'self'`). | `pcSetup/assets/web_ui/{index.html, app.js, style.css, manifest.json, sw.js, icons/*}`, `pcSetup/crates/core/src/network.rs`, `pcSetup/crates/agent/src/server/{mod.rs, security.rs}`, `pcSetup/crates/setup/src/gui.rs`, `pcSetup/assets/setup_ui/index.html` | `node --check` (`app.js` + `sw.js` OK) + `cargo test --workspace --locked` (**74/74 đạt**) + `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings); đã kiểm chứng **EC-77** (PWA routes, Strict CSP, 0 `.innerHTML`/`eval`, Tailscale Serve loopback isolation). |
| **Sprint 20 (P1–P2) ✅ ĐÃ HOÀN THÀNH — Git Worktree Isolation Pro & Voice-to-Prompt Nâng cao** | Đã hoàn thiện vòng đời Git Worktree trong `config.rs` (`worktrees_dir()`), `git_service.rs` (kiểm tra trống đĩa >= 500 MiB qua Win32 `GetDiskFreeSpaceExW`, `.worktreeinclude` parser/glob+negation matcher & seeding từ `git ls-files --others --ignored --exclude-standard -z`, `carryChanges` đóng gói UUID stash `gravity-move-<uuid>` + `apply --index` + tự rollback `giveBack` khi lỗi & chỉ drop stash khi thành công 100%, `inspect_worktree_facts` kèm cảnh báo stale > 7 ngày, `merge_worktree` chạy `git merge-tree --write-tree --name-only` dry-run trước + 2-step confirm, `remove_worktree` + `git worktree prune`), `session_manager/mod.rs` (metadata worktree, `carry_session_to_worktree`, bàn giao quyền sở hữu `handover_worktree_owner` khi đóng/xóa phiên cha có phiên con đang mượn), `server/{worktree.rs, transcribe.rs, mod.rs}` (`POST /api/sessions` nhận `use_worktree`/`carry_changes`, `/api/sessions/{id}/{diff,worktree/facts,worktree/carry,worktree/merge,worktree}`, và `POST /api/transcribe` <= 5 MiB cho Local Whisper); đồng bộ UI trên Android (`RECORD_AUDIO`, inline `SpeechRecognizer` + sóng âm + `VoiceDraftMerger` tự lưu `composerDraftByScope`, Worktree toggles/Diff/Merge Dry-Run/Delete Facts) & PWA DOM-safe (Worktree toggles/Diff/Merge/Delete modal, `localStorage` draft, inline Web Speech API). | `pcSetup/crates/core/src/config.rs`, `pcSetup/crates/agent/src/{git_service.rs, session_manager/mod.rs, server/{mod.rs, worktree.rs, transcribe.rs}}`, `pcSetup/assets/web_ui/{index.html, style.css, app.js}`, `mobileSetup/.../{AndroidManifest.xml, ApiModels.kt, CoordinatorModels.kt, GravityApiClient.kt, MultiPcCoordinator.kt, InlineVoiceHelper.kt, WorkspaceComposer.kt, SessionControlSheet.kt, WorkspaceScreen.kt, DiffScreen.kt, Sprint20WorktreeVoiceTest.kt}` | `node --check` (`app.js` + `sw.js` OK) + `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings) + `cargo test --workspace --locked -- --test-threads=2` (**79/79 đạt**: core 40, agent 36, mobile-bridge 2, setup 1) + `gradlew.bat testDebugUnitTest --no-daemon` trên JDK 21 (**83/83 đạt** trên 17 suite); đã kiểm chứng **EC-78, EC-79** (bao gồm `git merge-tree` dry-run, `carryChanges` rollback, ownership handover, DOM-safe & `/api/transcribe` `413`/`501`). |

---

## 4. Giai đoạn 10 — Engine Intelligence, In-App MCP, Side Chats, Time Machine & Pro Git Review (`v2.3.0` · Sprint 21–23)

> **Mục tiêu:** Đưa độ ổn định 3 CLI trên Windows lên chuẩn production thực chiến, cắt triệt để chi phí cold-write Prompt Cache & hao pin Mobile, đồng nhất trải nghiệm có cấu trúc trên cả 3 hãng thông qua **In-App MCP Server**, và mang lên điện thoại bộ công cụ lập trình đắt giá nhất: **Side Chats (`Simple`)**, **Steer/Queue/Unsend**, **Cross-Engine Turn Fork**, **Time Machine + Two-Tier Rewind an toàn**, **Guided AI Code Review**, và **Partial Hunk Commit / Push Diagnosis**.

```mermaid
flowchart LR
    subgraph Mobile["Android + PWA (Mobile Ergonomics Pro)"]
        TurnUX["Sticky Prompt + ActionFolds/EditRollup<br/>SteerFloat + QueueTail + Cross-Engine Fork"]
        Side["Read-Only Side Chat (Simple Mode)<br/>& Next-Step 1-Tap Chips"]
        Review["Time Machine Scrub + Two-Tier Rewind<br/>Guided Code Review + Hunk Commit + Push Fix"]
        Quota["Near-Limit Triage (Stop Session)<br/>BurnForecast + Warm/Cold Cost Insights"]
    end

    subgraph Agent["PC Agent (Rust — Zero-Lag Engine Core)"]
        Coalesce["Delta Coalescer (16ms/50ms)<br/>+ StatusMachine + Reconnect Reconciler"]
        Warm["Warm Park Pool + corpse-adopt<br/>+ Idle Auto-Compact + HeldCards"]
        AppMcp["In-App MCP Server (127.0.0.1:0)<br/>wrap_up · update_plan · report_code_review · check_mermaid"]
        TmGit["TimelineStore (JSONL Byte-Offset + FR-34 Gate)<br/>Scratch GIT_INDEX_FILE + Push Classifier"]
    end

    subgraph CLIs["3 Hardened Drivers"]
        Agy["Antigravity (Env Scrub + 30s Stall Retry + Usage JSON)"]
        Cld["Claude Code (Boot Kill-Switches + MCP Cache Gate + Usage)"]
        Cdx["Codex (optOut 25+ + Win Archive Stop + RateLimits RPC)"]
    end

    Mobile <-->|"WS / Iroh / LAN"| Coalesce
    Coalesce <--> Warm
    Warm <--> Agy & Cld & Cdx
    AppMcp <-->|"Bearer + Host/Origin Guard"| Agy & Cld & Cdx
    TmGit <--> Coalesce
```

### 4.1. Trụ cột A — 3-CLI Driver Hardening, Warm Pool, Quota Thực & Insights (`Sprint 21`)

1. **Harden từng Driver CLI trên Windows (`providers/{antigravity,claude,codex}.rs` & `provider_loops.rs`):**
   - **Antigravity (`agy`):**
     - **Env Scrubbing:** Gỡ sạch biến môi trường chéo hãng (`CLAUDE_*`, `ANTHROPIC_*`, `OPENAI_*`, `CODEX_*`, `GEMINI_*`, `GOOGLE_*`) khỏi subprocess.
     - **30s Silent-Stall Recovery:** Nếu `session/prompt` im lặng 0 update trong `30s` -> gửi `session/cancel` (chờ tối đa `10s`) rồi **tự động gửi lại đúng 1 lần** cùng payload.
     - **False-Success `"Verification required"`:** Bắt phản hồi `end_turn` có nội dung khớp `^\W*verification required\W*$` -> phân loại lỗi `auth_verification` mà **không** flip sai trạng thái `signed-out`.
     - Giới hạn cứng khung NDJSON `32 MiB/line` chống OOM; đếm token streaming tổng hợp (`chars / 4`) khi `agy` không phát token từng turn.
   - **Claude Code (`claude`):**
     - **Boot Kill-Switches:** Tiêm `CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1`, `DISABLE_AUTOUPDATER=1`, `DISABLE_TELEMETRY=1`, `DISABLE_ERROR_REPORTING=1`, `DISABLE_GROWTHBOOK=1`, `CLAUDE_CODE_DISABLE_CRON=1` để khởi chạy nhanh, yên lặng, không chạy ngầm mạng thừa.
     - **MCP Readiness Gate:** Giữ prompt đầu phiên tối đa `30s` (poll `200ms`, ổn định 2 nhịp) cho đến khi MCP server ngoài rời trạng thái `pending` — **bảo vệ tỷ lệ hit Prompt Cache**; lưu server lỗi vào `STUCK_MCP_SERVERS` để các turn sau không phải chờ lại.
     - Trả `{ behavior: "deny", interrupt: false }` cho `AskUserQuestion` và các thẻ duyệt bị giữ (`HeldCards`) để phiên không bị crash khi người dùng trên điện thoại trả lời chậm.
   - **OpenAI Codex (`codex`):**
     - Chạy `codex app-server -c analytics.enabled=false`; khai báo **`optOutNotificationMethods`** khi `initialize` để cắt 25+ notification rác ngay từ nguồn; retry 1 lần khi cold startup exit code `1`; backoff `[250, 500, 1000]ms` cho mã `-32001` (`SERVER_OVERLOADED`); luôn truyền `excludeTurns: true` khi `thread/resume`.
     - **Auto-Trust Worktree:** Tự ghi `trust_level = "trusted"` cho cả main repo lẫn linked worktree root (`.git` `gitdir` -> `commondir`).
     - **Windows Orphan-Stop Trick:** Khi `turn/interrupt` trên Windows vẫn còn lệnh con chưa thoát, thực thi `thread/archive` -> `thread/unarchive` để ép `codex app-server` giải phóng sạch tiến trình con; tự clamp `reasoning_effort` theo `supportedReasoningEfforts` thực tế của từng model.
   - **Windows Stability & Stream Efficiency:**
     - **Event Delta Coalescing:** Gộp `text_delta`/`thought_delta` mỗi **`16ms`** và tool/terminal `output_delta` mỗi **`50ms`** ngay trên PC Agent trước khi đẩy WS (flush tức thì khi gặp structural event) -> giảm 60–80% số gói WS và tải recompose trên Android.
     - **`CrashLoop` Circuit Breaker:** Nếu 1 driver thoát bất thường **3 lần trong 60s** -> mở mạch cooldown `60s` + báo rõ nguyên nhân cho Mobile, chống vòng lặp spawn vô hạn.
   - **Shared `EngineCapabilities` Matrix:** Mở rộng `ProviderCapabilities` (`modes`, `live_mode`, `efforts`, `steer_lands`, `steer_withdrawable`, `asides`, `rewind`, `fork`, `carry_to`, `limits`, `schedules`, `idle_compact`) làm nguồn chân lý duy nhất điều khiển UI Android/PWA (không rẽ nhánh `if (provider == ...)` rải rác).

2. **Warm Process Pooling, Prompt-Cache Economics & Idle Auto-Compact:**
   - **Warm Park Pool (`session_manager/warm_pool.rs`):** Giữ các tiến trình CLI hỗ trợ steer ở trạng thái nghỉ ấm (khớp theo `turn_config_fingerprint`, TTL mặc định `60m` + `5m` linger khớp prompt cache 1 giờ, giới hạn trong `max_live_sessions`, không evict phiên đang có background task).
   - **`corpse-adopt` Recovery:** Nếu tiến trình warm vừa nhận prompt bị chết âm thầm trước khi trả chữ đầu tiên -> tự động khởi tạo mới và **re-drive nguyên vẹn prompt** (người dùng Mobile không bao giờ bị mất lệnh).
   - **Cold-Write Predictor (`BurnForecast`) & Idle Auto-Compact:**
     - Cảnh báo gọn trên Composer khi phiên đã nguội (`idle-expired`, `reopened`, `model-changed`): *"Phiên nguội 24p — gửi tiếp sẽ ghi mới ~64k token"*.
     - **Idle Auto-Compact khi còn Warm:** Tự động compact khi phiên nghỉ sắp hết TTL cache (~`55p`) hoặc context đạt `>= 90%` sau `5p` nghỉ (có guard chống lặp vô hạn và tạm hoãn nếu chạm plan limit).
     - **`HeldCards` Gate Hand-Off:** Nếu phiên đang mở thẻ duyệt/hỏi lúc sắp hết cache -> giải phóng tạm CLI để compact ấm xong, **vẫn giữ nguyên thẻ trên màn hình Android** để người dùng trả lời sau rồi tự nối tiếp.

3. **Real 3-Engine Quota, Near-Limit Triage & Warm/Cold Cost Insights (`stats.rs`, `QuotaSessionsScreen.kt`):**
   - **Quota thật cả 3 CLI:** `agy usage --json` (chấp nhận 3 lớp envelope JSON, cache `60s` + single-flight), Codex `account/rateLimits/read` + push `account/rateLimits/updated`, Claude rate-limit buckets (`5h`, `7d`, per-model + lưu snapshot đĩa chống mất khi không chạy phiên + chuỗi lịch sử 8 ngày).
   - **Near-Limit Monitor & Triage Sheet:** Theo dõi headroom theo gói (`Claude Max 3%`, `Claude Pro 15%`, `Codex 5%`, chống trùng theo `resetsAt` ±10p). Khi chạm ngưỡng -> mở **Near-Limit Triage Sheet** trên Android liệt kê các phiên đang chạy với nút **Stop 1 chạm từng phiên** (vừa tạm dừng queue vừa interrupt turn).
   - **Warm/Cold Token Insights:** Quét tăng dần JSONL (lưu checkpoint) phân tách chi phí **`warmUsd`** (cache read), **`coldUsd`** (uncached + cache write), **`outputUsd`**, **Cache Hit %**, **Guardrails Saved** (token tiết kiệm nhờ auto-compact) và heatmap nhịp làm việc 24h.

---

### 4.2. Trụ cột B — In-App MCP Server, `StatusMachine` & Mobile Turn UX Thế hệ mới (`Sprint 22`)

1. **In-App Streamable-HTTP MCP Server (`crates/agent/src/app_mcp/`):**
   - Mở 1 HTTP server loopback nội bộ **`127.0.0.1:0`** phục vụ MCP Streamable HTTP tại `/mcp/<server>`, bảo mật bắt buộc: **từ chối mọi request có `Origin` (`403`)**, kiểm tra khớp chính xác `Host: 127.0.0.1:<port>`, xác thực **Bearer Lease Token 32-byte** bằng `subtle` constant-time gắn chặt vào `run_id`, và chặn sub-agent gọi tool chỉ dành cho hội thoại chính.
   - Tiêm cấu hình MCP nội bộ vào cả 3 CLI (`agy`, `claude`, `codex`) kèm **capability check & graceful fallback** (kiểm tra `mcpCapabilities.http` trên `agy`, `--mcp-config` trên `claude`, `config` override trên `codex`; nếu bản CLI cũ không hỗ trợ HTTP MCP -> fallback an toàn xuống native parsing/Quick Reply có sẵn, không crash phiên) cung cấp 4 tool nền tảng (`alwaysLoad`):
     - **`wrap_up`:** AI gọi cuối turn để xuất tóm tắt ≤40 từ + câu hỏi 1 dòng + **1–2 nút hành động 1 chạm** (VD *"Chạy test"*, *"Sửa lỗi"*, *"Mở PR"* trong worktree) -> hiển thị thành **Next-Step Action Card** trên Android, cắt giảm tối đa việc gõ phím trên điện thoại.
     - **`update_plan`:** Danh sách 1–12 bước (`items`, `advance`, `done/start`, liên kết `session` con) -> đồng bộ **Collapsible Live `PlanCard`** (thu gọn thành 1 dòng *"Bước 3/7 · Đang chạy..."* ngay dưới thread).
     - **`report_code_review`:** Trả kết quả review chuẩn cấu trúc (`severity: P0/P1/P2`, `file`, `line`, `title`, `suggestion`, `category`) cho màn hình Guided Review.
     - **`check_mermaid`:** Xác thực cú pháp Mermaid trước khi xuất kết quả để AI tự sửa lỗi biểu đồ trước khi gửi tới Android `MathMermaidViews.kt`.

2. **Deterministic `StatusMachine` & Reconnect Reconciliation (`session_manager/status.rs`):**
   - Tách cứng `base_activity` (`idle | running | stopped | error`) và `open_gates: HashMap<GateId, GateKind>` -> chiếu trạng thái hiển thị duy nhất (`awaiting_permission` ưu tiên trên `awaiting_input`, rồi mới tới `base_activity`) -> **triệt tiêu 100% trạng thái kẹt/nhấp nháy** khi nhiều thẻ duyệt/hỏi chồng nhau.
   - **Reconnect Reconciliation:** Khi mất kết nối 4G/Wi-Fi, đệm `pending_cancels` và gắn `(sequence_num, epoch)`; lúc reconnect gửi snapshot toàn bộ `open_gates` + trạng thái hiện tại, kèm **`PromptMirror` Dual Echo-Suppression** (tập UUID + multiset text TTL `60s`) chống lặp bong bóng prompt hoặc thẻ duyệt ma.

3. **Mobile Turn UX Thế hệ mới (Android Jetpack Compose + PWA):**
   - **Read-Only Side Chats (Asides) + 1-Tap *"Giải thích ngắn (`Simple`)"*:**
     - Kéo Bottom-Sheet hỏi nhanh về toàn phiên hoặc trích đoạn 1 tin nhắn (có `MessageChip` bấm nhảy lại đúng vị trí) **trong lúc turn chính vẫn đang chạy**, hoàn toàn **Read-Only** (không sửa file, không làm bẩn ngữ cảnh phiên chính; trên Claude ưu tiên dùng cache-prefix fork để ăn prompt cache).
     - Nút **"Giải thích ngắn" (`Break down`)** ngay chân mỗi câu trả lời dài + công tắc **`Simple`** bật mặc định trên Mobile để trả lời gọn, tách hộp *"Cần bạn quyết định"*.
   - **Mid-Turn Steer Float + Interactive Queue + Early-Stop Unsend:**
     - Nhắn tin khi AI đang chạy hiện thanh nổi **`SteerFloat`** (*"Gửi ở điểm dừng kế tiếp · [Gửi ngay | Thu hồi]"*); khi AI đã nuốt lệnh giữ checkmark `1.6s` rồi gập mượt vào thread.
     - **`QueueTail`** docked trên Composer cho phép **Tạm dừng/Tiếp tục** (tự tạm dừng khi bấm Stop), **sắp xếp lại**, **đưa về Composer để sửa**, hoặc **đẩy thẳng vào turn đang chạy (`Steer-in`)**.
     - **Early-Stop Unsend:** Bấm Stop ngay sau khi gửi trước khi AI kịp phản hồi -> rút bong bóng user và khôi phục nguyên văn bản + ảnh đính kèm về lại Composer.
   - **Sticky Prompt Header + Smart ActionFolds + EditRollup:**
     - **`TurnSticky`:** Khi cuộn đọc câu trả lời dài, ghim gọn câu hỏi hiện tại trên đỉnh màn hình (chạm để mở rộng hoặc nhảy về đầu turn).
     - **`ActionFolds` & `EditRollup`:** Gộp các tool call liên tiếp thành 1 dòng dễ hiểu (*"Đọc 5 tệp, chạy 2 lệnh"*) và gộp nhiều lần sửa cùng 1 tệp thành **1 net diff duy nhất** (`+38 −12`); giữ trạng thái running tối thiểu **`MIN_LIVE_MS = 1200ms`** chống nhấp nháy; hỗ trợ **Word-Boundary Stream Smoothing** mượt mắt.
   - **Cross-Engine Fork từ Bất kỳ Turn nào (`/fork [agy|claude|codex]`):**
     - Nâng cấp vượt trội so với Handoff ở cuối phiên: chạm nút **Fork** ngay chân bất kỳ turn lịch sử nào để rẽ nhánh sang CLI khác cùng hoặc khác hãng (`Claude <-> Codex <-> Antigravity`) với **Budget-Aware Transcript Carry** (và 2-hop carry khi chuyển sang Codex).

---

### 4.3. Trụ cột C — Time Machine, Two-Tier Rewind, Guided Code Review & Pro Git (`Sprint 23`)

1. **Time Machine — Append-Only JSONL Byte-Offset Index (`crates/agent/src/timeline.rs`):**
   - Lưu lịch sử diff theo từng turn vào `%LOCALAPPDATA%\GravityRemote\timelines\<project_id>.jsonl` *(từ `v2.5.0` Portable chuyển sang `<portable_dir>\data\timelines\<project_id>.jsonl`)* cho **cả 3 CLI** (bắt cặp `Edit`/`Write` trên Claude, `fileChange` trên Codex, `tool_call` diff trên Antigravity).
   - **Tối ưu RAM tuyệt đối:** Khi nạp chỉ giữ trong RAM bảng tóm tắt không chứa hunk + `{ byte_offset, byte_len }`; chỉ khi Mobile chạm vào 1 mốc thời gian mới `seek + read_exact` đúng 1 dòng để trả diff. Tự động tỉa dữ liệu quá `30 ngày` bằng atomic tail-rewrite.
   - Trên mỗi turn có sửa code hiện chip **`TurnGloss` (`3 tệp +42 −8`)** -> chạm nhảy thẳng vào đúng mốc Time Machine; hỗ trợ thanh tua **`← / → / Go live`** và tùy chọn AI tạo **Gloss** (tóm tắt 1 câu về thay đổi của turn đó, cache sidecar).

2. **Two-Tier Rewind & Bất biến An toàn Provenance (FR-34):**
   - Chạm **Rewind** ở một turn trước sẽ gọi `POST /api/sessions/{id}/rewind/preview` tính trước chính xác ảnh hưởng file, hiển thị 2 mức rõ ràng:
     - **Mức 1 — Rewind hội thoại:** Giữ nguyên toàn bộ file trên ổ cứng, chỉ quay lại nhánh chat (dùng sidecar `dead_roots` không phá hỏng JSONL gốc).
     - **Mức 2 — Rewind & Khôi phục tệp:** Hiện rõ *"Khôi phục N tệp, xóa M tệp mới tạo"* kèm cảnh báo nếu khác model (cache cold).
   - **FR-34 Provenance Gate & Cơ chế Khôi phục Đa CLI:** Trước khi xóa/khôi phục bất kỳ đường dẫn nào, PC Agent đối chiếu từng đường dẫn với `TimelineStore` từ mốc chọn trở về sau. Nếu có **bất kỳ tệp nào không xác minh được nguồn gốc (`unclassified > 0`)** hoặc nội dung hiện tại lệch hash ngoài phiên -> **từ chối tự động rollback** để tuyệt đối không mất tệp ngoài phiên! Việc khôi phục đĩa dùng cơ chế checkpoint gốc (khi CLI hỗ trợ) hoặc **reverse-patch xác minh hash từ `TimelineStore`** để hoạt động đồng nhất trên cả `agy`, `claude`, `codex`.

3. **Guided AI Code Review Walk-Through (`DiffScreen.kt` + `report_code_review`):**
   - Bấm **Review** từ bất kỳ đâu cho *Uncommitted*, *Branch vs Base*, hoặc *Commit lịch sử* -> hiển thị thẻ findings xếp hạng `P0/P1/P2` ngay trong thread.
   - Chạm **Walk through** mở `DiffScreen` với thanh **`FindingsBar` (`Finding 1/N`, `< >`, `Fix all`)** và thẻ finding gắn thẳng đúng dòng code; chạm **Fix** gửi yêu cầu sửa có cấu trúc về thread kèm trạng thái `Fixing…`; tích hợp **Branch-Safety Guard** vô hiệu hóa nút Fix nếu người dùng đã checkout nhánh khác.

4. **Partial Hunk Commit (Không chạm `.git/index`) & Structured Git Push Diagnosis (`git_service.rs`):**
   - **Hunk-Level Selective Commit:** Trên Mobile bật/tắt từng hunk để commit sạch từng phần. Phía PC Agent tạo **`GIT_INDEX_FILE` tạm** (`read-tree HEAD` -> splice hunk ở mức raw bytes kèm kiểm tra round-trip chống drift -> `git hash-object -w` -> `update-index --cacheinfo` -> `write-tree` -> `commit-tree` -> `update-ref HEAD`) — **tuyệt đối không làm hỏng staging index đang dở trên PC**; bổ sung cảnh báo *Partial-Commit Build-Break* khi file được giữ có import tới file bị bỏ lại.
   - **Structured Git Push Diagnosis:** Phân tích stderr `git push` thành mã lỗi cấu trúc (`behind`, `ssh-key-refused`, `https-auth`, `host-key-unknown`, `no-remote`, `detached`, `hook-rejected`) + kiểm tra phương án khả thi (`dry-run` HTTPS, `ssh-keyscan` đối chiếu fingerprint GitHub) -> hiện nút khắc phục **1 chạm** trên Android (*Pull & Push*, *Chuyển HTTPS*, *Tin cậy Host Key*, *Mở Draft PR qua `gh`* với tiêu đề/mô tả AI tự soạn).

---

### 4.4. Ma trận Kiểm chứng & Lộ trình Giai đoạn 10 (`EC-80..EC-91` · `Sprint 21 – Sprint 23`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-80** | AGY Hardening | `agy` treo im lặng 30s không trả frame hoặc trả `end_turn` với nội dung `"Verification required"` | Tự cancel + resend đúng 1 lần sau `30s`; phân loại đúng `auth_verification` mà không xóa phiên đăng nhập; cắt khung >32 MiB an toàn. |
| **EC-81** | Codex Windows | Bấm Stop khi lệnh con Codex bị treo trên Windows; server trả `-32001`; chạy phiên trong linked worktree | Tự retry `-32001` theo backoff; tự trust cả main repo + worktree; kích hoạt fallback `thread/archive -> unarchive` dọn sạch lệnh treo. |
| **EC-82** | Claude Cache | Mở phiên Claude có 1 MCP server chậm + 1 MCP server lỗi; dùng lại tiến trình warm nhưng process chết trước khi đáp | MCP Readiness Gate chờ ổn định trước prompt đầu & ghi nhớ server lỗi (`STUCK_MCP_SERVERS`); `corpse-adopt` tự re-drive prompt không mất lệnh. |
| **EC-83** | Stream & Crash | Agent xuất 500 token/giây; hoặc CLI crash 3 lần liên tiếp trong 60s; hoặc Windows Defender lock file khi ghi config | Delta Coalescer gộp `16ms/50ms` giữ Android mượt 60/120fps; `CrashLoop` ngắt cooldown `60s`; `renameRetrying` (5×200ms) không làm mất config. |
| **EC-84** | Warm Compact | Phiên Claude nghỉ 55p (hoặc đạt 90% context) trong khi đang có thẻ duyệt chưa bấm trên điện thoại | `HeldCards` giải phóng tạm CLI để Auto-Compact khi còn warm, giữ nguyên thẻ duyệt trên Mobile; `BurnForecast` hiện cảnh báo chính xác khi phiên nguội. |
| **EC-85** | 3-CLI Quota | 1 trong 3 CLI chạm ngưỡng headroom (Max 3% / Pro 15% / Codex 5%) trong lúc 2 phiên đang chạy | Quota thật hiển thị cả 3 CLI; Near-Limit Triage Sheet hiện 1 lần/chu kỳ kèm nút Stop từng phiên hoạt động ngay lập tức; Insights tách rõ `warmUsd`/`coldUsd`. |
| **EC-86** | In-App MCP | Request giả mạo có `Origin` hoặc sai Bearer token gọi `127.0.0.1:<mcp_port>`; cả 3 CLI gọi `wrap_up`, `update_plan`, `check_mermaid` | Request giả bị chặn `403` (constant-time); cả 3 CLI hiển thị đồng nhất Next-Step Chips, Live `PlanCard` và tự sửa sơ đồ Mermaid lỗi trước khi render. |
| **EC-87** | State Sync | Mở đồng thời 1 Approval + 1 Question rồi rớt 4G trong lúc PC hủy 1 gate -> nối mạng lại | `StatusMachine` hiển thị chuẩn xác không nhấp nháy; Reconnect Reconciliation xóa gate đã hủy, đồng bộ gate còn mở, `PromptMirror` 0 lặp tin nhắn. |
| **EC-88** | Side Chats | Đang chạy turn refactor 2 phút -> mở Side Chat hỏi *"Hàm này làm gì?"* ở chế độ `Simple` hoặc bấm *"Giải thích ngắn"* | Side Chat trả lời song song không làm gián đoạn turn chính, không ghi vào lịch sử phiên chính, không thể sửa file (`Read-Only` fence). |
| **EC-89** | Turn Controls | Nhắn tin lúc AI đang chạy -> bấm *Thu hồi* hoặc *Gửi ngay*; bấm Stop trong `300ms` đầu; bấm **Fork** ở turn #3 sang CLI khác | `SteerFloat` / `QueueTail` / Early-Stop Unsend hoạt động không mất nội dung Composer; Cross-Engine Turn Fork tạo phiên mới đúng ngữ cảnh tới turn #3. |
| **EC-90** | Time Machine | Mở Time Machine của project 500 turn; thử *Rewind & Khôi phục tệp* khi có 1 file ngoài phiên trùng vùng | Nạp danh sách `< 20ms` (chỉ đọc offset khi mở diff); **FR-34 Provenance Gate** từ chối tự xóa file không rõ nguồn gốc, giữ an toàn tuyệt đối code trên ổ cứng. |
| **EC-91** | Review & Git | Chạy Guided Code Review -> bấm Fix sau khi đổi nhánh; chọn commit 1/3 hunk của 1 file; `git push` gặp lỗi `behind` / `ssh-key-refused` | Branch-Safety Guard khóa Fix khi sai nhánh; Scratch `GIT_INDEX_FILE` commit đúng 1 hunk không sửa index thật trên PC; Push Diagnosis hiện nút 1 chạm chính xác. |

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 21 (P0) — 3-CLI Hardening, Warm Pool, Real Quota & Cost Insights ✅ ĐÃ HOÀN THÀNH** | Harden `antigravity.rs`, `claude.rs`, `codex.rs` (env scrub, 30s stall retry, `Verification required`, boot kill-switches, MCP gate, `optOutNotificationMethods`, Win `thread/archive` stop, worktree trust); thêm Delta Coalescer (`16ms/50ms`), `CrashLoop` breaker, `warm_pool.rs` (`corpse-adopt` + Idle Auto-Compact + `HeldCards` + `BurnForecast`), Quota thật 3 CLI + Near-Limit Triage + Warm/Cold Cost Insights (`stats.rs`). | `pcSetup/crates/core/src/providers/*`, `pcSetup/crates/agent/src/{session_manager/*, stats.rs, server/*}`, `mobileSetup/.../{QuotaSessionsScreen.kt, WorkspaceScreen.kt, WorkspaceComposer.kt}` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-80..EC-85**. |
| **Sprint 22 (P0–P1) — In-App MCP Server, `StatusMachine` & Mobile Turn UX Pro ✅ ĐÃ HOÀN THÀNH** | Xây `crates/agent/src/app_mcp/` (`127.0.0.1:0` Streamable HTTP + Origin/Host/Bearer guard + `wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`), `StatusMachine` + Reconnect Reconciliation (`PromptMirror`); Mobile + PWA bổ sung Read-Only Side Chats (`Simple` + *Break down*), `SteerFloat`, `QueueTail`, Early-Stop Unsend, `TurnSticky`, `ActionFolds`/`EditRollup` (`MIN_LIVE_MS=1200`), Live `PlanCard`, và **Cross-Engine Turn Fork**. | `pcSetup/crates/agent/src/{app_mcp/*, session_manager/*, server/*}`, `mobileSetup/.../{WorkspaceScreen.kt, WorkspaceChatComponents.kt, WorkspaceComposer.kt, SessionControlSheet.kt, SideChatSheet.kt}`, `pcSetup/assets/web_ui/*` | Unit + Integration + UI tests vượt qua **EC-86..EC-89** (`93/93` Rust + `93/93` Android). |
| **Sprint 23 (P1) — Time Machine, Two-Tier Rewind, Guided Review & Pro Git ✅ ĐÃ HOÀN THÀNH** | Xây `crates/agent/src/timeline.rs` (append-only JSONL Byte-Offset Index + 30d pruning + Gloss sidecar), Two-Tier Rewind + **FR-34 Provenance Gate**; nâng cấp `git_service.rs` (Scratch `GIT_INDEX_FILE` Partial Hunk Commit + Structured Push Diagnosis + Draft PR `gh`); Android + PWA thêm Time Machine scrubber, `TurnGloss` pill, Guided Code Review `FindingsBar` + `Branch-Safety Guard`, và Push Recovery actions. | `pcSetup/crates/agent/src/{timeline.rs, git_service.rs, session_manager/*, server/*}`, `mobileSetup/.../{DiffScreen.kt, TimeMachineSheet.kt, CodeReviewSheet.kt, WorkspaceChatComponents.kt}`, `pcSetup/assets/web_ui/*` | `93/93` Rust + `93/93` Android tests pass 100%; vượt qua **EC-90, EC-91**. |

---

## 5. Giai đoạn 11 — Smart Run, PowerShell OSC 133, Automation & Cross-Session Orchestration (`v2.4.0` · Sprint 24–25)

> **Mục tiêu:** Biến Gravity Remote thành trạm điều khiển tác vụ tự động hóa toàn diện trên PC Windows từ điện thoại: chạy/khởi động lại dev server & bộ test thông minh với **Smart Run**, biết chính xác trạng thái lệnh Windows ConPTY qua **PowerShell OSC 133** + chống OOM bằng **Credit-Based Backpressure**, lập lịch định kỳ **Scheduled Tasks / `/loop`** an toàn khi không giám sát, điều phối nhiều phiên **Cross-Session / Nested Sessions**, và tìm kiếm toàn văn tức thì trên mọi lịch sử 3 CLI.

### 5.1. Trụ cột A — Smart Run Launcher, PowerShell OSC 133 & Terminal Backpressure (`Sprint 24`)

1. **Smart Run Engine (`crates/agent/src/smart_run.rs` — nâng cấp từ `server/tasks.rs`):**
   - **Auto-Fingerprint & AI Contract:** Tự quét manifest (`package.json` + lockfile `pnpm`/`yarn`/`bun`/`npm`, `Cargo.toml`, `pyproject.toml`, `docker-compose.yml`, `gradlew`, `Makefile` — giới hạn `256 KB`/file) để đề xuất hợp đồng chạy gồm `steps[]`, phân loại **`Task`** vs **`Service`**, lệnh `stop` riêng (ưu tiên chạy `stop` grace `5s` trước khi `ProcessJobObject` kill tree), và tự gán thẻ rủi ro (`destroys` ngoài thư mục build / mạng ngoài). Tự sao chép hợp đồng Smart Run khi tạo Git Worktree mới.
   - **Service Readiness & URL Detection:** Với `type == Service`, quét rolling window `4 KB` bắt địa chỉ `http://localhost:<port>` -> chuyển trạng thái `starting -> ready` + hiện nút **Mở / Khởi động lại / Xem Log** ngay trên Android.
   - **Interactive Stdin Prompt Detection:** Nếu đầu ra im lặng `1.2s` và dòng cuối khớp mẫu hỏi tương tác (`(y/n)`, `?:`, `[a/b]`, `password:`) -> đẩy **chip trả lời nhanh (`Yes` / `No` / nhập nhanh)** lên điện thoại để trả lời thẳng vào `stdin`!
   - **AI Failure Diagnosis (Memoized):** Khi thoát mã lỗi `!= 0`, phân tích `8 KB` cuối cùng để giải thích ngắn nguyên nhân & cách sửa (cache theo `(exit_code, tail_600_chars)` tránh đốt token cho lỗi lặp lại) + nút *"Đưa lỗi vào Chat"* không tự động gửi.
   - **Agent Integration:** Mở tool In-App MCP `read_run_output` giúp AI đọc trực tiếp log build/test (tối đa `64 KB`/step, đã lọc ANSI) để tự sửa lỗi mà người dùng không cần copy-paste.

2. **PowerShell OSC 133 Shell Integration, Credit Backpressure & `$terminal` Chip (`crates/agent/src/terminal/`):**
   - **PowerShell OSC 133 (Giải quyết điểm mù lớn nhất của Windows ConPTY):** Khởi chạy PowerShell trong Windows ConPTY ẩn hoàn toàn (0 cửa sổ console, gắn vào `ProcessJobObject` tránh sót `powershell.exe`/`conhost.exe`) bằng `-NoExit -EncodedCommand <UTF-16LE base64>` bọc `Global:Prompt` và `Global:PSConsoleHostReadLine` để phát `OSC 133;A/B/C/D;<exitCode>;gravity` -> PC Agent và Android biết **chính xác 100%** khi nào lệnh bắt đầu, khi nào về dấu nhắc và mã thoát `$LASTEXITCODE`, không còn đoán mò trên Windows!
   - **Credit-Based Backpressure (`ack(chars)`):** Khi stream terminal qua WS/Iroh, lưu backlog `256 KB` theo `seq` và áp dụng cơ chế tín dụng: tạm dừng đọc PTY (`pause`) nếu lượng chưa ack > **`200 KB`**, mở lại (`resume`) khi < **`20 KB`**, tự nhả nếu client treo > **`5s`** -> chạy build/test xả hàng trăm nghìn dòng log cũng không bao giờ làm OOM hay đơ Android.
   - **`$terminal` Composer Chip & 5 Terminal MCP Tools:** Gõ `$` trong Composer trên Mobile để đính kèm nhanh buffer terminal đang chạy vào prompt; mở 5 tool MCP (`list_terminals`, `read_terminal` hỗ trợ `since` & `wait_for`, `run_in_terminal`, `send_keys`, `open_terminal`, tối đa 6 terminal/project) kèm **`typing-guard`** chặn AI gửi lệnh khi người dùng đang gõ trên PC (sau `133;B` hoặc trong `1000ms` từ phím cuối) và cấm ghi ở chế độ `plan`.

---

### 5.2. Trụ cột B — Scheduled Tasks, `/loop`, Cross-Session Orchestration, 3-CLI Search & Local Proxy (`Sprint 25`)

1. **Scheduled Tasks & In-Session `/loop` (`crates/agent/src/scheduler.rs`):**
   - **2 chế độ lịch:** (a) **Standalone Task** (`cron` 5 trường / `every >= 5m` / `once` — tạo phiên mới, hỗ trợ chạy trong Worktree cô lập và tự dọn sạch worktree + giữ tóm tắt reply nếu 0 file bẩn & 0 commit mới khi vượt 10 lần chạy gần nhất), và (b) **Session Repeat (`/loop <interval> <prompt>`)** lặp trong phiên hiện tại (tự hết hạn sau 7 ngày, hoãn nếu turn trước chưa xong).
   - **Sleep/Wake Catch-up & `EngineHolds`:** Tick mỗi `30s` (0% CPU lúc nghỉ); phát hiện PC ngủ/tắt >`5p` -> đợi `60s` ổn định mạng rồi catch-up tối đa **3 job/tick**. Nếu CLI gặp `signed-out` hoặc `usage_limit` -> ghi nhận **`EngineHolds`** (tự mở lại tại `resetsAt`) để các lịch tiếp theo fail-fast thay vì spam lỗi.
   - **Unattended 45m Gate Deadline Latch:** Phiên chạy lịch (không có người trực) gắn hạn chờ `45p` cho thẻ duyệt; ngay khi **1 thẻ quá hạn**, kích hoạt chốt phiên khiến mọi thẻ kế tiếp bị từ chối tức thì (`delay = 0`) tránh treo hàng giờ.
   - **Bypass Safety:** Khi AI gọi tool lập lịch (`save_schedule` / `delete_schedule`), luôn bắt buộc thẻ xác nhận người dùng và **cấm tuyệt đối** AI tự tạo lịch ở chế độ `auto`/`bypass`.

2. **Cross-Session Messaging (`#session`), Depth-1 Nested Sessions & Cross-Engine Sub-Agent:**
   - Cho phép phiên này trao đổi với phiên khác trong cùng Project (hoặc Project đã liên kết) qua `#session` / `send_message_to_session`, hoặc sinh phiên con có thể **khác CLI** (`start_session`, giới hạn cứng **`depth = 1`**, tự tạo worktree riêng khi sinh >1 tác vụ song song, tự gom báo cáo con về cha khi xong).
   - **Chống vòng lặp & ảo giác:**
     - **`PeerLoopGuard`:** Đếm số bước chuyển tiếp không có người dùng (`hops_since_user`): chèn nhắc nhẹ ở **hop 6**, bắt buộc mở thẻ xác nhận người dùng ở **hop 10** hoặc khi gửi quá **5 lần/turn** tới cùng 1 đích.
     - **Anti-Hallucination `ask-gate`:** Trước khi cho phép gọi `run_cross_engine_agent`, PC Agent xác minh tham số `user_request` (>=12 ký tự, có từ khóa engine + động từ hành động) **tồn tại nguyên văn** trong tin nhắn người dùng hoặc tệp rules workspace — chặn triệt để AI tự ý thuê engine khác đốt quota!

3. **Full-Text Search 3 CLI với Anchor-Verified Incremental Scanner (`crates/agent/src/search.rs`):**
   - Lưu chỉ mục quét tăng dần `ScanCursor { offset, anchor: last 256B }` (tối đa 4.096 tệp, ghi atomic); khi tệp lớn lên chỉ đọc phần byte mới nối thêm.
   - Tìm kiếm toàn văn 2 tầng: **quét raw UTF-8 buffer (`mentions`) trước khi parse JSON** cho Claude/AGY, kết hợp LRU text cache (`32 phiên`, negative cache `30s`) cho Codex/external; sắp xếp mới nhất trước và **hủy ngang ngay lập tức** khi người dùng gõ ký tự tiếp theo trên Mobile -> kết quả `< 200ms` kèm đoạn trích ±60 ký tự.

4. **Local Loopback Provider Translation Proxy (`crates/agent/src/provider_proxy.rs` — Tùy chọn nâng cao):**
   - Tùy chọn mở proxy nội bộ `127.0.0.1:0` (Bearer token per-session, mặc định **HTTPS-only** tới upstream, khóa API mã hóa qua **Windows DPAPI**, redaction 100% log) chuyển dịch Anthropic `/v1/messages` + SSE <-> OpenAI-compatible (`/v1/chat/completions`, Ollama, OpenRouter, DeepSeek, Gemini) -> cho phép người dùng chạy giao diện & công cụ Claude Code bằng model cục bộ/bên thứ 3 mà không sửa một dòng code nào trên Mobile.

---

### 5.3. Ma trận Kiểm chứng & Lộ trình Giai đoạn 11 (`EC-92..EC-98` · `Sprint 24 – Sprint 25`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-92** | Smart Run | Bấm chạy dev server (`npm run dev`) và 1 lệnh hỏi `(y/n)` từ Android; chạy lệnh build bị lỗi exit code `1` | Tự phát hiện `http://localhost:<port>` -> `ready` + nút Restart/Stop; sau `1.2s` đẩy chip `Yes`/`No` trả lời stdin; AI giải thích lỗi (memoized không gọi trùng) + MCP `read_run_output` đọc đúng log. |
| **EC-93** | OSC 133 & PTY | Chạy lệnh xả 100.000 dòng stdout trên PowerShell Windows qua 4G và 1 lệnh lỗi `exit 42` | `OSC 133;D;42;gravity` báo chính xác mã thoát `42` & trạng thái về prompt; Credit Backpressure (`200KB`/`20KB`) giữ RAM Android ổn định 0 OOM/đơ; `typing-guard` chặn AI gõ đè khi PC đang nhập lệnh. |
| **EC-94** | Schedules | Lập lịch cron + `/loop 10m`; cho PC Sleep 20p rồi đánh thức; CLI hết quota giữa chừng; AI thử gọi `save_schedule(mode="auto")` | Sau thức dậy chờ `60s` rồi catch-up tối đa 3 job/tick; `EngineHolds` chặn fail-fast tới `resetsAt`; từ chối/hạ cấp lệnh lập lịch `auto`/`bypass` của AI; worktree sạch tự dọn sau 10 lần chạy. |
| **EC-95** | Unattended | Phiên scheduled task không người trực bật thẻ Approval và không ai bấm trong 45 phút | Sau `45p` thẻ 1 tự deny; chốt phiên `UnattendedLatch` lập tức từ chối (`delay = 0`) mọi thẻ tiếp theo trong phiên đó thay vì treo thêm 45p mỗi thẻ. |
| **EC-96** | Multi-Agent | Phiên A nhắn vòng lặp sang Phiên B; Phiên A tự ý gọi `run_cross_engine_agent` khi user không yêu cầu; Phiên con thử gọi `start_session` | `PeerLoopGuard` mở thẻ xác nhận người dùng ở hop 10 (hoặc >5 tin/turn); `ask-gate` từ chối gọi cross-engine thiếu trích dẫn user; chặn cứng nesting `depth > 1`. |
| **EC-97** | Full Search | Tìm từ khóa trong kho 200+ hội thoại tổng >50 MB trải đều `agy` + `claude` + `codex` trong khi gõ nhanh trên Android | `ScanCursor` chỉ đọc delta; raw-buffer pre-filter bỏ qua tệp không chứa chuỗi; hủy truy vấn cũ tức thì khi gõ tiếp; trả kết quả snippet `< 200ms`. |
| **EC-98** | Local Proxy | Bật Local Proxy trỏ Claude Code tới endpoint OpenAI-compatible/Ollama; thử cấu hình URL `http://` ra ngoài Internet | Chặn `http://` không an toàn mặc định; khóa API lưu DPAPI không lộ trong log; streaming text + `tool_use`/`tool_result` hoạt động thông suốt trên Mobile. |

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 24 (P1) — Smart Run Launcher, PowerShell OSC 133 & Terminal Backpressure ✅ ĐÃ HOÀN THÀNH** | Xây `crates/agent/src/smart_run.rs` (fingerprint manifest, Task/Service, URL `localhost:<port>`, `1.2s` stdin prompt detection + quick-reply, AI failure diagnosis memoized, MCP `read_run_output`); nâng cấp `core/src/conpty.rs` & `terminal/` với **PowerShell OSC 133 wrapper**, **Credit-Based Backpressure (`200KB/20KB`)**, 5 Terminal MCP tools (`typing-guard`), và Mobile `$terminal` chip + `SmartRunSheet.kt`. | `pcSetup/crates/core/src/conpty.rs`, `pcSetup/crates/agent/src/{smart_run.rs, terminal/*, app_mcp/*, server/tasks.rs}`, `mobileSetup/.../{WorkspaceScreen.kt, WorkspaceComposer.kt, TaskTerminalController.kt, SmartRunSheet.kt}`, `pcSetup/assets/web_ui/*` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-92, EC-93** trên Windows PowerShell ConPTY thật. |
| **Sprint 25 (P1–P2) — Schedules & `/loop`, Cross-Session Orchestration, 3-CLI Search & Local Proxy ✅ ĐÃ HOÀN THÀNH** | Xây `scheduler.rs` (cron/`/loop`, Sleep/Wake catch-up, `EngineHolds`, Unattended 45m Latch, Bypass Safety), mở rộng `app_mcp/` & `orchestration.rs` (`#session`, `start_session` depth-1, `run_cross_engine_agent` + `ask-gate`, `PeerLoopGuard`), `search.rs` (256B-anchor incremental scanner + raw-buffer pre-filter 3 CLI), và `provider_proxy.rs` (tùy chọn loopback proxy + DPAPI); cập nhật UI Android/PWA cho Schedules, Search & Orchestration. | `pcSetup/crates/agent/src/{scheduler.rs, orchestration.rs, search.rs, provider_proxy.rs, app_mcp/*, session_manager/*, server/*}`, `mobileSetup/.../{HistoryDrawer.kt, WorkspaceScreen.kt, WorkspaceComposer.kt, SchedulesScreen.kt, SetupScreen.kt}`, `pcSetup/assets/web_ui/*` | `103/103` Rust + `97/97` Android tests pass 100%; vượt qua **EC-94..EC-98**. |

---

## 6. Giai đoạn 12 — Ổn định Thực chiến: Focus Mode Chống Sleep, Host PC Portable ZIP, PC-Authoritative Sync & Thuần QR v2 (`v2.5.0` · Sprint 26–28)

> **Mục tiêu:** Giải quyết triệt để 4 nút thắt thực chiến sau `v2.4.0`: (1) sửa dứt điểm lỗi Focus Mode kích hoạt Modern Standby S0ix Sleep làm rớt kết nối, (2) đóng gói Host PC thành **100% Portable ZIP** tự chứa toàn bộ file trạng thái tại `data/` và tự cập nhật in-place an toàn, (3) đưa toàn bộ lịch sử trò chuyện về **PC làm nguồn chân lý duy nhất** kèm đồng bộ hai chiều thời gian thực và nối lại chat cũ cho cả 3 CLI, và (4) loại bỏ hoàn toàn kết nối nhập tay / PIN tĩnh, chuẩn hóa 100% **QR `gravity://pair/v2` + QR Magic-Link PWA**.

```mermaid
flowchart LR
    subgraph PortablePC["PC Host Portable (GravityRemote.exe + data/)"]
        DataDir["data/ (host_status.json, config.json, dpapi, webview2/, sessions/)"]
        Power["FocusPowerGuard v2 (PowerCreateRequest + Black Overlay tuy chon)"]
        Hist["Canonical HistoryStore (history_index.db + 3 CLI Readers + Live Tailer)"]
        PairV2["QR v2 Pair Gate (120s OTPT + SAS) + PWA Magic-Link (#pair=)"]
        Upd["In-Place ZIP Updater (SHA-256 + Ed25519 + Zip-Slip Guard)"]
    end

    subgraph Clients["Clients (Zero Local Chat DB & Zero Manual Entry)"]
        Android["Android App (RAM-Only Messages + QrScannerSheet + PickVisualMedia)"]
        PWA["iOS / Web PWA (1-Time #pair= Hash + DOM-Safe Sync)"]
    end

    Power -->|"Giu thuc S0ix/S3 + 0 Sleep"| DataDir
    Hist <-->|"Pre-Hydrated Open + Cursor + event_seq <1s"| Android
    Hist <-->|"Pre-Hydrated Open + Cursor + event_seq <1s"| PWA
    PairV2 -->|"LAN IP auto-refresh + Iroh mTLS"| Android
    PairV2 -->|"Tailscale HTTPS + Scoped Token"| PWA
    Upd -->|"Giu nguyen 100% data/"| DataDir
```

---

### 6.1. Trụ cột A — Vá triệt để Focus Mode: Chống Sleep / Modern Standby (S0ix) & Black Screen Overlay tùy chọn (`Sprint 26`)

**Phân tích nguyên nhân gốc rễ hiện tại:**
- Tại `pcSetup/crates/core/src/win.rs` (`FocusPowerGuard::Enable`) và `mobileSetup/.../PcFleetScreen.kt` (`onToggleFocus`), mặc định bật Focus Mode gửi `turn_off_display = true`, gọi `SendNotifyMessageW(HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER, 2)` trong khi chỉ giữ `SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)`.
- Trên Windows 10/11 dùng **Modern Standby (`S0 Low Power Idle` / `AoAc`)**, hành vi tắt màn hình phần cứng (`SC_MONITORPOWER = 2`) kích hoạt chuyển pha màn hình tắt sang S0ix và Desktop Activity Moderator (DAM) -> Windows bỏ qua cờ `ES_SYSTEM_REQUIRED` thông thường, đóng băng tiến trình `GravityRemoteAgent.exe` và ngắt Wi-Fi/LAN/Iroh ngay lập tức.

**Giải pháp kiến trúc bắt buộc:**
1. **Loại bỏ hoàn toàn `SC_MONITORPOWER = 2`:** Xóa bỏ lệnh tắt nguồn màn hình phần cứng khỏi `FocusPowerGuard` và đường dẫn API bình thường (`turn_off_monitor_now()` không còn được gọi bởi Focus Mode).
2. **`FocusPowerGuard` v2 dùng Win32 Power Availability Requests (`crates/core/src/win.rs`):**
   - Trên OS thread chuyên biệt `gravity-focus-power`, gọi `PowerCreateRequest` (`REASON_CONTEXT` với chuỗi mô tả `"Gravity Remote Focus Mode active session"`) kết hợp `PowerSetRequest` cho **3 cờ**: `PowerRequestSystemRequired`, `PowerRequestExecutionRequired` (bắt buộc để ngăn DAM đóng băng tiến trình nền trên Modern Standby S0ix), và `PowerRequestDisplayRequired` (ngăn Windows tự tắt màn hình theo idle timeout gây S0ix).
   - Giữ song song `SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED | ES_DISPLAY_REQUIRED)` và vòng lặp heartbeat làm mới mỗi `45s` để chống rớt trạng thái sau khóa màn hình hoặc thay đổi power scheme; tự `PowerClearRequest` + `CloseHandle` sạch khi tắt Focus Mode hoặc thoát tiến trình.
3. **Hành vi mặc định an toàn & tùy chọn riêng Black Screen Overlay:**
   - Khi bật **Focus Mode** (từ Android hoặc PC Tray): mặc định **CHỈ giữ máy thức** + nâng ưu tiên tiến trình `ProcessPriorityMode::Normal` + tạm dừng quét nền không cần thiết (màn hình PC vẫn hoạt động bình thường, không làm tối hoặc tắt màn hình).
   - Bổ sung tùy chọn độc lập **Màn hình đen (`Black Screen Overlay`)**: mở cửa sổ Win32 thuần đen `#000000` phủ toàn bộ các màn hình (`EnumDisplayMonitors`, `WS_POPUP | WS_VISIBLE`, `WS_EX_TOPMOST | WS_EX_TOOLWINDOW`, ẩn con trỏ chuột) để chống chói ban đêm mà **tuyệt đối không đưa Windows/GPU vào trạng thái tắt màn hình hay S0ix**. Sau `500ms` grace, bất kỳ thao tác nhấn phím, click hoặc di chuột vật lý vượt ngưỡng `12px` lập tức đóng overlay và phát sự kiện WebSocket cập nhật trạng thái về Mobile.
4. **Power Telemetry & Cảnh báo an toàn Pin / Wi-Fi (`diagnostics.rs`, `host_control.rs`):**
   - Đọc `GetSystemPowerStatus` (pin `%`, cắm sạc AC hay dùng pin) và `CallNtPowerInformation(SystemPowerCapabilities)` (phát hiện máy hỗ trợ `AoAc` / Modern Standby).
   - Nếu laptop đang dùng pin `< 20%` hoặc bật cấu hình tiết kiệm pin làm ngắt Wi-Fi lúc nghỉ -> trả cờ cảnh báo `power_warnings` về Android/Setup UI để hiện banner nhắc nhẹ (không tự tắt kết nối bất ngờ).
5. **Contract API / WebSocket (`server/host_control.rs`):**
   - `POST /api/focus-mode`: nhận `{ "enabled": bool, "black_overlay": bool }` (mặc định `black_overlay = false`).
   - `POST /api/focus-mode/overlay`: nhận `{ "enabled": bool }` để bật/tắt riêng Black Screen Overlay trong lúc Focus Mode đang hoạt động.
   - **Tương thích ngược an toàn:** Nếu client cũ vẫn gửi `turn_off_display: true` hoặc gọi `POST /api/focus-mode/display-off`, server tuyệt đối **không** gọi `SC_MONITORPOWER`; tùy cấu hình tương thích chỉ bật `black_overlay` hoặc trả trạng thái thành công mà vẫn giữ máy thức 100%.

---

### 6.2. Trụ cột B — Phân phối Host PC 100% Portable ZIP, Tự chứa Status & In-Place Self-Update (`Sprint 26`)

**Cấu trúc gói tải GitHub Releases (`.github/workflows/release.yml`, `pcSetup/build_release.ps1`):**
- GitHub Releases **CHỈ phát hành gói Portable ZIP** cho Windows (`GravityRemote-PC-vX.Y.Z-win64-portable.zip`), kèm chữ ký Ed25519 (`GravityRemote-PC-vX.Y.Z-win64-portable.zip.sig`), `SHA256SUMS.txt` và `GravityRemote.apk` — loại bỏ hoàn toàn bản cài đặt `Gravity-Remote-Setup.exe` ghi vào `%LOCALAPPDATA%` và Registry Uninstall.
- **Một file thực thi duy nhất `GravityRemote.exe`:** Gom cả giao diện Dashboard WebView2, tiến trình nền `--agent --tray`, CLI quản trị và bộ tự cập nhật `--apply-portable-update` vào đúng 1 binary `GravityRemote.exe` cạnh thư mục `data/`.

```text
GravityRemote-PC-vX.Y.Z-win64-portable/
├── GravityRemote.exe          # Binary duy nhất (Dashboard GUI + --agent --tray + --apply-portable-update)
├── README-PORTABLE.txt        # Hướng dẫn nhanh giải nén, chạy & sao lưu thư mục data/
└── data/                      # Tự tạo ngay cạnh .exe — chứa 100% trạng thái & dữ liệu Host PC
    ├── host_status.json       # Trạng thái sống Host PC (version, pid, exe_dir, bind_port, Iroh node_id, focus_mode, running_sessions, last_error, updated_at)
    ├── config.json            # Cấu hình cầu nối, danh sách project, cấu hình 3 CLI, remote relay
    ├── pc_identity.dpapi      # Khóa Ed25519 NodeId của PC (bọc DPAPI CurrentUser)
    ├── tokens.dpapi           # Danh sách thiết bị Android/PWA đã cấp quyền (bọc DPAPI CurrentUser)
    ├── push_subscriptions.dpapi
    ├── vapid.json             # Cặp khóa Web Push VAPID
    ├── history_index.db       # Chỉ mục SQLite (WAL) chuẩn hóa hội thoại 3 CLI (Mục 6.3)
    ├── sessions/              # Metadata & JSONL các phiên Gravity Remote
    ├── timelines/             # JSONL byte-offset Time Machine
    ├── worktrees/             # Git worktrees cô lập (có cơ chế fallback ngắn nếu path dài)
    ├── attachments/           # Ảnh/tệp đính kèm theo phiên
    ├── logs/                  # audit.jsonl + nhật ký chẩn đoán + bản lưu DPAPI cũ khi chuyển máy
    ├── webview2/              # Hồ sơ WebView2 UserDataFolder (chấm dứt đẻ *.WebView2 bừa bãi cạnh .exe)
    └── updates/               # Gói .zip tải về & thư mục staging tạm khi self-update
```

**Bất biến vận hành Portable bắt buộc:**
1. **Tự định vị đường dẫn gốc Portable (`crates/core/src/config.rs`):**
   - `portable_root_dir()` lấy thư mục cha của `std::env::current_exe()` (chuẩn hóa bỏ `\\?\`). Toàn bộ `app_data_dir()`, `sessions_dir()`, `timelines_dir()`, `worktrees_dir()`, `audit_log_file_path()`, `config_file_path()`, `host_status_file_path()` trỏ thẳng về `<portable_root_dir>\data\...` (riêng unit test dùng override cô lập `GRAVITY_REMOTE_DATA_DIR` / tempdir để không đụng thư mục làm việc).
   - **WebView2 Isolation (`crates/setup/src/gui.rs`):** Truyền `WebContext::new(Some(webview2_data_dir()))` trỏ vào `data/webview2/` để WebView2 tuyệt đối không tạo thư mục `GravityRemote.exe.WebView2` lộn xộn cạnh file chạy.
   - **Cấm ghi ngoài thư mục Portable:** Không tạo entry `Add/Remove Programs` (`HKCU\...\Uninstall`), không tạo shortcut Start Menu tự động, không sao chép binary vào `%LOCALAPPDATA%\Programs\GravityRemote`. Khi bật tùy chọn *"Khởi động cùng Windows"*, Scheduled Task `GravityRemoteAgent` trỏ trực tiếp tới `<portable_root_dir>\GravityRemote.exe --agent --tray` với `WorkingDirectory = <portable_root_dir>` và **tự cập nhật lại đường dẫn Task** nếu phát hiện người dùng đã dời thư mục portable sang ổ/thư mục khác.
2. **File trạng thái trung tâm `data/host_status.json`:**
   - Ghi atomic (`atomic_write_bytes` + `rename_retrying`) mỗi khi Agent khởi chạy, đổi cổng, thay đổi trạng thái Focus/Gaming, thay đổi số phiên đang chạy, sau self-update hoặc dừng sạch (`stopped_cleanly: true`).
   - Chứa đầy đủ các trường chuẩn: `schema_version`, `app_version`, `pid`, `portable_dir`, `lan_port`, `lan_ips`, `pc_node_id`, `focus_mode`, `black_overlay_active`, `running_sessions_count`, `providers_summary`, `last_update_status`, `started_at`, `updated_at`, `stopped_cleanly`.
3. **Kiểm tra quyền ghi, xử lý DPAPI khi chuyển máy & nhập dữ liệu cũ:**
   - **Write-Permission Preflight:** Ngay khi mở app, thử tạo/ghi tệp probe vào `<portable_root_dir>\data\`; nếu bị từ chối quyền (ví dụ người dùng giải nén nhầm vào `C:\Program Files\` hoặc chạy thẳng bên trong trình xem ZIP tạm `Temp\Rar$...`), hiển thị thông báo tiếng Việt/Anh rõ ràng hướng dẫn giải nén sang thư mục có quyền ghi (như `D:\GravityRemote` hoặc Desktop).
   - **Di chuyển dữ liệu cũ 1 chạm (Legacy Migration):** Nếu `data/config.json` chưa tồn tại nhưng phát hiện `%LOCALAPPDATA%\GravityRemote\config.json`, Setup Dashboard hiện hộp thoại 1 chạm *"Phát hiện dữ liệu Gravity Remote cũ ở LocalAppData — Sao chép sang thư mục Portable `data/`?"* (chỉ copy khi user xác nhận, không sửa hoặc xóa thư mục cũ âm thầm).
   - **DPAPI Cross-Machine / Cross-User Guard:** Khi giải nén hoặc copy toàn bộ thư mục portable sang máy Windows mới / tài khoản Windows khác, `CryptUnprotectData` trên `pc_identity.dpapi` / `tokens.dpapi` / `push_subscriptions.dpapi` sẽ trả lỗi không giải mã được -> PC tự di chuyển file `.dpapi` không đọc được sang `data/logs/dpapi_migrated_<ts>/`, tạo `pc_identity.dpapi` mới sạch sẽ, giữ nguyên `config.json` + `sessions/` + `history_index.db`, và thông báo rõ trên Dashboard cần quét lại QR để ghép đôi thiết bị.
4. **In-Place Self-Update từ Portable ZIP (`updater.rs`, `server/host_control.rs`, `setup/src/cli.rs`):**
   - `select_pc_setup_asset` ưu tiên tệp `GravityRemote-PC-*-win64-portable.zip` (`.zip`).
   - Tải về `data/updates/GravityRemote-PC-<ver>.zip.part`, kiểm tra kích thước tối thiểu, magic bytes **`PK\x03\x04`**, **SHA-256 constant-time**, và chữ ký **Ed25519** (`.sig`).
   - Giải nén an toàn vào `data/updates/stage-<ver>/` với **Zip-Slip & Symlink Guard** (từ chối mọi entry chứa `..`, đường dẫn tuyệt đối, drive prefix, ký tự NULL hoặc symlink); xác minh tệp `GravityRemote.exe` tồn tại và hợp lệ (`MZ` PE header).
   - Gọi `stage-<ver>\GravityRemote.exe --apply-portable-update --target-dir <portable_dir> --wait-pid <pid>`: chờ PID cũ thoát hẳn (và dừng Task đang chạy nếu cần) -> sao lưu `GravityRemote.exe` thành `GravityRemote.exe.bak` -> chép đè binary mới bằng `rename_retrying` (tuyệt đối **không chạm hay ghi đè thư mục `data/`**) -> nếu lỗi khôi phục `.bak` -> cập nhật `host_status.json` -> khởi chạy lại `GravityRemote.exe --agent --tray` tại `<portable_dir>` và dọn thư mục staging.

---

### 6.3. Trụ cột C — Đại tu Sync PC ↔ Android: PC-Authoritative Canonical History & Nối lại Chat cũ (`Sprint 27`)

**5 Nguyên nhân gốc rễ gây lỗi Sync & không mở được chat cũ trong code hiện tại:**
1. **Split-Brain Cache trên Android:** `ConversationCacheRepository.kt` (`filesDir/gravity_conversations/`) lưu riêng bản sao danh sách và nội dung chat trên điện thoại -> lệch dữ liệu khi chat đổi hoặc tiếp diễn trên PC.
2. **Chặn nhầm chat cũ ngoài `allowed_roots`:** `session_manager/mod.rs::open_conversation()` trả lỗi từ chối mọi cuộc trò chuyện cũ nếu thư mục chưa nằm trong `allowed_roots` (hoặc `cwd` rỗng).
3. **Mở chat cũ Claude Code & Codex trả màn hình rỗng:** `provider_loops.rs` tạo `SessionInner` với `replay_buffer` rỗng (Codex còn ép `excludeTurns: true`), hoàn toàn không đọc nội dung hội thoại gốc từ `~/.claude/projects/*.jsonl` và `~/.codex/sessions/*.jsonl`.
4. **Race Condition với Antigravity & mất đầu chat dài:** `POST /api/conversations/{id}/open` trả về trước khi `agy session/load` phát `history_replace`, khiến Mobile mở WebSocket trễ dễ bị thiếu khung; đồng thời `replay_buffer` bị cắt ở ~200 events và không đọc lại lịch sử từ `data/sessions/<id>.jsonl`.
5. **Thiếu đồng bộ 2 chiều vào luồng chat đang mở:** `watcher.rs` chỉ phát `conversations_updated` làm mới tiêu đề Drawer chứ không live-tail các tin nhắn mới khi người dùng gõ tiếp trên PC Desktop hoặc Terminal CLI.

```mermaid
sequenceDiagram
    participant M as Android / PWA (RAM-Only)
    participant A as PC Axum + SessionManager
    participant H as HistoryStore (SQLite + 3 CLI Readers)
    participant W as Watcher Live Tailer

    M->>A: POST /api/conversations/{canonical_id}/open
    A->>H: Resolve ID + Load full canonical messages (0 subprocess)
    H-->>A: Events + event_seq + sync_revision + access_mode + next_cursor
    A-->>M: 200 OK (session_id, canonical_id, access_mode, sync_revision)
    M->>A: GET /api/conversations/{id}/messages?limit=80 (hoac before_seq)
    A-->>M: 80 tin nhan moi nhat + has_more + before_seq
    M->>A: WS /ws/sessions/{id}?after_seq=sync_revision
    A-->>M: Replay delta + reconcile_snapshot (0 mat / 0 lap tin)
    Note over W,M: Khi user chat tiep tren PC Desktop/CLI
    W->>H: Incremental byte-offset tailer doc phan ghi moi (<1s)
    H->>A: Cap nhat history_index.db + gan event_seq moi
    A-->>M: WS history_sync_delta (day thang vao khung chat dang mo)
```

**Kiến trúc PC-Authoritative Canonical History & 2-Way Sync:**
1. **Xóa hoàn toàn lưu trữ lịch sử chat trên đĩa Android (`mobileSetup/`):**
   - Xóa bỏ `ConversationCacheRepository.kt` và toàn bộ lời gọi đọc/ghi `gravity_conversations/` trong `MultiPcCoordinator.kt`; khi app nâng cấp lần đầu, dọn sạch thư mục `filesDir/gravity_conversations/` để giải phóng bộ nhớ.
   - Android **CHỈ giữ lịch sử tin nhắn trong RAM** cho phiên đang mở (xóa sạch khi đổi PC hoặc đóng app). Trên `AppPreferencesRepository.kt` chỉ lưu profile PC đã pair và con trỏ ID phiên gần nhất (`lastActivePcId`, `lastActiveProviderId`, `lastProjectBySubAccount`, `lastConversationByScope`).
   - Khi mở app mà PC đang offline (`EC-60` cập nhật): hiện giao diện trạng thái **PC Ngoại tuyến** kèm tên PC + ID/tiêu đề phiên gần nhất + nút **Thử lại** và **Đánh thức WoL** (tuyệt đối không hiển thị tin nhắn cache cũ sai lệch).
2. **`HistoryStore` & `history_index.db` trên PC (`crates/agent/src/history_store.rs`):**
   - Tạo SQLite WAL index tại `data/history_index.db` lưu bảng ánh xạ bất biến: `canonical_id <-> (provider, native_session_id, cwd, project_id, title, access_mode, updated_at, last_event_seq, source)` và bảng `session_aliases(legacy_id -> canonical_id)`.
   - Mọi truy vấn từ Mobile/PWA theo `canonical_id`, `acp_session_id`, hay `session_id` cũ đều quy chiếu về cùng 1 bản ghi duy nhất -> **triệt tiêu 100% lỗi `404` và nhân đôi dòng trong Drawer**.
3. **Bộ đọc lịch sử đầy đủ 0-subprocess cho cả 3 CLI:**
   - **Antigravity (`agy.rs` / `acp.rs`):** Hợp nhất `data/sessions/<id>.jsonl` với kho cục bộ Antigravity và kết quả `session/load` khi resume (chống ghi đè mất lịch sử nếu `session/load` trả thiếu).
   - **Claude Code (`providers/claude.rs::load_claude_jsonl_messages`):** Phân tích đầy đủ file `~/.claude/projects/<encoded>/*.jsonl` theo chuỗi `uuid`/`parentUuid`, chuyển chuẩn `user` (text + image refs), `assistant` (`thinking`, `text`, `tool_use` + `Edit` inline diff), và `tool_result` thành danh sách `ProviderEvent` có thứ tự và `event_seq` ổn định.
   - **OpenAI Codex (`providers/codex.rs::load_codex_jsonl_messages`):** Phân tích đầy đủ `~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl` (`session_meta`, `user_message`, `agent_reasoning`, `agent_message`, `commandExecution`, `fileChange` diff, `turn_complete`), chấm dứt tình trạng màn hình trắng khi `thread/resume` truyền `excludeTurns: true`.
4. **Pre-Hydrated Synchronous Open & Phân trang Cursor (Không cắt đầu hội thoại dài):**
   - `POST /api/conversations/{id}/open`: PC **bắt buộc nạp xong toàn bộ lịch sử từ `HistoryStore` vào bộ đệm phiên trước khi trả `200 OK`** (hết race condition). Đồng thời giữ khả năng đọc phân trang không giới hạn thay vì cắt trần `replay_buffer` 200 events.
   - **API Phân trang mới (`server/history.rs`):** `GET /api/conversations/{id}/messages?before_seq=<u64>&after_seq=<u64>&limit=<1..200>` trả `{ canonical_id, sync_revision, access_mode, resume_capable, total_events, has_more, oldest_seq, newest_seq, events }`. Trên Android, `HistoryDrawer` mở tức thì 80 sự kiện mới nhất và tự nạp thêm khi cuộn lên đỉnh (*"Tải tin nhắn cũ hơn"*).
   - Giao thức WebSocket `/ws/sessions/{id}` hỗ trợ `after_seq` & `sync_revision`: chỉ phát phần chênh lệch từ `after_seq` hoặc đồng bộ lại qua `history_sync` khi phát hiện lệch revision (không làm giật khung chat).
5. **Mở lại mọi chat cũ & Context-Carry Resume Fallback:**
   - Mở bỏ chặn cứng `allowed_roots` khi chỉ đọc: `access_mode` gồm 3 trạng thái rõ ràng:
     - `"ready"`: Thư mục tồn tại và đã thuộc `allowed_roots` -> mở và chat tiếp ngay.
     - `"needs_trust"`: Chat cũ nằm ngoài `allowed_roots` nhưng thư mục vẫn tồn tại trên PC -> hiển thị đầy đủ nội dung lịch sử + banner 1 chạm **"Tin cậy thư mục & Tiếp tục chat"** (`POST /api/projects/trust-from-conversation/{id}`).
     - `"read_only"`: Thư mục gốc đã bị xóa/di chuyển hoặc không xác định -> cho phép đọc trọn vẹn lịch sử kèm banner báo rõ lý do không thể gửi lệnh mới.
   - **Fallback khi CLI gốc từ chối Resume (`POST /api/conversations/{id}/continue-context`):** Nếu lệnh `session/load` / `--resume` / `thread/resume` thất bại (do đổi phiên bản CLI, đổi máy hoặc file đang bị Desktop khóa), hệ thống **giữ nguyên toàn bộ lịch sử cũ trên màn hình** và hiện nút 1 chạm **"Tiếp tục bằng phiên nối ngữ cảnh"** (tạo phiên mới kèm bản tóm tắt gọn ngữ cảnh cuối hội thoại cũ + `git status`, gắn liên kết tới `parent_canonical_id`).
6. **Đồng bộ 2 chiều thời gian thực Desktop/CLI ↔ Mobile (`< 1s`):**
   - Nâng cấp `watcher.rs` với **Incremental Byte-Offset Tailer** (ghi nhớ byte offset & anchor 256B cuối mỗi tệp JSONL/SQLite đang theo dõi).
   - Khi người dùng chat tiếp trực tiếp trên PC Desktop hoặc Terminal `claude`/`codex`/`agy`, watcher chỉ đọc phần byte mới thêm, gán `event_seq` nối tiếp, lọc trùng bằng `PromptMirror` (tránh lặp các dòng do chính Mobile vừa gửi), cập nhật `history_index.db` và đẩy thẳng gói `history_sync_delta` qua WebSocket xuống màn hình chat đang mở trên Android trong `< 1s`.

---

### 6.4. Trụ cột D — Loại bỏ 100% Kết nối Nhập tay (Manual/PIN), Thuần QR v2 & PWA QR Magic-Link (`Sprint 28`)

**Nguyên tắc Tuyệt đối (Zero Manual Entry):**
Không còn bất kỳ màn hình, nút bấm, hay endpoint nào cho phép gõ tay địa chỉ IP, Tailscale URL, hay mã PIN 6 số để kết nối hoặc ghép đôi thiết bị mới.

1. **Dọn sạch & Chuẩn hóa Android (`mobileSetup/`):**
   - **Xóa triệt để UI & logic nhập tay trong `PcFleetScreen.kt`, `WorkspaceScreen.kt`, `MultiPcCoordinator.kt`, `AppStrings.kt`:** Xóa bỏ `ManualPcDialog`, `PairPinDialog`, nút `+` trên thanh công cụ, toàn bộ hàm `pairAndSavePc()` dùng PIN, và ô nhập tay `tailscaleUrl` trong `EditPcDialog` (chỉ giữ đổi **Tên hiển thị** và **Biểu tượng PC**).
   - **Tối giản danh sách thiết bị (`PcFleetScreen.kt` + `LanScanner.kt`):** Không hiển thị danh sách PC chưa pair quét được trên Wi-Fi. Màn hình chỉ hiển thị **các PC đã pair bằng QR** cùng nút CTA nổi bật **"Quét mã QR để thêm PC"**. `LanScanner` chạy ngầm thuần túy để tự làm mới `lanUrl` cho những PC **đã từng pair** (đối chiếu đúng `pc_fingerprint` / `pc_node_id`) khi router đổi IP LAN động.
   - **Thuần QR v2 & Chọn ảnh QR từ thư viện (`QrPayloadParser.kt`, `QrScannerSheet.kt`):**
     - `QrPayloadParser.parse()` chỉ chấp nhận chuẩn `gravity://pair/v2?...`; nếu quét nhầm QR kiểu cũ (`http://...?pin=...`) hoặc QR lạ, hiển thị thông báo rõ ràng hướng dẫn mở bản PC mới để lấy QR `v2`.
     - Trong `QrScannerDialog` (`QrScannerSheet.kt`), bổ sung nút **"Chọn ảnh QR từ thư viện"** (`ActivityResultContracts.PickVisualMedia(ImageOnly)` -> decode bằng ZXing `BinaryBitmap` trên `Dispatchers.Default`) cho trường hợp người dùng chụp ảnh QR từ màn hình PC hoặc gửi qua chat bảo mật, vẫn kiểm tra chặt hạn `exp` `120s` và đối chiếu **SAS 6 ký tự** trên PC.
2. **Nâng cấp PC Setup Dashboard lên 100% QR `gravity://pair/v2` (`crates/setup/`, `crates/agent/`):**
   - Kết nối trực tiếp `gui.rs` + `setup_ui/index.html` vào hệ thống `PairV2Challenge` (`POST /api/pair/v2/start` nội bộ loopback):
     - Mặc định cửa sổ ghép đôi **ĐÓNG** khi không thao tác. Bấm nút **"Thêm thiết bị (QR 120s)"** -> sinh OTPT 256-bit RAM-only (`OsRng`), hiển thị QR `gravity://pair/v2?nid=...&sec=...&exp=...&lan=...&name=...` kèm đồng hồ đếm ngược `120s` (hết giờ tự thu hồi QR).
     - Ngay khi Android quét và gửi `PairHello` (qua Iroh `pair/1` hoặc LAN), PC Setup hiện hộp xác nhận nổi bật với **Tên thiết bị**, **Fingerprint Ed25519**, mã **SAS 6 ký tự (`XXX-XXX`)** trùng khớp 2 đầu, và 2 nút **[Chấp nhận]** / **[Từ chối]**.
   - **Xóa sạch PIN trên PC:** Gỡ bỏ hoàn toàn khối hiển thị PIN (`#pair-pin-val`, `#btn-copy-pin`, `#cfg-pin`, tab QR LAN/Tailscale cũ) khỏi `setup_ui/index.html`, `gui.rs` và `cli.rs`.
   - **Khóa vĩnh viễn `POST /api/pair` (`server/mod.rs`, `config.rs`):** Gỡ bỏ route ghép đôi bằng PIN (hoặc trả `410 Gone` kèm thông báo bắt buộc dùng `gravity://pair/v2` / PWA Magic-Link); bỏ `legacy_lan_pin_enabled` & sinh PIN mặc định trên cấu hình mới (`#[serde(default)]` vẫn đọc bình thường `config.json` nâng cấp từ `v2.4.0` mà không lỗi parse).
3. **Chuyển Web PWA (iOS / Trình duyệt) sang QR Magic-Link 1 Lần (`web_ui/*`, `server/auth_pwa.rs`):**
   - Xóa sạch ô nhập địa chỉ `#pair-url` và ô nhập PIN `#pair-pin` khỏi `pcSetup/assets/web_ui/index.html` & `app.js`.
   - Khi bấm **"Thêm iPhone / Web PWA (QR 120s)"** trên PC Setup (khi đã bật Tailscale Serve HTTPS hoặc mở trên LAN tin cậy), PC tạo mã QR chứa URL:
     `https://<pc>.<tailnet>.ts.net/#pair=<challenge_id>.<otpt_256bit_b64url>`
   - **Bảo mật Hash Fragment:** Mã bí mật nằm sau dấu `#` nên **tuyệt đối không gửi lên HTTP server log, proxy access log hay `Referer`**. Ngay khi `web_ui/app.js` khởi chạy:
     1. Trích xuất `#pair=` trong bộ nhớ RAM và gọi tức thì `history.replaceState(null, "", "/")` xóa dấu vết khỏi thanh địa chỉ trình duyệt.
     2. Gọi `POST /api/pair/pwa/exchange` gửi `challenge_id`, `proof = HMAC-SHA256(otpt, challenge_id)` và tên trình duyệt/thiết bị.
     3. Cả Web PWA và PC Setup cùng hiển thị mã **SAS 6 ký tự** -> người dùng bấm **[Chấp nhận]** trên PC -> PWA nhận scoped `access_token`/`refresh_token` lưu cục bộ và vào thẳng workspace.
     4. Nếu người dùng mở trực tiếp Web PWA mà chưa quét QR Magic-Link, giao diện chỉ hiện hướng dẫn mở Camera trên iPhone/trình duyệt để quét QR trên PC (0 ô nhập tay IP hay PIN).

---

### 6.5. Trụ cột E — Vá Selection Options, Tối giản Mobile UI (Gemini · ChatGPT · Claude) & Nâng cấp PC App bằng Native GPUI (Sprint 29)

1. **Vá Selection Options trùng lặp & lỗi hiển thị (PC + Android):**
   - **PC Backend (`acp_codec.rs` & `session_manager/mod.rs`):** Khử trùng lặp `choice_prompt` ngay trong `HistoryAccumulator` (upsert theo `call_id` hoặc fingerprint câu hỏi chuẩn hóa) khi replay `tool_call` / `tool_call_update`; đồng thời kiểm tra `replay_buffer` trong `SessionInner::emit_raw` để không phát lặp hay ghi đè trùng sự kiện `choice_prompt` y hệt nhau. Chuẩn hóa danh sách option (dedup không phân biệt hoa thường, giữ thứ tự).
   - **Android Parser & Store (`WsModels.kt`, `SessionStreamStore.kt`, `MultiPcCoordinator.kt`):** Hỗ trợ cả định dạng `string[]` (Antigravity) lẫn `{label, description}[]` + `multiSelect` (Claude Code `AskUserQuestion`); upsert trong `buildChatItemsFromEvents` & `handleWsEvent` theo `callId` và fingerprint nội dung để không nhân đôi thẻ lựa chọn.
   - **UI thẻ lựa chọn (`InteractiveChoiceCard`, `WorkspaceChatComponents.kt`, `ApprovalBannerCard.kt`, `SessionControlSheet.kt`):** Thay `FlowRow` pill khổng lồ bằng thẻ dọc full-width `RoundedCornerShape(16.dp)` đánh số tròn `1..N`, tách badge `(Recommended)` / `(Đề xuất)`, ô nhập *"Tùy chọn khác..."* thu gọn; tự động nhận diện danh sách `[1] / [2] / [3]` dạng markdown bullets ở cuối tin nhắn trợ lý thành nút chạm 1 lần (`InlineMarkdownChoiceBar`), tự ẩn `quickReplies` khi có `ChoicePrompt` chưa gửi, và dedup tùy chọn duyệt / dự án / model.

2. **Tối giản hóa Android Mobile UI (chuẩn Gemini · ChatGPT · Claude):**
   - **Bảng màu OLED Obsidian:** Nền `#0B0B0D`, surface `#16171A`, elevated `#202226`, hairline border `#2B2E36`, nút gửi tương phản cao `#F3F4F6` (ink `#0B0B0D`) và tinh chỉnh bảng màu sáng thanh thoát.
   - **Top Bar 3 phần thoáng gọn:** `Drawer` | selector `Model · Project · PC` rộng rãi (`weight(1f)`) | `New Chat` + nút `Tools Overflow` mở `WorkspaceToolsSheet` (Tìm trong chat, Focus Mode, Smart Run, Git Diff, Export `.md`) — triệt tiêu hoàn toàn lỗi bóp nghẹt tiêu đề `... v` trên màn hình hẹp `360dp`.
   - **Không gian đọc & nhập tối giản:** `EmptyNewChatHero` có ambient indigo glow nhẹ kiểu Gemini; `WorkspaceComposer` viên thuốc nổi `28dp` tối giản kiểu Claude; đệm đáy `LazyColumn` (`bottom = 64.dp`) để nút `Xuống cuối` không bao giờ đè chữ; thanh điều hướng viên thuốc nổi (`FloatingPillBottomNav`: `Chat · PC · Code · Hạn mức`) hiển thị tại các tab chính (`PCS`, `DIFF`, `USAGE`) và ẩn khi đang chat hoặc mở IME; `HistoryDrawer` bo phải `28dp` kèm footer Settings + New Chat gọn gàng; `SetupScreen` thẻ nhóm `22dp`.

3. **Nâng cấp PC Setup & Control App sang Native Rust GPUI (`gpui = "0.3.0"` + `gpui_platform = "0.3.0"`):**
   - Loại bỏ WebView2 (`tao`/`wry`) khỏi `pcSetup/crates/setup`, dựng giao diện GPU DirectX 11 / DirectWrite 100% Rust native (`src/ui/{mod,theme,app_state,qr_view,overview_view,projects_view,settings_view}.rs`).
   - Vẽ ma trận QR vector trực tiếp trên GPU từ `network::generate_qr_matrix` (0 phụ thuộc WebView2 Runtime).
   - Thực thi mọi lệnh quản trị (One-Click Setup, 3 AI CLI Engines, Projects, QR LAN/Tailscale/PWA HTTPS, Pause/Revoke, Tailscale Serve HTTPS, Startup/Gaming, GitHub Host Update, Preflight/Self-Tests/Export Report/Uninstall, VI/EN & Dark/Light) trên worker thread tách biệt qua channel bất đồng bộ không khóa khung hình GPUI.

---

### 6.6. Ma trận Kiểm chứng Giai đoạn 12 (`EC-99..EC-124`)

| Mã | Nhóm | Kịch bản kiểm thử | Tiêu chí Đạt Bắt buộc |
| :-: | :--- | :--- | :--- |
| **EC-99** | Focus S0ix | Bật Focus Mode trên laptop Windows 11 hỗ trợ Modern Standby (AoAc), để chạy không thao tác 30 phút trong khi chat & stream từ 4G | **0 ngắt kết nối**, `PowerCreateRequest` (`System/Execution/Display`) + `SetThreadExecutionState` giữ Agent & Wi-Fi/Iroh thông suốt; 0 lời gọi `SC_MONITORPOWER`. |
| **EC-100** | Focus Overlay | Bật Focus Mode (mặc định không che màn hình) rồi bấm bật **Màn hình đen (Black Overlay)** trên cấu hình 2 màn hình -> nhấn phím / di chuột | Mặc định màn hình PC vẫn hoạt động; bật Black Overlay che đen toàn bộ các màn hình không gây Sleep; sau `500ms` chạm phím/chuột tự thoát overlay tức thì và đồng bộ về Android. |
| **EC-101** | Focus Power | Laptop chạy pin tụt dưới `20%` hoặc bật Windows Wi-Fi power-saving khi Focus Mode đang bật | Telemetry (`GetSystemPowerStatus`, `AoAc`) trả `power_warnings` về Android & PC Dashboard cảnh báo rõ ràng, không ngắt phiên âm thầm. |
| **EC-102** | Portable Root | Giải nén gói `GravityRemote-PC-vX.Y.Z-win64-portable.zip` vào `D:\Tools\GravityRemote\` và chạy không cần cài đặt | Tự tạo đầy đủ `data/{host_status.json, config.json, pc_identity.dpapi, tokens.dpapi, history_index.db, sessions/, webview2/, logs/}` ngay cạnh `GravityRemote.exe`; **0 ghi** vào `%LOCALAPPDATA%` hay Registry ARP; WebView2 không đẻ `*.WebView2` ngoài `data/`. |
| **EC-103** | Portable Guard | Giải nén vào thư mục chỉ đọc (`C:\Program Files\GravityRemote`) hoặc di chuyển cả thư mục portable sang ổ `E:\` rồi bật lại | Thư mục chỉ đọc báo lỗi quyền ghi rõ ràng khi khởi chạy; khi dời sang `E:\`, Task `GravityRemoteAgent` tự cập nhật đường dẫn mới và `host_status.json` phản ánh đúng `portable_dir`. |
| **EC-104** | Portable DPAPI | Copy toàn bộ thư mục portable (kèm `data/`) sang máy PC khác hoặc tài khoản Windows User khác | Phát hiện lỗi giải mã DPAPI -> di chuyển file cũ sang `data/logs/dpapi_migrated_<ts>/`, tạo `pc_identity.dpapi` mới, giữ nguyên `config.json` + `sessions/` + `history_index.db`, báo yêu cầu quét lại QR. |
| **EC-105** | Portable Zip Upd | Kích hoạt Self-Update từ Android/PC khi có bản ZIP mới trên GitHub; thử kiểm thử file `.zip` giả mạo có entry `../../evil.exe` hoặc sai chữ ký | Chặn 100% Zip-Slip, symlink, sai SHA-256 / Ed25519; gói hợp lệ thay đúng `GravityRemote.exe` bằng `rename_retrying` (có rollback `.bak`), **giữ nguyên 100% `data/`**, tự khởi động lại và cập nhật `host_status.json`. |
| **EC-106** | Zero Mobile DB | Nâng cấp Android từ bản `v2.4.0` có sẵn `filesDir/gravity_conversations/`, mở app lúc tất cả PC tắt | Xóa sạch `gravity_conversations/`, không đọc/ghi cache lịch sử tin nhắn trên đĩa; chỉ giữ profile PC + con trỏ scope; khi PC offline hiện màn hình Offline + Thử lại & WoL. |
| **EC-107** | Claude & Codex | Mở lại cuộc trò chuyện cũ của **Claude Code** và **OpenAI Codex** tạo trực tiếp từ Terminal nhiều ngày trước | Đọc đầy đủ text, thinking, tool calls & inline diff từ JSONL gốc (0 subprocess); `POST /api/conversations/{id}/open` nạp xong trước khi trả về -> **0 màn hình trống**. |
| **EC-108** | Long History | Mở cuộc trò chuyện dài >1.000 events trên cả 3 CLI rồi cuộn ngược lên đầu | Trang đầu tải tức thì `80` sự kiện mới nhất; cuộn lên nạp thêm qua `GET /api/conversations/{id}/messages?before_seq=...` không mất đầu hội thoại (không bị cắt bởi `replay_buffer` 200). |
| **EC-109** | Canonical ID | Mở lại cùng 1 hội thoại từ Notification, Search, Quick Switcher và Drawer sau khi restart Agent nhiều lần | `HistoryStore` ánh xạ nhất quán `legacy_id -> canonical_id` -> **0 lỗi `404`** và **0 nhân đôi dòng** trong lịch sử. |
| **EC-110** | Old Chat Trust | Mở 1 cuộc trò chuyện cũ nằm ngoài `allowed_roots` và 1 cuộc trò chuyện có thư mục đã bị xóa | Ngoài `allowed_roots`: xem đủ lịch sử + nút 1 chạm **"Tin cậy thư mục & Tiếp tục chat"**; thư mục đã xóa: xem đủ lịch sử ở chế độ *Chỉ đọc* rõ lý do. |
| **EC-111** | Resume Fallback | Mở chat rất cũ bị CLI gốc từ chối `session/load` / `--resume` / `thread/resume` | Giữ nguyên toàn bộ lịch sử đọc được trên màn hình + hiện nút 1 chạm **"Tiếp tục bằng phiên nối ngữ cảnh"** tạo phiên mới mang ngữ cảnh nối liền mạch. |
| **EC-112** | Live 2-Way Sync | Đang mở phiên trên màn hình Android -> gõ prompt và nhận trả lời ngay trên PC Desktop / Terminal CLI | `watcher.rs` live-tail phần byte mới trong `< 1s`, gán `event_seq`, chống lặp `PromptMirror` -> hiển thị ngay trên Android đúng thứ tự. |
| **EC-113** | Zero Manual UI | Kiểm tra toàn bộ `PcFleetScreen`, `EditPcDialog`, `Setup UI`, `Web PWA` và gọi `POST /api/pair` | Không còn nút `+`, `ManualPcDialog`, `PairPinDialog`, ô Tailscale URL, ô PIN; `POST /api/pair` trả `410 Gone`; LAN scan không hiện PC lạ chưa pair (chỉ cập nhật ngầm LAN IP cho PC đã pair). |
| **EC-114** | QR v2 & Photo | Mở PC Setup bấm *"Thêm thiết bị (QR 120s)"*, chọn ảnh QR từ thư viện ảnh Android, đối chiếu SAS -> bấm *Chấp nhận*; thử quét ảnh QR quá hạn 120s hoặc QR legacy | Ảnh QR hợp lệ giải mã & hiển thị đúng mã SAS `XXX-XXX` 2 đầu; ảnh hết hạn 120s hoặc QR legacy bị từ chối với thông báo hướng dẫn rõ. |
| **EC-115** | PWA Magic-Link | Bấm *"Thêm iPhone / Web PWA (QR 120s)"*, mở link `#pair=<challenge>.<otpt>` trên Safari iPhone -> đối chiếu SAS & Chấp nhận | Hash `#pair=` được `app.js` xóa khỏi URL ngay khi nạp (`history.replaceState`), không lọt server log/Referer; đối chiếu SAS + bấm Chấp nhận cấp scoped token vào thẳng PWA. |
| **EC-116** | Legacy Migration | Nâng cấp từ PC `v2.4.0` (đang có `config.json` chứa `legacy_lan_pin_enabled` tại `%LOCALAPPDATA%\GravityRemote`) sang bản Portable `v2.5.0` | `config.json` cũ được parse an toàn không lỗi; Dashboard gợi ý sao chép 1 chạm dữ liệu sang `data/` giữ nguyên project, token & lịch sử phiên. |
| **EC-117** | Choice Dedup | `tool_call` + `tool_call_update` của `ask_question` / `AskUserQuestion` (kèm định dạng `{label, description}`) phát lặp trên ACP | PC `HistoryAccumulator`/`emit_raw` và Android `SessionStreamStore`/`MultiPcCoordinator` hợp nhất thành **đúng 1** `ChoicePrompt`, không trùng option. |
| **EC-118** | Choice Layout | Mở `ChoicePrompt` với các tùy chọn dài 4–5 dòng có gắn nhãn `(Recommended)` hoặc `(Đề xuất)` | `InteractiveChoiceCard` hiển thị thẻ dọc full-width đánh số `1..N`, tách badge đề xuất rõ ràng, không vỡ pill; `quickReplies` tự ẩn khi Choice chưa gửi. |
| **EC-119** | Markdown Choices | Tin nhắn trợ lý kết thúc bằng danh sách lựa chọn markdown `• [1] ... • [2] ... • [3] ...` không kèm `ChoicePrompt` | Tự render thẻ chọn nhanh `InlineMarkdownChoiceBar` ngay bên dưới để chạm 1 lần gửi câu trả lời (không trùng lặp nếu đã có `ChoicePrompt`). |
| **EC-120** | Top Bar 360dp | Mở Workspace Chat trên màn hình hẹp `360dp` khi nối PC & mở nhiều công cụ | Top Bar chỉ giữ 3 thành phần (`Drawer`, `Model · Project · PC`, `New Chat` + `Tools Overflow`), tên model/dự án không bị bóp thành `... v`; Search/Focus/SmartRun/Diff/Export nằm trong `WorkspaceToolsSheet`. |
| **EC-121** | Scroll & Pill Nav | Cuộn lên giữa hội thoại dài có nút `Xuống cuối`, và chuyển tab `PCS`/`DIFF`/`USAGE` | `LazyColumn` có `bottom = 64.dp` nên `Xuống cuối` không đè dòng chữ cuối; thanh viên thuốc nổi (`FloatingPillBottomNav`) hiển thị tại tab chính và ẩn khi chat/IME. |
| **EC-122** | Sheet & Banner Dedup | PC trả về danh sách option duyệt, dự án hoặc model có bản sao trùng ID/tên | `ApprovalBannerCard` và `SessionControlSheet` khử trùng lặp hoàn toàn (0 dòng lặp). |
| **EC-123** | Native GPUI PC | Khởi chạy `gravity-remote-setup` trên Windows (kể cả khi gỡ WebView2 Runtime) | Cửa sổ GPUI DirectX 11 mở tức thì không cần WebView2, vẽ QR vector sắc nét từ `generate_qr_matrix`, chuyển VI/EN & Dark/Light mượt 60fps. |
| **EC-124** | GPUI Async Worker | Kích hoạt One-Click Setup, Refresh 3 CLI, Tailscale Serve, Check Update, Self-Tests trong GPUI | Toàn bộ tác vụ chạy trên worker thread qua channel; UI phản hồi mượt, 0 đóng băng khung hình. |

---

### 6.7. Lộ trình Triển khai Giai đoạn 12 (`Sprint 26 – Sprint 29`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 26 (P0) — Focus Mode Chống S0ix Sleep & Host PC 100% Portable ZIP** | Thay `SC_MONITORPOWER` trong `win.rs` bằng `FocusPowerGuard` v2 (`PowerCreateRequest` + `SetThreadExecutionState` + heartbeat 45s) + Black Screen Overlay Win32 đa màn hình (`500ms` grace) + Power Telemetry (`AoAc`, cảnh báo pin `< 20%`); cập nhật `host_control.rs`, `PcFleetScreen.kt` (mặc định Focus không tắt màn hình, nút Overlay riêng); chuyển toàn bộ đường dẫn `config.rs`/`startup.rs` sang Portable `<exe_dir>/data/`, thêm `host_status.json`, cô lập WebView2 vào `data/webview2/`, write-preflight, DPAPI cross-machine recovery, legacy migration 1 chạm, hợp nhất 1 binary `GravityRemote.exe`, In-Place Portable ZIP Self-Update (chống Zip-Slip + Ed25519 + rollback `.bak`), và cập nhật `.github/workflows/release.yml` + `build_release.ps1` chỉ phát hành `.zip`. | `pcSetup/crates/core/src/{win.rs, config.rs, startup.rs, updater.rs, diagnostics.rs}`, `pcSetup/crates/agent/src/{main.rs, tray.rs, session_manager/mod.rs, server/host_control.rs}`, `pcSetup/crates/setup/{Cargo.toml, build.rs, src/{main.rs, gui.rs, cli.rs, installer.rs}}`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/build_release.ps1`, `.github/workflows/release.yml`, `mobileSetup/.../{ApiModels.kt, GravityApiClient.kt, MultiPcCoordinator.kt, PcFleetScreen.kt}` | `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 cảnh báo) + `cargo test --workspace --locked` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-99..EC-105, EC-116** (Zip-Slip tests, `host_status.json` atomic write, `FocusPowerGuard` zero-`SC_MONITORPOWER`, release ZIP workflow dry check). |
| **Sprint 27 (P0) — PC-Authoritative Canonical History & Live 2-Way Sync** | Xây `history_store.rs` (`data/history_index.db` SQLite WAL + `canonical_id`/alias resolver), thêm `load_claude_jsonl_messages()` & `load_codex_jsonl_messages()` (0 subprocess) và hợp nhất bộ đọc AGY; chuyển `open_conversation` sang pre-hydrated synchronous load + `access_mode` (`ready`/`needs_trust`/`read_only`) + `POST /api/projects/trust-from-conversation/{id}` + `POST /api/conversations/{id}/continue-context` + API phân trang cursor `GET /api/conversations/{id}/messages`; nâng cấp `watcher.rs` với Incremental Byte-Offset Tailer đẩy `history_sync_delta` (`< 1s`) qua `ws.rs` (`after_seq`/`sync_revision`); xóa bỏ `ConversationCacheRepository.kt` + dọn `filesDir/gravity_conversations/`, chuyển Android sang RAM-Only + phân trang cuộn ngược + màn hình Offline WoL. | `pcSetup/crates/core/src/{acp.rs, providers/{claude.rs, codex.rs, mod.rs}}`, `pcSetup/crates/agent/src/{history_store.rs, watcher.rs, session_manager/{mod.rs, acp_loop.rs, provider_loops.rs}, server/{mod.rs, history.rs, projects.rs, ws.rs}}`, `pcSetup/assets/web_ui/app.js`, `mobileSetup/.../{AppPreferencesRepository.kt, ApiModels.kt, WsModels.kt, GravityApiClient.kt, MultiPcCoordinator.kt, HistoryDrawer.kt, WorkspaceScreen.kt}` (và xóa `ConversationCacheRepository.kt`) | `cargo test --workspace --locked` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-106..EC-112** (Claude/Codex JSONL full replay tests, cursor pagination >1.000 events, `needs_trust` & `continue-context`, incremental watcher live-tail không lặp `PromptMirror`, dọn cache đĩa Android). |
| **Sprint 28 (P0–P1) — Loại bỏ 100% Kết nối Nhập tay, Thuần QR v2 & PWA QR Magic-Link** | Xóa `ManualPcDialog`, `PairPinDialog`, nút `+`, `pairAndSavePc`, ô Tailscale trong `EditPcDialog`, và danh sách LAN scan PC chưa pair khỏi Android (`LanScanner.kt` chỉ cập nhật ngầm LAN IP cho PC đã pair); siết `QrPayloadParser.kt` chỉ nhận `gravity://pair/v2`, thêm chọn ảnh QR từ thư viện (`PickVisualMedia` + ZXing) vào `QrScannerSheet.kt`; nối PC Setup (`gui.rs` + `setup_ui/index.html`) 100% với `PairV2Challenge` (120s OTPT + SAS 6 ký tự + Chấp nhận/Từ chối) và xóa sạch hiển thị/cấu hình PIN 6 số; khóa `POST /api/pair` (`410 Gone`) & bỏ `legacy_lan_pin_enabled` trên cấu hình mới; thay `#pair-pin` của Web PWA (`web_ui/*`, `server/auth_pwa.rs`) bằng **1-Time QR Magic-Link `#pair=`** + `history.replaceState` + SAS 6 ký tự. | `pcSetup/crates/core/src/config.rs`, `pcSetup/crates/agent/src/{auth.rs, server/{mod.rs, auth_pwa.rs}}`, `pcSetup/crates/setup/src/{gui.rs, cli.rs}`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/assets/web_ui/{index.html, app.js, style.css}`, `mobileSetup/.../{QrPayloadParser.kt, QrScannerSheet.kt, LanScanner.kt, MultiPcCoordinator.kt, PcFleetScreen.kt, WorkspaceScreen.kt, AppStrings.kt}` | `node --check` (`web_ui/app.js`) + `cargo clippy --workspace --all-targets --locked -- -D warnings` + `cargo test --workspace --locked` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-113..EC-115** (0 UI/endpoint nhập tay, `POST /api/pair` trả `410`, QR v2 từ ảnh thư viện, PWA `#pair=` xóa hash & SAS). |
| **Sprint 29 (P0–P1) — Vá Selection Options, Tối giản Mobile UI (Gemini · ChatGPT · Claude) & Native GPUI PC App** | Khử trùng lặp `choice_prompt` ở `acp_codec.rs`/`session_manager/mod.rs` và `WsModels.kt`/`SessionStreamStore.kt`/`MultiPcCoordinator.kt`; thiết kế lại `InteractiveChoiceCard` thẻ dọc `16dp` đánh số `1..N` + `(Recommended)` badge + `InlineMarkdownChoiceBar` cho `[1]/[2]/[3]`; dedup `ApprovalBannerCard` & `SessionControlSheet`; tối giản Android UI (`Theme.kt` OLED Obsidian `#0B0B0D`, Top Bar 3 phần + `WorkspaceToolsSheet`, `EmptyNewChatHero`, `WorkspaceComposer`, `FloatingPillBottomNav`, `HistoryDrawer` `28dp`, `SetupScreen` `22dp`, thêm `bottom = 64.dp` tránh `Xuống cuối` đè chữ); nâng cấp PC Setup (`pcSetup/crates/setup`) sang 100% **Native Rust GPUI (`0.3.0`)** + QR vector từ `network::generate_qr_matrix`. | `pcSetup/crates/agent/src/session_manager/{acp_codec.rs, mod.rs}`, `pcSetup/crates/core/src/network.rs`, `pcSetup/crates/setup/{Cargo.toml, src/{main.rs, gui.rs, ui/*}}`, `mobileSetup/.../{WsModels.kt, SessionStreamStore.kt, MultiPcCoordinator.kt, Theme.kt, RichChatComponents.kt, ApprovalBannerCard.kt, SessionControlSheet.kt, WorkspaceScreen.kt, WorkspaceChatComponents.kt, WorkspaceComposer.kt, HistoryDrawer.kt, SetupScreen.kt, MainActivity.kt}`, `mobileSetup/app/src/test/java/com/gravity/remote/Sprint29UiAndChoiceDedupTest.kt` | `cargo clippy --workspace --all-targets -- -D warnings` + `cargo test --workspace` + `cargo build -p gravity-remote-setup` + `./gradlew testDebugUnitTest assembleDebug` pass 100%; vượt qua **EC-117..EC-124**. |

---

## 7. Giai đoạn 13 — Xoay trục Chiến lược: Cross-Vendor AI Workstation Cockpit (`v3.0.0` · Sprint 30–33)

> **Lý do xoay trục (21/12/2026):** Google đã phát hành **Google Antigravity Mobile** chính chủ (Android 14+ / iOS 26+, miễn phí, Remote Agents cloud, push gốc, diff & Google Workspace plugins). Nếu tiếp tục định vị là *"app remote control cho Antigravity"*, Gravity Remote sẽ bị đào thải.
>
> **Định vị lõi mới (Phương án A):** **Cross-Vendor AI Workstation Cockpit** — *"One Cockpit. Every AI CLI. Zero Cloud Lock-in."* (Giữ tên thương hiệu `Gravity Remote` / `com.gravity.remote` để bảo toàn signing & updater, thay đổi toàn bộ positioning, mặc định trung lập & kiến trúc điều hướng).

### 7.1. Nguyên tắc Cắt – Giữ – Đánh gấp đôi
- **Cắt / Dừng ngay:** Không cạnh tranh Remote Agents cloud hay Workspace plugins (Gmail/Docs/Sheets); đóng băng tính năng trang trí chat sau `Sprint 29`; gỡ vị trí độc tôn của `Antigravity` trong copy, onboarding và runtime default resolution; giữ kỷ luật **Windows-First** ở `v3.0`.
- **Giữ nguyên:** Rust native + GPUI DX11 + Portable ZIP + Ed25519 Auto-Updater; Zero-Trust `gravity://pair/v2` + SAS + Embedded Iroh E2EE + Zero-Payload Push + Server-Side Danger Clamp; Focus Mode Anti-S0ix + Gaming Mode + WoL + `minSdk 26`.
- **Đánh gấp đôi:** **Quota-Aware Multi-CLI Failover**, **Worktree Arena (đua 2–3 CLI song song)**, **Workstation Ops lên mặt tiền** (Files `/tree`+`/file`, PowerShell OSC 133, Git/Hunk Commit, Smart Run, Schedules), và **Sidekick Coexistence** với app Antigravity chính chủ.

### 7.2. Lộ trình Triển khai Giai đoạn 13 (`Sprint 30 – Sprint 33` · `EC-125..EC-136`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 30 (P0) — Tái định vị, Trung lập hóa Default Provider & Cockpit Copy/Nav** *(Đã xong ✅)* | Cập nhật `README.md`, `README.vi.md`, `PLAN.md` kèm bảng so sánh trung thực vs Google Antigravity Mobile; thêm `ProviderRegistry::resolve_effective_default()` & trả `effective_default_provider` trên `/api/health` và `/api/providers` (giữ nguyên serde `default_provider` cho tương thích ngược `EC-56`); cập nhật `SmartStartupResolver.kt` ưu tiên `effectiveDefaultProvider`; trung lập hóa toàn bộ UI copy (`AppStrings.kt`, `web_ui/index.html`, `web_ui/app.js`, GPUI `setup/src/ui/`); đưa lối tắt **Workstation Ops** (Smart Run, Git/Code, Đổi dự án) lên mặt tiền `EmptyNewChatHero`. | `README.md`, `README.vi.md`, `PLAN.md`, `pcSetup/crates/core/src/providers/registry.rs`, `pcSetup/crates/agent/src/server/{mod.rs, providers.rs}`, `pcSetup/crates/setup/src/ui/{mod.rs, overview_view.rs}`, `pcSetup/assets/web_ui/{index.html, app.js}`, `mobileSetup/.../{ApiModels.kt, SmartStartupResolver.kt, AppStrings.kt, WorkspaceChatComponents.kt, WorkspaceScreen.kt}` | `node --check`, compile Kotlin & unit tests `Sprint30CockpitPivotTest` / `test_ec125` (`EC-125..EC-127`). |
| **Sprint 31 (P0) — Quota-Aware Smart Failover, Dọn Copy & Generic ACP/BYOK Registry** *(Đã xong ✅)* | Dọn sạch copy *"Antigravity"* đơn hãng còn sót ở `AppStrings.kt` (project sync VI/EN), `web_ui/app.js` (`providerMeta` trung lập cho custom provider + fallback pill) và GPUI (`projects_view.rs`, `app_state.rs`); thêm `classify_quota_or_rate_limit_error()` + `recommend_failover_target()` (`stats.rs`), `QuotaFailoverResolver.kt`, banner **1-Tap Switch** trong `WorkspaceStatusBanners` (`handoffActiveSession`), `pickFailoverTarget()` trên PWA; thêm `custom.rs` (`data/custom_providers.json` validator HTTPS/loopback + reserved IDs) và trả `custom_providers` + `failover_hint` trên `GET /api/providers`. | `pcSetup/crates/core/src/providers/{custom.rs, mod.rs}`, `pcSetup/crates/agent/src/{stats.rs, server/providers.rs}`, `pcSetup/crates/setup/src/ui/{projects_view.rs, app_state.rs}`, `pcSetup/assets/web_ui/app.js`, `mobileSetup/.../{QuotaFailoverResolver.kt, AppStrings.kt, WorkspaceScreen.kt, Sprint31FailoverAndCleanupTest.kt}` | `node --check`, compile Kotlin & unit tests `Sprint31FailoverAndCleanupTest` / `test_ec128` / `test_ec130` (`EC-128..EC-130`). |
| **Sprint 32 (P1) — Worktree Arena (Đua 2–3 CLI Song Song)** *(Đã xong ✅)* | Thêm `arena.rs` & `server/arena.rs` (`GET /api/arena`, `POST /api/arena/start`, `GET/DELETE /api/arena/{id}`, `POST /api/arena/{id}/pick`): tạo `N` Git Worktree cô lập qua `create_session_with_options`, đo `files_changed` / `insertions` / `deletions` / `merge_clean` dry-run, merge nhánh thắng & prune nhánh thua; Android thêm `ArenaSheet.kt`, Arena DTOs & `GravityApiClient` methods; PWA thêm helpers `startArenaRun` / `getArenaRun` / `pickArenaWinner` / `cancelArenaRun`. | `pcSetup/crates/agent/src/{arena.rs, lib.rs, server/{arena.rs, mod.rs}}`, `pcSetup/assets/web_ui/app.js`, `mobileSetup/.../{ApiModels.kt, GravityApiClient.kt, MultiPcCoordinator.kt, ArenaSheet.kt, WorkspaceScreen.kt}` | `node --check`, compile Kotlin & unit tests `test_ec131_arena_validation_and_diff_stats` / `Sprint32And33CockpitTest` (`EC-131..EC-133`). |
| **Sprint 33 (P1) — Mobile File Explorer, Remote MCP Studio & Cockpit Launch** *(Đã xong ✅)* | Thêm `FileExplorerSheet.kt` nối `GET /api/projects/{id}/tree` & `/file` sẵn có (lọc tìm kiếm thư mục trước + xem monospace + 1 chạm *Đưa vào prompt*); thêm `McpStudioSheet.kt` xem MCP servers, `AGENTS.md`, skills & duyệt `.mcp.json` kèm `StepUpReason.UNTRUSTED_MCP`; đưa lối tắt **Arena · Tệp · Smart Run · Git / Diff · Dự án** lên mặt tiền `EmptyNewChatHero` & `WorkspaceToolsSheet`. | `mobileSetup/.../ui/screens/{FileExplorerSheet.kt, McpStudioSheet.kt, WorkspaceChatComponents.kt, WorkspaceScreen.kt, Sprint32And33CockpitTest.kt}` | Compile Kotlin & unit tests `filterFileTreeEntries` (`EC-134..EC-136`). |

### 7.3. Chỉ số Chứng minh Giá trị (Kill Metrics sau 30–60 ngày)
1. **≥ 70%** phiên mở app hàng tuần dùng tính năng Google không có (Terminal, Git/Worktree, File Tree, Smart Run, Non-AGY CLI, Arena, Schedules).
2. **≥ 3–5 lần/tuần** dùng Multi-CLI Handoff / Quota Failover / Arena trong công việc thật.
3. **> 98%** kết nối `LAN/Iroh` thành công, không treo `Connecting...`.
4. Nếu không đạt sau 60 ngày → thu gọn về **Pure Workstation Ops Companion**.

---

## 8. Nguyên tắc Kiến trúc Loại trừ Có Chủ đích (Out-of-Scope Guardrails)

Để giữ vững triết lý cốt lõi của **Gravity Remote** (*Rust PC Agent siêu nhẹ, Zero-Lag Gaming Mode, Zero-Server E2EE, tối ưu cho Mobile*), các hướng mở rộng sau **cố ý không đưa vào lộ trình lõi**:
1. **Không nhúng Embedded Chromium Browser CDP hay Remote Desktop Computer-Use (chiếm chuột/bàn phím Windows):** Đi ngược mục tiêu Zero-Lag/nhẹ RAM và mở rộng bề mặt rủi ro RCE không cần thiết trên máy cá nhân; thay vào đó dùng **Smart Run Service URL** + **Tailscale/Iroh** khi cần mở preview web.
2. **Không phụ thuộc Cloud Bridge của riêng một hãng AI (như Hosted Remote Control của riêng Claude):** Kênh remote chính luôn là **LAN Direct + Embedded Iroh E2EE** tự chủ 100%, phục vụ bình đẳng cả 3 CLI (`Antigravity` + `Claude Code` + `Codex`) không cần server trung gian.
3. **Không dùng Electron / Node runtime trên PC Agent & Setup:** Toàn bộ PC Host (kể cả PC Agent lẫn PC Setup & Control UI) là 100% **Rust native** (Win32 API, DPAPI, `ProcessJobObject`, `rusqlite`, `iroh`, và **GPUI DirectX 11 / DirectWrite** thay thế WebView2) nhằm duy trì mức tiêu thụ RAM/CPU nền gần 0% và 0 cửa sổ console nhấp nháy.
4. **Không lưu lịch sử chat cục bộ trên di động & không hỗ trợ kết nối nhập tay/PIN tĩnh:** Toàn bộ lịch sử trò chuyện chỉ lưu ở PC (`data/`) và đồng bộ về điện thoại/PWA theo yêu cầu; toàn bộ ghép đôi chỉ dùng mã QR mật mã (`gravity://pair/v2` cho Android và 1-time `#pair=` Magic-Link cho PWA) nhằm triệt tiêu lệch dữ liệu và bề mặt tấn công brute-force PIN/URL.
