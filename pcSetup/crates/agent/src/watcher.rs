use std::collections::HashMap;
use std::fs;
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant, SystemTime};

use serde_json::json;

use gravity_remote_core::acp;
use gravity_remote_core::config::{config_file_path, discover_projects_with_config};
use gravity_remote_core::providers::claude::{
    claude_conversations_fingerprint, load_claude_jsonl_messages_from_path,
};
use gravity_remote_core::providers::codex::{
    codex_conversations_fingerprint, load_codex_jsonl_messages_from_path,
};
use gravity_remote_core::providers::ProviderId;

use crate::git_service;
use crate::server::AppState;

pub struct WatcherHandle {
    stop: Arc<AtomicBool>,
}

impl Drop for WatcherHandle {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::SeqCst);
    }
}

fn file_mtime(path: &Path) -> Option<SystemTime> {
    fs::metadata(path).and_then(|m| m.modified()).ok()
}

fn git_head_and_index_fp(project_dir: &Path) -> Option<(u64, String)> {
    let git_dir = git_service::resolve_git_dir(project_dir)?;
    let branch = git_service::read_git_branch_fast(project_dir).unwrap_or_default();
    let mut fp = 1469598103934665603u64;
    for name in ["HEAD", "index"] {
        let p = git_dir.join(name);
        if let Ok(meta) = fs::metadata(&p) {
            fp ^= meta.len();
            fp = fp.wrapping_mul(1099511628211);
            if let Ok(mt) = meta.modified() {
                if let Ok(d) = mt.duration_since(std::time::UNIX_EPOCH) {
                    fp ^= d.as_millis() as u64;
                    fp = fp.wrapping_mul(1099511628211);
                }
            }
        }
    }
    Some((fp, branch))
}

fn watch_dirs_for_win32() -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    if let Some(p) = config_file_path().parent() {
        let _ = fs::create_dir_all(p);
        dirs.push(p.to_path_buf());
    }
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        let home_dir = PathBuf::from(home);
        let gemini = home_dir.join(".gemini");
        for sub in ["antigravity", "antigravity-cli"] {
            let d = gemini.join(sub);
            if d.is_dir() {
                dirs.push(d);
            }
        }
        // Watch Claude Code and OpenAI Codex history stores only if they exist (0 subprocess, EC-53)
        let claude_projects = home_dir.join(".claude").join("projects");
        if claude_projects.is_dir() {
            dirs.push(claude_projects);
        }
        let codex_sessions = home_dir.join(".codex").join("sessions");
        if codex_sessions.is_dir() {
            dirs.push(codex_sessions);
        }
    }
    dirs
}

/// Spawns a zero-CPU-idle filesystem watcher thread that pushes instant delta events over
/// `/ws/events` whenever `config.json`, Antigravity Desktop/CLI conversation stores, or
/// project `.git/HEAD`/`.git/index` change on disk.
pub fn spawn_state_watcher(state: AppState) -> WatcherHandle {
    let stop = Arc::new(AtomicBool::new(false));
    let stop_flag = Arc::clone(&stop);

    std::thread::spawn(move || {
        let mut last_cfg_mtime = file_mtime(&config_file_path());
        let mut last_conv_fp = acp::local_conversations_fingerprint()
            ^ claude_conversations_fingerprint().rotate_left(21)
            ^ codex_conversations_fingerprint().rotate_left(43);
        let mut last_git_fps: HashMap<String, u64> = HashMap::new();
        let mut live_tails: HashMap<PathBuf, (u64, Vec<u8>)> = HashMap::new();

        // Optional Win32 directory change notification handles for sub-second wakeups with ~0% CPU
        #[cfg(windows)]
        let mut change_handles = open_win32_dir_handles(&watch_dirs_for_win32());

        let mut last_conv_emit = Instant::now() - Duration::from_secs(10);
        let mut last_git_emit = Instant::now() - Duration::from_secs(10);

        while !stop_flag.load(Ordering::Relaxed) {
            #[cfg(windows)]
            wait_for_change_or_timeout(&mut change_handles, 1500);
            #[cfg(not(windows))]
            std::thread::sleep(Duration::from_millis(1500));

            if stop_flag.load(Ordering::Relaxed) {
                break;
            }

            // 1. config.json hot-reload & broadcast (always runs, < 0.1ms)
            let cur_cfg_mtime = file_mtime(&config_file_path());
            if cur_cfg_mtime != last_cfg_mtime {
                last_cfg_mtime = cur_cfg_mtime;
                state.sync_config_from_disk_if_changed();
                let sync_v = state.sessions.bump_projects_and_config_version();
                state.sessions.broadcast_pc_event(json!({
                    "type": "projects_updated",
                    "sync_version": sync_v,
                }));
                state.sessions.broadcast_pc_event(json!({
                    "type": "pc_config_updated",
                    "sync_version": sync_v,
                }));
            }

            // 1b. Live 2-way Incremental Byte-Offset Tailer (`EC-112`) for currently open Claude/Codex sessions
            if !state.sessions.is_gaming_mode() {
                for (canon_id, prov, path) in state.sessions.live_tailed_native_targets() {
                    if let Some(new_events) = tail_native_jsonl_delta(&path, prov, &mut live_tails) {
                        if !new_events.is_empty() {
                            state
                                .sessions
                                .append_external_history_events(&canon_id, new_events);
                        }
                    }
                }
            }

            // Skip passive disk scans during Gaming Mode (zero FPS impact) or Focus Mode
            // (dedicated to handling client prompts with zero background noise).
            if state.sessions.is_gaming_mode() || state.sessions.is_focus_mode() {
                continue;
            }

            // 2. Antigravity + Claude Code + Codex conversation store change (debounced 600ms, 0 subprocess)
            let cur_conv_fp = acp::local_conversations_fingerprint()
                ^ claude_conversations_fingerprint().rotate_left(21)
                ^ codex_conversations_fingerprint().rotate_left(43);
            if cur_conv_fp != 0
                && cur_conv_fp != last_conv_fp
                && last_conv_emit.elapsed() >= Duration::from_millis(600)
            {
                last_conv_fp = cur_conv_fp;
                last_conv_emit = Instant::now();
                state.sessions.invalidate_conversations_cache();
                let conv_v = state.sessions.bump_conversations_version();
                state.sessions.broadcast_pc_event(json!({
                    "type": "conversations_updated",
                    "sync_version": conv_v,
                }));
            }

            // 3. Managed/active git repositories HEAD/index change (debounced 1000ms, 0 subprocess)
            if last_git_emit.elapsed() >= Duration::from_millis(1000) {
                let cfg_snap = state.config.read().unwrap().clone();
                let projects = discover_projects_with_config(&cfg_snap);
                for p in projects.into_iter().take(12) {
                    if !p.is_git {
                        continue;
                    }
                    let path = Path::new(&p.path);
                    if let Some((fp, branch)) = git_head_and_index_fp(path) {
                        let prev = last_git_fps.insert(p.id.clone(), fp);
                        if let Some(old_fp) = prev {
                            if old_fp != fp {
                                git_service::invalidate_git_status_cache(path);
                                last_git_emit = Instant::now();
                                state.sessions.broadcast_pc_event(json!({
                                    "type": "project_git_updated",
                                    "project_id": p.id,
                                    "branch": branch,
                                }));
                            }
                        }
                    }
                }
            }
        }

        #[cfg(windows)]
        close_win32_dir_handles(change_handles);
    });

    WatcherHandle { stop }
}

fn tail_native_jsonl_delta(
    path: &Path,
    provider: ProviderId,
    tails: &mut HashMap<PathBuf, (u64, Vec<u8>)>,
) -> Option<Vec<serde_json::Value>> {
    let meta = fs::metadata(path).ok()?;
    let len = meta.len();
    let entry = tails.entry(path.to_path_buf()).or_insert_with(|| (len, Vec::new()));

    if len == entry.0 {
        return None;
    }
    if len < entry.0 {
        // File truncated/rotated: reset tail cursor cleanly
        entry.0 = len;
        entry.1.clear();
        return None;
    }

    let mut file = fs::File::open(path).ok()?;
    // Verify 256B anchor before reading appended tail
    if !entry.1.is_empty() && entry.0 >= entry.1.len() as u64 {
        let anchor_start = entry.0 - entry.1.len() as u64;
        if file.seek(SeekFrom::Start(anchor_start)).is_ok() {
            let mut probe = vec![0u8; entry.1.len()];
            if file.read_exact(&mut probe).is_ok() && probe != entry.1 {
                entry.0 = len;
                entry.1.clear();
                return None;
            }
        }
    }

    if file.seek(SeekFrom::Start(entry.0)).is_err() {
        return None;
    }
    let delta_len = (len - entry.0).min(1024 * 1024) as usize;
    let mut delta_buf = vec![0u8; delta_len];
    let n = file.read(&mut delta_buf).ok()?;
    delta_buf.truncate(n);
    entry.0 += n as u64;

    // Update trailing 256B anchor
    let keep = delta_buf.len().min(256);
    entry.1 = delta_buf[delta_buf.len() - keep..].to_vec();

    let tmp_path = std::env::temp_dir().join(format!("gr_tail_{}.jsonl", std::process::id()));
    if fs::write(&tmp_path, &delta_buf).is_err() {
        return None;
    }
    let parsed = match provider {
        ProviderId::ClaudeCode => load_claude_jsonl_messages_from_path(&tmp_path).ok(),
        ProviderId::Codex => load_codex_jsonl_messages_from_path(&tmp_path).ok(),
        ProviderId::Antigravity => None,
    };
    let _ = fs::remove_file(&tmp_path);
    parsed
}

#[cfg(windows)]
fn open_win32_dir_handles(dirs: &[PathBuf]) -> Vec<windows_sys::Win32::Foundation::HANDLE> {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::Foundation::INVALID_HANDLE_VALUE;
    use windows_sys::Win32::Storage::FileSystem::{
        FindFirstChangeNotificationW, FILE_NOTIFY_CHANGE_FILE_NAME, FILE_NOTIFY_CHANGE_LAST_WRITE,
        FILE_NOTIFY_CHANGE_SIZE,
    };

    let mut handles = Vec::new();
    let filter = FILE_NOTIFY_CHANGE_LAST_WRITE | FILE_NOTIFY_CHANGE_SIZE | FILE_NOTIFY_CHANGE_FILE_NAME;
    for dir in dirs {
        if !dir.is_dir() {
            continue;
        }
        let wide: Vec<u16> = dir
            .as_os_str()
            .encode_wide()
            .chain(std::iter::once(0))
            .collect();
        let h = unsafe { FindFirstChangeNotificationW(wide.as_ptr(), 0, filter) };
        if !h.is_null() && h != INVALID_HANDLE_VALUE {
            handles.push(h);
        }
    }
    handles
}

#[cfg(windows)]
fn wait_for_change_or_timeout(
    handles: &mut [windows_sys::Win32::Foundation::HANDLE],
    timeout_ms: u32,
) {
    use windows_sys::Win32::Storage::FileSystem::FindNextChangeNotification;
    use windows_sys::Win32::System::Threading::WaitForMultipleObjects;

    if handles.is_empty() {
        std::thread::sleep(Duration::from_millis(timeout_ms as u64));
        return;
    }
    let count = handles.len().min(64) as u32;
    let res = unsafe { WaitForMultipleObjects(count, handles.as_ptr(), 0, timeout_ms) };
    if res < count {
        // Debounce burst writes slightly and re-arm notification handle
        std::thread::sleep(Duration::from_millis(180));
        unsafe {
            let _ = FindNextChangeNotification(handles[res as usize]);
        }
    }
}

#[cfg(windows)]
fn close_win32_dir_handles(handles: Vec<windows_sys::Win32::Foundation::HANDLE>) {
    use windows_sys::Win32::Storage::FileSystem::FindCloseChangeNotification;
    for h in handles {
        unsafe {
            let _ = FindCloseChangeNotification(h);
        }
    }
}
