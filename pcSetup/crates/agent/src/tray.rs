use std::net::SocketAddr;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};

use tao::event::Event;
use tao::event_loop::{ControlFlow, EventLoopBuilder};
use tray_icon::menu::{Menu, MenuEvent, MenuItem, PredefinedMenuItem};
use tray_icon::{Icon, TrayIconBuilder};

use gravity_remote_core::config::{
    app_data_dir, load_or_default_config, portable_exe_path, portable_root_dir, save_config,
    write_host_status_atomic, BridgeConfig, HostStatusSnapshot,
};
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::network;
use gravity_remote_core::startup;
use gravity_remote_core::win::{
    set_current_process_priority, spawn_hidden_detached, SingleInstanceGuard,
};

use crate::server::{run_server, AppState};

const TRAY_ICON_RGBA: &[u8] = include_bytes!("../../../assets/tray_icon_32x32.rgba");

#[derive(Clone, Copy)]
enum TrayCmd {
    OpenDashboard,
    OpenLastSessionTerminal,
    ToggleFocusMode,
    ToggleGamingMode,
    TogglePauseRemote,
    RevokeAllDevices,
    CheckUpdates,
    OpenConfigDir,
    RestartServer,
    Quit,
}

pub fn run_agent_with_tray(initial_cfg: BridgeConfig) -> Result<(), String> {
    let _single_instance = match SingleInstanceGuard::acquire("Local\\GravityRemoteAgent_SingleInstance") {
        Some(g) => g,
        None => {
            // Another GravityRemoteAgent.exe instance is already running. Exit silently.
            return Ok(());
        }
    };

    set_current_process_priority(initial_cfg.gaming_mode_manual);
    let _ = startup::sync_startup_task_if_moved();

    let event_loop = EventLoopBuilder::<TrayCmd>::with_user_event().build();
    let proxy = event_loop.create_proxy();
    let lang = Lang::from_code(&initial_cfg.language);

    let icon = Icon::from_rgba(TRAY_ICON_RGBA.to_vec(), 32, 32)
        .map_err(|e| format!("Failed creating tray icon: {}", e))?;

    let menu = Menu::new();
    let status_item = MenuItem::new(
        format!(
            "Gravity Remote v{} · Port {}/TCP · QR v2",
            gravity_remote_core::APP_VERSION,
            initial_cfg.port
        ),
        false,
        None,
    );
    let gaming_label = move |enabled: bool| -> String {
        if enabled {
            lang.tr(
                "✓ Chế độ Chơi game (Đang bật — Tiết kiệm CPU/GPU)",
                "✓ Gaming Mode (ON — Low CPU/GPU)",
            )
            .to_string()
        } else {
            lang.tr(
                "Chế độ Chơi game (Tự động khi toàn màn hình)",
                "Gaming Mode (Auto on fullscreen)",
            )
            .to_string()
        }
    };
    let focus_label = move |enabled: bool| -> String {
        if enabled {
            lang.tr(
                "✓ Chế độ Tập trung (Focus Mode — Đang bật, không ngủ)",
                "✓ Focus Mode (ON — Awake, AI-dedicated)",
            )
            .to_string()
        } else {
            lang.tr(
                "Chế độ Tập trung (Focus Mode — Giữ PC thức, chống ngủ S0ix)",
                "Focus Mode (Keep PC awake, anti-S0ix)",
            )
            .to_string()
        }
    };
    let focus_item = MenuItem::new(focus_label(false), true, None);
    let gaming_item = MenuItem::new(gaming_label(initial_cfg.gaming_mode_manual), true, None);
    let pause_remote_label = move |paused: bool| -> String {
        if paused {
            lang.tr(
                "⏸ Truy cập từ xa ĐANG TẠM DỪNG (Bấm để bật lại)",
                "⏸ Remote Access PAUSED (Click to resume)",
            )
            .to_string()
        } else {
            lang.tr(
                "Tạm dừng truy cập từ xa (Kill-Switch)",
                "Pause Remote Access (Kill-Switch)",
            )
            .to_string()
        }
    };
    let pause_remote_item =
        MenuItem::new(pause_remote_label(initial_cfg.remote.remote_paused), true, None);
    let revoke_all_item = MenuItem::new(
        lang.tr(
            "Thu hồi tất cả thiết bị đã ghép đôi (Revoke All)",
            "Revoke All Paired Devices",
        ),
        true,
        None,
    );
    let open_dash = MenuItem::new(
        lang.tr("Mở bảng điều khiển & mã QR", "Open Setup & QR Dashboard"),
        true,
        None,
    );
    let open_terminal = MenuItem::new(
        lang.tr(
            "Mở Terminal tại Project gần nhất (Desktop Handoff)",
            "Open Terminal at Recent Session (Desktop Handoff)",
        ),
        true,
        None,
    );
    let check_updates = MenuItem::new(
        lang.tr("Kiểm tra cập nhật...", "Check for updates..."),
        true,
        None,
    );
    let open_cfg = MenuItem::new(
        lang.tr("Mở thư mục cấu hình", "Open configuration folder"),
        true,
        None,
    );
    let restart_srv = MenuItem::new(
        lang.tr("Khởi động lại dịch vụ nền", "Restart background agent"),
        true,
        None,
    );
    let quit_item = MenuItem::new(
        lang.tr("Thoát Gravity Remote", "Quit Gravity Remote Agent"),
        true,
        None,
    );

    let focus_id = focus_item.id().clone();
    let gaming_id = gaming_item.id().clone();
    let pause_remote_id = pause_remote_item.id().clone();
    let revoke_all_id = revoke_all_item.id().clone();
    let open_dash_id = open_dash.id().clone();
    let open_terminal_id = open_terminal.id().clone();
    let check_updates_id = check_updates.id().clone();
    let open_cfg_id = open_cfg.id().clone();
    let restart_id = restart_srv.id().clone();
    let quit_id = quit_item.id().clone();

    let _ = menu.append(&status_item);
    let _ = menu.append(&PredefinedMenuItem::separator());
    let _ = menu.append(&focus_item);
    let _ = menu.append(&gaming_item);
    let _ = menu.append(&PredefinedMenuItem::separator());
    let _ = menu.append(&pause_remote_item);
    let _ = menu.append(&revoke_all_item);
    let _ = menu.append(&PredefinedMenuItem::separator());
    let _ = menu.append(&open_dash);
    let _ = menu.append(&open_terminal);
    let _ = menu.append(&check_updates);
    let _ = menu.append(&open_cfg);
    let _ = menu.append(&restart_srv);
    let _ = menu.append(&PredefinedMenuItem::separator());
    let _ = menu.append(&quit_item);

    let _tray_icon = TrayIconBuilder::new()
        .with_menu(Box::new(menu))
        .with_tooltip(format!(
            "Gravity Remote v{} (Port {})",
            gravity_remote_core::APP_VERSION,
            initial_cfg.port
        ))
        .with_icon(icon)
        .build()
        .map_err(|e| format!("Failed building tray icon: {}", e))?;

    MenuEvent::set_event_handler(Some(Arc::new(move |event: MenuEvent| {
        if event.id == open_dash_id {
            let _ = proxy.send_event(TrayCmd::OpenDashboard);
        } else if event.id == open_terminal_id {
            let _ = proxy.send_event(TrayCmd::OpenLastSessionTerminal);
        } else if event.id == focus_id {
            let _ = proxy.send_event(TrayCmd::ToggleFocusMode);
        } else if event.id == gaming_id {
            let _ = proxy.send_event(TrayCmd::ToggleGamingMode);
        } else if event.id == pause_remote_id {
            let _ = proxy.send_event(TrayCmd::TogglePauseRemote);
        } else if event.id == revoke_all_id {
            let _ = proxy.send_event(TrayCmd::RevokeAllDevices);
        } else if event.id == check_updates_id {
            let _ = proxy.send_event(TrayCmd::CheckUpdates);
        } else if event.id == open_cfg_id {
            let _ = proxy.send_event(TrayCmd::OpenConfigDir);
        } else if event.id == restart_id {
            let _ = proxy.send_event(TrayCmd::RestartServer);
        } else if event.id == quit_id {
            let _ = proxy.send_event(TrayCmd::Quit);
        }
    })));

    let server_handle: Arc<Mutex<Option<tokio::sync::oneshot::Sender<()>>>> =
        Arc::new(Mutex::new(None));
    let active_state: Arc<Mutex<Option<AppState>>> = Arc::new(Mutex::new(None));
    spawn_server_thread(
        initial_cfg,
        Arc::clone(&server_handle),
        Arc::clone(&active_state),
    );

    event_loop.run(move |event, _, control_flow| {
        *control_flow = ControlFlow::Wait;
        if let Event::UserEvent(cmd) = event {
            match cmd {
                TrayCmd::ToggleFocusMode => {
                    if let Some(st) = active_state.lock().unwrap().as_ref() {
                        let next = !st.sessions.is_focus_mode();
                        st.sessions.set_focus_mode(next, false);
                        focus_item.set_text(focus_label(next));
                        if next {
                            gaming_item.set_text(gaming_label(false));
                        }
                    }
                }
                TrayCmd::ToggleGamingMode => {
                    let mut cfg = load_or_default_config();
                    let next = !cfg.gaming_mode_manual;
                    cfg.gaming_mode_manual = next;
                    let _ = save_config(&cfg);
                    set_current_process_priority(next);
                    gaming_item.set_text(gaming_label(next));
                    if next {
                        focus_item.set_text(focus_label(false));
                    }
                    if let Some(st) = active_state.lock().unwrap().as_ref() {
                        st.sessions.set_gaming_mode_manual(next);
                        if let Ok(mut g) = st.config.write() {
                            g.gaming_mode_manual = next;
                        }
                        st.mark_config_saved();
                    }
                }
                TrayCmd::TogglePauseRemote => {
                    let mut cfg = load_or_default_config();
                    let next = !cfg.remote.remote_paused;
                    cfg.remote.remote_paused = next;
                    let _ = save_config(&cfg);
                    pause_remote_item.set_text(pause_remote_label(next));
                    if let Some(st) = active_state.lock().unwrap().as_ref() {
                        st.remote_paused.store(next, Ordering::SeqCst);
                        if next {
                            st.close_all_remote_tunnels(b"remote_paused");
                        }
                        if let Ok(mut g) = st.config.write() {
                            g.remote.remote_paused = next;
                        }
                        st.mark_config_saved();
                        st.audit.record(
                            "remote_paused_toggled",
                            Some("tray"),
                            serde_json::json!({ "paused": next }),
                        );
                    }
                }
                TrayCmd::RevokeAllDevices => {
                    if let Some(st) = active_state.lock().unwrap().as_ref() {
                        let n = st.auth.revoke_all_devices();
                        st.push.clear_all();
                        st.close_all_remote_tunnels(b"revoked_all");
                        st.audit.record(
                            "revoke_all",
                            Some("tray"),
                            serde_json::json!({ "revoked_count": n }),
                        );
                        let cfg_now = load_or_default_config();
                        status_item.set_text(format!(
                            "Gravity Remote v{} · Port {} · Revoked {} device(s)",
                            gravity_remote_core::APP_VERSION,
                            cfg_now.port,
                            n
                        ));
                    }
                }
                TrayCmd::OpenLastSessionTerminal => {
                    let target_cwd = active_state
                        .lock()
                        .unwrap()
                        .as_ref()
                        .and_then(|st| {
                            let (tot, agy, cld, cdx) = st.sessions.active_provider_breakdown();
                            let cfg_now = load_or_default_config();
                            status_item.set_text(format!(
                                "Gravity Remote v{} · Port {} · Active: {} (AGY:{}, CLD:{}, CDX:{})",
                                gravity_remote_core::APP_VERSION,
                                cfg_now.port,
                                tot,
                                agy,
                                cld,
                                cdx
                            ));
                            st.sessions.most_recent_session_cwd()
                        })
                        .or_else(|| {
                            let cfg = load_or_default_config();
                            cfg.managed_projects
                                .first()
                                .map(|p| p.path.clone())
                                .or_else(|| cfg.allowed_roots.first().cloned())
                        });
                    if let Some(dir) = target_cwd {
                        let _ = std::process::Command::new("cmd.exe")
                            .args(["/C", "start", "powershell.exe", "-NoExit", "-Command", &format!("Set-Location -LiteralPath '{}'", dir.replace('\'', "''"))])
                            .spawn();
                    }
                }
                TrayCmd::OpenDashboard => {
                    let setup_exe = portable_exe_path();
                    if setup_exe.is_file() {
                        let _ = spawn_hidden_detached(&setup_exe.to_string_lossy(), &[], None);
                    } else {
                        let cfg = load_or_default_config();
                        let url = format!("http://127.0.0.1:{}", cfg.port);
                        let _ = spawn_hidden_detached("cmd.exe", &["/C", "start", "", &url], None);
                    }
                }
                TrayCmd::CheckUpdates => {
                    let setup_exe = portable_exe_path();
                    if setup_exe.is_file() {
                        let _ = spawn_hidden_detached(
                            &setup_exe.to_string_lossy(),
                            &["--open-updates"],
                            None,
                        );
                    } else if let Ok(cur) = std::env::current_exe() {
                        let _ = spawn_hidden_detached(
                            &cur.to_string_lossy(),
                            &["--open-updates"],
                            None,
                        );
                    }
                }
                TrayCmd::OpenConfigDir => {
                    let dir = app_data_dir();
                    let _ = std::fs::create_dir_all(&dir);
                    let _ = spawn_hidden_detached("explorer.exe", &[&dir.to_string_lossy()], None);
                }
                TrayCmd::RestartServer => {
                    if let Some(tx) = server_handle.lock().unwrap().take() {
                        let _ = tx.send(());
                    }
                    let cfg = load_or_default_config();
                    status_item.set_text(format!(
                        "Gravity Remote v{} · Port {}/TCP · QR v2",
                        gravity_remote_core::APP_VERSION,
                        cfg.port
                    ));
                    spawn_server_thread(cfg, Arc::clone(&server_handle), Arc::clone(&active_state));
                }
                TrayCmd::Quit => {
                    if let Some(st) = active_state.lock().unwrap().as_ref() {
                        write_portable_host_status(st, true);
                    }
                    if let Some(tx) = server_handle.lock().unwrap().take() {
                        let _ = tx.send(());
                    }
                    *control_flow = ControlFlow::Exit;
                }
            }
        }
    });
}

fn spawn_server_thread(
    cfg: BridgeConfig,
    handle_slot: Arc<Mutex<Option<tokio::sync::oneshot::Sender<()>>>>,
    state_slot: Arc<Mutex<Option<AppState>>>,
) {
    let (tx, rx) = tokio::sync::oneshot::channel::<()>();
    *handle_slot.lock().unwrap() = Some(tx);

    std::thread::spawn(move || {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .expect("tokio runtime");

        rt.block_on(async move {
            // EC-71: When `allow_lan = false`, bind HTTP listener strictly to 127.0.0.1 loopback
            // so zero LAN ports are exposed; remote traffic flows exclusively via Embedded Iroh E2EE.
            let bind_addr: SocketAddr = if !cfg.remote.allow_lan {
                SocketAddr::from(([127, 0, 0, 1], cfg.port))
            } else {
                format!("{}:{}", cfg.host, cfg.port)
                    .parse()
                    .unwrap_or_else(|_| SocketAddr::from(([0, 0, 0, 0], cfg.port)))
            };
            let host_name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "gravity-pc".to_string());
            let _mdns = if cfg.remote.allow_lan {
                Some(crate::mdns::spawn_mdns_broadcaster(host_name, cfg.port))
            } else {
                None
            };
            let remote_enabled = cfg.remote.enabled;
            let state = AppState::new(cfg, true);
            let _watcher = crate::watcher::spawn_state_watcher(state.clone());
            let tunnel_handle = if remote_enabled {
                match crate::remote_tunnel::RemoteTunnelHandle::spawn(state.clone()).await {
                    Ok(h) => Some(h),
                    Err(e) => {
                        eprintln!("[GravityRemoteAgent] Embedded Iroh startup warning: {}", e);
                        None
                    }
                }
            } else {
                None
            };
            *state_slot.lock().unwrap() = Some(state.clone());
            write_portable_host_status(&state, false);

            let status_state = state.clone();
            let status_timer = tokio::spawn(async move {
                let mut interval = tokio::time::interval(std::time::Duration::from_secs(15));
                loop {
                    interval.tick().await;
                    write_portable_host_status(&status_state, false);
                }
            });

            tokio::select! {
                res = run_server(state, bind_addr) => {
                    if let Err(e) = res {
                        eprintln!("[GravityRemoteAgent] Server exited: {}", e);
                    }
                }
                _ = rx => {}
            }
            status_timer.abort();
            if let Some(h) = tunnel_handle {
                h.shutdown().await;
            }
        });
    });
}

fn write_portable_host_status(state: &AppState, stopped_cleanly: bool) {
    let cfg = state.config.read().unwrap().clone();
    let lan_ips = network::inspect_network(cfg.port)
        .map(|ns| ns.lan_urls(cfg.port))
        .unwrap_or_default();
    let providers_summary = state
        .providers
        .snapshot()
        .into_iter()
        .map(|p| format!("{}:{:?}", p.id.as_str(), p.auth_state))
        .collect();
    let update_status = state.host_update.lock().unwrap().status.clone();
    let now = chrono::Utc::now().to_rfc3339();
    let snap = HostStatusSnapshot {
        schema_version: 1,
        app_version: gravity_remote_core::APP_VERSION.to_string(),
        pid: std::process::id(),
        portable_dir: portable_root_dir().to_string_lossy().to_string(),
        lan_port: cfg.port,
        lan_ips,
        pc_node_id: state.auth.pc_node_id(),
        focus_mode: state.sessions.is_focus_mode(),
        black_overlay_active: state.sessions.is_black_overlay_active(),
        running_sessions_count: state.sessions.running_sessions_count(),
        providers_summary,
        last_update_status: update_status,
        started_at: state
            .sessions
            .focus_started_at()
            .unwrap_or_else(|| now.clone()),
        updated_at: now,
        stopped_cleanly,
    };
    let _ = write_host_status_atomic(&snap);
}
