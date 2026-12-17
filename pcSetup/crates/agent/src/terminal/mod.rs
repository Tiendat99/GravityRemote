pub mod backpressure;
pub mod osc133;

use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::sync::broadcast;

use gravity_remote_core::conpty::ConPtySession;

use backpressure::{TerminalBackpressure, PAUSE_HIGH_WATER_BYTES, RESUME_LOW_WATER_BYTES};
use osc133::{strip_ansi_and_osc, Osc133Event, Osc133Parser};

pub const MAX_TERMINALS_PER_PROJECT: usize = 6;
pub const TYPING_GUARD_COOLDOWN_MS: u64 = 1000;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TerminalSummary {
    pub id: String,
    pub project_id: String,
    pub cwd: String,
    pub title: String,
    pub shell: String,
    pub prompt_state: String,
    #[serde(default)]
    pub last_exit_code: Option<i32>,
    pub backpressure_paused: bool,
    pub unacked_bytes: usize,
    pub backlog_bytes: usize,
    pub latest_seq: u64,
    pub alive: bool,
    #[serde(default)]
    pub pid: u32,
}

pub struct TerminalRuntime {
    pub id: String,
    pub project_id: String,
    pub cwd: String,
    pub title: String,
    pub prompt_state: String,
    pub last_exit_code: Option<i32>,
    pub alive: bool,
    pub pid: u32,
    pub osc_parser: Osc133Parser,
    pub backpressure: TerminalBackpressure,
    pub last_user_keystroke_at: Option<Instant>,
    pub user_typing_after_prompt_b: bool,
    pty: Option<ConPtySession>,
    pub broadcast_tx: broadcast::Sender<Value>,
}

impl TerminalRuntime {
    pub fn summary(&self) -> TerminalSummary {
        TerminalSummary {
            id: self.id.clone(),
            project_id: self.project_id.clone(),
            cwd: self.cwd.clone(),
            title: self.title.clone(),
            shell: "powershell-osc133".to_string(),
            prompt_state: self.prompt_state.clone(),
            last_exit_code: self.last_exit_code,
            backpressure_paused: self.backpressure.is_paused(),
            unacked_bytes: self.backpressure.unacked_bytes(),
            backlog_bytes: self.backpressure.backlog_bytes(),
            latest_seq: self.backpressure.latest_seq(),
            alive: self.alive,
            pid: self.pid,
        }
    }

    pub fn record_user_keystroke(&mut self, data: &str, now: Instant) {
        self.last_user_keystroke_at = Some(now);
        if data.contains('\r') || data.contains('\n') || data.contains('\x03') {
            self.user_typing_after_prompt_b = false;
        } else if !data.is_empty() {
            self.user_typing_after_prompt_b = true;
        }
    }

    pub fn check_ai_write_allowed(
        &self,
        session_mode: Option<&str>,
        now: Instant,
    ) -> Result<(), String> {
        if session_mode
            .map(str::trim)
            .is_some_and(|m| m.eq_ignore_ascii_case("plan"))
        {
            return Err(
                "Terminal write blocked: current session is in read-only 'plan' mode".to_string(),
            );
        }
        if self.user_typing_after_prompt_b {
            return Err(
                "typing-guard: user is actively composing input after prompt 133;B".to_string(),
            );
        }
        if let Some(last) = self.last_user_keystroke_at {
            if now.duration_since(last) < Duration::from_millis(TYPING_GUARD_COOLDOWN_MS) {
                return Err(format!(
                    "typing-guard: user typed within {}ms cooldown",
                    TYPING_GUARD_COOLDOWN_MS
                ));
            }
        }
        Ok(())
    }

    pub fn apply_output_bytes(
        &mut self,
        chunk: &[u8],
        pc_events_tx: &broadcast::Sender<Value>,
    ) {
        let now = Instant::now();
        let events = self.osc_parser.push_bytes(chunk);
        for ev in &events {
            match ev {
                Osc133Event::PromptStart => {
                    self.prompt_state = "prompt_start".to_string();
                }
                Osc133Event::CommandReady => {
                    self.prompt_state = "at_prompt".to_string();
                    self.user_typing_after_prompt_b = false;
                }
                Osc133Event::CommandStart => {
                    self.prompt_state = "running".to_string();
                    self.user_typing_after_prompt_b = false;
                }
                Osc133Event::CommandFinished { exit_code, .. } => {
                    self.last_exit_code = Some(*exit_code);
                    self.prompt_state = "at_prompt".to_string();
                }
            }
            let ev_json = match ev {
                Osc133Event::PromptStart => json!({
                    "type": "osc133", "terminal_id": self.id, "phase": "A", "prompt_state": self.prompt_state
                }),
                Osc133Event::CommandReady => json!({
                    "type": "osc133", "terminal_id": self.id, "phase": "B", "prompt_state": self.prompt_state
                }),
                Osc133Event::CommandStart => json!({
                    "type": "osc133", "terminal_id": self.id, "phase": "C", "prompt_state": self.prompt_state
                }),
                Osc133Event::CommandFinished { exit_code, marker } => json!({
                    "type": "osc133",
                    "terminal_id": self.id,
                    "phase": "D",
                    "exit_code": exit_code,
                    "marker": marker,
                    "prompt_state": self.prompt_state
                }),
            };
            let _ = self.broadcast_tx.send(ev_json);
        }

        let (seq, newly_paused) = self.backpressure.push_output(chunk.to_vec(), now);
        let text = String::from_utf8_lossy(chunk).to_string();
        let out_ev = json!({
            "type": "output",
            "terminal_id": self.id,
            "seq": seq,
            "data": text,
            "clean_data": strip_ansi_and_osc(&text),
            "prompt_state": self.prompt_state,
            "last_exit_code": self.last_exit_code,
            "unacked_bytes": self.backpressure.unacked_bytes(),
            "backpressure_paused": self.backpressure.is_paused(),
        });
        let _ = self.broadcast_tx.send(out_ev);

        if newly_paused {
            let bp_ev = json!({
                "type": "backpressure",
                "terminal_id": self.id,
                "paused": true,
                "unacked_bytes": self.backpressure.unacked_bytes(),
                "high_water_bytes": PAUSE_HIGH_WATER_BYTES,
                "low_water_bytes": RESUME_LOW_WATER_BYTES,
            });
            let _ = self.broadcast_tx.send(bp_ev.clone());
            let _ = pc_events_tx.send(bp_ev);
        }
    }
}

struct TerminalEntry {
    runtime: Mutex<TerminalRuntime>,
    resume_cv: Condvar,
}

pub struct TerminalManager {
    terminals: Mutex<HashMap<String, Arc<TerminalEntry>>>,
    next_id: AtomicU64,
    pc_events_tx: broadcast::Sender<Value>,
}

impl TerminalManager {
    pub fn new(pc_events_tx: broadcast::Sender<Value>) -> Self {
        Self {
            terminals: Mutex::new(HashMap::new()),
            next_id: AtomicU64::new(1),
            pc_events_tx,
        }
    }

    pub fn open_terminal(
        &self,
        project_id: &str,
        cwd: &str,
        title: Option<&str>,
        cols: i16,
        rows: i16,
    ) -> Result<TerminalSummary, String> {
        {
            let mut map = self.terminals.lock().unwrap();
            // Evict already-exited terminals for this project first if approaching cap
            let project_count = map
                .values()
                .filter(|e| e.runtime.lock().unwrap().project_id == project_id)
                .count();
            if project_count >= MAX_TERMINALS_PER_PROJECT {
                let dead_ids: Vec<String> = map
                    .iter()
                    .filter(|(_, e)| {
                        let r = e.runtime.lock().unwrap();
                        r.project_id == project_id && !r.alive
                    })
                    .map(|(k, _)| k.clone())
                    .collect();
                for k in dead_ids {
                    map.remove(&k);
                }
            }
            let active_count = map
                .values()
                .filter(|e| e.runtime.lock().unwrap().project_id == project_id)
                .count();
            if active_count >= MAX_TERMINALS_PER_PROJECT {
                return Err(format!(
                    "Maximum {} terminals per project reached",
                    MAX_TERMINALS_PER_PROJECT
                ));
            }
        }

        let num = self.next_id.fetch_add(1, Ordering::SeqCst);
        let id = format!("term_{}", num);
        let title_str = title
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(str::to_string)
            .unwrap_or_else(|| format!("PowerShell #{}", num));

        let (pty, reader) = ConPtySession::spawn_powershell_osc133(Path::new(cwd), cols, rows)?;
        let pid = pty.pid();
        let (broadcast_tx, _) = broadcast::channel(512);
        let runtime = TerminalRuntime {
            id: id.clone(),
            project_id: project_id.to_string(),
            cwd: cwd.to_string(),
            title: title_str,
            prompt_state: "starting".to_string(),
            last_exit_code: None,
            alive: true,
            pid,
            osc_parser: Osc133Parser::default(),
            backpressure: TerminalBackpressure::default(),
            last_user_keystroke_at: None,
            user_typing_after_prompt_b: false,
            pty: Some(pty),
            broadcast_tx,
        };
        let summary = runtime.summary();
        let entry = Arc::new(TerminalEntry {
            runtime: Mutex::new(runtime),
            resume_cv: Condvar::new(),
        });

        self.terminals
            .lock()
            .unwrap()
            .insert(id.clone(), Arc::clone(&entry));

        let pc_tx = self.pc_events_tx.clone();
        std::thread::Builder::new()
            .name(format!("gr-conpty-{}", id))
            .spawn(move || {
                let mut buf = [0u8; 4096];
                loop {
                    {
                        let mut guard = entry.runtime.lock().unwrap();
                        while guard.alive && guard.backpressure.is_paused() {
                            if guard.backpressure.check_stall_release(Instant::now()) {
                                let bp_ev = json!({
                                    "type": "backpressure",
                                    "terminal_id": guard.id,
                                    "paused": false,
                                    "stall_released": true,
                                });
                                let _ = guard.broadcast_tx.send(bp_ev);
                                break;
                            }
                            let (g, _) = entry
                                .resume_cv
                                .wait_timeout(guard, Duration::from_millis(200))
                                .unwrap();
                            guard = g;
                        }
                        if !guard.alive {
                            break;
                        }
                    }

                    match reader.read_chunk(&mut buf) {
                        Ok(0) | Err(_) => {
                            let mut guard = entry.runtime.lock().unwrap();
                            guard.alive = false;
                            guard.prompt_state = "exited".to_string();
                            let code = guard.pty.as_ref().and_then(|p| p.try_exit_code());
                            if let Some(c) = code {
                                guard.last_exit_code = Some(c);
                            }
                            let ev = json!({
                                "type": "exited",
                                "terminal_id": guard.id,
                                "exit_code": guard.last_exit_code,
                            });
                            let _ = guard.broadcast_tx.send(ev);
                            break;
                        }
                        Ok(n) => {
                            let mut guard = entry.runtime.lock().unwrap();
                            guard.apply_output_bytes(&buf[..n], &pc_tx);
                        }
                    }
                }
            })
            .map_err(|e| format!("Failed spawning ConPTY reader thread: {}", e))?;

        Ok(summary)
    }

    /// Creates a simulated terminal entry without spawning a real shell (for deterministic unit tests).
    pub fn open_virtual_for_test(&self, project_id: &str, cwd: &str, title: &str) -> TerminalSummary {
        let num = self.next_id.fetch_add(1, Ordering::SeqCst);
        let id = format!("term_{}", num);
        let (broadcast_tx, _) = broadcast::channel(512);
        let runtime = TerminalRuntime {
            id: id.clone(),
            project_id: project_id.to_string(),
            cwd: cwd.to_string(),
            title: title.to_string(),
            prompt_state: "at_prompt".to_string(),
            last_exit_code: None,
            alive: true,
            pid: 0,
            osc_parser: Osc133Parser::default(),
            backpressure: TerminalBackpressure::default(),
            last_user_keystroke_at: None,
            user_typing_after_prompt_b: false,
            pty: None,
            broadcast_tx,
        };
        let summary = runtime.summary();
        let entry = Arc::new(TerminalEntry {
            runtime: Mutex::new(runtime),
            resume_cv: Condvar::new(),
        });
        self.terminals.lock().unwrap().insert(id, entry);
        summary
    }

    pub fn list_terminals(&self, project_id: Option<&str>) -> Vec<TerminalSummary> {
        let map = self.terminals.lock().unwrap();
        let mut out: Vec<TerminalSummary> = map
            .values()
            .filter_map(|e| {
                let r = e.runtime.lock().unwrap();
                if project_id.is_none_or(|pid| r.project_id == pid) {
                    Some(r.summary())
                } else {
                    None
                }
            })
            .collect();
        out.sort_by(|a, b| a.id.cmp(&b.id));
        out
    }

    pub fn get_summary(&self, tid: &str) -> Option<TerminalSummary> {
        let entry = self.terminals.lock().unwrap().get(tid).cloned()?;
        let r = entry.runtime.lock().unwrap();
        Some(r.summary())
    }

    pub fn subscribe(&self, tid: &str) -> Option<broadcast::Receiver<Value>> {
        let entry = self.terminals.lock().unwrap().get(tid).cloned()?;
        let rx = entry.runtime.lock().unwrap().broadcast_tx.subscribe();
        Some(rx)
    }

    pub fn push_virtual_output(&self, tid: &str, bytes: &[u8]) -> Result<TerminalSummary, String> {
        let entry = self
            .terminals
            .lock()
            .unwrap()
            .get(tid)
            .cloned()
            .ok_or_else(|| format!("Terminal '{}' not found", tid))?;
        let mut r = entry.runtime.lock().unwrap();
        r.apply_output_bytes(bytes, &self.pc_events_tx);
        Ok(r.summary())
    }

    pub fn read_buffer(
        &self,
        tid: &str,
        since_seq: u64,
        strip_ansi: bool,
    ) -> Result<(u64, String, TerminalSummary), String> {
        let entry = self
            .terminals
            .lock()
            .unwrap()
            .get(tid)
            .cloned()
            .ok_or_else(|| format!("Terminal '{}' not found", tid))?;
        let r = entry.runtime.lock().unwrap();
        let (latest_seq, raw) = r.backpressure.read_since(since_seq);
        let text = if strip_ansi {
            strip_ansi_and_osc(&raw)
        } else {
            raw
        };
        Ok((latest_seq, text, r.summary()))
    }

    pub async fn read_terminal_wait(
        &self,
        tid: &str,
        since_seq: u64,
        wait_for: Option<&str>,
        timeout_ms: u64,
    ) -> Result<Value, String> {
        let deadline = Instant::now() + Duration::from_millis(timeout_ms.clamp(50, 30_000));
        loop {
            let (seq, text, summary) = self.read_buffer(tid, since_seq, true)?;
            let matched = match wait_for.map(str::trim).filter(|s| !s.is_empty()) {
                None => !text.is_empty() || !summary.alive,
                Some("prompt") => summary.prompt_state == "at_prompt" && seq >= since_seq,
                Some(pattern) => text.contains(pattern) || !summary.alive,
            };
            if matched || Instant::now() >= deadline {
                return Ok(json!({
                    "terminal_id": tid,
                    "since_seq": since_seq,
                    "latest_seq": seq,
                    "output": text,
                    "matched": matched,
                    "summary": summary,
                }));
            }
            tokio::time::sleep(Duration::from_millis(40)).await;
        }
    }

    pub fn send_input(
        &self,
        tid: &str,
        data: &str,
        is_user: bool,
        session_mode: Option<&str>,
    ) -> Result<(), String> {
        let entry = self
            .terminals
            .lock()
            .unwrap()
            .get(tid)
            .cloned()
            .ok_or_else(|| format!("Terminal '{}' not found", tid))?;
        let mut r = entry.runtime.lock().unwrap();
        let now = Instant::now();
        if is_user {
            r.record_user_keystroke(data, now);
        } else {
            r.check_ai_write_allowed(session_mode, now)?;
        }
        if let Some(ref pty) = r.pty {
            pty.write_bytes(data.as_bytes())?;
        }
        Ok(())
    }

    pub fn run_command(
        &self,
        tid: &str,
        command: &str,
        is_user: bool,
        session_mode: Option<&str>,
    ) -> Result<(), String> {
        let line = if command.ends_with('\n') || command.ends_with('\r') {
            command.to_string()
        } else {
            format!("{}\r", command)
        };
        self.send_input(tid, &line, is_user, session_mode)
    }

    pub fn ack_output(
        &self,
        tid: &str,
        chars: usize,
        ack_seq: Option<u64>,
    ) -> Result<bool, String> {
        let entry = self
            .terminals
            .lock()
            .unwrap()
            .get(tid)
            .cloned()
            .ok_or_else(|| format!("Terminal '{}' not found", tid))?;
        let mut r = entry.runtime.lock().unwrap();
        let resumed = r.backpressure.ack(chars, ack_seq);
        if resumed {
            let bp_ev = json!({
                "type": "backpressure",
                "terminal_id": r.id,
                "paused": false,
                "unacked_bytes": r.backpressure.unacked_bytes(),
            });
            let _ = r.broadcast_tx.send(bp_ev);
            entry.resume_cv.notify_all();
        }
        Ok(resumed)
    }

    pub fn resize_terminal(&self, tid: &str, cols: i16, rows: i16) -> Result<(), String> {
        let entry = self
            .terminals
            .lock()
            .unwrap()
            .get(tid)
            .cloned()
            .ok_or_else(|| format!("Terminal '{}' not found", tid))?;
        let r = entry.runtime.lock().unwrap();
        if let Some(ref pty) = r.pty {
            pty.resize(cols, rows)?;
        }
        Ok(())
    }

    pub fn close_terminal(&self, tid: &str) -> bool {
        let entry = self.terminals.lock().unwrap().remove(tid);
        if let Some(e) = entry {
            let mut r = e.runtime.lock().unwrap();
            r.alive = false;
            r.prompt_state = "exited".to_string();
            if let Some(ref mut pty) = r.pty {
                pty.terminate();
            }
            e.resume_cv.notify_all();
            true
        } else {
            false
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn test_ec93_powershell_osc133_backpressure_and_typing_guard() {
        let (tx, _) = broadcast::channel(64);
        let mgr = TerminalManager::new(tx);

        // 1. Typing-guard & plan mode enforcement
        let vterm = mgr.open_virtual_for_test("proj_1", "C:\\", "VirtualPS");
        mgr.send_input(&vterm.id, "git st", true, None).unwrap();
        // AI blocked while user composed partial line after 133;B
        let err_partial = mgr.run_command(&vterm.id, "echo hi", false, Some("default")).unwrap_err();
        assert!(err_partial.contains("typing-guard"));
        // Submit user line (clears partial flag, enters 1000ms cooldown)
        mgr.send_input(&vterm.id, "\r", true, None).unwrap();
        let err_cool = mgr.run_command(&vterm.id, "echo hi", false, Some("default")).unwrap_err();
        assert!(err_cool.contains("1000ms"));
        // Plan mode blocks AI write even without recent keystrokes
        let vplan = mgr.open_virtual_for_test("proj_1", "C:\\", "PlanPS");
        let err_plan = mgr.run_command(&vplan.id, "echo hi", false, Some("plan")).unwrap_err();
        assert!(err_plan.contains("plan"));

        // 2. Credit-based Backpressure 200KB / 20KB over a 100k-line burst
        let mut burst = String::new();
        for i in 0..10_000 {
            burst.push_str(&format!("LINE_{:06}_PAYLOAD_DATA\n", i)); // ~240 KB
        }
        assert!(burst.len() > PAUSE_HIGH_WATER_BYTES);
        let summary = mgr.push_virtual_output(&vterm.id, burst.as_bytes()).unwrap();
        assert!(summary.backpressure_paused);
        assert!(summary.backlog_bytes <= backpressure::BACKLOG_CAP_BYTES);
        // Acking down below 20 KB resumes reading
        let resumed = mgr.ack_output(&vterm.id, summary.unacked_bytes.saturating_sub(1024), None).unwrap();
        assert!(resumed);
        assert!(!mgr.get_summary(&vterm.id).unwrap().backpressure_paused);

        // 3. Real hidden Windows PowerShell ConPTY OSC 133 integration (EC-93)
        #[cfg(windows)]
        {
            let tmp = std::env::temp_dir().to_string_lossy().to_string();
            let real = mgr
                .open_terminal("proj_real", &tmp, Some("RealPS"), 120, 30)
                .expect("ConPTY PowerShell spawn");
            let mut rx = mgr.subscribe(&real.id).unwrap();

            // Wait briefly for initial OSC 133;B prompt ready
            let wait_ready = tokio::time::timeout(Duration::from_secs(12), async {
                loop {
                    if let Ok(ev) = rx.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("osc133")
                            && ev.get("phase").and_then(|v| v.as_str()) == Some("B")
                        {
                            return true;
                        }
                    }
                }
            })
            .await
            .unwrap_or(false);
            assert!(wait_ready, "PowerShell ConPTY must emit initial OSC 133;B prompt");

            // Execute command exiting with code 42 in a subshell so PowerShell remains alive & reports 133;D;42;gravity
            mgr.run_command(&real.id, "cmd /c exit 42\r", false, Some("default"))
                .unwrap();

            let exit42_seen = tokio::time::timeout(Duration::from_secs(12), async {
                loop {
                    if let Ok(ev) = rx.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("osc133")
                            && ev.get("phase").and_then(|v| v.as_str()) == Some("D")
                            && ev.get("exit_code").and_then(|v| v.as_i64()) == Some(42)
                        {
                            return ev.get("marker").and_then(|v| v.as_str()) == Some("gravity");
                        }
                    }
                }
            })
            .await
            .unwrap_or(false);
            let (_, raw_dump, _) = mgr.read_buffer(&real.id, 0, false).unwrap();
            assert!(
                exit42_seen,
                "Expected OSC 133;D;42;gravity on Windows ConPTY; raw buffer={:?}",
                raw_dump
            );

            assert!(mgr.close_terminal(&real.id));
        }
    }
}
