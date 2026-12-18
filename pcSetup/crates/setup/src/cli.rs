use std::fs;
use std::path::PathBuf;

use gravity_remote_agent::self_tests;
use gravity_remote_core::config::{
    app_data_dir, load_or_default_config, portable_exe_path, portable_root_dir, save_config,
    BridgeConfig,
};
use gravity_remote_core::diagnostics::{self, DiagnosticReport};
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::startup;
use gravity_remote_core::updater;
use gravity_remote_core::win::spawn_hidden_detached;
use gravity_remote_core::CheckStatus;

use crate::installer;

#[derive(Default)]
pub struct CliFlags {
    pub help: bool,
    pub version: bool,
    pub check_only: bool,
    pub test_all: bool,
    pub silent_install: bool,
    pub auto_update: bool,
    pub apply_portable_update: bool,
    pub target_dir: Option<PathBuf>,
    pub check_update: bool,
    pub open_updates: bool,
    pub reopen_gui: bool,
    pub wait_pid: Option<u32>,
    pub upgraded_from: Option<String>,
    pub uninstall: bool,
    pub json: bool,
    pub force_cli: bool,
    pub port: Option<u16>,
    pub roots: Vec<String>,
    pub keep_awake: bool,
    pub no_autostart: bool,
    pub export_path: Option<PathBuf>,
}

pub fn parse_cli_flags(args: &[String]) -> Result<CliFlags, String> {
    let mut f = CliFlags::default();
    let mut it = args.iter();
    while let Some(arg) = it.next() {
        match arg.as_str() {
            "-h" | "--help" => f.help = true,
            "-v" | "--version" => f.version = true,
            "--check-only" => f.check_only = true,
            "--test-all" => f.test_all = true,
            "--silent" | "--install" | "-y" | "--yes" => f.silent_install = true,
            "--auto-update" => f.auto_update = true,
            "--apply-portable-update" => f.apply_portable_update = true,
            "--target-dir" => {
                let v = it.next().ok_or("Missing value for --target-dir")?;
                f.target_dir = Some(PathBuf::from(v));
            }
            "--check-update" => f.check_update = true,
            "--open-updates" => f.open_updates = true,
            "--reopen-gui" => f.reopen_gui = true,
            "--wait-pid" => {
                let v = it.next().ok_or("Missing value for --wait-pid")?;
                let pid: u32 = v.parse().map_err(|_| format!("Invalid PID '{}'", v))?;
                f.wait_pid = Some(pid);
            }
            "--upgraded-from" => {
                let v = it.next().ok_or("Missing value for --upgraded-from")?;
                f.upgraded_from = Some(v.clone());
            }
            "--uninstall" => f.uninstall = true,
            "--json" => f.json = true,
            "--cli" => f.force_cli = true,
            "--keep-awake" | "--disable-sleep" => f.keep_awake = true,
            "--no-autostart" => f.no_autostart = true,
            "--port" => {
                let v = it.next().ok_or("Missing value for --port")?;
                let p: u16 = v.parse().map_err(|_| format!("Invalid port '{}'", v))?;
                if p == 0 {
                    return Err("Port must be 1..=65535".to_string());
                }
                f.port = Some(p);
            }
            "--pin" => {
                return Err("Static 6-digit PIN pairing was removed in v2.5.0. Use QR pairing v2 instead.".to_string());
            }
            "--root" => {
                let v = it.next().ok_or("Missing value for --root")?;
                f.roots.push(v.clone());
            }
            "--export" => {
                let v = it.next().ok_or("Missing value for --export")?;
                f.export_path = Some(PathBuf::from(v));
            }
            "--agent" | "--tray" => {}
            other => return Err(format!("Unknown option '{}'. Use --help.", other)),
        }
    }
    Ok(f)
}

pub fn has_cli_action(f: &CliFlags) -> bool {
    f.help
        || f.version
        || f.check_only
        || f.test_all
        || f.silent_install
        || f.auto_update
        || f.apply_portable_update
        || f.check_update
        || f.uninstall
        || f.json
        || f.force_cli
}

pub fn run_cli(f: CliFlags) -> i32 {
    if f.help {
        print_help();
        return 0;
    }
    if f.version {
        println!("Gravity Remote Setup v{}", env!("CARGO_PKG_VERSION"));
        return 0;
    }

    if f.check_update {
        return match updater::check_for_pc_update() {
            Ok(info) => {
                if f.json {
                    println!(
                        "{}",
                        serde_json::to_string_pretty(&info).unwrap_or_else(|_| "{}".to_string())
                    );
                } else {
                    println!("Current version : v{}", info.current_version);
                    println!("Latest version  : v{}", info.latest_version);
                    println!("Update available: {}", info.update_available);
                    println!("Message         : {}", info.message);
                    if let Some(url) = &info.asset_url {
                        println!("Asset URL       : {}", url);
                    }
                    if let Some(sha) = &info.expected_sha256 {
                        println!("Expected SHA256 : {}", sha);
                    }
                }
                0
            }
            Err(e) => {
                eprintln!("[ERROR] {}", e);
                1
            }
        };
    }

    if f.apply_portable_update {
        let target = f.target_dir.clone().unwrap_or_else(portable_root_dir);
        return match installer::perform_portable_zip_update(&target, f.wait_pid, |msg| {
            println!("[PORTABLE-UPDATE] {}", msg)
        }) {
            Ok(outcome) => {
                let target_exe = target.join("GravityRemote.exe");
                let launch_exe = if target_exe.is_file() {
                    target_exe
                } else {
                    portable_exe_path()
                };
                if launch_exe.is_file() {
                    let _ = spawn_hidden_detached(
                        &launch_exe.to_string_lossy(),
                        &["--agent", "--tray"],
                        launch_exe.parent(),
                    );
                    if f.reopen_gui {
                        let prev = outcome
                            .previous_version
                            .unwrap_or_else(|| "unknown".to_string());
                        let _ = spawn_hidden_detached(
                            &launch_exe.to_string_lossy(),
                            &["--open-updates", "--upgraded-from", &prev],
                            launch_exe.parent(),
                        );
                    }
                }
                0
            }
            Err(e) => {
                eprintln!("[ERROR] {}", e);
                1
            }
        };
    }

    if f.auto_update {
        return match installer::perform_auto_upgrade(f.wait_pid, |msg| {
            println!("[AUTO-UPDATE] {}", msg)
        }) {
            Ok(outcome) => {
                println!(
                    "[AUTO-UPDATE] Hoàn tất nâng cấp lên v{}.",
                    outcome.new_version
                );
                if f.reopen_gui {
                    let installed_setup = startup::installed_setup_exe();
                    if installed_setup.is_file() {
                        let prev = outcome
                            .previous_version
                            .unwrap_or_else(|| "unknown".to_string());
                        let _ = spawn_hidden_detached(
                            &installed_setup.to_string_lossy(),
                            &["--open-updates", "--upgraded-from", &prev],
                            installed_setup.parent(),
                        );
                    }
                }
                0
            }
            Err(e) => {
                eprintln!("[ERROR] {}", e);
                1
            }
        };
    }

    let mut cfg = load_or_default_config();
    if let Some(p) = f.port {
        cfg.port = p;
    }
    if !f.roots.is_empty() {
        cfg.allowed_roots = f.roots.clone();
    }
    if f.keep_awake {
        cfg.keep_awake = true;
    }
    if f.no_autostart {
        cfg.auto_start = false;
    }

    if f.uninstall {
        return match installer::perform_uninstall(cfg.port, |msg| println!("[UNINSTALL] {}", msg)) {
            Ok(()) => 0,
            Err(e) => {
                eprintln!("[ERROR] {}", e);
                1
            }
        };
    }

    if f.silent_install {
        let lang = Lang::from_code(&cfg.language);
        match installer::perform_one_click_setup(
            cfg.clone(),
            lang,
            |msg| println!("[INSTALL] {}", msg),
            |step| println!("[STEP:{}] {} -> {}", step.step_id, step.status, step.detail),
        ) {
            Ok(updated_cfg) => cfg = updated_cfg,
            Err(e) => {
                eprintln!("[ERROR] {}", e);
                return 1;
            }
        }
    } else if f.force_cli && !f.check_only && !f.test_all {
        return run_interactive_cli(cfg);
    }

    let preflight = diagnostics::run_preflight_checks(&cfg);
    let edge_cases = if f.test_all || f.silent_install {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .expect("tokio");
        rt.block_on(self_tests::run_edge_case_suite(&cfg))
    } else {
        Vec::new()
    };

    let report = DiagnosticReport {
        generated_at: chrono::Utc::now().to_rfc3339(),
        preflight,
        edge_case_tests: edge_cases,
    };

    if let Some(ref out_path) = f.export_path {
        if let Ok(json) = serde_json::to_string_pretty(&report) {
            let _ = fs::write(out_path, json);
        }
    }

    if f.json {
        println!(
            "{}",
            serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string())
        );
    } else {
        print_human_report(&cfg, &report);
    }

    let any_fail = report
        .preflight
        .checks
        .iter()
        .chain(report.edge_case_tests.iter())
        .any(|c| c.status == CheckStatus::Fail);
    if any_fail {
        1
    } else {
        0
    }
}

pub fn run_interactive_cli(cfg: BridgeConfig) -> i32 {
    println!("=== Gravity Remote Setup (CLI Fallback Mode) ===");
    let pre = diagnostics::run_preflight_checks(&cfg);
    for c in &pre.checks {
        println!("[{}] {}: {}", c.status.as_str(), c.name, c.detail);
    }
    println!("\nInstalling & configuring silent background listener...");
    if let Err(e) = installer::perform_install(cfg.clone(), |msg| println!("  -> {}", msg)) {
        eprintln!("[ERROR] {}", e);
        return 1;
    }
    let _ = save_config(&cfg);
    println!("\nRunning full edge-case test suite...");
    let rt = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()
        .expect("tokio");
    let tests = rt.block_on(self_tests::run_edge_case_suite(&cfg));
    let mut failed = false;
    for t in &tests {
        println!("[{}] {} ({} ms): {}", t.status.as_str(), t.name, t.duration_ms, t.detail);
        if t.status == CheckStatus::Fail {
            failed = true;
        }
    }
    println!(
        "\nQR Pairing v2 ready in Setup GUI | Config: {}",
        app_data_dir().join("config.json").display()
    );
    if failed { 1 } else { 0 }
}

fn print_human_report(_cfg: &BridgeConfig, r: &DiagnosticReport) {
    println!("==================================================================");
    println!("  Gravity Remote Setup :: System & Connection Diagnostic");
    println!("==================================================================");
    for c in &r.preflight.checks {
        println!("[{}] {} ({} ms): {}", c.status.as_str(), c.name, c.duration_ms, c.detail);
    }
    if !r.edge_case_tests.is_empty() {
        println!("\n--- Edge-Case Test Suite ---");
        for t in &r.edge_case_tests {
            println!("[{}] {} ({} ms): {}", t.status.as_str(), t.name, t.duration_ms, t.detail);
        }
    }
    println!("\n--- Connection Info ---");
    for u in &r.preflight.lan_urls {
        println!("  LAN URL       : {}", u);
    }
    for u in &r.preflight.tailscale_urls {
        println!("  Tailscale URL : {}", u);
    }
    println!("  Pairing       : QR v2 Only (120s OTPT + SAS)");
    println!("  Portable Dir  : {}", r.preflight.install_dir);
    println!("==================================================================");
}

fn print_help() {
    println!(
        "Gravity Remote Setup v{}

USAGE:
  \"GravityRemote.exe\" [OPTIONS]

OPTIONS:
  (no options)           Launch Setup & Control GPUI Dashboard
  --check-only           Inspect PC readiness without modifying system
  --test-all             Run full preflight + live LAN/Auth/ACP/Replay edge-case suite
  --install, --silent    Portable setup: save config, Firewall Private rule, Startup task
  --apply-portable-update Update Portable host binary in-place (preserving data/)
  --target-dir <DIR>     Target portable directory for --apply-portable-update
  --auto-update          Stop & upgrade all running listeners/services to this version
  --check-update         Query GitHub Releases for a newer version (manual check)
  --open-updates         Open Setup GUI directly on the Updates tab
  --uninstall            Stop Agent, remove Startup task and Firewall rule
  --port <PORT>          Bridge port (default: 8765)
  --root <PATH>          Set allowed workspace root (repeatable)
  --keep-awake           Disable AC sleep timeout
  --no-autostart         Do not register Windows logon task
  --json                 Output diagnostic report as JSON
  --export <FILE>        Save diagnostic report JSON to file
  --cli                  Run interactive CLI fallback mode
  --agent, --tray        Start silent background Bridge Agent + System Tray
  -v, --version          Print version
  -h, --help             Show this help",
        env!("CARGO_PKG_VERSION")
    );
}
