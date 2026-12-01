use std::fs;
use std::path::Path;
use std::time::Duration;

use crate::win::{free_disk_mb, run_hidden_cmd, run_hidden_powershell};

pub fn check_windows_os() -> Result<String, String> {
    if !cfg!(windows) {
        return Err("Unsupported OS: Windows 10/11 x64 required".to_string());
    }
    let ps = "[System.Environment]::OSVersion.VersionString + ' (' + $env:PROCESSOR_ARCHITECTURE + ')'";
    let res = run_hidden_powershell(ps, Duration::from_secs(8))?;
    if res.success() {
        Ok(res.stdout.trim().to_string())
    } else {
        Ok("Windows".to_string())
    }
}

pub fn check_webview2_installed() -> Option<String> {
    let ps = "$p = @(\
        'HKLM:\\SOFTWARE\\WOW6432Node\\Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}',\
        'HKCU:\\Software\\Microsoft\\EdgeUpdate\\Clients\\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}'\
    ); foreach ($k in $p) { $v = (Get-ItemProperty -Path $k -ErrorAction SilentlyContinue).pv; if ($v) { Write-Output $v; break } }";
    let res = run_hidden_powershell(ps, Duration::from_secs(8)).ok()?;
    let ver = res.stdout.trim().to_string();
    if ver.is_empty() {
        None
    } else {
        Some(ver)
    }
}

pub fn check_disk_and_write_access(target_dir: &Path) -> Result<u64, String> {
    let free = free_disk_mb(target_dir).unwrap_or(0);
    if free < 200 {
        return Err(format!(
            "Insufficient free disk space at {}: {} MB available (need >= 200 MB)",
            target_dir.display(),
            free
        ));
    }

    fs::create_dir_all(target_dir)
        .map_err(|e| format!("Cannot create directory {}: {}", target_dir.display(), e))?;
    let probe = target_dir.join(format!(".write_probe_{}", std::process::id()));
    fs::write(&probe, b"ok")
        .map_err(|e| format!("Directory {} is not writable: {}", target_dir.display(), e))?;
    let _ = fs::remove_file(&probe);
    Ok(free)
}

pub fn get_ac_sleep_seconds() -> Option<u32> {
    let res = run_hidden_cmd(
        "powercfg.exe",
        &["/query", "SCHEME_CURRENT", "SUB_SLEEP", "STANDBYIDLE"],
        None,
        Duration::from_secs(8),
    )
    .ok()?;
    if !res.success() {
        return None;
    }
    parse_powercfg_ac_seconds(&res.stdout)
}

pub fn parse_powercfg_ac_seconds(stdout: &str) -> Option<u32> {
    for line in stdout.lines() {
        let trimmed = line.trim();
        if let Some(pos) = trimmed.find("Current AC Power Setting Index:") {
            let raw = trimmed[pos + "Current AC Power Setting Index:".len()..].trim();
            let hex = raw.trim_start_matches("0x").trim_start_matches("0X");
            return u32::from_str_radix(hex, 16).ok();
        }
    }
    None
}

pub fn disable_ac_sleep() -> Result<(), String> {
    let res = run_hidden_cmd(
        "powercfg.exe",
        &["/change", "standby-timeout-ac", "0"],
        None,
        Duration::from_secs(8),
    )?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("powercfg failed: {}", res.first_line()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_powercfg_hex() {
        let sample = "  Current AC Power Setting Index: 0x00000258\n  Current DC Power Setting Index: 0x000000b4\n";
        assert_eq!(parse_powercfg_ac_seconds(sample), Some(600));
        assert_eq!(parse_powercfg_ac_seconds("Current AC Power Setting Index: 0x00000000"), Some(0));
    }
}
