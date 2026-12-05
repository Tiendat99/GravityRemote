#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod cli;
mod gui;
mod installer;

use std::env;

use gravity_remote_agent::tray;
use gravity_remote_core::config::load_or_default_config;
use gravity_remote_core::system_check;
use gravity_remote_core::win;

fn main() {
    let args: Vec<String> = env::args().skip(1).collect();
    let exe_name = env::current_exe()
        .ok()
        .and_then(|p| p.file_name().map(|n| n.to_string_lossy().to_string()))
        .unwrap_or_default()
        .to_ascii_lowercase();

    let run_as_agent = args.iter().any(|a| a == "--agent" || a == "--tray")
        || exe_name.contains("agent");

    if run_as_agent {
        let cfg = load_or_default_config();
        if let Err(e) = tray::run_agent_with_tray(cfg) {
            eprintln!("[GravityRemoteAgent] Fatal error: {}", e);
            std::process::exit(1);
        }
        return;
    }

    let flags = match cli::parse_cli_flags(&args) {
        Ok(f) => f,
        Err(e) => {
            win::attach_parent_console();
            eprintln!("[ERROR] {}", e);
            std::process::exit(2);
        }
    };

    if cli::has_cli_action(&flags) {
        if !(flags.auto_update && flags.reopen_gui) {
            win::attach_parent_console();
        }
        let code = cli::run_cli(flags);
        std::process::exit(code);
    }

    // Single-instance guard for Setup GUI (EC-26): bring existing Setup window to front
    let _setup_guard = match win::SingleInstanceGuard::acquire("Local\\GravityRemoteSetup_SingleInstance") {
        Some(g) => g,
        None => {
            let _ = win::focus_existing_window_by_title("Gravity Remote — Thiết lập & Điều khiển");
            let _ = win::focus_existing_window_by_title("Gravity Remote — Setup & Control");
            let _ = win::focus_existing_window_by_title("Gravity Remote");
            return;
        }
    };

    // Default GUI mode (WebView2, with clean CLI fallback if WebView2 Runtime is missing)
    if system_check::check_webview2_installed().is_none() {
        allocate_fallback_console();
        let code = cli::run_interactive_cli(load_or_default_config());
        std::process::exit(code);
    }

    let launch_opts = gui::LaunchOptions {
        open_updates: flags.open_updates,
        upgraded_from: flags.upgraded_from,
    };
    if let Err(err) = gui::run_gui(launch_opts) {
        allocate_fallback_console();
        eprintln!("WebView2 GUI fallback ({}). Switching to CLI mode...", err);
        let code = cli::run_interactive_cli(load_or_default_config());
        std::process::exit(code);
    }
}

#[cfg(windows)]
fn allocate_fallback_console() {
    use windows_sys::Win32::System::Console::{
        AllocConsole, AttachConsole, SetConsoleCP, SetConsoleOutputCP, ATTACH_PARENT_PROCESS,
    };
    unsafe {
        if AttachConsole(ATTACH_PARENT_PROCESS) == 0 {
            let _ = AllocConsole();
        }
        let _ = SetConsoleOutputCP(65001);
        let _ = SetConsoleCP(65001);
    }
}

#[cfg(not(windows))]
fn allocate_fallback_console() {}
