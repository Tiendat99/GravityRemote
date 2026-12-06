<div align="center">

<img src="mobileSetup/app/src/main/res/drawable-nodpi/ic_brand_logo.png" alt="Gravity Remote Logo" width="96" height="96" />

# Gravity Remote

**Control and monitor your Windows Antigravity sessions from Android over LAN Wi-Fi or Tailscale.**

[![PC App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/pc-ci.yml)
[![Android App CI](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/android-ci.yml)
[![Release](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml/badge.svg)](https://github.com/Tiendat99/GravityRemote/actions/workflows/release.yml)
[![Latest Release](https://img.shields.io/github/v/release/Tiendat99/GravityRemote?label=Release&color=0ea5e9)](https://github.com/Tiendat99/GravityRemote/releases/latest)
[![Platform](https://img.shields.io/badge/Platform-Windows%2010%2F11%20%7C%20Android%208.0%2B-38bdf8)](#direct-download)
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
- **One-Click Setup & Tray Agent**: Bilingual (`VI` / `EN`) 3-page WebView2 dashboard (**Start & Connect**, **Projects**, **Settings**) with unified loading spinners, toast feedback, 3-step onboarding wizard, system tray controls, and Windows Scheduled Task.
- **Zero-Lag Background & Auto Gaming Mode**: Win32 native IP/MAC discovery (zero periodic PowerShell), direct `.git/HEAD` reads, Windows Job Object process-tree cleanup, idle ACP session reaper, single-instance guard, and automatic DirectX fullscreen **Gaming Mode** (`SHQueryUserNotificationState`) + Tray toggle.
- **Real-Time Auto-Sync & ACP Bridge (`agy acp --stdio`)**: Event-driven Win32 FileSystem Watcher (`config.json`, Antigravity history, `.git/HEAD`), versioned `/ws/events` delta sync (`sync_hello`), streaming ANSI project task terminal (`/ws/projects/{id}/tasks/stream` with `Ctrl+C` stop), and secure `/api/media` serving.
- **Fallback Web UI**: Lightweight bilingual (`VI` / `EN`) Light/Dark browser interface (`assets/web_ui/`) with safe Markdown/table rendering, expandable project drawer filters, dynamic approval buttons, and `?pin=` quick pairing.
- **Safe Auto-Upgrade**: Launching a newer `Gravity Remote Setup.exe` gracefully stops running listeners, preserves `config.json` & `tokens.json`, updates binaries, and restarts the agent.

</td>
<td width="50%" valign="top">

### Android Client (`mobileSetup/`)
- **Instant Discovery, State Restore & Deep-Links**: Automatic `/24` LAN subnet sweep, mDNS (`NsdHelper`), offline CameraX + ZXing QR scanner, Tailscale failover, Wake-on-LAN (`WoL`), full Cold-Start workspace state restore (PC/Project/Chat/Model/Mode/Drafts), and accurate notification deep-links.
- **Smart Unified Drawer & Multi-PC Fleet**: Manage multiple PCs, CRUD projects via `ProjectManagerSheet` (Desktop import, `git init`), and navigate via `HistoryDrawer` with animated **Project Expand/Collapse** and 3 instant filter modes (**By Project**, **Running Only**, **Recent**).
- **Rich Chat Engine (AST + LaTeX + Mermaid) & Turn Controls**: CommonMark/GFM AST parser (`org.jetbrains:markdown`) with Incremental Block Cache & Streaming Closure Buffer, 2-pass column-synced GFM tables (horizontal scroll + fullscreen rendered table + CSV/MD copy), multi-level nested lists, Native Compose **LaTeX math** (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`), Native **Mermaid diagram cards** (`flowchart`, `sequence`, `state` + fullscreen pinch-to-zoom), collapsible HTML `<details>`, GitHub callouts with semantic icons, clickable `https://` & `file:///` links (opening auto-scrolling syntax-highlighted Code Viewer), Coil 3 RAM/Disk-cached images + Lightbox Pro (double-tap zoom, Save & Share), full-res EXIF Camera & multi-photo picker, Long-Press Action Sheet + Select Text, context-preserving `1/N` In-Chat Search, Queue/Steer prompts while running, interactive choice & retry-safe dynamic approval cards, Quick Reply chips, Export `.md`, and turn timing stats.
- **Git, Branch Switcher & Streaming Task Terminal**: Inspect colorized Git diffs, run **Stage / Commit (with AI commit suggestion) / Pull / Push / Switch Branch**, and run project tasks with live ANSI log streaming + `Ctrl+C` stop.
- **Security & Ecosystem**: WCAG Light/Dark contrast, fail-closed Android Keystore (`AES-256-GCM`) token encryption + Android 12+ backup exclusion rules, **Biometric / Device Lock**, and an **Android Home Screen Widget** (PC status, pending approvals, quota %, 1-tap Workspace & Voice Prompt).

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
3. **Remote Access via Tailscale (Optional)**:
   - Install Tailscale on both your PC and Android phone, then add your PC's Tailscale IP/hostname in the app for seamless access outside your home/office Wi-Fi.

---

## Built-in Auto-Updater (GitHub Releases)

Both **PC** and **Android** apps check for updates directly via the GitHub Releases API of [`Tiendat99/GravityRemote`](https://github.com/Tiendat99/GravityRemote/releases):

- **Manual-Only Check**: No background update API calls on startup. Updates are checked only when you trigger them:
  - **PC**: Open `Gravity Remote Setup.exe` → **Settings → App Updates → Check for Updates**, use the System Tray menu (**Check for Updates...**), or run `Gravity Remote Setup.exe --check-update`.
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
│   ├── crates/{core,agent,setup}/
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
