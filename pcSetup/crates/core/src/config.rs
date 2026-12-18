use std::collections::{HashMap, HashSet};
use std::env;
use std::fs;
use std::path::{Path, PathBuf};

use rand::Rng;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::providers::{default_provider, ProviderId, ProvidersConfig};
use crate::win::{atomic_write_bytes, clean_windows_path};

pub const DEFAULT_PORT: u16 = 8765;

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
pub struct ManagedProjectConfig {
    pub id: String,
    pub path: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub default_model: Option<String>,
    #[serde(default)]
    pub default_mode: Option<String>,
    #[serde(default)]
    pub default_provider: Option<ProviderId>,
    #[serde(default)]
    pub pinned: bool,
    #[serde(default)]
    pub linked_project_ids: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RemoteConfig {
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default = "default_true")]
    pub allow_lan: bool,
    #[serde(default = "default_relay_mode")]
    pub relay_mode: String,
    #[serde(default)]
    pub custom_relay_url: Option<String>,
    #[serde(default = "default_true")]
    pub notify_on_remote_connect: bool,
    #[serde(default)]
    pub remote_paused: bool,
}

fn default_relay_mode() -> String {
    "default".to_string()
}

impl Default for RemoteConfig {
    fn default() -> Self {
        Self {
            enabled: true,
            allow_lan: true,
            relay_mode: default_relay_mode(),
            custom_relay_url: None,
            notify_on_remote_connect: true,
            remote_paused: false,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BridgeConfig {
    #[serde(default = "default_host")]
    pub host: String,
    #[serde(default = "default_port")]
    pub port: u16,
    #[serde(default)]
    pub pairing_pin: String,
    #[serde(default = "default_ttl")]
    pub token_ttl_hours: u64,
    #[serde(default = "default_allowed_roots")]
    pub allowed_roots: Vec<String>,
    #[serde(default)]
    pub managed_projects: Vec<ManagedProjectConfig>,
    #[serde(default)]
    pub hidden_project_ids: Vec<String>,
    #[serde(default = "default_mode")]
    pub default_mode: String,
    #[serde(default = "default_model")]
    pub default_model: String,
    #[serde(default = "default_approval_timeout")]
    pub approval_timeout_seconds: u64,
    #[serde(default = "default_replay_size")]
    pub replay_buffer_size: usize,
    #[serde(default = "default_usage_cache")]
    pub usage_cache_seconds: u64,
    #[serde(default = "default_agy_exe")]
    pub agy_executable: String,
    #[serde(default = "default_true")]
    pub auto_start: bool,
    #[serde(default)]
    pub keep_awake: bool,
    #[serde(default = "default_language")]
    pub language: String,
    #[serde(default = "default_true")]
    pub gaming_mode_auto: bool,
    #[serde(default)]
    pub gaming_mode_manual: bool,
    #[serde(default = "default_idle_session_timeout_minutes")]
    pub idle_session_timeout_minutes: u64,
    #[serde(default = "default_max_live_acp_sessions", alias = "max_live_sessions")]
    pub max_live_acp_sessions: usize,
    #[serde(default = "default_provider")]
    pub default_provider: ProviderId,
    #[serde(default)]
    pub providers: ProvidersConfig,
    #[serde(default)]
    pub remote: RemoteConfig,
    #[serde(default)]
    pub legacy_lan_pin_enabled: bool,
    #[serde(default)]
    pub approved_mcp_configs: HashMap<String, String>,
}

fn default_host() -> String {
    "0.0.0.0".to_string()
}
fn default_port() -> u16 {
    DEFAULT_PORT
}
fn default_ttl() -> u64 {
    168
}
fn default_mode() -> String {
    "default".to_string()
}
fn default_model() -> String {
    "gemini-3.8-flash-high".to_string()
}
fn default_approval_timeout() -> u64 {
    300
}
fn default_replay_size() -> usize {
    500
}
fn default_usage_cache() -> u64 {
    300
}
fn default_idle_session_timeout_minutes() -> u64 {
    10
}
fn default_max_live_acp_sessions() -> usize {
    2
}
fn default_agy_exe() -> String {
    "agy".to_string()
}
fn default_true() -> bool {
    true
}
fn default_language() -> String {
    "vi".to_string()
}

pub fn generate_pin() -> String {
    let mut rng = rand::thread_rng();
    format!("{:06}", rng.gen_range(100_000..=999_999))
}

pub fn default_allowed_roots() -> Vec<String> {
    let mut roots = Vec::new();
    let mut seen = HashSet::new();

    if let Ok(cwd) = env::current_dir() {
        let mut cur: Option<&Path> = Some(cwd.as_path());
        for _ in 0..4 {
            if let Some(dir) = cur {
                if dir.join("PLAN.md").is_file() || dir.join(".git").exists() {
                    let s = clean_windows_path(dir).to_string_lossy().to_string();
                    if seen.insert(s.to_ascii_lowercase()) {
                        roots.push(s);
                    }
                    break;
                }
                cur = dir.parent();
            }
        }
    }

    if roots.is_empty() {
        if let Ok(profile) = env::var("USERPROFILE") {
            let p = PathBuf::from(&profile);
            if p.is_dir() {
                roots.push(clean_windows_path(&p).to_string_lossy().to_string());
            }
        }
    }

    roots
}

impl Default for BridgeConfig {
    fn default() -> Self {
        Self {
            host: default_host(),
            port: default_port(),
            pairing_pin: String::new(),
            token_ttl_hours: default_ttl(),
            allowed_roots: default_allowed_roots(),
            managed_projects: Vec::new(),
            hidden_project_ids: Vec::new(),
            default_mode: default_mode(),
            default_model: default_model(),
            approval_timeout_seconds: default_approval_timeout(),
            replay_buffer_size: default_replay_size(),
            usage_cache_seconds: default_usage_cache(),
            agy_executable: default_agy_exe(),
            auto_start: true,
            keep_awake: false,
            language: default_language(),
            gaming_mode_auto: true,
            gaming_mode_manual: false,
            idle_session_timeout_minutes: default_idle_session_timeout_minutes(),
            max_live_acp_sessions: default_max_live_acp_sessions(),
            default_provider: default_provider(),
            providers: ProvidersConfig::default(),
            remote: RemoteConfig::default(),
            legacy_lan_pin_enabled: false,
            approved_mcp_configs: HashMap::new(),
        }
    }
}

impl BridgeConfig {
    /// Synchronizes legacy `agy_executable` with `providers.antigravity.executable`
    /// while preserving 100% backward compatibility with v1.x configs.
    pub fn sync_provider_compat(&mut self) {
        if let Some(ref exe) = self.providers.antigravity.executable {
            if !exe.trim().is_empty() {
                self.agy_executable = exe.trim().to_string();
            }
        } else if !self.agy_executable.trim().is_empty() && self.agy_executable.trim() != "agy" {
            self.providers.antigravity.executable = Some(self.agy_executable.trim().to_string());
        }
    }
}

/// Returns the directory containing the currently running executable (Portable root).
pub fn portable_root_dir() -> PathBuf {
    if let Ok(exe) = env::current_exe() {
        if let Some(parent) = exe.parent() {
            return clean_windows_path(parent);
        }
    }
    env::current_dir()
        .map(|p| clean_windows_path(&p))
        .unwrap_or_else(|_| env::temp_dir().join("GravityRemote"))
}

/// Returns the canonical Portable executable path (`GravityRemote.exe` if present next to current exe).
pub fn portable_exe_path() -> PathBuf {
    let root = portable_root_dir();
    let canonical = root.join("GravityRemote.exe");
    if canonical.is_file() {
        return canonical;
    }
    env::current_exe()
        .map(|p| clean_windows_path(&p))
        .unwrap_or(canonical)
}

pub fn install_dir() -> PathBuf {
    portable_root_dir()
}

pub fn installed_agent_exe() -> PathBuf {
    portable_exe_path()
}

pub fn app_data_dir() -> PathBuf {
    if let Ok(override_dir) = env::var("GRAVITY_REMOTE_DATA_DIR") {
        let trimmed = override_dir.trim();
        if !trimmed.is_empty() {
            return clean_windows_path(Path::new(trimmed));
        }
    }
    if cfg!(test) {
        return env::temp_dir().join("GravityRemoteTestData");
    }
    if let Ok(exe) = env::current_exe() {
        let low = exe.to_string_lossy().to_ascii_lowercase();
        if low.contains("\\target\\debug\\deps\\")
            || low.contains("\\target\\release\\deps\\")
            || low.contains("/target/debug/deps/")
            || low.contains("/target/release/deps/")
        {
            return env::temp_dir().join("GravityRemoteTestData");
        }
    }
    portable_root_dir().join("data")
}

pub fn logs_dir() -> PathBuf {
    app_data_dir().join("logs")
}

pub fn host_status_file_path() -> PathBuf {
    app_data_dir().join("host_status.json")
}

pub fn history_index_db_path() -> PathBuf {
    app_data_dir().join("history_index.db")
}

pub fn updates_data_dir() -> PathBuf {
    app_data_dir().join("updates")
}

pub fn config_file_path() -> PathBuf {
    app_data_dir().join("config.json")
}

pub fn tokens_file_path() -> PathBuf {
    app_data_dir().join("tokens.json")
}

pub fn tokens_dpapi_file_path() -> PathBuf {
    app_data_dir().join("tokens.dpapi")
}

pub fn pc_identity_file_path() -> PathBuf {
    app_data_dir().join("pc_identity.dpapi")
}

pub fn vapid_file_path() -> PathBuf {
    app_data_dir().join("vapid.json")
}

pub fn push_subscriptions_file_path() -> PathBuf {
    app_data_dir().join("push_subscriptions.dpapi")
}

pub fn audit_log_file_path() -> PathBuf {
    logs_dir().join("audit.jsonl")
}

/// Checks whether the Portable root/data directory is writable and not running directly
/// inside a temporary ZIP viewer extraction folder (`EC-103`).
pub fn check_portable_write_access() -> Result<(), String> {
    let root = portable_root_dir();
    let root_low = root.to_string_lossy().to_ascii_lowercase();
    if root_low.contains("\\temp\\rar$")
        || root_low.contains("\\temp\\7z")
        || root_low.contains("\\temp\\temp1_")
        || root_low.contains("\\temp\\wz")
    {
        return Err(format!(
            "Bạn đang chạy trực tiếp trong trình xem file nén tạm ({}). Vui lòng giải nén toàn bộ thư mục ZIP sang thư mục có quyền ghi (ví dụ D:\\GravityRemote) rồi mở lại.",
            root.display()
        ));
    }

    let data_dir = app_data_dir();
    fs::create_dir_all(&data_dir).map_err(|e| {
        format!(
            "Không thể tạo thư mục dữ liệu Portable tại {} ({}). Hãy giải nén sang thư mục không yêu cầu quyền Admin (như D:\\GravityRemote hoặc Desktop).",
            data_dir.display(),
            e
        )
    })?;
    let probe = data_dir.join(format!(".write_probe_{}.tmp", std::process::id()));
    fs::write(&probe, b"ok").map_err(|e| {
        format!(
            "Thư mục Portable tại {} bị chặn quyền ghi ({}). Hãy dời thư mục sang D:\\GravityRemote hoặc Desktop.",
            data_dir.display(),
            e
        )
    })?;
    let _ = fs::remove_file(&probe);
    Ok(())
}

/// Returns the legacy `%LOCALAPPDATA%\GravityRemote` directory if it differs from `app_data_dir()`.
pub fn legacy_localappdata_data_dir() -> Option<PathBuf> {
    let local = env::var("LOCALAPPDATA").ok()?;
    let legacy = clean_windows_path(&PathBuf::from(local).join("GravityRemote"));
    let current = clean_windows_path(&app_data_dir());
    if legacy.to_string_lossy().eq_ignore_ascii_case(&current.to_string_lossy()) {
        None
    } else {
        Some(legacy)
    }
}

/// Returns true if legacy `%LOCALAPPDATA%\GravityRemote\config.json` exists and Portable `data/config.json` does not (`EC-116`).
pub fn has_legacy_data_to_migrate() -> bool {
    if config_file_path().is_file() {
        return false;
    }
    legacy_localappdata_data_dir()
        .map(|d| d.join("config.json").is_file())
        .unwrap_or(false)
}

fn copy_dir_recursive(src: &Path, dst: &Path) -> Result<usize, String> {
    if !src.is_dir() {
        return Ok(0);
    }
    fs::create_dir_all(dst).map_err(|e| format!("Failed creating {}: {}", dst.display(), e))?;
    let mut count = 0usize;
    let Ok(entries) = fs::read_dir(src) else {
        return Ok(0);
    };
    for entry in entries.flatten() {
        let p = entry.path();
        let target = dst.join(entry.file_name());
        if p.is_dir() {
            count += copy_dir_recursive(&p, &target)?;
        } else if p.is_file() && !target.exists() && fs::copy(&p, &target).is_ok() {
            count += 1;
        }
    }
    Ok(count)
}

/// Non-destructive 1-click migration from legacy `%LOCALAPPDATA%\GravityRemote` to Portable `data/` (`EC-116`).
pub fn migrate_legacy_data_to_portable() -> Result<usize, String> {
    let Some(legacy) = legacy_localappdata_data_dir() else {
        return Ok(0);
    };
    if !legacy.is_dir() {
        return Ok(0);
    }
    let data = app_data_dir();
    fs::create_dir_all(&data).map_err(|e| format!("Failed creating data dir: {}", e))?;

    let mut copied = 0usize;
    for file_name in [
        "config.json",
        "pc_identity.dpapi",
        "tokens.dpapi",
        "tokens.json",
        "push_subscriptions.dpapi",
        "vapid.json",
        "schedules.json",
        "search_cursors.json",
        "quota_snapshots.json",
        "stats_checkpoint.json",
    ] {
        let src = legacy.join(file_name);
        let dst = data.join(file_name);
        if src.is_file() && !dst.exists() {
            fs::copy(&src, &dst)
                .map_err(|e| format!("Failed copying {}: {}", src.display(), e))?;
            copied += 1;
        }
    }
    for dir_name in ["sessions", "timelines", "attachments"] {
        copied += copy_dir_recursive(&legacy.join(dir_name), &data.join(dir_name))?;
    }
    Ok(copied)
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct HostStatusSnapshot {
    pub schema_version: u32,
    pub app_version: String,
    pub pid: u32,
    pub portable_dir: String,
    pub lan_port: u16,
    #[serde(default)]
    pub lan_ips: Vec<String>,
    pub pc_node_id: String,
    pub focus_mode: bool,
    #[serde(default)]
    pub black_overlay_active: bool,
    pub running_sessions_count: usize,
    #[serde(default)]
    pub providers_summary: Vec<String>,
    pub last_update_status: String,
    pub started_at: String,
    pub updated_at: String,
    pub stopped_cleanly: bool,
}

pub fn write_host_status_atomic(status: &HostStatusSnapshot) -> Result<PathBuf, String> {
    let path = host_status_file_path();
    let json = serde_json::to_string_pretty(status)
        .map_err(|e| format!("Failed serializing host_status.json: {}", e))?;
    atomic_write_bytes(&path, json.as_bytes())
        .map_err(|e| format!("Failed writing host_status.json: {}", e))?;
    Ok(path)
}

pub fn sessions_dir() -> PathBuf {
    app_data_dir().join("sessions")
}

pub fn worktrees_dir() -> PathBuf {
    app_data_dir().join("worktrees")
}

pub fn timelines_dir() -> PathBuf {
    app_data_dir().join("timelines")
}

pub fn quota_snapshots_file_path() -> PathBuf {
    app_data_dir().join("quota_snapshots.json")
}

pub fn stats_checkpoint_file_path() -> PathBuf {
    app_data_dir().join("stats_checkpoint.json")
}

pub fn attachments_dir(session_id: &str) -> PathBuf {
    let safe_id: String = session_id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
        .collect();
    app_data_dir().join("attachments").join(safe_id)
}

pub fn normalize_windows_path_str(raw: &str) -> String {
    let trimmed = raw.trim();
    let stripped_slash = if trimmed.starts_with('/')
        && trimmed.as_bytes().get(2) == Some(&b':')
        && trimmed.as_bytes().get(1).map(|c| c.is_ascii_alphabetic()).unwrap_or(false)
    {
        &trimmed[1..]
    } else {
        trimmed
    };
    let p = clean_windows_path(Path::new(stripped_slash));
    let mut s = p.to_string_lossy().replace('/', "\\");
    while s.len() > 3 && s.ends_with('\\') {
        s.pop();
    }
    s
}

pub fn load_or_default_config() -> BridgeConfig {
    let path = config_file_path();
    if let Ok(raw) = fs::read_to_string(&path) {
        if let Ok(cfg) = serde_json::from_str::<BridgeConfig>(&raw) {
            return cfg;
        }
    }
    BridgeConfig::default()
}

pub fn save_config(cfg: &BridgeConfig) -> Result<PathBuf, String> {
    let path = config_file_path();
    let json = serde_json::to_string_pretty(cfg)
        .map_err(|e| format!("Failed serializing config: {}", e))?;
    atomic_write_bytes(&path, json.as_bytes())
        .map_err(|e| format!("Failed committing config.json: {}", e))?;
    Ok(path)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectInfo {
    pub id: String,
    pub name: String,
    pub path: String,
    pub is_git: bool,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub is_managed: bool,
    #[serde(default)]
    pub pinned: bool,
    #[serde(default)]
    pub default_model: Option<String>,
    #[serde(default)]
    pub default_mode: Option<String>,
    #[serde(default)]
    pub default_provider: Option<ProviderId>,
}

pub fn project_id_for_path(path: &Path) -> String {
    let norm = clean_windows_path(path).to_string_lossy().to_ascii_lowercase();
    let mut hasher = Sha256::new();
    hasher.update(norm.as_bytes());
    let digest = hex::encode(hasher.finalize());
    digest[..12].to_string()
}

/// Discovers valid project directories inside `allowed_roots` (each root itself + direct children).
pub fn discover_projects(allowed_roots: &[String]) -> Vec<ProjectInfo> {
    let mut results = Vec::new();
    let mut seen = HashSet::new();

    for root_str in allowed_roots {
        let root_path = PathBuf::from(root_str);
        if !root_path.is_dir() {
            continue;
        }
        let canon_root = fs::canonicalize(&root_path)
            .map(|p| clean_windows_path(&p))
            .unwrap_or(root_path);

        push_project_if_new(&canon_root, "root", false, &mut seen, &mut results);

        if let Ok(entries) = fs::read_dir(&canon_root) {
            for entry in entries.flatten() {
                let p = entry.path();
                if p.is_dir() {
                    let name = p.file_name().and_then(|n| n.to_str()).unwrap_or("");
                    if name.starts_with('.') || name == "node_modules" || name == "target" {
                        continue;
                    }
                    // Include subdirectories that look like projects (.git, Cargo.toml, package.json, PLAN.md, pyproject.toml)
                    if p.join(".git").exists()
                        || p.join("Cargo.toml").is_file()
                        || p.join("package.json").is_file()
                        || p.join("pyproject.toml").is_file()
                        || p.join("PLAN.md").is_file()
                    {
                        let canon_child = fs::canonicalize(&p)
                            .map(|c| clean_windows_path(&c))
                            .unwrap_or(p);
                        push_project_if_new(&canon_child, "discovered", false, &mut seen, &mut results);
                    }
                }
            }
        }
    }

    results
}

pub fn discover_projects_with_config(cfg: &BridgeConfig) -> Vec<ProjectInfo> {
    let hidden: HashSet<&str> = cfg.hidden_project_ids.iter().map(|s| s.as_str()).collect();
    let mut by_id: std::collections::HashMap<String, ProjectInfo> = std::collections::HashMap::new();
    let mut order: Vec<String> = Vec::new();

    for mp in &cfg.managed_projects {
        let p = PathBuf::from(&mp.path);
        if !p.is_dir() {
            continue;
        }
        let canon = fs::canonicalize(&p)
            .map(|c| clean_windows_path(&c))
            .unwrap_or(p);
        let id = project_id_for_path(&canon);
        if hidden.contains(id.as_str()) {
            continue;
        }
        let fallback_name = canon
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or(&mp.path)
            .to_string();
        let display_name = if mp.name.trim().is_empty() {
            fallback_name
        } else {
            mp.name.trim().to_string()
        };
        let info = ProjectInfo {
            id: id.clone(),
            name: display_name,
            path: canon.to_string_lossy().to_string(),
            is_git: canon.join(".git").exists(),
            source: if mp.source.is_empty() {
                "custom".to_string()
            } else {
                mp.source.clone()
            },
            is_managed: true,
            pinned: mp.pinned,
            default_model: mp.default_model.clone(),
            default_mode: mp.default_mode.clone(),
            default_provider: mp.default_provider,
        };
        if !by_id.contains_key(&id) {
            order.push(id.clone());
        }
        by_id.insert(id, info);
    }

    for mut proj in discover_projects(&cfg.allowed_roots) {
        if hidden.contains(proj.id.as_str()) {
            continue;
        }
        if let Some(existing) = by_id.get_mut(&proj.id) {
            existing.is_git = proj.is_git;
        } else {
            proj.is_managed = cfg
                .allowed_roots
                .iter()
                .any(|r| normalize_windows_path_str(r).eq_ignore_ascii_case(&proj.path));
            order.push(proj.id.clone());
            by_id.insert(proj.id.clone(), proj);
        }
    }

    let mut out: Vec<ProjectInfo> = order
        .into_iter()
        .filter_map(|id| by_id.remove(&id))
        .collect();
    out.sort_by(|a, b| {
        b.pinned
            .cmp(&a.pinned)
            .then_with(|| b.is_managed.cmp(&a.is_managed))
            .then_with(|| a.name.to_ascii_lowercase().cmp(&b.name.to_ascii_lowercase()))
    });
    out
}

fn push_project_if_new(
    dir: &Path,
    source: &str,
    is_managed: bool,
    seen: &mut HashSet<String>,
    out: &mut Vec<ProjectInfo>,
) {
    let path_str = dir.to_string_lossy().to_string();
    if !seen.insert(path_str.to_ascii_lowercase()) {
        return;
    }
    let name = dir
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or(&path_str)
        .to_string();
    let is_git = dir.join(".git").exists();
    out.push(ProjectInfo {
        id: project_id_for_path(dir),
        name,
        path: path_str,
        is_git,
        source: source.to_string(),
        is_managed,
        pinned: false,
        default_model: None,
        default_mode: None,
        default_provider: None,
    });
}

pub fn validate_and_normalize_project_dir(
    raw_path: &str,
    create_if_missing: bool,
) -> Result<PathBuf, String> {
    let trimmed = raw_path.trim();
    if trimmed.is_empty() || trimmed.contains('\0') {
        return Err("Đường dẫn project không được để trống".to_string());
    }
    if trimmed.contains("..") {
        return Err("Path traversal ('..') is forbidden".to_string());
    }
    let normalized = normalize_windows_path_str(trimmed);
    let p = PathBuf::from(&normalized);
    if !p.is_absolute() {
        return Err("Cần nhập đường dẫn tuyệt đối trên PC (ví dụ E:\\Projects\\MyApp)".to_string());
    }
    if p.parent().is_none() {
        return Err("Không thể chọn toàn bộ ổ đĩa gốc làm một project".to_string());
    }
    if !p.exists() {
        if create_if_missing {
            fs::create_dir_all(&p)
                .map_err(|e| format!("Không tạo được thư mục '{}': {}", p.display(), e))?;
        } else {
            return Err(format!("Thư mục không tồn tại trên PC: {}", p.display()));
        }
    }
    if !p.is_dir() {
        return Err(format!("Đường dẫn không phải thư mục: {}", p.display()));
    }
    let canon = fs::canonicalize(&p)
        .map(|c| clean_windows_path(&c))
        .unwrap_or(p);
    Ok(canon)
}

#[allow(clippy::too_many_arguments)]
pub fn add_or_update_managed_project(
    cfg: &mut BridgeConfig,
    raw_path: &str,
    custom_name: Option<&str>,
    source: &str,
    default_model: Option<String>,
    default_mode: Option<String>,
    pinned: Option<bool>,
    create_if_missing: bool,
) -> Result<ProjectInfo, String> {
    let canon = validate_and_normalize_project_dir(raw_path, create_if_missing)?;
    let path_str = canon.to_string_lossy().to_string();
    let id = project_id_for_path(&canon);

    if !cfg
        .allowed_roots
        .iter()
        .any(|r| normalize_windows_path_str(r).eq_ignore_ascii_case(&path_str))
    {
        cfg.allowed_roots.push(path_str.clone());
    }
    cfg.hidden_project_ids.retain(|h| h != &id);

    let fallback_name = canon
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or(&path_str)
        .to_string();
    let cleaned_name = custom_name
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string);
    let cleaned_model = default_model.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
    let cleaned_mode = default_mode.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());

    if let Some(existing) = cfg
        .managed_projects
        .iter_mut()
        .find(|m| m.id == id || normalize_windows_path_str(&m.path).eq_ignore_ascii_case(&path_str))
    {
        existing.id = id.clone();
        existing.path = path_str.clone();
        if let Some(n) = cleaned_name {
            existing.name = n;
        } else if existing.name.trim().is_empty() {
            existing.name = fallback_name;
        }
        if !source.trim().is_empty() {
            existing.source = source.trim().to_string();
        }
        if cleaned_model.is_some() {
            existing.default_model = cleaned_model;
        }
        if cleaned_mode.is_some() {
            existing.default_mode = cleaned_mode;
        }
        if let Some(pin) = pinned {
            existing.pinned = pin;
        }
    } else {
        cfg.managed_projects.push(ManagedProjectConfig {
            id: id.clone(),
            path: path_str,
            name: cleaned_name.unwrap_or(fallback_name),
            source: if source.trim().is_empty() {
                "custom".to_string()
            } else {
                source.trim().to_string()
            },
            default_model: cleaned_model,
            default_mode: cleaned_mode,
            default_provider: None,
            pinned: pinned.unwrap_or(false),
            linked_project_ids: Vec::new(),
        });
    }

    discover_projects_with_config(cfg)
        .into_iter()
        .find(|p| p.id == id)
        .ok_or_else(|| "Không thể đọc lại project vừa thêm".to_string())
}

pub fn edit_managed_project(
    cfg: &mut BridgeConfig,
    id_or_path: &str,
    new_name: Option<&str>,
    new_path: Option<&str>,
    default_model: Option<Option<String>>,
    default_mode: Option<Option<String>>,
    pinned: Option<bool>,
) -> Result<ProjectInfo, String> {
    let cur = resolve_project_with_config(cfg, id_or_path)?;
    let old_id = cur.id.clone();
    let old_path = cur.path.clone();

    let final_canon = if let Some(np) = new_path.map(str::trim).filter(|s| !s.is_empty()) {
        let canon = validate_and_normalize_project_dir(np, false)?;
        let np_str = canon.to_string_lossy().to_string();
        if !np_str.eq_ignore_ascii_case(&old_path) {
            cfg.allowed_roots
                .retain(|r| !normalize_windows_path_str(r).eq_ignore_ascii_case(&old_path));
            if !cfg
                .allowed_roots
                .iter()
                .any(|r| normalize_windows_path_str(r).eq_ignore_ascii_case(&np_str))
            {
                cfg.allowed_roots.push(np_str);
            }
        }
        canon
    } else {
        PathBuf::from(&old_path)
    };

    let final_path = final_canon.to_string_lossy().to_string();
    let final_id = project_id_for_path(&final_canon);
    cfg.hidden_project_ids.retain(|h| h != &old_id && h != &final_id);

    let fallback_name = final_canon
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or(&final_path)
        .to_string();

    if let Some(existing) = cfg
        .managed_projects
        .iter_mut()
        .find(|m| m.id == old_id || normalize_windows_path_str(&m.path).eq_ignore_ascii_case(&old_path))
    {
        existing.id = final_id.clone();
        existing.path = final_path;
        if let Some(n) = new_name {
            let trimmed = n.trim();
            existing.name = if trimmed.is_empty() {
                fallback_name
            } else {
                trimmed.to_string()
            };
        }
        if let Some(m) = default_model {
            existing.default_model = m.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
        }
        if let Some(md) = default_mode {
            existing.default_mode = md.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
        }
        if let Some(pin) = pinned {
            existing.pinned = pin;
        }
    } else {
        let name = new_name
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(str::to_string)
            .unwrap_or_else(|| cur.name.clone());
        cfg.managed_projects.push(ManagedProjectConfig {
            id: final_id.clone(),
            path: final_path,
            name,
            source: if cur.source.is_empty() {
                "root".to_string()
            } else {
                cur.source.clone()
            },
            default_model: default_model
                .unwrap_or(cur.default_model)
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty()),
            default_mode: default_mode
                .unwrap_or(cur.default_mode)
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty()),
            default_provider: cur.default_provider,
            pinned: pinned.unwrap_or(cur.pinned),
            linked_project_ids: Vec::new(),
        });
    }

    discover_projects_with_config(cfg)
        .into_iter()
        .find(|p| p.id == final_id)
        .ok_or_else(|| "Không tìm thấy project sau khi cập nhật".to_string())
}

pub fn remove_managed_project(cfg: &mut BridgeConfig, id_or_path: &str) -> Result<String, String> {
    let proj = resolve_project_with_config(cfg, id_or_path)?;
    cfg.managed_projects
        .retain(|m| m.id != proj.id && !normalize_windows_path_str(&m.path).eq_ignore_ascii_case(&proj.path));
    cfg.allowed_roots
        .retain(|r| !normalize_windows_path_str(r).eq_ignore_ascii_case(&proj.path));

    // If still discovered under a parent allowed_root, hide it explicitly.
    if discover_projects(&cfg.allowed_roots).iter().any(|p| p.id == proj.id)
        && !cfg.hidden_project_ids.contains(&proj.id)
    {
        cfg.hidden_project_ids.push(proj.id.clone());
    }
    Ok(proj.id)
}

pub fn resolve_project_with_config(
    cfg: &BridgeConfig,
    id_or_path: &str,
) -> Result<ProjectInfo, String> {
    if id_or_path.contains("..") {
        return Err("Path traversal ('..') is forbidden".to_string());
    }
    let projects = discover_projects_with_config(cfg);
    if let Some(found) = projects.into_iter().find(|p| p.id == id_or_path) {
        return Ok(found);
    }
    resolve_project_by_id_or_path(&cfg.allowed_roots, id_or_path)
}

/// Resolves a project ID or safe path strictly inside `allowed_roots`, preventing path traversal.
pub fn resolve_project_by_id_or_path(
    allowed_roots: &[String],
    id_or_path: &str,
) -> Result<ProjectInfo, String> {
    if id_or_path.contains("..") {
        return Err("Path traversal ('..') is forbidden".to_string());
    }
    let projects = discover_projects(allowed_roots);
    if let Some(found) = projects.into_iter().find(|p| p.id == id_or_path) {
        return Ok(found);
    }

    let candidate = Path::new(id_or_path);
    if !candidate.is_dir() {
        return Err(format!("Unknown project '{}'", id_or_path));
    }
    let canon_cand = fs::canonicalize(candidate)
        .map(|p| clean_windows_path(&p))
        .map_err(|e| format!("Invalid path '{}': {}", id_or_path, e))?;

    for root in allowed_roots {
        let rp = Path::new(root);
        if !rp.is_dir() {
            continue;
        }
        let canon_root = fs::canonicalize(rp)
            .map(|p| clean_windows_path(&p))
            .unwrap_or_else(|_| rp.to_path_buf());
        if canon_cand.starts_with(&canon_root) {
            return Ok(ProjectInfo {
                id: project_id_for_path(&canon_cand),
                name: canon_cand
                    .file_name()
                    .and_then(|n| n.to_str())
                    .unwrap_or(id_or_path)
                    .to_string(),
                path: canon_cand.to_string_lossy().to_string(),
                is_git: canon_cand.join(".git").exists(),
                source: "root".to_string(),
                is_managed: false,
                pinned: false,
                default_model: None,
                default_mode: None,
                default_provider: None,
            });
        }
    }

    Err("Project path is outside allowed_roots".to_string())
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectFileEntry {
    pub path: String,
    pub name: String,
    pub is_dir: bool,
    pub size: u64,
}

pub fn list_project_tree(project_dir: &Path, max_entries: usize) -> Vec<ProjectFileEntry> {
    let mut entries = Vec::new();
    let canon_root = fs::canonicalize(project_dir)
        .map(|p| clean_windows_path(&p))
        .unwrap_or_else(|_| project_dir.to_path_buf());
    walk_project_tree(&canon_root, &canon_root, max_entries, 0, &mut entries);
    entries.sort_by(|a, b| a.path.cmp(&b.path));
    entries
}

fn walk_project_tree(
    root: &Path,
    dir: &Path,
    max_entries: usize,
    depth: usize,
    out: &mut Vec<ProjectFileEntry>,
) {
    if out.len() >= max_entries || depth > 8 {
        return;
    }
    let Ok(read) = fs::read_dir(dir) else {
        return;
    };
    for item in read.flatten() {
        if out.len() >= max_entries {
            break;
        }
        let path = item.path();
        let name = item.file_name().to_string_lossy().to_string();
        if name.starts_with(".git")
            || name == "target"
            || name == "node_modules"
            || name == "build"
            || name == ".gradle"
            || name.ends_with(".WebView2")
        {
            continue;
        }
        let Ok(meta) = item.metadata() else {
            continue;
        };
        let Ok(rel) = path.strip_prefix(root) else {
            continue;
        };
        let rel_str = rel.to_string_lossy().replace('\\', "/");
        if rel_str.is_empty() {
            continue;
        }
        if meta.is_dir() {
            walk_project_tree(root, &path, max_entries, depth + 1, out);
        } else if meta.is_file() {
            out.push(ProjectFileEntry {
                path: rel_str,
                name,
                is_dir: false,
                size: meta.len(),
            });
        }
    }
}

fn validate_rel_project_path(rel_path: &str) -> Result<String, String> {
    if rel_path.contains('\0') || rel_path.contains("..") {
        return Err("Invalid file path ('..' is forbidden)".to_string());
    }
    let clean_rel = rel_path.trim().trim_start_matches(['/', '\\']);
    if clean_rel.is_empty() || Path::new(clean_rel).is_absolute() {
        return Err("Relative file path inside project is required".to_string());
    }
    Ok(clean_rel.to_string())
}

fn resolve_safe_file_inside_project(
    proj: ProjectInfo,
    clean_rel: &str,
) -> Result<(ProjectInfo, PathBuf), String> {
    let root_canon = fs::canonicalize(&proj.path)
        .map(|p| clean_windows_path(&p))
        .map_err(|e| format!("Invalid project root: {}", e))?;
    let candidate = root_canon.join(clean_rel.replace('/', std::path::MAIN_SEPARATOR_STR));
    let file_canon = fs::canonicalize(&candidate)
        .map(|p| clean_windows_path(&p))
        .map_err(|_| format!("File not found: {}", clean_rel))?;
    if !file_canon.starts_with(&root_canon) || !file_canon.is_file() {
        return Err("File path escapes project root".to_string());
    }
    Ok((proj, file_canon))
}

pub fn resolve_safe_project_file(
    allowed_roots: &[String],
    project_id: &str,
    rel_path: &str,
) -> Result<(ProjectInfo, PathBuf), String> {
    let clean_rel = validate_rel_project_path(rel_path)?;
    let proj = resolve_project_by_id_or_path(allowed_roots, project_id)?;
    resolve_safe_file_inside_project(proj, &clean_rel)
}

pub fn resolve_safe_project_file_with_config(
    cfg: &BridgeConfig,
    project_id: &str,
    rel_path: &str,
) -> Result<(ProjectInfo, PathBuf), String> {
    let clean_rel = validate_rel_project_path(rel_path)?;
    let proj = resolve_project_with_config(cfg, project_id)?;
    resolve_safe_file_inside_project(proj, &clean_rel)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiscoveredSkill {
    pub name: String,
    pub description: String,
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiscoveredMcpServer {
    pub name: String,
    pub enabled: bool,
}

pub fn discover_antigravity_capabilities(
    project_dir: Option<&Path>,
) -> (Vec<DiscoveredSkill>, Vec<DiscoveredMcpServer>, bool) {
    let mut skills = Vec::new();
    let mut seen_skills = HashSet::new();

    let mut skill_dirs: Vec<(&str, PathBuf)> = Vec::new();
    if let Some(proj) = project_dir {
        skill_dirs.push(("project", proj.join(".gemini").join("skills")));
        skill_dirs.push(("project", proj.join(".agents").join("skills")));
    }
    if let Ok(profile) = env::var("USERPROFILE") {
        let home = PathBuf::from(profile);
        skill_dirs.push(("user", home.join(".gemini").join("config").join("skills")));
        skill_dirs.push(("user", home.join(".gemini").join("antigravity").join("skills")));
    }

    for (source, base) in skill_dirs {
        let Ok(entries) = fs::read_dir(&base) else {
            continue;
        };
        for entry in entries.flatten() {
            let dir = entry.path();
            let skill_md = dir.join("SKILL.md");
            if !dir.is_dir() || !skill_md.is_file() {
                continue;
            }
            let dir_name = dir.file_name().and_then(|n| n.to_str()).unwrap_or("").to_string();
            let (parsed_name, desc) = parse_skill_frontmatter(&skill_md, &dir_name);
            let key = parsed_name.to_ascii_lowercase();
            if seen_skills.insert(key) {
                skills.push(DiscoveredSkill {
                    name: parsed_name,
                    description: desc,
                    source: source.to_string(),
                });
            }
        }
    }
    skills.sort_by(|a, b| a.name.cmp(&b.name));

    let mut mcps = Vec::new();
    if let Ok(profile) = env::var("USERPROFILE") {
        let mcp_cfg = PathBuf::from(profile)
            .join(".gemini")
            .join("antigravity")
            .join("mcp_config.json");
        if let Ok(raw) = fs::read_to_string(&mcp_cfg) {
            if let Ok(doc) = serde_json::from_str::<serde_json::Value>(&raw) {
                if let Some(obj) = doc.get("mcpServers").and_then(|v| v.as_object()) {
                    for (name, cfg) in obj {
                        let disabled = cfg.get("disabled").and_then(|v| v.as_bool()).unwrap_or(false);
                        mcps.push(DiscoveredMcpServer {
                            name: name.clone(),
                            enabled: !disabled,
                        });
                    }
                }
            }
        }
    }
    mcps.sort_by(|a, b| a.name.cmp(&b.name));

    let has_agents_md = project_dir
        .map(|p| p.join("AGENTS.md").is_file() || p.join(".gemini").join("GEMINI.md").is_file())
        .unwrap_or(false);

    (skills, mcps, has_agents_md)
}

fn parse_skill_frontmatter(path: &Path, fallback_name: &str) -> (String, String) {
    let Ok(raw) = fs::read_to_string(path) else {
        return (fallback_name.to_string(), String::new());
    };
    let mut name = fallback_name.to_string();
    let mut desc = String::new();
    let mut lines = raw.lines();
    if lines.next().map(|l| l.trim() == "---").unwrap_or(false) {
        for line in lines {
            let t = line.trim();
            if t == "---" {
                break;
            }
            if let Some(rest) = t.strip_prefix("name:") {
                let v = rest.trim().trim_matches('"').trim_matches('\'');
                if !v.is_empty() {
                    name = v.to_string();
                }
            } else if let Some(rest) = t.strip_prefix("description:") {
                let v = rest.trim().trim_matches('"').trim_matches('\'');
                if !v.is_empty() && v != ">" && v != "|" {
                    desc = v.to_string();
                }
            }
        }
    }
    (name, desc)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_pin_format() {
        for _ in 0..20 {
            let pin = generate_pin();
            assert_eq!(pin.len(), 6);
            assert!(pin.chars().all(|c| c.is_ascii_digit()));
        }
    }

    #[test]
    fn test_rejects_path_traversal() {
        let tmp = env::temp_dir();
        let allowed = vec![tmp.to_string_lossy().to_string()];
        let res = resolve_project_by_id_or_path(&allowed, "..\\Windows\\System32");
        assert!(res.is_err());
    }

    #[test]
    fn test_normalize_windows_path_and_safe_file_rejects_traversal() {
        assert_eq!(
            normalize_windows_path_str("/D:/remote-antigravity/"),
            "D:\\remote-antigravity"
        );
        let tmp = env::temp_dir();
        let proj_dir = tmp.join(format!("gr_safe_file_test_{}", std::process::id()));
        let _ = fs::create_dir_all(&proj_dir);
        let allowed = vec![proj_dir.to_string_lossy().to_string()];
        let proj_id = project_id_for_path(&proj_dir);
        let err = resolve_safe_project_file(&allowed, &proj_id, "../secret.txt");
        assert!(err.is_err());
        let _ = fs::remove_dir_all(&proj_dir);
    }

    #[test]
    fn test_add_edit_remove_managed_project() {
        let base = env::temp_dir().join(format!("gr_proj_mgr_{}", std::process::id()));
        let sub = base.join("DemoApp");
        let _ = fs::create_dir_all(&sub);

        let mut cfg = BridgeConfig::default();
        cfg.allowed_roots.clear();

        let added = add_or_update_managed_project(
            &mut cfg,
            &sub.to_string_lossy(),
            Some("My Demo"),
            "desktop",
            Some("gemini-4-hydrogen-high".to_string()),
            Some("plan".to_string()),
            Some(true),
            false,
        )
        .unwrap();
        assert_eq!(added.name, "My Demo");
        assert_eq!(added.source, "desktop");
        assert!(added.pinned);
        assert_eq!(added.default_mode.as_deref(), Some("plan"));

        let edited = edit_managed_project(
            &mut cfg,
            &added.id,
            Some("Renamed Demo"),
            None,
            None,
            Some(Some("auto".to_string())),
            Some(false),
        )
        .unwrap();
        assert_eq!(edited.name, "Renamed Demo");
        assert!(!edited.pinned);
        assert_eq!(edited.default_mode.as_deref(), Some("auto"));

        let removed_id = remove_managed_project(&mut cfg, &edited.id).unwrap();
        assert_eq!(removed_id, edited.id);
        assert!(discover_projects_with_config(&cfg).iter().all(|p| p.id != edited.id));

        let _ = fs::remove_dir_all(&base);
    }

    #[test]
    fn test_config_language_defaults_to_vi_for_legacy_json() {
        let legacy = r#"{"port":8765,"pairing_pin":"123456"}"#;
        let cfg: BridgeConfig = serde_json::from_str(legacy).unwrap();
        assert_eq!(cfg.language, "vi");
        assert_eq!(cfg.port, 8765);
        assert_eq!(cfg.default_provider, ProviderId::Antigravity);
        assert!(cfg.providers.antigravity.enabled);
        assert!(cfg.providers.claude_code.enabled);
        assert!(cfg.providers.codex.enabled);
        assert_eq!(cfg.max_live_acp_sessions, 2);

        let v2_alias = r#"{"port":8765,"max_live_sessions":4,"default_provider":"claude_code"}"#;
        let cfg2: BridgeConfig = serde_json::from_str(v2_alias).unwrap();
        assert_eq!(cfg2.max_live_acp_sessions, 4);
        assert_eq!(cfg2.default_provider, ProviderId::ClaudeCode);
    }

    #[test]
    fn test_resolve_safe_project_file_with_config_respects_hidden_projects() {
        let base = env::temp_dir().join(format!("gr_cfg_file_test_{}", std::process::id()));
        let proj = base.join("App");
        let _ = fs::create_dir_all(&proj);
        let sample = proj.join("hello.txt");
        fs::write(&sample, b"hi").unwrap();

        let mut cfg = BridgeConfig::default();
        cfg.allowed_roots.clear();
        let added = add_or_update_managed_project(
            &mut cfg,
            &proj.to_string_lossy(),
            None,
            "custom",
            None,
            None,
            None,
            false,
        )
        .unwrap();

        assert!(resolve_safe_project_file_with_config(&cfg, &added.id, "hello.txt").is_ok());
        assert!(resolve_safe_project_file_with_config(&cfg, &added.id, "../hello.txt").is_err());

        remove_managed_project(&mut cfg, &added.id).unwrap();
        assert!(resolve_safe_project_file_with_config(&cfg, &added.id, "hello.txt").is_err());

        let _ = fs::remove_dir_all(&base);
    }

    #[test]
    fn test_host_status_snapshot_atomic_write() {
        let dir = env::temp_dir().join(format!("gr_host_status_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let target = dir.join("host_status.json");
        let snap = HostStatusSnapshot {
            schema_version: 1,
            app_version: "2.5.0".to_string(),
            pid: std::process::id(),
            portable_dir: dir.to_string_lossy().to_string(),
            lan_port: 8765,
            lan_ips: vec!["192.168.1.50".to_string()],
            pc_node_id: "node123".to_string(),
            focus_mode: true,
            black_overlay_active: false,
            running_sessions_count: 1,
            providers_summary: vec!["antigravity:ready".to_string()],
            last_update_status: "idle".to_string(),
            started_at: "2026-12-18T00:00:00Z".to_string(),
            updated_at: "2026-12-18T00:01:00Z".to_string(),
            stopped_cleanly: false,
        };
        let bytes = serde_json::to_vec_pretty(&snap).unwrap();
        atomic_write_bytes(&target, &bytes).unwrap();
        let parsed: HostStatusSnapshot =
            serde_json::from_slice(&fs::read(&target).unwrap()).unwrap();
        assert_eq!(parsed.app_version, "2.5.0");
        assert!(parsed.focus_mode);
        assert!(!parsed.stopped_cleanly);
        let _ = fs::remove_dir_all(&dir);
    }
}
