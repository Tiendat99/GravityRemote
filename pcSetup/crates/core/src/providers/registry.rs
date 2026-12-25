use std::collections::HashMap;
use std::env;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant};

use crate::agy::{self, AGY_QUIET_ENVS};
use crate::config::BridgeConfig;
use crate::providers::antigravity::AntigravityDriver;
use crate::providers::claude::ClaudeCodeDriver;
use crate::providers::codex::CodexDriver;
use crate::providers::{
    ProviderAuthKind, ProviderAuthState, ProviderCapabilities, ProviderId, ProviderStatus,
};
use crate::updater::SemVer;
use crate::win::{read_fresh_windows_path_entries, run_hidden_cmd_with_env};

pub fn default_capabilities_for(id: ProviderId) -> ProviderCapabilities {
    match id {
        ProviderId::Antigravity => AntigravityDriver::capabilities_static(),
        ProviderId::ClaudeCode => ClaudeCodeDriver::capabilities_static(),
        ProviderId::Codex => CodexDriver::capabilities_static(),
    }
}

fn candidate_binary_names(id: ProviderId) -> &'static [&'static str] {
    match id {
        ProviderId::Antigravity => &["agy.exe", "agy.cmd", "agy.bat"],
        ProviderId::ClaudeCode => &["claude.exe", "claude.cmd", "claude.bat"],
        ProviderId::Codex => &["codex.exe", "codex.cmd", "codex.bat"],
    }
}

fn well_known_install_dirs(id: ProviderId) -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    let user_profile = env::var("USERPROFILE").ok().map(PathBuf::from);
    let local_app = env::var("LOCALAPPDATA").ok().map(PathBuf::from);
    let app_data = env::var("APPDATA").ok().map(PathBuf::from);

    match id {
        ProviderId::Antigravity => {
            if let Some(ref l) = local_app {
                dirs.push(l.join("agy").join("bin"));
                dirs.push(l.join("Programs").join("agy"));
                dirs.push(l.join("Programs").join("antigravity").join("bin"));
                dirs.push(l.join("Programs").join("Antigravity").join("bin"));
            }
            if let Some(ref u) = user_profile {
                dirs.push(u.join(".local").join("bin"));
                dirs.push(u.join(".agy").join("bin"));
            }
            if let Some(ref a) = app_data {
                dirs.push(a.join("npm"));
            }
        }
        ProviderId::ClaudeCode => {
            if let Some(ref u) = user_profile {
                dirs.push(u.join(".local").join("bin"));
            }
            if let Some(ref l) = local_app {
                dirs.push(l.join("Programs").join("claude"));
                dirs.push(l.join("Programs").join("claude-code"));
                dirs.push(l.join("AnthropicClaude"));
            }
            if let Some(ref a) = app_data {
                dirs.push(a.join("npm"));
            }
        }
        ProviderId::Codex => {
            if let Some(ref a) = app_data {
                dirs.push(a.join("npm"));
            }
            if let Some(ref u) = user_profile {
                dirs.push(u.join(".local").join("bin"));
                dirs.push(u.join(".cargo").join("bin"));
            }
            if let Some(ref l) = local_app {
                dirs.push(l.join("Programs").join("codex"));
            }
        }
    }
    dirs
}

/// Discovers the executable path for a CLI provider on Windows using:
/// 1) Explicit configured override (if pointing to a real file)
/// 2) Fresh Windows Registry PATH merged with process PATH (0 subprocesses)
/// 3) Provider-specific well-known Windows install directories
pub fn discover_provider_executable(
    id: ProviderId,
    configured_override: Option<&str>,
) -> Option<String> {
    if let Some(ovr) = configured_override.map(str::trim).filter(|s| !s.is_empty()) {
        let p = Path::new(ovr);
        if p.is_file() {
            return Some(p.to_string_lossy().to_string());
        }
    }

    let names = candidate_binary_names(id);
    for dir in read_fresh_windows_path_entries() {
        for name in names {
            let candidate = dir.join(name);
            if candidate.is_file() {
                return Some(candidate.to_string_lossy().to_string());
            }
        }
    }

    for dir in well_known_install_dirs(id) {
        for name in names {
            let candidate = dir.join(name);
            if candidate.is_file() {
                return Some(candidate.to_string_lossy().to_string());
            }
        }
    }

    if id == ProviderId::Antigravity {
        return agy::discover_agy_executable();
    }

    None
}

/// Zero-cost (< 0.5ms, 0 subprocesses) local auth state inspection for a provider.
pub fn detect_auth_zero_cost(id: ProviderId) -> (ProviderAuthState, ProviderAuthKind, String) {
    let home = env::var_os("USERPROFILE")
        .or_else(|| env::var_os("HOME"))
        .map(PathBuf::from);
    detect_auth_zero_cost_in(id, home.as_deref())
}

pub(crate) fn detect_auth_zero_cost_in(
    id: ProviderId,
    home: Option<&Path>,
) -> (ProviderAuthState, ProviderAuthKind, String) {
    match id {
        ProviderId::Antigravity => {
            if let Some(h) = home {
                let gemini = h.join(".gemini");
                for sub in ["antigravity", "antigravity-cli"] {
                    let dir = gemini.join(sub);
                    if dir.join("conversation_summaries.db").is_file()
                        || dir.join("installation_id").is_file()
                        || dir.join("antigravity_state.pbtxt").is_file()
                    {
                        return (
                            ProviderAuthState::Authenticated,
                            ProviderAuthKind::LocalSession,
                            format!("Local Antigravity state ({})", sub),
                        );
                    }
                }
            }
            (
                ProviderAuthState::Unknown,
                ProviderAuthKind::None,
                "Run `agy acp --login` to verify sign-in".to_string(),
            )
        }
        ProviderId::ClaudeCode => {
            if env::var("ANTHROPIC_API_KEY")
                .map(|v| !v.trim().is_empty())
                .unwrap_or(false)
            {
                return (
                    ProviderAuthState::Authenticated,
                    ProviderAuthKind::ApiKey,
                    "ANTHROPIC_API_KEY environment variable".to_string(),
                );
            }
            if let Some(h) = home {
                let creds = h.join(".claude").join(".credentials.json");
                if creds.is_file() {
                    if let Ok(raw) = fs::read_to_string(&creds) {
                        if !raw.trim().is_empty() && raw.trim() != "{}" {
                            return (
                                ProviderAuthState::Authenticated,
                                ProviderAuthKind::OAuth,
                                "~/.claude/.credentials.json".to_string(),
                            );
                        }
                    }
                }
                let claude_json = h.join(".claude.json");
                if claude_json.is_file() {
                    if let Ok(raw) = fs::read_to_string(&claude_json) {
                        if raw.contains("oauthAccount") || raw.contains("primaryApiKey") {
                            return (
                                ProviderAuthState::Authenticated,
                                ProviderAuthKind::OAuth,
                                "~/.claude.json".to_string(),
                            );
                        }
                    }
                }
            }
            (
                ProviderAuthState::Unauthenticated,
                ProviderAuthKind::None,
                "Not logged in (`claude login` or set ANTHROPIC_API_KEY)".to_string(),
            )
        }
        ProviderId::Codex => {
            if env::var("OPENAI_API_KEY")
                .map(|v| !v.trim().is_empty())
                .unwrap_or(false)
            {
                return (
                    ProviderAuthState::Authenticated,
                    ProviderAuthKind::ApiKey,
                    "OPENAI_API_KEY environment variable".to_string(),
                );
            }
            if let Some(h) = home {
                let auth_json = h.join(".codex").join("auth.json");
                if auth_json.is_file() {
                    if let Ok(raw) = fs::read_to_string(&auth_json) {
                        if raw.contains("access_token")
                            || raw.contains("OPENAI_API_KEY")
                            || raw.contains("tokens")
                        {
                            let kind = if raw.contains("OPENAI_API_KEY") && !raw.contains("tokens") {
                                ProviderAuthKind::ApiKey
                            } else {
                                ProviderAuthKind::OAuth
                            };
                            return (
                                ProviderAuthState::Authenticated,
                                kind,
                                "~/.codex/auth.json".to_string(),
                            );
                        }
                    }
                }
            }
            (
                ProviderAuthState::Unauthenticated,
                ProviderAuthKind::None,
                "Not logged in (`codex login` or set OPENAI_API_KEY)".to_string(),
            )
        }
    }
}

pub fn extract_semver_from_output(raw: &str) -> Option<String> {
    for token in raw.split(|c: char| c.is_whitespace() || c == ',' || c == '(' || c == ')') {
        let cleaned = token
            .trim()
            .trim_end_matches(|c: char| c == '.' || c == ';' || c == ':' || c == '"' || c == '\'')
            .trim_start_matches(|c: char| c == 'v' || c == 'V' || c == '"' || c == '\'');
        if SemVer::parse(cleaned).is_ok() {
            return Some(cleaned.to_string());
        }
    }
    None
}

pub fn check_version_ok(version: Option<&str>, min_supported: &str) -> bool {
    let Some(v_raw) = version else {
        return false;
    };
    let Ok(cur) = SemVer::parse(v_raw) else {
        return true; // Non-semver build string (e.g. nightly) — don't hard-block
    };
    let Ok(min) = SemVer::parse(min_supported) else {
        return true;
    };
    cur >= min
}

fn probe_cli_version(id: ProviderId, executable: &str) -> Option<String> {
    if id == ProviderId::Antigravity {
        return agy::agy_version(executable)
            .ok()
            .map(|s| extract_semver_from_output(&s).unwrap_or(s));
    }
    let res = run_hidden_cmd_with_env(
        executable,
        &["--version"],
        None,
        &AGY_QUIET_ENVS,
        Duration::from_secs(4),
    )
    .ok()?;
    let combined = format!("{}\n{}", res.stdout, res.stderr);
    extract_semver_from_output(&combined).or_else(|| {
        combined
            .lines()
            .find(|l| !l.trim().is_empty())
            .map(|l| l.trim().to_string())
    })
}

fn probe_deep_auth(id: ProviderId, executable: &str) -> Option<(ProviderAuthState, String)> {
    match id {
        ProviderId::Antigravity => None,
        ProviderId::ClaudeCode => {
            let res = run_hidden_cmd_with_env(
                executable,
                &["auth", "status"],
                None,
                &AGY_QUIET_ENVS,
                Duration::from_secs(5),
            )
            .ok()?;
            let text = format!("{}\n{}", res.stdout, res.stderr).trim().to_string();
            let lower = text.to_ascii_lowercase();
            if res.success() && !lower.contains("not logged in") && !lower.contains("unauthenticated") {
                Some((ProviderAuthState::Authenticated, text.lines().next().unwrap_or("Authenticated").to_string()))
            } else {
                Some((ProviderAuthState::Unauthenticated, text.lines().next().unwrap_or("Not logged in").to_string()))
            }
        }
        ProviderId::Codex => {
            let res = run_hidden_cmd_with_env(
                executable,
                &["login", "status"],
                None,
                &AGY_QUIET_ENVS,
                Duration::from_secs(5),
            )
            .ok()?;
            let text = format!("{}\n{}", res.stdout, res.stderr).trim().to_string();
            let lower = text.to_ascii_lowercase();
            if res.success() && !lower.contains("not logged") && lower.contains("logged in") {
                Some((ProviderAuthState::Authenticated, text.lines().next().unwrap_or("Authenticated").to_string()))
            } else {
                Some((ProviderAuthState::Unauthenticated, text.lines().next().unwrap_or("Not logged in").to_string()))
            }
        }
    }
}

/// Probes a single provider synchronously (intended for `spawn_blocking`).
pub fn probe_provider_sync(
    id: ProviderId,
    cfg: &BridgeConfig,
    allow_subprocess: bool,
    deep_auth_probe: bool,
) -> ProviderStatus {
    let entry = cfg.providers.get(id);
    let override_exe = entry.executable.as_deref().or_else(|| {
        if id == ProviderId::Antigravity && cfg.agy_executable != "agy" {
            Some(cfg.agy_executable.as_str())
        } else {
            None
        }
    });

    let exe = discover_provider_executable(id, override_exe);
    let installed = exe.is_some();
    let min_ver = id.min_supported_version().to_string();

    let version = if allow_subprocess {
        exe.as_deref().and_then(|e| probe_cli_version(id, e))
    } else {
        None
    };

    let (mut auth_state, auth_kind, mut auth_detail) = if installed {
        detect_auth_zero_cost(id)
    } else {
        (
            ProviderAuthState::Unauthenticated,
            ProviderAuthKind::None,
            format!("{} CLI is not installed", id.display_name()),
        )
    };

    if installed && allow_subprocess && deep_auth_probe {
        if let Some(ref e) = exe {
            if let Some((deep_state, deep_detail)) = probe_deep_auth(id, e) {
                auth_state = deep_state;
                auth_detail = deep_detail;
            }
        }
    }

    let version_ok = if !installed {
        false
    } else if version.is_some() {
        check_version_ok(version.as_deref(), &min_ver)
    } else {
        true
    };

    ProviderStatus {
        id,
        display_name: id.display_name().to_string(),
        enabled: entry.enabled,
        installed,
        executable: exe,
        version,
        min_supported_version: min_ver,
        version_ok,
        auth_state,
        auth_kind,
        auth_detail,
        capabilities: default_capabilities_for(id),
        last_checked_at: chrono::Utc::now().to_rfc3339(),
        error: None,
    }
}

pub struct ProviderRegistry {
    config: Arc<RwLock<BridgeConfig>>,
    statuses: Arc<RwLock<HashMap<ProviderId, ProviderStatus>>>,
    last_refresh: Arc<Mutex<Option<Instant>>>,
    inflight: Arc<tokio::sync::Mutex<()>>,
}

impl ProviderRegistry {
    pub fn new(config: Arc<RwLock<BridgeConfig>>) -> Self {
        let initial = {
            let cfg = config.read().unwrap().clone();
            let mut map = HashMap::new();
            for id in ProviderId::ALL {
                // Fast zero-subprocess initial seed so /api/health returns < 1ms immediately on boot
                map.insert(id, probe_provider_sync(id, &cfg, false, false));
            }
            map
        };
        Self {
            config,
            statuses: Arc::new(RwLock::new(initial)),
            last_refresh: Arc::new(Mutex::new(None)),
            inflight: Arc::new(tokio::sync::Mutex::new(())),
        }
    }

    /// Returns cached provider statuses in deterministic order (`< 0.1ms`, 0 subprocesses).
    pub fn snapshot(&self) -> Vec<ProviderStatus> {
        let guard = self.statuses.read().unwrap();
        let cfg = self.config.read().unwrap();
        ProviderId::ALL
            .iter()
            .filter_map(|id| {
                guard.get(id).cloned().map(|mut st| {
                    st.enabled = cfg.providers.get(*id).enabled;
                    st
                })
            })
            .collect()
    }

    pub fn get_status(&self, id: ProviderId) -> ProviderStatus {
        let enabled = self.config.read().unwrap().providers.get(id).enabled;
        let guard = self.statuses.read().unwrap();
        if let Some(mut st) = guard.get(&id).cloned() {
            st.enabled = enabled;
            return st;
        }
        drop(guard);
        let cfg = self.config.read().unwrap().clone();
        probe_provider_sync(id, &cfg, false, false)
    }

    pub fn is_available(&self, id: ProviderId) -> bool {
        let st = self.get_status(id);
        st.enabled && st.installed
    }

    /// Pure helper that picks a vendor-neutral effective default provider (Sprint 30 / EC-125):
    /// 1) `preferred` if enabled + installed + authenticated (ready)
    /// 2) First provider that is enabled + installed + authenticated
    /// 3) `preferred` if enabled + installed
    /// 4) First provider that is enabled + installed
    /// 5) Falls back to `preferred` when no CLI is currently installed.
    pub fn resolve_effective_default_from(
        statuses: &[ProviderStatus],
        preferred: ProviderId,
    ) -> ProviderId {
        let is_ready = |st: &ProviderStatus| {
            st.enabled && st.installed && st.auth_state == ProviderAuthState::Authenticated
        };
        let is_usable = |st: &ProviderStatus| st.enabled && st.installed;

        if statuses.iter().any(|s| s.id == preferred && is_ready(s)) {
            return preferred;
        }
        if let Some(st) = statuses.iter().find(|s| is_ready(s)) {
            return st.id;
        }
        if statuses.iter().any(|s| s.id == preferred && is_usable(s)) {
            return preferred;
        }
        if let Some(st) = statuses.iter().find(|s| is_usable(s)) {
            return st.id;
        }
        preferred
    }

    /// Resolves the effective default provider from cached statuses without spawning subprocesses.
    pub fn resolve_effective_default(&self, preferred: ProviderId) -> ProviderId {
        let snap = self.snapshot();
        Self::resolve_effective_default_from(&snap, preferred)
    }

    /// Refreshes all 3 providers in parallel with singleflight deduplication.
    /// In Gaming Mode, skips subprocess version probes to preserve 0 CPU/GPU impact.
    pub async fn refresh_all(&self, gaming_mode: bool, force: bool) -> Vec<ProviderStatus> {
        if !force {
            if let Some(at) = *self.last_refresh.lock().unwrap() {
                if gaming_mode || at.elapsed() < Duration::from_secs(300) {
                    return self.snapshot();
                }
            }
        }
        let _guard = self.inflight.lock().await;
        if !force {
            if let Some(at) = *self.last_refresh.lock().unwrap() {
                if gaming_mode || at.elapsed() < Duration::from_secs(300) {
                    return self.snapshot();
                }
            }
        }

        let cfg = self.config.read().unwrap().clone();
        let allow_subproc = !gaming_mode;
        let cfg_a = cfg.clone();
        let cfg_c = cfg.clone();
        let cfg_x = cfg;

        let (a_res, c_res, x_res) = tokio::join!(
            tokio::task::spawn_blocking(move || probe_provider_sync(
                ProviderId::Antigravity,
                &cfg_a,
                allow_subproc,
                false
            )),
            tokio::task::spawn_blocking(move || probe_provider_sync(
                ProviderId::ClaudeCode,
                &cfg_c,
                allow_subproc,
                false
            )),
            tokio::task::spawn_blocking(move || probe_provider_sync(
                ProviderId::Codex,
                &cfg_x,
                allow_subproc,
                false
            )),
        );

        if let Ok(mut map) = self.statuses.write() {
            if let Ok(st) = a_res {
                map.insert(ProviderId::Antigravity, st);
            }
            if let Ok(st) = c_res {
                map.insert(ProviderId::ClaudeCode, st);
            }
            if let Ok(st) = x_res {
                map.insert(ProviderId::Codex, st);
            }
        }
        *self.last_refresh.lock().unwrap() = Some(Instant::now());
        self.snapshot()
    }

    /// Hot-plug refresh for a single provider (re-reads fresh Windows Registry PATH,
    /// checks version & optional deep auth status without restarting Agent — EC-63).
    pub async fn refresh_one(&self, id: ProviderId, deep_auth_probe: bool) -> ProviderStatus {
        let cfg = self.config.read().unwrap().clone();
        let status = tokio::task::spawn_blocking(move || {
            probe_provider_sync(id, &cfg, true, deep_auth_probe)
        })
        .await
        .unwrap_or_else(|_| {
            let cfg2 = self.config.read().unwrap().clone();
            probe_provider_sync(id, &cfg2, false, false)
        });

        if let Ok(mut map) = self.statuses.write() {
            map.insert(id, status.clone());
        }
        status
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_provider_id_parsing_and_defaults() {
        assert_eq!(ProviderId::default(), ProviderId::Antigravity);
        assert_eq!(ProviderId::from_str_loose("agy"), Some(ProviderId::Antigravity));
        assert_eq!(ProviderId::from_str_loose("claude-code"), Some(ProviderId::ClaudeCode));
        assert_eq!(ProviderId::from_str_loose("claude_code"), Some(ProviderId::ClaudeCode));
        assert_eq!(ProviderId::from_str_loose("codex"), Some(ProviderId::Codex));
        assert_eq!(ProviderId::from_str_loose("unknown_cli"), None);
    }

    #[test]
    fn test_semver_extraction_and_min_version_check() {
        assert_eq!(
            extract_semver_from_output("1.0.88 (Claude Code)"),
            Some("1.0.88".to_string())
        );
        assert_eq!(
            extract_semver_from_output("codex-cli 0.24.0"),
            Some("0.24.0".to_string())
        );
        assert!(check_version_ok(Some("1.5.1"), "1.0.0"));
        assert!(!check_version_ok(Some("0.9.0"), "1.0.0"));
        assert!(!check_version_ok(None, "1.0.0"));
    }

    #[test]
    fn test_ec43_and_ec63_partial_cli_detection_and_hotplug_override() {
        let tmp = std::env::temp_dir().join(format!("gr_prov_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(tmp.join(".claude")).unwrap();
        fs::create_dir_all(tmp.join(".codex")).unwrap();

        // Zero-cost auth detection in isolated temp home
        let (st_c0, _, _) = detect_auth_zero_cost_in(ProviderId::ClaudeCode, Some(&tmp));
        if env::var("ANTHROPIC_API_KEY").map(|v| v.trim().is_empty()).unwrap_or(true) {
            assert_eq!(st_c0, ProviderAuthState::Unauthenticated);
        }
        fs::write(tmp.join(".claude").join(".credentials.json"), r#"{"claudeAiOauth":{"accessToken":"x"}}"#).unwrap();
        let (st_c1, kind_c1, _) = detect_auth_zero_cost_in(ProviderId::ClaudeCode, Some(&tmp));
        assert_eq!(st_c1, ProviderAuthState::Authenticated);
        assert!(matches!(kind_c1, ProviderAuthKind::OAuth | ProviderAuthKind::ApiKey));

        fs::write(tmp.join(".codex").join("auth.json"), r#"{"tokens":{"access_token":"tok"}}"#).unwrap();
        let (st_x1, _, _) = detect_auth_zero_cost_in(ProviderId::Codex, Some(&tmp));
        assert_eq!(st_x1, ProviderAuthState::Authenticated);

        // Hot-plug executable override test (EC-63)
        let fake_codex = tmp.join("codex.cmd");
        let cfg = Arc::new(RwLock::new(BridgeConfig::default()));
        cfg.write().unwrap().providers.codex.executable = Some(fake_codex.to_string_lossy().to_string());
        let reg = ProviderRegistry::new(Arc::clone(&cfg));
        let before = reg.snapshot();
        assert_eq!(before.len(), 3);

        // Create binary dynamically and verify discover picks it up without restart
        fs::write(&fake_codex, "@echo off\r\necho codex-cli 0.42.0\r\n").unwrap();
        let found = discover_provider_executable(
            ProviderId::Codex,
            Some(&fake_codex.to_string_lossy()),
        );
        assert_eq!(found, Some(fake_codex.to_string_lossy().to_string()));

        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec125_effective_default_provider_resolution() {
        let make_status = |id: ProviderId, enabled: bool, installed: bool, auth: ProviderAuthState| {
            ProviderStatus {
                id,
                display_name: id.display_name().to_string(),
                enabled,
                installed,
                executable: if installed { Some("/bin/cli".to_string()) } else { None },
                version: if installed { Some("1.0.0".to_string()) } else { None },
                min_supported_version: "1.0.0".to_string(),
                version_ok: installed,
                auth_state: auth,
                auth_kind: crate::providers::ProviderAuthKind::None,
                auth_detail: String::new(),
                capabilities: default_capabilities_for(id),
                last_checked_at: String::new(),
                error: None,
            }
        };

        // 1. Preferred is missing, Claude Code is ready -> picks Claude Code
        let s1 = vec![
            make_status(ProviderId::Antigravity, true, false, ProviderAuthState::Unknown),
            make_status(ProviderId::ClaudeCode, true, true, ProviderAuthState::Authenticated),
            make_status(ProviderId::Codex, true, true, ProviderAuthState::Unauthenticated),
        ];
        assert_eq!(
            ProviderRegistry::resolve_effective_default_from(&s1, ProviderId::Antigravity),
            ProviderId::ClaudeCode
        );

        // 2. Preferred is installed but unauthenticated, Codex is authenticated -> picks Codex
        let s2 = vec![
            make_status(ProviderId::Antigravity, true, true, ProviderAuthState::Unauthenticated),
            make_status(ProviderId::ClaudeCode, false, true, ProviderAuthState::Authenticated),
            make_status(ProviderId::Codex, true, true, ProviderAuthState::Authenticated),
        ];
        assert_eq!(
            ProviderRegistry::resolve_effective_default_from(&s2, ProviderId::Antigravity),
            ProviderId::Codex
        );

        // 3. Preferred is ready -> stays on preferred
        let s3 = vec![
            make_status(ProviderId::Antigravity, true, true, ProviderAuthState::Authenticated),
            make_status(ProviderId::ClaudeCode, true, true, ProviderAuthState::Authenticated),
        ];
        assert_eq!(
            ProviderRegistry::resolve_effective_default_from(&s3, ProviderId::Antigravity),
            ProviderId::Antigravity
        );

        // 4. Nothing ready, only Codex installed & enabled -> picks Codex
        let s4 = vec![
            make_status(ProviderId::Antigravity, true, false, ProviderAuthState::Unknown),
            make_status(ProviderId::Codex, true, true, ProviderAuthState::Unauthenticated),
        ];
        assert_eq!(
            ProviderRegistry::resolve_effective_default_from(&s4, ProviderId::Antigravity),
            ProviderId::Codex
        );

        // 5. Nothing installed -> safe legacy fallback to preferred
        let s5 = vec![
            make_status(ProviderId::Antigravity, true, false, ProviderAuthState::Unknown),
        ];
        assert_eq!(
            ProviderRegistry::resolve_effective_default_from(&s5, ProviderId::Antigravity),
            ProviderId::Antigravity
        );
    }
}
