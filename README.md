<div align="center">

<img src="mobileSetup/app/src/main/res/drawable-nodpi/ic_brand_logo.png" alt="Gravity Remote Logo" width="96" height="96" />

# Gravity Remote

**Cross-Vendor AI Workstation Cockpit for Windows — One Cockpit. Every AI CLI. Zero Cloud Lock-in.**
Run and orchestrate **Claude Code, OpenAI Codex & Antigravity** (plus upcoming custom ACP/BYOK CLIs) from Android (`8.0+`) or iOS/Web PWA over **Direct LAN Wi-Fi, Embedded Iroh E2EE (4G/5G), or Tailscale Serve HTTPS**.

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Tiendat99/GravityRemote?label=Release&color=0ea5e9)](https://github.com/Tiendat99/GravityRemote/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11%20%7C%20Android%208.0%2B%20%7C%20iOS%2FWeb%20PWA-38bdf8)](#direct-download)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](./LICENSE)

**English** | [**Tiếng Việt**](./README.vi.md)

</div>

---

## Why Gravity Remote (Even with Google Antigravity Mobile)?

Google's official **Antigravity Mobile** app (Dec 21, 2026) is great if you only use Gemini/Antigravity cloud agents with a Google account on Android 14+/iOS 26+. **Gravity Remote** is built for a different job — a **vendor-neutral, local-first Windows workstation cockpit** that complements or replaces single-vendor apps:

| Capability | Gravity Remote | Official Single-Vendor Mobile |
| :--- | :--- | :--- |
| **Multi-Vendor AI CLIs (`Claude Code` + `Codex` + `Antigravity`)** | **Yes** — parallel sessions, cross-CLI **Session Handoff** & **Turn Fork** | Single vendor only |
| **PowerShell Terminal & Smart Run (`localhost:<port>` + Stdin)** | **Yes** — ConPTY OSC 133 + backpressure + MCP terminal tools | No terminal / service launcher |
| **Git Panel, Partial Hunk Commit & Worktree Isolation** | **Yes** — scratch `GIT_INDEX_FILE` commits, worktrees, push recovery | Diff viewer only |
| **Time Machine Rewind & Message Undo** | **Yes** — byte-offset snapshots + FR-34 Provenance Gate | Not available |
| **Scheduled Tasks (`/loop` & Cron) + `#session` Orchestration** | **Yes** — unattended runs with sleep/wake stabilization | Not available |
| **Zero-Server E2EE & Windows Hardware Controls** | **Yes** — LAN + Embedded Iroh QUIC, Anti-S0ix Focus Mode, Gaming Mode, WoL, Portable ZIP | Cloud relay / PC must stay awake |
| **Device, Region & Account Reach** | **Android 8.0+ (`minSdk 26`)**, any iOS PWA, no EEA/UK/CH or Enterprise block | Android 14+, iOS 26+, region/tier limits |

> **Tip:** Already using Google Antigravity Mobile? Keep Gravity Remote as your **workstation ops sidekick** for PowerShell, Git/Worktrees, Smart Run, and instant failover to Claude Code or Codex whenever Gemini hits a weekly quota wall.

---

## Direct Download

Click directly below to download the latest pre-built installers from [GitHub Releases](https://github.com/Tiendat99/GravityRemote/releases/latest):

| Platform | Package | Requirements | Direct Download |
| :--- | :--- | :--- | :--- |
| **Windows PC** | `GravityRemote-PC-v3.0.0-win64-portable.zip` | Windows 10 / 11 (`x86_64`), **Zero Runtime Dependencies (Native GPU GPUI)** | [**Download Portable `.zip`**](https://github.com/Tiendat99/GravityRemote/releases/latest) |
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
- **Focus Mode (Anti-S0ix) & Zero-Lag Gaming Mode**: Toggle **Focus Mode** from Mobile or System Tray to keep the PC awake across Modern Standby S0ix (`PowerCreateRequest` + 45s heartbeat), optionally show a pure-black multi-monitor screen overlay (wakes on key/mouse), surface power/AC warnings, boost AI priority (`NORMAL_PRIORITY_CLASS`), and pause passive background scans. Includes automatic DirectX fullscreen **Gaming Mode** (`SHQueryUserNotificationState`), Win32 native IP/MAC discovery, `ProcessJobObject` tree cleanup, and idle session reaping.
- **Real-Time Auto-Sync & Streaming**: Event-driven Win32 FileSystem Watcher (`config.json`, 3 CLI history stores, `.git/HEAD`), versioned `/ws/events` delta sync (`sync_hello`), streaming ANSI project task terminal (`/ws/projects/{id}/tasks/stream` with `Ctrl+C` stop), Tray **Desktop Handoff**, and secure `/api/media` serving.
- **Full Commercial-Grade PWA (iOS/iPad/Web) & Tailscale Serve HTTPS**: 1-tap `tailscale serve --bg https / http://127.0.0.1:8765` in PC Setup UI + strict loopback isolation; installable DOM-safe PWA (`assets/web_ui/`) with offline app-shell SW, Web Push (VAPID P-256), Multi-CLI Switcher/Handoff, Math/Mermaid SVG/Lightbox/`file:///` viewer, Diff + Git Checkout/Commit/Pull/Push, ANSI Task Terminal, Web Speech voice input, and **WebAuthn (Face ID / Touch ID)** lock.
- **Zero-Payload Push & Local Whisper (`push_service.rs`, `transcribe.rs`)**: Built-in RFC 8291/8188 E2EE Web Push & UnifiedPush/`ntfy` wakeups (0 bytes of code/prompts/paths relayed), streak/quota dedup, DPAPI subscription storage bound to device `token_id`, and optional offline Whisper transcription (`POST /api/transcribe`, `<= 5 MiB`).
- **Git Worktree Isolation Pro (`git_service.rs`, `session_manager/`, `server/worktree.rs`)**: Run parallel AI agents in isolated worktrees under `%LOCALAPPDATA%\GravityRemote\worktrees` (`>= 500 MiB` free space check, `.worktreeinclude` seeding, UUID-stash `carryChanges` with automatic `giveBack` rollback, `git merge-tree` mandatory dry-run, ownership handover across borrowed sessions, and automatic pruning).
- **Standalone 4G/5G Remote Tunnel & Security Hardening**: Built-in **Embedded Iroh** (`QUIC/TLS 1.3` Ed25519 mTLS) with zero port-forwarding, 120s OTPT + 6-char SAS QR pairing (`gravity://pair/v2`), Windows **DPAPI** key/token storage, **Server-Side Danger Clamp** (14 dangerous command categories + `.mcp.json` fail-closed approval), 30s 1-use `ws-ticket`, rotating `audit.jsonl`, Tray Kill-Switches (**Pause Remote** / **Revoke All**), and Strict CSP.
- **Engine Intelligence, Warm Pool & Real 3-CLI Quota (`v2.3.0`)**: Hardened 3-CLI drivers (`agy`/`claude`/`codex` 30s stall retry, `auth_verification`, Claude 6 boot kill-switches + `McpReadinessGate`, Codex 27 `optOutNotificationMethods` + `-32001` backoff + Windows `thread/archive` stop trick), `DeltaCoalescer` (16ms/50ms), `CrashLoopBreaker`, `WarmPoolManager` + `corpse-adopt` + Idle Auto-Compact + `BurnForecast`, real 3-CLI headroom + Near-Limit Triage, and incremental Warm/Cold Cost Insights (`stats.rs`).
- **In-App MCP Server (`127.0.0.1:0`), Time Machine & Pro Git (`v2.3.0`)**: Streamable-HTTP MCP server (`wrap_up`, `update_plan`, `report_code_review`, `check_mermaid`) with Origin/Host/32-byte constant-time Bearer guards & sub-agent restrictions; `StatusMachine` + `PromptMirror` reconnect reconciliation; Read-Only Side Chats (`Asides`), `SteerFloat`/`QueueTail`/Early-Stop Unsend, Cross-Engine Turn Fork (`<= 8 KB` carry); append-only JSONL Byte-Offset Time Machine (`timeline.rs`) + Two-Tier Rewind (**FR-34 Provenance Gate** `409`), Scratch `GIT_INDEX_FILE` Partial Hunk Commit (+ Build-Break detector), and 7-kind Push Diagnosis with 1-tap recovery.
- **Smart Run, PowerShell OSC 133, Schedules `/loop`, Orchestration, 3-CLI Search & Local Proxy (`v2.4.0`)**: Auto-fingerprinting **Smart Run Engine** (Task/Service, `localhost:<port>` readiness, `1.2s` Stdin Quick-Reply, memoized failure diagnosis, MCP `read_run_output`); native hidden Windows **PowerShell ConPTY OSC 133** (`133;A/B/C/D;<exit>;gravity`) + `200KB/20KB` credit backpressure + `typing-guard` & 5 terminal MCP tools; cron/`/loop` **Scheduler** (`5m` sleep/wake `60s` stabilization + `EngineHolds` + Bypass Safety + Unattended `45m` Latch); **`#session` & Depth-1 Orchestration** (`PeerLoopGuard` + `ask-gate`); 256B-anchor raw-prefiltered **3-CLI Full-Text Search**; and optional **Local Loopback Provider Proxy** (Anthropic <-> OpenAI SSE/tools + Windows DPAPI + HTTPS-only external guard).
- **Remote & Local Portable Self-Upgrade (`v2.5.0`)**: Trigger PC Host updates directly from Android (**PC Fleet → Update Host**) or locally via `GravityRemote.exe` (Native Rust GPUI **Diagnostics & Updates**) — downloads HTTPS GitHub Releases Portable `.zip`, verifies **SHA-256 + Ed25519 signatures**, checks Zip-Slip/symlinks, stops running listeners, preserves portable `data/`, swaps binaries headless, and automatically restarts the agent.
- **Cross-Vendor Cockpit, Worktree Arena & 1-Click Setup (`v3.0.0`)**: Neutral `effective_default_provider` resolution, quota-aware failover hints, **Multi-CLI Worktree Arena** (race 2–3 CLIs in parallel with `dry_run` preview & automatic loser cleanup), SSRF-hardened experimental `custom_providers.json` schema, and **1-Click Setup** that auto-opens QR pairing immediately when ready.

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
- **Quota Failover, Arena, File Explorer, MCP Studio & Minimal UX (`v3.0.0`)**: 1-tap quota-aware CLI failover banner, **Multi-CLI Arena** (`ArenaSheet`, shown when 2+ CLIs are ready), **File Explorer** (`FileExplorerSheet` with non-destructive draft append), collapsible **Advanced → MCP & Rules Studio**, clickable search hits in `HistoryDrawer`, confirmation dialogs for destructive actions, and plain-language jargon-free copy throughout.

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
        Auth["AuthManager<br/>Pure QR v2 + SAS + SHA-256 Tokens"]
        Sess["SessionManager + HistoryStore (WAL)"]
        ACP["AcpProcess (agy acp --stdio)"]
        Setup["GravityRemote.exe<br/>Native Rust GPUI + Portable Updater"]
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

1. **On Windows PC (100% Portable ZIP)**:
   - Download and extract `GravityRemote-PC-v3.0.0-win64-portable.zip` to any writable folder and run `GravityRemote.exe` (all state stays self-contained in `data/`).
   - Click **One-Click Setup** to configure, start the background agent, and automatically open the QR code — **zero WebView2 or installer required**.
   - Keep the **QR v2** card open in GPUI (`LAN` / `Tailscale` / `PWA Magic-Link`) — manual PIN entry has been removed (`POST /api/pair` returns `410 Gone`).
2. **On Android**:
   - Download and install [`GravityRemote.apk`](https://github.com/Tiendat99/GravityRemote/releases/latest/download/GravityRemote.apk) (enable *Install unknown apps* if prompted).
   - Open **Gravity Remote** and tap **Scan QR** (camera or **Pick QR from gallery**) to pair via `gravity://pair/v2`, then confirm the matching **6-char SAS** code on your PC.
3. **On iPhone / iPad / Web PWA (Optional)**:
   - In GPUI (`GravityRemote.exe`), switch to **Security & Settings** → **Enable Tailscale Serve HTTPS**, then scan the **PWA Magic-Link QR** (`#pair=...`) on your phone camera and confirm the 6-char SAS code on PC. Open in Safari/Chrome → **Add to Home Screen** for PWA, Web Push, and Face ID / Touch ID lock.
4. **Remote Access Outside Wi-Fi**:
   - Use built-in **Embedded Iroh 4G/5G** (Android), or **Tailscale Serve HTTPS** (iOS PWA / Web Browser), with zero router port-forwarding required.

---

## Built-in Auto-Updater (GitHub Releases)

Both **PC** and **Android** apps check for updates directly via the GitHub Releases API of [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Manual-Only Check**: No background update API calls on startup. Updates are checked only when you trigger them:
  - **PC**: Open `GravityRemote.exe` (GPUI) → **Diagnostics & Updates → Check for Updates**, use the System Tray menu (**Check for Updates...**), run `GravityRemote.exe --check-update`, or trigger directly from Android (**PC Fleet → Update Host**).
  - **Android**: Open **Setup → App Updates (GitHub Releases) → Check for Updates**.
- **Integrity Verification**:
  - Enforces `HTTPS` downloads strictly from GitHub Releases.
  - Verifies **SHA-256** checksums + **Ed25519** signatures against `SHA256SUMS.txt` / `.sig` assets and validates binary/archive headers (Zip-Slip & symlink guard on Portable `.zip`; `PK` ZIP + `com.gravity.remote` `applicationId` on Android).
- **Seamless Portable PC Upgrade**:
  - When applying a newer Portable `.zip` (via GPUI, `--apply-portable-update`, or Android trigger), the updater verifies the archive, stops running listeners safely, preserves your `data/` folder (`config.json`, `host_status.json`, `history_index.db`, DPAPI tokens), atomically replaces `GravityRemote.exe`, and restarts the background agent.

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

[`.github/workflows/release.yml`](./.github/workflows/release.yml) automatically builds **`GravityRemote-PC-vX.Y.Z-win64-portable.zip`**, **`GravityRemote.apk`**, **`SHA256SUMS.txt`**, and Ed25519 `.sig` assets whenever a `vX.Y.Z` tag is pushed (or via `workflow_dispatch`).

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
