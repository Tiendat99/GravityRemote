# Changelog

All notable changes to **Gravity Remote** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.3.0] - 2026-12-04

### Added
- **Unified Account & History Drawer (`HistoryDrawer.kt`, `PcIdentity.kt`, `AccountDrawerUiTest.kt`)**:
  - Consolidated desktop, project, and conversation switching into `HistoryDrawer.kt` with shared `PcIdentity.kt` helpers and UI test coverage (`AccountDrawerUiTest.kt`).
- **PC Windows & Process Helpers (`win.rs`, `ProtocolAndParserTest.kt`)**:
  - Added Windows helper utilities in `pcSetup/crates/core/src/win.rs` and expanded protocol/parser tests in `ProtocolAndParserTest.kt`.

### Changed
- **Mobile Fleet, Quota & Session Controls**:
  - Refined `PcFleetScreen.kt`, `QuotaSessionsScreen.kt`, `ProjectManagerSheet.kt`, `SessionControlSheet.kt`, `WorkspaceScreen.kt`, `MainActivity.kt`, `MultiPcCoordinator.kt`, and `AppStrings.kt` for smoother multi-PC switching and session management.
  - Removed standalone `QuickSwitcherSheet.kt` after merging its functionality into the unified drawer.
- **PC Agent & Setup (`tray.rs`, `startup.rs`, `agy.rs`, `acp.rs`, `cli.rs`, `gui.rs`)**:
  - Improved startup registration, Antigravity CLI/ACP integration, system tray behavior, and Setup CLI/GUI handling.

## [1.2.0] - 2026-12-03

### Added
- **Full Bilingual Localization (VI / EN)**:
  - Added [`AppStrings.kt`](./mobileSetup/app/src/main/java/com/gravity/remote/ui/i18n/AppStrings.kt) with live `VI` / `EN` language switching across all Android screens, sheets, drawers, and dialogs.
  - Added [`i18n.rs`](./pcSetup/crates/core/src/i18n.rs), `BridgeConfig.language` persistence, a `VI` / `EN` toggle in **PC Setup UI**, and localized tray/CLI/diagnostics messages.
  - Added `VI` / `EN` and Light/Dark theme toggles plus `?pin=` auto-pair URL cleanup in the fallback Web UI (`pcSetup/assets/web_ui/`).
- **Redesigned PC Setup Dashboard (`pcSetup/assets/setup_ui/index.html`)**:
  - Reorganized into a 3-page dashboard (**Start & Connect**, **Projects**, **Settings**) featuring a 3-step onboarding checklist (Environment Setup → Google Sign-in → QR/PIN Connect), inline project rename, and persistent port/PIN/language controls.
- **Rich Mobile Workspace & Host Controls (`mobileSetup/` + `pcSetup/`)**:
  - Workspace File Explorer & `@file` autocomplete (`GET /api/projects/{id}/files`, `GET /api/projects/{id}/file`) with line-numbered code preview.
  - Quick Git Actions (**Stage**, **Commit**, **Pull**, **Push**) in `DiffScreen.kt` backed by `git_service.rs`.
  - Camera / Photo library image prompt attachments, Voice prompt input, and Wake-on-LAN (`WolSender.kt`) for saved PCs.

### Fixed
- **PC Agent Config & ACP Concurrency (`server.rs`, `session_manager.rs`, `config.rs`, `mdns.rs`)**:
  - Hot-reloaded external `config.json` edits (e.g., from Setup GUI) via `config_mtime` tracking before saving in-memory agent state.
  - Enforced `managed_projects` and `hidden_project_ids` visibility checks in `resolve_safe_project_file_with_config` for `/api/projects/{id}/file`.
  - Deduplicated `cached_conversation_counts` across active ACP sessions and cached history, and awaited both `session/set_model` and `session/set_mode` responses in `SessionCommand::SetConfig`.
  - Replaced blocking timeout loops during `session/request_permission` with `tokio::select!` so `Cancel`, `Close`, `Prompt`, and `SetConfig` commands respond immediately instead of blocking up to 300s.
  - Passed the configured agent port into `mdns::discover_lan_ipv4s(port)` instead of hardcoded `8765`, and cleaned up unused imports (`clippy -- -D warnings` clean).
- **Setup & Fallback Web UI (`setup_ui/index.html`, `web_ui/app.js`, `gui.rs`)**:
  - Replaced native `window.prompt()` project renaming with an inline edit box compatible with WebView2, prevented double-click races on One-Click Setup, and escaped single quotes in WinForms `FolderBrowserDialog`.
  - Fixed invalid PIN `401` handling on `/api/pair`, added error feedback when opening conversations or sending prompts, and enabled `Enter`-to-send (`Shift+Enter` for newline).
- **Android Lifecycle & State Stability (`MultiPcCoordinator.kt`, `ProjectManagerSheet.kt`, `WorkspaceScreen.kt`)**:
  - Guarded `AgentMonitorService` start/stop transitions with `monitorServiceRequested` to avoid cold-start churn, and synced service state on WebSocket connection.
  - Fixed `ProjectManagerSheet` `selectedPcId` and `WorkspaceScreen` `selectedModel`/`selectedMode` getting reset by background state updates.

## [1.1.0] - 2026-12-02

### Added
- **Antigravity Desktop Deep Sync & Project Management (`pcSetup/` + `mobileSetup/`)**:
  - Discover workspaces from **Antigravity Desktop** (`--app-data-dir antigravity`) and CLI (`--app-data-dir antigravity-cli`), decoding Windows percent-encoded paths (e.g. `/e%3A/...`) and tagging conversation origin (`Desktop`, `CLI`, `Mobile`).
  - Hot-reloaded project CRUD APIs (`GET /api/desktop/projects`, `POST /api/projects`, `PATCH /api/projects/{id}`, `DELETE /api/projects/{id}`) + WebSocket `projects_updated` broadcast, plus native folder picker & visual project manager in **PC Setup UI**.
  - Mobile **`ProjectManagerSheet`** (add, create folder + `git init`, rename, pin, set default model/mode, remove, and 1-tap Desktop import) and **`QuickSwitcherSheet`** (`⚡`) for 1–2 tap switching across Desktops, Projects, and Conversations.
  - Restored multi-PC **Active ACP Sessions** manager in `QuotaSessionsScreen`, plus PC/Project grouping and scope filters in `HistoryDrawerContent` and clear Context Attribution Ribbon in `WorkspaceScreen`.
- Manual **Check for Updates** via GitHub Releases (`Tiendat99/GravityRemote`) for both PC (`Gravity Remote Setup.exe`) and Android (`GravityRemote.apk`) with SHA-256 verification.
- Automatic upgrade of running `GravityRemoteAgent` listeners, Windows Scheduled Task, and installed binaries when launching a newer `Gravity Remote Setup.exe`.
- Automated GitHub Release workflow (`.github/workflows/release.yml`), `dependabot.yml`, `LICENSE`, `CHANGELOG.md`, and `scripts/bump-version.ps1`.

### Fixed
- **UI Contrast (Light & Dark Modes)**: Replaced low-contrast default `Switch` colors with **`GravitySwitch`** (`GravityComponents.kt`), and introduced semantic container/on-container/border color tokens in `Theme.kt` (fixing `SnackbarHost`, cross-PC warning banner, `ApprovalBannerCard`, `SystemNotice`, `SetupScreen` update notices, `PcFleetScreen` badges, and `web_ui/style.css`).
- **Mobile Lag & Stutter**: Eliminated redundant Keystore AES-GCM decryption on DataStore writes, notification spam in `AgentMonitorService`, 254x `OkHttpClient` allocations during LAN scan, offloaded `HistoryReplace` processing to `Dispatchers.Default`, skipped `SelectionContainer` overhead in `MarkdownCodeView` while streaming, isolated composer state (`WorkspaceComposer`), added smart non-fighting auto-scroll + "Xuống cuối" pill, gated radar pulse animations, keyed `DiffScreen` / `HistoryDrawer` lazy lists, debounced code-font slider writes, and serialized `NsdHelper` service resolution.
- **Session Scope Leakage**: Added `lastSessionByScope` (`pcId:projectId`) isolation in `MultiPcCoordinator` so switching Desktops/Projects always activates the exact scoped session.

## [1.0.0] - 2026-12-01

### Added
- **PC Setup & Background Agent (`pcSetup/`)**: Rust workspace (`core`, `agent`, `setup`) with Axum HTTP/WebSocket bridge (`:8765`), PIN pairing with rate-limiting, mDNS broadcaster (`_gravity-remote._tcp.local.`), ACP bridge (`agy acp --stdio`), WebView2 setup wizard, system tray controls, and fallback web UI.
- **Android Client (`mobileSetup/`)**: Native Kotlin + Jetpack Compose app (`com.gravity.remote`) with LAN/mDNS/QR offline discovery, multi-PC management, live streaming chat & tool approval notifications (`ForegroundService`), Git diff & file viewer, and quota monitor.
