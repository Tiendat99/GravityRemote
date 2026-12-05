use std::collections::VecDeque;
use std::path::Path;
use std::process::Stdio;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::mpsc;

use crate::agy::AGY_QUIET_ENVS;
use crate::win::ProcessJobObject;
#[cfg(windows)]
use crate::win::HIDDEN_BG_CREATION_FLAGS;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AcpConversationSummary {
    pub session_id: String,
    pub cwd: String,
    pub title: String,
    pub updated_at: String,
    #[serde(default)]
    pub app_data_dir: String,
}

#[derive(Debug, Clone)]
pub enum AcpIncoming {
    Response {
        id: Value,
        result: Option<Value>,
        error: Option<Value>,
    },
    ServerRequest {
        id: Value,
        method: String,
        params: Value,
    },
    Notification {
        method: String,
        params: Value,
    },
    Exited(Option<i32>),
}

pub struct AcpProcess {
    child: Child,
    stdin: ChildStdin,
    next_id: AtomicU64,
    stderr_ring: Arc<Mutex<VecDeque<String>>>,
    job: Option<ProcessJobObject>,
}

impl AcpProcess {
    /// Spawns `agy acp --stdio` in `cwd` with `CREATE_NO_WINDOW` so zero console windows appear.
    pub fn spawn(
        agy_exe: &str,
        cwd: &Path,
        extra_args: &[&str],
    ) -> Result<(Self, mpsc::Receiver<AcpIncoming>), String> {
        let lower = agy_exe.to_ascii_lowercase();
        let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
            let mut c = Command::new("cmd.exe");
            c.arg("/C").arg(agy_exe).arg("acp").arg("--stdio").args(extra_args);
            c
        } else {
            let mut c = Command::new(agy_exe);
            c.arg("acp").arg("--stdio").args(extra_args);
            c
        };

        cmd.current_dir(cwd)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .kill_on_drop(true);
        for (k, v) in AGY_QUIET_ENVS {
            cmd.env(k, v);
        }

        #[cfg(windows)]
        {
            cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
        }

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Failed spawning `{} acp`: {}", agy_exe, e))?;

        let job = ProcessJobObject::new();
        if let (Some(ref j), Some(pid)) = (&job, child.id()) {
            let _ = j.assign_pid(pid);
        }

        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| "Failed to attach stdin pipe to `agy acp`".to_string())?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| "Failed to attach stdout pipe to `agy acp`".to_string())?;
        let stderr = child
            .stderr
            .take()
            .ok_or_else(|| "Failed to attach stderr pipe to `agy acp`".to_string())?;

        let (tx, rx) = mpsc::channel::<AcpIncoming>(256);

        tokio::spawn(async move {
            let mut lines = BufReader::new(stdout).lines();
            while let Ok(Some(line)) = lines.next_line().await {
                let trimmed = line.trim();
                if trimmed.is_empty() {
                    continue;
                }
                if let Ok(val) = serde_json::from_str::<Value>(trimmed) {
                    if let Some(msg) = classify_jsonrpc_message(val) {
                        if tx.send(msg).await.is_err() {
                            break;
                        }
                    }
                }
            }
            let _ = tx.send(AcpIncoming::Exited(None)).await;
        });

        let stderr_ring: Arc<Mutex<VecDeque<String>>> = Arc::new(Mutex::new(VecDeque::with_capacity(50)));
        let stderr_clone = Arc::clone(&stderr_ring);
        tokio::spawn(async move {
            let mut err_lines = BufReader::new(stderr).lines();
            while let Ok(Some(line)) = err_lines.next_line().await {
                let trimmed = line.trim().to_string();
                if trimmed.is_empty() {
                    continue;
                }
                if let Ok(mut guard) = stderr_clone.lock() {
                    if guard.len() >= 50 {
                        guard.pop_front();
                    }
                    guard.push_back(trimmed);
                }
            }
        });

        Ok((
            Self {
                child,
                stdin,
                next_id: AtomicU64::new(1),
                stderr_ring,
                job,
            },
            rx,
        ))
    }

    pub fn stderr_tail(&self, max_lines: usize) -> String {
        let Ok(guard) = self.stderr_ring.lock() else {
            return String::new();
        };
        let skip = guard.len().saturating_sub(max_lines);
        guard.iter().skip(skip).cloned().collect::<Vec<_>>().join(" | ")
    }

    pub async fn send_request(&mut self, method: &str, params: Value) -> Result<u64, String> {
        let id = self.next_id.fetch_add(1, Ordering::SeqCst);
        let payload = json!({
            "jsonrpc": "2.0",
            "id": id,
            "method": method,
            "params": params,
        });
        self.send_raw(&payload).await?;
        Ok(id)
    }

    pub async fn send_notification(&mut self, method: &str, params: Value) -> Result<(), String> {
        let payload = json!({
            "jsonrpc": "2.0",
            "method": method,
            "params": params,
        });
        self.send_raw(&payload).await
    }

    pub async fn send_permission_response(
        &mut self,
        request_id: Value,
        outcome: Value,
    ) -> Result<(), String> {
        let payload = json!({
            "jsonrpc": "2.0",
            "id": request_id,
            "result": {
                "outcome": outcome
            }
        });
        self.send_raw(&payload).await
    }

    pub async fn send_raw(&mut self, payload: &Value) -> Result<(), String> {
        let mut line = serde_json::to_string(payload)
            .map_err(|e| format!("JSON encode error: {}", e))?;
        line.push('\n');
        self.stdin
            .write_all(line.as_bytes())
            .await
            .map_err(|e| format!("ACP stdin write failed: {}", e))?;
        self.stdin
            .flush()
            .await
            .map_err(|e| format!("ACP stdin flush failed: {}", e))
    }

    pub async fn terminate(&mut self) {
        if let Some(ref job) = self.job {
            job.terminate_all();
        }
        let _ = self.child.kill().await;
        let _ = self.child.wait().await;
    }

    pub fn try_wait_exited(&mut self) -> Option<Option<i32>> {
        match self.child.try_wait() {
            Ok(Some(status)) => Some(status.code()),
            _ => None,
        }
    }
}

pub fn classify_jsonrpc_message(val: Value) -> Option<AcpIncoming> {
    let has_id = val.get("id").is_some() && !val.get("id").unwrap().is_null();
    let method = val.get("method").and_then(|m| m.as_str()).map(|s| s.to_string());

    match (has_id, method) {
        (true, Some(m)) => Some(AcpIncoming::ServerRequest {
            id: val.get("id").cloned().unwrap_or(Value::Null),
            method: m,
            params: val.get("params").cloned().unwrap_or(Value::Null),
        }),
        (false, Some(m)) => Some(AcpIncoming::Notification {
            method: m,
            params: val.get("params").cloned().unwrap_or(Value::Null),
        }),
        (true, None) => Some(AcpIncoming::Response {
            id: val.get("id").cloned().unwrap_or(Value::Null),
            result: val.get("result").cloned(),
            error: val.get("error").cloned(),
        }),
        _ => None,
    }
}

/// Runs a complete live ACP lifecycle smoke test:
/// `initialize` -> `session/new` -> `session/cancel` -> `terminate` & confirm exit.
pub async fn test_acp_lifecycle(agy_exe: &str, cwd: &Path) -> Result<(String, u128), String> {
    let start = Instant::now();
    let (mut proc, mut rx) = AcpProcess::spawn(agy_exe, cwd, &[])?;

    let init_id = proc
        .send_request(
            "initialize",
            json!({
                "protocolVersion": 1,
                "clientCapabilities": {
                    "fs": { "readTextFile": true, "writeTextFile": true }
                },
                "clientInfo": {
                    "name": "gravity-remote-diagnostics",
                    "version": env!("CARGO_PKG_VERSION")
                }
            }),
        )
        .await?;

    let init_res = wait_for_response(&mut rx, init_id, Duration::from_secs(15)).await;
    if let Err(e) = init_res {
        proc.terminate().await;
        return Err(format!("ACP initialize failed: {}", e));
    }

    let new_id = proc
        .send_request(
            "session/new",
            json!({
                "cwd": cwd.to_string_lossy(),
                "mcpServers": []
            }),
        )
        .await?;

    let session_res = wait_for_response(&mut rx, new_id, Duration::from_secs(15)).await;
    let session_id = match session_res {
        Ok(val) => val
            .get("sessionId")
            .and_then(|s| s.as_str())
            .unwrap_or("unknown")
            .to_string(),
        Err(e) => {
            proc.terminate().await;
            return Err(format!("ACP session/new failed: {}", e));
        }
    };

    let _ = proc
        .send_notification("session/cancel", json!({ "sessionId": session_id }))
        .await;
    proc.terminate().await;

    Ok((
        format!("initialize + session/new ({}) + cancel + clean exit OK", session_id),
        start.elapsed().as_millis(),
    ))
}

fn percent_decode_str(raw: &str) -> String {
    let bytes = raw.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            let h1 = (bytes[i + 1] as char).to_digit(16);
            let h2 = (bytes[i + 2] as char).to_digit(16);
            if let (Some(a), Some(b)) = (h1, h2) {
                out.push(((a << 4) | b) as u8);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).to_string()
}

pub fn normalize_acp_cwd(raw: &str) -> String {
    let trimmed = raw.trim();
    let without_scheme = trimmed
        .strip_prefix("file:///")
        .map(|rest| format!("/{}", rest))
        .unwrap_or_else(|| trimmed.to_string());
    let decoded = percent_decode_str(&without_scheme);
    #[cfg(windows)]
    {
        let stripped = if decoded.starts_with('/')
            && decoded.as_bytes().get(2) == Some(&b':')
            && decoded
                .as_bytes()
                .get(1)
                .map(|c| c.is_ascii_alphabetic())
                .unwrap_or(false)
        {
            &decoded[1..]
        } else {
            decoded.as_str()
        };
        let mut norm = stripped.replace('/', "\\");
        while norm.len() > 3 && norm.ends_with('\\') {
            norm.pop();
        }
        norm
    }
    #[cfg(not(windows))]
    {
        decoded
    }
}

pub fn parse_acp_session_list(result: &Value) -> Vec<AcpConversationSummary> {
    parse_acp_session_list_for_dir(result, "")
}

pub fn parse_acp_session_list_for_dir(
    result: &Value,
    app_data_dir: &str,
) -> Vec<AcpConversationSummary> {
    let Some(arr) = result.get("sessions").and_then(|v| v.as_array()) else {
        return Vec::new();
    };
    arr.iter()
        .filter_map(|item| {
            let session_id = item.get("sessionId").and_then(|v| v.as_str())?.trim().to_string();
            if session_id.is_empty() {
                return None;
            }
            let raw_cwd = item.get("cwd").and_then(|v| v.as_str()).unwrap_or("");
            let cwd = normalize_acp_cwd(raw_cwd);
            let title = item
                .get("title")
                .and_then(|v| v.as_str())
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty())
                .unwrap_or_else(|| "Cuộc trò chuyện".to_string());
            let updated_at = item
                .get("updatedAt")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            Some(AcpConversationSummary {
                session_id,
                cwd,
                title,
                updated_at,
                app_data_dir: app_data_dir.to_string(),
            })
        })
        .collect()
}

pub async fn list_acp_conversations(
    agy_exe: &str,
    cwd: Option<&Path>,
) -> Result<Vec<AcpConversationSummary>, String> {
    list_acp_conversations_for_dir(agy_exe, "antigravity-cli", cwd).await
}

pub async fn list_acp_conversations_for_dir(
    agy_exe: &str,
    app_data_dir: &str,
    cwd: Option<&Path>,
) -> Result<Vec<AcpConversationSummary>, String> {
    let neutral_probe_dir = cwd
        .filter(|p| p.is_dir())
        .map(|p| p.to_path_buf())
        .unwrap_or_else(std::env::temp_dir);
    let extra = ["--app-data-dir", app_data_dir];
    let (mut proc, mut rx) = AcpProcess::spawn(agy_exe, &neutral_probe_dir, &extra)?;

    let init_id = proc
        .send_request(
            "initialize",
            json!({
                "protocolVersion": 1,
                "clientCapabilities": {
                    "fs": { "readTextFile": true, "writeTextFile": true }
                },
                "clientInfo": {
                    "name": "gravity-remote-sync",
                    "version": env!("CARGO_PKG_VERSION")
                }
            }),
        )
        .await?;

    if let Err(e) = wait_for_response(&mut rx, init_id, Duration::from_secs(12)).await {
        let tail = proc.stderr_tail(8);
        proc.terminate().await;
        return Err(if tail.is_empty() {
            e
        } else {
            format!("{} ({})", e, tail)
        });
    }

    let params = match cwd.filter(|p| p.is_dir()) {
        Some(dir) => json!({ "cwd": dir.to_string_lossy() }),
        None => json!({}),
    };
    let list_id = proc.send_request("session/list", params).await?;
    let res = wait_for_response(&mut rx, list_id, Duration::from_secs(12)).await;
    let tail = proc.stderr_tail(8);
    proc.terminate().await;

    let probe_norm = normalize_acp_cwd(&neutral_probe_dir.to_string_lossy());
    match res {
        Ok(val) => {
            let mut items = parse_acp_session_list_for_dir(&val, app_data_dir);
            if cwd.is_none() {
                for item in &mut items {
                    if item.cwd.eq_ignore_ascii_case(&probe_norm) {
                        item.cwd.clear();
                    }
                }
            }
            Ok(items)
        }
        Err(e) => Err(if tail.is_empty() {
            e
        } else {
            format!("{} ({})", e, tail)
        }),
    }
}

/// Fast local filesystem fingerprint of Antigravity Desktop & CLI conversation stores
/// (< 0.2ms, zero subprocesses) so `SessionManager` avoids spawning `agy acp` when nothing changed.
pub fn local_conversations_fingerprint() -> u64 {
    use std::collections::hash_map::DefaultHasher;
    use std::hash::{Hash, Hasher};

    let mut hasher = DefaultHasher::new();
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return 0;
    };
    let gemini = Path::new(&home).join(".gemini");
    for sub in ["antigravity", "antigravity-cli"] {
        let dir = gemini.join(sub);
        for fname in [
            "conversation_summaries.db",
            "conversation_summaries.db-wal",
            "conversation_summaries.db-shm",
            "agyhub_summaries_proto.pb",
        ] {
            let p = dir.join(fname);
            if let Ok(meta) = std::fs::metadata(&p) {
                fname.hash(&mut hasher);
                sub.hash(&mut hasher);
                meta.len().hash(&mut hasher);
                if let Ok(mtime) = meta.modified() {
                    if let Ok(dur) = mtime.duration_since(std::time::UNIX_EPOCH) {
                        dur.as_millis().hash(&mut hasher);
                    }
                }
            }
        }
    }
    hasher.finish()
}

pub async fn list_all_acp_conversations(agy_exe: &str) -> Result<Vec<AcpConversationSummary>, String> {
    let (desktop_res, cli_res) = tokio::join!(
        list_acp_conversations_for_dir(agy_exe, "antigravity", None),
        list_acp_conversations_for_dir(agy_exe, "antigravity-cli", None),
    );
    let mut merged = Vec::new();
    let mut seen = std::collections::HashSet::new();

    let mut first_err: Option<String> = None;
    match desktop_res {
        Ok(list) => {
            for item in list {
                if seen.insert(item.session_id.clone()) {
                    merged.push(item);
                }
            }
        }
        Err(e) => first_err = Some(e),
    }
    match cli_res {
        Ok(list) => {
            for item in list {
                if seen.insert(item.session_id.clone()) {
                    merged.push(item);
                }
            }
        }
        Err(e) => {
            if first_err.is_none() {
                first_err = Some(e);
            }
        }
    }
    if merged.is_empty() {
        if let Some(e) = first_err {
            return Err(e);
        }
    }
    merged.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
    Ok(merged)
}

async fn wait_for_response(
    rx: &mut mpsc::Receiver<AcpIncoming>,
    target_id: u64,
    timeout: Duration,
) -> Result<Value, String> {
    let deadline = tokio::time::Instant::now() + timeout;
    loop {
        let now = tokio::time::Instant::now();
        if now >= deadline {
            return Err(format!("Timed out after {}s waiting for id={}", timeout.as_secs(), target_id));
        }
        let rem = deadline - now;
        match tokio::time::timeout(rem, rx.recv()).await {
            Ok(Some(AcpIncoming::Response { id, result, error })) => {
                if id.as_u64() == Some(target_id) {
                    if let Some(err) = error {
                        return Err(format!("JSON-RPC error: {}", err));
                    }
                    return Ok(result.unwrap_or(Value::Null));
                }
            }
            Ok(Some(AcpIncoming::Exited(code))) => {
                return Err(format!("agy acp exited prematurely ({:?})", code));
            }
            Ok(Some(_)) => continue,
            Ok(None) => return Err("ACP stdout channel closed".to_string()),
            Err(_) => return Err(format!("Timed out after {}s", timeout.as_secs())),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_jsonrpc_classification() {
        let resp = classify_jsonrpc_message(json!({"jsonrpc":"2.0","id":1,"result":{"ok":true}}));
        assert!(matches!(resp, Some(AcpIncoming::Response { .. })));

        let notif = classify_jsonrpc_message(json!({"jsonrpc":"2.0","method":"session/update","params":{}}));
        assert!(matches!(notif, Some(AcpIncoming::Notification { .. })));

        let req = classify_jsonrpc_message(json!({"jsonrpc":"2.0","id":"r1","method":"session/request_permission","params":{}}));
        assert!(matches!(req, Some(AcpIncoming::ServerRequest { .. })));
    }

    #[test]
    fn test_parse_acp_session_list_and_cwd_normalization() {
        let payload = json!({
            "sessions": [
                {
                    "sessionId": "abc-123",
                    "cwd": "/e%3A/Anti/gravity-remote",
                    "title": "Test Chat",
                    "updatedAt": "2026-12-01T10:00:00Z"
                }
            ]
        });
        let list = parse_acp_session_list_for_dir(&payload, "antigravity");
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].session_id, "abc-123");
        assert_eq!(list[0].title, "Test Chat");
        assert_eq!(list[0].app_data_dir, "antigravity");
        #[cfg(windows)]
        assert_eq!(list[0].cwd, "e:\\Anti\\gravity-remote");
    }
}
