use std::path::Path;
use std::time::Instant;

use serde::{Deserialize, Serialize};

use crate::acp;
use crate::agy;
use crate::config::{app_data_dir, install_dir, BridgeConfig};
use crate::network::{self, NetworkSnapshot};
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

pub fn run_preflight_checks(cfg: &BridgeConfig) -> PreflightSummary {
    let mut checks = Vec::new();

    push_timed(&mut checks, "os", "Hệ điều hành Windows", || {
        match system_check::check_windows_os() {
            Ok(info) => (CheckStatus::Pass, info),
            Err(e) => (CheckStatus::Fail, e),
        }
    });

    let inst_dir = install_dir();
    let data_dir = app_data_dir();
    push_timed(&mut checks, "disk", "Dung lượng & Quyền ghi", || {
        match system_check::check_disk_and_write_access(&inst_dir)
            .and_then(|_| system_check::check_disk_and_write_access(&data_dir))
        {
            Ok(mb) => (
                CheckStatus::Pass,
                format!("Còn trống {} MB; ghi tốt vào {}", mb, inst_dir.display()),
            ),
            Err(e) => (CheckStatus::Fail, e),
        }
    });

    push_timed(&mut checks, "roots", "Thư mục Workspace (allowed_roots)", || {
        if cfg.allowed_roots.is_empty() {
            return (
                CheckStatus::Warn,
                "Chưa cấu hình allowed_roots (hãy thêm ít nhất 1 thư mục dự án)".to_string(),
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
                format!("{} thư mục hợp lệ", cfg.allowed_roots.len()),
            )
        } else {
            (
                CheckStatus::Warn,
                format!("Không tìm thấy thư mục: {:?}", missing),
            )
        }
    });

    let webview2_version = system_check::check_webview2_installed();
    push_timed(&mut checks, "webview2", "Edge WebView2 Runtime", || {
        match &webview2_version {
            Some(v) => (CheckStatus::Pass, format!("Phiên bản {}", v)),
            None => (
                CheckStatus::Warn,
                "Không thấy WebView2 Runtime; Setup tự dùng chế độ CLI/Browser fallback".to_string(),
            ),
        }
    });

    let agy_exe = agy::discover_agy_executable();
    push_timed(&mut checks, "agy_bin", "Antigravity CLI (`agy`)", || {
        match &agy_exe {
            Some(path) => match agy::agy_version(path) {
                Ok(ver) => match agy::agy_acp_help_ok(path) {
                    Ok(()) => (CheckStatus::Pass, format!("v{} ({})", ver, path)),
                    Err(e) => (CheckStatus::Warn, format!("v{} nhưng ACP cảnh báo: {}", ver, e)),
                },
                Err(e) => (CheckStatus::Fail, e),
            },
            None => (
                CheckStatus::Fail,
                "Chưa cài `agy`. Bấm 'Cài / Cập nhật agy CLI' hoặc chạy install.ps1".to_string(),
            ),
        }
    });

    push_timed(&mut checks, "agy_auth", "Đăng nhập & Danh sách Model", || {
        match &agy_exe {
            Some(path) => match agy::fetch_models(path) {
                Ok(models) => (
                    CheckStatus::Pass,
                    format!("Đã xác thực Google ({} models khả dụng)", models.len()),
                ),
                Err(e) => (
                    CheckStatus::Fail,
                    format!("Cần đăng nhập Google (`agy acp --login`): {}", e),
                ),
            },
            None => (CheckStatus::Skip, "Bỏ qua vì chưa có `agy`".to_string()),
        }
    });

    push_timed(&mut checks, "agy_usage", "Kiểm tra Quota (`/usage`)", || {
        match &agy_exe {
            Some(path) => match agy::fetch_usage(path) {
                Ok(u) => (
                    CheckStatus::Pass,
                    if u.parsed.is_some() {
                        "Đọc được JSON usage quota".to_string()
                    } else {
                        "Đọc được usage text fallback".to_string()
                    },
                ),
                Err(e) => (CheckStatus::Warn, e),
            },
            None => (CheckStatus::Skip, "Bỏ qua vì chưa có `agy`".to_string()),
        }
    });

    let net_snap = network::inspect_network(cfg.port).ok();
    let mut lan_urls = Vec::new();
    let mut tailscale_urls = Vec::new();

    if let Some(ref ns) = net_snap {
        lan_urls = ns.lan_urls(cfg.port);
        tailscale_urls = ns.tailscale_urls(cfg.port);

        push_timed(&mut checks, "lan_ip", "Địa chỉ IP LAN / Tailscale", || {
            if lan_urls.is_empty() && tailscale_urls.is_empty() {
                (
                    CheckStatus::Warn,
                    "Chưa thấy IP LAN hoặc Tailscale hoạt động".to_string(),
                )
            } else {
                let mut all = lan_urls.clone();
                all.extend(tailscale_urls.clone());
                (CheckStatus::Pass, all.join(" | "))
            }
        });

        push_timed(&mut checks, "net_profile", "Windows Network Profile", || {
            let pub_idx = ns.public_lan_indices();
            if pub_idx.is_empty() {
                (
                    CheckStatus::Pass,
                    "Adapter mạng vật lý đang ở chế độ Private/Domain".to_string(),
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
                    format!(
                        "Mạng đang để Public (sẽ chặn kết nối từ điện thoại): {}",
                        names.join(", ")
                    ),
                )
            }
        });

        push_timed(&mut checks, "firewall", "Windows Firewall (Private-only)", || {
            if ns.firewall_private_ok && !ns.firewall_public_allowed {
                (CheckStatus::Pass, ns.firewall_detail.clone())
            } else {
                (
                    CheckStatus::Warn,
                    format!("Cần cấu hình mở {}/TCP chỉ trên Private ({})", cfg.port, ns.firewall_detail),
                )
            }
        });
    } else {
        push_timed(&mut checks, "network", "Kiểm tra mạng & Firewall", || {
            (CheckStatus::Warn, "Không truy vấn được trạng thái mạng Windows".to_string())
        });
    }

    let agent_running = startup::is_agent_process_running();
    push_timed(&mut checks, "port", "Cổng kết nối & Listener", || {
        if agent_running {
            (
                CheckStatus::Pass,
                format!("GravityRemoteAgent đang chạy ngầm trên port {}", cfg.port),
            )
        } else if let Some(ref ns) = net_snap {
            if let Some(ref pid) = ns.port_in_use_pid {
                (
                    CheckStatus::Fail,
                    format!("Port {}/TCP đang bị tiến trình PID {} chiếm dụng", cfg.port, pid),
                )
            } else if let Err(e) = network::can_bind_port(cfg.port) {
                (CheckStatus::Fail, e)
            } else {
                (
                    CheckStatus::Pass,
                    format!("Port {}/TCP sẵn sàng để bind 0.0.0.0", cfg.port),
                )
            }
        } else {
            match network::can_bind_port(cfg.port) {
                Ok(()) => (CheckStatus::Pass, format!("Port {}/TCP rảnh", cfg.port)),
                Err(e) => (CheckStatus::Fail, e),
            }
        }
    });

    push_timed(&mut checks, "startup", "Tự khởi động khi bật PC", || {
        if startup::is_startup_task_registered() {
            (
                CheckStatus::Pass,
                format!("Đã đăng ký Task Scheduler '{}'", startup::TASK_NAME),
            )
        } else {
            (
                CheckStatus::Warn,
                "Chưa cài Task tự khởi động nền khi bật PC".to_string(),
            )
        }
    });

    push_timed(&mut checks, "power", "Chế độ Sleep nguồn AC", || {
        match system_check::get_ac_sleep_seconds() {
            Some(0) => (CheckStatus::Pass, "Đã tắt Sleep khi cắm điện (0s)".to_string()),
            Some(s) => (
                CheckStatus::Warn,
                format!("PC tự Sleep sau {} phút ({}s) khi cắm điện", s / 60, s),
            ),
            None => (CheckStatus::Warn, "Không đọc được cấu hình powercfg".to_string()),
        }
    });

    push_timed(&mut checks, "git", "Git CLI (cho Diff Viewer)", || {
        match win::run_hidden_cmd("git.exe", &["--version"], None, std::time::Duration::from_secs(5)) {
            Ok(r) if r.success() => (CheckStatus::Pass, r.first_line()),
            _ => (CheckStatus::Warn, "Không thấy git trong PATH (tab Diff cần git)".to_string()),
        }
    });

    PreflightSummary {
        checks,
        network: net_snap,
        agy_executable: agy_exe,
        agent_running,
        lan_urls,
        tailscale_urls,
        install_dir: inst_dir.to_string_lossy().to_string(),
        webview2_version,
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
