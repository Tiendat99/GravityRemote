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
pub const CREATE_NEW_PROCESS_GROUP: u32 = 0x0000_0200;
pub const BELOW_NORMAL_PRIORITY_CLASS: u32 = 0x0000_4000;
pub const IDLE_PRIORITY_CLASS: u32 = 0x0000_0040;
pub const HIDDEN_BG_CREATION_FLAGS: u32 =
    CREATE_NO_WINDOW | CREATE_NEW_PROCESS_GROUP | BELOW_NORMAL_PRIORITY_CLASS;

/// Windows Named Mutex single-instance guard. Released automatically on Drop.
pub struct SingleInstanceGuard {
    #[cfg(windows)]
    handle: windows_sys::Win32::Foundation::HANDLE,
}

#[cfg(windows)]
unsafe impl Send for SingleInstanceGuard {}
#[cfg(windows)]
unsafe impl Sync for SingleInstanceGuard {}

impl SingleInstanceGuard {
    #[cfg(windows)]
    pub fn acquire(name: &str) -> Option<Self> {
        use std::os::windows::ffi::OsStrExt;
        use windows_sys::Win32::Foundation::{CloseHandle, GetLastError, ERROR_ALREADY_EXISTS};
        use windows_sys::Win32::System::Threading::CreateMutexW;

        let wide: Vec<u16> = std::ffi::OsStr::new(name)
            .encode_wide()
            .chain(std::iter::once(0))
            .collect();
        unsafe {
            let handle = CreateMutexW(std::ptr::null(), 1, wide.as_ptr());
            if handle.is_null() {
                return None;
            }
            if GetLastError() == ERROR_ALREADY_EXISTS {
                CloseHandle(handle);
                return None;
            }
            Some(Self { handle })
        }
    }

    #[cfg(not(windows))]
    pub fn acquire(_name: &str) -> Option<Self> {
        Some(Self {})
    }
}

impl Drop for SingleInstanceGuard {
    fn drop(&mut self) {
        #[cfg(windows)]
        unsafe {
            if !self.handle.is_null() {
                windows_sys::Win32::Foundation::CloseHandle(self.handle);
            }
        }
    }
}

/// Brings an existing window whose title matches `title` to the foreground (for single-instance Setup GUI).
#[cfg(windows)]
pub fn focus_existing_window_by_title(title: &str) -> bool {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        FindWindowW, SetForegroundWindow, ShowWindow, SW_RESTORE,
    };
    let wide: Vec<u16> = std::ffi::OsStr::new(title)
        .encode_wide()
        .chain(std::iter::once(0))
        .collect();
    unsafe {
        let hwnd = FindWindowW(std::ptr::null(), wide.as_ptr());
        if !hwnd.is_null() {
            ShowWindow(hwnd, SW_RESTORE);
            SetForegroundWindow(hwnd);
            true
        } else {
            false
        }
    }
}

#[cfg(not(windows))]
pub fn focus_existing_window_by_title(_title: &str) -> bool {
    false
}

/// Windows Job Object configured with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`.
/// Assigning a spawned process ensures 100% of its child tree (agy.exe, conhost, MCP servers, hooks)
/// is terminated immediately when the Job Object is closed or the parent exits/crashes.
pub struct ProcessJobObject {
    #[cfg(windows)]
    handle: windows_sys::Win32::Foundation::HANDLE,
}

#[cfg(windows)]
unsafe impl Send for ProcessJobObject {}
#[cfg(windows)]
unsafe impl Sync for ProcessJobObject {}

impl ProcessJobObject {
    #[cfg(windows)]
    pub fn new() -> Option<Self> {
        use windows_sys::Win32::Foundation::CloseHandle;
        use windows_sys::Win32::System::JobObjects::{
            CreateJobObjectW, JobObjectExtendedLimitInformation, SetInformationJobObject,
            JOBOBJECT_EXTENDED_LIMIT_INFORMATION, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
        };
        unsafe {
            let handle = CreateJobObjectW(std::ptr::null(), std::ptr::null());
            if handle.is_null() {
                return None;
            }
            let mut info: JOBOBJECT_EXTENDED_LIMIT_INFORMATION = std::mem::zeroed();
            info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            let ok = SetInformationJobObject(
                handle,
                JobObjectExtendedLimitInformation,
                &info as *const _ as *const _,
                std::mem::size_of::<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>() as u32,
            );
            if ok == 0 {
                CloseHandle(handle);
                return None;
            }
            Some(Self { handle })
        }
    }

    #[cfg(not(windows))]
    pub fn new() -> Option<Self> {
        Some(Self {})
    }

    #[cfg(windows)]
    pub fn assign_pid(&self, pid: u32) -> bool {
        use windows_sys::Win32::Foundation::CloseHandle;
        use windows_sys::Win32::System::JobObjects::AssignProcessToJobObject;
        use windows_sys::Win32::System::Threading::{
            OpenProcess, PROCESS_SET_QUOTA, PROCESS_TERMINATE,
        };
        if self.handle.is_null() || pid == 0 {
            return false;
        }
        unsafe {
            let proc_handle = OpenProcess(PROCESS_SET_QUOTA | PROCESS_TERMINATE, 0, pid);
            if proc_handle.is_null() {
                return false;
            }
            let ok = AssignProcessToJobObject(self.handle, proc_handle) != 0;
            CloseHandle(proc_handle);
            ok
        }
    }

    #[cfg(not(windows))]
    pub fn assign_pid(&self, _pid: u32) -> bool {
        true
    }

    #[cfg(windows)]
    pub fn terminate_all(&self) {
        use windows_sys::Win32::System::JobObjects::TerminateJobObject;
        if !self.handle.is_null() {
            unsafe {
                let _ = TerminateJobObject(self.handle, 1);
            }
        }
    }

    #[cfg(not(windows))]
    pub fn terminate_all(&self) {}
}

impl Drop for ProcessJobObject {
    fn drop(&mut self) {
        #[cfg(windows)]
        unsafe {
            if !self.handle.is_null() {
                windows_sys::Win32::Foundation::CloseHandle(self.handle);
            }
        }
    }
}

/// Detects whether a fullscreen DirectX game or busy fullscreen app is currently running
/// using Win32 `SHQueryUserNotificationState` (~0.05ms, zero subprocesses).
#[cfg(windows)]
pub fn is_fullscreen_gaming_active() -> bool {
    use windows_sys::Win32::UI::Shell::{
        SHQueryUserNotificationState, QUNS_BUSY, QUNS_RUNNING_D3D_FULL_SCREEN,
    };
    let mut state: i32 = 0;
    let hr = unsafe { SHQueryUserNotificationState(&mut state) };
    hr == 0 && (state == QUNS_RUNNING_D3D_FULL_SCREEN || state == QUNS_BUSY)
}

#[cfg(not(windows))]
pub fn is_fullscreen_gaming_active() -> bool {
    false
}

/// Lowers the current agent process priority so background work never competes with foreground games.
#[cfg(windows)]
pub fn set_current_process_priority(idle_mode: bool) {
    use windows_sys::Win32::System::Threading::{GetCurrentProcess, SetPriorityClass};
    let class = if idle_mode {
        IDLE_PRIORITY_CLASS
    } else {
        BELOW_NORMAL_PRIORITY_CLASS
    };
    unsafe {
        let _ = SetPriorityClass(GetCurrentProcess(), class);
    }
}

#[cfg(not(windows))]
pub fn set_current_process_priority(_idle_mode: bool) {}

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
        cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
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

    #[test]
    fn test_single_instance_guard_blocks_duplicate() {
        let name = format!("Local\\GravityRemoteTestMutex_{}", std::process::id());
        let first = SingleInstanceGuard::acquire(&name);
        assert!(first.is_some());
        let second = SingleInstanceGuard::acquire(&name);
        assert!(second.is_none());
        drop(first);
        let third = SingleInstanceGuard::acquire(&name);
        assert!(third.is_some());
    }

    #[test]
    fn test_process_job_object_creates_cleanly() {
        let job = ProcessJobObject::new();
        assert!(job.is_some());
    }
}
