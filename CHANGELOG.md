# Changelog

All notable changes to **Gravity Remote** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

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
