use std::env;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{mpsc, Arc};
use std::thread;
use std::time::{Duration, Instant};

#[cfg(windows)]
use std::os::windows::process::CommandExt;

pub const CREATE_NO_WINDOW: u32 = 0x0800_0000;
pub const CREATE_NEW_PROCESS_GROUP: u32 = 0x0000_0200;
pub const NORMAL_PRIORITY_CLASS: u32 = 0x0000_0020;
pub const BELOW_NORMAL_PRIORITY_CLASS: u32 = 0x0000_4000;
pub const IDLE_PRIORITY_CLASS: u32 = 0x0000_0040;
pub const HIDDEN_BG_CREATION_FLAGS: u32 =
    CREATE_NO_WINDOW | CREATE_NEW_PROCESS_GROUP | BELOW_NORMAL_PRIORITY_CLASS;
pub const HIDDEN_FOCUS_CREATION_FLAGS: u32 =
    CREATE_NO_WINDOW | CREATE_NEW_PROCESS_GROUP | NORMAL_PRIORITY_CLASS;

static FOCUS_CHILD_PRIORITY: AtomicBool = AtomicBool::new(false);

pub fn set_focus_child_priority(active: bool) {
    FOCUS_CHILD_PRIORITY.store(active, Ordering::SeqCst);
}

pub fn effective_hidden_creation_flags() -> u32 {
    if FOCUS_CHILD_PRIORITY.load(Ordering::Relaxed) {
        HIDDEN_FOCUS_CREATION_FLAGS
    } else {
        HIDDEN_BG_CREATION_FLAGS
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProcessPriorityMode {
    Idle,
    BelowNormal,
    Normal,
}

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

/// Sets the current agent process priority (`Idle` for Gaming Mode, `BelowNormal` default,
/// or `Normal` when Focus Mode is active so AI prompts get full CPU scheduling priority).
#[cfg(windows)]
pub fn set_current_process_priority_mode(mode: ProcessPriorityMode) {
    use windows_sys::Win32::System::Threading::{GetCurrentProcess, SetPriorityClass};
    let class = match mode {
        ProcessPriorityMode::Idle => IDLE_PRIORITY_CLASS,
        ProcessPriorityMode::BelowNormal => BELOW_NORMAL_PRIORITY_CLASS,
        ProcessPriorityMode::Normal => NORMAL_PRIORITY_CLASS,
    };
    unsafe {
        let _ = SetPriorityClass(GetCurrentProcess(), class);
    }
}

#[cfg(not(windows))]
pub fn set_current_process_priority_mode(_mode: ProcessPriorityMode) {}

/// Lowers the current agent process priority so background work never competes with foreground games.
pub fn set_current_process_priority(idle_mode: bool) {
    set_current_process_priority_mode(if idle_mode {
        ProcessPriorityMode::Idle
    } else {
        ProcessPriorityMode::BelowNormal
    });
}

/// Turns off the host monitor(s) via non-blocking Win32 `SendNotifyMessageW(SC_MONITORPOWER, 2)`.
/// Windows natively wakes the monitor back on immediately upon any physical keyboard or mouse input.
#[cfg(windows)]
pub fn turn_off_monitor_now() -> bool {
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        SendNotifyMessageW, HWND_BROADCAST, SC_MONITORPOWER, WM_SYSCOMMAND,
    };
    unsafe { SendNotifyMessageW(HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER as usize, 2) != 0 }
}

#[cfg(not(windows))]
pub fn turn_off_monitor_now() -> bool {
    false
}

enum FocusPowerCmd {
    Enable { turn_off_display: bool },
    TurnOffDisplay,
    Disable,
    Shutdown,
}

/// Thread-affine Windows power guard for Focus Mode.
/// Keeps a dedicated lightweight OS thread so `SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED)`
/// stays pinned to the same thread (never leaking or getting dropped by a Tokio worker pool)
/// while deliberately omitting `ES_DISPLAY_REQUIRED` so the monitor can stay off.
pub struct FocusPowerGuard {
    tx: mpsc::Sender<FocusPowerCmd>,
    active: Arc<AtomicBool>,
    join: Option<thread::JoinHandle<()>>,
}

impl Default for FocusPowerGuard {
    fn default() -> Self {
        Self::new()
    }
}

impl FocusPowerGuard {
    pub fn new() -> Self {
        let (tx, rx) = mpsc::channel::<FocusPowerCmd>();
        let active = Arc::new(AtomicBool::new(false));
        let active_bg = Arc::clone(&active);

        let handle = thread::Builder::new()
            .name("gravity-focus-power".to_string())
            .spawn(move || {
                #[cfg(windows)]
                use windows_sys::Win32::System::Power::{
                    SetThreadExecutionState, ES_CONTINUOUS, ES_SYSTEM_REQUIRED,
                };

                while let Ok(cmd) = rx.recv() {
                    match cmd {
                        FocusPowerCmd::Enable { turn_off_display } => {
                            #[cfg(windows)]
                            unsafe {
                                let _ = SetThreadExecutionState(ES_CONTINUOUS | ES_SYSTEM_REQUIRED);
                            }
                            active_bg.store(true, Ordering::SeqCst);
                            if turn_off_display {
                                // Brief grace delay so HTTP response / local input finishes before blanking.
                                thread::sleep(Duration::from_millis(350));
                                if active_bg.load(Ordering::Relaxed) {
                                    let _ = turn_off_monitor_now();
                                }
                            }
                        }
                        FocusPowerCmd::TurnOffDisplay => {
                            thread::sleep(Duration::from_millis(250));
                            let _ = turn_off_monitor_now();
                        }
                        FocusPowerCmd::Disable => {
                            #[cfg(windows)]
                            unsafe {
                                let _ = SetThreadExecutionState(ES_CONTINUOUS);
                            }
                            active_bg.store(false, Ordering::SeqCst);
                        }
                        FocusPowerCmd::Shutdown => {
                            #[cfg(windows)]
                            unsafe {
                                let _ = SetThreadExecutionState(ES_CONTINUOUS);
                            }
                            active_bg.store(false, Ordering::SeqCst);
                            break;
                        }
                    }
                }
            })
            .ok();

        Self {
            tx,
            active,
            join: handle,
        }
    }

    pub fn enable(&self, turn_off_display: bool) {
        let _ = self.tx.send(FocusPowerCmd::Enable { turn_off_display });
    }

    pub fn turn_off_display(&self) {
        let _ = self.tx.send(FocusPowerCmd::TurnOffDisplay);
    }

    pub fn disable(&self) {
        let _ = self.tx.send(FocusPowerCmd::Disable);
    }

    pub fn is_awake_held(&self) -> bool {
        self.active.load(Ordering::Relaxed)
    }
}

impl Drop for FocusPowerGuard {
    fn drop(&mut self) {
        let _ = self.tx.send(FocusPowerCmd::Shutdown);
        if let Some(h) = self.join.take() {
            let _ = h.join();
        }
    }
}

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
        cmd.creation_flags(effective_hidden_creation_flags());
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

#[cfg(windows)]
fn read_registry_sz_value(
    root: windows_sys::Win32::System::Registry::HKEY,
    subkey: &str,
    value_name: &str,
) -> Option<String> {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::System::Registry::{
        RegCloseKey, RegOpenKeyExW, RegQueryValueExW, HKEY, KEY_READ, REG_EXPAND_SZ, REG_SZ,
    };

    let subkey_w: Vec<u16> = std::ffi::OsStr::new(subkey)
        .encode_wide()
        .chain(std::iter::once(0))
        .collect();
    let val_w: Vec<u16> = std::ffi::OsStr::new(value_name)
        .encode_wide()
        .chain(std::iter::once(0))
        .collect();

    unsafe {
        let mut hkey: HKEY = std::ptr::null_mut();
        if RegOpenKeyExW(root, subkey_w.as_ptr(), 0, KEY_READ, &mut hkey) != 0 {
            return None;
        }
        let mut reg_type: u32 = 0;
        let mut byte_len: u32 = 0;
        let status = RegQueryValueExW(
            hkey,
            val_w.as_ptr(),
            std::ptr::null_mut(),
            &mut reg_type,
            std::ptr::null_mut(),
            &mut byte_len,
        );
        if status != 0 || byte_len == 0 || (reg_type != REG_SZ && reg_type != REG_EXPAND_SZ) {
            RegCloseKey(hkey);
            return None;
        }
        let mut buf: Vec<u16> = vec![0u16; (byte_len as usize).div_ceil(2)];
        let status2 = RegQueryValueExW(
            hkey,
            val_w.as_ptr(),
            std::ptr::null_mut(),
            &mut reg_type,
            buf.as_mut_ptr() as *mut u8,
            &mut byte_len,
        );
        RegCloseKey(hkey);
        if status2 != 0 {
            return None;
        }
        let nul_pos = buf.iter().position(|&c| c == 0).unwrap_or(buf.len());
        let raw = String::from_utf16_lossy(&buf[..nul_pos]);
        Some(expand_env_vars_in_str(&raw))
    }
}

fn expand_env_vars_in_str(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let bytes = input.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' {
            if let Some(rel_end) = input[i + 1..].find('%') {
                let end = i + 1 + rel_end;
                let var = &input[i + 1..end];
                if !var.is_empty() {
                    if let Ok(val) = env::var(var) {
                        out.push_str(&val);
                        i = end + 1;
                        continue;
                    }
                }
            }
        }
        if let Some(ch) = input[i..].chars().next() {
            out.push(ch);
            i += ch.len_utf8();
        } else {
            break;
        }
    }
    out
}

/// Reads fresh User + Machine `Path` directly from the Windows Registry via Win32 API
/// (~0.1ms, 0 subprocesses, detects newly installed CLIs without restarting Windows or Agent).
#[cfg(windows)]
pub fn read_process_path_from_registry() -> Option<String> {
    use windows_sys::Win32::System::Registry::{HKEY_CURRENT_USER, HKEY_LOCAL_MACHINE};

    let user = read_registry_sz_value(HKEY_CURRENT_USER, "Environment", "Path").unwrap_or_default();
    let machine = read_registry_sz_value(
        HKEY_LOCAL_MACHINE,
        r"SYSTEM\CurrentControlSet\Control\Session Manager\Environment",
        "Path",
    )
    .unwrap_or_default();

    let combined = match (user.trim().is_empty(), machine.trim().is_empty()) {
        (true, true) => return None,
        (false, true) => user,
        (true, false) => machine,
        (false, false) => format!("{};{}", user, machine),
    };
    Some(combined)
}

#[cfg(not(windows))]
pub fn read_process_path_from_registry() -> Option<String> {
    env::var("PATH").ok()
}

/// Returns deduplicated directory entries from fresh Registry PATH merged with current process PATH.
pub fn read_fresh_windows_path_entries() -> Vec<PathBuf> {
    let mut out = Vec::new();
    let mut seen = std::collections::HashSet::new();

    let mut push_from = |raw: &str| {
        for p in env::split_paths(raw) {
            let s = p.to_string_lossy().trim().to_string();
            if s.is_empty() {
                continue;
            }
            if seen.insert(s.to_ascii_lowercase()) {
                out.push(PathBuf::from(s));
            }
        }
    };

    if let Some(reg_path) = read_process_path_from_registry() {
        push_from(&reg_path);
    }
    if let Ok(proc_path) = env::var("PATH") {
        push_from(&proc_path);
    }
    out
}

/// Renames `from` to `to` with 5×200ms retries to survive transient Windows Defender / AV file locks.
pub fn rename_retrying(from: &Path, to: &Path) -> Result<(), String> {
    let mut last_err = String::new();
    for attempt in 0..5 {
        match std::fs::rename(from, to) {
            Ok(()) => return Ok(()),
            Err(e) => {
                last_err = e.to_string();
                let is_retryable = matches!(
                    e.kind(),
                    std::io::ErrorKind::PermissionDenied | std::io::ErrorKind::WouldBlock
                ) || matches!(e.raw_os_error(), Some(5 | 32 | 33));
                if !is_retryable || attempt == 4 {
                    break;
                }
                thread::sleep(Duration::from_millis(200));
            }
        }
    }
    Err(format!(
        "Failed renaming {} -> {}: {}",
        from.display(),
        to.display(),
        last_err
    ))
}

/// Atomically writes `data` to `path` via a unique temp file + `sync_all` + `rename_retrying` (5×200ms).
pub fn atomic_write_bytes(path: &Path, data: &[u8]) -> Result<(), String> {
    use std::io::Write;
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| format!("Failed creating dir {}: {}", parent.display(), e))?;
    }
    let file_name = path
        .file_name()
        .and_then(|n| n.to_str())
        .unwrap_or("file");
    let tmp_name = format!(
        "{}.{}.{}.tmp",
        file_name,
        std::process::id(),
        rand::random::<u32>()
    );
    let tmp_path = path.with_file_name(tmp_name);
    let write_res = (|| -> Result<(), String> {
        let mut f = std::fs::File::create(&tmp_path)
            .map_err(|e| format!("Failed creating temp file: {}", e))?;
        f.write_all(data)
            .map_err(|e| format!("Failed writing temp file: {}", e))?;
        let _ = f.sync_all();
        Ok(())
    })();
    if let Err(e) = write_res {
        let _ = std::fs::remove_file(&tmp_path);
        return Err(e);
    }
    if let Err(e) = rename_retrying(&tmp_path, path) {
        let _ = std::fs::remove_file(&tmp_path);
        return Err(e);
    }
    Ok(())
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

    #[test]
    fn test_focus_power_guard_enable_disable_cleanly() {
        let guard = FocusPowerGuard::new();
        assert!(!guard.is_awake_held());
        // Pass turn_off_display = false so automated tests never blank the developer monitor.
        guard.enable(false);
        for _ in 0..20 {
            if guard.is_awake_held() {
                break;
            }
            thread::sleep(Duration::from_millis(20));
        }
        assert!(guard.is_awake_held());
        guard.disable();
        for _ in 0..20 {
            if !guard.is_awake_held() {
                break;
            }
            thread::sleep(Duration::from_millis(20));
        }
        assert!(!guard.is_awake_held());
        drop(guard);
    }
}
