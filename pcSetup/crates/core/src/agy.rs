use std::env;
use std::path::{Path, PathBuf};
use std::time::Duration;

use serde::{Deserialize, Serialize};

use crate::win::{find_executable, run_hidden_cmd, run_hidden_powershell};

pub const AGY_INSTALL_PS: &str = "irm https://antigravity.google/cli/install.ps1 | iex";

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

    for p in candidates {
        if p.is_file() {
            return Some(p.to_string_lossy().to_string());
        }
    }
    None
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
    let res = run_hidden_cmd(agy_exe, &["--version"], None, Duration::from_secs(10))?;
    if res.success() {
        Ok(res.first_line())
    } else {
        Err(format!("agy --version failed: {}", res.first_line()))
    }
}

pub fn agy_acp_help_ok(agy_exe: &str) -> Result<(), String> {
    let res = run_hidden_cmd(agy_exe, &["acp", "--help"], None, Duration::from_secs(10))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("agy acp --help failed: {}", res.first_line()))
    }
}

/// Runs `agy models` and parses tab-separated `<id>\t<display_name>` lines.
pub fn fetch_models(agy_exe: &str) -> Result<Vec<ModelInfo>, String> {
    let res = run_hidden_cmd(agy_exe, &["models"], None, Duration::from_secs(25))?;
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

/// Runs `agy --print /usage --output-format json` and extracts `command.data` if present.
pub fn fetch_usage(agy_exe: &str) -> Result<UsageResponse, String> {
    let res = run_hidden_cmd(
        agy_exe,
        &["--print", "/usage", "--output-format", "json"],
        None,
        Duration::from_secs(25),
    )?;
    if !res.success() {
        return Err(format!("agy /usage failed: {}", res.first_line()));
    }

    let raw_trimmed = res.stdout.trim();
    let parsed_doc: Option<serde_json::Value> = serde_json::from_str(raw_trimmed).ok();
    let parsed_usage = parsed_doc.as_ref().and_then(|v| {
        v.get("command")
            .and_then(|c| c.get("data"))
            .cloned()
            .or_else(|| Some(v.clone()))
    });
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
    #[test]
    fn test_parse_usage_json_shape() {
        let sample = r#"{"status":"SUCCESS","response":"Gemini Models\t32%","command":{"name":"usage","data":{"groups":[{"name":"Gemini Models","buckets":[]}]}}}"#;
        let doc: serde_json::Value = serde_json::from_str(sample).unwrap();
        let data = doc.get("command").and_then(|c| c.get("data")).unwrap();
        assert!(data.get("groups").is_some());
    }
}
