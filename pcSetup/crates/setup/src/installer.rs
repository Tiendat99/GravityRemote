use std::env;
use std::fs;
use std::io::{Read, Write};
use std::net::TcpStream;
use std::path::{Path, PathBuf};
use std::time::Duration;

use serde::{Deserialize, Serialize};

use gravity_remote_core::agy;
use gravity_remote_core::config::{
    app_data_dir, check_portable_write_access, install_dir, installed_agent_exe,
    load_or_default_config, portable_root_dir, save_config, BridgeConfig,
};
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::network;
use gravity_remote_core::startup;
use gravity_remote_core::system_check;
use gravity_remote_core::updater;
use gravity_remote_core::win::{clean_windows_path, rename_retrying, run_hidden_powershell};
use gravity_remote_core::APP_VERSION;

#[derive(Debug, Clone)]
pub struct UpgradeOutcome {
    pub previous_version: Option<String>,
    pub new_version: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SetupStepEvent {
    pub step_id: String,
    pub title: String,
    pub status: String, // "pending" | "running" | "done" | "warn" | "error"
    pub detail: String,
}

pub fn paths_match(a: &Path, b: &Path) -> bool {
    let ca = clean_windows_path(a).to_string_lossy().to_ascii_lowercase();
    let cb = clean_windows_path(b).to_string_lossy().to_ascii_lowercase();
    ca == cb
}

pub fn is_upgrade_needed_for_versions(
    installed_version: Option<&str>,
    current_version: &str,
    running_from_installed_setup: bool,
) -> bool {
    if running_from_installed_setup {
        return false;
    }
    match installed_version {
        Some(prev) => updater::is_newer_version(current_version, prev),
        None => false,
    }
}

/// Returns `Some(previous_version)` if this Setup executable is newer than the currently
/// installed/running Gravity Remote instance and is not executing from the installed path itself.
pub fn should_auto_upgrade_on_launch() -> Option<String> {
    let current_exe = env::current_exe().ok()?;
    let installed_setup = startup::installed_setup_exe();
    let running_from_installed = paths_match(&current_exe, &installed_setup);
    let installed_ver = startup::read_installed_version();
    if is_upgrade_needed_for_versions(
        installed_ver.as_deref(),
        APP_VERSION,
        running_from_installed,
    ) {
        installed_ver
    } else {
        None
    }
}

fn copy_with_retry(src: &Path, dst: &Path) -> Result<(), String> {
    let mut last_err = String::new();
    for attempt in 0..25 {
        match fs::copy(src, dst) {
            Ok(_) => return Ok(()),
            Err(e) => {
                last_err = format!("{} (#{})", e, attempt + 1);
                std::thread::sleep(Duration::from_millis(200));
            }
        }
    }
    Err(format!(
        "Failed copying {} -> {}: {}",
        src.display(),
        dst.display(),
        last_err
    ))
}

fn verify_agent_listening(port: u16) -> bool {
    let addr = format!("127.0.0.1:{}", port);
    for _ in 0..15 {
        if let Ok(mut stream) = TcpStream::connect(&addr) {
            let _ = stream.set_read_timeout(Some(Duration::from_millis(800)));
            let req = format!(
                "GET /api/health HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n\r\n",
                addr
            );
            if stream.write_all(req.as_bytes()).is_ok() {
                let mut buf = [0u8; 512];
                if let Ok(n) = stream.read(&mut buf) {
                    let text = String::from_utf8_lossy(&buf[..n]);
                    if text.contains("200 OK") && text.contains("\"status\":\"ok\"") {
                        return true;
                    }
                }
            }
        }
        std::thread::sleep(Duration::from_millis(200));
    }
    false
}

/// Complete 1-click setup for a brand-new Windows machine:
/// 1) Check Windows + disk/write permissions
/// 2) Auto-install `agy` CLI if missing and add to User PATH
/// 3) Auto-install Git silently via winget if missing (non-blocking warning on failure)
/// 4) Install Gravity Remote binaries + save config + register logon task + Start Menu
/// 5) Configure Windows Firewall Private-only rule & Private network profile (single UAC)
/// 6) Start background agent & verify `/api/health`
pub fn perform_one_click_setup<F, S>(
    mut cfg: BridgeConfig,
    lang: Lang,
    mut log: F,
    mut on_step: S,
) -> Result<BridgeConfig, String>
where
    F: FnMut(&str),
    S: FnMut(SetupStepEvent),
{
    let emit = |on_step: &mut S, id: &str, title: &str, status: &str, detail: &str| {
        on_step(SetupStepEvent {
            step_id: id.to_string(),
            title: title.to_string(),
            status: status.to_string(),
            detail: detail.to_string(),
        });
    };

    let t_sys = lang.tr("Kiểm tra Windows & ổ đĩa", "Check Windows & Disk Space");
    let t_agy = lang.tr("Cài đặt Antigravity CLI (agy)", "Install Antigravity CLI (agy)");
    let t_git = lang.tr("Kiểm tra & cài đặt Git", "Check & Install Git");
    let t_agent = lang.tr("Cài đặt dịch vụ Gravity Remote", "Install Gravity Remote Agent");
    let t_net = lang.tr("Cấu hình mạng & Tường lửa", "Configure Network & Firewall");
    let t_verify = lang.tr("Khởi chạy & xác thực kết nối", "Start & Verify Connection");

    // Step 1: System check
    emit(&mut on_step, "system", t_sys, "running", "");
    if let Err(e) = system_check::check_windows_os() {
        emit(&mut on_step, "system", t_sys, "error", &e);
        return Err(e);
    }
    if let Err(e) = check_portable_write_access() {
        emit(&mut on_step, "system", t_sys, "error", &e);
        return Err(e);
    }
    let inst_dir = install_dir();
    let data_dir = app_data_dir();
    match system_check::check_disk_and_write_access(&inst_dir)
        .and_then(|_| system_check::check_disk_and_write_access(&data_dir))
    {
        Ok(mb) => {
            let msg = match lang {
                Lang::Vi => format!("Sẵn sàng (còn trống {} MB)", mb),
                Lang::En => format!("Ready ({} MB free)", mb),
            };
            log(&msg);
            emit(&mut on_step, "system", t_sys, "done", &msg);
        }
        Err(e) => {
            emit(&mut on_step, "system", t_sys, "error", &e);
            return Err(e);
        }
    }

    // Step 2: Install agy CLI if missing
    emit(
        &mut on_step,
        "agy",
        t_agy,
        "running",
        lang.tr("Đang kiểm tra / cài đặt agy CLI...", "Checking / installing agy CLI..."),
    );
    let agy_path = match agy::discover_agy_executable() {
        Some(existing) => {
            let _ = agy::ensure_agy_dir_in_user_path(&existing);
            existing
        }
        None => {
            log(lang.tr(
                "Chưa có agy CLI — đang tải và cài đặt tự động...",
                "agy CLI not found — downloading and installing automatically...",
            ));
            match agy::install_agy_cli() {
                Ok(installed) => installed,
                Err(e) => {
                    let has_other_cli = gravity_remote_core::providers::registry::discover_provider_executable(
                        gravity_remote_core::providers::ProviderId::ClaudeCode,
                        cfg.providers.claude_code.executable.as_deref(),
                    )
                    .is_some()
                        || gravity_remote_core::providers::registry::discover_provider_executable(
                            gravity_remote_core::providers::ProviderId::Codex,
                            cfg.providers.codex.executable.as_deref(),
                        )
                        .is_some();
                    if has_other_cli {
                        let warn_msg = match lang {
                            Lang::Vi => "Chưa cài được Antigravity CLI, nhưng đã có Claude/Codex — tiếp tục thiết lập.".to_string(),
                            Lang::En => "Could not install Antigravity CLI, continuing with existing Claude/Codex CLI.".to_string(),
                        };
                        log(&format!("{} ({})", warn_msg, e));
                        emit(&mut on_step, "agy", t_agy, "done", &warn_msg);
                        "agy".to_string()
                    } else {
                        let msg = match lang {
                            Lang::Vi => format!("Cài đặt CLI thất bại: {}", e),
                            Lang::En => format!("Failed installing CLI: {}", e),
                        };
                        log(&msg);
                        emit(&mut on_step, "agy", t_agy, "error", &msg);
                        return Err(msg);
                    }
                }
            }
        }
    };
    cfg.agy_executable = agy_path.clone();
    let agy_ver = agy::agy_version(&agy_path).unwrap_or_else(|_| "installed".to_string());
    let agy_ok_msg = format!("v{}", agy_ver);
    log(&format!("CLI ready: {} ({})", agy_ok_msg, agy_path));
    emit(&mut on_step, "agy", t_agy, "done", &agy_ok_msg);

    // Step 3: Check / install Git (optional non-blocking)
    emit(
        &mut on_step,
        "git",
        t_git,
        "running",
        lang.tr("Đang kiểm tra Git...", "Checking Git..."),
    );
    if let Some(git_path) = agy::discover_git_executable() {
        log(&format!("Git: {}", git_path));
        emit(&mut on_step, "git", t_git, "done", &git_path);
    } else {
        log(lang.tr(
            "Chưa có Git — đang thử cài đặt tự động qua winget...",
            "Git not found — attempting silent install via winget...",
        ));
        match agy::install_git_via_winget() {
            Ok(git_path) => {
                log(&format!("Git installed: {}", git_path));
                emit(&mut on_step, "git", t_git, "done", &git_path);
            }
            Err(e) => {
                let warn_msg = match lang {
                    Lang::Vi => format!("Chưa cài được Git tự động ({}). Tính năng trò chuyện vẫn hoạt động bình thường.", e),
                    Lang::En => format!("Could not auto-install Git ({}). Chat still works normally.", e),
                };
                log(&warn_msg);
                emit(&mut on_step, "git", t_git, "warn", &warn_msg);
            }
        }
    }

    // Step 4: Install Gravity Remote Agent + Config + Autostart
    emit(&mut on_step, "agent", t_agent, "running", "");
    if let Err(e) = install_binaries_and_task(&cfg, false, None, lang, &mut log) {
        emit(&mut on_step, "agent", t_agent, "error", &e);
        return Err(e);
    }
    emit(
        &mut on_step,
        "agent",
        t_agent,
        "done",
        &format!("v{} · {}", APP_VERSION, inst_dir.display()),
    );

    // Step 5: Firewall & Network Profile
    emit(&mut on_step, "network", t_net, "running", "");
    match configure_network_and_power(&cfg, lang, &mut log) {
        Ok(detail) => emit(&mut on_step, "network", t_net, "done", &detail),
        Err(warn_msg) => emit(&mut on_step, "network", t_net, "warn", &warn_msg),
    }

    // Step 6: Start Agent & Health Check
    emit(&mut on_step, "verify", t_verify, "running", "");
    let agent_dst = installed_agent_exe();
    if let Err(e) = startup::start_agent_detached(Some(&agent_dst)) {
        emit(&mut on_step, "verify", t_verify, "error", &e);
        return Err(e);
    }
    if verify_agent_listening(cfg.port) {
        let msg = match lang {
            Lang::Vi => format!("Đang chạy nền tại cổng {}/TCP", cfg.port),
            Lang::En => format!("Running on port {}/TCP", cfg.port),
        };
        log(&msg);
        emit(&mut on_step, "verify", t_verify, "done", &msg);
    } else {
        let msg = match lang {
            Lang::Vi => format!("Đã khởi chạy trên cổng {}/TCP", cfg.port),
            Lang::En => format!("Started on port {}/TCP", cfg.port),
        };
        log(&msg);
        emit(&mut on_step, "verify", t_verify, "warn", &msg);
    }

    Ok(cfg)
}

pub fn perform_install<F>(cfg: BridgeConfig, log: F) -> Result<(), String>
where
    F: FnMut(&str),
{
    let lang = Lang::from_code(&cfg.language);
    install_or_upgrade_internal(cfg, false, None, lang, log)
}

pub fn perform_auto_upgrade<F>(wait_pid: Option<u32>, mut log: F) -> Result<UpgradeOutcome, String>
where
    F: FnMut(&str),
{
    let previous_version = startup::read_installed_version();
    let cfg = load_or_default_config();
    let lang = Lang::from_code(&cfg.language);
    let prev_label = previous_version
        .clone()
        .unwrap_or_else(|| lang.tr("chưa xác định", "unknown").to_string());
    let intro = match lang {
        Lang::Vi => format!(
            "Tự động cập nhật Gravity Remote từ v{} lên v{}...",
            prev_label, APP_VERSION
        ),
        Lang::En => format!(
            "Auto-updating Gravity Remote from v{} to v{}...",
            prev_label, APP_VERSION
        ),
    };
    log(&intro);

    install_or_upgrade_internal(cfg, true, wait_pid, lang, |line| {
        log(line);
    })?;

    Ok(UpgradeOutcome {
        previous_version,
        new_version: APP_VERSION.to_string(),
    })
}

pub fn perform_portable_zip_update<F>(
    target_dir: &Path,
    wait_pid: Option<u32>,
    mut log: F,
) -> Result<UpgradeOutcome, String>
where
    F: FnMut(&str),
{
    let previous_version = startup::read_installed_version();
    let cfg = load_or_default_config();
    let lang = Lang::from_code(&cfg.language);
    if let Some(pid) = wait_pid {
        log(&match lang {
            Lang::Vi => format!("Đang chờ tiến trình cũ (PID {}) thoát...", pid),
            Lang::En => format!("Waiting for previous process (PID {}) to exit...", pid),
        });
        startup::wait_for_pid_exit(pid, Duration::from_secs(12));
    }
    let _ = startup::stop_all_running_services_and_listeners(Some(cfg.port), true);

    let current_exe = env::current_exe().map_err(|e| format!("Failed locating staged exe: {}", e))?;
    let target_exe = {
        let primary = target_dir.join("GravityRemote.exe");
        if primary.is_file() || target_dir.join("data").is_dir() {
            primary
        } else {
            target_dir.join("Gravity Remote Setup.exe")
        }
    };
    let backup_exe = target_exe.with_extension("exe.bak");
    let _ = fs::remove_file(&backup_exe);

    let had_existing = target_exe.is_file();
    if had_existing {
        rename_retrying(&target_exe, &backup_exe)?;
    }

    if let Err(err) = copy_with_retry(&current_exe, &target_exe) {
        if had_existing && backup_exe.is_file() {
            let _ = rename_retrying(&backup_exe, &target_exe);
        }
        return Err(err);
    }

    if backup_exe.is_file() {
        let _ = fs::remove_file(&backup_exe);
    }

    if cfg.auto_start {
        let _ = startup::register_startup_task(&target_exe);
    }

    log(&match lang {
        Lang::Vi => format!(
            "Đã cập nhật Portable v{} thành công tại {} (giữ nguyên 100% thư mục data/).",
            APP_VERSION,
            target_dir.display()
        ),
        Lang::En => format!(
            "Updated Portable v{} at {} (100% of data/ preserved).",
            APP_VERSION,
            target_dir.display()
        ),
    });

    Ok(UpgradeOutcome {
        previous_version,
        new_version: APP_VERSION.to_string(),
    })
}

fn install_binaries_and_task<F>(
    cfg: &BridgeConfig,
    include_installed_setup_stop: bool,
    wait_pid: Option<u32>,
    lang: Lang,
    log: &mut F,
) -> Result<(), String>
where
    F: FnMut(&str),
{
    if cfg.port == 0 {
        return Err(lang
            .tr("Cổng kết nối phải nằm trong khoảng 1..=65535.", "Port must be in 1..=65535.")
            .to_string());
    }
    check_portable_write_access()?;

    if let Some(pid) = wait_pid {
        log(&match lang {
            Lang::Vi => format!("Đang chờ tiến trình cũ (PID {}) thoát...", pid),
            Lang::En => format!("Waiting for previous Setup process (PID {}) to exit...", pid),
        });
        startup::wait_for_pid_exit(pid, Duration::from_secs(10));
    }

    let cfg_path = save_config(cfg)?;
    log(&match lang {
        Lang::Vi => format!("Đã lưu cấu hình Portable tại {}", cfg_path.display()),
        Lang::En => format!("Saved Portable configuration at {}", cfg_path.display()),
    });

    let dir = portable_root_dir();
    let current_exe = env::current_exe().map_err(|e| format!("Failed locating current exe: {}", e))?;
    let agent_dst = installed_agent_exe();
    let setup_dst = startup::installed_setup_exe();

    let stopped = startup::stop_all_running_services_and_listeners(
        Some(cfg.port),
        include_installed_setup_stop && !paths_match(&current_exe, &setup_dst),
    )?;
    for item in stopped {
        log(&item);
    }

    // In Portable ZIP mode we keep only the single executable inside `dir` without copying into LocalAppData.
    if paths_match(&current_exe, &agent_dst) {
        log(&match lang {
            Lang::Vi => format!("Đang chạy chế độ Portable v{} tại {}", APP_VERSION, dir.display()),
            Lang::En => format!("Running Portable mode v{} at {}", APP_VERSION, dir.display()),
        });
    } else if !paths_match(&current_exe, &setup_dst) {
        copy_with_retry(&current_exe, &setup_dst)?;
    }

    if cfg.auto_start {
        startup::register_startup_task(&current_exe)?;
        log(&match lang {
            Lang::Vi => format!("Đã bật tự khởi động cùng Windows ('{}').", startup::TASK_NAME),
            Lang::En => format!("Enabled Windows logon autostart ('{}').", startup::TASK_NAME),
        });
    } else {
        let _ = startup::unregister_startup_task();
        log(lang.tr("Đã tắt tự khởi động theo cấu hình.", "Autostart disabled per config."));
    }

    Ok(())
}

fn configure_network_and_power<F>(
    cfg: &BridgeConfig,
    lang: Lang,
    log: &mut F,
) -> Result<String, String>
where
    F: FnMut(&str),
{
    if cfg.keep_awake {
        match system_check::disable_ac_sleep() {
            Ok(()) => log(lang.tr(
                "Đã tắt chế độ ngủ khi cắm nguồn AC.",
                "Disabled AC sleep timeout.",
            )),
            Err(e) => log(&format!("powercfg: {}", e)),
        }
    }

    match network::inspect_network(cfg.port) {
        Ok(ns) => {
            let pub_idx = ns.public_lan_indices();
            let need_fw = !ns.firewall_private_ok || ns.firewall_public_allowed;
            if need_fw || !pub_idx.is_empty() {
                log(lang.tr(
                    "Đang mở tường lửa Private & chuyển mạng sang Riêng tư (có thể hiện hộp thoại UAC)...",
                    "Configuring Private-only Windows Firewall & network profile (may prompt UAC)...",
                ));
                match network::apply_firewall_and_private_profile(cfg.port, &pub_idx) {
                    Ok(()) => {
                        let ok_msg = lang
                            .tr(
                                "Tường lửa & hồ sơ mạng Riêng tư đã sẵn sàng",
                                "Firewall & Private network profile ready",
                            )
                            .to_string();
                        log(&ok_msg);
                        Ok(ok_msg)
                    }
                    Err(e) => {
                        let w = format!("{}: {}", lang.tr("Cảnh báo tường lửa", "Firewall warning"), e);
                        log(&w);
                        Err(w)
                    }
                }
            } else {
                let ok_msg = lang
                    .tr(
                        "Tường lửa Private-only đã sẵn sàng",
                        "Private-only firewall rule ready",
                    )
                    .to_string();
                log(&ok_msg);
                Ok(ok_msg)
            }
        }
        Err(e) => {
            let w = format!("{}: {}", lang.tr("Kiểm tra mạng", "Network check"), e);
            log(&w);
            Err(w)
        }
    }
}

fn install_or_upgrade_internal<F>(
    mut cfg: BridgeConfig,
    include_installed_setup_stop: bool,
    wait_pid: Option<u32>,
    lang: Lang,
    mut log: F,
) -> Result<(), String>
where
    F: FnMut(&str),
{
    if let Some(agy_path) = agy::discover_agy_executable() {
        cfg.agy_executable = agy_path.clone();
        let _ = agy::ensure_agy_dir_in_user_path(&agy_path);
        log(&format!("Antigravity CLI: {}", agy_path));
    } else {
        log(lang.tr(
            "Lưu ý: chưa tìm thấy agy CLI — vẫn lưu cấu hình.",
            "Note: agy CLI not found — saving config anyway.",
        ));
    }

    install_binaries_and_task(&cfg, include_installed_setup_stop, wait_pid, lang, &mut log)?;
    let _ = configure_network_and_power(&cfg, lang, &mut log);

    let agent_dst = installed_agent_exe();
    startup::start_agent_detached(Some(&agent_dst))?;
    if verify_agent_listening(cfg.port) {
        log(&match lang {
            Lang::Vi => format!(
                "GravityRemoteAgent v{} đã khởi chạy nền trên cổng {}/TCP.",
                APP_VERSION, cfg.port
            ),
            Lang::En => format!(
                "GravityRemoteAgent v{} started and verified on port {}/TCP.",
                APP_VERSION, cfg.port
            ),
        });
    } else {
        log(&match lang {
            Lang::Vi => format!("GravityRemoteAgent v{} đã khởi chạy trên cổng {}/TCP.", APP_VERSION, cfg.port),
            Lang::En => format!("GravityRemoteAgent v{} started on port {}/TCP.", APP_VERSION, cfg.port),
        });
    }

    Ok(())
}

pub fn perform_uninstall<F>(port: u16, mut log: F) -> Result<(), String>
where
    F: FnMut(&str),
{
    let cfg = load_or_default_config();
    let lang = Lang::from_code(&cfg.language);
    if let Ok(stopped) = startup::stop_all_running_services_and_listeners(Some(port), false) {
        for item in stopped {
            log(&item);
        }
    }
    log(lang.tr("Đã dừng dịch vụ nền Gravity Remote.", "Stopped Gravity Remote background agent."));

    let _ = startup::unregister_startup_task();
    log(lang.tr("Đã xóa tác vụ tự khởi động.", "Removed Windows logon startup task."));

    match network::remove_firewall_rule(port) {
        Ok(()) => log(lang.tr("Đã xóa quy tắc tường lửa Windows.", "Removed Windows Firewall rule.")),
        Err(e) => log(&format!("Firewall: {}", e)),
    }

    startup::remove_arp_uninstall_entry();
    remove_start_menu_shortcut();

    let dir = install_dir();
    let agent_dst = installed_agent_exe();
    let _ = fs::remove_file(&agent_dst);
    let _ = fs::remove_file(startup::installed_version_file());

    let current_exe = env::current_exe().ok();
    let running_inside_install_dir = current_exe
        .as_ref()
        .and_then(|p| p.parent())
        .map(|p| paths_match(p, dir.as_path()))
        .unwrap_or(false);

    if !running_inside_install_dir && dir.exists() {
        let _ = fs::remove_dir_all(&dir);
    }

    let data_dir = app_data_dir();
    log(&match lang {
        Lang::Vi => format!("Gỡ cài đặt hoàn tất. Dữ liệu cấu hình (nếu muốn xóa hẳn) nằm tại {}", data_dir.display()),
        Lang::En => format!("Uninstall completed. Configuration data (if you want to remove it) is at {}", data_dir.display()),
    });
    Ok(())
}

fn start_menu_shortcut_path() -> Option<PathBuf> {
    env::var("APPDATA").ok().map(|ad| {
        PathBuf::from(ad)
            .join("Microsoft")
            .join("Windows")
            .join("Start Menu")
            .join("Programs")
            .join("Gravity Remote Setup.lnk")
    })
}

#[allow(dead_code)]
fn create_start_menu_shortcut(target_exe: &Path) -> Result<(), String> {
    let Some(lnk) = start_menu_shortcut_path() else {
        return Ok(());
    };
    let lnk_esc = lnk.to_string_lossy().replace('\'', "''");
    let exe_esc = target_exe.to_string_lossy().replace('\'', "''");
    let ps = format!(
        "$ws = New-Object -ComObject WScript.Shell; \
         $s = $ws.CreateShortcut('{}'); \
         $s.TargetPath = '{}'; \
         $s.Description = 'Gravity Remote Setup & PC Connection Center'; \
         $s.Save()",
        lnk_esc, exe_esc
    );
    let _ = run_hidden_powershell(&ps, Duration::from_secs(10));
    Ok(())
}

fn remove_start_menu_shortcut() {
    if let Some(lnk) = start_menu_shortcut_path() {
        let _ = fs::remove_file(lnk);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_upgrade_detection_logic() {
        assert!(is_upgrade_needed_for_versions(Some("1.0.0"), "1.0.1", false));
        assert!(is_upgrade_needed_for_versions(Some("0.0.0"), "1.0.0", false));
        assert!(!is_upgrade_needed_for_versions(Some("1.0.0"), "1.0.0", false));
        assert!(!is_upgrade_needed_for_versions(Some("1.2.0"), "1.1.0", false));
        assert!(!is_upgrade_needed_for_versions(None, "1.0.1", false));
        assert!(!is_upgrade_needed_for_versions(Some("1.0.0"), "1.0.1", true));
    }
}
