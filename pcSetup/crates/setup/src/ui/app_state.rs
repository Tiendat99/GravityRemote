use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::json;

use gravity_remote_agent::self_tests;
use gravity_remote_core::acp;
use gravity_remote_core::config::{
    add_or_update_managed_project, app_data_dir, check_portable_write_access,
    discover_projects_with_config, edit_managed_project, has_legacy_data_to_migrate,
    load_or_default_config, migrate_legacy_data_to_portable, normalize_windows_path_str,
    portable_root_dir, project_id_for_path, remove_managed_project, save_config, BridgeConfig,
    ProjectInfo,
};
use gravity_remote_core::diagnostics::{self, DiagnosticReport, SetupReadiness};
use gravity_remote_core::error_scrub::scrub_json_value;
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::network::{self, TailscaleServeStatus};
use gravity_remote_core::providers::claude::list_local_claude_conversations;
use gravity_remote_core::providers::codex::list_local_codex_conversations;
use gravity_remote_core::providers::registry::probe_provider_sync;
use gravity_remote_core::providers::{ProviderId, ProviderStatus};
use gravity_remote_core::startup;
use gravity_remote_core::updater::{self, UpdateCheckResult};
use gravity_remote_core::win::{run_hidden_powershell, spawn_hidden_detached};
use gravity_remote_core::{CheckItem, APP_VERSION, GITHUB_RELEASES_PAGE_URL};

use crate::gui::LaunchOptions;
use crate::installer;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum NavTab {
    Overview,
    Projects,
    Security,
    Diagnostics,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum QrTab {
    Lan,
    Tailscale,
    PwaHttps,
}

#[derive(Debug, Clone)]
pub struct QrData {
    pub url_label: String,
    pub size: usize,
    pub modules: Vec<bool>,
}

#[derive(Debug, Clone)]
pub struct DesktopProjectCandidate {
    pub id: String,
    pub name: String,
    pub path: String,
    pub conversation_count: usize,
    pub is_managed: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PendingPairChallengeUi {
    pub challenge_id: String,
    pub mobile_node_id: String,
    pub device_name: String,
    pub sas: String,
    pub client_ip: String,
}

#[derive(Debug, Clone)]
pub struct SetupSnapshot {
    pub app_version: String,
    pub releases_page_url: String,
    pub open_updates: bool,
    pub auto_upgrade_notice: Option<String>,
    pub needs_legacy_migration: bool,
    pub portable_write_error: Option<String>,
    pub dpapi_migrated: bool,
    pub pair_window_open: bool,
    pub pair_expires_in_seconds: u64,
    pub pending_challenges: Vec<PendingPairChallengeUi>,
    pub config: BridgeConfig,
    pub readiness: SetupReadiness,
    pub projects: Vec<ProjectInfo>,
    pub providers: Vec<ProviderStatus>,
    pub checks: Vec<CheckItem>,
    pub tests: Vec<CheckItem>,
    pub tailscale_serve: TailscaleServeStatus,
    pub qr_lan: Option<QrData>,
    pub qr_tailscale: Option<QrData>,
    pub qr_pwa: Option<QrData>,
}

#[derive(Debug, Clone)]
pub enum UpdateBannerState {
    Idle,
    Checking(String),
    Checked(Box<UpdateCheckResult>),
    Downloading(String),
    Installing(String),
    Error(String),
}

#[derive(Debug, Clone)]
pub enum BackendCommand {
    Init,
    Refresh,
    StartAndroidPairV2(QrTab),
    StartPwaMagicLink,
    PollPairStatus,
    ConfirmPairChallenge(String),
    RejectPairChallenge(String),
    MigrateLegacyData,
    SetLanguage(String),
    OneClickSetup,
    SavePort(u16),
    RestartAgent,
    MinimizeToTray,
    ToggleProvider(ProviderId, bool),
    RefreshProviders,
    GuidedCliTerminal(ProviderId, &'static str),
    BrowseAndAddProject,
    DiscoverDesktopProjects,
    AddDesktopProject { path: String, name: String },
    TogglePinProject { id: String, pinned: bool },
    RemoveProject(String),
    ToggleRemotePaused(bool),
    RevokeAllDevices,
    EnableTailscaleServe,
    DisableTailscaleServe,
    ToggleAutoStart(bool),
    ToggleKeepAwake(bool),
    ToggleGamingAuto(bool),
    ToggleGamingManual(bool),
    ToggleAllowLan(bool),
    RunChecks,
    RunTests,
    ExportReport,
    CheckUpdate,
    ApplyUpdate,
    OpenReleaseUrl(String),
    Uninstall,
}

#[derive(Debug, Clone)]
pub enum BackendEvent {
    FullState(Box<SetupSnapshot>),
    Log(String),
    ActionStatus {
        action: String,
        busy: bool,
        message: String,
        is_error: bool,
    },
    DesktopProjects(Vec<DesktopProjectCandidate>),
    UpdateStatus(Box<UpdateBannerState>),
    CloseWindow,
}

#[derive(Default)]
struct WorkerMemory {
    checks: Mutex<Vec<CheckItem>>,
    tests: Mutex<Vec<CheckItem>>,
    latest_update: Mutex<Option<UpdateCheckResult>>,
    auto_upgrade_notice: Mutex<Option<String>>,
    startup_upgrade_checked: Mutex<bool>,
    qr_lan: Mutex<Option<QrData>>,
    qr_tailscale: Mutex<Option<QrData>>,
    qr_pwa: Mutex<Option<QrData>>,
    pair_window_open: Mutex<bool>,
    pair_expires_in_seconds: Mutex<u64>,
    pending_challenges: Mutex<Vec<PendingPairChallengeUi>>,
    dpapi_migrated: Mutex<bool>,
}

pub fn spawn_backend_worker(
    launch_opts: LaunchOptions,
) -> (Sender<BackendCommand>, Receiver<BackendEvent>) {
    let (cmd_tx, cmd_rx) = mpsc::channel::<BackendCommand>();
    let (ev_tx, ev_rx) = mpsc::channel::<BackendEvent>();

    std::thread::spawn(move || {
        let mem = Arc::new(WorkerMemory::default());
        while let Ok(cmd) = cmd_rx.recv() {
            handle_command(cmd, &launch_opts, &mem, &ev_tx);
        }
    });

    (cmd_tx, ev_rx)
}

fn send_log(tx: &Sender<BackendEvent>, msg: &str) {
    let _ = tx.send(BackendEvent::Log(msg.to_string()));
}

fn send_status(tx: &Sender<BackendEvent>, action: &str, busy: bool, msg: &str, is_error: bool) {
    let _ = tx.send(BackendEvent::ActionStatus {
        action: action.to_string(),
        busy,
        message: msg.to_string(),
        is_error,
    });
}

fn local_agent_http_json(
    port: u16,
    method: &str,
    path: &str,
    body_json: Option<&str>,
) -> Result<serde_json::Value, String> {
    use std::io::{Read, Write};
    use std::net::TcpStream;

    let addr = format!("127.0.0.1:{}", port);
    let mut stream = TcpStream::connect(&addr).map_err(|e| e.to_string())?;
    let _ = stream.set_read_timeout(Some(Duration::from_secs(2)));
    let _ = stream.set_write_timeout(Some(Duration::from_secs(2)));
    let payload = body_json.unwrap_or("");
    let req = if payload.is_empty() {
        format!(
            "{} {} HTTP/1.0\r\nHost: {}\r\nConnection: close\r\n\r\n",
            method, path, addr
        )
    } else {
        format!(
            "{} {} HTTP/1.0\r\nHost: {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            method,
            path,
            addr,
            payload.len(),
            payload
        )
    };
    stream.write_all(req.as_bytes()).map_err(|e| e.to_string())?;
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).map_err(|e| e.to_string())?;
    let text = String::from_utf8_lossy(&raw).to_string();
    let (head, body) = text.split_once("\r\n\r\n").unwrap_or((&text, ""));
    let status: u16 = head
        .lines()
        .next()
        .and_then(|l| l.split_whitespace().nth(1))
        .and_then(|s| s.parse().ok())
        .unwrap_or(0);
    let parsed: serde_json::Value =
        serde_json::from_str(body.trim()).unwrap_or_else(|_| json!({ "raw": body }));
    if status >= 400 || status == 0 {
        let msg = parsed["error"]
            .as_str()
            .map(str::to_string)
            .unwrap_or_else(|| format!("HTTP {}", status));
        return Err(msg);
    }
    Ok(parsed)
}

fn post_local_agent_security(port: u16, path: &str, body_json: &str) -> Result<(), String> {
    local_agent_http_json(port, "POST", path, Some(body_json)).map(|_| ())
}

fn sync_pair_status_from_agent(cfg: &BridgeConfig, mem: &Arc<WorkerMemory>) {
    if let Ok(val) = local_agent_http_json(cfg.port, "GET", "/api/pair/v2/status", None) {
        let open = val["window_open"].as_bool().unwrap_or(false);
        let rem = val["expires_in_seconds"].as_u64().unwrap_or(0);
        let list: Vec<PendingPairChallengeUi> = val["pending_challenges"]
            .as_array()
            .map(|arr| {
                arr.iter()
                    .filter_map(|item| {
                        Some(PendingPairChallengeUi {
                            challenge_id: item["challenge_id"].as_str()?.to_string(),
                            mobile_node_id: item["mobile_node_id"].as_str().unwrap_or("").to_string(),
                            device_name: item["device_name"]
                                .as_str()
                                .unwrap_or("Device")
                                .to_string(),
                            sas: item["sas"].as_str().unwrap_or("").to_string(),
                            client_ip: item["client_ip"].as_str().unwrap_or("").to_string(),
                        })
                    })
                    .collect()
            })
            .unwrap_or_default();
        *mem.pair_window_open.lock().unwrap() = open;
        *mem.pair_expires_in_seconds.lock().unwrap() = rem;
        *mem.pending_challenges.lock().unwrap() = list;
        if !open {
            *mem.qr_lan.lock().unwrap() = None;
            *mem.qr_tailscale.lock().unwrap() = None;
            *mem.qr_pwa.lock().unwrap() = None;
        }
    } else {
        *mem.pair_window_open.lock().unwrap() = false;
        *mem.pair_expires_in_seconds.lock().unwrap() = 0;
        *mem.pending_challenges.lock().unwrap() = Vec::new();
    }
    if let Ok(sec) = local_agent_http_json(cfg.port, "GET", "/api/security/status", None) {
        *mem.dpapi_migrated.lock().unwrap() = sec["dpapi_migrated"].as_bool().unwrap_or(false);
    }
}

fn open_pair_v2_window(cfg: &BridgeConfig, tab: QrTab, mem: &Arc<WorkerMemory>) -> Result<(), String> {
    let readiness = diagnostics::compute_setup_readiness(cfg);
    let target_url = match tab {
        QrTab::Lan => readiness
            .lan_urls
            .first()
            .cloned()
            .unwrap_or_else(|| format!("http://127.0.0.1:{}", cfg.port)),
        QrTab::Tailscale => readiness
            .tailscale_urls
            .first()
            .cloned()
            .ok_or_else(|| "Tailscale IP not detected on this PC.".to_string())?,
        QrTab::PwaHttps => return open_pwa_magic_qr(cfg, mem),
    };
    let req_body = json!({ "lan_url": target_url }).to_string();
    let val = local_agent_http_json(cfg.port, "POST", "/api/pair/v2/start", Some(&req_body))?;
    let uri = val["uri"]
        .as_str()
        .ok_or_else(|| "Missing PairV2 URI".to_string())?;
    let expires = val["expires_in_seconds"].as_u64().unwrap_or(120);
    let qr = build_qr_data(uri, target_url);
    match tab {
        QrTab::Lan => *mem.qr_lan.lock().unwrap() = qr,
        QrTab::Tailscale => *mem.qr_tailscale.lock().unwrap() = qr,
        QrTab::PwaHttps => {}
    }
    *mem.pair_window_open.lock().unwrap() = true;
    *mem.pair_expires_in_seconds.lock().unwrap() = expires;
    Ok(())
}

fn open_pwa_magic_qr(cfg: &BridgeConfig, mem: &Arc<WorkerMemory>) -> Result<(), String> {
    let readiness = diagnostics::compute_setup_readiness(cfg);
    let ts_serve = network::inspect_tailscale_serve_status(cfg.port);
    let active_https = if ts_serve.serve_active {
        ts_serve.https_url
    } else {
        None
    };
    let base_url = active_https
        .or_else(|| readiness.tailscale_urls.first().cloned())
        .or_else(|| readiness.lan_urls.first().cloned())
        .unwrap_or_else(|| format!("http://127.0.0.1:{}", cfg.port));
    let req_body = json!({ "base_url": base_url }).to_string();
    let val = local_agent_http_json(cfg.port, "POST", "/api/pair/pwa/start", Some(&req_body))?;
    let magic_url = val["magic_url"]
        .as_str()
        .ok_or_else(|| "Missing PWA magic_url".to_string())?;
    let expires = val["expires_in_seconds"].as_u64().unwrap_or(120);
    let qr = build_qr_data(magic_url, base_url);
    *mem.qr_pwa.lock().unwrap() = qr;
    *mem.pair_window_open.lock().unwrap() = true;
    *mem.pair_expires_in_seconds.lock().unwrap() = expires;
    Ok(())
}

fn build_qr_data(payload: &str, url_label: String) -> Option<QrData> {
    let (size, modules) = network::generate_qr_matrix(payload).ok()?;
    Some(QrData {
        url_label,
        size,
        modules,
    })
}

fn push_snapshot(
    tx: &Sender<BackendEvent>,
    cfg: &BridgeConfig,
    mem: &Arc<WorkerMemory>,
    launch_opts: &LaunchOptions,
    include_full_checks: bool,
) {
    let readiness = diagnostics::compute_setup_readiness(cfg);
    if include_full_checks {
        let pre = diagnostics::run_preflight_checks(cfg);
        *mem.checks.lock().unwrap() = pre.checks;
    }

    let ts_serve = network::inspect_tailscale_serve_status(cfg.port);
    let qr_lan = mem.qr_lan.lock().unwrap().clone();
    let qr_tailscale = mem.qr_tailscale.lock().unwrap().clone();
    let qr_pwa = mem.qr_pwa.lock().unwrap().clone();
    let portable_write_error = check_portable_write_access().err();
    let needs_legacy_migration = has_legacy_data_to_migrate();
    let dpapi_migrated = *mem.dpapi_migrated.lock().unwrap();
    let pair_window_open = *mem.pair_window_open.lock().unwrap();
    let pair_expires_in_seconds = *mem.pair_expires_in_seconds.lock().unwrap();
    let pending_challenges = mem.pending_challenges.lock().unwrap().clone();

    let projects = discover_projects_with_config(cfg);
    let providers: Vec<ProviderStatus> = ProviderId::ALL
        .iter()
        .map(|id| probe_provider_sync(*id, cfg, true, false))
        .collect();

    let snapshot = SetupSnapshot {
        app_version: APP_VERSION.to_string(),
        releases_page_url: GITHUB_RELEASES_PAGE_URL.to_string(),
        open_updates: launch_opts.open_updates,
        auto_upgrade_notice: mem.auto_upgrade_notice.lock().unwrap().clone(),
        needs_legacy_migration,
        portable_write_error,
        dpapi_migrated,
        pair_window_open,
        pair_expires_in_seconds,
        pending_challenges,
        config: cfg.clone(),
        readiness,
        projects,
        providers,
        checks: mem.checks.lock().unwrap().clone(),
        tests: mem.tests.lock().unwrap().clone(),
        tailscale_serve: ts_serve,
        qr_lan,
        qr_tailscale,
        qr_pwa,
    };

    let _ = tx.send(BackendEvent::FullState(Box::new(snapshot)));
}

fn handle_command(
    cmd: BackendCommand,
    launch_opts: &LaunchOptions,
    mem: &Arc<WorkerMemory>,
    tx: &Sender<BackendEvent>,
) {
    match cmd {
        BackendCommand::Init => {
            send_status(tx, "init", true, "", false);
            let should_check = {
                let mut done = mem.startup_upgrade_checked.lock().unwrap();
                if *done {
                    false
                } else {
                    *done = true;
                    true
                }
            };
            if should_check {
                let cfg_cur = load_or_default_config();
                let lang = Lang::from_code(&cfg_cur.language);
                if let Some(ref prev) = launch_opts.upgraded_from {
                    updater::cleanup_old_updates(None);
                    let note = if prev.is_empty() || prev == "unknown" {
                        match lang {
                            Lang::Vi => format!("Đã tự động cập nhật dịch vụ lên v{}!", APP_VERSION),
                            Lang::En => {
                                format!("Automatically updated background service to v{}!", APP_VERSION)
                            }
                        }
                    } else {
                        match lang {
                            Lang::Vi => {
                                format!("Đã tự động cập nhật từ v{} lên v{}!", prev, APP_VERSION)
                            }
                            Lang::En => {
                                format!("Automatically updated from v{} to v{}!", prev, APP_VERSION)
                            }
                        }
                    };
                    *mem.auto_upgrade_notice.lock().unwrap() = Some(note.clone());
                    send_log(tx, &note);
                } else if let Some(prev_ver) = installer::should_auto_upgrade_on_launch() {
                    send_log(
                        tx,
                        &match lang {
                            Lang::Vi => format!(
                                "Phát hiện bản cũ (v{}) — đang tự nâng cấp lên v{}...",
                                prev_ver, APP_VERSION
                            ),
                            Lang::En => format!(
                                "Detected older version (v{}) — upgrading to v{}...",
                                prev_ver, APP_VERSION
                            ),
                        },
                    );
                    match installer::perform_auto_upgrade(None, |line| send_log(tx, line)) {
                        Ok(_) => {
                            let note = match lang {
                                Lang::Vi => {
                                    format!("Đã nâng cấp tự động từ v{} lên v{}!", prev_ver, APP_VERSION)
                                }
                                Lang::En => {
                                    format!("Upgraded automatically from v{} to v{}!", prev_ver, APP_VERSION)
                                }
                            };
                            *mem.auto_upgrade_notice.lock().unwrap() = Some(note);
                        }
                        Err(e) => send_log(tx, &format!("[ERROR] {}", e)),
                    }
                }
            }
            let cfg = load_or_default_config();
            if startup::is_agent_process_running() {
                let _ = open_pair_v2_window(&cfg, QrTab::Lan, mem);
                sync_pair_status_from_agent(&cfg, mem);
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(tx, "init", false, "", false);
        }
        BackendCommand::Refresh => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(tx, "refresh", true, lang.tr("Đang đồng bộ...", "Refreshing..."), false);
            sync_pair_status_from_agent(&cfg, mem);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "refresh",
                false,
                lang.tr("Đã cập nhật trạng thái mới nhất.", "State refreshed."),
                false,
            );
        }
        BackendCommand::StartAndroidPairV2(tab) => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            if let Err(e) = open_pair_v2_window(&cfg, tab, mem) {
                send_status(tx, "pair_v2", false, &e, true);
            } else {
                sync_pair_status_from_agent(&cfg, mem);
                send_status(
                    tx,
                    "pair_v2",
                    false,
                    lang.tr("Đã tạo mã QR v2 mới (hiệu lực 120 giây).", "Generated fresh 120s QR v2 code."),
                    false,
                );
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::StartPwaMagicLink => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            if let Err(e) = open_pwa_magic_qr(&cfg, mem) {
                send_status(tx, "pair_pwa", false, &e, true);
            } else {
                sync_pair_status_from_agent(&cfg, mem);
                send_status(
                    tx,
                    "pair_pwa",
                    false,
                    lang.tr("Đã tạo QR Magic-Link PWA (hiệu lực 120 giây).", "Generated 120s PWA Magic-Link QR."),
                    false,
                );
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::PollPairStatus => {
            let cfg = load_or_default_config();
            sync_pair_status_from_agent(&cfg, mem);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::ConfirmPairChallenge(cid) => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let body = json!({ "challenge_id": cid }).to_string();
            match local_agent_http_json(cfg.port, "POST", "/api/pair/v2/confirm", Some(&body)) {
                Ok(_) => {
                    *mem.qr_lan.lock().unwrap() = None;
                    *mem.qr_tailscale.lock().unwrap() = None;
                    *mem.qr_pwa.lock().unwrap() = None;
                    sync_pair_status_from_agent(&cfg, mem);
                    send_log(tx, lang.tr("Đã ghép đôi thiết bị qua SAS thành công.", "Device paired via SAS confirmation."));
                    send_status(tx, "pair_confirm", false, lang.tr("Đã chấp nhận ghép đôi thiết bị!", "Device pairing approved!"), false);
                }
                Err(e) => send_status(tx, "pair_confirm", false, &e, true),
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::RejectPairChallenge(cid) => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let body = json!({ "challenge_id": cid }).to_string();
            match local_agent_http_json(cfg.port, "POST", "/api/pair/v2/reject", Some(&body)) {
                Ok(_) => {
                    sync_pair_status_from_agent(&cfg, mem);
                    send_status(tx, "pair_reject", false, lang.tr("Đã từ chối yêu cầu ghép đôi.", "Rejected pairing request."), false);
                }
                Err(e) => send_status(tx, "pair_reject", false, &e, true),
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::MigrateLegacyData => {
            let cfg_before = load_or_default_config();
            let lang = Lang::from_code(&cfg_before.language);
            match migrate_legacy_data_to_portable() {
                Ok(n) => {
                    let cfg_after = load_or_default_config();
                    send_log(tx, &format!("Migrated {} legacy files to Portable data/", n));
                    push_snapshot(tx, &cfg_after, mem, launch_opts, false);
                    send_status(
                        tx,
                        "migrate_legacy",
                        false,
                        &match lang {
                            Lang::Vi => format!("Đã di chuyển {} tệp cấu hình sang thư mục Portable!", n),
                            Lang::En => format!("Migrated {} files into Portable data folder!", n),
                        },
                        false,
                    );
                }
                Err(e) => send_status(tx, "migrate_legacy", false, &e, true),
            }
        }
        BackendCommand::SetLanguage(raw_lang) => {
            let mut cfg = load_or_default_config();
            cfg.language = Lang::from_code(&raw_lang).as_code().to_string();
            let _ = save_config(&cfg);
            let had_checks = !mem.checks.lock().unwrap().is_empty();
            push_snapshot(tx, &cfg, mem, launch_opts, had_checks);
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "set_language",
                false,
                lang.tr("Đã chuyển sang Tiếng Việt.", "Switched to English."),
                false,
            );
        }
        BackendCommand::OneClickSetup => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "one_click_setup",
                true,
                lang.tr("Đang chạy Thiết lập tự động...", "Running One-Click Setup..."),
                false,
            );
            send_log(
                tx,
                lang.tr("--- Bắt đầu thiết lập tự động ---", "--- Starting One-Click Setup ---"),
            );
            match installer::perform_one_click_setup(
                cfg.clone(),
                lang,
                |line| send_log(tx, line),
                |step| send_log(tx, &format!("[{}] {}", step.status.to_uppercase(), step.detail)),
            ) {
                Ok(updated) => {
                    send_log(
                        tx,
                        lang.tr("=== Thiết lập hoàn tất! ===", "=== Setup completed! ==="),
                    );
                    let _ = open_pair_v2_window(&updated, QrTab::Lan, mem);
                    push_snapshot(tx, &updated, mem, launch_opts, false);
                    send_status(
                        tx,
                        "one_click_setup",
                        false,
                        lang.tr(
                            "Thiết lập xong! Hãy quét mã QR trên màn hình bằng điện thoại.",
                            "Setup done! Scan the QR code on screen with your phone.",
                        ),
                        false,
                    );
                }
                Err(e) => {
                    send_log(tx, &format!("[ERROR] {}", e));
                    push_snapshot(tx, &cfg, mem, launch_opts, false);
                    send_status(tx, "one_click_setup", false, &e, true);
                }
            }
        }
        BackendCommand::SavePort(port) => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            cfg.port = port.max(1024);
            send_status(
                tx,
                "save_port",
                true,
                lang.tr("Đang áp dụng cổng mới & khởi động lại...", "Applying port & restarting agent..."),
                false,
            );
            let res = installer::perform_install(cfg.clone(), |line| send_log(tx, line));
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            match res {
                Ok(()) => send_status(
                    tx,
                    "save_port",
                    false,
                    &match lang {
                        Lang::Vi => format!("Đã áp dụng cổng {} và khởi động lại dịch vụ.", cfg.port),
                        Lang::En => format!("Applied port {} and restarted agent.", cfg.port),
                    },
                    false,
                ),
                Err(e) => send_status(tx, "save_port", false, &e, true),
            }
        }
        BackendCommand::RestartAgent => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "restart_agent",
                true,
                lang.tr("Đang khởi động lại dịch vụ nền...", "Restarting background agent..."),
                false,
            );
            let res = startup::start_agent_detached(None);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            match res {
                Ok(()) => {
                    send_log(
                        tx,
                        lang.tr("Đã khởi động lại dịch vụ nền.", "Background agent restarted."),
                    );
                    send_status(
                        tx,
                        "restart_agent",
                        false,
                        lang.tr("Đã khởi động lại dịch vụ nền.", "Background agent restarted."),
                        false,
                    );
                }
                Err(e) => {
                    send_log(tx, &format!("[ERROR] {}", e));
                    send_status(tx, "restart_agent", false, &e, true);
                }
            }
        }
        BackendCommand::MinimizeToTray => {
            if !startup::is_agent_process_running() {
                if let Err(e) = startup::start_agent_detached(None) {
                    send_log(tx, &format!("[ERROR] {}", e));
                    send_status(tx, "minimize_to_tray", false, &e, true);
                    return;
                }
            }
            let _ = tx.send(BackendEvent::CloseWindow);
        }
        BackendCommand::ToggleProvider(pid, enabled) => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            cfg.providers.get_mut(pid).enabled = enabled;
            let _ = save_config(&cfg);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "toggle_provider",
                false,
                &format!(
                    "{}: {}",
                    pid.display_name(),
                    if enabled {
                        lang.tr("Đã bật", "Enabled")
                    } else {
                        lang.tr("Đã tắt", "Disabled")
                    }
                ),
                false,
            );
        }
        BackendCommand::RefreshProviders => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "refresh_providers",
                true,
                lang.tr("Đang quét lại Registry PATH & 3 AI CLI...", "Verifying PATH & 3 AI CLI engines..."),
                false,
            );
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "refresh_providers",
                false,
                lang.tr("Đã xác minh xong 3 AI CLI.", "Verified all 3 AI CLI engines."),
                false,
            );
        }
        BackendCommand::GuidedCliTerminal(pid, mode) => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let cmd_str = match (pid, mode) {
                (ProviderId::Antigravity, "login") => "agy acp --login",
                (ProviderId::Antigravity, _) => "irm https://antigravity.google/install.ps1 | iex",
                (ProviderId::ClaudeCode, "login") => "claude login",
                (ProviderId::ClaudeCode, _) => "irm https://claude.ai/install.ps1 | iex",
                (ProviderId::Codex, "login") => "codex login",
                (ProviderId::Codex, _) => "npm install -g @openai/codex",
            };
            let done_msg = lang.tr(
                "Xong! Hay quay lai Gravity Remote va bam Kiem tra lai.",
                "Done! Return to Gravity Remote and click Check again.",
            );
            let title = format!("Gravity Remote · {} ({})", pid.display_name(), mode);
            let ps_script = format!(
                "$Host.UI.RawUI.WindowTitle = '{}'; Write-Host '=== {} ===' -ForegroundColor Cyan; Write-Host 'Command: {}' -ForegroundColor Yellow; {}; Write-Host ''; Write-Host '{}' -ForegroundColor Green",
                title, title, cmd_str, cmd_str, done_msg
            );
            let mut ps_cmd = std::process::Command::new("powershell.exe");
            ps_cmd.args([
                "-NoExit",
                "-ExecutionPolicy",
                "Bypass",
                "-Command",
                &ps_script,
            ]);
            #[cfg(windows)]
            {
                use std::os::windows::process::CommandExt;
                ps_cmd.creation_flags(0x0000_0010); // CREATE_NEW_CONSOLE
            }
            let _ = ps_cmd.spawn();
            send_status(
                tx,
                "guided_cli_terminal",
                false,
                &match lang {
                    Lang::Vi => format!(
                        "Đã mở Terminal hướng dẫn cho {}. Xong hãy bấm 'Xác minh'.",
                        pid.display_name()
                    ),
                    Lang::En => format!(
                        "Opened guided terminal for {}. Click 'Verify' once complete.",
                        pid.display_name()
                    ),
                },
                false,
            );
        }
        BackendCommand::BrowseAndAddProject => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let desc = lang
                .tr("Chọn thư mục dự án cho Gravity Remote", "Select project folder for Gravity Remote")
                .replace('\'', "''");
            let ps = format!(
                "Add-Type -AssemblyName System.Windows.Forms; \
                 $d = New-Object System.Windows.Forms.FolderBrowserDialog; \
                 $d.Description = '{}'; \
                 if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {{ Write-Output $d.SelectedPath }}",
                desc
            );
            send_status(
                tx,
                "browse_folder",
                true,
                lang.tr("Đang mở hộp thoại chọn thư mục Windows...", "Opening Windows folder dialog..."),
                false,
            );
            if let Ok(res) = run_hidden_powershell(&ps, Duration::from_secs(120)) {
                let picked = res.stdout.trim();
                if !picked.is_empty() {
                    match add_or_update_managed_project(
                        &mut cfg, picked, None, "custom", None, None, None, false,
                    ) {
                        Ok(proj) => {
                            let _ = save_config(&cfg);
                            send_log(tx, &format!("+ {} ({})", proj.name, proj.path));
                            push_snapshot(tx, &cfg, mem, launch_opts, false);
                            send_status(
                                tx,
                                "add_project",
                                false,
                                &format!("{}: {}", lang.tr("Đã thêm dự án", "Added project"), proj.name),
                                false,
                            );
                        }
                        Err(e) => {
                            send_log(tx, &format!("[ERROR] {}", e));
                            send_status(tx, "add_project", false, &e, true);
                        }
                    }
                    return;
                }
            }
            send_status(tx, "browse_folder", false, "", false);
        }
        BackendCommand::DiscoverDesktopProjects => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "discover_desktop_projects",
                true,
                lang.tr("Đang quét workspace từ 3 AI CLI...", "Scanning workspaces from 3 AI CLIs..."),
                false,
            );
            let existing = discover_projects_with_config(&cfg);
            let mut convs = acp::list_local_acp_conversations();
            convs.extend(list_local_claude_conversations());
            convs.extend(list_local_codex_conversations());
            let mut by_path: HashMap<String, DesktopProjectCandidate> = HashMap::new();
            for c in convs {
                if c.cwd.trim().is_empty()
                    || (c.app_data_dir != "antigravity"
                        && c.app_data_dir != "antigravity-cli"
                        && c.app_data_dir != "claude_code"
                        && c.app_data_dir != "codex")
                {
                    continue;
                }
                let norm = normalize_windows_path_str(&c.cwd);
                let p = std::path::Path::new(&norm);
                if !p.is_dir() || p.parent().is_none() {
                    continue;
                }
                let key = norm.to_ascii_lowercase();
                let is_managed = existing.iter().any(|ep| {
                    normalize_windows_path_str(&ep.path).eq_ignore_ascii_case(&norm)
                });
                let entry = by_path.entry(key).or_insert_with(|| {
                    let name = p
                        .file_name()
                        .and_then(|n| n.to_str())
                        .unwrap_or(&norm)
                        .to_string();
                    DesktopProjectCandidate {
                        id: project_id_for_path(p),
                        name,
                        path: norm.clone(),
                        conversation_count: 0,
                        is_managed,
                    }
                });
                entry.conversation_count += 1;
            }
            let mut list: Vec<DesktopProjectCandidate> = by_path.into_values().collect();
            list.sort_by_key(|a| std::cmp::Reverse(a.conversation_count));
            let count = list.len();
            let _ = tx.send(BackendEvent::DesktopProjects(list));
            send_status(
                tx,
                "discover_desktop_projects",
                false,
                &match lang {
                    Lang::Vi => {
                        format!("Tìm thấy {} workspace từ Claude / Codex / Antigravity.", count)
                    }
                    Lang::En => {
                        format!("Found {} workspaces from Claude / Codex / Antigravity.", count)
                    }
                },
                false,
            );
        }
        BackendCommand::AddDesktopProject { path, name } => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let res = add_or_update_managed_project(
                &mut cfg,
                &path,
                Some(name.as_str()).filter(|s| !s.trim().is_empty()),
                "desktop_sync",
                None,
                None,
                None,
                false,
            );
            match res {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    send_log(tx, &format!("+ {} ({})", proj.name, proj.path));
                    push_snapshot(tx, &cfg, mem, launch_opts, false);
                    send_status(
                        tx,
                        "add_project",
                        false,
                        &format!("{}: {}", lang.tr("Đã thêm dự án", "Added project"), proj.name),
                        false,
                    );
                }
                Err(e) => send_status(tx, "add_project", false, &e, true),
            }
        }
        BackendCommand::TogglePinProject { id, pinned } => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            match edit_managed_project(&mut cfg, &id, None, None, None, None, Some(pinned)) {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    push_snapshot(tx, &cfg, mem, launch_opts, false);
                    send_status(
                        tx,
                        "edit_project",
                        false,
                        &format!("{}: {}", lang.tr("Đã cập nhật", "Updated"), proj.name),
                        false,
                    );
                }
                Err(e) => send_status(tx, "edit_project", false, &e, true),
            }
        }
        BackendCommand::RemoveProject(id) => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            match remove_managed_project(&mut cfg, &id) {
                Ok(_) => {
                    let _ = save_config(&cfg);
                    push_snapshot(tx, &cfg, mem, launch_opts, false);
                    send_status(
                        tx,
                        "remove_project",
                        false,
                        lang.tr("Đã gỡ dự án khỏi danh sách.", "Project removed."),
                        false,
                    );
                }
                Err(e) => send_status(tx, "remove_project", false, &e, true),
            }
        }
        BackendCommand::ToggleRemotePaused(next) => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            cfg.remote.remote_paused = next;
            let _ = save_config(&cfg);
            let _ = post_local_agent_security(
                cfg.port,
                "/api/security/pause-remote",
                &json!({ "paused": next }).to_string(),
            );
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "toggle_remote_paused",
                false,
                if next {
                    lang.tr("Đã tạm dừng truy cập từ xa.", "Remote access paused.")
                } else {
                    lang.tr("Đã bật lại truy cập từ xa.", "Remote access resumed.")
                },
                false,
            );
        }
        BackendCommand::RevokeAllDevices => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let _ = post_local_agent_security(cfg.port, "/api/security/revoke-all", "{}");
            let _ = fs::remove_file(gravity_remote_core::config::tokens_dpapi_file_path());
            let _ = fs::remove_file(gravity_remote_core::config::tokens_file_path());
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "revoke_all_devices",
                false,
                lang.tr("Đã thu hồi toàn bộ thiết bị đã ghép đôi.", "Revoked all paired devices."),
                false,
            );
        }
        BackendCommand::EnableTailscaleServe => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "enable_tailscale_serve",
                true,
                lang.tr("Đang bật Tailscale Serve HTTPS...", "Enabling Tailscale Serve HTTPS..."),
                false,
            );
            let res = network::enable_tailscale_serve_https(cfg.port);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            match res {
                Ok(st) => {
                    let msg = st.https_url.unwrap_or_else(|| {
                        lang.tr("Đã bật Tailscale Serve HTTPS.", "Tailscale Serve HTTPS enabled.")
                            .to_string()
                    });
                    send_log(tx, &format!("Tailscale Serve: {}", msg));
                    send_status(tx, "enable_tailscale_serve", false, &msg, false);
                }
                Err(e) => {
                    send_log(tx, &format!("[ERROR] {}", e));
                    send_status(tx, "enable_tailscale_serve", false, &e, true);
                }
            }
        }
        BackendCommand::DisableTailscaleServe => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let res = network::disable_tailscale_serve_https(cfg.port);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            match res {
                Ok(_) => send_status(
                    tx,
                    "disable_tailscale_serve",
                    false,
                    lang.tr("Đã tắt Tailscale Serve HTTPS.", "Tailscale Serve HTTPS disabled."),
                    false,
                ),
                Err(e) => send_status(tx, "disable_tailscale_serve", false, &e, true),
            }
        }
        BackendCommand::ToggleAutoStart(v) => {
            let mut cfg = load_or_default_config();
            cfg.auto_start = v;
            let _ = save_config(&cfg);
            if v {
                let agent_exe = gravity_remote_core::config::installed_agent_exe();
                let _ = startup::register_startup_task(&agent_exe);
            } else {
                let _ = startup::unregister_startup_task();
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::ToggleKeepAwake(v) => {
            let mut cfg = load_or_default_config();
            cfg.keep_awake = v;
            let _ = save_config(&cfg);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::ToggleGamingAuto(v) => {
            let mut cfg = load_or_default_config();
            cfg.gaming_mode_auto = v;
            let _ = save_config(&cfg);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::ToggleGamingManual(v) => {
            let mut cfg = load_or_default_config();
            cfg.gaming_mode_manual = v;
            let _ = save_config(&cfg);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::ToggleAllowLan(v) => {
            let mut cfg = load_or_default_config();
            cfg.remote.allow_lan = v;
            let _ = save_config(&cfg);
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
        BackendCommand::RunChecks => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "run_checks",
                true,
                lang.tr("Đang quét chẩn đoán hệ thống...", "Running preflight diagnostics..."),
                false,
            );
            push_snapshot(tx, &cfg, mem, launch_opts, true);
            send_status(
                tx,
                "run_checks",
                false,
                lang.tr("Đã hoàn tất quét chẩn đoán hệ thống.", "System diagnostics completed."),
                false,
            );
        }
        BackendCommand::RunTests => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "run_tests",
                true,
                lang.tr("Đang chạy bộ tự kiểm thử Edge Cases...", "Running edge-case self-tests..."),
                false,
            );
            if let Ok(rt) = tokio::runtime::Builder::new_multi_thread().enable_all().build() {
                let items = rt.block_on(self_tests::run_edge_case_suite(&cfg));
                *mem.tests.lock().unwrap() = items;
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
            send_status(
                tx,
                "run_tests",
                false,
                lang.tr("Đã chạy xong bộ kiểm thử.", "Self-tests completed."),
                false,
            );
        }
        BackendCommand::ExportReport => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_status(
                tx,
                "export_report",
                true,
                lang.tr("Đang xuất báo cáo chẩn đoán JSON...", "Exporting diagnostic JSON report..."),
                false,
            );
            let preflight = diagnostics::run_preflight_checks(&cfg);
            let edge_case_tests = tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .map(|rt| rt.block_on(self_tests::run_edge_case_suite(&cfg)))
                .unwrap_or_default();
            *mem.tests.lock().unwrap() = edge_case_tests.clone();

            let report = DiagnosticReport {
                generated_at: chrono::Utc::now().to_rfc3339(),
                preflight,
                edge_case_tests,
            };
            let out_path = std::env::var("USERPROFILE")
                .map(|u| {
                    PathBuf::from(u)
                        .join("Desktop")
                        .join("gravity-remote-diagnostic-report.json")
                })
                .unwrap_or_else(|_| app_data_dir().join("diagnostic_report.json"));
            if let Ok(mut scrubbed_val) = serde_json::to_value(&report) {
                scrub_json_value(&mut scrubbed_val);
                if let Ok(json_text) = serde_json::to_string_pretty(&scrubbed_val) {
                    match fs::write(&out_path, json_text) {
                        Ok(()) => send_log(
                            tx,
                            &format!(
                                "{} {}",
                                lang.tr("Đã xuất báo cáo tại", "Exported report to"),
                                out_path.display()
                            ),
                        ),
                        Err(e) => send_log(tx, &format!("[ERROR] {}", e)),
                    }
                }
            }
            push_snapshot(tx, &cfg, mem, launch_opts, true);
            send_status(
                tx,
                "export_report",
                false,
                lang.tr("Đã xuất báo cáo chẩn đoán JSON.", "Diagnostic JSON report exported."),
                false,
            );
        }
        BackendCommand::CheckUpdate => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let _ = tx.send(BackendEvent::UpdateStatus(Box::new(UpdateBannerState::Checking(
                lang.tr(
                    "Đang kiểm tra bản phát hành mới từ GitHub...",
                    "Checking GitHub for updates...",
                )
                .to_string(),
            ))));
            match updater::check_for_pc_update() {
                Ok(info) => {
                    *mem.latest_update.lock().unwrap() = Some(info.clone());
                    let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                        UpdateBannerState::Checked(Box::new(info)),
                    )));
                }
                Err(e) => {
                    let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                        UpdateBannerState::Error(e),
                    )));
                }
            }
        }
        BackendCommand::ApplyUpdate => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let Some(info) = mem.latest_update.lock().unwrap().clone() else {
                let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                    UpdateBannerState::Error(
                        lang.tr("Vui lòng kiểm tra cập nhật trước.", "Please check for updates first.")
                            .to_string(),
                    ),
                )));
                return;
            };
            if !info.update_available {
                let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                    UpdateBannerState::Checked(Box::new(info)),
                )));
                return;
            }
            let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                UpdateBannerState::Downloading(match lang {
                    Lang::Vi => {
                        format!("Đang tải v{} và kiểm tra an toàn...", info.latest_version)
                    }
                    Lang::En => {
                        format!("Downloading v{} and verifying safety...", info.latest_version)
                    }
                }),
            )));
            match updater::download_and_stage_pc_update(&info, false, 100 * 1024) {
                Ok(artifact) => {
                    let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                        UpdateBannerState::Installing(
                            lang.tr("Đang cài đặt bản cập nhật Portable...", "Installing Portable update...")
                                .to_string(),
                        ),
                    )));
                    let pid_str = std::process::id().to_string();
                    let exe_str = artifact.exe_path.to_string_lossy().to_string();
                    let target_dir = portable_root_dir().to_string_lossy().to_string();
                    let spawn_res = if artifact.is_portable_zip {
                        spawn_hidden_detached(
                            &exe_str,
                            &[
                                "--apply-portable-update",
                                "--target-dir",
                                &target_dir,
                                "--wait-pid",
                                &pid_str,
                                "--reopen-gui",
                            ],
                            artifact.exe_path.parent(),
                        )
                    } else {
                        spawn_hidden_detached(
                            &exe_str,
                            &["--auto-update", "--wait-pid", &pid_str, "--reopen-gui"],
                            artifact.exe_path.parent(),
                        )
                    };
                    match spawn_res {
                        Ok(_) => {
                            std::thread::sleep(Duration::from_millis(200));
                            let _ = tx.send(BackendEvent::CloseWindow);
                        }
                        Err(e) => {
                            let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                                UpdateBannerState::Error(format!("Failed launching updater: {}", e)),
                            )));
                        }
                    }
                }
                Err(e) => {
                    let _ = tx.send(BackendEvent::UpdateStatus(Box::new(
                        UpdateBannerState::Error(e),
                    )));
                }
            }
        }
        BackendCommand::OpenReleaseUrl(raw) => {
            let url = if raw.starts_with("https://") {
                raw
            } else {
                GITHUB_RELEASES_PAGE_URL.to_string()
            };
            let _ = spawn_hidden_detached("cmd.exe", &["/C", "start", "", &url], None);
        }
        BackendCommand::Uninstall => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            send_log(
                tx,
                lang.tr("--- Bắt đầu gỡ cài đặt ---", "--- Starting uninstall ---"),
            );
            match installer::perform_uninstall(cfg.port, |line| send_log(tx, line)) {
                Ok(()) => {
                    send_log(
                        tx,
                        lang.tr("=== Gỡ cài đặt hoàn tất ===", "=== Uninstall completed ==="),
                    );
                    send_status(
                        tx,
                        "uninstall",
                        false,
                        lang.tr("Đã hoàn tất gỡ cài đặt.", "Uninstall finished."),
                        false,
                    );
                }
                Err(e) => {
                    send_log(tx, &format!("[ERROR] {}", e));
                    send_status(tx, "uninstall", false, &e, true);
                }
            }
            push_snapshot(tx, &cfg, mem, launch_opts, false);
        }
    }
}
