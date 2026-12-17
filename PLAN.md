# KẾ HOẠCH TỐI ƯU & MỞ RỘNG DỰ ÁN: **REMOTE-ANTIGRAVITY (GRAVITY REMOTE v2)**

> **Trạng thái hiện tại (`v2.4.0` — Hoàn tất 100% Lộ trình 5/5 Giai đoạn `v2.0.0 → v2.4.0` · `Sprint 13–25` · `EC-43..EC-98` ✅):**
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
> **Nợ kỹ thuật & khoảng trống kỹ thuật cần giải quyết trong lộ trình sắp tới:**
> 1. ~~`acp.rs::list_all_acp_conversations` spawn 2 tiến trình `agy acp --stdio`~~ → **ĐÃ XỬ LÝ XONG ở Sprint 13** (chuyển sang đọc trực tiếp SQLite `conversation_summaries.db` in-process `< 3ms`, 0 subprocess; thay `read_process_path_from_registry()` từ PowerShell sang Win32 Registry API).
> 2. ~~`web_ui/app.js` vẫn dùng `.innerHTML` ở ~15 vị trí (kể cả nội dung Markdown AI)~~ → **ĐÃ XỬ LÝ XONG ở Sprint 16** (chuyển 100% sang DOM-safe `renderMarkdownDom` + `replaceChildren` + Strict CSP; test tự động chặn tái phát `.innerHTML`/`insertAdjacentHTML`).
> 3. **Harden 3-CLI Drivers & Streaming (phát hiện qua đối chiếu kiến trúc đa-engine):** Hiện `provider_loops.rs` chưa gộp delta (`16ms/50ms`) trước khi đẩy WS, chưa có `CrashLoop` breaker & `Warm Park` giữ Prompt Cache; `claude.rs` chưa gắn boot kill-switches & MCP Readiness Gate; `codex.rs` chưa bật `optOutNotificationMethods` & fallback `thread/archive -> unarchive` khi lệnh con treo trên Windows → **Giải quyết dứt điểm ở Sprint 21**.

---

## Tổng quan Lộ trình Tiếp theo (5 Giai đoạn · `Sprint 13 → Sprint 25` · `EC-43 → EC-98`)

> **Lưu ý bản quyền tham chiếu:** Các nâng cấp kiến trúc từ `Sprint 16–25` được thiết kế **clean-room bằng Rust + Kotlin** dựa trên giao thức chuẩn mở (ACP, Claude `stream-json`, Codex `app-server`, MCP Streamable HTTP, PowerShell OSC 133, Git plumbing, RFC 8291) và nguyên lý UX thực chiến — không sao chép mã nguồn dự án ngoài.

| Phiên bản | Giai đoạn | Sprint | Trọng tâm chính | Phạm vi Edge Cases |
| :--- | :--- | :---: | :--- | :---: |
| **`v1.4.0`** *(Đã xong)* | Giai đoạn 1–5 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 1–9` | Nền tảng PC + Android, Zero-Lag Gaming Mode, Auto-Sync, State Restore, Deep-Link, Rich Chat v1, Spinner, Task Terminal, Biometric, Widget. | `EC-01..EC-27` |
| **`v1.5.1`** *(Đã xong)* | Giai đoạn 6 ([Archive](./docs/PLAN_ARCHIVE_V1.md)) | `Sprint 10–12` | Vá 21 lỗi Mobile, Chat Engine AST + Pure-Compose LaTeX/Mermaid + `<details>` + Resilience guards (`v1.5.1`), Coil 3 + Camera full-res, fail-closed `CryptoTokenVault.kt`, dọn dẹp & mô-đun hóa mã nguồn (`33/33` Rust + `56/56` Android tests đạt). | `EC-28..EC-42` |
| **`v2.0.0`** *(Đã xong)* | **Giai đoạn 7 (Mục 1)** | `Sprint 13–15` ✅ | Đa CLI Provider (`Antigravity` + `Claude Code` + `Codex`), cắt spawn `list_all_acp_conversations`, Guided Setup 3 CLI, Session Handoff, Sub-Account 2 tầng (`PC -> CLI`), Smart Startup Auto-Failover (`grace 1.5s`), kèm Focus Mode & Remote Host Self-Update (`51/51` Rust + `67/67` Android tests khi phát hành `v2.0.0`). | `EC-43..EC-63` |
| **`v2.1.0`** *(Đã xong)* | **Giai đoạn 8 (Mục 2)** | `Sprint 16–17b` ✅ | Security Hardening nền tảng (DPAPI, OTPT 256-bit 120s + SAS, Circuit Breaker, `ws-ticket`, DOM-safe `web_ui` + CSP, Step-Up Biometric, **Server-Side Danger Clamp 14 nhóm**, `.mcp.json` fail-closed, Error Scrubber, Ed25519 Update Sig, `renameRetrying`, `audit.jsonl`) & **Embedded Iroh** Standalone 4G/5G + LAN Priority (`17a` & `17b`). | `EC-64..EC-75` |
| **`v2.2.0`** *(Đã xong)* | **Giai đoạn 9 (Mục 3)** | `Sprint 18–20` ✅ | Push Zero-Payload (VAPID RFC 8291 + UnifiedPush/`ntfy` + Streak Dedup + *"Needs You"* Priority + Adaptive 5m Sleep ✅), Full PWA cho iOS/Web qua Tailscale Serve HTTPS ✅, **Git Worktree Isolation Pro** (`.worktreeinclude`, stash `carryChanges` có rollback, ownership handover), Voice Streaming & Local Whisper (`79/79` Rust + `83/83` Android tests). | `EC-76..EC-79` |
| **`v2.3.0`** *(Đã xong)* | **Giai đoạn 10 (Mục 4)** | `Sprint 21–23` ✅ | **Engine Intelligence & Mobile UX Pro:** 3-CLI Driver Hardening, Warm Pool + `corpse-adopt` + Idle Auto-Compact + `BurnForecast`, Real 3-CLI Quota + Near-Limit Triage + Warm/Cold Cost Insights, **In-App MCP Server (`127.0.0.1:0`: `wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`)**, `StatusMachine` + `PromptMirror`, **Side Chats (Asides `Simple`)**, Steer Float/Queue/Unsend, Sticky Prompt + ActionFolds, Cross-Engine Turn Fork, **Time Machine JSONL Byte-Offset + Two-Tier Rewind (FR-34 Provenance Gate)**, Guided Code Review Walk-Through (`FindingsBar` + `Branch-Safety Guard`), Scratch `GIT_INDEX_FILE` Partial Hunk Commit & Push Diagnosis (`93/93` Rust + `93/93` Android tests across 20 suites). | `EC-80..EC-91` |
| **`v2.4.0`** *(Đã xong)* | **Giai đoạn 11 (Mục 5)** | `Sprint 24–25` ✅ | **Automation, Smart Terminal & Multi-Session Orchestration:** Smart Run Launcher (Task/Service, URL `localhost:<port>`, `1.2s` Stdin Quick-Reply, AI Failure Diagnosis memoized), **PowerShell OSC 133 Shell Integration** (Windows ConPTY ẩn + `133;A/B/C/D;<exit>;gravity`) + Credit-Based Backpressure (`200KB/20KB`) + `$terminal` chip/MCP (`typing-guard`), **Scheduled Tasks & `/loop`** (Sleep/Wake Catch-up, `EngineHolds`, Unattended 45m Latch, Bypass Safety), Cross-Session Messaging (`#session`), Depth-1 Nested Sessions (`PeerLoopGuard` + `ask-gate`), 3-CLI Anchor-Verified Full-Text Search & Local Loopback Provider Proxy DPAPI (`103/103` Rust + `97/97` Android tests across 22 suites). | `EC-92..EC-98` |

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
| **EC-69** | DPAPI Storage | Đọc `%LOCALAPPDATA%\GravityRemote\pc_identity.dpapi` từ tài khoản khác / text editor | Không đọc được khóa riêng dạng rõ; chỉ giải mã trong đúng phiên Windows User tạo ra. |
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
  1. **Web Push API chuẩn RFC 8291 (VAPID + E2EE P-256 tích hợp sẵn trên PC):** Tự sinh khóa VAPID tại `%LOCALAPPDATA%\GravityRemote\vapid.json`; gắn `PushSubscription` theo `token_id` (thu hồi thiết bị = xóa subscription); hoạt động native trên iOS 16.4+ Safari PWA & Chrome.
  2. **UnifiedPush / `ntfy` (Privacy-First cho Android):** Hỗ trợ distributor UnifiedPush hoặc topic ngẫu nhiên 256-bit có auth token cho máy MIUI/HyperOS hoặc không có Google Play Services *(cung cấp màn hình hướng dẫn cài `ntfy` 1 bước; nếu người dùng không cài distributor, ứng dụng giữ nguyên chế độ WS nền `AgentMonitorService` hiện tại mà không giảm trải nghiệm)*.
- **Adaptive Power Mode (`AgentMonitorService.kt`):** Khi đã bật Push Channel và không có phiên nào đang `running`, sau 5 phút tắt màn hình tự đóng WS nền (tiêu thụ pin nền ~0%).

### 3.2. Trụ cột B — Full Commercial-Grade PWA cho iOS / iPad / Web + Tailscale Serve HTTPS
- **Hạ tầng kết nối HTTPS cho iOS/Web:** Tích hợp nút 1 chạm trong PC Setup dò `tailscale.exe` và bật `tailscale serve --bg https / http://127.0.0.1:8765` (cấp HTTPS hợp lệ `https://<pc>.<tailnet>.ts.net` chỉ truy cập được trong Tailnet riêng — đủ điều kiện cho iOS PWA + Web Push + WebAuthn mà không lộ ra Internet công cộng).
- **Nâng cấp `pcSetup/assets/web_ui/` (kế thừa DOM-safe + Strict CSP đã hoàn thiện ở Sprint 16):**
  - Bổ sung `/manifest.json`, `/sw.js` (offline shell `< 200ms`, xử lý `push` & `notificationclick` deep-link), bộ icon + iOS safe-area (`viewport-fit=cover`, `env(safe-area-inset-*)`).
  - Đồng bộ đủ tính năng: Multi-Provider Switcher & Handoff, Nested Lists / GFM Table / KaTeX nhẹ / Mermaid / Lightbox / `file:///` Code Viewer, Diff + Git Actions, Quota đa Provider, Remote Task Terminal ANSI, và khóa **WebAuthn (Face ID / Touch ID)** (đăng ký credential per-device trên origin HTTPS Tailnet).

### 3.3. Trụ cột C — Git Worktree Isolation & Nâng cấp Voice-to-Prompt
1. **Git Worktree Isolation Pro (`git_service.rs`, `session_manager/`, `server/`):**
   - `POST /api/sessions` hỗ trợ `use_worktree: true` -> tạo thư mục cô lập tại `%LOCALAPPDATA%\GravityRemote\worktrees\<project_id>\<session_id>` (kiểm tra dung lượng trống >= 500 MB) với nhánh `gr/<provider>/<short_id>` (`git worktree add`, chạy ẩn `HIDDEN_BG_CREATION_FLAGS`).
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
   - Lưu lịch sử diff theo từng turn vào `%LOCALAPPDATA%\GravityRemote\timelines\<project_id>.jsonl` cho **cả 3 CLI** (bắt cặp `Edit`/`Write` trên Claude, `fileChange` trên Codex, `tool_call` diff trên Antigravity).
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

## 6. Nguyên tắc Kiến trúc Loại trừ Có Chủ đích (Out-of-Scope Guardrails)

Để giữ vững triết lý cốt lõi của **Gravity Remote** (*Rust PC Agent siêu nhẹ, Zero-Lag Gaming Mode, Zero-Server E2EE, tối ưu cho Mobile*), các hướng mở rộng sau **cố ý không đưa vào lộ trình lõi**:
1. **Không nhúng Embedded Chromium Browser CDP hay Remote Desktop Computer-Use (chiếm chuột/bàn phím Windows):** Đi ngược mục tiêu Zero-Lag/nhẹ RAM và mở rộng bề mặt rủi ro RCE không cần thiết trên máy cá nhân; thay vào đó dùng **Smart Run Service URL** + **Tailscale/Iroh** khi cần mở preview web.
2. **Không phụ thuộc Cloud Bridge của riêng một hãng AI (như Hosted Remote Control của riêng Claude):** Kênh remote chính luôn là **LAN Direct + Embedded Iroh E2EE** tự chủ 100%, phục vụ bình đẳng cả 3 CLI (`Antigravity` + `Claude Code` + `Codex`) không cần server trung gian.
3. **Không dùng Electron / Node runtime trên PC Agent:** Toàn bộ PC Host giữ nguyên 100% **Rust native** (Win32 API, DPAPI, `ProcessJobObject`, `rusqlite`, `iroh`) nhằm duy trì mức tiêu thụ RAM/CPU nền gần 0% và 0 cửa sổ console nhấp nháy.
