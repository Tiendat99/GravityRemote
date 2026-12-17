//! Native Windows ConPTY (`CreatePseudoConsole`) wrapper for hidden PowerShell
//! sessions with OSC 133 shell integration (`133;A/B/C/D;<exit>;gravity`).

use std::path::Path;

use base64::engine::general_purpose::STANDARD as BASE64_STD;
use base64::Engine;

/// Generates the PowerShell bootstrap script encoded as UTF-16LE Base64 for `-EncodedCommand`.
/// Emits:
/// - `ESC ] 133 ; D ; <exit_code> ; gravity BEL` on command completion / before prompt
/// - `ESC ] 133 ; A BEL` at prompt start
/// - `ESC ] 133 ; B BEL` at prompt command-ready
/// - `ESC ] 133 ; C BEL` before command execution (when PSConsoleHostReadLine is active)
pub fn build_powershell_osc133_encoded_command() -> String {
    let script = r#"
try {
    [Console]::InputEncoding = [System.Text.Encoding]::UTF8
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    $OutputEncoding = [System.Text.Encoding]::UTF8
} catch {}
$global:LASTEXITCODE = 0
function Global:Prompt {
    $__ok = $?
    $__raw = $global:LASTEXITCODE
    $__ec = 0
    if ($null -ne $__raw -and [int]$__raw -ne 0) {
        $__ec = [int]$__raw
    } elseif (-not $__ok) {
        $__ec = 1
    }
    $global:LASTEXITCODE = 0
    $__e = [char]27
    $__b = [char]7
    $__loc = '~'
    try { $__loc = (Get-Location).Path } catch {}
    [Console]::Write("$__e]133;D;$__ec;gravity$__b$__e]133;A$__b")
    return "PS $__loc> $__e]133;B$__b"
}
$__origRl = Get-Command PSConsoleHostReadLine -ErrorAction SilentlyContinue
if ($null -ne $__origRl -and $null -ne $__origRl.ScriptBlock) {
    $global:__GravityOrigReadLineSb = $__origRl.ScriptBlock
    function Global:PSConsoleHostReadLine {
        $__line = & $global:__GravityOrigReadLineSb
        $__e = [char]27
        $__b = [char]7
        [Console]::Write("$__e]133;C$__b")
        return $__line
    }
}
"#;
    let utf16: Vec<u8> = script
        .encode_utf16()
        .flat_map(|unit| unit.to_le_bytes())
        .collect();
    BASE64_STD.encode(utf16)
}

#[cfg(windows)]
mod imp {
    use super::*;
    use std::ffi::c_void;
    use std::os::windows::ffi::OsStrExt;
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Arc;

    use windows_sys::Win32::Foundation::{CloseHandle, HANDLE, INVALID_HANDLE_VALUE};
    use windows_sys::Win32::Security::SECURITY_ATTRIBUTES;
    use windows_sys::Win32::System::Console::{
        ClosePseudoConsole, CreatePseudoConsole, ResizePseudoConsole, COORD, HPCON,
    };
    use windows_sys::Win32::System::Threading::{
        CreateProcessW, DeleteProcThreadAttributeList, GetExitCodeProcess,
        InitializeProcThreadAttributeList, TerminateProcess, UpdateProcThreadAttribute,
        WaitForSingleObject, EXTENDED_STARTUPINFO_PRESENT, LPPROC_THREAD_ATTRIBUTE_LIST,
        PROCESS_INFORMATION, STARTF_USESHOWWINDOW, STARTF_USESTDHANDLES, STARTUPINFOEXW,
    };

    #[link(name = "kernel32")]
    extern "system" {
        fn CreatePipe(
            hReadPipe: *mut HANDLE,
            hWritePipe: *mut HANDLE,
            lpPipeAttributes: *const SECURITY_ATTRIBUTES,
            nSize: u32,
        ) -> i32;
        fn ReadFile(
            hFile: HANDLE,
            lpBuffer: *mut u8,
            nNumberOfBytesToRead: u32,
            lpNumberOfBytesRead: *mut u32,
            lpOverlapped: *mut c_void,
        ) -> i32;
        fn WriteFile(
            hFile: HANDLE,
            lpBuffer: *const u8,
            nNumberOfBytesToWrite: u32,
            lpNumberOfBytesWritten: *mut u32,
            lpOverlapped: *mut c_void,
        ) -> i32;
    }

    use crate::win::{effective_hidden_creation_flags, ProcessJobObject, CREATE_NO_WINDOW};

    const PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE: usize = 0x0002_0016;
    const STILL_ACTIVE: u32 = 259;

    pub struct ConPtyReader {
        output_read: HANDLE,
        closed: Arc<AtomicBool>,
    }

    unsafe impl Send for ConPtyReader {}
    unsafe impl Sync for ConPtyReader {}

    impl ConPtyReader {
        pub fn read_chunk(&self, buf: &mut [u8]) -> std::io::Result<usize> {
            if self.closed.load(Ordering::Acquire)
                || self.output_read.is_null()
                || self.output_read == INVALID_HANDLE_VALUE
            {
                return Ok(0);
            }
            let mut bytes_read: u32 = 0;
            let to_read = buf.len().min(u32::MAX as usize) as u32;
            let ok = unsafe {
                ReadFile(
                    self.output_read,
                    buf.as_mut_ptr(),
                    to_read,
                    &mut bytes_read,
                    std::ptr::null_mut(),
                )
            };
            if ok == 0 {
                return Ok(0);
            }
            Ok(bytes_read as usize)
        }
    }

    impl Drop for ConPtyReader {
        fn drop(&mut self) {
            if !self.output_read.is_null() && self.output_read != INVALID_HANDLE_VALUE {
                unsafe {
                    let _ = CloseHandle(self.output_read);
                }
                self.output_read = std::ptr::null_mut();
            }
        }
    }

    pub struct ConPtySession {
        hpc: HPCON,
        input_write: HANDLE,
        process_handle: HANDLE,
        pid: u32,
        job: Option<ProcessJobObject>,
        closed: Arc<AtomicBool>,
    }

    unsafe impl Send for ConPtySession {}
    unsafe impl Sync for ConPtySession {}

    fn close_if_valid(h: HANDLE) {
        if !h.is_null() && h != INVALID_HANDLE_VALUE {
            unsafe {
                let _ = CloseHandle(h);
            }
        }
    }

    fn to_wide_null_vec(s: &str) -> Vec<u16> {
        std::ffi::OsStr::new(s)
            .encode_wide()
            .chain(std::iter::once(0))
            .collect()
    }

    impl ConPtySession {
        pub fn spawn_powershell_osc133(
            cwd: &Path,
            cols: i16,
            rows: i16,
        ) -> Result<(Self, ConPtyReader), String> {
            let enc = build_powershell_osc133_encoded_command();
            let cmdline = format!(
                "powershell.exe -NoLogo -NoProfile -NoExit -EncodedCommand {}",
                enc
            );
            Self::spawn_command(cwd, &cmdline, cols, rows)
        }

        pub fn spawn_command(
            cwd: &Path,
            cmdline: &str,
            cols: i16,
            rows: i16,
        ) -> Result<(Self, ConPtyReader), String> {
            let mut sa: SECURITY_ATTRIBUTES = unsafe { std::mem::zeroed() };
            sa.nLength = std::mem::size_of::<SECURITY_ATTRIBUTES>() as u32;
            sa.bInheritHandle = 0;

            let mut input_read: HANDLE = std::ptr::null_mut();
            let mut input_write: HANDLE = std::ptr::null_mut();
            let mut output_read: HANDLE = std::ptr::null_mut();
            let mut output_write: HANDLE = std::ptr::null_mut();

            if unsafe { CreatePipe(&mut input_read, &mut input_write, &sa, 0) } == 0 {
                return Err("ConPTY CreatePipe (input) failed".to_string());
            }
            if unsafe { CreatePipe(&mut output_read, &mut output_write, &sa, 0) } == 0 {
                close_if_valid(input_read);
                close_if_valid(input_write);
                return Err("ConPTY CreatePipe (output) failed".to_string());
            }

            let size = COORD {
                X: cols.max(20),
                Y: rows.max(5),
            };
            let mut hpc: HPCON = 0;
            let hr = unsafe { CreatePseudoConsole(size, input_read, output_write, 0, &mut hpc) };
            if hr != 0 || hpc == 0 {
                close_if_valid(input_read);
                close_if_valid(output_write);
                close_if_valid(input_write);
                close_if_valid(output_read);
                return Err(format!("CreatePseudoConsole failed: HRESULT 0x{:08x}", hr));
            }

            let mut attr_size: usize = 0;
            unsafe {
                InitializeProcThreadAttributeList(std::ptr::null_mut(), 1, 0, &mut attr_size);
            }
            if attr_size == 0 {
                unsafe { ClosePseudoConsole(hpc) };
                close_if_valid(input_read);
                close_if_valid(output_write);
                close_if_valid(input_write);
                close_if_valid(output_read);
                return Err("InitializeProcThreadAttributeList sizing failed".to_string());
            }

            let mut attr_buf = vec![0usize; attr_size.div_ceil(std::mem::size_of::<usize>())];
            let attr_list = attr_buf.as_mut_ptr() as LPPROC_THREAD_ATTRIBUTE_LIST;
            if unsafe { InitializeProcThreadAttributeList(attr_list, 1, 0, &mut attr_size) } == 0 {
                unsafe { ClosePseudoConsole(hpc) };
                close_if_valid(input_read);
                close_if_valid(output_write);
                close_if_valid(input_write);
                close_if_valid(output_read);
                return Err("InitializeProcThreadAttributeList failed".to_string());
            }

            if unsafe {
                UpdateProcThreadAttribute(
                    attr_list,
                    0,
                    PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE,
                    hpc as *const c_void,
                    std::mem::size_of::<HPCON>(),
                    std::ptr::null_mut(),
                    std::ptr::null_mut(),
                )
            } == 0
            {
                unsafe {
                    DeleteProcThreadAttributeList(attr_list);
                    ClosePseudoConsole(hpc);
                }
                close_if_valid(input_read);
                close_if_valid(output_write);
                close_if_valid(input_write);
                close_if_valid(output_read);
                return Err("UpdateProcThreadAttribute(PSEUDOCONSOLE) failed".to_string());
            }

            let mut si_ex: STARTUPINFOEXW = unsafe { std::mem::zeroed() };
            si_ex.StartupInfo.cb = std::mem::size_of::<STARTUPINFOEXW>() as u32;
            si_ex.StartupInfo.dwFlags = STARTF_USESTDHANDLES | STARTF_USESHOWWINDOW;
            si_ex.StartupInfo.wShowWindow = 0; // SW_HIDE
            si_ex.lpAttributeList = attr_list;

            let mut pi: PROCESS_INFORMATION = unsafe { std::mem::zeroed() };
            let mut wide_cmd = to_wide_null_vec(cmdline);
            let cwd_str = cwd.to_string_lossy();
            let wide_cwd = to_wide_null_vec(&cwd_str);
            let flags = EXTENDED_STARTUPINFO_PRESENT
                | (effective_hidden_creation_flags() & !CREATE_NO_WINDOW);

            let ok = unsafe {
                CreateProcessW(
                    std::ptr::null(),
                    wide_cmd.as_mut_ptr(),
                    std::ptr::null(),
                    std::ptr::null(),
                    0,
                    flags,
                    std::ptr::null(),
                    wide_cwd.as_ptr(),
                    &si_ex.StartupInfo,
                    &mut pi,
                )
            };

            unsafe {
                DeleteProcThreadAttributeList(attr_list);
            }
            close_if_valid(input_read);
            close_if_valid(output_write);

            if ok == 0 {
                let err = std::io::Error::last_os_error();
                unsafe { ClosePseudoConsole(hpc) };
                close_if_valid(input_write);
                close_if_valid(output_read);
                return Err(format!("ConPTY CreateProcessW failed: {}", err));
            }

            close_if_valid(pi.hThread);

            let job = ProcessJobObject::new();
            if let Some(ref j) = job {
                let _ = j.assign_pid(pi.dwProcessId);
            }

            let closed = Arc::new(AtomicBool::new(false));
            let reader = ConPtyReader {
                output_read,
                closed: Arc::clone(&closed),
            };
            let session = Self {
                hpc,
                input_write,
                process_handle: pi.hProcess,
                pid: pi.dwProcessId,
                job,
                closed,
            };
            Ok((session, reader))
        }

        pub fn pid(&self) -> u32 {
            self.pid
        }

        pub fn write_bytes(&self, data: &[u8]) -> Result<usize, String> {
            if self.closed.load(Ordering::Acquire) || self.input_write.is_null() {
                return Err("ConPTY session closed".to_string());
            }
            if data.is_empty() {
                return Ok(0);
            }
            let mut written: u32 = 0;
            let len = data.len().min(u32::MAX as usize) as u32;
            let ok = unsafe {
                WriteFile(
                    self.input_write,
                    data.as_ptr(),
                    len,
                    &mut written,
                    std::ptr::null_mut(),
                )
            };
            if ok == 0 {
                return Err(format!(
                    "ConPTY WriteFile failed: {}",
                    std::io::Error::last_os_error()
                ));
            }
            Ok(written as usize)
        }

        pub fn resize(&self, cols: i16, rows: i16) -> Result<(), String> {
            if self.closed.load(Ordering::Acquire) || self.hpc == 0 {
                return Ok(());
            }
            let size = COORD {
                X: cols.max(20),
                Y: rows.max(5),
            };
            let hr = unsafe { ResizePseudoConsole(self.hpc, size) };
            if hr != 0 {
                Err(format!("ResizePseudoConsole failed: HRESULT 0x{:08x}", hr))
            } else {
                Ok(())
            }
        }

        pub fn try_exit_code(&self) -> Option<i32> {
            if self.process_handle.is_null() {
                return None;
            }
            let wait = unsafe { WaitForSingleObject(self.process_handle, 0) };
            if wait != 0 {
                return None;
            }
            let mut code: u32 = 0;
            if unsafe { GetExitCodeProcess(self.process_handle, &mut code) } != 0
                && code != STILL_ACTIVE
            {
                Some(code as i32)
            } else {
                Some(0)
            }
        }

        pub fn terminate(&mut self) {
            if self.closed.swap(true, Ordering::AcqRel) {
                return;
            }
            if let Some(ref j) = self.job {
                j.terminate_all();
            }
            if !self.process_handle.is_null() {
                unsafe {
                    let _ = TerminateProcess(self.process_handle, 1);
                }
            }
            close_if_valid(self.input_write);
            self.input_write = std::ptr::null_mut();
            if self.hpc != 0 {
                unsafe { ClosePseudoConsole(self.hpc) };
                self.hpc = 0;
            }
            close_if_valid(self.process_handle);
            self.process_handle = std::ptr::null_mut();
        }
    }

    impl Drop for ConPtySession {
        fn drop(&mut self) {
            self.terminate();
        }
    }
}

#[cfg(not(windows))]
mod imp {
    use super::*;

    pub struct ConPtyReader;
    impl ConPtyReader {
        pub fn read_chunk(&self, _buf: &mut [u8]) -> std::io::Result<usize> {
            Ok(0)
        }
    }

    pub struct ConPtySession;
    impl ConPtySession {
        pub fn spawn_powershell_osc133(
            _cwd: &Path,
            _cols: i16,
            _rows: i16,
        ) -> Result<(Self, ConPtyReader), String> {
            Err("Windows ConPTY unavailable on non-Windows host".to_string())
        }

        pub fn spawn_command(
            _cwd: &Path,
            _cmdline: &str,
            _cols: i16,
            _rows: i16,
        ) -> Result<(Self, ConPtyReader), String> {
            Err("Windows ConPTY unavailable on non-Windows host".to_string())
        }

        pub fn pid(&self) -> u32 {
            0
        }

        pub fn write_bytes(&self, _data: &[u8]) -> Result<usize, String> {
            Err("Windows ConPTY unavailable".to_string())
        }

        pub fn resize(&self, _cols: i16, _rows: i16) -> Result<(), String> {
            Ok(())
        }

        pub fn try_exit_code(&self) -> Option<i32> {
            Some(0)
        }

        pub fn terminate(&mut self) {}
    }
}

pub use imp::{ConPtyReader, ConPtySession};

#[cfg(test)]
mod tests {
    use super::*;

    #[cfg(windows)]
    #[test]
    fn test_conpty_raw_capture_smoke() {
        let cwd = std::env::temp_dir();
        let (mut sess, reader) =
            ConPtySession::spawn_command(&cwd, "cmd.exe /C echo HELLO_CONPTY_OK", 100, 25)
                .expect("spawn_command");
        let mut buf = [0u8; 4096];
        let (tx, rx) = std::sync::mpsc::channel();
        std::thread::spawn(move || {
            let mut acc = Vec::new();
            while let Ok(n) = reader.read_chunk(&mut buf) {
                if n == 0 {
                    break;
                }
                acc.extend_from_slice(&buf[..n]);
                if String::from_utf8_lossy(&acc).contains("HELLO_CONPTY_OK") {
                    break;
                }
            }
            let _ = tx.send(String::from_utf8_lossy(&acc).to_string());
        });
        let got = rx
            .recv_timeout(std::time::Duration::from_secs(5))
            .unwrap_or_else(|_| "TIMEOUT".to_string());
        sess.terminate();
        assert!(
            got.contains("HELLO_CONPTY_OK"),
            "Expected ConPTY pipe to capture output, got: {:?}",
            got
        );
    }
}
