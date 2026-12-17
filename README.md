<div align="center">

<img src="mobileSetup/app/src/main/res/drawable-nodpi/ic_brand_logo.png" alt="Gravity Remote Logo" width="96" height="96" />

# Gravity Remote

**Control and monitor your Windows AI coding sessions (Antigravity, Claude Code & OpenAI Codex) from Android or iOS/Web PWA over Direct LAN Wi-Fi, Standalone 4G/5G (Embedded Iroh E2EE), or Tailscale Serve HTTPS.**

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Tiendat99/GravityRemote?label=Release&color=0ea5e9)](https://github.com/Tiendat99/GravityRemote/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11%20%7C%20Android%208.0%2B%20%7C%20iOS%2FWeb%20PWA-38bdf8)](#direct-download)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

**English** | [**Tiếng Việt**](./README.vi.md)

</div>

---

## Direct Download

Click directly below to download the latest pre-built installers from [GitHub Releases](https://github.com/Tiendat99/GravityRemote/releases/latest):

| Platform | Package | Requirements | Direct Download |
| :--- | :--- | :--- | :--- |
| **Windows PC** | `Gravity-Remote-Setup.exe` | Windows 10 / 11 (`x86_64`), WebView2 Runtime | [**Download `.exe`**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/Gravity-Remote-Setup.exe) |
| **Android Mobile** | `GravityRemote.apk` | Android 8.0+ (`minSdk 26`, `targetSdk 35`) | [**Download `.apk`**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) |
| **Checksums** | `SHA256SUMS.txt` | Optional integrity verification | [**View SHA-256**](https://github.com/Tiendat99/GravityRemote/releases/latest/download/SHA256SUMS.txt) |

> [!TIP]
> You can also browse all versions and release notes on the [Releases page](https://github.com/Tiendat99/GravityRemote/releases).

---

## Key Features

<table>
<tr>
<td width="50%" valign="top">

### Windows PC Host (`pcSetup/`)
- **Multi-CLI Single Agent (`Antigravity` + `Claude Code` + `OpenAI Codex`)**: Run all 3 AI CLIs concurrently through a single `GravityRemoteAgent.exe` with native Win32 Registry PATH auto-detection, Guided Install/Login 3-card dashboard, hot-plug refresh, zero-subprocess local history readers (SQLite `conversation_summaries.db` + JSONL), and cross-provider **Session Handoff** (`POST /api/sessions/{id}/handoff`).
- **Focus Mode & Zero-Lag Gaming Mode**: Toggle **Focus Mode** from Mobile or System Tray to turn off the host display immediately (wakes natively on keyboard/mouse), keep the PC awake (`SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)`), boost AI prompt priority (`NORMAL_PRIORITY_CLASS`), and pause passive background scans. Includes automatic DirectX fullscreen **Gaming Mode** (`SHQueryUserNotificationState`), Win32 native IP/MAC discovery, `ProcessJobObject` tree cleanup, and idle session reaping.
- **Real-Time Auto-Sync & Streaming**: Event-driven Win32 FileSystem Watcher (`config.json`, 3 CLI history stores, `.git/HEAD`), versioned `/ws/events` delta sync (`sync_hello`), streaming ANSI project task terminal (`/ws/projects/{id}/tasks/stream` with `Ctrl+C` stop), Tray **Desktop Handoff**, and secure `/api/media` serving.
- **Full Commercial-Grade PWA (iOS/iPad/Web) & Tailscale Serve HTTPS**: 1-tap `tailscale serve --bg https / http://127.0.0.1:8765` in PC Setup UI + strict loopback isolation; installable DOM-safe PWA (`assets/web_ui/`) with offline app-shell SW, Web Push (VAPID P-256), Multi-CLI Switcher/Handoff, Math/Mermaid SVG/Lightbox/`file:///` viewer, Diff + Git Checkout/Commit/Pull/Push, ANSI Task Terminal, Web Speech voice input, and **WebAuthn (Face ID / Touch ID)** lock.
- **Zero-Payload Push & Local Whisper (`push_service.rs`, `transcribe.rs`)**: Built-in RFC 8291/8188 E2EE Web Push & UnifiedPush/`ntfy` wakeups (0 bytes of code/prompts/paths relayed), streak/quota dedup, DPAPI subscription storage bound to device `token_id`, and optional offline Whisper transcription (`POST /api/transcribe`, `<= 5 MiB`).
- **Git Worktree Isolation Pro (`git_service.rs`, `session_manager/`, `server/worktree.rs`)**: Run parallel AI agents in isolated worktrees under `%LOCALAPPDATA%\GravityRemote\worktrees` (`>= 500 MiB` free space check, `.worktreeinclude` seeding, UUID-stash `carryChanges` with automatic `giveBack` rollback, `git merge-tree` mandatory dry-run, ownership handover across borrowed sessions, and automatic pruning).
- **Standalone 4G/5G Remote Tunnel & Security Hardening**: Built-in **Embedded Iroh** (`QUIC/TLS 1.3` Ed25519 mTLS) with zero port-forwarding, 120s OTPT + 6-char SAS QR pairing (`gravity://pair/v2`), Windows **DPAPI** key/token storage, **Server-Side Danger Clamp** (14 dangerous command categories + `.mcp.json` fail-closed approval), 30s 1-use `ws-ticket`, rotating `audit.jsonl`, Tray Kill-Switches (**Pause Remote** / **Revoke All**), and Strict CSP.
- **Engine Intelligence, Warm Pool & Real 3-CLI Quota (`v2.3.0`)**: Hardened 3-CLI drivers (`agy`/`claude`/`codex` 30s stall retry, `auth_verification`, Claude 6 boot kill-switches + `McpReadinessGate`, Codex 27 `optOutNotificationMethods` + `-32001` backoff + Windows `thread/archive` stop trick), `DeltaCoalescer` (16ms/50ms), `CrashLoopBreaker`, `WarmPoolManager` + `corpse-adopt` + Idle Auto-Compact + `BurnForecast`, real 3-CLI headroom + Near-Limit Triage, and incremental Warm/Cold Cost Insights (`stats.rs`).
- **In-App MCP Server (`127.0.0.1:0`), Time Machine & Pro Git (`v2.3.0`)**: Streamable-HTTP MCP server (`wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`) with Origin/Host/32-byte constant-time Bearer guards & sub-agent restrictions; `StatusMachine` + `PromptMirror` reconnect reconciliation; Read-Only Side Chats (`Asides`), `SteerFloat`/`QueueTail`/Early-Stop Unsend, Cross-Engine Turn Fork (`<= 8 KB` carry); append-only JSONL Byte-Offset Time Machine (`timeline.rs`) + Two-Tier Rewind (**FR-34 Provenance Gate** `409`), Scratch `GIT_INDEX_FILE` Partial Hunk Commit (+ Build-Break detector), and 7-kind Push Diagnosis with 1-tap recovery.
- **Smart Run, PowerShell OSC 133, Schedules `/loop`, Orchestration, 3-CLI Search & Local Proxy (`v2.4.0`)**: Auto-fingerprinting **Smart Run Engine** (Task/Service, `localhost:<port>` readiness, `1.2s` Stdin Quick-Reply, memoized failure diagnosis, MCP `read_run_output`); native hidden Windows **PowerShell ConPTY OSC 133** (`133;A/B/C/D;<exit>;gravity`) + `200KB/20KB` credit backpressure + `typing-guard` & 5 terminal MCP tools; cron/`/loop` **Scheduler** (`5m` sleep/wake `60s` stabilization + `EngineHolds` + Bypass Safety + Unattended `45m` Latch); **`#session` & Depth-1 Orchestration** (`PeerLoopGuard` + `ask-gate`); 256B-anchor raw-prefiltered **3-CLI Full-Text Search**; and optional **Local Loopback Provider Proxy** (Anthropic <-> OpenAI SSE/tools + Windows DPAPI + HTTPS-only external guard).
- **Remote & Local Safe Auto-Upgrade**: Trigger PC Host updates directly from Android (**PC Fleet → Update Host**) or locally via `Gravity Remote Setup.exe` — downloads HTTPS GitHub Releases, verifies **SHA-256 + Ed25519 signatures**, stops running listeners, preserves config & DPAPI tokens, swaps binaries headless, and automatically restarts the agent.

</td>
<td width="50%" valign="top">

### Android Client (`mobileSetup/`)
- **2-Tier Sub-Accounts (`PC -> CLI`), Smart Startup & Hybrid Transport Failover**: Switch seamlessly between `PC -> Antigravity / Claude Code / Codex` (`AGY`/`CLD`/`CDX`) with isolated models, modes, reasoning effort, and session handoff. **Automatic `Direct LAN -> Iroh P2P -> Iroh Relay` failover** with 10s hysteresis and live transport badges, **Deterministic Smart Startup** (`1.5s` grace window, Priority #0 deep-links, soft auto-switch with Undo/WoL banner, Anti-Surprise return chip), `/24` LAN scan, mDNS, offline `gravity://pair/v2` QR + SAS scanner, Tailscale, and Wake-on-LAN.
- **Host Focus Mode & Remote Host Updater**: Toggle PC **Focus Mode** (turn off host monitor & keep PC awake for prompts), trigger 1-tap **Display Off**, and remotely check/apply **GitHub Releases Host Updates** with live progress & active-session safety confirmation directly from `PcFleetScreen` and `WorkspaceScreen`.
- **Smart Unified Drawer & Multi-PC Fleet**: Manage multiple PCs, CRUD projects via `ProjectManagerSheet` (merged 3-CLI Desktop import, `git init`), and navigate via `HistoryDrawer` with Sub-Account switching, *"All CLIs"* filter, animated **Project Expand/Collapse**, and 3 filter modes (**By Project**, **Running Only**, **Recent**).
- **Rich Chat Engine (AST + LaTeX + Mermaid) & Turn Controls**: CommonMark/GFM AST parser (`org.jetbrains:markdown`) with Incremental Block Cache & Streaming Closure Buffer, 2-pass column-synced GFM tables (horizontal scroll + fullscreen rendered table + CSV/MD copy), multi-level nested lists, Native Compose **LaTeX math**, Native **Mermaid diagram cards**, collapsible HTML `<details>`, GitHub callouts, clickable `file:///` Code Viewer, Coil 3 cached images + Lightbox Pro, full-res EXIF Camera & multi-photo picker, Long-Press Action Sheet + Select Text, `1/N` In-Chat Search, Queue/Steer prompts, interactive choice & retry-safe dynamic approval cards, Quick Reply chips, and Export `.md`.
- **Zero-Payload Push, Adaptive Battery & Inline Voice**: UnifiedPush/`ntfy` Zero-Payload notifications + **"Needs You"** drawer/notification priority hoisting + automatic 5-minute screen-off idle WebSocket sleep (`PUSH_SLEEP`), plus inline **Android `SpeechRecognizer`** with live RMS waveform bars streaming bilingual VI-EN prompts directly into `composerDraftByScope`.
- **Git Worktree Pro, Task Terminal, Security & Ecosystem**: Create/carry/diff/2-step dry-run merge/delete isolated **Git Worktrees** directly from `SessionControlSheet`/`WorkspaceScreen`/`DiffScreen`, colorized Git diffs + **Stage / Commit (AI suggestion) / Pull / Push / Switch Branch**, streaming ANSI Task Terminal + `Ctrl+C`, fail-closed Android Keystore (`AES-256-GCM`) token vault, **Step-Up Biometric / Device Lock** for sensitive approvals & `auto` mode, and **Android Home Screen Widget**.
- **Turn UX Pro, Side Chats, Time Machine & Guided Code Review (`v2.3.0`)**: Read-Only Side Chat sheet (`Simple` mode + *Break down* + *"Needs decision"* highlight), Next-Step `wrap_up` cards, collapsible live `PlanCard`, `TurnSticky`, `EditRollup`, `SteerFloat` & interactive `QueueTail`, early-stop composer restore, Cross-Engine Turn Fork, `BurnForecast` & Warm/Cold Cost Insights + Near-Limit Triage, Time Machine scrubber with Two-Tier Rewind (FR-34 conflict surface), Guided Code Review (`FindingsBar` + `Branch-Safety Guard`), selective Hunk Commit, and 1-tap Push Recovery.
- **Smart Run, PowerShell PTY, Schedules, Orchestration & 3-CLI Search (`v2.4.0`)**: `SmartRunSheet` (fingerprinted Tasks/Services, `ready` Service URL pill, interactive Stdin Quick-Reply, *"Insert Error into Chat"* draft handoff) + PowerShell OSC 133 tab with backpressure status; `$terminal` and `#session` composer autocomplete chips; dedicated `SchedulesScreen` (`EngineHolds` banner, `/loop` & cron toggles, Worktree execution); cancel-on-type 3-CLI Full-Text Search snippets in `HistoryDrawer`; and optional Local Provider Proxy configuration in `SetupScreen`.

</td>
</tr>
</table>

---

## Architecture Overview

```mermaid
flowchart LR
    subgraph Mobile["Android App (Kotlin + Jetpack Compose)"]
        UI["5 Screens (Fleet, Workspace, Diff, Quota, Setup)"]
        Coord["MultiPcCoordinator + WsSessionClient"]
        Disc["LanScanner + NsdHelper (mDNS) + QR (CameraX/ZXing)"]
        Svc["AgentMonitorService + ApprovalNotifier"]
    end

    subgraph PC["Windows PC (Rust Workspace)"]
        Axum["GravityRemoteAgent (:8765)<br/>Axum REST + WebSocket"]
        Auth["AuthManager<br/>PIN Rate-Limit + SHA-256 Tokens"]
        Sess["SessionManager + Git Service"]
        ACP["AcpProcess (agy acp --stdio)"]
        Setup["Gravity Remote Setup.exe<br/>WebView2 Wizard + Updater"]
    end

    UI <--> Coord
    Coord <-->|"HTTP + WS /ws/sessions/{id}"| Axum
    Disc -->|"GET /api/health & mDNS"| Axum
    Svc <--> Coord
    Axum --> Auth
    Axum --> Sess
    Sess <-->|"JSON-RPC 2.0"| ACP
    Setup -.->|"Installs & Upgrades"| Axum
```

---

## Quick Start

1. **On Windows PC**:
   - Download and run [`Gravity-Remote-Setup.exe`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/Gravity-Remote-Setup.exe).
   - Follow the setup wizard to configure your `allowed_roots`, PIN, and firewall rule, then start the background agent (`GravityRemoteAgent.exe --agent --tray`).
   - Keep the QR code or 6-digit PIN ready.
2. **On Android**:
   - Download and install [`GravityRemote.apk`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) (enable *Install unknown apps* if prompted).
   - Open **Gravity Remote** — it will automatically scan your Wi-Fi LAN / mDNS for your PC, or tap **Scan QR** to pair instantly.
3. **On iPhone / iPad / Web PWA (Optional)**:
   - In PC Setup (`Gravity Remote Setup.exe`), click **Enable Tailscale Serve HTTPS** (or access directly on LAN) and open `https://<pc>.<tailnet>.ts.net` in Safari/Chrome → **Add to Home Screen** for native-like PWA, Web Push notifications, and Face ID / Touch ID lock.
4. **Remote Access Outside Wi-Fi**:
   - Use built-in **Embedded Iroh 4G/5G** (Android), or **Tailscale Serve HTTPS** (iOS PWA / Web Browser), with zero router port-forwarding required.

---

## Built-in Auto-Updater (GitHub Releases)

Both **PC** and **Android** apps check for updates directly via the GitHub Releases API of [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Manual-Only Check**: No background update API calls on startup. Updates are checked only when you trigger them:
  - **PC**: Open `Gravity Remote Setup.exe` → **Settings → App Updates → Check for Updates**, use the System Tray menu (**Check for Updates...**), run `Gravity Remote Setup.exe --check-update`, or trigger directly from Android (**PC Fleet → Update Host**).
  - **Android**: Open **Setup → App Updates (GitHub Releases) → Check for Updates**.
- **Integrity Verification**:
  - Enforces `HTTPS` downloads strictly from GitHub Releases.
  - Verifies **SHA-256** checksums against `SHA256SUMS.txt` / release asset digests and validates binary headers (`MZ` PE executable on Windows; `PK` ZIP + `com.gravity.remote` `applicationId` on Android).
- **Seamless PC Upgrade**:
  - When running a newer `Gravity Remote Setup.exe` (via GUI, `--auto-update`, or in-app update), the installer safely stops running `GravityRemoteAgent.exe` processes and Scheduled Task, preserves `%LOCALAPPDATA%\GravityRemote\` (`config.json`, `tokens.json`, session history), updates `%LOCALAPPDATA%\Programs\GravityRemote\`, and restarts `GravityRemoteAgent.exe --agent --tray` while verifying `/api/health`.

---

## Repository Structure

```text
GravityRemote/
├── .github/
│   ├── ISSUE_TEMPLATE/         # Bug report & Feature request templates
│   ├── workflows/              # PC CI (Windows/Rust), Android CI (Gradle), & Release Publish
│   ├── PULL_REQUEST_TEMPLATE.md
│   └── dependabot.yml          # Weekly dependency update checks
├── pcSetup/                    # Windows PC App (Rust Workspace)
│   ├── .cargo/config.toml
│   ├── assets/                 # Setup UI, fallback Web UI, icons & manifests
│   ├── crates/{core,agent,setup,mobile-bridge}/
│   ├── Cargo.toml & Cargo.lock
│   └── build_release.ps1
├── mobileSetup/                # Android App (Kotlin + Jetpack Compose)
│   ├── app/
│   ├── gradle/wrapper/
│   ├── build.gradle.kts & settings.gradle.kts
│   ├── keystore.properties.example
│   ├── PLAN.md                 # Android technical design
│   └── build_apk.ps1
├── scripts/
│   └── bump-version.ps1        # Sync version across Cargo.toml & Gradle
├── CHANGELOG.md
├── CONTRIBUTING.md
├── LICENSE
├── PLAN.md                     # Overall architecture & roadmap
├── README.md                   # English documentation
├── README.vi.md                # Vietnamese documentation
└── SECURITY.md
```

---

## Build from Source & Testing

### 1. PC App (`pcSetup/`)

**Requirements**: Windows 10/11 (`x86_64`), Rust toolchain (`stable`, MSVC).

```powershell
cd pcSetup
powershell -ExecutionPolicy Bypass -File .\build_release.ps1
```

Or run workspace tests and linter only:

```powershell
cd pcSetup
cargo test --offline --workspace
cargo clippy --offline --workspace -- -D warnings
```

### 2. Android App (`mobileSetup/`)

**Requirements**: JDK 17 or JDK 21, Android SDK (`compileSdk 35`).

```powershell
cd mobileSetup
powershell -ExecutionPolicy Bypass -File .\build_apk.ps1
```

Or run unit tests only:

```powershell
cd mobileSetup
.\gradlew.bat testDebugUnitTest --no-daemon
```

> [!IMPORTANT]
> Signing keys (`*.jks`, `keystore.properties`), local SDK config (`local.properties`), runtime tokens (`tokens.json`), and build outputs (`target/`, `app/build/`, `*.exe`, `*.apk`, `*.WebView2/`) are excluded by [`.gitignore`](./.gitignore). See [`mobileSetup/keystore.properties.example`](./mobileSetup/keystore.properties.example) for manual release signing setup.

---

## Release Workflow (GitHub Actions CI/CD)

[`.github/workflows/release.yml`](./.github/workflows/release.yml) automatically builds **`Gravity-Remote-Setup.exe`**, **`GravityRemote.apk`**, and **`SHA256SUMS.txt`** whenever a `vX.Y.Z` tag is pushed (or via `workflow_dispatch`).

### 1. Configure Android Signing Secrets (One-Time Setup)

To allow seamless in-place APK upgrades from GitHub Releases, encode your release keystore to Base64 in PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("mobileSetup\gravity-remote-release.jks")) | Set-Clipboard
```

Add these Repository Secrets under **Settings → Secrets and variables → Actions**:

| Secret Name | Value |
| :--- | :--- |
| `ANDROID_KEYSTORE_BASE64` | Base64 string of `gravity-remote-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password (`storePassword`) |
| `ANDROID_KEY_ALIAS` | Key alias (`gravityremote`) |
| `ANDROID_KEY_PASSWORD` | Key password (`keyPassword`) |

### 2. Bump Version & Push Tag

```powershell
.\scripts\bump-version.ps1 -Version 1.2.0
git add -A
git commit -m "chore(release): prepare v1.2.0"
git tag v1.2.0
git push origin main --tags
```

---

## Documentation & Contributing

- Overall Architecture & Roadmap: [`PLAN.md`](./PLAN.md)
- Android Design Document: [`mobileSetup/PLAN.md`](./mobileSetup/PLAN.md)
- Changelog: [`CHANGELOG.md`](./CHANGELOG.md)
- Contributing Guide: [`CONTRIBUTING.md`](./CONTRIBUTING.md)
- Security Policy: [`SECURITY.md`](./SECURITY.md)
- License: [`LICENSE`](./LICENSE)
