use std::env;
use std::fs;
use std::io::{Read, Write};
use std::net::TcpStream;
use std::path::{Path, PathBuf};
use std::time::Duration;

use gravity_remote_core::agy;
use gravity_remote_core::config::{
    app_data_dir, install_dir, installed_agent_exe, load_or_default_config, save_config,
    BridgeConfig,
};
use gravity_remote_core::network;
use gravity_remote_core::startup;
use gravity_remote_core::system_check;
use gravity_remote_core::updater;
use gravity_remote_core::win::{clean_windows_path, run_hidden_powershell};
use gravity_remote_core::APP_VERSION;

#[derive(Debug, Clone)]
pub struct UpgradeOutcome {
    pub previous_version: Option<String>,
    pub new_version: String,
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
                last_err = format!("{} (lần thử {})", e, attempt + 1);
                std::thread::sleep(Duration::from_millis(200));
            }
        }
    }
    Err(format!(
        "Không sao chép được {} -> {}: {}",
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

pub fn perform_install<F>(cfg: BridgeConfig, log: F) -> Result<(), String>
where
    F: FnMut(&str),
{
    install_or_upgrade_internal(cfg, false, None, log)
}

pub fn perform_auto_upgrade<F>(wait_pid: Option<u32>, mut log: F) -> Result<UpgradeOutcome, String>
where
    F: FnMut(&str),
{
    let previous_version = startup::read_installed_version();
    let cfg = load_or_default_config();
    let prev_label = previous_version
        .clone()
        .unwrap_or_else(|| "chưa xác định".to_string());
    let intro = format!(
        "Tự động cập nhật Gravity Remote từ v{} lên v{} (bao gồm toàn bộ Listener & dịch vụ đang chạy)...",
        prev_label, APP_VERSION
    );
    log(&intro);

    install_or_upgrade_internal(cfg, true, wait_pid, |line| {
        log(line);
    })?;

    Ok(UpgradeOutcome {
        previous_version,
        new_version: APP_VERSION.to_string(),
    })
}

fn install_or_upgrade_internal<F>(
    mut cfg: BridgeConfig,
    include_installed_setup_stop: bool,
    wait_pid: Option<u32>,
    mut log: F,
) -> Result<(), String>
where
    F: FnMut(&str),
{
    if cfg.pairing_pin.len() != 6 || !cfg.pairing_pin.chars().all(|c| c.is_ascii_digit()) {
        return Err("Pairing PIN phải gồm đúng 6 chữ số.".to_string());
    }
    if cfg.port == 0 {
        return Err("Port phải nằm trong khoảng 1..=65535.".to_string());
    }

    if let Some(pid) = wait_pid {
        log(&format!("Đang chờ tiến trình Setup cũ (PID {}) thoát...", pid));
        startup::wait_for_pid_exit(pid, Duration::from_secs(10));
    }

    if let Some(agy_path) = agy::discover_agy_executable() {
        cfg.agy_executable = agy_path.clone();
        let _ = agy::ensure_agy_dir_in_user_path(&agy_path);
        log(&format!("Đã phát hiện agy CLI: {}", agy_path));
    } else {
        log("Cảnh báo: chưa tìm thấy `agy` CLI — vẫn lưu cấu hình và tiếp tục cài đặt.");
    }

    let cfg_path = save_config(&cfg)?;
    log(&format!("Đã lưu cấu hình tại {}", cfg_path.display()));

    let dir = install_dir();
    fs::create_dir_all(&dir).map_err(|e| format!("Không tạo được thư mục cài đặt: {}", e))?;

    let current_exe = env::current_exe().map_err(|e| format!("Không xác định được exe: {}", e))?;
    let agent_dst = installed_agent_exe();
    let setup_dst = startup::installed_setup_exe();

    let stopped = startup::stop_all_running_services_and_listeners(
        Some(cfg.port),
        include_installed_setup_stop && !paths_match(&current_exe, &setup_dst),
    )?;
    for item in stopped {
        log(&item);
    }

    if !paths_match(&current_exe, &agent_dst) {
        copy_with_retry(&current_exe, &agent_dst)?;
    }
    if !paths_match(&current_exe, &setup_dst) {
        copy_with_retry(&current_exe, &setup_dst)?;
    }
    startup::write_installed_version(APP_VERSION)?;
    log(&format!(
        "Đã cập nhật nhị phân v{} tại {}",
        APP_VERSION,
        dir.display()
    ));

    // Firewall + Public->Private check
    match network::inspect_network(cfg.port) {
        Ok(ns) => {
            let pub_idx = ns.public_lan_indices();
            let need_fw = !ns.firewall_private_ok || ns.firewall_public_allowed;
            if need_fw || !pub_idx.is_empty() {
                log("Đang cấu hình Windows Firewall (chỉ mở Private) & chuyển mạng Public -> Private (có thể hỏi UAC)...");
                match network::apply_firewall_and_private_profile(cfg.port, &pub_idx) {
                    Ok(()) => log("Đã cấu hình Windows Firewall thành công."),
                    Err(e) => log(&format!("Cảnh báo Firewall: {}", e)),
                }
            } else {
                log("Windows Firewall Private-only rule đã sẵn sàng.");
            }
        }
        Err(e) => log(&format!("Cảnh báo kiểm tra mạng: {}", e)),
    }

    if cfg.keep_awake {
        match system_check::disable_ac_sleep() {
            Ok(()) => log("Đã tắt chế độ Sleep khi cắm nguồn AC (standby-timeout-ac = 0)."),
            Err(e) => log(&format!("Cảnh báo powercfg: {}", e)),
        }
    }

    if cfg.auto_start {
        startup::register_startup_task(&agent_dst)?;
        log(&format!(
            "Đã cập nhật Task Scheduler tự khởi động ngầm '{}' (chạy khi đăng nhập Windows).",
            startup::TASK_NAME
        ));
    } else {
        let _ = startup::unregister_startup_task();
        log("Đã tắt tự khởi động theo cấu hình.");
    }

    let _ = startup::register_arp_uninstall_entry(&setup_dst, &dir, APP_VERSION);
    let _ = create_start_menu_shortcut(&setup_dst);

    startup::start_agent_detached(Some(&agent_dst))?;
    if verify_agent_listening(cfg.port) {
        log(&format!(
            "GravityRemoteAgent v{} đã khởi chạy ngầm và xác thực /api/health thành công trên cổng {}/TCP!",
            APP_VERSION, cfg.port
        ));
    } else {
        log(&format!(
            "GravityRemoteAgent v{} đã khởi chạy ngầm trên cổng {}/TCP!",
            APP_VERSION, cfg.port
        ));
    }

    Ok(())
}

pub fn perform_uninstall<F>(port: u16, mut log: F) -> Result<(), String>
where
    F: FnMut(&str),
{
    if let Ok(stopped) = startup::stop_all_running_services_and_listeners(Some(port), false) {
        for item in stopped {
            log(&item);
        }
    }
    log("Đã dừng GravityRemoteAgent và các listener.");

    let _ = startup::unregister_startup_task();
    log("Đã xóa Task Scheduler tự khởi động.");

    match network::remove_firewall_rule(port) {
        Ok(()) => log("Đã xóa rule Windows Firewall."),
        Err(e) => log(&format!("Lưu ý Firewall: {}", e)),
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
    log(&format!(
        "Gỡ cài đặt hoàn tất. Dữ liệu cấu hình (nếu cần xóa hẳn) nằm tại {}",
        data_dir.display()
    ));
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
