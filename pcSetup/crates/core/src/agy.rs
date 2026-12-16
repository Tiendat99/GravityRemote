use std::env;
use std::path::{Path, PathBuf};
use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::win::{
    find_executable, read_process_path_from_registry, run_hidden_cmd, run_hidden_cmd_with_env,
    run_hidden_powershell, CmdResult,
};

pub const AGY_INSTALL_PS: &str = "try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 -bor 3072 } catch { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 }; irm https://antigravity.google/cli/install.ps1 | iex";
pub const AGY_DISABLE_AUTO_UPDATE_ENV: (&str, &str) = ("AGY_CLI_DISABLE_AUTO_UPDATE", "1");
pub const AGY_QUIET_ENVS: [(&str, &str); 3] = [
    ("AGY_CLI_DISABLE_AUTO_UPDATE", "1"),
    ("ANTIGRAVITY_DISABLE_TELEMETRY", "1"),
    ("DO_NOT_TRACK", "1"),
];

fn run_agy_hidden(agy_exe: &str, args: &[&str], timeout: Duration) -> Result<CmdResult, String> {
    let neutral_cwd = env::temp_dir();
    run_hidden_cmd_with_env(
        agy_exe,
        args,
        Some(&neutral_cwd),
        &AGY_QUIET_ENVS,
        timeout,
    )
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModelInfo {
    pub id: String,
    pub name: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UsageResponse {
    pub cached_at: String,
    pub parsed: Option<serde_json::Value>,
    pub raw_text: String,
}

pub fn discover_agy_executable() -> Option<String> {
    if let Some(found) = find_executable("agy") {
        return Some(found);
    }

    let mut candidates = Vec::new();
    if let Ok(local) = env::var("LOCALAPPDATA") {
        candidates.push(PathBuf::from(&local).join("agy").join("bin").join("agy.exe"));
        candidates.push(PathBuf::from(&local).join("Programs").join("agy").join("agy.exe"));
    }
    if let Ok(profile) = env::var("USERPROFILE") {
        candidates.push(PathBuf::from(&profile).join(".local").join("bin").join("agy.exe"));
    }
    if let Ok(appdata) = env::var("APPDATA") {
        candidates.push(PathBuf::from(&appdata).join("npm").join("agy.cmd"));
    }

    // Also inspect latest User + Machine PATH from registry so freshly installed tools
    // are discovered immediately without restarting the setup process.
    if let Some(reg_path) = read_process_path_from_registry() {
        for dir in reg_path.split(';') {
            let trimmed = dir.trim().trim_matches('"');
            if trimmed.is_empty() {
                continue;
            }
            let base = PathBuf::from(trimmed);
            candidates.push(base.join("agy.exe"));
            candidates.push(base.join("agy.cmd"));
        }
    }

    for p in candidates {
        if p.is_file() {
            return Some(p.to_string_lossy().to_string());
        }
    }
    None
}

pub fn discover_git_executable() -> Option<String> {
    if let Some(found) = find_executable("git.exe") {
        return Some(found);
    }
    let mut candidates = Vec::new();
    if let Ok(pf) = env::var("ProgramFiles") {
        candidates.push(PathBuf::from(&pf).join("Git").join("cmd").join("git.exe"));
    }
    if let Ok(local) = env::var("LOCALAPPDATA") {
        candidates.push(PathBuf::from(&local).join("Programs").join("Git").join("cmd").join("git.exe"));
    }
    if let Some(reg_path) = read_process_path_from_registry() {
        for dir in reg_path.split(';') {
            let trimmed = dir.trim().trim_matches('"');
            if !trimmed.is_empty() {
                candidates.push(PathBuf::from(trimmed).join("git.exe"));
            }
        }
    }
    for p in candidates {
        if p.is_file() {
            return Some(p.to_string_lossy().to_string());
        }
    }
    None
}

pub fn install_git_via_winget() -> Result<String, String> {
    if let Some(existing) = discover_git_executable() {
        return Ok(existing);
    }
    if find_executable("winget.exe").is_none() {
        return Err("winget.exe is not available on this Windows installation".to_string());
    }
    let res = run_hidden_cmd(
        "winget.exe",
        &[
            "install",
            "--id",
            "Git.Git",
            "-e",
            "--source",
            "winget",
            "--accept-source-agreements",
            "--accept-package-agreements",
            "--silent",
        ],
        None,
        Duration::from_secs(240),
    )?;
    if !res.success() {
        return Err(format!(
            "winget Git.Git install failed (exit {}): {}",
            res.code,
            res.first_line()
        ));
    }
    discover_git_executable()
        .ok_or_else(|| "Git installer finished but git.exe was not found on disk".to_string())
}

pub fn ensure_agy_dir_in_user_path(agy_exe: &str) -> Result<bool, String> {
    let parent = Path::new(agy_exe)
        .parent()
        .ok_or_else(|| "Invalid agy path".to_string())?;
    let dir_str = parent.to_string_lossy().to_string();
    let escaped = dir_str.replace('\'', "''");
    let script = format!(
        "$target = '{}'; \
         $cur = [Environment]::GetEnvironmentVariable('Path', 'User'); \
         $parts = @(); if ($cur) {{ $parts = $cur -split ';' | Where-Object {{ $_ -ne '' }} }}; \
         $exists = $parts | Where-Object {{ $_.TrimEnd('\\').ToLowerInvariant() -eq $target.TrimEnd('\\').ToLowerInvariant() }}; \
         if (-not $exists) {{ \
           $next = (($parts + $target) -join ';'); \
           [Environment]::SetEnvironmentVariable('Path', $next, 'User'); \
           Write-Output 'ADDED' \
         }} else {{ Write-Output 'EXISTS' }}",
        escaped
    );
    let res = run_hidden_powershell(&script, Duration::from_secs(10))?;
    if res.success() {
        Ok(res.stdout.contains("ADDED"))
    } else {
        Err(format!("Failed updating User PATH: {}", res.first_line()))
    }
}

pub fn install_agy_cli() -> Result<String, String> {
    let res = run_hidden_powershell(AGY_INSTALL_PS, Duration::from_secs(180))?;
    if !res.success() {
        return Err(format!(
            "agy install failed (exit {}): {}",
            res.code,
            res.first_line()
        ));
    }
    let exe = discover_agy_executable()
        .ok_or_else(|| "Installer succeeded but agy.exe was not found on disk".to_string())?;
    let _ = ensure_agy_dir_in_user_path(&exe);
    Ok(exe)
}

pub fn agy_version(agy_exe: &str) -> Result<String, String> {
    let res = run_agy_hidden(agy_exe, &["--version"], Duration::from_secs(10))?;
    if res.success() {
        Ok(res.first_line())
    } else {
        Err(format!("agy --version failed: {}", res.first_line()))
    }
}

pub fn agy_acp_help_ok(agy_exe: &str) -> Result<(), String> {
    let res = run_agy_hidden(agy_exe, &["acp", "--help"], Duration::from_secs(10))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("agy acp --help failed: {}", res.first_line()))
    }
}

/// Runs `agy models` and parses tab-separated `<id>\t<display_name>` lines.
pub fn fetch_models(agy_exe: &str) -> Result<Vec<ModelInfo>, String> {
    let res = run_agy_hidden(agy_exe, &["models"], Duration::from_secs(25))?;
    if !res.success() {
        let combined = format!("{} {}", res.stdout, res.stderr);
        return Err(format!("agy models failed (exit {}): {}", res.code, combined.trim()));
    }
    let mut models = Vec::new();
    for line in res.stdout.lines() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        if let Some((id, name)) = trimmed.split_once('\t') {
            models.push(ModelInfo {
                id: id.trim().to_string(),
                name: name.trim().to_string(),
            });
        } else {
            models.push(ModelInfo {
                id: trimmed.to_string(),
                name: trimmed.to_string(),
            });
        }
    }
    if models.is_empty() {
        return Err("agy models returned no models (may require login)".to_string());
    }
    Ok(models)
}

/// Parses `agy usage --json` across all 3 known envelope shapes:
/// 1) `{"command": {"data": ...}}`
/// 2) `{"data": ...}` or `{"usage": ...}`
/// 3) Direct root object containing `groups` / `buckets` / `quotas`
pub fn parse_agy_usage_envelope(raw: &str) -> Option<serde_json::Value> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return None;
    }
    let v: serde_json::Value = serde_json::from_str(trimmed).ok()?;
    if let Some(data) = v.get("command").and_then(|c| c.get("data")) {
        if !data.is_null() {
            return Some(data.clone());
        }
    }
    if let Some(data) = v.get("data").or_else(|| v.get("usage")) {
        if data.is_object() || data.is_array() {
            return Some(data.clone());
        }
    }
    if v.get("groups").is_some()
        || v.get("buckets").is_some()
        || v.get("quotas").is_some()
        || v.is_object()
    {
        return Some(v);
    }
    None
}

/// Runs lightweight `agy usage --json` (zero agent/MCP/hooks startup) and extracts `command.data`.
/// Falls back to legacy `agy --print /usage --output-format json` only if `usage --json` fails.
pub fn fetch_usage(agy_exe: &str) -> Result<UsageResponse, String> {
    let res = match run_agy_hidden(agy_exe, &["usage", "--json"], Duration::from_secs(15)) {
        Ok(r) if r.success() && !r.stdout.trim().is_empty() => r,
        _ => run_agy_hidden(
            agy_exe,
            &["--print", "/usage", "--output-format", "json"],
            Duration::from_secs(25),
        )?,
    };
    if !res.success() {
        return Err(format!("agy usage failed: {}", res.first_line()));
    }

    let raw_trimmed = res.stdout.trim();
    let parsed_doc: Option<serde_json::Value> = serde_json::from_str(raw_trimmed).ok();
    let parsed_usage = parse_agy_usage_envelope(raw_trimmed);
    let raw_text = parsed_doc
        .as_ref()
        .and_then(|v| v.get("response").and_then(|r| r.as_str()).map(|s| s.to_string()))
        .unwrap_or_else(|| raw_trimmed.to_string());

    Ok(UsageResponse {
        cached_at: chrono::Utc::now().to_rfc3339(),
        parsed: parsed_usage,
        raw_text,
    })
}

/// Launches `agy acp --login` interactively so the user can authenticate in their browser.
pub fn run_agy_login(agy_exe: &str) -> Result<(), String> {
    let status = crate::win::build_hidden_command(agy_exe, &["acp", "--login"], None)
        .status()
        .map_err(|e| format!("Failed launching `agy acp --login`: {}", e))?;
    if status.success() {
        Ok(())
    } else {
        Err(format!("`agy acp --login` exited with code {:?}", status.code()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_usage_json_shape() {
        let sample = r#"{"status":"SUCCESS","response":"Gemini Models\t32%","command":{"name":"usage","data":{"groups":[{"name":"Gemini Models","buckets":[]}]}}}"#;
        let doc: serde_json::Value = serde_json::from_str(sample).unwrap();
        let data = doc.get("command").and_then(|c| c.get("data")).unwrap();
        assert!(data.get("groups").is_some());
    }

    #[test]
    fn test_agy_install_script_sets_tls12() {
        assert!(AGY_INSTALL_PS.contains("Tls12"));
        assert!(AGY_INSTALL_PS.contains("https://antigravity.google/cli/install.ps1"));
    }

    #[test]
    fn test_ec80_parse_agy_usage_three_envelope_layers() {
        let l1 = r#"{"command":{"data":{"groups":[{"name":"Gemini","buckets":[]}]}}}"#;
        let l2 = r#"{"data":{"groups":[{"name":"Pro","buckets":[]}]}}"#;
        let l3 = r#"{"groups":[{"name":"Flash","buckets":[]}]}"#;
        assert!(parse_agy_usage_envelope(l1).unwrap().get("groups").is_some());
        assert!(parse_agy_usage_envelope(l2).unwrap().get("groups").is_some());
        assert!(parse_agy_usage_envelope(l3).unwrap().get("groups").is_some());
    }
}
