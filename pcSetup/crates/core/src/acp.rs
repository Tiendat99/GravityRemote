use std::collections::VecDeque;
use std::path::Path;
use std::process::Stdio;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::io::{AsyncBufRead, AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::mpsc;

use crate::agy::AGY_QUIET_ENVS;
use crate::win::ProcessJobObject;
#[cfg(windows)]
use crate::win::HIDDEN_BG_CREATION_FLAGS;

/// Hard NDJSON line limit (32 MiB) preventing OOM on pathological CLI output (EC-80).
pub const MAX_NDJSON_FRAME_BYTES: usize = 32 * 1024 * 1024;

/// Cross-provider environment prefixes scrubbed when launching Antigravity ACP subprocesses.
pub const CROSS_PROVIDER_ENV_PREFIXES: &[&str] = &[
    "CLAUDE_",
    "ANTHROPIC_",
    "OPENAI_",
    "CODEX_",
    "GEMINI_",
    "GOOGLE_",
];

pub fn should_scrub_agy_env_key(key: &str) -> bool {
    let upper = key.to_ascii_uppercase();
    CROSS_PROVIDER_ENV_PREFIXES
        .iter()
        .any(|prefix| upper.starts_with(prefix))
}

/// Removes cross-provider env vars from `cmd` without touching the parent process environment.
pub fn scrub_cross_provider_env(cmd: &mut Command) {
    for (k, _) in std::env::vars_os() {
        if let Some(k_str) = k.to_str() {
            if should_scrub_agy_env_key(k_str) {
                cmd.env_remove(k);
            }
        }
    }
}

/// Detects Antigravity's false-success `end_turn` text `"Verification required"` (EC-80)
/// so callers classify it as `auth_verification` without clearing signed-in state.
pub fn is_false_success_verification_required(text: &str) -> bool {
    let trimmed = text.trim();
    if trimmed.is_empty() {
        return false;
    }
    let stripped: String = trimmed
        .chars()
        .skip_while(|c| !c.is_alphanumeric())
        .collect::<String>();
    let stripped = stripped
        .trim_end_matches(|c: char| !c.is_alphanumeric())
        .to_ascii_lowercase();
    stripped == "verification required"
}

/// Reads a single NDJSON line up to `max_bytes`. If a line exceeds `max_bytes`, drains the
/// remainder of that line until `\n` and returns `Ok(Some(Err(oversize_msg)))` without OOM.
pub async fn read_bounded_ndjson_line<R: AsyncBufRead + Unpin>(
    reader: &mut R,
    max_bytes: usize,
) -> std::io::Result<Option<Result<String, String>>> {
    let mut buf = Vec::with_capacity(4096);
    let mut total = 0usize;
    let mut oversized = false;

    loop {
        let available = reader.fill_buf().await?;
        if available.is_empty() {
            if total == 0 && !oversized {
                return Ok(None);
            }
            break;
        }
        if let Some(nl_pos) = available.iter().position(|&b| b == b'\n') {
            let take = nl_pos + 1;
            if !oversized {
                if total + take <= max_bytes {
                    buf.extend_from_slice(&available[..take]);
                } else {
                    oversized = true;
                }
            }
            reader.consume(take);
            break;
        } else {
            let chunk_len = available.len();
            if !oversized {
                if total + chunk_len <= max_bytes {
                    buf.extend_from_slice(available);
                    total += chunk_len;
                } else {
                    oversized = true;
                    buf.clear();
                }
            }
            reader.consume(chunk_len);
        }
    }

    if oversized {
        return Ok(Some(Err(format!(
            "NDJSON frame exceeded {} bytes limit and was dropped safely",
            max_bytes
        ))));
    }
    Ok(Some(Ok(String::from_utf8_lossy(&buf).into_owned())))
}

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
        scrub_cross_provider_env(&mut cmd);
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
            let mut reader = BufReader::new(stdout);
            while let Ok(Some(frame)) =
                read_bounded_ndjson_line(&mut reader, MAX_NDJSON_FRAME_BYTES).await
            {
                match frame {
                    Ok(line) => {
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
                    Err(oversize_err) => {
                        let _ = tx
                            .send(AcpIncoming::Notification {
                                method: "gravity/frame_oversized".to_string(),
                                params: json!({ "message": oversize_err }),
                            })
                            .await;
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

/// Normalizes SQLite timestamp formats (e.g. `2026-12-02 12:01:40.3411905+00:00`) to RFC3339 (`T` separator).
fn normalize_sqlite_timestamp(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.len() >= 19 && trimmed.as_bytes().get(10) == Some(&b' ') {
        let mut s = trimmed.to_string();
        s.replace_range(10..11, "T");
        s
    } else {
        trimmed.to_string()
    }
}

/// Extracts and normalizes the primary workspace path from Antigravity's `workspace_uris` JSON column.
fn parse_first_workspace_uri(raw: &str) -> String {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return String::new();
    }
    if let Ok(Value::Array(arr)) = serde_json::from_str::<Value>(trimmed) {
        for item in arr {
            if let Some(uri) = item.as_str().map(str::trim).filter(|s| !s.is_empty()) {
                let norm = normalize_acp_cwd(uri);
                if !norm.is_empty() {
                    return norm;
                }
            }
        }
    }
    normalize_acp_cwd(trimmed)
}

/// Reads Antigravity conversation summaries directly from a `conversation_summaries.db` SQLite file
/// in read-only mode (< 2ms, 0 subprocesses — eliminates spawning `agy acp --stdio`).
pub fn list_local_acp_conversations_from_db(
    db_path: &Path,
    default_app_data_dir: &str,
) -> Result<Vec<AcpConversationSummary>, String> {
    use rusqlite::{Connection, OpenFlags};

    if !db_path.is_file() {
        return Ok(Vec::new());
    }
    let flags = OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX;
    let conn = Connection::open_with_flags(db_path, flags)
        .map_err(|e| format!("Failed opening {}: {}", db_path.display(), e))?;
    let _ = conn.busy_timeout(Duration::from_millis(250));

    let mut stmt = conn
        .prepare(
            "SELECT conversation_id, title, last_modified_time, workspace_uris, app_data_dir \
             FROM conversation_summaries \
             WHERE COALESCE(parent_conversation_id, '') = '' \
             ORDER BY last_modified_time DESC \
             LIMIT 300",
        )
        .map_err(|e| format!("Failed preparing query on {}: {}", db_path.display(), e))?;

    let rows = stmt
        .query_map([], |row| {
            let session_id: String = row.get::<_, String>(0).unwrap_or_default();
            let title: String = row.get::<_, String>(1).unwrap_or_default();
            let updated_raw: String = row.get::<_, String>(2).unwrap_or_default();
            let ws_uris: String = row.get::<_, String>(3).unwrap_or_default();
            let app_dir: String = row.get::<_, String>(4).unwrap_or_default();
            Ok((session_id, title, updated_raw, ws_uris, app_dir))
        })
        .map_err(|e| format!("Failed querying {}: {}", db_path.display(), e))?;

    let mut out = Vec::new();
    for r in rows.flatten() {
        let (session_id, title, updated_raw, ws_uris, app_dir) = r;
        let sid = session_id.trim().to_string();
        if sid.is_empty() {
            continue;
        }
        let dir_tag = if app_dir.trim().is_empty() {
            default_app_data_dir.to_string()
        } else {
            app_dir.trim().to_string()
        };
        out.push(AcpConversationSummary {
            session_id: sid,
            cwd: parse_first_workspace_uri(&ws_uris),
            title: title.trim().to_string(),
            updated_at: normalize_sqlite_timestamp(&updated_raw),
            app_data_dir: dir_tag,
        });
    }
    Ok(out)
}

/// Zero-subprocess reader loading persisted Gravity session `.jsonl` events (`EC-108`).
pub fn load_session_jsonl_events(path: &Path) -> Vec<Value> {
    let Ok(raw) = std::fs::read_to_string(path) else {
        return Vec::new();
    };
    raw.lines()
        .filter_map(|line| {
            let t = line.trim();
            if t.is_empty() {
                None
            } else {
                serde_json::from_str::<Value>(t).ok()
            }
        })
        .collect()
}

/// Zero-subprocess reader merging local Antigravity Desktop (`antigravity`) and CLI (`antigravity-cli`)
/// `conversation_summaries.db` stores directly in RAM (< 3ms).
pub fn list_local_acp_conversations() -> Vec<AcpConversationSummary> {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return Vec::new();
    };
    let gemini = Path::new(&home).join(".gemini");
    let mut by_id: std::collections::HashMap<String, AcpConversationSummary> =
        std::collections::HashMap::new();

    for sub in ["antigravity", "antigravity-cli"] {
        let db = gemini.join(sub).join("conversation_summaries.db");
        if let Ok(items) = list_local_acp_conversations_from_db(&db, sub) {
            for item in items {
                match by_id.get(&item.session_id) {
                    Some(prev) => {
                        let replace = item.updated_at > prev.updated_at
                            || (item.updated_at == prev.updated_at
                                && prev.cwd.is_empty()
                                && !item.cwd.is_empty());
                        if replace {
                            by_id.insert(item.session_id.clone(), item);
                        }
                    }
                    None => {
                        by_id.insert(item.session_id.clone(), item);
                    }
                }
            }
        }
    }

    let mut merged: Vec<AcpConversationSummary> = by_id.into_values().collect();
    merged.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
    merged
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

    #[test]
    fn test_list_local_acp_conversations_from_sqlite_zero_subprocess() {
        let tmp = std::env::temp_dir().join(format!(
            "gr_sqlite_conv_test_{}.db",
            std::process::id()
        ));
        let _ = std::fs::remove_file(&tmp);
        {
            let conn = rusqlite::Connection::open(&tmp).unwrap();
            conn.execute_batch(
                "CREATE TABLE conversation_summaries (
                    conversation_id TEXT PRIMARY KEY,
                    title TEXT NOT NULL DEFAULT '',
                    last_modified_time DATETIME NOT NULL,
                    workspace_uris TEXT NOT NULL,
                    parent_conversation_id TEXT NOT NULL DEFAULT '',
                    app_data_dir TEXT NOT NULL DEFAULT ''
                );
                INSERT INTO conversation_summaries VALUES
                    ('conv-1', 'Main Chat', '2026-12-07 10:15:30.123+00:00', '[\"file:///d%3A/My%20App\"]', '', 'antigravity'),
                    ('conv-sub', 'Subagent Child', '2026-12-07 10:16:00+00:00', '[\"file:///d%3A/My%20App\"]', 'conv-1', 'antigravity'),
                    ('conv-2', 'CLI Chat', '2026-12-07 09:00:00+00:00', '[\"file:///d%3A/repo\"]', '', '');",
            )
            .unwrap();
        }
        let t0 = Instant::now();
        let rows = list_local_acp_conversations_from_db(&tmp, "antigravity-cli").unwrap();
        assert!(t0.elapsed() < Duration::from_secs(1));
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].session_id, "conv-1");
        assert_eq!(rows[0].title, "Main Chat");
        assert_eq!(rows[0].updated_at, "2026-12-07T10:15:30.123+00:00");
        assert_eq!(rows[0].app_data_dir, "antigravity");
        #[cfg(windows)]
        assert_eq!(rows[0].cwd, "d:\\My App");
        assert_eq!(rows[1].session_id, "conv-2");
        assert_eq!(rows[1].app_data_dir, "antigravity-cli");
        let _ = std::fs::remove_file(&tmp);
    }

    #[tokio::test]
    async fn test_ec80_env_scrub_verification_classifier_and_bounded_ndjson() {
        assert!(should_scrub_agy_env_key("CLAUDE_CODE_OAUTH_TOKEN"));
        assert!(should_scrub_agy_env_key("ANTHROPIC_API_KEY"));
        assert!(should_scrub_agy_env_key("OPENAI_API_KEY"));
        assert!(should_scrub_agy_env_key("CODEX_HOME"));
        assert!(should_scrub_agy_env_key("GEMINI_API_KEY"));
        assert!(should_scrub_agy_env_key("GOOGLE_APPLICATION_CREDENTIALS"));
        assert!(!should_scrub_agy_env_key("PATH"));
        assert!(!should_scrub_agy_env_key("LOCALAPPDATA"));

        assert!(is_false_success_verification_required("Verification required"));
        assert!(is_false_success_verification_required("  ⚠️ Verification required. \n"));
        assert!(!is_false_success_verification_required("Verification required to run cargo test, done."));

        let data = b"{\"ok\":1}\n{\"huge\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}\n{\"ok\":2}\n";
        let mut reader = tokio::io::BufReader::new(&data[..]);
        let r1 = read_bounded_ndjson_line(&mut reader, 20).await.unwrap().unwrap().unwrap();
        assert_eq!(r1.trim(), "{\"ok\":1}");
        let r2 = read_bounded_ndjson_line(&mut reader, 20).await.unwrap().unwrap();
        assert!(r2.is_err());
        let r3 = read_bounded_ndjson_line(&mut reader, 20).await.unwrap().unwrap().unwrap();
        assert_eq!(r3.trim(), "{\"ok\":2}");
        assert!(read_bounded_ndjson_line(&mut reader, 20).await.unwrap().is_none());
    }
}
