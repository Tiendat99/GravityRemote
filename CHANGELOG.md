# Changelog

All notable changes to **Gravity Remote** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [3.0.0] - 2026-12-25

### Added & Changed
- **Phase 13 — Cross-Vendor AI Workstation Cockpit Pivot (`Sprints 30–33`, `EC-125..EC-136`)**:
  - **Neutral Multi-CLI Default Provider (`pcSetup/crates/core/src/providers/registry.rs`, `crates/agent/src/server/{mod.rs, providers.rs}`, `mobileSetup/...`)**: Added `resolve_effective_default` and exposed `effective_default_provider` across `/api/health` and `/api/providers` (preserving `default_provider` for backward compatibility); neutralized default UI copy across Android, PC Setup GPUI, and PWA so no single vendor is privileged.
  - **Quota-Aware 1-Tap Failover & Experimental Custom Provider Schema (`pcSetup/crates/agent/src/stats.rs`, `crates/core/src/providers/custom.rs`, `QuotaFailoverResolver.kt`)**: Added `classify_quota_or_rate_limit_error`, `recommend_failover_target` (skipping unauthenticated providers), and a 1-tap switch banner in `WorkspaceScreen`; added strict SSRF-hardened validation schema for `data/custom_providers.json` marked `custom_providers_experimental: true` (listing/validation only).
  - **Multi-CLI Worktree Arena (`pcSetup/crates/agent/src/{arena.rs, server/arena.rs}`, `ArenaSheet.kt`, `web_ui/app.js`)**: Race 2–3 installed AI CLIs concurrently in isolated Git worktrees, compare diff stats, preview merges safely (`dry_run = true` default + confirmation), terminate losing CLI subprocesses cleanly before removing worktrees (`stop_session_process`), and bound in-memory runs (`MAX_STORED_ARENA_RUNS = 32`). Gated in Tools to appear only when ≥ 2 CLIs are ready.
  - **Remote File Explorer & MCP/Rules Studio (`FileExplorerSheet.kt`, `McpStudioSheet.kt`)**: Browse project source trees with human-readable sizes, block binary prompt insertion, append backticked paths without overwriting drafts (`__APPEND__:`), and inspect/approve `.mcp.json` / `AGENTS.md` with biometric step-up under a collapsible **Advanced** menu.
- **1-Click Beginner Setup & UX Simplification**:
  - **PC Setup (`installer.rs`, `app_state.rs`, `overview_view.rs`, `qr_view.rs`, `mod.rs`, `settings_view.rs`)**: `OneClickSetup` continues cleanly if `agy` fails when Claude Code or Codex is already installed, shows busy state, and automatically opens the QR pairing window upon completion; fixed `action_mode` (ready CLIs open login instead of reinstalling), `GuidedCliTerminal` direct `powershell.exe` spawn (`CREATE_NEW_CONSOLE`), QR bounds check, and draft/tab clobbering.
  - **Android & PWA Cleanup**: Removed internal/technical jargon across UI (`-SkipNativeBuild`, `FR-34`, `OTPT/SAS`, `PowerCreateRequest`, `SC_MONITORPOWER`, `OSC 133`, `DPAPI`, `EngineHolds`, `WoL`, `anti-S0ix`, `SHA-256`, `raw JSON`, stale `PIN` labels); hid duplicate bottom nav on empty hero and extra hero row; added confirmation dialogs for destructive actions (remove PC, delete schedule, close session, force-overwrite rewind); made `HistoryDrawer` full-text search hits clickable; fixed `DiffScreen` overlapping Tasks tab, `CodeReviewSheet` stuck `fixingIds`, and API 35 bar color deprecation warnings.
- **Security, Stability & CI Fixes**:
  - Fixed SSRF host/authority validation & expanded `RESERVED_IDS` in `custom.rs`, Codex `"not logged in"` auth false positive & enabled overlay & semver punctuation trimming in `registry.rs`, tray command injection (`powershell.exe -NoExit` + `.current_dir`) in `tray.rs`, `used_pct` vs `utilization` scaling and partial trailing JSONL reads in `stats.rs`, and `Instant::checked_sub` panic guard in `server/mod.rs`.
  - Fixed Clippy lints (`strip_prefix`, char arrays, `sort_by_key`, moved `git_service.rs` `#[cfg(test)] mod tests` to EOF) and updated `StartupAndUiTest` (`AppLanguage.EN` + neutralized hero assertion).

## [2.5.0] - 2026-12-18

### Added & Changed
- **Sprint 26 — Anti-S0ix Focus Mode & 100% Portable ZIP PC Host (`EC-99..EC-105`, `EC-116`)**:
  - **Anti-S0ix Focus Guard (`pcSetup/crates/core/src/win.rs`, `crates/agent/src/{session_manager/mod.rs, server/host_control.rs, tray.rs}`, `mobileSetup/...`)**: Replaced `SC_MONITORPOWER = 2` with `PowerCreateRequest` (`PowerRequestSystemRequired`, `PowerRequestExecutionRequired`, `PowerRequestDisplayRequired`) + 45s heartbeat and `SetThreadExecutionState`; added optional multi-monitor pure-black Win32 overlay (`500ms` grace, keyboard/mouse auto-dismiss, `POST /api/focus-mode/overlay`) plus `GetSystemPowerStatus` / `GetPwrCapabilities` (`AoAc`) power telemetry & warnings (`power_warnings`).
  - **100% Portable ZIP Host (`pcSetup/crates/core/src/{config.rs, dpapi.rs, startup.rs, updater.rs}`, `crates/setup/src/{installer.rs, cli.rs}`, `pcSetup/build_release.ps1`, `.github/workflows/release.yml`)**: Co-located all runtime state in `data/` next to `GravityRemote.exe`; added atomic `data/host_status.json`, Portable write-access preflight, cross-machine DPAPI archival (`data/logs/dpapi_migrated_<ts>/`), 1-click `%LOCALAPPDATA%\GravityRemote` legacy migration, Task Scheduler executable auto-relocation (`sync_startup_task_if_moved`), zero ARP/StartMenu Registry writes, In-Place Portable ZIP Self-Update (`--apply-portable-update --target-dir`, Zip-Slip/symlink + `MZ` + SHA-256 + Ed25519 verification), and GitHub Release packaging `GravityRemote-PC-v2.5.0-win64-portable.zip`.
- **Sprint 27 — PC-Authoritative Canonical History & 2-Way Live Sync (`EC-106..EC-112`)**:
  - **Canonical Store & 0-Subprocess JSONL Replay (`pcSetup/crates/core/src/{acp.rs, providers/{claude.rs, codex.rs}}`, `crates/agent/src/{history_store.rs, watcher.rs, session_manager/*, server/{history.rs, mod.rs, ws.rs}}`)**: Added SQLite WAL `data/history_index.db` (`HistoryStore`) with alias resolution; full 0-subprocess Claude & Codex JSONL history readers + pre-hydrated synchronous `open_conversation`; `access_mode` (`ready` / `needs_trust` / `read_only`) with `POST /api/projects/trust-from-conversation/{id}` and `POST /api/conversations/{id}/continue-context`; cursor-paginated `GET /api/conversations/{id}/messages?before_seq=&after_seq=&limit=80`; and incremental byte-offset + 256B anchor `watcher.rs` live-tailer emitting `history_sync_delta`.
  - **Zero Local Chat Cache on Android**: Removed `ConversationCacheRepository.kt` and auto-purged legacy `filesDir/gravity_conversations/`; switched `MultiPcCoordinator.kt`, `WorkspaceScreen.kt`, and `WorkspaceChatComponents.kt` to RAM-only PC-authoritative paginated sync (`limit=80` + *"Load older messages"*), 1-tap `needs_trust` & context-linked continuation banners, and clean Offline PC WoL/Retry card.
- **Sprint 28 — Zero Manual Entry, Pure QR v2 & Web PWA Magic-Link (`EC-113..EC-115`)**:
  - **Backend & Web PWA (`pcSetup/crates/agent/src/{auth.rs, server/{mod.rs, security.rs}}`, `pcSetup/assets/web_ui/{index.html, app.js}`)**: Locked `POST /api/pair` to `410 Gone`; added `POST /api/pair/pwa/start` and `POST /api/pair/pwa/exchange` single-use OTPT + `HMAC-SHA256` + 6-char SAS handshake; replaced PWA manual URL/PIN login with `#pair=<challenge>.<otpt>` Magic-Link + immediate `history.replaceState` scrubbing using strictly DOM-safe nodes.
  - **Android Pure QR v2 & Gallery Picker (`QrPayloadParser.kt`, `QrScannerSheet.kt`, `PcFleetScreen.kt`, `WorkspaceScreen.kt`, `MultiPcCoordinator.kt`)**: Enforced `gravity://pair/v2` only (with legacy QR upgrade notice); added *"Pick QR from gallery"* (`PickVisualMedia` + ZXing `RGBLuminanceSource`); removed `ManualPcDialog`, `PairPinDialog`, `+` manual button, `pairAndSavePc()`, manual `tailscaleUrl` input (kept display name + WoL MAC), and unpaired LAN discovery cards.
- **Sprint 29 — Selection Options Dedup, Minimalist Mobile UI & Native Rust GPUI PC App (`EC-117..EC-124`)**:
  - **Native Rust GPUI PC UI (`pcSetup/crates/setup/src/{main.rs, gui.rs, ui/*}`)**: Replaced WebView2 UI with `gpui 0.3.0` (`1080×720`, OLED Obsidian / Alabaster Light), custom titlebar, Zed/Linear 4-tab layout, GPU vector QR v2 + 120s countdown + inline SAS Accept/Reject cards, Portable migration/DPAPI/write-error alerts, native folder picker, optimistic VI/EN toggle, and in-place ZIP updater.
  - **Android Choice Dedup & Minimalist UI (`WsModels.kt`, `SessionStreamStore.kt`, `RichChatComponents.kt`, `WorkspaceScreen.kt`, `Theme.kt`, `HistoryDrawer.kt`)**: Deduplicated `choice_prompt` & `[1]/[2]/[3]` markdown options; refined `InteractiveChoiceCard` (16dp numbered cards + multi-select + *Other*); simplified 3-part Top Bar, bottom composer padding (`64.dp`), Claude-style floating pill nav, and `.navigationBarsPadding()` on `FilePreviewBottomSheet`.

## [2.4.0] - 2026-12-17

### Added
- **Sprint 24 — Smart Run Launcher, Hidden PowerShell ConPTY OSC 133 & Terminal Backpressure (`EC-92..EC-93`)**:
  - **Windows ConPTY OSC 133 & Credit Backpressure (`pcSetup/crates/core/src/conpty.rs`, `pcSetup/crates/agent/src/terminal/{mod.rs, osc133.rs, backpressure.rs}`)**: Implemented native Win32 `CreatePseudoConsole` (`ProcessJobObject` + hidden `STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW` bootstrap) launching PowerShell with `-NoExit -EncodedCommand` wrapping `Global:Prompt` and `Global:PSConsoleHostReadLine` to emit exact `OSC 133;A/B/C/D;<exitCode>;gravity` markers; added chunk-tolerant `Osc133Parser`, ANSI/OSC stripper, Credit-Based Backpressure (`256 KB` ring backlog, pause > `200 KB` unacked, resume < `20 KB`, `5s` stall auto-release), 6-terminal/project limit, and **`typing-guard`** (blocking AI writes within `1000ms` of user keystroke, after `133;B` partial input, or in `plan` mode).
  - **Smart Run Engine (`pcSetup/crates/agent/src/{smart_run.rs, git_service.rs, server/tasks.rs}`)**: Added `<= 256 KB` manifest fingerprinting (`package.json` + lockfile PM detection, `Cargo.toml`, `pyproject.toml`, `docker-compose.yml`, `gradlew`, `Makefile`) with `Task`/`Service` classification, `5s` stop grace, risk tags, `.gravity/smart-run.json` worktree copy on worktree creation, `4 KB` rolling `http://localhost:<port>` service readiness (`starting -> ready`), `1.2s` silence interactive stdin prompt detection + quick replies, SHA-256 `(exit_code, last_600_chars)` memoized failure diagnosis, and 6 new In-App MCP tools (`read_run_output` <= `64 KB`, `list_terminals`, `open_terminal`, `read_terminal`, `run_in_terminal`, `send_keys`).
  - **Android & DOM-Safe PWA (`SmartRunSheet.kt`, `TaskTerminalController.kt`, `WorkspaceComposer.kt`, `WorkspaceScreen.kt`, `web_ui/*`, `Sprint24SmartRunTerminalTest.kt`)**: Added Smart Run Tasks/Services sheet with risk badges, `ready` Service URL launcher + Restart/Stop, interactive Stdin Quick-Reply chips, *"Insert Error into Chat"* draft handoff (no auto-send), PowerShell OSC 133 terminal tab with ack backpressure, and `$terminal` composer chip autocomplete.
- **Sprint 25 — Scheduled Tasks `/loop`, Cross-Session Orchestration, 3-CLI Full-Text Search & Local Proxy (`EC-94..EC-98`)**:
  - **Scheduler & Unattended Gate Latch (`pcSetup/crates/agent/src/{scheduler.rs, session_manager/*, server/{stage11.rs, ws.rs}}`)**: Added 5-field cron, `every >= 5m`, `once`, and `/loop <interval> <prompt>` (7-day expiry, active-turn deferral); 30s tick loop detecting PC sleep > `5m` -> `60s` wake stabilization -> `3` catch-up jobs/tick; `EngineHolds` fail-fast until `resetsAt`; AI Bypass Safety (forbidding `auto`/`bypass` schedules and requiring explicit user confirmation); stale clean-worktree pruning above `10` runs while retaining reply summaries; and **Unattended 45m Gate Deadline Latch** auto-denying subsequent gates with `delay = 0`.
  - **Cross-Session Messaging & Depth-1 Nesting (`pcSetup/crates/agent/src/{orchestration.rs, app_mcp/*}`, `core/src/config.rs`)**: Added `#session` peer messaging (`linked_project_ids`), **`PeerLoopGuard`** (soft hint at hop 6, user confirmation gate at hop 10 or > 5 messages/turn to same target), anti-hallucination **`ask-gate`** verifying verbatim `user_request` in recent human prompts or workspace rules before delegating cross-engine, hard nesting cap `depth <= 1` with auto-worktree on parallel sub-tasks, and MCP tools (`save_schedule`, `delete_schedule`, `send_message_to_session`, `start_session`, `run_cross_engine_agent`).
  - **3-CLI Anchor-Verified Incremental Search & Local Provider Proxy (`pcSetup/crates/agent/src/{search.rs, provider_proxy.rs}`, `core/src/{dpapi.rs, providers/claude.rs}`)**: Added `ScanCursor` with 256-byte tail anchor verification (up to `4,096` files), raw UTF-8 case-insensitive pre-filter skipping non-matching files before JSON parsing, 32-session LRU + 30s negative cache, ±60-char snippet extraction, and instant per-client cancellation on new keystrokes (`< 200ms`-class across >50 MB); added optional `127.0.0.1:0` Anthropic <-> OpenAI SSE/tool translation proxy with Windows DPAPI API key encryption (`provider_proxy.dpapi`), default HTTPS-only external upstream enforcement, 100% log secret redaction, and `ANTHROPIC_BASE_URL`/`ANTHROPIC_API_KEY` wiring.
  - **Android & DOM-Safe PWA (`SchedulesScreen.kt`, `HistoryDrawer.kt`, `SetupScreen.kt`, `MainActivity.kt`, `web_ui/*`, `Sprint25SchedulesSearchProxyTest.kt`)**: Added Schedules & `EngineHolds` UI, `#session` composer chip autocomplete, 3-CLI Full-Text Search snippet preview with cancel-on-type, and Local Provider Proxy settings card.
- **Verification**: All workspace checks green at release bump (`2.4.0`): **103/103 Rust tests** (`cargo test --workspace --locked -- --test-threads=2`: `45` `core` + `55` `agent` incl. `test_ec92..test_ec98`, real Windows PowerShell ConPTY `test_ec93`, & strict DOM-safety check + `2` `mobile-bridge` + `1` `setup`), `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings), `node --check assets/web_ui/{app.js, sw.js}`, and **97/97 Android unit tests** across 22 suites (`GRADLE testDebugUnitTest --no-daemon --console=plain` under JDK 21).

## [2.3.0] - 2026-12-16

### Added
- **Sprint 21 — 3-CLI Driver Hardening, Warm Pool, Real Quota & Cost Insights (`EC-80..EC-85`)**:
  - **Core Providers (`pcSetup/crates/core/src/{acp.rs, agy.rs, config.rs, providers/*}`)**: Expanded `ProviderCapabilities`, added `ProviderEvent::RateLimitsUpdated`, cross-provider env scrubbing, 32 MiB bounded NDJSON line reader, 3-layer AGY usage envelope parser, `auth_verification` (`Verification required`) classification, Claude Code 6 boot kill-switches + `McpReadinessGate` + `STUCK_MCP_SERVERS` + held-card deny response, and OpenAI Codex 27 `CODEX_OPT_OUT_NOTIFICATIONS` + analytics opt-out + `-32001` backoff + `excludeTurns: true` + worktree auto-trust + reasoning effort clamping.
  - **Agent Streaming, Warm Pool & Quota (`pcSetup/crates/agent/src/{session_manager/{coalescer.rs, warm_pool.rs, acp_loop.rs, provider_loops.rs, mod.rs}, stats.rs, push_service.rs, server/mod.rs}`)**: Added `DeltaCoalescer` (16ms/50ms + structural flush), `CrashLoopBreaker` (3 exits/60s -> 60s cooldown), `WarmPoolManager` + `corpse-adopt` re-drive + `BurnForecast` + Idle Auto-Compact + `HeldCardsStore`, real 3-CLI quota (`GET /api/usage`) + Near-Limit Triage (`POST /api/sessions/{id}/triage-stop`) + incremental JSONL Warm/Cold Cost Insights (`GET /api/stats/insights`, `GET /api/sessions/{id}/burn-forecast`), and Windows Codex `thread/archive -> unarchive` stop trick.
  - **Android & DOM-Safe PWA (`QuotaSessionsScreen.kt`, `WorkspaceComposer.kt`, `WorkspaceScreen.kt`, `web_ui/*`, `Sprint21EngineIntelligenceTest.kt`)**: Added `BurnForecast` pill, 3-CLI headroom cards, Near-Limit Triage Stop, and Warm/Cold Cost Insights + 24h activity heatmap.
- **Sprint 22 — In-App Streamable-HTTP MCP Server, `StatusMachine` & Turn UX Pro (`EC-86..EC-89`)**:
  - **In-App MCP Server & Deterministic Sync (`pcSetup/crates/agent/src/{app_mcp/{mod.rs, tools.rs}, session_manager/{status.rs, mod.rs}, server/{ws.rs, mod.rs}}`)**: Added `127.0.0.1:0` Streamable-HTTP MCP with Origin/Host/constant-time 32-byte Bearer checks, sub-agent tool restriction, `wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`, and 3-CLI injection helpers; added `StatusMachine` (`awaiting_permission` > `awaiting_input` > base activity) + `state_reconcile`, `PromptMirror` (60s UUID + multiset text dedup), Read-Only Side Chats (`/aside`, `/asides` preserving main replay buffer), mid-turn `SteerFloat`/`QueueTail`/early-stop unsend (`prompt_unsent`), and Cross-Engine Turn Fork (`/fork`, <= 8 KB transcript carry + Codex 2-hop carry metadata).
  - **Android & DOM-Safe PWA (`SideChatSheet.kt`, `WorkspaceScreen.kt`, `WorkspaceChatComponents.kt`, `SessionStreamStore.kt`, `MultiPcCoordinator.kt`, `web_ui/*`, `Sprint22McpStatusAndTurnUxTest.kt`)**: Added Read-Only Side Chat sheet (`Simple` mode default ON, `MessageChip`, *"Cần bạn quyết định"* highlight card, *Break down*), Next-Step `wrap_up` card, collapsible `PlanCard`, `TurnSticky`, `EditRollup`, `SteerFloat` & interactive `QueueTail`, `prompt_unsent` composer restore, `MIN_LIVE_MS = 1200` + `smoothWordBoundarySplit`, and Cross-Engine Turn Fork UI.
- **Sprint 23 — Time Machine, Two-Tier Rewind, Guided Code Review & Pro Git (`EC-90..EC-91`)**:
  - **Time Machine & Provenance Gate (`pcSetup/crates/agent/src/{timeline.rs, server/{timeline.rs, mod.rs}}`)**: Added append-only project JSONL (`timelines_dir()`), `<20ms`-class byte-offset index + on-demand `seek + read_exact`, atomic 30-day prune, Turn Gloss sidecar, and Two-Tier Rewind enforcing **FR-34 Provenance Gate** (`409 Conflict` when touched files are `unclassified` or `diverged` unless `force_overwrite = true`).
  - **Scratch `GIT_INDEX_FILE` Partial Hunk Commit & Push Recovery (`pcSetup/crates/agent/src/{git_service.rs, server/projects.rs}`)**: Added unified diff hunk parser, RAII `GIT_INDEX_FILE` partial hunk commit (`read-tree HEAD` -> `apply --cached` -> `write-tree` -> `commit-tree` -> `update-ref HEAD`, never touching real `.git/index`), `detect_partial_commit_build_break` warning, 7-kind `diagnose_git_push_error`, `recover_git_push` (`pull_and_push`, `switch_https`, `trust_host_key`, `open_draft_pr`), and `/review/start`.
  - **Android & DOM-Safe PWA (`TimeMachineSheet.kt`, `CodeReviewSheet.kt`, `DiffScreen.kt`, `WorkspaceChatComponents.kt`, `web_ui/*`, `Sprint23TimeMachineReviewGitTest.kt`)**: Added Time Machine modal/sheet + Two-Tier Rewind & FR-34 conflict surface, `FindingsBar` + `BranchSafetyGuard` + `Fix` -> `Fixing…`, partial hunk commit selector, and 1-tap Push Recovery actions.
- **Verification**: All workspace checks green at release bump (`2.3.0`): **93/93 Rust tests** (`cargo test --workspace --locked -- --test-threads=2`: `44` `core` + `46` `agent` + `2` `mobile-bridge` + `1` `setup`), `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings), `node --check assets/web_ui/{app.js, sw.js}` + strict DOM-safety check, and **93/93 Android unit tests** across 20 suites (`GRADLE testDebugUnitTest --no-daemon --console=plain` under JDK 21). Note: `claude`, `codex`, and `gh` CLIs were not installed on the local verification PC and were verified via mock stdio / unit / golden-fixture suites.

## [2.2.0] - 2026-12-14

### Added
- **Sprint 18 — Zero-Payload Push & Adaptive Battery (`EC-76`)**:
  - **PC Agent Push Service (`pcSetup/crates/agent/src/{push_service.rs, server/push.rs, tray.rs}`, `core/src/{dpapi.rs, config.rs}`)**: Implemented RFC 8291/8188 Web Push (`aes128gcm` P-256 E2EE + VAPID ES256 JWT) and UnifiedPush/`ntfy` Zero-Payload wakeup envelopes (0 bytes of source code, prompts, paths, or commands sent through 3rd-party push relays), failure-streak dedup, 10-minute quota-cycle dedup, automatic `404`/`410` endpoint pruning, DPAPI-encrypted `push_subscriptions.dpapi` bound to `token_id` with automatic cleanup on device revoke / Revoke All, `/api/push/{vapid-public-key,subscriptions,test}`, and `pc_fingerprint` in `/api/health`.
  - **Android Adaptive Power & Priority Queue (`PushWakeupManager.kt`, `UnifiedPushReceiver.kt`, `AdaptivePowerPolicy.kt`, `AgentMonitorService.kt`, `HistoryDrawer.kt`, `SetupScreen.kt`)**: Added 256-bit `ntfy` topic setup + `CryptoTokenVault`-encrypted `pushAuthToken`, instant `< 1s` push wakeup directly to PC over encrypted LAN/Iroh, 5-minute screen-off idle WebSocket sleep mode (`PUSH_SLEEP`), and *"Needs You"* priority sorting with wait-duration labels on drawers and notifications.
- **Sprint 19 — Full Commercial-Grade PWA (iOS/Web) & Tailscale Serve HTTPS (`EC-77`)**:
  - **Full DOM-Safe PWA (`pcSetup/assets/web_ui/{manifest.json, sw.js, icons/*.svg, index.html, style.css, app.js}`)**: Added installable iOS/Web PWA manifest, offline app-shell Service Worker with Web Push `notificationclick` deep-linking, iOS safe-area layout, Multi-CLI Provider switcher & Handoff, reasoning effort selector, nested lists, `<details>`, DOM Math, pure-SVG Mermaid diagrams (with Diagram/Source toggle), image Lightbox, `file:///` Code Viewer (`#L` highlighting), Diff + Git checkout/stage/suggest/commit/pull/push, Multi-CLI quota, ANSI Task Terminal via `ws-ticket`, and WebAuthn Face ID / Touch ID screen lock — strictly DOM-safe (zero `.innerHTML`/`eval`).
  - **1-Tap Tailscale Serve HTTPS & Loopback Isolation (`network.rs`, `gui.rs`, `setup_ui/index.html`, `server/security.rs`)**: Added 1-tap `tailscale serve --bg https / http://127.0.0.1:<port>` setup controls, updated `permissions-policy` (`publickey-credentials-get=(self), microphone=(self)`) & Strict CSP (`worker-src 'self'; manifest-src 'self'`), and blocked Tailscale Serve proxied headers (`Tailscale-User-Login` / `X-Forwarded-Proto` / non-loopback `Host`) from bypassing physical PC loopback routes (`403 Forbidden`).
- **Sprint 20 — Git Worktree Isolation Pro & Inline Voice-to-Prompt (`EC-78`, `EC-79`)**:
  - **PC Worktree Engine & Ownership Handover (`core/src/config.rs`, `agent/src/{git_service.rs, session_manager/mod.rs, server/{worktree.rs, transcribe.rs, mod.rs}}`)**: Added isolated worktree creation at `%LOCALAPPDATA%\GravityRemote\worktrees` (`>= 500 MiB` Win32 `GetDiskFreeSpaceExW` check), `.worktreeinclude` seeding (`!` negation, `**`), UUID-stash `carryChanges` with automatic `giveBack` rollback on conflict, `worktreeFacts` (+ `> 7` days stale warning), mandatory `git merge-tree --write-tree --name-only` dry-run + 2-step merge confirmation, automatic ownership handover to the oldest surviving session when closing a shared parent session, `/api/sessions/{id}/{diff,worktree/facts,worktree/carry,worktree/merge,worktree}`, and optional local Whisper `POST /api/transcribe` (`<= 5 MiB` guard).
  - **Android & PWA Inline Voice + Worktree UI (`InlineVoiceHelper.kt`, `WorkspaceComposer.kt`, `SessionControlSheet.kt`, `WorkspaceScreen.kt`, `DiffScreen.kt`, `web_ui/*`)**: Upgraded Android voice input to inline `SpeechRecognizer` with live RMS waveform bars, bilingual `VI`/`EN` locale toggle, and `composerDraftByScope` / `localStorage` draft survival on disconnect; added PWA Web Speech API inline dictation and Worktree create/carry/diff/merge-dry-run/delete UI across Android and PWA.
  - **Verification**: Expanded automated verification to **79/79 Rust tests**, `cargo clippy --workspace --all-targets --locked -- -D warnings` (0 warnings), and **83/83 Android unit tests** across 17 suites (`Sprint18PushAdaptiveBatteryTest.kt`, `Sprint20WorktreeVoiceTest.kt`, plus all prior suites).

## [2.1.0] - 2026-12-10

### Added
- **Sprint 16 — Security Hardening (PC + Android + DOM-Safe `web_ui`)**:
  - **Windows DPAPI & Error Scrubbing (`pcSetup/crates/core/src/{dpapi.rs, error_scrub.rs, win.rs}`)**: Encrypted PC identity (`pc_identity.dpapi`) and auth tokens (`tokens.dpapi`) via Windows DPAPI (`CryptProtectData`/`CryptUnprotectData`), added privacy-safe diagnostic/log scrubber, and added `atomic_write_bytes` + `rename_retrying` (5×200ms AV-lock resilience).
  - **Ed25519 Update Signature Verification (`updater.rs`, `.github/workflows/release.yml`)**: Added Ed25519 signature verification alongside SHA-256 checksums for GitHub Releases self-updates.
  - **Auth, Transport & Server-Side Safety (`auth.rs`, `audit.rs`, `danger.rs`, `server/{mod,security,ws,projects,tasks}.rs`, `session_manager/*`, `tray.rs`)**:
    - Added 120s RAM-only Pairing Window with 256-bit OTPT (`subtle` constant-time), 6-char SAS verification, and loopback-only physical Accept; Dual Rate-Limit + 15-minute Global Circuit Breaker; Scoped Tokens with Refresh Rotation; 30s 1-use `POST /api/auth/ws-ticket` (blocking long-lived `?token=` on `/ws/*`); redacted `/api/health` for unauthenticated remote callers; Host/Origin anti-CSWSH checks ignoring spoofed `X-Forwarded-For`/`CF-Connecting-IP`; and Strict CSP.
    - Added **Server-Side Danger Clamp** across 14 `DangerKind` categories (clamping `allow-always` to `allow-once`, downgrading `Edit`/`Write` session approvals to turn scope, `commandPrefix` checks, and `.mcp.json` fail-closed approval), rotating `audit.jsonl` (10 MB), and Tray/Setup Kill-Switches (**Pause Remote** / **Revoke All**).
  - **100% DOM-Safe Fallback Web UI (`pcSetup/assets/web_ui/app.js`)**: Rewrote rendering to DOM-safe `renderMarkdownDom` + `replaceChildren` with zero `.innerHTML`/`insertAdjacentHTML` usage.
  - **Android Step-Up Biometric & Pairing v2 (`QrPayloadParser.kt`, `BiometricLockHelper.kt`, `ApprovalBannerCard.kt`, `SessionControlSheet.kt`, `DiffScreen.kt`, `GravityApiClient.kt`)**: Added `gravity://pair/v2` HMAC/SAS parser, `ws-ticket` & `mcp/approve` client support, and mandatory `BiometricPrompt` step-up authentication for dangerous approvals, `auto` mode, and sensitive Git actions.
- **Sprint 17a — Embedded Iroh PC Tunnel, `mobile-bridge` Local Proxy & CI Native Toolchain (`pcSetup/` & `mobileSetup/`)**:
  - Added `pcSetup/crates/agent/src/remote_tunnel.rs` embedding **Iroh 1.6.0** in-process (`gravity-remote/pair/1` & `gravity-remote/tunnel/1` ALPNs, default-deny QUIC handshake via `EndpointHooks::after_handshake`, in-process Axum bridge attaching `PeerTransportContext`, Default/Custom/Disabled relay modes, rate-limited Windows Toast notifications, `< 1s` QUIC revocation on Revoke/Pause, and strict `allow_lan = false` loopback-only mode).
  - Added `pcSetup/crates/mobile-bridge` (Rust + UniFFI 0.33 `GravityTunnelBridge` + Authenticated Local Proxy on `127.0.0.1:0` requiring constant-time `X-Gravity-Local-Secret` and issuing TCP `RST` on mismatch), `NativeTunnelBridge.kt`, ProGuard keep rules, `-SkipNativeBuild`/`-AbiSplits` in `build_apk.ps1`, and `cargo-ndk` + `uniffi-bindgen` cross-compilation in `android-ci.yml` & `release.yml`.
- **Sprint 17b — Android Local Proxy Integration & Smart Failover UI (`mobileSetup/`)**:
  - Wired `mobile-bridge` Authenticated Local Proxy (`X-Gravity-Local-Secret`) into shared OkHttp interceptors across `GravityApiClient`, `WsSessionClient`, and Coil 3 `GravityMediaLoader`.
  - Added `TransportFailoverPolicy.kt` and `NetworkMonitor` integration in `MultiPcCoordinator.kt` for automatic `Direct LAN -> Iroh P2P -> Iroh Relay` failover with 10s hysteresis, `gravity://pair/v2` + 6-char SAS pairing flow, and live transport badges (`LAN` / `P2P` / `Relay`) in `PcFleetScreen.kt`, `WorkspaceScreen.kt`, and `SetupScreen.kt`.
  - Expanded automated test coverage with `Sprint16SecurityHardeningTest.kt`, `Sprint17aNativeBridgeTest.kt`, `Sprint17bTunnelFailoverTest.kt`, and Rust workspace tests (**68 Rust unit tests** passing).

## [2.0.0] - 2026-12-08

### Added
- **Sprint 13 — PC Multi-CLI Provider Abstraction, Auto-Detect & Zero-Spawn ACP History (`pcSetup/`)**:
  - Added `crates/core/src/providers/{mod.rs, registry.rs, antigravity.rs}` defining `ProviderId` (`antigravity`, `claude_code`, `codex`), `ProviderCapabilities`, `ProviderStatus`, normalized `ProviderEvent`, `ProviderDriver`, and parallel singleflight `ProviderRegistry` with zero-cost auth detection and hot-plug refresh (`EC-43`, `EC-63`).
  - Added zero-subprocess in-process SQLite reader (`acp::list_local_acp_conversations` via `rusqlite` bundled) for Antigravity's `conversation_summaries.db`, eliminating passive `agy acp --stdio` spawns on cache misses.
  - Replaced PowerShell Registry PATH lookup in `win::read_process_path_from_registry()` with native Win32 Registry API (`RegOpenKeyExW` / `RegQueryValueExW`) + `read_fresh_windows_path_entries()`.
  - Extended `BridgeConfig` (`default_provider`, `providers`, `max_live_sessions` alias, per-project `default_provider`), `SessionManager` (`provider`, `provider_session_id`, `reasoning_effort`, `providers_v`, `running_sessions_count`, `last_activity_at`), and backward-compatible HTTP/WS APIs (`GET /api/providers`, `POST /api/providers/{id}/refresh`, extended `/api/health`, `/api/models`, `/api/usage`, `/api/conversations`, `/api/sessions`, and `/ws/events` `providers_v` / `providers_updated`) (`EC-56`).
  - Modularized PC Agent (`server/{mod,projects,providers,ws,media,tasks}.rs`, `session_manager/{mod,acp_loop,acp_codec}.rs`) and Android (`WorkspaceScreen.kt`, `WorkspaceComposer.kt`, `WorkspaceChatComponents.kt`, `CoordinatorModels.kt`, `TaskTerminalController.kt`), and archived v1.0–v1.5.1 plan history to `docs/PLAN_ARCHIVE_V1.md`.
  - Expanded Rust workspace unit & integration tests from 33 to **38 passing tests** (`cargo clippy --workspace --all-targets -- -D warnings` clean).
- **Sprint 14 — Claude Code & OpenAI Codex Drivers (PC End-to-End) (`pcSetup/`)**:
  - Implemented `crates/core/src/providers/claude.rs` (`ClaudeCodeDriver`, `ClaudeProcess` bidirectional `stream-json` over stdio with `HIDDEN_BG_CREATION_FLAGS` + `ProcessJobObject`, inline `Edit`/`Write` diff extraction, `TodoWrite` plan mapping, `AskUserQuestion` choice prompts, `control_request` approval & `interrupt`/`set_model`/`set_permission_mode`, zero-subprocess `~/.claude/projects` JSONL reader with Unicode/space Windows `cwd` support, and `CLAUDE.md`/`.claude/commands`/`.mcp.json` capability discovery).
  - Implemented `crates/core/src/providers/codex.rs` (`CodexDriver`, `CodexAppServerProcess` JSON-RPC 2.0 over stdio, automatic capability detection + graceful `codex exec --json` fallback for older CLI builds, `commandExecution`/`fileChange` approval + `accept-edits` auto-approve, `localImage` attachments, zero-subprocess `~/.codex/sessions` rollout reader, and `AGENTS.md`/`config.toml` capability discovery).
  - Added `crates/agent/src/session_manager/provider_loops.rs` wiring live multi-provider session dispatch (`Antigravity`, `ClaudeCode`, `Codex`) into `SessionManager` with shared `ReplayBuffer`, JSONL persistence, LRU cap, 3s interrupt fallback, and lock-screen REST approval compatibility.
  - Extended `watcher.rs` to monitor `~/.claude/projects` and `~/.codex/sessions` (zero-subprocess, Gaming Mode aware) and updated `/api/models`, `/api/usage`, `/api/desktop/projects`, and `/api/projects/{id}/capabilities?provider=...` per provider.
  - Expanded Rust workspace tests from 38 to **47 passing tests** (Golden Fixture codecs + mock stdio E2E tests for Claude Code approval roundtrip and Codex `exec --json` fallback).
- **Sprint 15 — PC Setup Guided CLI Dashboard, Session Handoff & Android Sub-Accounts + Smart Startup (`pcSetup/` & `mobileSetup/`)**:
  - **PC (`pcSetup/`)**:
    - Added `POST /api/sessions/{id}/handoff` and `SessionManager::create_handoff_session()` preserving the source session while starting a target-provider session preloaded with a bounded 6–8 KB transcript + `git status -sb` summary (`EC-57`).
    - Added 3-card **AI CLI Engines** Guided Dashboard in `setup_ui/index.html` + `gui.rs` (`toggle_provider`, `refresh_providers`, `guided_cli_terminal` opening visible PowerShell with official Antigravity/Claude/Codex install & login commands, plus merged zero-subprocess 3-CLI project discovery) (`EC-62`).
    - Extended `diagnostics.rs` (`PreflightSummary.providers`) and `tray.rs` (per-engine active session breakdown + **Desktop Handoff** menu item opening Terminal in the most recent active project `cwd`).
  - **Android (`mobileSetup/`)**:
    - Added `AiProvider` (`ANTIGRAVITY` / `CLAUDE_CODE` / `CODEX`), `CliAccountKey`, WCAG AA provider badge colors (`Theme.kt`), backward-compatible `WorkspaceSessionState` + API/WS DTOs (`ApiModels.kt`, `WsModels.kt`, `GravityApiClient.kt`) (`EC-56`).
    - Added `SmartStartupResolver.kt` (1.5s grace window, Priority #0 deep-link override, soft auto-switch without mutating `lastActivePcId`, and Anti-Surprise late-online return chip) integrated into `MultiPcCoordinator.kt` and `WorkspaceScreen.kt` (`EC-51`, `EC-52`, `EC-58..EC-61`).
    - Added 2-tier CLI Sub-Account switcher + *"All CLIs"* toggle in `HistoryDrawer.kt`, provider context ribbon & Smart Startup banner in `WorkspaceScreen.kt`, provider-scoped models + `reasoningEffort` selector + Handoff actions in `SessionControlSheet.kt`, and `EXTRA_PROVIDER_ID` notification deep-linking in `ApprovalNotifier.kt` / `MainActivity.kt`.
  - **Verification**: Expanded automated test suites to **48/48 Rust tests** (`cargo clippy --workspace --all-targets -- -D warnings` 0 warnings) and **64/64 Android unit tests** (`Sprint15MultiProviderSmartStartupTest.kt` + existing suites with JDK 21).
- **Remote Host Self-Update & Focus Mode (`pcSetup/` & `mobileSetup/`)**:
  - **Focus Mode (Headless Prompt-Dedicated Host)**:
    - Added thread-affine `FocusPowerGuard` in `pcSetup/crates/core/src/win.rs` (`SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)` without `ES_DISPLAY_REQUIRED`, plus non-blocking `SendNotifyMessageW(HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER, 2)` so host displays turn off immediately and wake natively on keyboard/mouse input while keeping the PC awake).
    - Promoted Agent & child AI CLI process priority to `NORMAL_PRIORITY_CLASS` during Focus Mode, suppressed Gaming Mode throttling, extended idle session TTL to ≥ 30 minutes, paused passive disk/git/health polling in `watcher.rs` & `server/mod.rs`, and added a **Focus Mode** toggle to `tray.rs`.
    - Added authenticated endpoints `GET/POST /api/focus-mode` and `POST /api/focus-mode/display-off` in `pcSetup/crates/agent/src/server/host_control.rs`, `focus_mode` fields/capabilities in `/api/health`, and realtime WS event `focus_mode_changed`.
  - **Client-Triggered Remote Host Self-Update**:
    - Added `GET /api/host/update` and `POST /api/host/update/apply` in `pcSetup/crates/agent/src/server/host_control.rs` backed by `updater.rs` (HTTPS-only GitHub Releases `Tiendat99/GravityRemote/releases/latest`, PE + SHA-256 verification, single-flight lock, `409 requires_force` guard when AI sessions are running, headless `--auto-update --wait-pid` relaunch without popping GUI windows, and realtime WS `host_update_status` progress).
  - **Android UI & Coordinator**:
    - Extended `ApiModels.kt`, `WsModels.kt`, `CoordinatorModels.kt`, `GravityApiClient.kt`, and `MultiPcCoordinator.kt` with `setFocusMode`, `turnOffHostDisplay`, `checkHostUpdate`, `applyHostUpdate`, and automatic post-update `/api/health` reconnect polling.
    - Added quick **Focus Mode**, **Display Off**, and **Update Host (GitHub)** controls + `HostUpdateDialog` in `PcFleetScreen.kt`, and a Focus Mode action button + live Focus Mode / Host Update ribbons in `WorkspaceScreen.kt`.
  - **Verification**: Expanded automated suites to **51/51 Rust tests** (`cargo clippy --workspace --all-targets -- -D warnings` 0 warnings) and **67/67 Android unit tests** (`HostControlAndFocusModeTest.kt` + existing suites with JDK 21).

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
