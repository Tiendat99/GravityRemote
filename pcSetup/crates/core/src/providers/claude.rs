use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::io::{BufRead, BufReader as StdBufReader};
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};

use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::mpsc;

use crate::acp::{read_bounded_ndjson_line, AcpConversationSummary, MAX_NDJSON_FRAME_BYTES};
use crate::agy::{ModelInfo, UsageResponse, AGY_QUIET_ENVS};
use crate::providers::{ProviderCapabilities, ProviderDriver, ProviderEvent, ProviderId};
use crate::win::ProcessJobObject;
#[cfg(windows)]
use crate::win::HIDDEN_BG_CREATION_FLAGS;

/// Boot-time kill-switches injected into every Claude Code subprocess to disable background
/// telemetry, autoupdater, growthbook, error reporting, and cron noise (EC-82).
pub const CLAUDE_BOOT_KILL_SWITCH_ENVS: &[(&str, &str)] = &[
    ("CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC", "1"),
    ("DISABLE_AUTOUPDATER", "1"),
    ("DISABLE_TELEMETRY", "1"),
    ("DISABLE_ERROR_REPORTING", "1"),
    ("DISABLE_GROWTHBOOK", "1"),
    ("CLAUDE_CODE_DISABLE_CRON", "1"),
];

/// Process-wide cache of MCP server names observed stuck/failed so subsequent turns/sessions
/// do not stall waiting on them during the MCP Readiness Gate (EC-82).
static STUCK_MCP_SERVERS: OnceLock<Mutex<HashSet<String>>> = OnceLock::new();

fn stuck_mcp_servers_map() -> &'static Mutex<HashSet<String>> {
    STUCK_MCP_SERVERS.get_or_init(|| Mutex::new(HashSet::new()))
}

pub fn record_stuck_mcp_server(name: &str) {
    let trimmed = name.trim();
    if !trimmed.is_empty() {
        stuck_mcp_servers_map()
            .lock()
            .unwrap()
            .insert(trimmed.to_string());
    }
}

pub fn is_mcp_server_known_stuck(name: &str) -> bool {
    stuck_mcp_servers_map()
        .lock()
        .unwrap()
        .contains(name.trim())
}

pub fn clear_stuck_mcp_servers_for_test() {
    stuck_mcp_servers_map().lock().unwrap().clear();
}

/// Gate protecting Claude Code's prompt cache by holding the first prompt until external MCP
/// servers exit `pending` status (2 consecutive stable beats, 200ms poll, 30s max hold).
#[derive(Debug, Clone)]
pub struct McpReadinessGate {
    pending: HashSet<String>,
    stable_beats: u8,
    released: bool,
}

impl Default for McpReadinessGate {
    fn default() -> Self {
        Self::new()
    }
}

impl McpReadinessGate {
    pub fn new() -> Self {
        Self {
            pending: HashSet::new(),
            stable_beats: 0,
            released: false,
        }
    }

    /// Updates readiness from a Claude `system/init` or status `mcp_servers` array.
    pub fn observe_servers(&mut self, servers: &[Value]) {
        self.pending.clear();
        for s in servers {
            let name = s
                .get("name")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            if name.is_empty() {
                continue;
            }
            let status = s
                .get("status")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            if status == "failed" || status == "error" {
                record_stuck_mcp_server(name);
            } else if (status == "pending" || status == "connecting")
                && !is_mcp_server_known_stuck(name)
            {
                self.pending.insert(name.to_string());
            }
        }
        if self.pending.is_empty() {
            self.stable_beats = self.stable_beats.saturating_add(1);
            if self.stable_beats >= 2 {
                self.released = true;
            }
        } else {
            self.stable_beats = 0;
        }
    }

    pub fn poll_tick(&mut self) -> bool {
        if self.pending.is_empty() {
            self.stable_beats = self.stable_beats.saturating_add(1);
            if self.stable_beats >= 2 {
                self.released = true;
            }
        } else {
            self.stable_beats = 0;
        }
        self.released
    }

    pub fn force_timeout_release(&mut self) {
        for name in self.pending.drain() {
            record_stuck_mcp_server(&name);
        }
        self.released = true;
    }

    pub fn is_released(&self) -> bool {
        self.released
    }

    pub fn pending_count(&self) -> usize {
        self.pending.len()
    }
}

pub struct ClaudeCodeDriver;

impl ClaudeCodeDriver {
    pub fn default_models() -> Vec<ModelInfo> {
        vec![
            ModelInfo {
                id: "sonnet".to_string(),
                name: "Claude Sonnet (Default)".to_string(),
            },
            ModelInfo {
                id: "opus".to_string(),
                name: "Claude Opus (Deep Reasoning)".to_string(),
            },
            ModelInfo {
                id: "haiku".to_string(),
                name: "Claude Haiku (Fast)".to_string(),
            },
            ModelInfo {
                id: "claude-sonnet-4-5".to_string(),
                name: "Claude Sonnet 4.5".to_string(),
            },
            ModelInfo {
                id: "claude-opus-4-1".to_string(),
                name: "Claude Opus 4.1".to_string(),
            },
        ]
    }

    pub fn capabilities_static() -> ProviderCapabilities {
        ProviderCapabilities {
            streaming_thoughts: true,
            interactive_approval: true,
            interactive_choice: true,
            multimodal_images: true,
            live_model_switch: true,
            live_mode_switch: true,
            reasoning_effort: true,
            local_history_zero_spawn: true,
            inline_diff: true,
            modes: vec![
                "default".to_string(),
                "plan".to_string(),
                "accept-edits".to_string(),
                "auto".to_string(),
            ],
            efforts: vec![
                "low".to_string(),
                "medium".to_string(),
                "high".to_string(),
            ],
            steer_lands: true,
            steer_withdrawable: true,
            asides: true,
            rewind: true,
            fork: true,
            carry_to: true,
            limits: true,
            schedules: true,
            idle_compact: true,
            in_app_mcp: true,
        }
    }
}

impl ProviderDriver for ClaudeCodeDriver {
    fn id(&self) -> ProviderId {
        ProviderId::ClaudeCode
    }

    fn capabilities(&self) -> ProviderCapabilities {
        Self::capabilities_static()
    }

    fn list_models(&self, _executable: &str) -> Result<Vec<ModelInfo>, String> {
        Ok(Self::default_models())
    }

    fn fetch_usage(&self, _executable: &str) -> Result<UsageResponse, String> {
        let (_, kind, detail) =
            crate::providers::registry::detect_auth_zero_cost(ProviderId::ClaudeCode);
        Ok(UsageResponse {
            cached_at: chrono::Utc::now().to_rfc3339(),
            parsed: None,
            raw_text: format!("Claude Code auth ({:?}): {}", kind, detail),
        })
    }

    fn list_local_conversations(&self) -> Vec<AcpConversationSummary> {
        list_local_claude_conversations()
    }
}

/// Maps Gravity Remote's normalized `AgentMode` into Claude Code's `--permission-mode` value.
pub fn map_mode_to_claude_permission_mode(mode: &str) -> &'static str {
    match mode.trim().to_ascii_lowercase().as_str() {
        "plan" => "plan",
        "accept-edits" | "acceptedits" | "accept_edits" => "acceptEdits",
        "auto" | "bypass" | "bypasspermissions" => "bypassPermissions",
        _ => "default",
    }
}

#[derive(Debug, Clone)]
pub enum ClaudeIncoming {
    Line(Value),
    Exited(Option<i32>),
}

/// Image payload for Claude `stream-json` multimodal `user` messages.
#[derive(Debug, Clone)]
pub struct ClaudeImageInput {
    pub mime_type: String,
    pub base64_data: String,
}

/// Bidirectional NDJSON subprocess wrapper for `claude -p --input-format stream-json --output-format stream-json`.
pub struct ClaudeProcess {
    child: Child,
    stdin: ChildStdin,
    next_req_id: AtomicU64,
    stderr_ring: Arc<Mutex<VecDeque<String>>>,
    job: Option<ProcessJobObject>,
}

impl ClaudeProcess {
    pub fn spawn(
        claude_exe: &str,
        cwd: &Path,
        model: Option<&str>,
        mode: &str,
        resume_session_id: Option<&str>,
    ) -> Result<(Self, mpsc::Receiver<ClaudeIncoming>), String> {
        Self::spawn_with_mcp_config(claude_exe, cwd, model, mode, resume_session_id, None)
    }

    pub fn spawn_with_mcp_config(
        claude_exe: &str,
        cwd: &Path,
        model: Option<&str>,
        mode: &str,
        resume_session_id: Option<&str>,
        mcp_config_path: Option<&Path>,
    ) -> Result<(Self, mpsc::Receiver<ClaudeIncoming>), String> {
        Self::spawn_with_mcp_and_env(claude_exe, cwd, model, mode, resume_session_id, mcp_config_path, &[])
    }

    pub fn spawn_with_mcp_and_env(
        claude_exe: &str,
        cwd: &Path,
        model: Option<&str>,
        mode: &str,
        resume_session_id: Option<&str>,
        mcp_config_path: Option<&Path>,
        extra_env: &[(String, String)],
    ) -> Result<(Self, mpsc::Receiver<ClaudeIncoming>), String> {
        let perm_mode = map_mode_to_claude_permission_mode(mode);
        let mut args: Vec<String> = vec![
            "-p".to_string(),
            "--input-format".to_string(),
            "stream-json".to_string(),
            "--output-format".to_string(),
            "stream-json".to_string(),
            "--verbose".to_string(),
            "--include-partial-messages".to_string(),
            "--permission-prompt-tool".to_string(),
            "stdio".to_string(),
            "--permission-mode".to_string(),
            perm_mode.to_string(),
        ];
        if let Some(m) = model.map(str::trim).filter(|s| !s.is_empty()) {
            args.push("--model".to_string());
            args.push(m.to_string());
        }
        if let Some(rid) = resume_session_id.map(str::trim).filter(|s| !s.is_empty()) {
            args.push("--resume".to_string());
            args.push(rid.to_string());
        }
        if let Some(mcp_path) = mcp_config_path {
            args.push("--mcp-config".to_string());
            args.push(mcp_path.to_string_lossy().to_string());
        }

        let lower = claude_exe.to_ascii_lowercase();
        let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
            let mut c = Command::new("cmd.exe");
            c.arg("/C").arg(claude_exe).args(&args);
            c
        } else {
            let mut c = Command::new(claude_exe);
            c.args(&args);
            c
        };

        cmd.current_dir(cwd)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped());
        for (k, v) in AGY_QUIET_ENVS {
            cmd.env(k, v);
        }
        for (k, v) in CLAUDE_BOOT_KILL_SWITCH_ENVS {
            cmd.env(k, v);
        }
        for (k, v) in extra_env {
            cmd.env(k, v);
        }

        #[cfg(windows)]
        {
            cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
        }

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Failed spawning '{}' (Claude Code): {}", claude_exe, e))?;

        let job = ProcessJobObject::new();
        if let (Some(ref j), Some(pid)) = (&job, child.id()) {
            let _ = j.assign_pid(pid);
        }

        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| "Failed to capture Claude stdin".to_string())?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| "Failed to capture Claude stdout".to_string())?;
        let stderr = child.stderr.take();

        let (tx, rx) = mpsc::channel::<ClaudeIncoming>(256);
        let stderr_ring: Arc<Mutex<VecDeque<String>>> = Arc::new(Mutex::new(VecDeque::with_capacity(50)));
        let stderr_ring_clone = Arc::clone(&stderr_ring);

        if let Some(err_stream) = stderr {
            tokio::spawn(async move {
                let mut reader = BufReader::new(err_stream).lines();
                while let Ok(Some(line)) = reader.next_line().await {
                    let trimmed = line.trim().to_string();
                    if trimmed.is_empty() {
                        continue;
                    }
                    if let Ok(mut guard) = stderr_ring_clone.lock() {
                        if guard.len() >= 50 {
                            guard.pop_front();
                        }
                        guard.push_back(trimmed);
                    }
                }
            });
        }

        tokio::spawn(async move {
            let mut reader = BufReader::new(stdout);
            while let Ok(Some(frame)) =
                read_bounded_ndjson_line(&mut reader, MAX_NDJSON_FRAME_BYTES).await
            {
                if let Ok(line) = frame {
                    let trimmed = line.trim();
                    if trimmed.is_empty() {
                        continue;
                    }
                    if let Ok(val) = serde_json::from_str::<Value>(trimmed) {
                        if tx.send(ClaudeIncoming::Line(val)).await.is_err() {
                            break;
                        }
                    }
                }
            }
            let _ = tx.send(ClaudeIncoming::Exited(None)).await;
        });

        Ok((
            Self {
                child,
                stdin,
                next_req_id: AtomicU64::new(1),
                stderr_ring,
                job,
            },
            rx,
        ))
    }

    pub fn stderr_tail(&self, max_lines: usize) -> String {
        if let Ok(guard) = self.stderr_ring.lock() {
            let skip = guard.len().saturating_sub(max_lines);
            guard
                .iter()
                .skip(skip)
                .cloned()
                .collect::<Vec<_>>()
                .join("\n")
        } else {
            String::new()
        }
    }

    async fn send_json_line(&mut self, payload: &Value) -> Result<(), String> {
        let mut line = serde_json::to_string(payload).map_err(|e| e.to_string())?;
        line.push('\n');
        self.stdin
            .write_all(line.as_bytes())
            .await
            .map_err(|e| format!("Claude stdin write failed: {}", e))?;
        self.stdin
            .flush()
            .await
            .map_err(|e| format!("Claude stdin flush failed: {}", e))?;
        Ok(())
    }

    pub async fn send_user_message(
        &mut self,
        text: &str,
        images: &[ClaudeImageInput],
    ) -> Result<(), String> {
        let payload = build_claude_user_message(text, images);
        self.send_json_line(&payload).await
    }

    pub async fn send_control_response(
        &mut self,
        request_id: &str,
        allow: bool,
        updated_input: Option<Value>,
        deny_message: Option<&str>,
    ) -> Result<(), String> {
        let payload = build_claude_control_response(request_id, allow, updated_input, deny_message);
        self.send_json_line(&payload).await
    }

    pub async fn send_interrupt(&mut self) -> Result<String, String> {
        let req_id = format!("ctrl_{}", self.next_req_id.fetch_add(1, Ordering::SeqCst));
        let payload = build_claude_control_request(&req_id, "interrupt", json!({}));
        self.send_json_line(&payload).await?;
        Ok(req_id)
    }

    pub async fn send_set_model(&mut self, model: &str) -> Result<String, String> {
        let req_id = format!("ctrl_{}", self.next_req_id.fetch_add(1, Ordering::SeqCst));
        let payload = build_claude_control_request(&req_id, "set_model", json!({ "model": model }));
        self.send_json_line(&payload).await?;
        Ok(req_id)
    }

    pub async fn send_set_permission_mode(&mut self, mode: &str) -> Result<String, String> {
        let req_id = format!("ctrl_{}", self.next_req_id.fetch_add(1, Ordering::SeqCst));
        let mapped = map_mode_to_claude_permission_mode(mode);
        let payload = build_claude_control_request(
            &req_id,
            "set_permission_mode",
            json!({ "mode": mapped }),
        );
        self.send_json_line(&payload).await?;
        Ok(req_id)
    }

    pub async fn terminate(&mut self) {
        if let Some(ref j) = self.job {
            j.terminate_all();
        }
        let _ = self.child.kill().await;
    }
}

pub fn build_claude_user_message(text: &str, images: &[ClaudeImageInput]) -> Value {
    if images.is_empty() {
        return json!({
            "type": "user",
            "message": {
                "role": "user",
                "content": text,
            }
        });
    }
    let mut blocks: Vec<Value> = Vec::new();
    for img in images {
        blocks.push(json!({
            "type": "image",
            "source": {
                "type": "base64",
                "media_type": img.mime_type,
                "data": img.base64_data,
            }
        }));
    }
    if !text.is_empty() {
        blocks.push(json!({
            "type": "text",
            "text": text,
        }));
    }
    json!({
        "type": "user",
        "message": {
            "role": "user",
            "content": blocks,
        }
    })
}

pub fn build_claude_control_request(request_id: &str, subtype: &str, extra: Value) -> Value {
    let mut req = json!({ "subtype": subtype });
    if let (Some(dst), Some(src)) = (req.as_object_mut(), extra.as_object()) {
        for (k, v) in src {
            dst.insert(k.clone(), v.clone());
        }
    }
    json!({
        "type": "control_request",
        "request_id": request_id,
        "request": req,
    })
}

pub fn build_claude_control_response(
    request_id: &str,
    allow: bool,
    updated_input: Option<Value>,
    deny_message: Option<&str>,
) -> Value {
    let inner = if allow {
        let mut obj = json!({ "behavior": "allow" });
        if let Some(upd) = updated_input {
            obj["updatedInput"] = upd;
        }
        obj
    } else {
        json!({
            "behavior": "deny",
            "message": deny_message.unwrap_or("Denied by user via Gravity Remote"),
        })
    };
    json!({
        "type": "control_response",
        "response": {
            "subtype": "success",
            "request_id": request_id,
            "response": inner,
        }
    })
}

/// Non-interrupting deny used for held `AskUserQuestion` / `HeldCards` during warm compact
/// so Claude does not abort the turn while waiting on Mobile input (EC-82/EC-84).
pub fn build_claude_held_card_deny_response(request_id: &str, reason: &str) -> Value {
    json!({
        "type": "control_response",
        "response": {
            "subtype": "success",
            "request_id": request_id,
            "response": {
                "behavior": "deny",
                "interrupt": false,
                "message": reason,
            }
        }
    })
}

#[derive(Debug, Clone)]
#[allow(clippy::large_enum_variant)]
pub enum ClaudeParsedItem {
    Event(ProviderEvent),
    ControlApproval {
        request_id: String,
        tool_name: String,
        input: Value,
        is_ask_user_question: bool,
    },
    ControlAck {
        request_id: String,
        ok: bool,
        error: Option<String>,
    },
}

fn infer_claude_tool_kind(tool_name: &str) -> &'static str {
    let lower = tool_name.to_ascii_lowercase();
    if lower.contains("read") || lower.contains("view") || lower.contains("cat") {
        "read"
    } else if lower.contains("edit") || lower.contains("write") || lower.contains("notebook") {
        "edit"
    } else if lower.contains("bash") || lower.contains("exec") || lower.contains("shell") {
        "execute"
    } else if lower.contains("grep") || lower.contains("glob") || lower.contains("search") || lower.contains("web") {
        "search"
    } else {
        "execute"
    }
}

fn extract_claude_tool_locations_and_diff(tool_name: &str, input: &Value) -> (Option<Value>, Option<Value>) {
    let mut locs = Vec::new();
    for key in ["file_path", "path", "notebook_path"] {
        if let Some(p) = input.get(key).and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
            let line = input.get("offset").or_else(|| input.get("line")).and_then(|v| v.as_u64());
            let mut obj = json!({ "path": p });
            if let Some(l) = line {
                obj["line"] = json!(l);
            }
            locs.push(obj);
        }
    }
    let locations = if locs.is_empty() { None } else { Some(Value::Array(locs)) };

    let diff = if tool_name.eq_ignore_ascii_case("Edit") || tool_name.eq_ignore_ascii_case("MultiEdit") {
        let old_s = input.get("old_string").and_then(|v| v.as_str());
        let new_s = input.get("new_string").and_then(|v| v.as_str());
        if old_s.is_some() || new_s.is_some() {
            Some(json!({
                "oldText": old_s.unwrap_or(""),
                "newText": new_s.unwrap_or(""),
            }))
        } else {
            None
        }
    } else if tool_name.eq_ignore_ascii_case("Write") {
        input.get("content").and_then(|v| v.as_str()).map(|content| {
            json!({
                "oldText": "",
                "newText": content.chars().take(12_000).collect::<String>(),
            })
        })
    } else {
        None
    };

    (locations, diff)
}

/// Translates a single NDJSON object from Claude Code `stream-json` stdout into normalized events.
/// `saw_partial_stream` tracks whether `stream_event` deltas were emitted for the current turn
/// so duplicate full-message text in the final `assistant` envelope is not emitted twice.
pub fn translate_claude_stream_value(
    val: &Value,
    saw_partial_stream: &mut bool,
) -> Vec<ClaudeParsedItem> {
    let mut out = Vec::new();
    let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");

    match kind {
        "system" => {
            let subtype = val.get("subtype").and_then(|v| v.as_str()).unwrap_or("");
            if subtype == "init" {
                if let Some(sid) = val.get("session_id").and_then(|v| v.as_str()) {
                    if !sid.is_empty() {
                        out.push(ClaudeParsedItem::Event(ProviderEvent::SessionReady {
                            provider_session_id: sid.to_string(),
                        }));
                    }
                }
            }
        }
        "stream_event" => {
            if let Some(ev) = val.get("event") {
                let ev_type = ev.get("type").and_then(|v| v.as_str()).unwrap_or("");
                if ev_type == "content_block_delta" {
                    if let Some(delta) = ev.get("delta") {
                        match delta.get("type").and_then(|v| v.as_str()).unwrap_or("") {
                            "text_delta" => {
                                if let Some(t) = delta.get("text").and_then(|v| v.as_str()) {
                                    if !t.is_empty() {
                                        *saw_partial_stream = true;
                                        out.push(ClaudeParsedItem::Event(ProviderEvent::TextDelta {
                                            text: t.to_string(),
                                        }));
                                    }
                                }
                            }
                            "thinking_delta" => {
                                if let Some(t) = delta.get("thinking").and_then(|v| v.as_str()) {
                                    if !t.is_empty() {
                                        *saw_partial_stream = true;
                                        out.push(ClaudeParsedItem::Event(ProviderEvent::ThoughtDelta {
                                            text: t.to_string(),
                                        }));
                                    }
                                }
                            }
                            _ => {}
                        }
                    }
                }
            }
        }
        "assistant" => {
            if let Some(blocks) = val
                .get("message")
                .and_then(|m| m.get("content"))
                .and_then(|c| c.as_array())
            {
                for block in blocks {
                    let btype = block.get("type").and_then(|v| v.as_str()).unwrap_or("");
                    match btype {
                        "thinking" if !*saw_partial_stream => {
                            if let Some(t) = block.get("thinking").and_then(|v| v.as_str()) {
                                if !t.is_empty() {
                                    out.push(ClaudeParsedItem::Event(ProviderEvent::ThoughtDelta {
                                        text: t.to_string(),
                                    }));
                                }
                            }
                        }
                        "text" if !*saw_partial_stream => {
                            if let Some(t) = block.get("text").and_then(|v| v.as_str()) {
                                if !t.is_empty() {
                                    out.push(ClaudeParsedItem::Event(ProviderEvent::TextDelta {
                                        text: t.to_string(),
                                    }));
                                }
                            }
                        }
                        "tool_use" => {
                            let call_id = block
                                .get("id")
                                .and_then(|v| v.as_str())
                                .unwrap_or("")
                                .to_string();
                            let name = block
                                .get("name")
                                .and_then(|v| v.as_str())
                                .unwrap_or("tool")
                                .to_string();
                            let input = block.get("input").cloned().unwrap_or(Value::Null);

                            if name.eq_ignore_ascii_case("TodoWrite") {
                                if let Some(todos) = input.get("todos").and_then(|v| v.as_array()) {
                                    let steps: Vec<Value> = todos
                                        .iter()
                                        .map(|t| {
                                            let title = t
                                                .get("content")
                                                .or_else(|| t.get("title"))
                                                .and_then(|v| v.as_str())
                                                .unwrap_or("")
                                                .to_string();
                                            let raw_st = t
                                                .get("status")
                                                .and_then(|v| v.as_str())
                                                .unwrap_or("pending");
                                            let status = match raw_st {
                                                "completed" => "done",
                                                other => other,
                                            };
                                            json!({ "title": title, "status": status })
                                        })
                                        .collect();
                                    out.push(ClaudeParsedItem::Event(ProviderEvent::PlanUpdated {
                                        steps: Value::Array(steps),
                                    }));
                                }
                            } else if name.eq_ignore_ascii_case("AskUserQuestion") {
                                if let Some(qs) = input.get("questions") {
                                    out.push(ClaudeParsedItem::Event(ProviderEvent::ChoicePrompt {
                                        call_id: call_id.clone(),
                                        questions: qs.clone(),
                                    }));
                                }
                            }

                            let (locations, diff) =
                                extract_claude_tool_locations_and_diff(&name, &input);
                            out.push(ClaudeParsedItem::Event(ProviderEvent::ToolCall {
                                call_id,
                                name: name.clone(),
                                args: input,
                                status: "running".to_string(),
                                kind: Some(infer_claude_tool_kind(&name).to_string()),
                                locations,
                                diff,
                                output_preview: None,
                            }));
                        }
                        _ => {}
                    }
                }
            }
        }
        "user" => {
            if let Some(blocks) = val
                .get("message")
                .and_then(|m| m.get("content"))
                .and_then(|c| c.as_array())
            {
                for block in blocks {
                    if block.get("type").and_then(|v| v.as_str()) == Some("tool_result") {
                        let call_id = block
                            .get("tool_use_id")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string();
                        let is_err = block
                            .get("is_error")
                            .and_then(|v| v.as_bool())
                            .unwrap_or(false);
                        let preview = match block.get("content") {
                            Some(Value::String(s)) => Some(s.chars().take(1200).collect()),
                            Some(Value::Array(arr)) => {
                                let joined = arr
                                    .iter()
                                    .filter_map(|item| item.get("text").and_then(|v| v.as_str()))
                                    .collect::<Vec<_>>()
                                    .join("\n");
                                if joined.is_empty() {
                                    None
                                } else {
                                    Some(joined.chars().take(1200).collect())
                                }
                            }
                            _ => None,
                        };
                        out.push(ClaudeParsedItem::Event(ProviderEvent::ToolCall {
                            call_id,
                            name: String::new(),
                            args: Value::Null,
                            status: if is_err {
                                "failed".to_string()
                            } else {
                                "completed".to_string()
                            },
                            kind: None,
                            locations: None,
                            diff: None,
                            output_preview: preview,
                        }));
                    }
                }
            }
        }
        "control_request" => {
            let request_id = val
                .get("request_id")
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .to_string();
            let req = val.get("request").unwrap_or(&Value::Null);
            let subtype = req.get("subtype").and_then(|v| v.as_str()).unwrap_or("");
            if subtype == "can_use_tool" && !request_id.is_empty() {
                let tool_name = req
                    .get("tool_name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("tool")
                    .to_string();
                let input = req.get("input").cloned().unwrap_or(Value::Null);
                let is_ask = tool_name.eq_ignore_ascii_case("AskUserQuestion");
                out.push(ClaudeParsedItem::ControlApproval {
                    request_id,
                    tool_name,
                    input,
                    is_ask_user_question: is_ask,
                });
            }
        }
        "control_response" => {
            if let Some(resp) = val.get("response") {
                let req_id = resp
                    .get("request_id")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();
                let subtype = resp.get("subtype").and_then(|v| v.as_str()).unwrap_or("");
                let ok = subtype != "error";
                let err = resp
                    .get("error")
                    .and_then(|v| v.as_str())
                    .map(|s| s.to_string());
                if !req_id.is_empty() {
                    out.push(ClaudeParsedItem::ControlAck {
                        request_id: req_id,
                        ok,
                        error: err,
                    });
                }
            }
        }
        "result" => {
            *saw_partial_stream = false;
            if let Some(usage) = val.get("usage") {
                let in_tok = usage
                    .get("input_tokens")
                    .and_then(|v| v.as_u64())
                    .unwrap_or(0);
                let cache_read = usage
                    .get("cache_read_input_tokens")
                    .and_then(|v| v.as_u64())
                    .unwrap_or(0);
                let out_tok = usage
                    .get("output_tokens")
                    .and_then(|v| v.as_u64())
                    .unwrap_or(0);
                let used = in_tok + cache_read + out_tok;
                if used > 0 {
                    out.push(ClaudeParsedItem::Event(ProviderEvent::ContextUsage {
                        used,
                        size: 200_000,
                    }));
                }
            }
            let is_err = val.get("is_error").and_then(|v| v.as_bool()).unwrap_or(false);
            if is_err {
                let msg = val
                    .get("result")
                    .or_else(|| val.get("error"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Claude Code turn failed")
                    .to_string();
                out.push(ClaudeParsedItem::Event(ProviderEvent::Error { message: msg }));
            }
            let reason = val
                .get("subtype")
                .and_then(|v| v.as_str())
                .unwrap_or("stop")
                .to_string();
            out.push(ClaudeParsedItem::Event(ProviderEvent::TurnComplete {
                finish_reason: reason,
            }));
        }
        "rate_limit_event" => {
            if let Some(info) = val
                .get("rate_limit_info")
                .or_else(|| val.get("rateLimitInfo"))
                .or_else(|| val.get("buckets"))
            {
                out.push(ClaudeParsedItem::Event(ProviderEvent::RateLimitsUpdated {
                    provider: ProviderId::ClaudeCode,
                    buckets: info.clone(),
                }));
            }
        }
        _ => {}
    }

    out
}

/// Fast local filesystem fingerprint of `~/.claude/projects` (< 0.5ms, 0 subprocesses).
pub fn claude_conversations_fingerprint() -> u64 {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return 0;
    };
    claude_conversations_fingerprint_in(&PathBuf::from(home).join(".claude").join("projects"))
}

pub fn claude_conversations_fingerprint_in(projects_dir: &Path) -> u64 {
    use std::collections::hash_map::DefaultHasher;
    use std::hash::{Hash, Hasher};

    if !projects_dir.is_dir() {
        return 0;
    }
    let mut hasher = DefaultHasher::new();
    let mut count = 0usize;
    if let Ok(proj_entries) = fs::read_dir(projects_dir) {
        for pe in proj_entries.flatten() {
            let pdir = pe.path();
            if !pdir.is_dir() {
                continue;
            }
            if let Ok(files) = fs::read_dir(&pdir) {
                for fe in files.flatten() {
                    let fpath = fe.path();
                    if fpath.extension().and_then(|e| e.to_str()) != Some("jsonl") {
                        continue;
                    }
                    if let Ok(meta) = fs::metadata(&fpath) {
                        count += 1;
                        fpath.file_name().and_then(|n| n.to_str()).unwrap_or("").hash(&mut hasher);
                        meta.len().hash(&mut hasher);
                        if let Ok(mt) = meta.modified() {
                            if let Ok(d) = mt.duration_since(std::time::UNIX_EPOCH) {
                                d.as_millis().hash(&mut hasher);
                            }
                        }
                    }
                }
            }
        }
    }
    if count == 0 {
        0
    } else {
        count.hash(&mut hasher);
        hasher.finish()
    }
}

/// Reads local Claude Code conversation summaries from `~/.claude/projects/<encoded>/*.jsonl`
/// with 0 subprocesses, extracting the real `cwd` inside JSONL (handles spaces & Unicode paths).
pub fn list_local_claude_conversations() -> Vec<AcpConversationSummary> {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return Vec::new();
    };
    list_local_claude_conversations_in(&PathBuf::from(home).join(".claude").join("projects"))
}

pub fn list_local_claude_conversations_in(projects_dir: &Path) -> Vec<AcpConversationSummary> {
    if !projects_dir.is_dir() {
        return Vec::new();
    }
    let mut by_id: HashMap<String, AcpConversationSummary> = HashMap::new();

    if let Ok(proj_entries) = fs::read_dir(projects_dir) {
        for pe in proj_entries.flatten() {
            let pdir = pe.path();
            if !pdir.is_dir() {
                continue;
            }
            let Ok(files) = fs::read_dir(&pdir) else {
                continue;
            };
            for fe in files.flatten() {
                let fpath = fe.path();
                if fpath.extension().and_then(|e| e.to_str()) != Some("jsonl") {
                    continue;
                }
                let stem = fpath
                    .file_stem()
                    .and_then(|s| s.to_str())
                    .unwrap_or("")
                    .to_string();
                if stem.is_empty() || stem.starts_with("agent-") {
                    continue;
                }
                if let Some(summary) = parse_claude_jsonl_summary(&fpath, &stem) {
                    let replace = by_id
                        .get(&summary.session_id)
                        .map(|prev| summary.updated_at > prev.updated_at)
                        .unwrap_or(true);
                    if replace {
                        by_id.insert(summary.session_id.clone(), summary);
                    }
                }
            }
        }
    }

    let mut out: Vec<AcpConversationSummary> = by_id.into_values().collect();
    out.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
    out.truncate(200);
    out
}

fn parse_claude_jsonl_summary(path: &Path, fallback_id: &str) -> Option<AcpConversationSummary> {
    let file = fs::File::open(path).ok()?;
    let meta = file.metadata().ok();
    let reader = StdBufReader::new(file);

    let mut session_id = fallback_id.to_string();
    let mut cwd = String::new();
    let mut title = String::new();
    let mut updated_at = String::new();

    for line in reader.lines().take(40).flatten() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        if let Some(sid) = val.get("sessionId").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
            session_id = sid.to_string();
        }
        if cwd.is_empty() {
            if let Some(c) = val.get("cwd").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                cwd = crate::config::normalize_windows_path_str(c);
            }
        }
        if let Some(ts) = val.get("timestamp").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
            if ts > updated_at.as_str() {
                updated_at = ts.to_string();
            }
        }
        if title.is_empty()
            && val.get("type").and_then(|v| v.as_str()) == Some("user")
            && !val.get("isMeta").and_then(|v| v.as_bool()).unwrap_or(false)
        {
            let content = val.get("message").and_then(|m| m.get("content"));
            let text = match content {
                Some(Value::String(s)) => s.trim().to_string(),
                Some(Value::Array(arr)) => arr
                    .iter()
                    .filter_map(|b| {
                        if b.get("type").and_then(|t| t.as_str()) == Some("text") {
                            b.get("text").and_then(|t| t.as_str())
                        } else {
                            None
                        }
                    })
                    .collect::<Vec<_>>()
                    .join(" ")
                    .trim()
                    .to_string(),
                _ => String::new(),
            };
            if !text.is_empty() && !text.starts_with("<command-") {
                title = text.lines().next().unwrap_or("").trim().chars().take(80).collect();
            }
        }
    }

    if let Some(m) = meta {
        if let Ok(mt) = m.modified() {
            let dt: chrono::DateTime<chrono::Utc> = mt.into();
            let mtime_iso = dt.to_rfc3339();
            if mtime_iso > updated_at {
                updated_at = mtime_iso;
            }
        }
    }
    if updated_at.is_empty() {
        updated_at = chrono::Utc::now().to_rfc3339();
    }
    if title.is_empty() {
        title = "Claude Code session".to_string();
    }

    Some(AcpConversationSummary {
        session_id,
        cwd,
        title,
        updated_at,
        app_data_dir: "claude_code".to_string(),
    })
}

/// Finds a Claude Code conversation `.jsonl` file under `~/.claude/projects/` by `session_id` or file stem.
pub fn find_claude_jsonl_path(session_id: &str) -> Option<PathBuf> {
    let home = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME"))?;
    let projects_dir = PathBuf::from(home).join(".claude").join("projects");
    find_claude_jsonl_path_in(&projects_dir, session_id)
}

pub fn find_claude_jsonl_path_in(projects_dir: &Path, session_id: &str) -> Option<PathBuf> {
    let target = session_id.trim();
    if target.is_empty() || !projects_dir.is_dir() {
        return None;
    }
    let proj_dirs = fs::read_dir(projects_dir).ok()?;
    for entry in proj_dirs.flatten() {
        let dir = entry.path();
        if !dir.is_dir() {
            continue;
        }
        let direct = dir.join(format!("{}.jsonl", target));
        if direct.is_file() {
            return Some(direct);
        }
        if let Ok(files) = fs::read_dir(&dir) {
            for f in files.flatten() {
                let fp = f.path();
                if fp.extension().and_then(|e| e.to_str()) != Some("jsonl") {
                    continue;
                }
                if let Some(stem) = fp.file_stem().and_then(|s| s.to_str()) {
                    if stem == target {
                        return Some(fp);
                    }
                }
            }
        }
    }
    None
}

/// Parses a full Claude Code JSONL transcript (`type: user | assistant | tool_result`) into
/// normalized Gravity Remote WS event payloads (`user_message`, `thought_delta`, `text_delta`,
/// `tool_call`, `tool_call_update`, `turn_complete`) with zero subprocesses (`EC-107`).
pub fn load_claude_jsonl_messages_from_path(path: &Path) -> Result<Vec<Value>, String> {
    let file = fs::File::open(path).map_err(|e| format!("Failed opening Claude JSONL: {}", e))?;
    let reader = StdBufReader::new(file);
    let mut events: Vec<Value> = Vec::new();
    let mut turn_open = false;

    for raw_line in reader.lines() {
        let Ok(line) = raw_line else {
            continue;
        };
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        let top_type = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
        if val.get("isMeta").and_then(|v| v.as_bool()).unwrap_or(false) {
            continue;
        }

        if top_type == "user" {
            let content = val.get("message").and_then(|m| m.get("content"));
            let mut text_parts = Vec::new();
            let mut tool_results = Vec::new();

            match content {
                Some(Value::String(s)) => {
                    let t = s.trim();
                    if !t.is_empty() && !t.starts_with("<command-") {
                        text_parts.push(t.to_string());
                    }
                }
                Some(Value::Array(arr)) => {
                    for b in arr {
                        let bt = b.get("type").and_then(|v| v.as_str()).unwrap_or("");
                        match bt {
                            "text" => {
                                if let Some(t) = b.get("text").and_then(|v| v.as_str()) {
                                    let trimmed_t = t.trim();
                                    if !trimmed_t.is_empty() && !trimmed_t.starts_with("<command-") {
                                        text_parts.push(trimmed_t.to_string());
                                    }
                                }
                            }
                            "tool_result" => {
                                let call_id = b
                                    .get("tool_use_id")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("")
                                    .to_string();
                                let is_err = b.get("is_error").and_then(|v| v.as_bool()).unwrap_or(false);
                                let preview = match b.get("content") {
                                    Some(Value::String(s)) => s.chars().take(600).collect(),
                                    Some(Value::Array(items)) => items
                                        .iter()
                                        .filter_map(|x| x.get("text").and_then(|t| t.as_str()))
                                        .collect::<Vec<_>>()
                                        .join("\n")
                                        .chars()
                                        .take(600)
                                        .collect(),
                                    _ => String::new(),
                                };
                                tool_results.push((call_id, is_err, preview));
                            }
                            _ => {}
                        }
                    }
                }
                _ => {}
            }

            for (call_id, is_err, preview) in tool_results {
                if !call_id.is_empty() {
                    events.push(json!({
                        "type": "tool_call_update",
                        "call_id": call_id,
                        "status": if is_err { "failed" } else { "completed" },
                        "output_preview": preview,
                    }));
                }
            }

            if !text_parts.is_empty() {
                if turn_open {
                    events.push(json!({ "type": "turn_complete", "finish_reason": "end_turn" }));
                    turn_open = false;
                }
                events.push(json!({
                    "type": "user_message",
                    "text": text_parts.join("\n"),
                }));
            }
        } else if top_type == "assistant" {
            let Some(blocks) = val
                .get("message")
                .and_then(|m| m.get("content"))
                .and_then(|c| c.as_array())
            else {
                continue;
            };
            for b in blocks {
                let bt = b.get("type").and_then(|v| v.as_str()).unwrap_or("");
                match bt {
                    "thinking" => {
                        if let Some(th) = b.get("thinking").and_then(|v| v.as_str()) {
                            if !th.is_empty() {
                                events.push(json!({ "type": "thought_delta", "text": th }));
                                turn_open = true;
                            }
                        }
                    }
                    "text" => {
                        if let Some(txt) = b.get("text").and_then(|v| v.as_str()) {
                            if !txt.is_empty() {
                                events.push(json!({ "type": "text_delta", "text": txt }));
                                turn_open = true;
                            }
                        }
                    }
                    "tool_use" => {
                        let call_id = b
                            .get("id")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string();
                        let name = b
                            .get("name")
                            .and_then(|v| v.as_str())
                            .unwrap_or("tool")
                            .to_string();
                        let input = b.get("input").cloned().unwrap_or(Value::Null);
                        let (locs, diff) = extract_claude_tool_locations_and_diff(&name, &input);
                        let mut ev = json!({
                            "type": "tool_call",
                            "call_id": call_id,
                            "name": name,
                            "args": input,
                            "status": "completed",
                        });
                        if let Some(l) = locs {
                            ev["locations"] = l;
                        }
                        if let Some(d) = diff {
                            ev["diff"] = d;
                        }
                        events.push(ev);
                        turn_open = true;
                    }
                    _ => {}
                }
            }
        }
    }

    if turn_open {
        events.push(json!({ "type": "turn_complete", "finish_reason": "end_turn" }));
    }
    Ok(events)
}

pub fn load_claude_jsonl_messages(session_id: &str) -> Result<Vec<Value>, String> {
    let path = find_claude_jsonl_path(session_id)
        .ok_or_else(|| format!("Claude JSONL transcript not found for '{}'", session_id))?;
    load_claude_jsonl_messages_from_path(&path)
}

/// Discovers Claude Code project capabilities (`CLAUDE.md`, `.claude/commands`, `.claude/skills`, `.mcp.json`, `~/.claude.json`).
pub fn discover_claude_capabilities(project_dir: Option<&Path>) -> (Vec<String>, Vec<String>, bool, Vec<Value>) {
    let mut skills = Vec::new();
    let mut mcps = Vec::new();
    let mut commands = Vec::new();
    let mut seen_skills = HashSet::new();
    let mut seen_mcps = HashSet::new();
    let mut has_claude_md = false;

    if let Some(p) = project_dir {
        if p.join("CLAUDE.md").is_file() || p.join(".claude").join("CLAUDE.md").is_file() {
            has_claude_md = true;
        }
        let cmds_dir = p.join(".claude").join("commands");
        if let Ok(entries) = fs::read_dir(&cmds_dir) {
            for e in entries.flatten() {
                let path = e.path();
                if path.extension().and_then(|x| x.to_str()) == Some("md") {
                    if let Some(stem) = path.file_stem().and_then(|s| s.to_str()) {
                        commands.push(json!({
                            "name": format!("/{}", stem),
                            "description": format!("Claude command (.claude/commands/{}.md)", stem),
                        }));
                    }
                }
            }
        }
        let proj_skills = p.join(".claude").join("skills");
        if let Ok(entries) = fs::read_dir(&proj_skills) {
            for e in entries.flatten() {
                let sp = e.path();
                if sp.is_dir() && sp.join("SKILL.md").is_file() {
                    if let Some(name) = sp.file_name().and_then(|s| s.to_str()) {
                        if seen_skills.insert(name.to_string()) {
                            skills.push(name.to_string());
                        }
                    }
                }
            }
        }
        let mcp_json = p.join(".mcp.json");
        if let Ok(raw) = fs::read_to_string(&mcp_json) {
            if let Ok(val) = serde_json::from_str::<Value>(&raw) {
                if let Some(obj) = val.get("mcpServers").and_then(|v| v.as_object()) {
                    for k in obj.keys() {
                        if seen_mcps.insert(k.clone()) {
                            mcps.push(k.clone());
                        }
                    }
                }
            }
        }
    }

    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        let h = PathBuf::from(home);
        let user_skills = h.join(".claude").join("skills");
        if let Ok(entries) = fs::read_dir(&user_skills) {
            for e in entries.flatten() {
                let sp = e.path();
                if sp.is_dir() && sp.join("SKILL.md").is_file() {
                    if let Some(name) = sp.file_name().and_then(|s| s.to_str()) {
                        if seen_skills.insert(name.to_string()) {
                            skills.push(name.to_string());
                        }
                    }
                }
            }
        }
        if let Ok(raw) = fs::read_to_string(h.join(".claude.json")) {
            if let Ok(val) = serde_json::from_str::<Value>(&raw) {
                if let Some(obj) = val.get("mcpServers").and_then(|v| v.as_object()) {
                    for k in obj.keys() {
                        if seen_mcps.insert(k.clone()) {
                            mcps.push(k.clone());
                        }
                    }
                }
            }
        }
    }

    skills.sort();
    mcps.sort();
    (skills, mcps, has_claude_md, commands)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_claude_mode_mapping() {
        assert_eq!(map_mode_to_claude_permission_mode("default"), "default");
        assert_eq!(map_mode_to_claude_permission_mode("plan"), "plan");
        assert_eq!(map_mode_to_claude_permission_mode("accept-edits"), "acceptEdits");
        assert_eq!(map_mode_to_claude_permission_mode("auto"), "bypassPermissions");
    }

    #[test]
    fn test_golden_fixture_claude_stream_json_codec() {
        let mut saw_partial = false;

        // 1. system/init -> SessionReady
        let init = json!({"type":"system","subtype":"init","session_id":"cld-sess-42"});
        let evs = translate_claude_stream_value(&init, &mut saw_partial);
        assert!(matches!(
            evs.first(),
            Some(ClaudeParsedItem::Event(ProviderEvent::SessionReady { provider_session_id }))
            if provider_session_id == "cld-sess-42"
        ));

        // 2. stream_event thinking_delta & text_delta
        let think = json!({
            "type":"stream_event",
            "event":{"type":"content_block_delta","delta":{"type":"thinking_delta","thinking":"Inspecting..."}}
        });
        let evs_t = translate_claude_stream_value(&think, &mut saw_partial);
        assert!(matches!(
            evs_t.first(),
            Some(ClaudeParsedItem::Event(ProviderEvent::ThoughtDelta { text })) if text == "Inspecting..."
        ));
        assert!(saw_partial);

        // 3. assistant message with Edit tool_use (extracts inline diff & locations) + TodoWrite (PlanUpdated)
        //    AND text block skipped because saw_partial == true (no duplicate text)
        let asst = json!({
            "type":"assistant",
            "message":{
                "content":[
                    {"type":"text","text":"Should not duplicate"},
                    {"type":"tool_use","id":"tu_1","name":"Edit","input":{"file_path":"D:\\repo\\main.rs","old_string":"let a = 1;","new_string":"let a = 2;"}},
                    {"type":"tool_use","id":"tu_2","name":"TodoWrite","input":{"todos":[{"content":"Fix bug","status":"completed"},{"content":"Run tests","status":"in_progress"}]}}
                ]
            }
        });
        let evs_a = translate_claude_stream_value(&asst, &mut saw_partial);
        assert!(evs_a.iter().all(|e| !matches!(e, ClaudeParsedItem::Event(ProviderEvent::TextDelta { .. }))));
        assert!(evs_a.iter().any(|e| matches!(
            e,
            ClaudeParsedItem::Event(ProviderEvent::ToolCall { name, diff: Some(_), locations: Some(_), .. })
            if name == "Edit"
        )));
        assert!(evs_a.iter().any(|e| matches!(
            e,
            ClaudeParsedItem::Event(ProviderEvent::PlanUpdated { .. })
        )));

        // 4. control_request can_use_tool (Bash approval + AskUserQuestion)
        let ctrl_bash = json!({
            "type":"control_request",
            "request_id":"req_bash_1",
            "request":{"subtype":"can_use_tool","tool_name":"Bash","input":{"command":"cargo test"}}
        });
        let evs_cb = translate_claude_stream_value(&ctrl_bash, &mut saw_partial);
        assert!(matches!(
            evs_cb.first(),
            Some(ClaudeParsedItem::ControlApproval { request_id, tool_name, is_ask_user_question: false, .. })
            if request_id == "req_bash_1" && tool_name == "Bash"
        ));

        let ctrl_ask = json!({
            "type":"control_request",
            "request_id":"req_ask_1",
            "request":{"subtype":"can_use_tool","tool_name":"AskUserQuestion","input":{"questions":[{"question":"Deploy?"}]}}
        });
        let evs_ca = translate_claude_stream_value(&ctrl_ask, &mut saw_partial);
        assert!(matches!(
            evs_ca.first(),
            Some(ClaudeParsedItem::ControlApproval { is_ask_user_question: true, .. })
        ));

        // 5. result -> ContextUsage + TurnComplete + resets saw_partial
        let res = json!({
            "type":"result","subtype":"success","is_error":false,
            "usage":{"input_tokens":1200,"cache_read_input_tokens":300,"output_tokens":450}
        });
        let evs_r = translate_claude_stream_value(&res, &mut saw_partial);
        assert!(!saw_partial);
        assert!(evs_r.iter().any(|e| matches!(
            e,
            ClaudeParsedItem::Event(ProviderEvent::ContextUsage { used: 1950, .. })
        )));
        assert!(evs_r.iter().any(|e| matches!(
            e,
            ClaudeParsedItem::Event(ProviderEvent::TurnComplete { .. })
        )));
    }

    #[test]
    fn test_ec54_claude_local_history_with_unicode_windows_path() {
        let tmp = std::env::temp_dir().join(format!("gr_claude_hist_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        let proj_dir = tmp.join("D--Du-an-My-App");
        fs::create_dir_all(&proj_dir).unwrap();
        let jsonl = proj_dir.join("sess-vn-1.jsonl");
        let content = concat!(
            "{\"type\":\"user\",\"sessionId\":\"sess-vn-1\",\"cwd\":\"D:\\\\Dự án\\\\My App\",\"timestamp\":\"2026-12-07T10:00:00Z\",\"message\":{\"role\":\"user\",\"content\":\"Sửa lỗi Unicode path\"}}\n",
            "{\"type\":\"assistant\",\"sessionId\":\"sess-vn-1\",\"timestamp\":\"2026-12-07T10:01:00Z\",\"message\":{\"role\":\"assistant\",\"content\":[{\"type\":\"text\",\"text\":\"OK\"}]}}\n"
        );
        fs::write(&jsonl, content).unwrap();
        // Subagent file must be ignored
        fs::write(proj_dir.join("agent-sub1.jsonl"), content).unwrap();

        let list = list_local_claude_conversations_in(&tmp);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].session_id, "sess-vn-1");
        assert_eq!(list[0].cwd, "D:\\Dự án\\My App");
        assert_eq!(list[0].title, "Sửa lỗi Unicode path");
        assert_eq!(list[0].app_data_dir, "claude_code");
        assert_ne!(claude_conversations_fingerprint_in(&tmp), 0);

        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec82_claude_kill_switches_mcp_gate_and_held_card_deny() {
        assert_eq!(CLAUDE_BOOT_KILL_SWITCH_ENVS.len(), 6);
        assert!(CLAUDE_BOOT_KILL_SWITCH_ENVS.iter().any(|(k, v)| *k == "DISABLE_AUTOUPDATER" && *v == "1"));
        assert!(CLAUDE_BOOT_KILL_SWITCH_ENVS.iter().any(|(k, v)| *k == "CLAUDE_CODE_DISABLE_CRON" && *v == "1"));

        clear_stuck_mcp_servers_for_test();
        let mut gate = McpReadinessGate::new();
        gate.observe_servers(&[
            json!({"name": "slow_mcp", "status": "pending"}),
            json!({"name": "broken_mcp", "status": "failed"}),
        ]);
        assert!(!gate.is_released());
        assert_eq!(gate.pending_count(), 1);
        assert!(is_mcp_server_known_stuck("broken_mcp"));

        // 2 consecutive stable polls release the gate
        gate.observe_servers(&[json!({"name": "slow_mcp", "status": "connected"})]);
        assert!(!gate.is_released());
        assert!(gate.poll_tick());

        // Timeout records remaining pending server in STUCK_MCP_SERVERS
        let mut gate2 = McpReadinessGate::new();
        gate2.observe_servers(&[json!({"name": "hanging_mcp", "status": "pending"})]);
        gate2.force_timeout_release();
        assert!(gate2.is_released());
        assert!(is_mcp_server_known_stuck("hanging_mcp"));

        // New gate ignores known-stuck servers immediately
        let mut gate3 = McpReadinessGate::new();
        gate3.observe_servers(&[json!({"name": "hanging_mcp", "status": "pending"})]);
        assert_eq!(gate3.pending_count(), 0);
        clear_stuck_mcp_servers_for_test();

        let deny = build_claude_held_card_deny_response("req_9", "Held on mobile");
        assert_eq!(deny["response"]["response"]["behavior"], "deny");
        assert_eq!(deny["response"]["response"]["interrupt"], false);
    }

    #[test]
    fn test_ec107_load_claude_jsonl_messages_full_replay() {
        let dir = std::env::temp_dir().join(format!("gr_claude_full_{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let file = dir.join("claude-full-1.jsonl");
        let lines = [
            json!({"type":"user","sessionId":"claude-full-1","cwd":"D:\\App","message":{"role":"user","content":"Refactor auth.rs"}}),
            json!({"type":"assistant","message":{"role":"assistant","content":[{"type":"thinking","thinking":"Checking auth.rs"},{"type":"text","text":"Updating token validation."},{"type":"tool_use","id":"tu_e1","name":"Edit","input":{"file_path":"D:\\App\\auth.rs","old_string":"a","new_string":"b"}}]}}),
            json!({"type":"user","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"tu_e1","content":"Edited cleanly"}]}}),
        ];
        let body = lines.iter().map(|v| v.to_string()).collect::<Vec<_>>().join("\n");
        fs::write(&file, body).unwrap();

        let events = load_claude_jsonl_messages_from_path(&file).unwrap();
        assert!(events.iter().any(|e| e["type"] == "user_message" && e["text"] == "Refactor auth.rs"));
        assert!(events.iter().any(|e| e["type"] == "thought_delta" && e["text"] == "Checking auth.rs"));
        assert!(events.iter().any(|e| e["type"] == "text_delta" && e["text"] == "Updating token validation."));
        assert!(events.iter().any(|e| e["type"] == "tool_call" && e["name"] == "Edit" && e["diff"].is_object()));
        assert!(events.iter().any(|e| e["type"] == "tool_call_update" && e["call_id"] == "tu_e1" && e["status"] == "completed"));

        let _ = fs::remove_dir_all(&dir);
    }
}
