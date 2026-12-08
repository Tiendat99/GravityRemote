# KẾ HOẠCH TỐI ƯU & MỞ RỘNG DỰ ÁN: **REMOTE-ANTIGRAVITY (GRAVITY REMOTE v2)**

> **Trạng thái hiện tại (`v2.0.0` Đã phát hành — Hoàn tất toàn bộ Giai đoạn 7 / `Sprint 13–15` + Remote Host Self-Update & Focus Mode · Sẵn sàng cho `Sprint 16`):**
> - **Repository chính thức (`Tiendat99/GravityRemote`):** Đã hoàn tất `v1.0.0 → v2.0.0` (bao gồm toàn bộ **Giai đoạn 7 / `Sprint 13–15`**: Đa CLI Provider `Antigravity` + `Claude Code` + `OpenAI Codex`, Guided Setup Dashboard, Session Handoff, Sub-Account 2 tầng `PC -> CLI`, Deterministic Smart Startup, **Remote Host Self-Update từ GitHub Releases** & **Windows Focus Mode**), CI/CD GitHub Actions (`pc-ci.yml`, `android-ci.yml`, `release.yml`), bộ kiểm thử tự động (`cargo test --workspace --locked`: **51/51 đạt**, `cargo clippy --workspace --all-targets -- -D warnings`: **0 cảnh báo**; `gradlew testDebugUnitTest` với JDK 21: **67/67 đạt**) và phát hành OTA qua GitHub Releases.
> - **PC (`pcSetup/` — Rust Workspace):**
>   - `crates/core`: `i18n.rs`, `updater.rs`, `diagnostics.rs` (kèm trạng thái 3 CLI `providers`), `config.rs` (`default_provider`, `providers`, `max_live_sessions` alias, `default_provider` trên project), `win.rs` (`ProcessJobObject` + `SingleInstanceGuard` + `SHQueryUserNotificationState` + Win32 native Registry PATH reader không dùng PowerShell + **`FocusPowerGuard` thread-affine `SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)` & `SC_MONITORPOWER` + `ProcessPriorityMode`**), `network.rs` (Win32 `GetAdaptersAddresses`), `acp.rs` (**đọc trực tiếp `conversation_summaries.db` qua `rusqlite` in-process < 3ms, 0 subprocess**), `agy.rs`, và đầy đủ tầng **`providers/{mod,antigravity,claude,codex,registry}.rs`** (`ProviderId`, `ProviderEvent`, `ProviderDriver`, `ProviderRegistry`, `ClaudeProcess` stream-json hai chiều, `CodexAppServerProcess` JSON-RPC 2.0 + fallback `codex exec --json`, đọc lịch sử 0-subprocess và quét capabilities cho cả 3 CLI).
>   - `crates/agent`: Axum HTTP/WS đã mô-đun hóa (`server/{mod,projects,providers,host_control,ws,media,tasks}.rs`) với `GET /api/providers`, `POST /api/providers/{id}/refresh`, `POST /api/sessions/{id}/handoff`, **`GET/POST /api/focus-mode`, `POST /api/focus-mode/display-off`, `GET /api/host/update`, `POST /api/host/update/apply`**, mở rộng `/api/health`, `/api/models`, `/api/usage`, `/api/conversations`, `/api/projects/{id}/capabilities?provider=...`, `/api/sessions` và `/ws/events`; `session_manager/{mod,acp_loop,acp_codec,provider_loops}.rs` chạy đồng thời cả 3 CLI dùng chung `ReplayBuffer` + JSONL + `PendingApproval` + LRU Reaper + Gaming Mode / **Focus Mode** + `create_handoff_session`; `watcher.rs` theo dõi cả `~/.gemini/antigravity*`, `~/.claude/projects` và `~/.codex/sessions` (tự tạm dừng quét nền khi Gaming/Focus Mode); `tray.rs` hiển thị phân rã phiên theo engine + nút **Focus Mode** + nút **Desktop Handoff** mở Terminal tại project gần nhất.
>   - `crates/setup`: WebView2 Dashboard VI/EN 3 trang + thẻ **AI CLI Engines** (3 CLI Auto-Detect, bật/tắt, Guided Install/Login mở PowerShell với lệnh chính chủ, "Xác minh & Đồng bộ" không cần restart Agent) + quét project hợp nhất 3 CLI 0-subprocess + Loading Spinner/Toast + nâng cấp in-place.
> - **Mobile (`mobileSetup/` — Native Kotlin + Jetpack Compose):**
>   - Ứng dụng `Gravity Remote` (`com.gravity.remote`) song ngữ VI/EN, **Chat Engine AST thế hệ mới** (`org.jetbrains:markdown:0.7.3` + Incremental Cache + Streaming Closure Buffer + `parseSafe()` fallback + 2-pass Table + oversized table guard + Nested Lists + **100% Native Pure-Compose LaTeX & Mermaid** tại `MathMermaidViews.kt` + `<details>`).
>   - **Đa CLI Sub-Account 2 tầng & Smart Startup (`v2.0.0`):** `AiProvider` (`AGY`/`CLD`/`CDX`) với bảng màu WCAG AA Light/Dark (`Theme.kt`), `CliAccountKey`, bộ chuyển Sub-Account 2 tầng + bộ lọc *"Tất cả CLI"* trong `HistoryDrawer.kt`, Context Ribbon + **Smart Startup Banner** (`SmartStartupResolver.kt`, grace window `1.5s`, Soft Auto-Switch không ghi đè `lastActivePcId`, Anti-Surprise chip khi PC cũ online lại) trong `WorkspaceScreen.kt`, chọn Reasoning Effort + nút **Handoff** sang CLI khác trong `SessionControlSheet.kt`, và Deep-Link đính `EXTRA_PROVIDER_ID` (`ApprovalNotifier.kt`, `MainActivity.kt`).
>   - **Media Pro:** Coil 3 RAM/Disk cache (`GravityMediaLoader`) + Lightbox Pro + Camera full-res EXIF + Multi-Pick (`PickMultipleVisualMedia`).
>   - **UX & An toàn:** Bottom-anchor auto-scroll, scoped Flows, serialized `HistoryReplace`, Long-Press Sheet + Select Text, Search `1/N`, Queue song song nút Stop, Approval retry-safe, WS backoff 30s, **fail-closed `CryptoTokenVault.kt`** + `dataExtractionRules`, Nav Bar thông minh, `WorkspaceSessionState` + Deep-Link, Terminal ANSI, Khóa Sinh trắc học, Home Screen Widget, và tách gọn các module lớn (`WorkspaceScreen.kt` / `WorkspaceComposer.kt` / `WorkspaceChatComponents.kt`, `MultiPcCoordinator.kt` + domain stores).
> - **Lịch sử triển khai `v1.0.0 → v1.5.1` (Giai đoạn 1–6 / `Sprint 1–12`):** Được lưu trữ đầy đủ tại [docs/PLAN_ARCHIVE_V1.md](./docs/PLAN_ARCHIVE_V1.md).
>
> **Nợ kỹ thuật nhỏ còn lại cần giải quyết trong lộ trình sắp tới:**
> 1. ~~`acp.rs::list_all_acp_conversations` spawn 2 tiến trình `agy acp --stdio`~~ → **ĐÃ XỬ LÝ XONG ở Sprint 13** (chuyển sang đọc trực tiếp SQLite `conversation_summaries.db` in-process `< 3ms`, 0 subprocess; thay `read_process_path_from_registry()` từ PowerShell sang Win32 Registry API).
> 2. `web_ui/app.js` vẫn dùng `.innerHTML` ở ~15 vị trí (kể cả nội dung Markdown AI) → **Ưu tiên xử lý DOM-safe + Strict CSP sớm ngay từ Sprint 16** (cùng Security Hardening) thay vì chờ tới Sprint 19.

---

## Tổng quan Lộ trình Tiếp theo (3 Giai đoạn · `Sprint 13 → Sprint 20` · `EC-43 → EC-79`)

| Phiên bản | Giai đoạn | Sprint | Trọng tâm chính | Phạm vi Edge Cases |
| :--- | :--- | :---: | :--- | :---: |
| **`v1.4.0`** *(Đã xong)* | Giai đoạn 1–5 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 1–9` | Nền tảng PC + Android, Zero-Lag Gaming Mode, Auto-Sync, State Restore, Deep-Link, Rich Chat v1, Spinner, Task Terminal, Biometric, Widget. | `EC-01..EC-27` |
| **`v1.5.1`** *(Đã xong)* | Giai đoạn 6 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 10–12` | Vá 21 lỗi Mobile, Chat Engine AST + Pure-Compose LaTeX/Mermaid + `<details>` + Resilience guards (`v1.5.1`), Coil 3 + Camera full-res, fail-closed `CryptoTokenVault.kt`, dọn dẹp & mô-đun hóa mã nguồn (`33/33` Rust + `56/56` Android tests đạt). | `EC-28..EC-42` |
| **`v2.0.0`** *(Đã xong)* | **Giai đoạn 7 (Mục 1)** | `Sprint 13–15` ✅ | Đa CLI Provider (`Antigravity` + `Claude Code` + `Codex`), cắt spawn `list_all_acp_conversations`, Guided Setup 3 CLI, Session Handoff, Sub-Account 2 tầng (`PC -> CLI`), Smart Startup Auto-Failover (`grace 1.5s`) (`48/48` Rust + `64/64` Android tests đạt). | `EC-43..EC-63` |
| **`v2.1.0`** | **Giai đoạn 8 (Mục 2)** | `Sprint 16–17b` | Security Hardening nền tảng (DPAPI, OTPT 256-bit 120s + SAS, Circuit Breaker, `ws-ticket`, DOM-safe `web_ui` + CSP, Step-Up Biometric, `audit.jsonl`) & **Embedded Iroh** Standalone 4G/5G + LAN Priority (chia `17a` & `17b`). | `EC-64..EC-75` |
| **`v2.2.0`** | **Giai đoạn 9 (Mục 3)** | `Sprint 18–20` | Push Zero-Payload (VAPID RFC 8291 + UnifiedPush/`ntfy`), Full PWA cho iOS/Web qua Tailscale Serve HTTPS, Git Worktree Isolation, Voice Streaming & Local Whisper. | `EC-76..EC-79` |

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
| **EC-60** | All Offline | Tất cả PC đều tắt / chế độ máy bay -> mở app | Giữ nguyên `(lastPc, lastProvider, lastProject, lastConv)` chế độ cache offline + nút Thử lại & WoL. |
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
5. **Ephemeral Out-of-Band Pairing + Hardening:** Bỏ phụ thuộc PIN 6 số tĩnh cho remote (`config.rs` giữ PIN chỉ như tùy chọn legacy trên LAN nội bộ). Cổng ghép đôi mặc định **ĐÓNG**, chỉ mở **120 giây** khi bấm nút trên PC, yêu cầu QR chứa **OTPT 256-bit** (`OsRng`) + so sánh **constant-time (`subtle`)** + đối chiếu mã **SAS 6 ký tự** + bấm **Chấp nhận** vật lý trên PC.
6. **Fail-Closed Secret Storage:** Khóa riêng PC + allowlist bọc bằng **Windows DPAPI** (`CryptProtectData`, `CurrentUser`); Android dùng **Android Keystore (StrongBox / AES-256-GCM)** đã vá fail-closed từ `v1.5.0` + `allowBackup="false"` kèm `dataExtractionRules`.
7. **Defense-in-Depth ở Tầng Ứng dụng:** Cấm `?token=` dài hạn qua remote (thay bằng `POST /api/auth/ws-ticket` 30s 1-use & First-Frame Auth), Dual Rate Limit + Global Circuit Breaker, redacted `/api/health` khi chưa xác thực trên remote, Scoped Tokens + Refresh Rotation, **Step-Up Biometric Auth** cho lệnh nguy hiểm (`rm -rf`, `del /s`, `git push --force`, bật `auto`), **loại bỏ toàn bộ `.innerHTML` trong `web_ui/app.js` + Strict CSP**, HTTP Security Headers / Host+Origin check, Kill-Switch (`Pause Remote` / `Revoke All`), và nhật ký kiểm toán append-only `audit.jsonl` (tự xoay vòng 10 MB).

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
| **EC-69** | DPAPI Storage | Đọc `%LOCALAPPDATA%\GravityRemote\pc_identity.dpapi` từ tài khoản khác / text editor | Không đọc được khóa riêng dạng rõ; chỉ giải mã trong đúng phiên Windows User tạo ra. |
| **EC-70** | Seamless Roaming | Đang stream AI trên Wi-Fi (LAN) -> tắt Wi-Fi sang 4G/5G -> bật lại Wi-Fi | Chuyển mạch `LAN -> Iroh (Relay/P2P) -> LAN` mượt, `sync_hello` + `last_event_id` không mất/lặp tin, không flapping nhờ hysteresis 10s. |
| **EC-71** | Strict LAN-Off | Bật `allow_lan = false` trong PC Settings | PC không mở cổng `:8765` trên card mạng LAN; chỉ hoạt động qua Iroh E2EE mTLS. |
| **EC-72** | Zero Info Leak | Request từ remote chưa xác thực gọi `GET /api/health` hoặc truyền `?token=...` trên URL WS | `/api/health` chỉ trả `{"status":"ok"}` (0 lộ hostname/MAC/providers); WS từ chối `?token=` dài hạn, yêu cầu `ws-ticket` / First-Frame Auth. |
| **EC-73** | Step-Up Auth | Bật chế độ `auto` hoặc duyệt lệnh nguy hiểm (`rm -rf`, `del /s`, `git push --force`) trên Android | Bắt buộc xác nhận `BiometricPrompt` trước khi gửi về PC; hủy sinh trắc học -> không gửi request. |
| **EC-74** | Header Spoofing | Thiết bị trên LAN gửi giả mạo `X-Forwarded-For` / `CF-Connecting-IP` để vượt rate limit | Cổng LAN `:8765` bỏ qua hoàn toàn mọi header proxy; xác thực Host/Origin chống CSWSH. |
| **EC-75** | Gaming + Iroh | Chơi game DirectX Fullscreen khi Iroh Tunnel đang hoạt động | **0 cửa sổ console**, 0 tiến trình ngoài phụ thuộc (`iroh` nhúng in-process trong `GravityRemoteAgent.exe`), FPS ổn định tuyệt đối. |

---

### 2.6. Lộ trình Triển khai Giai đoạn 8 (`Sprint 16 – Sprint 17b`)

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 16 (P0) — Security Hardening Nền tảng (PC + Android + DOM-Safe `web_ui`)** | Tạo `crates/core/src/dpapi.rs` bọc khóa/allowlist PC; nâng cấp `auth.rs` & `server/` (Pairing Window 120s + OTPT 256-bit `subtle` constant-time + SAS 6 ký tự + popup Accept PC, Dual Rate-Limit + Global Circuit Breaker, Scoped Tokens + Refresh Rotation, `POST /api/auth/ws-ticket` 30s thay `?token=`, redacted `/api/health`, Host/Origin/Security Headers + Strict CSP, `audit.jsonl`, Kill-Switch `Pause Remote`/`Revoke All` trên Tray & Setup); **chuyển toàn bộ ~15 vị trí `.innerHTML` trong `web_ui/app.js` sang DOM-safe**; Android cập nhật `QrPayloadParser.kt` (`gravity://pair/v2`) & **Step-Up Biometric Auth**. | `pcSetup/crates/core/src/{dpapi.rs, config.rs}`, `pcSetup/crates/agent/src/{auth.rs, server/*, tray.rs}`, `pcSetup/assets/setup_ui/index.html`, `pcSetup/assets/web_ui/app.js`, `mobileSetup/.../{QrPayloadParser.kt, BiometricLockHelper.kt, ApprovalBannerCard.kt, DiffScreen.kt}` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-65, EC-69, EC-72..EC-74** + kiểm tra XSS vectors trên `web_ui`. |
| **Sprint 17a (P0) — PoC Iroh 4G/Doze, PC `remote_tunnel.rs` & CI Native Toolchain** | **Bước 1 (PoC):** Kiểm chứng `iroh` PC ↔ Android qua 4G/5G CGNAT & Android Doze.<br/>**Bước 2:** Xây dựng `crates/agent/src/remote_tunnel.rs` (ALPN `pair/1` & `tunnel/1`, strict allowlist, in-process Axum bridge, Default + Custom Relay URL, `allow_lan`, Windows Toast) và dựng khung `pcSetup/crates/mobile-bridge` (UniFFI + `cargo-ndk` + ProGuard rules) cùng workflow CI `android-ci.yml` / `release.yml` / `build_apk.ps1` (`-SkipNativeBuild`, ABI split). | `pcSetup/crates/agent/src/remote_tunnel.rs`, `pcSetup/crates/mobile-bridge/*`, `.github/workflows/{android-ci.yml, release.yml}`, `mobileSetup/build_apk.ps1`, `mobileSetup/app/proguard-rules.pro` | CI biên dịch xanh `libgravity_tunnel.so` (`arm64-v8a` + `armeabi-v7a`) & Windows Agent; vượt qua **EC-64, EC-68, EC-71, EC-75**. |
| **Sprint 17b (P0–P1) — Android `mobile-bridge` Integration, Local Proxy & Smart Failover UI** | Nối `mobile-bridge` Authenticated Local Proxy (`X-Gravity-Local-Secret`) vào **OkHttp Interceptor dùng chung** (`GravityApiClient`, `WsSessionClient`, và **Coil 3 `GravityMediaLoader`**); triển khai `NetworkMonitor` failover `LAN -> P2P -> Relay` (hysteresis 10s), luồng QR `gravity://pair/v2` + SAS 6 ký tự trên Android, và badge kết nối trên `PcFleetScreen`/`WorkspaceScreen`/`SetupScreen`. | `mobileSetup/.../{GravityApiClient.kt, WsSessionClient.kt, NetworkMonitor.kt, DomainModels.kt, PcFleetScreen.kt, WorkspaceScreen.kt, SetupScreen.kt, RichChatComponents.kt}` | Test thật Wi-Fi ↔ 4G/5G vượt qua **EC-66, EC-67, EC-70** (ảnh inline + WS stream + failover mượt không mất/lặp tin). |

---

## 3. Giai đoạn 9 — Hệ sinh thái Hoàn thiện: Zero-Payload Push, Full PWA cho iOS/Web, Git Worktree & Voice Nâng cao (`v2.2.0` · Sprint 18–20)

> **Mục tiêu:** Hấp thụ nốt các thế mạnh hàng đầu của ứng dụng chính chủ Google / Anthropic / OpenAI mà không làm phình kiến trúc lõi: (1) Push Notification không tốn pin nền chuẩn Zero-Leak, (2) Full PWA mượt cho iPhone/iPad/Web chạy qua **Tailscale Serve HTTPS**, (3) Git Worktree Isolation chạy song song nhiều AI agent không đè file nhau, và (4) nâng cấp nút Voice sẵn có lên streaming + đa nền tảng.

### 3.1. Trụ cột A — Push Notification Zero-Payload & Adaptive Battery (`push_service.rs`)
- **Nguyên tắc Zero-Leak:** Tuyệt đối **0 byte** prompt, mã nguồn, tên file hay lệnh shell gửi qua server push bên thứ 3. Chỉ đẩy Wakeup Envelope tối giản:
  `{ "v": 1, "kind": "approval_required | turn_complete | session_error", "pc_fp": "<12-hex>", "session_id": "<uuid>", "provider": "...", "ts": ... }`
- Khi nhận Push (kể cả lúc Android Doze / MIUI ngủ sâu hoặc iPhone khóa màn hình), thiết bị thức dậy `< 1s`, gọi thẳng về PC qua kênh mã hóa (Iroh / LAN / Tailscale) để kéo chi tiết thật và hiển thị thông báo kèm nút duyệt nhanh.
- **2 Kênh Push ưu tiên (0 server phải tự vận hành):**
  1. **Web Push API chuẩn RFC 8291 (VAPID + E2EE P-256 tích hợp sẵn trên PC):** Tự sinh khóa VAPID tại `%LOCALAPPDATA%\GravityRemote\vapid.json`; gắn `PushSubscription` theo `token_id` (thu hồi thiết bị = xóa subscription); hoạt động native trên iOS 16.4+ Safari PWA & Chrome.
  2. **UnifiedPush / `ntfy` (Privacy-First cho Android):** Hỗ trợ distributor UnifiedPush hoặc topic ngẫu nhiên 256-bit có auth token cho máy MIUI/HyperOS hoặc không có Google Play Services *(cung cấp màn hình hướng dẫn cài `ntfy` 1 bước; nếu người dùng không cài distributor, ứng dụng giữ nguyên chế độ WS nền `AgentMonitorService` hiện tại mà không giảm trải nghiệm)*.
- **Adaptive Power Mode (`AgentMonitorService.kt`):** Khi đã bật Push Channel và không có phiên nào đang `running`, sau 5 phút tắt màn hình tự đóng WS nền (tiêu thụ pin nền ~0%).

### 3.2. Trụ cột B — Full Commercial-Grade PWA cho iOS / iPad / Web + Tailscale Serve HTTPS
- **Hạ tầng kết nối HTTPS cho iOS/Web:** Tích hợp nút 1 chạm trong PC Setup dò `tailscale.exe` và bật `tailscale serve --bg https / http://127.0.0.1:8765` (cấp HTTPS hợp lệ `https://<pc>.<tailnet>.ts.net` chỉ truy cập được trong Tailnet riêng — đủ điều kiện cho iOS PWA + Web Push + WebAuthn mà không lộ ra Internet công cộng).
- **Nâng cấp `pcSetup/assets/web_ui/` (kế thừa DOM-safe + Strict CSP đã hoàn thiện ở Sprint 16):**
  - Bổ sung `/manifest.json`, `/sw.js` (offline shell `< 200ms`, xử lý `push` & `notificationclick` deep-link), bộ icon + iOS safe-area (`viewport-fit=cover`, `env(safe-area-inset-*)`).
  - Đồng bộ đủ tính năng: Multi-Provider Switcher & Handoff, Nested Lists / GFM Table / KaTeX nhẹ / Mermaid / Lightbox / `file:///` Code Viewer, Diff + Git Actions, Quota đa Provider, Remote Task Terminal ANSI, và khóa **WebAuthn (Face ID / Touch ID)** (đăng ký credential per-device trên origin HTTPS Tailnet).

### 3.3. Trụ cột C — Git Worktree Isolation & Nâng cấp Voice-to-Prompt
1. **Git Worktree Isolation (`git_service.rs`, `session_manager/`, `server/`):**
   - `POST /api/sessions` hỗ trợ `use_worktree: true` -> tạo thư mục cô lập tại `%LOCALAPPDATA%\GravityRemote\worktrees\<project_id>\<session_id>` (kiểm tra dung lượng trống >= 500 MB) với nhánh `gr/<provider>/<short_id>` (`git worktree add`, chạy ẩn `HIDDEN_BG_CREATION_FLAGS`).
   - Cho phép chạy song song Antigravity + Claude Code + Codex trên **cùng 1 repo** mà không bao giờ ghi đè file nhau.
   - `GET /api/sessions/{id}/diff`, `POST /api/sessions/{id}/worktree/merge` (bắt buộc chạy `git merge-tree` dry-run kiểm tra conflict trước, xác nhận 2 bước, tuyệt đối không force-merge), `DELETE /api/sessions/{id}/worktree` (dọn sạch worktree + nhánh tạm, cảnh báo worktree quá 7 ngày).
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
| **EC-78** | Git Worktree | Chạy song song Antigravity + Claude Code ở chế độ Worktree trên cùng 1 repo | 2 phiên sửa file độc lập không đè nhau; `merge-tree` dry-run báo rõ conflict trước khi merge; xóa worktree dọn sạch thư mục & nhánh tạm. |
| **EC-79** | Voice Streaming | Đọc prompt tiếng Việt pha từ khóa code tiếng Anh qua Micro inline trên Android / PWA khi mạng chập chờn | Text stream trực tiếp vào ô nhập để soát trước khi gửi; rớt mạng vẫn giữ nguyên trong `composerDraftByScope`. |

| Sprint | Trọng tâm | Tệp mục tiêu chính | Tiêu chí Kiểm chứng (Gate) |
| :--- | :--- | :--- | :--- |
| **Sprint 18 (P0–P1) — Zero-Payload Push & Adaptive Battery** | Tạo `crates/agent/src/push_service.rs` (VAPID RFC 8291 + UnifiedPush/`ntfy` Zero-Payload Wakeup, gắn theo `token_id`); Android Push Wakeup receiver + hướng dẫn UX distributor + Adaptive Power Mode trên `AgentMonitorService`. | `pcSetup/crates/agent/src/{push_service.rs, server/*, session_manager/*, auth.rs}`, `mobileSetup/.../{AgentMonitorService.kt, ApprovalNotifier.kt, SetupScreen.kt}` | Unit + E2E kiểm chứng **EC-76** (0 byte code trên server push, thông báo nổ `< 2s` sau 2 giờ Doze). |
| **Sprint 19 (P1) — Full Commercial-Grade PWA (iOS/Web) & Tailscale Serve** | Hoàn thiện `manifest.json`, `sw.js`, Multi-Provider/Handoff/Diff/Terminal/WebAuthn trên nền DOM-safe `web_ui` (từ Sprint 16); nút 1 chạm `tailscale serve --bg` trên PC Setup. | `pcSetup/assets/web_ui/{index.html, app.js, style.css, manifest.json, sw.js, icons/*}`, `pcSetup/crates/agent/src/server/*`, `pcSetup/crates/setup/src/gui.rs` | Test trên iPhone Safari (A2HS), Android Chrome & Desktop vượt qua **EC-77** (100% XSS blocked, WCAG AA Light/Dark). |
| **Sprint 20 (P1–P2) — Git Worktree Isolation & Voice-to-Prompt Nâng cao** | Quản lý Git Worktree trong `git_service.rs`/`session_manager/`/`server/` + UI tạo/diff/merge/dọn trên Android & PWA; nâng cấp Voice sang inline `SpeechRecognizer` (Android), Web Speech API (PWA) và tùy chọn `POST /api/transcribe` Local Whisper. | `pcSetup/crates/agent/src/{git_service.rs, session_manager/*, server/*}`, `mobileSetup/.../{WorkspaceScreen.kt, WorkspaceComposer.kt, DiffScreen.kt, SessionControlSheet.kt}`, `pcSetup/assets/web_ui/*` | `cargo test --workspace` + `./gradlew testDebugUnitTest` pass 100%; vượt qua **EC-78, EC-79**. |
