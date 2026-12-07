# Changelog

All notable changes to **Gravity Remote** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [1.5.1] - 2026-12-07

### Fixed
- **Markdown, LaTeX, ANSI & Chat List Resilience (`MarkdownAstParser.kt`, `MarkdownCodeView.kt`, `MathMermaidViews.kt`, `RichChatComponents.kt`, `WorkspaceScreen.kt`)**:
  - Added `parseSafe()` / `MarkdownParseResult(isPlainTextFallback = true)` and `runCatching` guards in `closeUnfinishedMarkdownSyntax()` so pathological or malformed Markdown falls back cleanly to plain text without crashing.
  - Added an oversized table guard (`colCount > 24 || rows > 200`) in `MarkdownTableView` to render raw monospace Markdown instead of triggering heavy multi-pass layout work.
  - Added recursion depth caps in `MathMermaidViews.kt` (`depth > 24` for inline math, `depth > 16` for `MathNodeRow`/`MathNodeView`), `runCatching` fallback in `formatInlineLatex`, and propagated `hadFatalError` from LaTeX matrix cells.
  - Precompiled regexes and added `runCatching` guards to `extractQuickReplySuggestions()` and `parseAnsiAnnotatedString()` in `RichChatComponents.kt`.
  - Deduplicated `DisplayChatRow` keys (`uniqueId`) in `collapseChatDisplayItems()` (`WorkspaceScreen.kt`) so duplicate `ChatItem` IDs never crash `LazyColumn`.
- **Android Test Suite (`Sprint11AstMathMermaidTest.kt`)**:
  - Added Turn 2 rich format + Mermaid diamond rendering test (`conversationTurn2RichFormatsAndMermaidDiamondRenderWithoutCrash`, wrapped in `verticalScroll` with `performScrollTo()`) and pathological/malformed input fallback test (`pathologicalAndMalformedInputsFallBackToSafeTextWithoutThrowing`) — **56/56 Android unit & Compose UI tests passing**.

## [1.5.0] - 2026-12-06

### Added
- **AST Markdown Engine, Native LaTeX, Native Mermaid & HTML `<details>` (`MarkdownAstParser.kt`, `MathMermaidViews.kt`, `MarkdownCodeView.kt`)**:
  - Upgraded Markdown parsing to CommonMark + GFM AST (`org.jetbrains:markdown:0.7.3`) supporting recursive inline formatting (`**bold + \`code\` + [link](url)**`), `_italic_`, `__bold__`, backslash escapes (`\*`, `\|`, `\\`), double backticks, links with balanced parentheses, 4+ backtick and `~~~` code fences, headings `H1..H6`, and enhanced syntax highlighting (`//`, `/* */`, `#`, `@Annotation`, numbers, JSON keys, 10+ languages).
  - Added `IncrementalMarkdownCache` (frozen completed prefix blocks on `Dispatchers.Default`) and Streaming Closure Buffer (`closeUnfinishedMarkdownSyntax`) to prevent chunk flicker during live streaming.
  - Added 100% Native Pure-Compose LaTeX renderer (`$...$`, `$$...$$`, `\(...\)`, `\[...\]` with stacked fractions, radicals, big operators, matrices, and safe raw-text fallback on syntax errors) and Native Compose Mermaid Diagram Card (`flowchart`/`graph`, `sequenceDiagram`, `stateDiagram-v2` with Diagram/Source toggle and Fullscreen Pinch-to-Zoom dialog).
  - Added animated collapsible HTML `<details>` / `<summary>` cards rendering full nested Markdown blocks.
- **Media Pipeline Pro (Coil 3) & File Viewer Pro (`RichChatComponents.kt`, `WorkspaceScreen.kt`, `file_paths.xml`)**:
  - Integrated Coil 3 (`coil-compose`, `coil-network-okhttp`, `coil-svg`, `coil-gif`) with RAM + 64 MB disk caching and host-scoped Bearer authentication (`GravityMediaLoader`).
  - Upgraded Camera to full-resolution `TakePicture(FileProvider)` with `ExifInterface` orientation rotation + 1600px compression, Gallery to `PickMultipleVisualMedia(5)`, scope-isolated `attachedImages` keyed by `draftScopeKey` with real `58×58dp` thumbnail strips, and `ImageLightboxDialog` with double-tap zoom (`1x ↔ 2.5x`), bounded pan, Save to Gallery (`MediaStore`), and Share (`FileProvider`).
  - Upgraded `FilePreviewBottomSheet` to auto-scroll directly to `#L` highlighted line ranges with horizontal scrolling and extension-based syntax highlighting.
- **Chat UX Polish & Modular Domain Stores (`WorkspaceScreen.kt`, `SessionStreamStore.kt`, `WorkspaceStateStore.kt`, `PcFleetStore.kt`)**:
  - Added Long-Press Message Action Bottom Sheet & `SelectTextModalDialog` (removed accidental single-tap copy on User bubbles).
  - Added context-preserving In-Chat Search with `1/N` match counter, `▲`/`▼` jump navigation, and row highlighting.
  - Enabled queuing/steering follow-up prompts alongside the Stop button while AI is running, live tool/file tickers in `ActivityLineItem` (with persistent chevron), and expandable args + file chips + inline diffs in `ActivityDetailsSheet`.
  - Extracted `SessionStreamStore`, `WorkspaceStateStore`, and `PcFleetStore` from `MultiPcCoordinator.kt` with zero breaking API changes.
  - Expanded automated Android tests from 36 to **54 unit & Compose UI tests** (`Sprint10FixesTest.kt`, `Sprint11AstMathMermaidTest.kt`, `Sprint12MediaUxStoresTest.kt`).

### Fixed
- **Security Hardening (`CryptoTokenVault.kt`, `AndroidManifest.xml`, `data_extraction_rules.xml`, `backup_rules.xml`)**:
  - Fixed fail-open plaintext token fallback in `CryptoTokenVault.encrypt()` — now throws `VaultEncryptionException` (fail-closed) if Android Keystore fails; added Android 12+ `dataExtractionRules` & `fullBackupContent` backup exclusions.
- **Mobile Rendering, Scrolling, Concurrency & Reliability (`MarkdownCodeView.kt`, `WorkspaceScreen.kt`, `MultiPcCoordinator.kt`, `ApprovalBannerCard.kt`, `WsSessionClient.kt`)**:
  - Replaced independent-row GFM table layout with a 2-pass column-synchronized `Layout` (`SyncedMarkdownTableGrid`) with scroll edge fades, code-span/escaped-pipe/`<br>` cell parsing, and a real rendered Fullscreen Table Dialog (`Copy MD` / `Copy CSV`).
  - Fixed nested list indentation (`indentLevel` + tiered bullets `•`/`◦`/`▪` + mixed lists), `QuoteBlock` left accent bar (`fillMaxHeight()`), and semantic Callout icons.
  - Fixed auto-scroll jumping back to the top of long streaming messages using a dedicated `bottom_anchor` item + `NestedScrollConnection`.
  - Fixed cross-session recomposition storms via scoped `activePcFlow` / `activeSessionFlow`, serialized `HistoryReplace` against live deltas on `Dispatchers.Default`, unlocked `ApprovalBannerCard` for retry on send failure with theme semantic colors, fixed Retry to target the exact preceding user turn, raised interactive touch targets to `40–44dp`, and upgraded WebSocket reconnect backoff to `1s..30s` with `±20%` jitter + `reconnectNow()`.

## [1.4.0] - 2026-12-05

### Added
- **Zero-Lag PC Background Agent & Auto Gaming Mode (`win.rs`, `network.rs`, `mdns.rs`, `agy.rs`, `git_service.rs`, `session_manager.rs`, `tray.rs`, `setup/main.rs`)**:
  - Replaced periodic PowerShell network polling in mDNS/health with Win32 native IP/MAC discovery (`GetAdaptersAddresses`) and direct `.git/HEAD` branch reading (zero background subprocesses).
  - Switched usage lookup to lightweight `agy usage --json` with lazy loading and added `ProcessJobObject` (`JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`), `HIDDEN_BG_CREATION_FLAGS`, Windows Named Mutex single-instance guard, idle ACP session reaper (10m normal / 3m in Gaming Mode), and automatic DirectX fullscreen Gaming Mode detection (`SHQueryUserNotificationState`) + System Tray toggle.
- **Zero-Manual Real-Time Auto-Sync (`watcher.rs`, `server.rs`, `MultiPcCoordinator.kt`)**:
  - Added Win32 event-driven FileSystem Watcher (`notify`) for `config.json`, Antigravity conversation history, and active `.git/HEAD`, broadcasting monotonic versioned delta events over `/ws/events` with `sync_hello` catch-up on foreground/reconnect.
  - Added REST approval fallback `POST /api/sessions/{id}/approvals/{request_id}` for lock-screen quick actions (`ApprovalActionReceiver.kt`).
- **Full Workspace State Restore & Notification Deep-Links (`AppPreferencesRepository.kt`, `ApprovalNotifier.kt`, `MainActivity.kt`, `MultiPcCoordinator.kt`)**:
  - Persisted `WorkspaceSessionState` (last active PC, per-PC project, scoped conversation, model, mode, drawer view mode, collapsed projects, and composer drafts) deterministically across cold starts and offline launches.
  - Upgraded Turn Complete & Approval notifications with unique `pcId:sessionId` IDs, `EXTRA_NAV_NONCE` deduplication, and Cold/Warm Start deep-linking directly to the target PC & conversation.
- **Smart Nav Bar (`HistoryDrawer.kt` & Fallback `web_ui/`)**:
  - Added animated Project Expand/Collapse groups with running/approval indicators, quick `+` new chat per project, and 3 filter modes (**By Project**, **Running Only**, **Recent**).
- **Rich Chat Engine (`RichChatComponents.kt`, `MarkdownCodeView.kt`, `ApprovalBannerCard.kt`, `session_manager.rs`, `server.rs`, `web_ui/app.js`)**:
  - Added `/api/media` & `/api/sessions/{id}/media/{media_id}` secure image endpoints, ACP `image`/`resource_link`/`plan_updated`/`choice_prompt`/dynamic approval `options` forwarding.
  - Added GFM tables (horizontal scroll, fullscreen view, CSV/MD copy), GitHub callouts (`[!NOTE]`..`[!CAUTION]`), task/ordered lists, clickable `https://` & `file:///` links opening `FilePreviewBottomSheet` with line-range highlighting (`#L10-L25`), inline images with pinch-to-zoom Lightbox, `UserMessage` image thumbnails, `InteractiveChoiceCard`, `LivePlanChecklistCard`, and Quick Reply suggestion chips.
- **Unified Loading Spinners & UX Polish (`setup_ui/index.html`, `gui.rs`, `GravityComponents.kt`, Android screens)**:
  - Added `.gr-spinner` + IPC `action_status` tracking + toast feedback in PC Setup Dashboard, and `loading` button states + `busyActions` / `InlineLoadingBanner` across Android screens and Fallback Web UI.
- **Power Features (Sprint 9)**:
  - **Streaming ANSI Remote Task Terminal**: Added WebSocket `GET /ws/projects/{id}/tasks/stream` with live ANSI-colored log streaming and `Ctrl+C` process-tree cancellation (`DiffScreen.kt`, `server.rs`).
  - **Enhanced Chat Actions & Turn Stats**: Added In-Chat Search, Export `.md`, Copy Plain Text (`stripMarkdownToPlainText`), Edit & Resend on user messages, and turn timing/throughput stats (`4.2s · 185 ch/s`).
  - **Git Branch Switcher & AI Commit Message**: Added `/api/projects/{id}/git/branches`, `/checkout`, and `/suggest-commit`.
  - **Biometric / Device Lock**: Added zero-dependency platform `BiometricPrompt` lock overlay (`BiometricLockHelper.kt`, `MainActivity.kt`, `SetupScreen.kt`) with 30s background relock grace period.
  - **Android Home Screen Widget**: Added `GravityStatusWidgetProvider` displaying PC online status, pending approvals, primary quota %, and 1-tap Workspace & Voice Prompt launchers.
  - Expanded automated unit tests to **33 Rust tests** (`pcSetup/`) and **36 Android tests** (`Phase5EdgeCaseTest.kt` + existing suites).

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
