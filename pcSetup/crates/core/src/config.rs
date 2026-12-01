use std::collections::HashSet;
use std::env;
use std::fs;
use std::path::{Path, PathBuf};

use rand::Rng;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::win::clean_windows_path;

pub const DEFAULT_PORT: u16 = 8765;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BridgeConfig {
    #[serde(default = "default_host")]
    pub host: String,
    #[serde(default = "default_port")]
    pub port: u16,
    #[serde(default = "generate_pin")]
    pub pairing_pin: String,
    #[serde(default = "default_ttl")]
    pub token_ttl_hours: u64,
    #[serde(default = "default_allowed_roots")]
    pub allowed_roots: Vec<String>,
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
    60
}
fn default_agy_exe() -> String {
    "agy".to_string()
}
fn default_true() -> bool {
    true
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
            pairing_pin: generate_pin(),
            token_ttl_hours: default_ttl(),
            allowed_roots: default_allowed_roots(),
            default_mode: default_mode(),
            default_model: default_model(),
            approval_timeout_seconds: default_approval_timeout(),
            replay_buffer_size: default_replay_size(),
            usage_cache_seconds: default_usage_cache(),
            agy_executable: default_agy_exe(),
            auto_start: true,
            keep_awake: false,
        }
    }
}

pub fn install_dir() -> PathBuf {
    if let Ok(local) = env::var("LOCALAPPDATA") {
        PathBuf::from(local).join("Programs").join("GravityRemote")
    } else {
        env::temp_dir().join("GravityRemote")
    }
}

pub fn installed_agent_exe() -> PathBuf {
    install_dir().join("GravityRemoteAgent.exe")
}

pub fn app_data_dir() -> PathBuf {
    if let Ok(local) = env::var("LOCALAPPDATA") {
        PathBuf::from(local).join("GravityRemote")
    } else {
        env::temp_dir().join("GravityRemoteData")
    }
}

pub fn config_file_path() -> PathBuf {
    app_data_dir().join("config.json")
}

pub fn tokens_file_path() -> PathBuf {
    app_data_dir().join("tokens.json")
}

pub fn sessions_dir() -> PathBuf {
    app_data_dir().join("sessions")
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
    if let Some(parent) = path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("Failed creating config dir: {}", e))?;
    }
    let json = serde_json::to_string_pretty(cfg)
        .map_err(|e| format!("Failed serializing config: {}", e))?;
    let tmp = path.with_extension("json.tmp");
    fs::write(&tmp, &json).map_err(|e| format!("Failed writing temp config: {}", e))?;
    fs::rename(&tmp, &path).map_err(|e| format!("Failed committing config.json: {}", e))?;
    Ok(path)
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectInfo {
    pub id: String,
    pub name: String,
    pub path: String,
    pub is_git: bool,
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

        push_project_if_new(&canon_root, &mut seen, &mut results);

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
                        push_project_if_new(&canon_child, &mut seen, &mut results);
                    }
                }
            }
        }
    }

    results
}

fn push_project_if_new(dir: &Path, seen: &mut HashSet<String>, out: &mut Vec<ProjectInfo>) {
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
    });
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

pub fn resolve_safe_project_file(
    allowed_roots: &[String],
    project_id: &str,
    rel_path: &str,
) -> Result<(ProjectInfo, PathBuf), String> {
    if rel_path.contains('\0') || rel_path.contains("..") {
        return Err("Invalid file path ('..' is forbidden)".to_string());
    }
    let clean_rel = rel_path.trim().trim_start_matches(['/', '\\']);
    if clean_rel.is_empty() || Path::new(clean_rel).is_absolute() {
        return Err("Relative file path inside project is required".to_string());
    }
    let proj = resolve_project_by_id_or_path(allowed_roots, project_id)?;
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
}
