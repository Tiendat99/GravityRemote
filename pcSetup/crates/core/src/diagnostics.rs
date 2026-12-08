use std::path::Path;
use std::time::Instant;

use serde::{Deserialize, Serialize};

use crate::acp;
use crate::agy;
use crate::config::{app_data_dir, install_dir, installed_agent_exe, BridgeConfig};
use crate::i18n::Lang;
use crate::network::{self, NetworkSnapshot};
use crate::providers::registry::probe_provider_sync;
use crate::providers::{ProviderId, ProviderStatus};
use crate::startup;
use crate::system_check;
use crate::win;
use crate::{CheckItem, CheckStatus};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PreflightSummary {
    pub checks: Vec<CheckItem>,
    pub network: Option<NetworkSnapshot>,
    pub agy_executable: Option<String>,
    pub agent_running: bool,
    pub lan_urls: Vec<String>,
    pub tailscale_urls: Vec<String>,
    pub install_dir: String,
    pub webview2_version: Option<String>,
    #[serde(default)]
    pub providers: Vec<ProviderStatus>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SetupReadiness {
    pub environment_ready: bool,
    pub agy_installed: bool,
    pub agy_version: Option<String>,
    pub git_installed: bool,
    pub agent_installed: bool,
    pub firewall_ready: bool,
    pub autostart_ready: bool,
    pub agent_running: bool,
    pub agy_logged_in: bool,
    pub models_count: usize,
    pub auth_detail: String,
    pub lan_urls: Vec<String>,
    pub tailscale_urls: Vec<String>,
    pub install_dir: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiagnosticReport {
    pub generated_at: String,
    pub preflight: PreflightSummary,
    pub edge_case_tests: Vec<CheckItem>,
}

fn push_timed<F>(out: &mut Vec<CheckItem>, id: &str, name: &str, f: F)
where
    F: FnOnce() -> (CheckStatus, String),
{
    let start = Instant::now();
    let (status, detail) = f();
    out.push(CheckItem {
        id: id.to_string(),
        name: name.to_string(),
        status,
        detail,
        duration_ms: start.elapsed().as_millis(),
    });
}

/// Fast readiness snapshot used by the Setup Home stepper (skips slow `/usage` probe).
pub fn compute_setup_readiness(cfg: &BridgeConfig) -> SetupReadiness {
    let lang = Lang::from_code(&cfg.language);
    let inst_dir = install_dir();
    let agy_exe = agy::discover_agy_executable();
    let agy_installed = agy_exe.is_some();
    let agy_version = agy_exe.as_deref().and_then(|p| agy::agy_version(p).ok());
    let git_installed = agy::discover_git_executable().is_some();
    let agent_installed = installed_agent_exe().is_file();
    let autostart_ready = !cfg.auto_start || startup::is_startup_task_registered();
    let agent_running = startup::is_agent_process_running();

    let net_snap = network::inspect_network(cfg.port).ok();
    let (lan_urls, tailscale_urls, firewall_ready) = if let Some(ref ns) = net_snap {
        (
            ns.lan_urls(cfg.port),
            ns.tailscale_urls(cfg.port),
            ns.firewall_private_ok && !ns.firewall_public_allowed && ns.public_lan_indices().is_empty(),
        )
    } else {
        (Vec::new(), Vec::new(), false)
    };

    let (agy_logged_in, models_count, auth_detail) = match &agy_exe {
        Some(path) => match agy::fetch_models(path) {
            Ok(models) => (
                true,
                models.len(),
                match lang {
                    Lang::Vi => format!("Đã đăng nhập Google ({} mô hình khả dụng)", models.len()),
                    Lang::En => format!("Signed in to Google ({} models available)", models.len()),
                },
            ),
            Err(e) => (false, 0, e),
        },
        None => (
            false,
            0,
            lang.tr(
                "Chưa cài đặt Antigravity CLI",
                "Antigravity CLI is not installed yet",
            )
            .to_string(),
        ),
    };

    let environment_ready =
        agy_installed && agent_installed && agent_running && firewall_ready && autostart_ready;

    SetupReadiness {
        environment_ready,
        agy_installed,
        agy_version,
        git_installed,
        agent_installed,
        firewall_ready,
        autostart_ready,
        agent_running,
        agy_logged_in,
        models_count,
        auth_detail,
        lan_urls,
        tailscale_urls,
        install_dir: inst_dir.to_string_lossy().to_string(),
    }
}

pub fn run_preflight_checks(cfg: &BridgeConfig) -> PreflightSummary {
    run_preflight_checks_with_lang(cfg, Lang::from_code(&cfg.language))
}

pub fn run_preflight_checks_with_lang(cfg: &BridgeConfig, lang: Lang) -> PreflightSummary {
    let mut checks = Vec::new();

    push_timed(
        &mut checks,
        "os",
        lang.tr("Hệ điều hành Windows", "Windows Operating System"),
        || match system_check::check_windows_os() {
            Ok(info) => (CheckStatus::Pass, info),
            Err(e) => (CheckStatus::Fail, e),
        },
    );

    let inst_dir = install_dir();
    let data_dir = app_data_dir();
    push_timed(
        &mut checks,
        "disk",
        lang.tr("Dung lượng & Quyền ghi", "Disk Space & Write Access"),
        || {
            match system_check::check_disk_and_write_access(&inst_dir)
                .and_then(|_| system_check::check_disk_and_write_access(&data_dir))
            {
                Ok(mb) => (
                    CheckStatus::Pass,
                    match lang {
                        Lang::Vi => format!("Còn trống {} MB; ghi tốt vào {}", mb, inst_dir.display()),
                        Lang::En => format!("{} MB free; writable at {}", mb, inst_dir.display()),
                    },
                ),
                Err(e) => (CheckStatus::Fail, e),
            }
        },
    );

    push_timed(
        &mut checks,
        "roots",
        lang.tr("Thư mục dự án (allowed_roots)", "Workspace Folders (allowed_roots)"),
        || {
            if cfg.allowed_roots.is_empty() {
                return (
                    CheckStatus::Warn,
                    lang.tr(
                        "Chưa cấu hình thư mục dự án (hãy thêm ít nhất 1 thư mục)",
                        "No workspace folders configured yet (add at least 1 folder)",
                    )
                    .to_string(),
                );
            }
            let missing: Vec<&String> = cfg
                .allowed_roots
                .iter()
                .filter(|r| !Path::new(r).is_dir())
                .collect();
            if missing.is_empty() {
                (
                    CheckStatus::Pass,
                    match lang {
                        Lang::Vi => format!("{} thư mục hợp lệ", cfg.allowed_roots.len()),
                        Lang::En => format!("{} valid folders", cfg.allowed_roots.len()),
                    },
                )
            } else {
                (
                    CheckStatus::Warn,
                    match lang {
                        Lang::Vi => format!("Không tìm thấy thư mục: {:?}", missing),
                        Lang::En => format!("Missing folders: {:?}", missing),
                    },
                )
            }
        },
    );

    let webview2_version = system_check::check_webview2_installed();
    push_timed(&mut checks, "webview2", "Edge WebView2 Runtime", || {
        match &webview2_version {
            Some(v) => (
                CheckStatus::Pass,
                match lang {
                    Lang::Vi => format!("Phiên bản {}", v),
                    Lang::En => format!("Version {}", v),
                },
            ),
            None => (
                CheckStatus::Warn,
                lang.tr(
                    "Không thấy WebView2 Runtime; tự dùng chế độ dòng lệnh dự phòng",
                    "WebView2 Runtime not found; using CLI fallback",
                )
                .to_string(),
            ),
        }
    });

    let agy_exe = agy::discover_agy_executable();
    push_timed(&mut checks, "agy_bin", "Antigravity CLI (agy)", || {
        match &agy_exe {
            Some(path) => match agy::agy_version(path) {
                Ok(ver) => match agy::agy_acp_help_ok(path) {
                    Ok(()) => (CheckStatus::Pass, format!("v{} ({})", ver, path)),
                    Err(e) => (
                        CheckStatus::Warn,
                        match lang {
                            Lang::Vi => format!("v{} nhưng ACP cảnh báo: {}", ver, e),
                            Lang::En => format!("v{} with ACP warning: {}", ver, e),
                        },
                    ),
                },
                Err(e) => (CheckStatus::Fail, e),
            },
            None => (
                CheckStatus::Fail,
                lang.tr(
                    "Chưa cài agy CLI. Bấm 'Thiết lập tự động' để cài hoàn chỉnh.",
                    "agy CLI not installed. Click 'One-Click Setup' to install.",
                )
                .to_string(),
            ),
        }
    });

    push_timed(
        &mut checks,
        "agy_auth",
        lang.tr("Đăng nhập & Danh sách mô hình", "Google Sign-In & Models"),
        || match &agy_exe {
            Some(path) => match agy::fetch_models(path) {
                Ok(models) => (
                    CheckStatus::Pass,
                    match lang {
                        Lang::Vi => format!("Đã xác thực Google ({} mô hình khả dụng)", models.len()),
                        Lang::En => format!("Google signed in ({} models available)", models.len()),
                    },
                ),
                Err(e) => (
                    CheckStatus::Fail,
                    match lang {
                        Lang::Vi => format!("Cần đăng nhập Google (agy acp --login): {}", e),
                        Lang::En => format!("Google sign-in required (agy acp --login): {}", e),
                    },
                ),
            },
            None => (
                CheckStatus::Skip,
                lang.tr("Bỏ qua vì chưa có agy", "Skipped because agy is missing").to_string(),
            ),
        },
    );

    push_timed(
        &mut checks,
        "agy_usage",
        lang.tr("Kiểm tra hạn mức (/usage)", "Usage Quota (/usage)"),
        || match &agy_exe {
            Some(path) => match agy::fetch_usage(path) {
                Ok(u) => (
                    CheckStatus::Pass,
                    if u.parsed.is_some() {
                        lang.tr("Đọc được dữ liệu hạn mức JSON", "Parsed JSON quota data")
                            .to_string()
                    } else {
                        lang.tr("Đọc được dữ liệu hạn mức dạng văn bản", "Parsed text quota data")
                            .to_string()
                    },
                ),
                Err(e) => (CheckStatus::Warn, e),
            },
            None => (
                CheckStatus::Skip,
                lang.tr("Bỏ qua vì chưa có agy", "Skipped because agy is missing").to_string(),
            ),
        },
    );

    let net_snap = network::inspect_network(cfg.port).ok();
    let mut lan_urls = Vec::new();
    let mut tailscale_urls = Vec::new();

    if let Some(ref ns) = net_snap {
        lan_urls = ns.lan_urls(cfg.port);
        tailscale_urls = ns.tailscale_urls(cfg.port);

        push_timed(
            &mut checks,
            "lan_ip",
            lang.tr("Địa chỉ IP LAN / Tailscale", "LAN / Tailscale IP Addresses"),
            || {
                if lan_urls.is_empty() && tailscale_urls.is_empty() {
                    (
                        CheckStatus::Warn,
                        lang.tr(
                            "Chưa thấy IP LAN hoặc Tailscale hoạt động",
                            "No active LAN or Tailscale IP found",
                        )
                        .to_string(),
                    )
                } else {
                    let mut all = lan_urls.clone();
                    all.extend(tailscale_urls.clone());
                    (CheckStatus::Pass, all.join(" | "))
                }
            },
        );

        push_timed(
            &mut checks,
            "net_profile",
            lang.tr("Hồ sơ mạng Windows", "Windows Network Profile"),
            || {
                let pub_idx = ns.public_lan_indices();
                if pub_idx.is_empty() {
                    (
                        CheckStatus::Pass,
                        lang.tr(
                            "Mạng vật lý đang ở chế độ Riêng tư (Private/Domain)",
                            "Physical network adapter is set to Private/Domain",
                        )
                        .to_string(),
                    )
                } else {
                    let names: Vec<String> = ns
                        .profiles
                        .iter()
                        .filter(|p| p.category.eq_ignore_ascii_case("Public") && !p.is_virtual)
                        .map(|p| format!("{} ({})", p.alias, p.profile_name))
                        .collect();
                    (
                        CheckStatus::Warn,
                        match lang {
                            Lang::Vi => format!(
                                "Mạng đang để Công cộng (Public, sẽ chặn kết nối từ điện thoại): {}",
                                names.join(", ")
                            ),
                            Lang::En => format!(
                                "Network is set to Public (blocks phone connections): {}",
                                names.join(", ")
                            ),
                        },
                    )
                }
            },
        );

        push_timed(
            &mut checks,
            "firewall",
            lang.tr("Tường lửa Windows (Chỉ mạng riêng tư)", "Windows Firewall (Private-only)"),
            || {
                if ns.firewall_private_ok && !ns.firewall_public_allowed {
                    (CheckStatus::Pass, ns.firewall_detail.clone())
                } else {
                    (
                        CheckStatus::Warn,
                        match lang {
                            Lang::Vi => format!(
                                "Cần mở cổng {}/TCP chỉ trên mạng Riêng tư ({})",
                                cfg.port, ns.firewall_detail
                            ),
                            Lang::En => format!(
                                "Needs Private-only rule for {}/TCP ({})",
                                cfg.port, ns.firewall_detail
                            ),
                        },
                    )
                }
            },
        );
    } else {
        push_timed(
            &mut checks,
            "network",
            lang.tr("Kiểm tra mạng & Tường lửa", "Network & Firewall"),
            || {
                (
                    CheckStatus::Warn,
                    lang.tr(
                        "Không truy vấn được trạng thái mạng Windows",
                        "Could not query Windows network state",
                    )
                    .to_string(),
                )
            },
        );
    }

    let agent_running = startup::is_agent_process_running();
    push_timed(
        &mut checks,
        "port",
        lang.tr("Cổng kết nối & Dịch vụ nền", "Port & Background Agent"),
        || {
            if agent_running {
                (
                    CheckStatus::Pass,
                    match lang {
                        Lang::Vi => format!("GravityRemoteAgent đang chạy nền trên cổng {}", cfg.port),
                        Lang::En => format!("GravityRemoteAgent is running on port {}", cfg.port),
                    },
                )
            } else if let Some(ref ns) = net_snap {
                if let Some(ref pid) = ns.port_in_use_pid {
                    (
                        CheckStatus::Fail,
                        match lang {
                            Lang::Vi => format!("Cổng {}/TCP đang bị tiến trình PID {} chiếm dụng", cfg.port, pid),
                            Lang::En => format!("Port {}/TCP is occupied by PID {}", cfg.port, pid),
                        },
                    )
                } else if let Err(e) = network::can_bind_port(cfg.port) {
                    (CheckStatus::Fail, e)
                } else {
                    (
                        CheckStatus::Pass,
                        match lang {
                            Lang::Vi => format!("Cổng {}/TCP sẵn sàng", cfg.port),
                            Lang::En => format!("Port {}/TCP is available", cfg.port),
                        },
                    )
                }
            } else {
                match network::can_bind_port(cfg.port) {
                    Ok(()) => (
                        CheckStatus::Pass,
                        match lang {
                            Lang::Vi => format!("Cổng {}/TCP rảnh", cfg.port),
                            Lang::En => format!("Port {}/TCP is free", cfg.port),
                        },
                    ),
                    Err(e) => (CheckStatus::Fail, e),
                }
            }
        },
    );

    push_timed(
        &mut checks,
        "startup",
        lang.tr("Tự khởi động cùng Windows", "Start with Windows"),
        || {
            if startup::is_startup_task_registered() {
                (
                    CheckStatus::Pass,
                    match lang {
                        Lang::Vi => format!("Đã đăng ký tự khởi động '{}'", startup::TASK_NAME),
                        Lang::En => format!("Registered logon task '{}'", startup::TASK_NAME),
                    },
                )
            } else {
                (
                    CheckStatus::Warn,
                    lang.tr(
                        "Chưa cài tự khởi động nền khi bật máy tính",
                        "Startup logon task is not registered yet",
                    )
                    .to_string(),
                )
            }
        },
    );

    push_timed(
        &mut checks,
        "power",
        lang.tr("Chế độ ngủ khi cắm điện", "AC Sleep Policy"),
        || match system_check::get_ac_sleep_seconds() {
            Some(0) => (
                CheckStatus::Pass,
                lang.tr("Đã tắt tự ngủ khi cắm điện (0s)", "AC sleep disabled (0s)")
                    .to_string(),
            ),
            Some(s) => (
                CheckStatus::Warn,
                match lang {
                    Lang::Vi => format!("Máy tự ngủ sau {} phút ({}s) khi cắm điện", s / 60, s),
                    Lang::En => format!("PC sleeps after {} min ({}s) on AC power", s / 60, s),
                },
            ),
            None => (
                CheckStatus::Warn,
                lang.tr("Không đọc được cấu hình nguồn", "Could not read powercfg settings")
                    .to_string(),
            ),
        },
    );

    push_timed(&mut checks, "git", "Git CLI", || match agy::discover_git_executable() {
        Some(git_path) => match win::run_hidden_cmd(&git_path, &["--version"], None, std::time::Duration::from_secs(5)) {
            Ok(r) if r.success() => (CheckStatus::Pass, r.first_line()),
            _ => (CheckStatus::Pass, git_path),
        },
        None => (
            CheckStatus::Warn,
            lang.tr(
                "Chưa thấy Git trên máy (bấm Thiết lập tự động để cài)",
                "Git not found (click One-Click Setup to install)",
            )
            .to_string(),
        ),
    });

    let providers: Vec<ProviderStatus> = ProviderId::ALL
        .iter()
        .map(|id| probe_provider_sync(*id, cfg, true, false))
        .collect();

    PreflightSummary {
        checks,
        network: net_snap,
        agy_executable: agy_exe,
        agent_running,
        lan_urls,
        tailscale_urls,
        install_dir: inst_dir.to_string_lossy().to_string(),
        webview2_version,
        providers,
    }
}

pub async fn run_acp_smoke_check(agy_exe: &str, cwd: &Path) -> CheckItem {
    let start = Instant::now();
    match acp::test_acp_lifecycle(agy_exe, cwd).await {
        Ok((detail, ms)) => CheckItem {
            id: "acp_lifecycle".to_string(),
            name: "ACP JSON-RPC (initialize + session/new + cancel)".to_string(),
            status: CheckStatus::Pass,
            detail,
            duration_ms: ms,
        },
        Err(err) => CheckItem {
            id: "acp_lifecycle".to_string(),
            name: "ACP JSON-RPC (initialize + session/new + cancel)".to_string(),
            status: CheckStatus::Fail,
            detail: err,
            duration_ms: start.elapsed().as_millis(),
        },
    }
}
