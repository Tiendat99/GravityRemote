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
use gravity_remote_core::network;
use gravity_remote_core::startup;
use gravity_remote_core::updater::{self, UpdateCheckResult};
use gravity_remote_core::win::{build_hidden_command, run_hidden_powershell};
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
        .with_title(format!("Gravity Remote Setup v{}", APP_VERSION))
        .with_inner_size(LogicalSize::new(1020.0, 680.0))
        .with_min_inner_size(LogicalSize::new(820.0, 560.0))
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

fn push_full_state(
    proxy: &EventLoopProxy<UiEvent>,
    cfg: &BridgeConfig,
    session_state: &Arc<GuiSessionState>,
) {
    let pre = diagnostics::run_preflight_checks(cfg);
    let primary_url = pre
        .lan_urls
        .first()
        .or_else(|| pre.tailscale_urls.first())
        .cloned()
        .unwrap_or_else(|| format!("http://127.0.0.1:{}", cfg.port));
    let ts_url = pre.tailscale_urls.first().map(String::as_str);
    let qr_svg = network::generate_pairing_qr_svg_with_ts(&primary_url, &cfg.pairing_pin, ts_url).ok();
    let qr_ts_svg = ts_url.and_then(|u| network::generate_pairing_qr_svg(u, &cfg.pairing_pin).ok());
    let tests = session_state.tests.lock().unwrap().clone();
    let auto_upgrade_notice = session_state.auto_upgrade_notice.lock().unwrap().clone();
    let projects = discover_projects_with_config(cfg);

    push_event(
        proxy,
        json!({
            "type": "state",
            "app_version": APP_VERSION,
            "releases_page_url": GITHUB_RELEASES_PAGE_URL,
            "open_updates": session_state.launch_opts.open_updates,
            "auto_upgrade_notice": auto_upgrade_notice,
            "config": cfg,
            "projects": projects,
            "checks": pre.checks,
            "tests": tests,
            "qr_svg": qr_svg,
            "qr_ts_svg": qr_ts_svg,
            "lan_urls": pre.lan_urls,
            "tailscale_urls": pre.tailscale_urls,
            "agent_running": pre.agent_running,
            "install_dir": pre.install_dir,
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
                if let Some(ref prev) = session_state.launch_opts.upgraded_from {
                    updater::cleanup_old_updates(None);
                    let note = if prev.is_empty() || prev == "unknown" {
                        format!(
                            "Đã tự động cập nhật toàn bộ Listener, dịch vụ và Setup lên v{}!",
                            APP_VERSION
                        )
                    } else {
                        format!(
                            "Đã tự động cập nhật toàn bộ Listener, dịch vụ và Setup từ v{} lên v{}!",
                            prev, APP_VERSION
                        )
                    };
                    *session_state.auto_upgrade_notice.lock().unwrap() = Some(note.clone());
                    push_log(proxy, &note);
                } else if let Some(prev_ver) = installer::should_auto_upgrade_on_launch() {
                    push_log(
                        proxy,
                        &format!(
                            "--- Phát hiện bản Gravity Remote cũ (v{}). Đang tự động nâng cấp toàn bộ Listener & Dịch vụ lên v{} ---",
                            prev_ver, APP_VERSION
                        ),
                    );
                    match installer::perform_auto_upgrade(None, |line| push_log(proxy, line)) {
                        Ok(_) => {
                            let note = format!(
                                "Phát hiện bản cài đặt cũ v{} — đã tự động cập nhật toàn bộ Listener, Task Scheduler và dịch vụ đang chạy lên v{}!",
                                prev_ver, APP_VERSION
                            );
                            *session_state.auto_upgrade_notice.lock().unwrap() = Some(note);
                            push_log(proxy, "=== Tự động nâng cấp hoàn tất! ===");
                        }
                        Err(e) => {
                            push_log(proxy, &format!("[LỖI TỰ ĐỘNG NÂNG CẤP] {}", e));
                        }
                    }
                }
            }

            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state);
        }
        "run_checks" => {
            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state);
        }
        "install_all" => {
            let cfg = merge_config_from_ipc(&val);
            push_log(proxy, "--- Bắt đầu cài đặt Gravity Remote ---");
            match installer::perform_install(cfg.clone(), |line| push_log(proxy, line)) {
                Ok(()) => push_log(proxy, "=== Cài đặt thành công! ==="),
                Err(e) => push_log(proxy, &format!("[LỖI] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "install_agy" => {
            push_log(proxy, "Đang cài / cập nhật Antigravity CLI (`agy`)...");
            match agy::install_agy_cli() {
                Ok(path) => push_log(proxy, &format!("Đã cài `agy` thành công tại: {}", path)),
                Err(e) => push_log(proxy, &format!("[LỖI] {}", e)),
            }
            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state);
        }
        "agy_login" => {
            if let Some(exe) = agy::discover_agy_executable() {
                push_log(proxy, "Đang mở xác thực Google (`agy acp --login`)...");
                match agy::run_agy_login(&exe) {
                    Ok(()) => push_log(proxy, "Đăng nhập Google hoàn tất."),
                    Err(e) => push_log(proxy, &format!("[Cảnh báo] {}", e)),
                }
            } else {
                push_log(proxy, "[LỖI] Chưa cài `agy` CLI.");
            }
            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state);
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
            push_full_state(proxy, &cfg, session_state);
        }
        "export_report" => {
            let cfg = load_or_default_config();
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
            if let Ok(json_text) = serde_json::to_string_pretty(&report) {
                match fs::write(&out_path, json_text) {
                    Ok(()) => push_log(proxy, &format!("Đã xuất báo cáo tại {}", out_path.display())),
                    Err(e) => push_log(proxy, &format!("[LỖI] Không xuất được report: {}", e)),
                }
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "restart_agent" => {
            match startup::start_agent_detached(None) {
                Ok(()) => push_log(proxy, "Đã khởi động lại GravityRemoteAgent ngầm."),
                Err(e) => push_log(proxy, &format!("[LỖI] {}", e)),
            }
            let cfg = load_or_default_config();
            push_full_state(proxy, &cfg, session_state);
        }
        "minimize_to_tray" => {
            if !startup::is_agent_process_running() {
                if let Err(e) = startup::start_agent_detached(None) {
                    push_log(proxy, &format!("[LỖI] Không bật được Agent trước khi thu nhỏ: {}", e));
                    return;
                }
            }
            let _ = proxy.send_event(UiEvent::CloseToTray);
        }
        "check_update" => {
            push_event(
                proxy,
                json!({
                    "type": "update_status",
                    "status": "checking",
                    "message": "Đang kiểm tra bản phát hành mới từ GitHub..."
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
            let info_opt = session_state.latest_update.lock().unwrap().clone();
            let Some(info) = info_opt else {
                push_event(
                    proxy,
                    json!({
                        "type": "update_status",
                        "status": "error",
                        "error": "Vui lòng bấm 'Kiểm tra cập nhật' trước."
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
                    "message": format!("Đang tải Gravity Remote v{} và xác thực SHA-256...", info.latest_version)
                }),
            );
            match updater::download_pc_update_installer(&info, false, 100 * 1024) {
                Ok(new_exe) => {
                    push_event(
                        proxy,
                        json!({
                            "type": "update_status",
                            "status": "installing",
                            "message": "Đang khởi chạy trình cập nhật tự động (cập nhật toàn bộ Listener & Dịch vụ)..."
                        }),
                    );
                    let pid_str = std::process::id().to_string();
                    match build_hidden_command(
                        &new_exe.to_string_lossy(),
                        &["--auto-update", "--wait-pid", &pid_str, "--reopen-gui"],
                        new_exe.parent(),
                    )
                    .spawn()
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
                                    "error": format!("Không chạy được file cập nhật mới: {}", e)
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
            let _ = build_hidden_command("cmd.exe", &["/C", "start", "", url], None).spawn();
        }
        "uninstall" => {
            let cfg = load_or_default_config();
            push_log(proxy, "--- Bắt đầu gỡ cài đặt ---");
            match installer::perform_uninstall(cfg.port, |line| push_log(proxy, line)) {
                Ok(()) => push_log(proxy, "=== Gỡ cài đặt hoàn tất ==="),
                Err(e) => push_log(proxy, &format!("[LỖI] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "browse_folder" => {
            let ps = "Add-Type -AssemblyName System.Windows.Forms; \
                      $d = New-Object System.Windows.Forms.FolderBrowserDialog; \
                      $d.Description = 'Chọn thư mục Project cho Antigravity'; \
                      if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { Write-Output $d.SelectedPath }";
            if let Ok(res) = run_hidden_powershell(ps, Duration::from_secs(120)) {
                let picked = res.stdout.trim();
                if !picked.is_empty() {
                    push_event(proxy, json!({ "type": "folder_picked", "path": picked }));
                }
            }
        }
        "add_project" => {
            let mut cfg = load_or_default_config();
            let path = val.get("path").and_then(|v| v.as_str()).unwrap_or("");
            let name = val.get("name").and_then(|v| v.as_str());
            let source = val.get("source").and_then(|v| v.as_str()).unwrap_or("custom");
            let create_if_missing = val.get("create_if_missing").and_then(|v| v.as_bool()).unwrap_or(false);
            match add_or_update_managed_project(&mut cfg, path, name, source, None, None, None, create_if_missing) {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    push_log(proxy, &format!("Đã thêm project '{}' ({})", proj.name, proj.path));
                }
                Err(e) => push_log(proxy, &format!("[LỖI thêm project] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "edit_project" => {
            let mut cfg = load_or_default_config();
            let id = val.get("id").and_then(|v| v.as_str()).unwrap_or("");
            let name = val.get("name").and_then(|v| v.as_str());
            let path = val.get("path").and_then(|v| v.as_str());
            let pinned = val.get("pinned").and_then(|v| v.as_bool());
            match edit_managed_project(&mut cfg, id, name, path, None, None, pinned) {
                Ok(proj) => {
                    let _ = save_config(&cfg);
                    push_log(proxy, &format!("Đã cập nhật project '{}'", proj.name));
                }
                Err(e) => push_log(proxy, &format!("[LỖI sửa project] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "remove_project" => {
            let mut cfg = load_or_default_config();
            let id = val.get("id").and_then(|v| v.as_str()).unwrap_or("");
            match remove_managed_project(&mut cfg, id) {
                Ok(_) => {
                    let _ = save_config(&cfg);
                    push_log(proxy, "Đã gỡ project khỏi danh sách quản lý.");
                }
                Err(e) => push_log(proxy, &format!("[LỖI xóa project] {}", e)),
            }
            push_full_state(proxy, &cfg, session_state);
        }
        "discover_desktop_projects" => {
            let cfg = load_or_default_config();
            let exe = agy::discover_agy_executable().unwrap_or_else(|| cfg.agy_executable.clone());
            let existing = discover_projects_with_config(&cfg);
            let rt = tokio::runtime::Builder::new_current_thread().enable_all().build().expect("tokio");
            let convs = rt.block_on(acp::list_all_acp_conversations(&exe)).unwrap_or_default();
            let mut by_path: std::collections::HashMap<String, Value> = std::collections::HashMap::new();
            for c in convs {
                if c.app_data_dir != "antigravity" || c.cwd.trim().is_empty() {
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
            push_event(proxy, json!({ "type": "desktop_projects", "projects": list }));
        }
        _ => {}
    }
}
