use std::fs;
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use crate::config::{install_dir, installed_agent_exe};
use crate::updater::SemVer;
use crate::win::{run_hidden_cmd, run_hidden_powershell, spawn_hidden_detached};

pub const TASK_NAME: &str = "GravityRemoteAgent";

pub fn installed_setup_exe() -> PathBuf {
    install_dir().join("Gravity Remote Setup.exe")
}

pub fn installed_version_file() -> PathBuf {
    install_dir().join("version.txt")
}

pub fn write_installed_version(version: &str) -> Result<(), String> {
    let dir = install_dir();
    fs::create_dir_all(&dir).map_err(|e| format!("Failed creating install dir: {}", e))?;
    let path = installed_version_file();
    let tmp = path.with_extension("txt.tmp");
    fs::write(&tmp, version.trim())
        .map_err(|e| format!("Failed writing temp version file: {}", e))?;
    if path.exists() {
        let _ = fs::remove_file(&path);
    }
    fs::rename(&tmp, &path).map_err(|e| format!("Failed committing version.txt: {}", e))
}

pub fn read_file_product_version(exe_path: &Path) -> Option<String> {
    if !exe_path.is_file() {
        return None;
    }
    let esc = exe_path.to_string_lossy().replace('\'', "''");
    let ps = format!(
        "$v = (Get-Item -LiteralPath '{}' -ErrorAction SilentlyContinue).VersionInfo.ProductVersion; \
         if ($v) {{ Write-Output $v.Trim() }}",
        esc
    );
    let res = run_hidden_powershell(&ps, Duration::from_secs(8)).ok()?;
    let ver = res.stdout.trim().to_string();
    if !ver.is_empty() && SemVer::parse(&ver).is_ok() {
        Some(ver)
    } else {
        None
    }
}

pub fn read_arp_display_version() -> Option<String> {
    let ps = "$v = (Get-ItemProperty -Path 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\GravityRemote' -ErrorAction SilentlyContinue).DisplayVersion; \
              if ($v) { Write-Output $v.Trim() }";
    let res = run_hidden_powershell(ps, Duration::from_secs(8)).ok()?;
    let ver = res.stdout.trim().to_string();
    if !ver.is_empty() && SemVer::parse(&ver).is_ok() {
        Some(ver)
    } else {
        None
    }
}

/// Detects the installed/running Gravity Remote version on this PC, or `None` if not installed.
pub fn read_installed_version() -> Option<String> {
    if let Ok(raw) = fs::read_to_string(installed_version_file()) {
        let trimmed = raw.trim().to_string();
        if !trimmed.is_empty() && SemVer::parse(&trimmed).is_ok() {
            return Some(trimmed);
        }
    }
    if let Some(arp_ver) = read_arp_display_version() {
        return Some(arp_ver);
    }
    let agent_exe = installed_agent_exe();
    if let Some(pe_ver) = read_file_product_version(&agent_exe) {
        return Some(pe_ver);
    }
    let setup_exe = installed_setup_exe();
    if let Some(pe_ver) = read_file_product_version(&setup_exe) {
        return Some(pe_ver);
    }
    if agent_exe.is_file()
        || setup_exe.is_file()
        || is_agent_process_running()
        || is_startup_task_registered()
    {
        return Some("0.0.0".to_string());
    }
    None
}

pub fn detect_running_listener_pids(port: Option<u16>, include_installed_setup: bool) -> Vec<u32> {
    let cur_pid = std::process::id();
    let inst_setup_esc = installed_setup_exe()
        .to_string_lossy()
        .to_ascii_lowercase()
        .replace('\'', "''");
    let port_filter = match port {
        Some(p) => format!(
            "$portPids = @(Get-NetTCPConnection -LocalPort {} -State Listen -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique);",
            p
        ),
        None => "$portPids = @();".to_string(),
    };
    let setup_clause = if include_installed_setup {
        format!(
            " -or ($exe -eq '{}')",
            inst_setup_esc
        )
    } else {
        String::new()
    };

    let ps = format!(
        "$cur = {cur}; \
         {port_filter} \
         Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | ForEach-Object {{ \
           $pidVal = [uint32]$_.ProcessId; \
           if ($pidVal -eq $cur) {{ return }}; \
           $name = if ($_.Name) {{ $_.Name.ToLowerInvariant() }} else {{ '' }}; \
           $cmd = if ($_.CommandLine) {{ $_.CommandLine.ToLowerInvariant() }} else {{ '' }}; \
           $exe = if ($_.ExecutablePath) {{ $_.ExecutablePath.ToLowerInvariant() }} else {{ '' }}; \
           $isAgent = ($name -eq 'gravityremoteagent.exe') -or (($name -like '*gravity*remote*' -or $exe -like '*gravity*remote*') -and ($cmd -match '--agent|--tray')){setup_clause}; \
           $isPortOwner = ($portPids -contains $pidVal) -and ($name -like '*gravity*remote*' -or $exe -like '*gravity*remote*'); \
           if ($isAgent -or $isPortOwner) {{ Write-Output $pidVal }} \
         }}",
        cur = cur_pid,
        port_filter = port_filter,
        setup_clause = setup_clause
    );

    let Ok(res) = run_hidden_powershell(&ps, Duration::from_secs(10)) else {
        return Vec::new();
    };
    let mut pids: Vec<u32> = res
        .stdout
        .lines()
        .filter_map(|l| l.trim().parse::<u32>().ok())
        .filter(|&p| p != cur_pid && p != 0)
        .collect();
    pids.sort_unstable();
    pids.dedup();
    pids
}

/// Stops all running Gravity Remote listeners, Scheduled Task instances, Windows services (if any),
/// and optionally older installed Setup UI processes before replacing executables.
pub fn stop_all_running_services_and_listeners(
    port: Option<u16>,
    include_installed_setup: bool,
) -> Result<Vec<String>, String> {
    let mut actions = Vec::new();
    let cur_pid = std::process::id();
    let inst_setup_esc = installed_setup_exe()
        .to_string_lossy()
        .to_ascii_lowercase()
        .replace('\'', "''");
    let port_filter = match port {
        Some(p) => format!(
            "$portPids = @(Get-NetTCPConnection -LocalPort {} -State Listen -ErrorAction SilentlyContinue | Select-Object -ExpandProperty OwningProcess -Unique);",
            p
        ),
        None => "$portPids = @();".to_string(),
    };
    let setup_clause = if include_installed_setup {
        format!(" -or ($exe -eq '{}')", inst_setup_esc)
    } else {
        String::new()
    };

    let ps = format!(
        "$ErrorActionPreference = 'SilentlyContinue'; \
         $t = Get-ScheduledTask -TaskName '{task}' -ErrorAction SilentlyContinue; \
         if ($t -and $t.State -eq 'Running') {{ \
           Stop-ScheduledTask -TaskName '{task}' -ErrorAction SilentlyContinue; \
           Write-Output 'STOPPED_TASK:{task}' \
         }}; \
         Get-Service -Name '*GravityRemote*' -ErrorAction SilentlyContinue | Where-Object {{ $_.Status -ne 'Stopped' }} | ForEach-Object {{ \
           Stop-Service -Name $_.Name -Force -ErrorAction SilentlyContinue; \
           Write-Output ('STOPPED_SVC:' + $_.Name) \
         }}; \
         $cur = {cur}; \
         {port_filter} \
         Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | ForEach-Object {{ \
           $pidVal = [uint32]$_.ProcessId; \
           if ($pidVal -eq $cur) {{ return }}; \
           $name = if ($_.Name) {{ $_.Name.ToLowerInvariant() }} else {{ '' }}; \
           $cmd = if ($_.CommandLine) {{ $_.CommandLine.ToLowerInvariant() }} else {{ '' }}; \
           $exe = if ($_.ExecutablePath) {{ $_.ExecutablePath.ToLowerInvariant() }} else {{ '' }}; \
           $isAgent = ($name -eq 'gravityremoteagent.exe') -or (($name -like '*gravity*remote*' -or $exe -like '*gravity*remote*') -and ($cmd -match '--agent|--tray')){setup_clause}; \
           $isPortOwner = ($portPids -contains $pidVal) -and ($name -like '*gravity*remote*' -or $exe -like '*gravity*remote*'); \
           if ($isAgent -or $isPortOwner) {{ \
             Stop-Process -Id $pidVal -Force -ErrorAction SilentlyContinue; \
             Write-Output ('STOPPED_PROC:' + $_.Name + ':' + $pidVal) \
           }} \
         }}",
        task = TASK_NAME,
        cur = cur_pid,
        port_filter = port_filter,
        setup_clause = setup_clause
    );

    let res = run_hidden_powershell(&ps, Duration::from_secs(15))?;
    for line in res.stdout.lines() {
        let trimmed = line.trim();
        if let Some(t) = trimmed.strip_prefix("STOPPED_TASK:") {
            actions.push(format!("Đã dừng Scheduled Task '{}'", t));
        } else if let Some(s) = trimmed.strip_prefix("STOPPED_SVC:") {
            actions.push(format!("Đã dừng dịch vụ Windows '{}'", s));
        } else if let Some(p) = trimmed.strip_prefix("STOPPED_PROC:") {
            actions.push(format!("Đã dừng tiến trình listener {}", p));
        }
    }

    let deadline = Instant::now() + Duration::from_secs(5);
    while Instant::now() < deadline {
        let remaining = detect_running_listener_pids(port, include_installed_setup);
        if remaining.is_empty() {
            break;
        }
        std::thread::sleep(Duration::from_millis(150));
    }

    Ok(actions)
}

pub fn wait_for_pid_exit(pid: u32, timeout: Duration) {
    if pid == 0 || pid == std::process::id() {
        return;
    }
    let deadline = Instant::now() + timeout;
    let ps = format!(
        "$p = Get-Process -Id {} -ErrorAction SilentlyContinue; if ($p) {{ Write-Output 'ALIVE' }}",
        pid
    );
    while Instant::now() < deadline {
        match run_hidden_powershell(&ps, Duration::from_secs(3)) {
            Ok(r) if r.stdout.contains("ALIVE") => std::thread::sleep(Duration::from_millis(150)),
            _ => break,
        }
    }
}

pub fn build_register_startup_task_script(agent_exe: &Path) -> String {
    let exe_str = agent_exe.to_string_lossy().replace('\'', "''");
    let wd_arg = agent_exe
        .parent()
        .map(|p| format!(" -WorkingDirectory '{}'", p.to_string_lossy().replace('\'', "''")))
        .unwrap_or_default();
    format!(
        "$ErrorActionPreference = 'Stop'; \
         $action = New-ScheduledTaskAction -Execute '{}' -Argument '--agent --tray'{}; \
         $trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME; \
         $trigger.Delay = 'PT5S'; \
         $settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1) -MultipleInstances IgnoreNew; \
         Register-ScheduledTask -TaskName '{task}' -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null",
        exe_str,
        wd_arg,
        task = TASK_NAME
    )
}

/// Registers a per-user Windows Scheduled Task (`AtLogOn`) running `GravityRemoteAgent.exe --agent --tray`.
/// Runs strictly in user-context with hidden CLI subprocesses and ZERO extra Antigravity IDE windows.
pub fn register_startup_task(agent_exe: &Path) -> Result<(), String> {
    let script = build_register_startup_task_script(agent_exe);

    let res = run_hidden_powershell(&script, Duration::from_secs(20))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("Failed registering startup task: {}", res.first_line()))
    }
}

pub fn unregister_startup_task() -> Result<(), String> {
    let script = format!(
        "Unregister-ScheduledTask -TaskName '{}' -Confirm:$false -ErrorAction SilentlyContinue",
        TASK_NAME
    );
    let res = run_hidden_powershell(&script, Duration::from_secs(15))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("Failed removing startup task: {}", res.first_line()))
    }
}

pub fn is_startup_task_registered() -> bool {
    let script = format!(
        "$t = Get-ScheduledTask -TaskName '{}' -ErrorAction SilentlyContinue; if ($t -and $t.State -ne 'Disabled') {{ Write-Output 'OK' }}",
        TASK_NAME
    );
    match run_hidden_powershell(&script, Duration::from_secs(10)) {
        Ok(res) if res.success() => res.stdout.contains("OK"),
        _ => false,
    }
}

pub fn is_agent_process_running() -> bool {
    !detect_running_listener_pids(None, false).is_empty()
}

pub fn stop_agent_process() -> Result<(), String> {
    let _ = stop_all_running_services_and_listeners(None, false)?;
    Ok(())
}

/// Starts `GravityRemoteAgent.exe --agent --tray` detached with zero visible console windows.
pub fn start_agent_detached(agent_exe: Option<&Path>) -> Result<(), String> {
    let exe = agent_exe
        .map(|p| p.to_path_buf())
        .unwrap_or_else(installed_agent_exe);
    if !exe.is_file() {
        return Err(format!("Agent executable not installed at {}", exe.display()));
    }

    let _ = stop_all_running_services_and_listeners(None, false);
    std::thread::sleep(Duration::from_millis(250));

    spawn_hidden_detached(
        &exe.to_string_lossy(),
        &["--agent", "--tray"],
        exe.parent(),
    )
    .map_err(|e| format!("Failed starting GravityRemoteAgent: {}", e))
}

pub fn register_arp_uninstall_entry(
    setup_exe: &Path,
    install_dir: &Path,
    version: &str,
) -> Result<(), String> {
    let exe_esc = setup_exe.to_string_lossy().replace('\'', "''");
    let dir_esc = install_dir.to_string_lossy().replace('\'', "''");
    let ver_esc = version.trim().replace('\'', "''");
    let ps = format!(
        "$key = 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\GravityRemote'; \
         New-Item -Path $key -Force | Out-Null; \
         Set-ItemProperty -Path $key -Name 'DisplayName' -Value 'Gravity Remote Setup'; \
         Set-ItemProperty -Path $key -Name 'Publisher' -Value 'Remote Antigravity'; \
         Set-ItemProperty -Path $key -Name 'DisplayVersion' -Value '{ver}'; \
         Set-ItemProperty -Path $key -Name 'InstallLocation' -Value '{dir}'; \
         Set-ItemProperty -Path $key -Name 'DisplayIcon' -Value '{exe}'; \
         Set-ItemProperty -Path $key -Name 'UninstallString' -Value ('\"' + '{exe}' + '\" --uninstall'); \
         Set-ItemProperty -Path $key -Name 'NoModify' -Value 1 -Type DWord; \
         Set-ItemProperty -Path $key -Name 'NoRepair' -Value 1 -Type DWord",
        ver = ver_esc,
        dir = dir_esc,
        exe = exe_esc
    );
    let res = run_hidden_powershell(&ps, Duration::from_secs(10))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("Failed writing uninstall registry entry: {}", res.first_line()))
    }
}

pub fn remove_arp_uninstall_entry() {
    let _ = run_hidden_powershell(
        "Remove-Item -Path 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\GravityRemote' -Recurse -Force -ErrorAction SilentlyContinue",
        Duration::from_secs(8),
    );
}

pub fn run_scheduled_task_now() -> Result<(), String> {
    let res = run_hidden_cmd("schtasks.exe", &["/Run", "/TN", TASK_NAME], None, Duration::from_secs(10))?;
    if res.success() {
        Ok(())
    } else {
        Err(format!("schtasks /Run failed: {}", res.first_line()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_register_startup_task_script_sets_working_directory() {
        let exe = Path::new(r"C:\Users\Test\AppData\Local\Programs\GravityRemote\GravityRemoteAgent.exe");
        let script = build_register_startup_task_script(exe);
        assert!(script.contains("-Argument '--agent --tray'"));
        assert!(script.contains(r"-WorkingDirectory 'C:\Users\Test\AppData\Local\Programs\GravityRemote'"));
    }
}
