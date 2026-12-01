# Changelog

All notable changes to **Gravity Remote** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added
- Manual **Check for Updates** via GitHub Releases (`Tiendat99/GravityRemote`) for both PC (`Gravity Remote Setup.exe`) and Android (`GravityRemote.apk`) with SHA-256 verification.
- Automatic upgrade of running `GravityRemoteAgent` listeners, Windows Scheduled Task, and installed binaries when launching a newer `Gravity Remote Setup.exe`.
- Automated GitHub Release workflow (`.github/workflows/release.yml`), `dependabot.yml`, `LICENSE`, `CHANGELOG.md`, and `scripts/bump-version.ps1`.

## [1.0.0] - 2026-12-01

### Added
- **PC Setup & Background Agent (`pcSetup/`)**: Rust workspace (`core`, `agent`, `setup`) with Axum HTTP/WebSocket bridge (`:8765`), PIN pairing with rate-limiting, mDNS broadcaster (`_gravity-remote._tcp.local.`), ACP bridge (`agy acp --stdio`), WebView2 setup wizard, system tray controls, and fallback web UI.
- **Android Client (`mobileSetup/`)**: Native Kotlin + Jetpack Compose app (`com.gravity.remote`) with LAN/mDNS/QR offline discovery, multi-PC management, live streaming chat & tool approval notifications (`ForegroundService`), Git diff & file viewer, and quota monitor.
