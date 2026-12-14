use std::fs;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::{json, Value};
use tao::dpi::LogicalSize;
use tao::event::{Event, WindowEvent};
use tao::event_loop::{ControlFlow, EventLoopBuilder, EventLoopProxy};
use tao::window::{Icon, WindowBuilder};
use wry::WebViewBuilder;

use gravity_remote_agent::self_tests;
use gravity_remote_core::acp;
use gravity_remote_core::agy;
use gravity_remote_core::config::{
    add_or_update_managed_project, app_data_dir, discover_projects_with_config,
    edit_managed_project, load_or_default_config, normalize_windows_path_str, project_id_for_path,
    remove_managed_project, save_config, BridgeConfig,
};
use gravity_remote_core::diagnostics::{self, DiagnosticReport};
use gravity_remote_core::error_scrub::scrub_json_value;
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::network;
use gravity_remote_core::providers::claude::list_local_claude_conversations;
use gravity_remote_core::providers::codex::list_local_codex_conversations;
use gravity_remote_core::providers::registry::probe_provider_sync;
use gravity_remote_core::providers::ProviderId;
use gravity_remote_core::startup;
use gravity_remote_core::updater::{self, UpdateCheckResult};
use gravity_remote_core::win::{run_hidden_powershell, spawn_hidden_detached};
use gravity_remote_core::{APP_VERSION, GITHUB_RELEASES_PAGE_URL};

use crate::installer;

const SETUP_HTML: &str = include_str!("../../../assets/setup_ui/index.html");
const WINDOW_ICON_RGBA: &[u8] = include_bytes!("../../../assets/tray_icon_32x32.rgba");

#[derive(Debug, Clone, Default)]
pub struct LaunchOptions {
    pub open_updates: bool,
    pub upgraded_from: Option<String>,
}

#[derive(Debug)]
enum UiEvent {
    EvalJs(String),
    CloseToTray,
}

#[derive(Default)]
struct GuiSessionState {
    tests: Mutex<Vec<gravity_remote_core::CheckItem>>,
    checks: Mutex<Vec<gravity_remote_core::CheckItem>>,
    latest_update: Mutex<Option<UpdateCheckResult>>,
    launch_opts: LaunchOptions,
    auto_upgrade_notice: Mutex<Option<String>>,
    startup_upgrade_checked: Mutex<bool>,
}

pub fn run_gui(launch_opts: LaunchOptions) -> Result<(), String> {
    let event_loop = EventLoopBuilder::<UiEvent>::with_user_event().build();
    let proxy = event_loop.create_proxy();

    let win_icon = Icon::from_rgba(WINDOW_ICON_RGBA.to_vec(), 32, 32).ok();
    let window = WindowBuilder::new()
        .with_title(format!("Gravity Remote v{}", APP_VERSION))
        .with_inner_size(LogicalSize::new(980.0, 680.0))
        .with_min_inner_size(LogicalSize::new(800.0, 560.0))
        .with_window_icon(win_icon)
        .build(&event_loop)
        .map_err(|e| format!("Failed creating window: {}", e))?;

    let session_state = Arc::new(GuiSessionState {
        launch_opts,
        ..Default::default()
    });
    let proxy_ipc = proxy.clone();
    let state_ipc = Arc::clone(&session_state);

    let webview = WebViewBuilder::new()
        .with_html(SETUP_HTML)
        .with_ipc_handler(move |req| {
            let body = req.body().to_string();
            let p = proxy_ipc.clone();
            let s = Arc::clone(&state_ipc);
            std::thread::spawn(move || handle_ipc_message(&body, &p, &s));
        })
        .build(&window)
        .map_err(|e| format!("Failed creating WebView2: {}", e))?;

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        match event {
            Event::UserEvent(UiEvent::EvalJs(script)) => {
                let _ = webview.evaluate_script(&script);
            }
            Event::UserEvent(UiEvent::CloseToTray) => {
                *control_flow = ControlFlow::Exit;
            }
            Event::WindowEvent {
                event: WindowEvent::CloseRequested,
                ..
            } => {
                *control_flow = ControlFlow::Exit;
            }
            _ => {}
        }
    });
}

fn push_event(proxy: &EventLoopProxy<UiEvent>, payload: Value) {
    if let Ok(json_str) = serde_json::to_string(&payload) {
        let script = format!("window.__onRustEvent && window.__onRustEvent({});", json_str);
        let _ = proxy.send_event(UiEvent::EvalJs(script));
    }
}

fn push_log(proxy: &EventLoopProxy<UiEvent>, msg: &str) {
    push_event(proxy, json!({ "type": "log", "message": msg }));
}

fn post_local_agent_security(port: u16, path: &str, body_json: &str) -> Result<(), String> {
    use std::io::Write;
    use std::net::TcpStream;
    let addr = format!("127.0.0.1:{}", port);
    let mut stream = TcpStream::connect(&addr).map_err(|e| e.to_string())?;
    let _ = stream.set_write_timeout(Some(Duration::from_secs(2)));
    let req = format!(
        "POST {} HTTP/1.1\r\nHost: {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
        path,
        addr,
        body_json.len(),
        body_json
    );
    stream.write_all(req.as_bytes()).map_err(|e| e.to_string())
}

fn push_action_status(proxy: &EventLoopProxy<UiEvent>, action: &str, status: &str, message: &str) {
    push_event(
        proxy,
        json!({
            "type": "action_status",
            "action": action,
            "status": status,
            "message": message,
        }),
    );
}

fn push_full_state(
    proxy: &EventLoopProxy<UiEvent>,
    cfg: &BridgeConfig,
    session_state: &Arc<GuiSessionState>,
    include_full_checks: bool,
) {
    let readiness = diagnostics::compute_setup_readiness(cfg);
    if include_full_checks {
        let pre = diagnostics::run_preflight_checks(cfg);
        *session_state.checks.lock().unwrap() = pre.checks;
    }

    let primary_url = readiness
        .lan_urls
        .first()
        .or_else(|| readiness.tailscale_urls.first())
        .cloned()
        .unwrap_or_else(|| format!("http://127.0.0.1:{}", cfg.port));
    let ts_url = readiness.tailscale_urls.first().map(String::as_str);
    let ts_serve = network::inspect_tailscale_serve_status(cfg.port);
    let qr_svg = network::generate_pairing_qr_svg_with_ts(&primary_url, &cfg.pairing_pin, ts_url).ok();
    let qr_ts_svg = ts_url.and_then(|u| network::generate_pairing_qr_svg(u, &cfg.pairing_pin).ok());
    let qr_pwa_svg = if ts_serve.serve_active {
        ts_serve
            .https_url
            .as_deref()
            .and_then(|u| network::generate_qr_svg_raw(u).ok())
    } else {
        None
    };
    let tests = session_state.tests.lock().unwrap().clone();
    let checks = session_state.checks.lock().unwrap().clone();
    let auto_upgrade_notice = session_state.auto_upgrade_notice.lock().unwrap().clone();
    let projects = discover_projects_with_config(cfg);
    let providers: Vec<Value> = ProviderId::ALL
        .iter()
        .map(|id| {
            let st = probe_provider_sync(*id, cfg, true, false);
            serde_json::to_value(st).unwrap_or_else(|_| json!({}))
        })
        .collect();

    push_event(
        proxy,
        json!({
            "type": "state",
            "app_version": APP_VERSION,
            "releases_page_url": GITHUB_RELEASES_PAGE_URL,
            "open_updates": session_state.launch_opts.open_updates,
            "auto_upgrade_notice": auto_upgrade_notice,
            "config": cfg,
            "readiness": readiness,
            "projects": projects,
            "providers": providers,
            "checks": checks,
            "tests": tests,
            "qr_svg": qr_svg,
            "qr_ts_svg": qr_ts_svg,
            "qr_pwa_svg": qr_pwa_svg,
            "tailscale_serve": ts_serve,
            "lan_urls": readiness.lan_urls,
            "tailscale_urls": readiness.tailscale_urls,
            "agent_running": readiness.agent_running,
            "install_dir": readiness.install_dir,
        }),
    );
}

fn merge_config_from_ipc(val: &Value) -> BridgeConfig {
    let mut cfg = load_or_default_config();
    if let Some(p) = val.get("port").and_then(|v| v.as_u64()) {
        if (1..=65535).contains(&p) {
            cfg.port = p as u16;
        }
    }
    if let Some(pin) = val.get("pairing_pin").and_then(|v| v.as_str()) {
        let trimmed = pin.trim();
        if trimmed.len() == 6 && trimmed.chars().all(|c| c.is_ascii_digit()) {
            cfg.pairing_pin = trimmed.to_string();
        }
    }
    if let Some(roots) = val.get("allowed_roots").and_then(|v| v.as_array()) {
        let parsed: Vec<String> = roots
            .iter()
            .filter_map(|r| r.as_str())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .collect();
        if !parsed.is_empty() {
            cfg.allowed_roots = parsed;
        }
    }
    if let Some(auto_start) = val.get("auto_start").and_then(|v| v.as_bool()) {
        cfg.auto_start = auto_start;
    }
    if let Some(keep_awake) = val.get("keep_awake").and_then(|v| v.as_bool()) {
        cfg.keep_awake = keep_awake;
    }
    if let Some(gm_auto) = val.get("gaming_mode_auto").and_then(|v| v.as_bool()) {
        cfg.gaming_mode_auto = gm_auto;
    }
    if let Some(gm_manual) = val.get("gaming_mode_manual").and_then(|v| v.as_bool()) {
        cfg.gaming_mode_manual = gm_manual;
    }
    if let Some(lang) = val.get("language").and_then(|v| v.as_str()) {
        cfg.language = Lang::from_code(lang).as_code().to_string();
    }
    if let Some(allow_lan) = val.get("allow_lan").and_then(|v| v.as_bool()) {
        cfg.remote.allow_lan = allow_lan;
    }
    if let Some(remote_paused) = val.get("remote_paused").and_then(|v| v.as_bool()) {
        cfg.remote.remote_paused = remote_paused;
    }
    cfg
}

fn handle_ipc_message(
    raw: &str,
    proxy: &EventLoopProxy<UiEvent>,
    session_state: &Arc<GuiSessionState>,
) {
    let Ok(val) = serde_json::from_str::<Value>(raw) else {
        return;
    };
    let action = val.get("action").and_then(|v| v.as_str()).unwrap_or("");
    if !action.is_empty() && action != "open_release_url" {
        push_action_status(proxy, action, "running", "");
    }

    match action {
        "init" => {
            let should_check_startup_upgrade = {
                let mut done = session_state.startup_upgrade_checked.lock().unwrap();
                if *done {
                    false
                } else {
                    *done = true;
                    true
                }
            };

            if should_check_startup_upgrade {
                let cfg_cur = load_or_default_config();
                let lang = Lang::from_code(&cfg_cur.language);
                if let Some(ref prev) = session_state.launch_opts.upgraded_from {
                    updater::cleanup_old_updates(None);
                    let note = if prev.is_empty() || prev == "unknown" {
                        match lang {
                            Lang::Vi => format!("Đã tự động cập nhật dịch vụ lên v{}!", APP_VERSION),
                            Lang::En => format!("Automatically updated background service to v{}!", APP_VERSION),
                        }
                    } else {
                        match lang {
                            Lang::Vi => format!("Đã tự động cập nhật từ v{} lên v{}!", prev, APP_VERSION),
                            Lang::En => format!("Automatically updated from v{} to v{}!", prev, APP_VERSION),
                        }
                    };
                    *session_state.auto_upgrade_notice.lock().unwrap() = Some(note.clone());
                    push_log(proxy, &note);
                } else if let Some(prev_ver) = installer::should_auto_upgrade_on_launch() {
                    push_log(
                        proxy,
                        &match lang {
                            Lang::Vi => format!("Phát hiện bản cũ (v{}) — đang tự nâng cấp lên v{}...", prev_ver, APP_VERSION),
                            Lang::En => format!("Detected older version (v{}) — upgrading to v{}...", prev_ver, APP_VERSION),
                        },
                    );
                    match installer::perform_auto_upgrade(None, |line| push_log(proxy, line)) {
                        Ok(_) => {
                            let note = match lang {
                                Lang::Vi => format!("Đã nâng cấp tự động từ v{} lên v{}!", prev_ver, APP_VERSION),
                                Lang::En => format!("Upgraded automatically from v{} to v{}!", prev_ver, APP_VERSION),
                            };
                            *session_state.auto_upgrade_notice.lock().unwrap() = Some(note);
                        }
                        Err(e) => {
                            push_log(proxy, &format!("[ERROR] {}", e));
                        }
                    }
                }
            }

            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(proxy, "init", "done", "");
        }
        "set_language" => {
            let mut cfg = load_or_default_config();
            let raw_lang = val.get("language").and_then(|v| v.as_str()).unwrap_or("vi");
            cfg.language = Lang::from_code(raw_lang).as_code().to_string();
            let _ = save_config(&cfg);
            let had_checks = !session_state.checks.lock().unwrap().is_empty();
            push_full_state(proxy, &cfg, session_state, had_checks);
            push_action_status(proxy, "set_language", "done", "");
        }
        "run_checks" => {
            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state, true);
            let lang = Lang::from_code(&cfg.language);
            push_action_status(
                proxy,
                "run_checks",
                "done",
                lang.tr("Đã hoàn tất quét chẩn đoán hệ thống.", "System diagnostics completed."),
            );
        }
        "one_click_setup" => {
            let cfg = merge_config_from_ipc(&val);
            let lang = Lang::from_code(&cfg.language);
            push_log(
                proxy,
                lang.tr("--- Bắt đầu thiết lập tự động ---", "--- Starting One-Click Setup ---"),
            );
            match installer::perform_one_click_setup(
                cfg.clone(),
                lang,
                |line| push_log(proxy, line),
                |step| {
                    push_event(proxy, json!({ "type": "setup_step", "step": step }));
                },
            ) {
                Ok(updated_cfg) => {
                    push_log(
                        proxy,
                        lang.tr("=== Thiết lập hoàn tất! ===", "=== Setup completed! ==="),
                    );
                    push_event(proxy, json!({ "type": "setup_finished", "ok": true }));
                    push_full_state(proxy, &updated_cfg, session_state, false);
                    push_action_status(
                        proxy,
                        "one_click_setup",
                        "done",
                        lang.tr("Thiết lập tự động hoàn tất!", "One-click setup completed!"),
                    );
                }
                Err(e) => {
                    push_log(proxy, &format!("[ERROR] {}", e));
                    push_event(proxy, json!({ "type": "setup_finished", "ok": false, "error": e }));
                    push_full_state(proxy, &cfg, session_state, false);
                    push_action_status(proxy, "one_click_setup", "error", &e);
                }
            }
        }
        "install_all" => {
            let cfg = merge_config_from_ipc(&val);
            let lang = Lang::from_code(&cfg.language);
            push_log(proxy, lang.tr("--- Lưu cấu hình & cài đặt ---", "--- Saving config & installing ---"));
            let res = installer::perform_install(cfg.clone(), |line| push_log(proxy, line));
            match &res {
                Ok(()) => push_log(proxy, lang.tr("=== Cài đặt thành công! ===", "=== Installation succeeded! ===")),
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(()) => push_action_status(
                    proxy,
                    "install_all",
                    "done",
                    lang.tr("Đã lưu cấu hình và áp dụng thành công!", "Settings saved and applied!"),
                ),
                Err(e) => push_action_status(proxy, "install_all", "error", &e),
            }
        }
        "install_agy" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            push_log(proxy, lang.tr("Đang cài đặt Antigravity CLI (agy)...", "Installing Antigravity CLI (agy)..."));
            match agy::install_agy_cli() {
                Ok(path) => push_log(proxy, &format!("agy CLI: {}", path)),
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
        }
        "agy_login" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            if let Some(exe) = agy::discover_agy_executable() {
                push_log(proxy, lang.tr("Đang mở cửa sổ đăng nhập Google...", "Opening Google sign-in..."));
                match agy::run_agy_login(&exe) {
                    Ok(()) => {
                        push_log(proxy, lang.tr("Đăng nhập Google hoàn tất.", "Google sign-in completed."));
                        push_event(proxy, json!({ "type": "login_finished", "ok": true }));
                    }
                    Err(e) => {
                        push_log(proxy, &format!("[WARN] {}", e));
                        push_event(proxy, json!({ "type": "login_finished", "ok": false, "error": e }));
                    }
                }
            } else {
                let err = lang
                    .tr("Chưa cài agy CLI. Hãy chạy Thiết lập tự động trước.", "agy CLI is not installed yet.")
                    .to_string();
                push_log(proxy, &format!("[ERROR] {}", err));
                push_event(proxy, json!({ "type": "login_finished", "ok": false, "error": err }));
            }
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(proxy, "agy_login", "done", "");
        }
        "run_tests" => {
            let cfg = merge_config_from_ipc(&val);
            let _ = save_config(&cfg);
            let rt = tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .expect("tokio");
            let items = rt.block_on(self_tests::run_edge_case_suite(&cfg));
            *session_state.tests.lock().unwrap() = items;
            push_full_state(proxy, &cfg, session_state, false);
            let lang = Lang::from_code(&cfg.language);
            push_action_status(
                proxy,
                "run_tests",
                "done",
                lang.tr("Đã chạy xong bộ kiểm thử.", "Self-tests completed."),
            );
        }
        "export_report" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let preflight = diagnostics::run_preflight_checks(&cfg);
            let rt = tokio::runtime::Builder::new_multi_thread()
                .enable_all()
                .build()
                .expect("tokio");
            let edge_case_tests = rt.block_on(self_tests::run_edge_case_suite(&cfg));
            *session_state.tests.lock().unwrap() = edge_case_tests.clone();

            let report = DiagnosticReport {
                generated_at: chrono::Utc::now().to_rfc3339(),
                preflight,
                edge_case_tests,
            };

            let out_path = std::env::var("USERPROFILE")
                .map(|u| PathBuf::from(u).join("Desktop").join("gravity-remote-diagnostic-report.json"))
                .unwrap_or_else(|_| app_data_dir().join("diagnostic_report.json"));
            if let Ok(mut scrubbed_val) = serde_json::to_value(&report) {
                scrub_json_value(&mut scrubbed_val);
                if let Ok(json_text) = serde_json::to_string_pretty(&scrubbed_val) {
                    match fs::write(&out_path, json_text) {
                        Ok(()) => push_log(proxy, &format!("{} {}", lang.tr("Đã xuất báo cáo tại", "Exported report to"), out_path.display())),
                        Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
                    }
                }
            }
            push_full_state(proxy, &cfg, session_state, true);
            push_action_status(
                proxy,
                "export_report",
                "done",
                lang.tr("Đã xuất báo cáo chẩn đoán JSON.", "Diagnostic JSON report exported."),
            );
        }
        "toggle_remote_paused" => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let next = val
                .get("paused")
                .and_then(|v| v.as_bool())
                .unwrap_or(!cfg.remote.remote_paused);
            cfg.remote.remote_paused = next;
            let _ = save_config(&cfg);
            let _ = post_local_agent_security(
                cfg.port,
                "/api/security/pause-remote",
                &json!({ "paused": next }).to_string(),
            );
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(
                proxy,
                "toggle_remote_paused",
                "done",
                if next {
                    lang.tr("Đã tạm dừng truy cập từ xa.", "Remote access paused.")
                } else {
                    lang.tr("Đã bật lại truy cập từ xa.", "Remote access resumed.")
                },
            );
        }
        "revoke_all_devices" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let _ = post_local_agent_security(cfg.port, "/api/security/revoke-all", "{}");
            let _ = fs::remove_file(gravity_remote_core::config::tokens_dpapi_file_path());
            let _ = fs::remove_file(gravity_remote_core::config::tokens_file_path());
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(
                proxy,
                "revoke_all_devices",
                "done",
                lang.tr(
                    "Đã thu hồi toàn bộ thiết bị đã ghép đôi.",
                    "Revoked all paired devices.",
                ),
            );
        }
        "enable_tailscale_serve" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let res = network::enable_tailscale_serve_https(cfg.port);
            match &res {
                Ok(st) => {
                    let url_str = st.https_url.as_deref().unwrap_or("https://<tailnet>");
                    push_log(
                        proxy,
                        &format!(
                            "{} {}",
                            lang.tr("Đã bật Tailscale Serve HTTPS:", "Enabled Tailscale Serve HTTPS:"),
                            url_str
                        ),
                    );
                }
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(st) => push_action_status(
                    proxy,
                    "enable_tailscale_serve",
                    "done",
                    st.https_url
                        .as_deref()
                        .unwrap_or(lang.tr("Đã bật Tailscale Serve HTTPS.", "Tailscale Serve HTTPS enabled.")),
                ),
                Err(e) => push_action_status(proxy, "enable_tailscale_serve", "error", &e),
            }
        }
        "disable_tailscale_serve" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let res = network::disable_tailscale_serve_https(cfg.port);
            match &res {
                Ok(_) => push_log(
                    proxy,
                    lang.tr("Đã tắt Tailscale Serve HTTPS.", "Disabled Tailscale Serve HTTPS."),
                ),
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(_) => push_action_status(
                    proxy,
                    "disable_tailscale_serve",
                    "done",
                    lang.tr("Đã tắt Tailscale Serve HTTPS.", "Tailscale Serve HTTPS disabled."),
                ),
                Err(e) => push_action_status(proxy, "disable_tailscale_serve", "error", &e),
            }
        }
        "restart_agent" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let res = startup::start_agent_detached(None);
            match &res {
                Ok(()) => push_log(proxy, lang.tr("Đã khởi động lại dịch vụ nền.", "Background agent restarted.")),
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(()) => push_action_status(
                    proxy,
                    "restart_agent",
                    "done",
                    lang.tr("Đã khởi động lại dịch vụ nền.", "Background agent restarted."),
                ),
                Err(e) => push_action_status(proxy, "restart_agent", "error", &e),
            }
        }
        "minimize_to_tray" => {
            if !startup::is_agent_process_running() {
                if let Err(e) = startup::start_agent_detached(None) {
                    push_log(proxy, &format!("[ERROR] {}", e));
                    return;
                }
            }
            let _ = proxy.send_event(UiEvent::CloseToTray);
        }
        "check_update" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            push_event(
                proxy,
                json!({
                    "type": "update_status",
                    "status": "checking",
                    "message": lang.tr("Đang kiểm tra bản phát hành mới từ GitHub...", "Checking GitHub for updates...")
                }),
            );
            match updater::check_for_pc_update() {
                Ok(info) => {
                    *session_state.latest_update.lock().unwrap() = Some(info.clone());
                    push_event(
                        proxy,
                        json!({
                            "type": "update_status",
                            "status": "checked",
                            "result": info
                        }),
                    );
                }
                Err(e) => {
                    push_event(
                        proxy,
                        json!({
                            "type": "update_status",
                            "status": "error",
                            "error": e
                        }),
                    );
                }
            }
        }
        "apply_update" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let info_opt = session_state.latest_update.lock().unwrap().clone();
            let Some(info) = info_opt else {
                push_event(
                    proxy,
                    json!({
                        "type": "update_status",
                        "status": "error",
                        "error": lang.tr("Vui lòng kiểm tra cập nhật trước.", "Please check for updates first.")
                    }),
                );
                return;
            };
            if !info.update_available {
                push_event(
                    proxy,
                    json!({
                        "type": "update_status",
                        "status": "checked",
                        "result": info
                    }),
                );
                return;
            }
            push_event(
                proxy,
                json!({
                    "type": "update_status",
                    "status": "downloading",
                    "message": match lang {
                        Lang::Vi => format!("Đang tải v{} và xác thực SHA-256...", info.latest_version),
                        Lang::En => format!("Downloading v{} and verifying SHA-256...", info.latest_version),
                    }
                }),
            );
            match updater::download_pc_update_installer(&info, false, 100 * 1024) {
                Ok(new_exe) => {
                    push_event(
                        proxy,
                        json!({
                            "type": "update_status",
                            "status": "installing",
                            "message": lang.tr("Đang cài đặt bản cập nhật...", "Installing update...")
                        }),
                    );
                    let pid_str = std::process::id().to_string();
                    match spawn_hidden_detached(
                        &new_exe.to_string_lossy(),
                        &["--auto-update", "--wait-pid", &pid_str, "--reopen-gui"],
                        new_exe.parent(),
                    )
                    {
                        Ok(_) => {
                            std::thread::sleep(Duration::from_millis(200));
                            let _ = proxy.send_event(UiEvent::CloseToTray);
                        }
                        Err(e) => {
                            push_event(
                                proxy,
                                json!({
                                    "type": "update_status",
                                    "status": "error",
                                    "error": format!("Failed launching updater: {}", e)
                                }),
                            );
                        }
                    }
                }
                Err(e) => {
                    push_event(
                        proxy,
                        json!({
                            "type": "update_status",
                            "status": "error",
                            "error": e
                        }),
                    );
                }
            }
        }
        "open_release_url" => {
            let url = val
                .get("url")
                .and_then(|v| v.as_str())
                .filter(|u| u.starts_with("https://"))
                .unwrap_or(GITHUB_RELEASES_PAGE_URL);
            let _ = spawn_hidden_detached("cmd.exe", &["/C", "start", "", url], None);
        }
        "uninstall" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            push_log(proxy, lang.tr("--- Bắt đầu gỡ cài đặt ---", "--- Starting uninstall ---"));
            match installer::perform_uninstall(cfg.port, |line| push_log(proxy, line)) {
                Ok(()) => push_log(proxy, lang.tr("=== Gỡ cài đặt hoàn tất ===", "=== Uninstall completed ===")),
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(
                proxy,
                "uninstall",
                "done",
                lang.tr("Đã hoàn tất gỡ cài đặt.", "Uninstall finished."),
            );
        }
        "browse_folder" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let desc = lang
                .tr("Chọn thư mục dự án cho Antigravity", "Select project folder for Antigravity")
                .replace('\'', "''");
            let ps = format!(
                "Add-Type -AssemblyName System.Windows.Forms; \
                 $d = New-Object System.Windows.Forms.FolderBrowserDialog; \
                 $d.Description = '{}'; \
                 if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) {{ Write-Output $d.SelectedPath }}",
                desc
            );
            if let Ok(res) = run_hidden_powershell(&ps, Duration::from_secs(120)) {
                let picked = res.stdout.trim();
                if !picked.is_empty() {
                    push_event(proxy, json!({ "type": "folder_picked", "path": picked }));
                }
            }
            push_action_status(proxy, "browse_folder", "done", "");
        }
        "add_project" => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let path = val.get("path").and_then(|v| v.as_str()).unwrap_or("");
            let name = val.get("name").and_then(|v| v.as_str());
            let source = val.get("source").and_then(|v| v.as_str()).unwrap_or("custom");
            let create_if_missing = val.get("create_if_missing").and_then(|v| v.as_bool()).unwrap_or(false);
            let res = add_or_update_managed_project(&mut cfg, path, name, source, None, None, None, create_if_missing);
            match &res {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    push_log(proxy, &format!("+ {} ({})", proj.name, proj.path));
                }
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(proj) => push_action_status(
                    proxy,
                    "add_project",
                    "done",
                    &format!("{}: {}", lang.tr("Đã thêm dự án", "Added project"), proj.name),
                ),
                Err(e) => push_action_status(proxy, "add_project", "error", &e),
            }
        }
        "edit_project" => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let id = val.get("id").and_then(|v| v.as_str()).unwrap_or("");
            let name = val.get("name").and_then(|v| v.as_str());
            let path = val.get("path").and_then(|v| v.as_str());
            let pinned = val.get("pinned").and_then(|v| v.as_bool());
            let res = edit_managed_project(&mut cfg, id, name, path, None, None, pinned);
            match &res {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    push_log(proxy, &format!("Updated '{}'", proj.name));
                }
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(proj) => push_action_status(
                    proxy,
                    "edit_project",
                    "done",
                    &format!("{}: {}", lang.tr("Đã cập nhật dự án", "Updated project"), proj.name),
                ),
                Err(e) => push_action_status(proxy, "edit_project", "error", &e),
            }
        }
        "remove_project" => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let id = val.get("id").and_then(|v| v.as_str()).unwrap_or("");
            let res = remove_managed_project(&mut cfg, id);
            match &res {
                Ok(_) => {
                    let _ = save_config(&cfg);
                }
                Err(e) => push_log(proxy, &format!("[ERROR] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state, false);
            match res {
                Ok(_) => push_action_status(
                    proxy,
                    "remove_project",
                    "done",
                    lang.tr("Đã gỡ dự án khỏi danh sách.", "Project removed."),
                ),
                Err(e) => push_action_status(proxy, "remove_project", "error", &e),
            }
        }
        "discover_desktop_projects" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let existing = discover_projects_with_config(&cfg);
            let mut convs = acp::list_local_acp_conversations();
            convs.extend(list_local_claude_conversations());
            convs.extend(list_local_codex_conversations());
            let mut by_path: std::collections::HashMap<String, Value> = std::collections::HashMap::new();
            for c in convs {
                if c.cwd.trim().is_empty()
                    || (c.app_data_dir != "antigravity"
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
                let is_managed = existing.iter().any(|ep| normalize_windows_path_str(&ep.path).eq_ignore_ascii_case(&norm));
                let entry = by_path.entry(key).or_insert_with(|| {
                    let name = p.file_name().and_then(|n| n.to_str()).unwrap_or(&norm).to_string();
                    json!({
                        "id": project_id_for_path(p),
                        "name": name,
                        "path": norm,
                        "conversation_count": 0,
                        "is_managed": is_managed,
                    })
                });
                if let Some(cnt) = entry.get_mut("conversation_count").and_then(|v| v.as_u64()).map(|n| n + 1) {
                    entry.as_object_mut().unwrap().insert("conversation_count".to_string(), json!(cnt));
                }
            }
            let list: Vec<Value> = by_path.into_values().collect();
            let count = list.len();
            push_event(proxy, json!({ "type": "desktop_projects", "projects": list }));
            push_action_status(
                proxy,
                "discover_desktop_projects",
                "done",
                &match lang {
                    Lang::Vi => format!("Đã tìm thấy {} workspace từ Antigravity / Claude / Codex.", count),
                    Lang::En => format!("Found {} workspaces from Antigravity / Claude / Codex.", count),
                },
            );
        }
        "toggle_provider" => {
            let mut cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let id_raw = val.get("provider").and_then(|v| v.as_str()).unwrap_or("");
            let enabled = val.get("enabled").and_then(|v| v.as_bool()).unwrap_or(true);
            if let Some(pid) = ProviderId::from_str_loose(id_raw) {
                cfg.providers.get_mut(pid).enabled = enabled;
                let _ = save_config(&cfg);
                push_full_state(proxy, &cfg, session_state, false);
                push_action_status(
                    proxy,
                    "toggle_provider",
                    "done",
                    &format!(
                        "{}: {}",
                        pid.display_name(),
                        if enabled {
                            lang.tr("Đã bật", "Enabled")
                        } else {
                            lang.tr("Đã tắt", "Disabled")
                        }
                    ),
                );
            } else {
                push_action_status(proxy, "toggle_provider", "error", "Unknown provider");
            }
        }
        "refresh_providers" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            push_full_state(proxy, &cfg, session_state, false);
            push_action_status(
                proxy,
                "refresh_providers",
                "done",
                lang.tr(
                    "Đã xác minh lại Registry PATH & trạng thái 3 AI CLI.",
                    "Verified Registry PATH & all 3 AI CLI engines.",
                ),
            );
        }
        "guided_cli_terminal" => {
            let cfg = load_or_default_config();
            let lang = Lang::from_code(&cfg.language);
            let id_raw = val.get("provider").and_then(|v| v.as_str()).unwrap_or("");
            let mode = val.get("mode").and_then(|v| v.as_str()).unwrap_or("install");
            let Some(pid) = ProviderId::from_str_loose(id_raw) else {
                push_action_status(proxy, "guided_cli_terminal", "error", "Unknown provider");
                return;
            };
            let cmd_str = match (pid, mode) {
                (ProviderId::Antigravity, "login") => "agy acp --login",
                (ProviderId::Antigravity, _) => "irm https://antigravity.google/install.ps1 | iex",
                (ProviderId::ClaudeCode, "login") => "claude login",
                (ProviderId::ClaudeCode, _) => "irm https://claude.ai/install.ps1 | iex",
                (ProviderId::Codex, "login") => "codex login",
                (ProviderId::Codex, _) => "npm install -g @openai/codex",
            };
            let title = format!("Gravity Remote · {} ({})", pid.display_name(), mode);
            let ps_script = format!(
                "$Host.UI.RawUI.WindowTitle = '{}'; Write-Host '=== {} ===' -ForegroundColor Cyan; Write-Host 'Command: {}' -ForegroundColor Yellow; {}; Write-Host ''; Write-Host 'Xong! Hay quay lai Gravity Remote Setup va bam Xac minh & Dong bo.' -ForegroundColor Green",
                title, title, cmd_str, cmd_str
            );
            let _ = std::process::Command::new("cmd.exe")
                .args(["/C", "start", "powershell.exe", "-NoExit", "-ExecutionPolicy", "Bypass", "-Command", &ps_script])
                .spawn();
            push_action_status(
                proxy,
                "guided_cli_terminal",
                "done",
                &match lang {
                    Lang::Vi => format!("Đã mở cửa sổ Terminal hướng dẫn cho {}. Sau khi xong hãy bấm 'Xác minh & Đồng bộ'.", pid.display_name()),
                    Lang::En => format!("Opened guided terminal for {}. Click 'Verify & Sync' once complete.", pid.display_name()),
                },
            );
        }
        _ => {}
    }
}
