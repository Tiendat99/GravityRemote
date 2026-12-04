use std::env;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::thread;
use std::time::{Duration, Instant};

#[cfg(windows)]
use std::os::windows::process::CommandExt;

pub const CREATE_NO_WINDOW: u32 = 0x0800_0000;

#[derive(Debug, Clone)]
pub struct CmdResult {
    pub code: i32,
    pub stdout: String,
    pub stderr: String,
    pub timed_out: bool,
}

impl CmdResult {
    pub fn success(&self) -> bool {
        !self.timed_out && self.code == 0
    }

    pub fn first_line(&self) -> String {
        self.stdout
            .lines()
            .chain(self.stderr.lines())
            .map(|l| l.trim())
            .find(|l| !l.is_empty())
            .unwrap_or("")
            .to_string()
    }
}

/// Attaches stdout/stderr to the caller's terminal when a `windows_subsystem = "windows"`
/// binary is invoked with CLI flags from PowerShell or cmd.exe.
#[cfg(windows)]
pub fn attach_parent_console() {
    use windows_sys::Win32::System::Console::{
        AttachConsole, SetConsoleCP, SetConsoleOutputCP, ATTACH_PARENT_PROCESS,
    };
    unsafe {
        let _ = AttachConsole(ATTACH_PARENT_PROCESS);
        let _ = SetConsoleOutputCP(65001);
        let _ = SetConsoleCP(65001);
    }
}

#[cfg(not(windows))]
pub fn attach_parent_console() {}

pub fn build_hidden_command(program: &str, args: &[&str], cwd: Option<&Path>) -> Command {
    let lower = program.to_ascii_lowercase();
    let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
        let mut c = Command::new("cmd.exe");
        c.arg("/C").arg(program).args(args);
        c
    } else {
        let mut c = Command::new(program);
        c.args(args);
        c
    };

    if let Some(dir) = cwd {
        cmd.current_dir(dir);
    }
    #[cfg(windows)]
    {
        cmd.creation_flags(CREATE_NO_WINDOW);
    }
    cmd
}

/// Spawns a completely detached background process with `CREATE_NO_WINDOW` and null stdio
/// so no console window or handle inheritance can interrupt foreground apps.
pub fn spawn_hidden_detached(program: &str, args: &[&str], cwd: Option<&Path>) -> Result<(), String> {
    let mut cmd = build_hidden_command(program, args, cwd);
    cmd.stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    cmd.spawn()
        .map(|_| ())
        .map_err(|e| format!("Failed spawning '{}': {}", program, e))
}

pub fn run_hidden_cmd(
    program: &str,
    args: &[&str],
    cwd: Option<&Path>,
    timeout: Duration,
) -> Result<CmdResult, String> {
    run_hidden_cmd_with_env(program, args, cwd, &[], timeout)
}

pub fn run_hidden_cmd_with_env(
    program: &str,
    args: &[&str],
    cwd: Option<&Path>,
    envs: &[(&str, &str)],
    timeout: Duration,
) -> Result<CmdResult, String> {
    let mut cmd = build_hidden_command(program, args, cwd);
    for (key, val) in envs {
        cmd.env(key, val);
    }
    cmd.stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());

    let mut child = cmd
        .spawn()
        .map_err(|e| format!("Failed to spawn '{}': {}", program, e))?;

    let mut stdout_pipe = child.stdout.take().ok_or("Missing stdout pipe")?;
    let mut stderr_pipe = child.stderr.take().ok_or("Missing stderr pipe")?;

    let out_handle = thread::spawn(move || {
        let mut buf = Vec::new();
        let _ = stdout_pipe.read_to_end(&mut buf);
        buf
    });
    let err_handle = thread::spawn(move || {
        let mut buf = Vec::new();
        let _ = stderr_pipe.read_to_end(&mut buf);
        buf
    });

    let start = Instant::now();
    let mut timed_out = false;
    let exit_code;

    loop {
        match child.try_wait() {
            Ok(Some(status)) => {
                exit_code = status.code().unwrap_or(-1);
                break;
            }
            Ok(None) => {
                if start.elapsed() >= timeout {
                    timed_out = true;
                    let _ = child.kill();
                    let _ = child.wait();
                    exit_code = -1;
                    break;
                }
                thread::sleep(Duration::from_millis(30));
            }
            Err(e) => {
                let _ = child.kill();
                let _ = child.wait();
                return Err(format!("Error waiting for '{}': {}", program, e));
            }
        }
    }

    let out_bytes = out_handle.join().unwrap_or_default();
    let err_bytes = err_handle.join().unwrap_or_default();

    Ok(CmdResult {
        code: exit_code,
        stdout: String::from_utf8_lossy(&out_bytes).to_string(),
        stderr: String::from_utf8_lossy(&err_bytes).to_string(),
        timed_out,
    })
}

pub fn run_hidden_powershell(script: &str, timeout: Duration) -> Result<CmdResult, String> {
    let wrapped = format!(
        "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8; {}",
        script
    );
    run_hidden_cmd(
        "powershell.exe",
        &["-NoProfile", "-ExecutionPolicy", "Bypass", "-Command", &wrapped],
        None,
        timeout,
    )
}

pub fn is_admin() -> bool {
    let ps = "([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)";
    match run_hidden_powershell(ps, Duration::from_secs(8)) {
        Ok(res) if res.success() => res.stdout.trim().eq_ignore_ascii_case("True"),
        _ => false,
    }
}

/// Runs a PowerShell script with administrator privileges (prompting UAC once if needed).
/// Returns Ok(()) on success, Err with clear message if UAC was cancelled or script failed.
pub fn run_privileged_powershell_script(script_body: &str) -> Result<(), String> {
    let script_path = env::temp_dir().join(format!("gravity_remote_priv_{}.ps1", std::process::id()));
    fs::write(&script_path, script_body)
        .map_err(|e| format!("Failed creating temp admin script: {}", e))?;

    let path_str = script_path.to_string_lossy().to_string();
    let res = if is_admin() {
        run_hidden_cmd(
            "powershell.exe",
            &["-NoProfile", "-ExecutionPolicy", "Bypass", "-File", &path_str],
            None,
            Duration::from_secs(45),
        )
    } else {
        let escaped = path_str.replace('\'', "''");
        let uac_cmd = format!(
            "try {{ $p = Start-Process -FilePath 'powershell.exe' -ArgumentList @('-NoProfile','-ExecutionPolicy','Bypass','-File','{}') -WindowStyle Hidden -Verb RunAs -Wait -PassThru; exit $p.ExitCode }} catch {{ exit 99 }}",
            escaped
        );
        run_hidden_powershell(&uac_cmd, Duration::from_secs(90))
    };

    let _ = fs::remove_file(&script_path);

    match res {
        Ok(r) if r.success() => Ok(()),
        Ok(r) if r.code == 99 => Err("UAC elevation was cancelled or declined by user.".to_string()),
        Ok(r) => Err(format!("Privileged script failed (exit {}): {}", r.code, r.first_line())),
        Err(e) => Err(e),
    }
}

pub fn find_executable(name: &str) -> Option<String> {
    if let Ok(res) = run_hidden_cmd("where.exe", &[name], None, Duration::from_secs(5)) {
        if res.success() {
            for line in res.stdout.lines() {
                let trimmed = line.trim();
                if !trimmed.is_empty() && Path::new(trimmed).is_file() {
                    return Some(trimmed.to_string());
                }
            }
        }
    }
    None
}

pub fn clean_windows_path(path: &Path) -> PathBuf {
    let raw = path.to_string_lossy();
    if let Some(stripped) = raw.strip_prefix("\\\\?\\") {
        PathBuf::from(stripped)
    } else {
        path.to_path_buf()
    }
}

#[cfg(windows)]
pub fn free_disk_mb(path: &Path) -> Option<u64> {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;

    let mut check = path.to_path_buf();
    while !check.exists() {
        match check.parent() {
            Some(p) => check = p.to_path_buf(),
            None => break,
        }
    }
    let wide: Vec<u16> = check
        .as_os_str()
        .encode_wide()
        .chain(std::iter::once(0))
        .collect();
    let mut free_bytes_available: u64 = 0;
    let ok = unsafe {
        GetDiskFreeSpaceExW(
            wide.as_ptr(),
            &mut free_bytes_available,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
        )
    };
    if ok != 0 {
        Some(free_bytes_available / (1024 * 1024))
    } else {
        None
    }
}

#[cfg(not(windows))]
pub fn free_disk_mb(_path: &Path) -> Option<u64> {
    None
}

pub fn read_process_path_from_registry() -> Option<String> {
    let ps = "$u = [Environment]::GetEnvironmentVariable('Path','User'); $m = [Environment]::GetEnvironmentVariable('Path','Machine'); Write-Output \"$u;$m\"";
    let res = run_hidden_powershell(ps, Duration::from_secs(8)).ok()?;
    if res.success() {
        Some(res.stdout.trim().to_string())
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_run_hidden_cmd_with_env_passes_env_and_captures_stdout() {
        let res = run_hidden_cmd_with_env(
            "cmd.exe",
            &["/C", "echo %GR_HIDDEN_TEST_VAR%"],
            None,
            &[("GR_HIDDEN_TEST_VAR", "silent_ok")],
            Duration::from_secs(5),
        )
        .unwrap();
        assert!(res.success());
        assert_eq!(res.stdout.trim(), "silent_ok");
    }
}
