use std::collections::{HashMap, HashSet, VecDeque};
use std::fs;
use std::io::{BufRead, BufReader as StdBufReader};
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::process::{Child, ChildStdin, Command};
use tokio::sync::mpsc;

use crate::acp::{
    classify_jsonrpc_message, read_bounded_ndjson_line, AcpConversationSummary, AcpIncoming,
    MAX_NDJSON_FRAME_BYTES,
};
use crate::agy::{ModelInfo, UsageResponse, AGY_QUIET_ENVS};
use crate::providers::{ProviderCapabilities, ProviderDriver, ProviderEvent, ProviderId};
use crate::win::{atomic_write_bytes, run_hidden_cmd_with_env, ProcessJobObject};
#[cfg(windows)]
use crate::win::HIDDEN_BG_CREATION_FLAGS;

/// 25+ noisy Codex app-server internal notifications opted out during `initialize` (EC-81).
pub const CODEX_OPT_OUT_NOTIFICATIONS: &[&str] = &[
    "codex/event/raw_response_item",
    "codex/event/raw_delta",
    "codex/event/agent_message_delta",
    "codex/event/agent_message_content_delta",
    "codex/event/reasoning_content_delta",
    "codex/event/reasoning_raw_delta",
    "codex/event/exec_command_output_delta",
    "codex/event/exec_command_begin",
    "codex/event/exec_command_end",
    "codex/event/token_count_raw",
    "codex/event/token_count",
    "codex/event/mcp_startup_update",
    "codex/event/mcp_startup_complete",
    "codex/event/mcp_tool_call_begin",
    "codex/event/mcp_tool_call_end",
    "codex/event/telemetry_event",
    "codex/event/telemetry_metric",
    "codex/event/turn_diff",
    "codex/event/task_started",
    "codex/event/task_complete",
    "codex/event/stream_error",
    "codex/event/background_event",
    "codex/event/patch_apply_begin",
    "codex/event/patch_apply_end",
    "codex/event/web_search_begin",
    "codex/event/web_search_end",
    "codex/event/session_configured",
];

/// Retry backoff schedule for `-32001` (`SERVER_OVERLOADED`) JSON-RPC responses (EC-81).
pub fn codex_overloaded_backoff_ms(attempt: usize) -> Option<u64> {
    match attempt {
        0 => Some(250),
        1 => Some(500),
        2 => Some(1000),
        _ => None,
    }
}

pub fn build_codex_initialize_params(version: &str) -> Value {
    json!({
        "clientInfo": {
            "name": "gravity-remote",
            "version": version,
        },
        "capabilities": {
            "optOutNotificationMethods": CODEX_OPT_OUT_NOTIFICATIONS,
        },
        "optOutNotificationMethods": CODEX_OPT_OUT_NOTIFICATIONS,
    })
}

pub fn build_codex_thread_resume_params(thread_id: &str) -> Value {
    json!({
        "threadId": thread_id,
        "excludeTurns": true,
    })
}

pub fn clamp_codex_reasoning_effort(
    requested: Option<&str>,
    supported: &[String],
) -> Option<String> {
    let req = requested.map(str::trim).filter(|s| !s.is_empty())?;
    if supported.is_empty() {
        return Some(req.to_string());
    }
    if let Some(exact) = supported.iter().find(|s| s.eq_ignore_ascii_case(req)) {
        return Some(exact.clone());
    }
    let rank = |val: &str| -> i32 {
        match val.to_ascii_lowercase().as_str() {
            "minimal" | "none" => 0,
            "low" => 1,
            "medium" => 2,
            "high" => 3,
            "xhigh" | "max" => 4,
            _ => 2,
        }
    };
    let req_rank = rank(req);
    supported
        .iter()
        .min_by_key(|s| (rank(s) - req_rank).abs())
        .cloned()
}

/// Resolves both `cwd` and, if `cwd/.git` is a linked worktree file (`gitdir: ...`), its main
/// repo root via `commondir`, and marks them trusted in `~/.codex/config.toml` (EC-81).
pub fn ensure_codex_worktree_trusted(cwd: &Path) -> Result<Vec<PathBuf>, String> {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return Ok(Vec::new());
    };
    let codex_cfg = PathBuf::from(home).join(".codex").join("config.toml");
    ensure_codex_worktree_trusted_in(cwd, &codex_cfg)
}

pub fn ensure_codex_worktree_trusted_in(
    cwd: &Path,
    config_toml_path: &Path,
) -> Result<Vec<PathBuf>, String> {
    let mut roots = vec![cwd.to_path_buf()];
    let dot_git = cwd.join(".git");
    if dot_git.is_file() {
        if let Ok(raw) = fs::read_to_string(&dot_git) {
            if let Some(gitdir_line) = raw.lines().find(|l| l.trim_start().starts_with("gitdir:")) {
                let raw_dir = gitdir_line.trim_start().trim_start_matches("gitdir:").trim();
                let gitdir_path = if Path::new(raw_dir).is_absolute() {
                    PathBuf::from(raw_dir)
                } else {
                    cwd.join(raw_dir)
                };
                let commondir_file = gitdir_path.join("commondir");
                if let Ok(common_raw) = fs::read_to_string(&commondir_file) {
                    let common_rel = common_raw.trim();
                    let common_git = if Path::new(common_rel).is_absolute() {
                        PathBuf::from(common_rel)
                    } else {
                        gitdir_path.join(common_rel)
                    };
                    if let Some(main_root) = fs::canonicalize(&common_git)
                        .ok()
                        .and_then(|p| p.parent().map(|pp| pp.to_path_buf()))
                        .or_else(|| common_git.parent().map(|pp| pp.to_path_buf()))
                    {
                        let cleaned = crate::win::clean_windows_path(&main_root);
                        if !roots.iter().any(|r| r == &cleaned) {
                            roots.push(cleaned);
                        }
                    }
                }
            }
        }
    }

    let mut content = fs::read_to_string(config_toml_path).unwrap_or_default();
    let mut updated = false;
    for root in &roots {
        let norm = root.to_string_lossy().replace('\\', "/");
        let section_header = format!("[projects.\"{}\"]", norm);
        let alt_header = format!("[projects.'{}']", norm);
        if !content.contains(&section_header) && !content.contains(&alt_header) {
            if !content.is_empty() && !content.ends_with('\n') {
                content.push('\n');
            }
            content.push_str(&format!("\n{}\ntrust_level = \"trusted\"\n", section_header));
            updated = true;
        }
    }
    if updated {
        if let Some(parent) = config_toml_path.parent() {
            fs::create_dir_all(parent).map_err(|e| e.to_string())?;
        }
        atomic_write_bytes(config_toml_path, content.as_bytes())?;
    }
    Ok(roots)
}

pub struct CodexDriver;

impl CodexDriver {
    pub fn default_models() -> Vec<ModelInfo> {
        vec![
            ModelInfo {
                id: "gpt-5.3-codex".to_string(),
                name: "GPT-5.3 Codex (Default)".to_string(),
            },
            ModelInfo {
                id: "gpt-5.2-codex".to_string(),
                name: "GPT-5.2 Codex".to_string(),
            },
            ModelInfo {
                id: "gpt-5-codex".to_string(),
                name: "GPT-5 Codex".to_string(),
            },
            ModelInfo {
                id: "o4-mini".to_string(),
                name: "OpenAI o4-mini (Fast)".to_string(),
            },
            ModelInfo {
                id: "o3".to_string(),
                name: "OpenAI o3 (Reasoning)".to_string(),
            },
        ]
    }

    pub fn capabilities_static() -> ProviderCapabilities {
        ProviderCapabilities {
            streaming_thoughts: true,
            interactive_approval: true,
            interactive_choice: false,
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
                "xhigh".to_string(),
            ],
            steer_lands: true,
            steer_withdrawable: false,
            asides: true,
            rewind: true,
            fork: true,
            carry_to: true,
            limits: true,
            schedules: true,
            idle_compact: false,
            in_app_mcp: true,
        }
    }
}

impl ProviderDriver for CodexDriver {
    fn id(&self) -> ProviderId {
        ProviderId::Codex
    }

    fn capabilities(&self) -> ProviderCapabilities {
        Self::capabilities_static()
    }

    fn list_models(&self, _executable: &str) -> Result<Vec<ModelInfo>, String> {
        Ok(Self::default_models())
    }

    fn fetch_usage(&self, _executable: &str) -> Result<UsageResponse, String> {
        let (_, kind, detail) =
            crate::providers::registry::detect_auth_zero_cost(ProviderId::Codex);
        Ok(UsageResponse {
            cached_at: chrono::Utc::now().to_rfc3339(),
            parsed: None,
            raw_text: format!("OpenAI Codex auth ({:?}): {}", kind, detail),
        })
    }

    fn list_local_conversations(&self) -> Vec<AcpConversationSummary> {
        list_local_codex_conversations()
    }
}

/// Maps Gravity Remote's normalized `AgentMode` into Codex `(approvalPolicy, sandboxPolicy)`.
pub fn map_mode_to_codex_policy(
    mode: &str,
    allow_danger_full_access: bool,
) -> (&'static str, &'static str) {
    match mode.trim().to_ascii_lowercase().as_str() {
        "plan" => ("on-request", "read-only"),
        "accept-edits" | "acceptedits" | "accept_edits" => ("on-request", "workspace-write"),
        "auto" => (
            "never",
            if allow_danger_full_access {
                "danger-full-access"
            } else {
                "workspace-write"
            },
        ),
        _ => ("on-request", "workspace-write"),
    }
}

pub fn codex_auto_approves_file_changes(mode: &str) -> bool {
    matches!(
        mode.trim().to_ascii_lowercase().as_str(),
        "accept-edits" | "acceptedits" | "accept_edits" | "auto"
    )
}

/// Probes whether the installed `codex` binary supports `codex app-server` (EC-55).
/// Older Codex builds return non-zero and fall back cleanly to `codex exec --json`.
pub fn codex_supports_app_server(codex_exe: &str) -> bool {
    run_hidden_cmd_with_env(
        codex_exe,
        &["app-server", "--help"],
        None,
        &AGY_QUIET_ENVS,
        Duration::from_secs(3),
    )
    .map(|r| r.success())
    .unwrap_or(false)
}

/// Bidirectional JSON-RPC 2.0 NDJSON subprocess wrapper for `codex app-server`.
pub struct CodexAppServerProcess {
    child: Child,
    stdin: ChildStdin,
    next_id: AtomicU64,
    stderr_ring: Arc<Mutex<VecDeque<String>>>,
    job: Option<ProcessJobObject>,
}

impl CodexAppServerProcess {
    pub fn spawn(
        codex_exe: &str,
        cwd: &Path,
    ) -> Result<(Self, mpsc::Receiver<AcpIncoming>), String> {
        Self::spawn_with_config_overrides(codex_exe, cwd, &[])
    }

    pub fn spawn_with_config_overrides(
        codex_exe: &str,
        cwd: &Path,
        extra_config_overrides: &[String],
    ) -> Result<(Self, mpsc::Receiver<AcpIncoming>), String> {
        let mut args = vec![
            "app-server".to_string(),
            "-c".to_string(),
            "analytics.enabled=false".to_string(),
        ];
        for ov in extra_config_overrides {
            args.push("-c".to_string());
            args.push(ov.clone());
        }

        let lower = codex_exe.to_ascii_lowercase();
        let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
            let mut c = Command::new("cmd.exe");
            c.arg("/C").arg(codex_exe).args(&args);
            c
        } else {
            let mut c = Command::new(codex_exe);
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

        #[cfg(windows)]
        {
            cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
        }

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Failed spawning '{}' app-server: {}", codex_exe, e))?;

        let job = ProcessJobObject::new();
        if let (Some(ref j), Some(pid)) = (&job, child.id()) {
            let _ = j.assign_pid(pid);
        }

        let stdin = child
            .stdin
            .take()
            .ok_or_else(|| "Failed to capture Codex stdin".to_string())?;
        let stdout = child
            .stdout
            .take()
            .ok_or_else(|| "Failed to capture Codex stdout".to_string())?;
        let stderr = child.stderr.take();

        let (tx, rx) = mpsc::channel::<AcpIncoming>(256);
        let stderr_ring: Arc<Mutex<VecDeque<String>>> =
            Arc::new(Mutex::new(VecDeque::with_capacity(50)));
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
                        if let Some(msg) = classify_jsonrpc_message(val) {
                            if tx.send(msg).await.is_err() {
                                break;
                            }
                        }
                    }
                }
            }
            let _ = tx.send(AcpIncoming::Exited(None)).await;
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

    async fn write_line(&mut self, payload: &Value) -> Result<(), String> {
        let mut line = serde_json::to_string(payload).map_err(|e| e.to_string())?;
        line.push('\n');
        self.stdin
            .write_all(line.as_bytes())
            .await
            .map_err(|e| format!("Codex stdin write failed: {}", e))?;
        self.stdin
            .flush()
            .await
            .map_err(|e| format!("Codex stdin flush failed: {}", e))?;
        Ok(())
    }

    pub async fn send_request(&mut self, method: &str, params: Value) -> Result<u64, String> {
        let id = self.next_id.fetch_add(1, Ordering::SeqCst);
        let msg = json!({
            "jsonrpc": "2.0",
            "id": id,
            "method": method,
            "params": params,
        });
        self.write_line(&msg).await?;
        Ok(id)
    }

    pub async fn send_notification(&mut self, method: &str, params: Value) -> Result<(), String> {
        let msg = json!({
            "jsonrpc": "2.0",
            "method": method,
            "params": params,
        });
        self.write_line(&msg).await
    }

    pub async fn send_response(&mut self, id: Value, result: Value) -> Result<(), String> {
        let msg = json!({
            "jsonrpc": "2.0",
            "id": id,
            "result": result,
        });
        self.write_line(&msg).await
    }

    pub async fn terminate(&mut self) {
        if let Some(ref j) = self.job {
            j.terminate_all();
        }
        let _ = self.child.kill().await;
    }
}

pub fn build_codex_turn_start_params(
    thread_id: &str,
    text: &str,
    local_image_paths: &[String],
    model: Option<&str>,
    effort: Option<&str>,
    mode: &str,
    allow_danger_full_access: bool,
) -> Value {
    let (approval_policy, sandbox) = map_mode_to_codex_policy(mode, allow_danger_full_access);
    let mut input_blocks: Vec<Value> = Vec::new();
    for path in local_image_paths {
        input_blocks.push(json!({
            "type": "localImage",
            "path": path,
        }));
    }
    if !text.is_empty() {
        input_blocks.push(json!({
            "type": "text",
            "text": text,
        }));
    }
    let mut params = json!({
        "threadId": thread_id,
        "input": input_blocks,
        "approvalPolicy": approval_policy,
        "sandboxPolicy": { "type": sandbox },
    });
    if let Some(m) = model.map(str::trim).filter(|s| !s.is_empty()) {
        params["model"] = json!(m);
    }
    if let Some(e) = effort.map(str::trim).filter(|s| !s.is_empty()) {
        params["effort"] = json!(e);
    }
    params
}

/// Maps Gravity Remote decision (`allow_once` / `allow_always` / `deny`) to Codex app-server approval response.
pub fn map_decision_to_codex_response(decision: &str) -> Value {
    let lower = decision.trim().to_ascii_lowercase();
    let codex_decision = if lower == "allow_always" || lower == "acceptforsession" {
        "acceptForSession"
    } else if lower.starts_with("allow") || lower == "accept" || lower == "approved" {
        "accept"
    } else {
        "decline"
    };
    json!({ "decision": codex_decision })
}

/// Translates a Codex `app-server` JSON-RPC notification into normalized `ProviderEvent`s.
pub fn translate_codex_notification(method: &str, params: &Value) -> Vec<ProviderEvent> {
    let mut out = Vec::new();
    match method {
        "item/agentMessage/delta" => {
            if let Some(delta) = params
                .get("delta")
                .or_else(|| params.get("text"))
                .and_then(|v| v.as_str())
            {
                if !delta.is_empty() {
                    out.push(ProviderEvent::TextDelta {
                        text: delta.to_string(),
                    });
                }
            }
        }
        "item/reasoning/summaryTextDelta" | "item/reasoning/textDelta" => {
            if let Some(delta) = params
                .get("delta")
                .or_else(|| params.get("text"))
                .and_then(|v| v.as_str())
            {
                if !delta.is_empty() {
                    out.push(ProviderEvent::ThoughtDelta {
                        text: delta.to_string(),
                    });
                }
            }
        }
        "item/started" | "item/completed" => {
            let status = if method == "item/completed" {
                "completed"
            } else {
                "running"
            };
            if let Some(item) = params.get("item") {
                translate_codex_item(item, status, false, &mut out);
            }
        }
        "thread/tokenUsage/updated" => {
            let used = params
                .get("tokenUsage")
                .or_else(|| params.get("usage"))
                .and_then(|u| {
                    u.get("totalTokens")
                        .or_else(|| u.get("total_tokens"))
                        .or_else(|| u.get("inputTokens"))
                        .and_then(|v| v.as_u64())
                })
                .unwrap_or(0);
            let size = params
                .get("modelContextWindow")
                .and_then(|v| v.as_u64())
                .unwrap_or(200_000);
            if used > 0 {
                out.push(ProviderEvent::ContextUsage { used, size });
            }
        }
        "turn/completed" => {
            let turn = params.get("turn").unwrap_or(params);
            let st = turn
                .get("status")
                .and_then(|v| v.as_str())
                .unwrap_or("completed");
            if st == "failed" {
                let msg = turn
                    .get("error")
                    .and_then(|e| e.get("message").or(Some(e)))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Codex turn failed")
                    .to_string();
                out.push(ProviderEvent::Error { message: msg });
            }
            out.push(ProviderEvent::TurnComplete {
                finish_reason: st.to_string(),
            });
        }
        "account/rateLimits/updated" => {
            out.push(ProviderEvent::RateLimitsUpdated {
                provider: ProviderId::Codex,
                buckets: params.clone(),
            });
        }
        "error" => {
            let msg = params
                .get("message")
                .or_else(|| params.get("error").and_then(|e| e.get("message")))
                .and_then(|v| v.as_str())
                .unwrap_or("Codex error")
                .to_string();
            out.push(ProviderEvent::Error { message: msg });
        }
        _ => {}
    }
    out
}

fn translate_codex_item(
    item: &Value,
    status: &str,
    emit_agent_message_text: bool,
    out: &mut Vec<ProviderEvent>,
) {
    let itype = item.get("type").and_then(|v| v.as_str()).unwrap_or("");
    let call_id = item
        .get("id")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();

    match itype {
        "commandExecution" | "command_execution" => {
            let cmd_str = item
                .get("command")
                .and_then(|v| v.as_str())
                .unwrap_or("shell command")
                .to_string();
            let preview = item
                .get("aggregatedOutput")
                .or_else(|| item.get("aggregated_output"))
                .and_then(|v| v.as_str())
                .map(|s| s.chars().take(1200).collect());
            out.push(ProviderEvent::ToolCall {
                call_id,
                name: format!("Shell: {}", cmd_str.chars().take(60).collect::<String>()),
                args: json!({ "command": cmd_str }),
                status: status.to_string(),
                kind: Some("execute".to_string()),
                locations: None,
                diff: None,
                output_preview: preview,
            });
        }
        "fileChange" | "file_change" => {
            let changes = item.get("changes").cloned().unwrap_or(Value::Null);
            let mut locs = Vec::new();
            let mut diff_val = None;
            if let Some(arr) = changes.as_array() {
                for ch in arr {
                    if let Some(p) = ch.get("path").and_then(|v| v.as_str()) {
                        locs.push(json!({ "path": p }));
                    }
                    if diff_val.is_none() {
                        if let Some(d) = ch.get("diff").and_then(|v| v.as_str()) {
                            diff_val = Some(json!({ "oldText": "", "newText": d }));
                        }
                    }
                }
            }
            out.push(ProviderEvent::ToolCall {
                call_id,
                name: "FileChange".to_string(),
                args: changes,
                status: status.to_string(),
                kind: Some("edit".to_string()),
                locations: if locs.is_empty() { None } else { Some(Value::Array(locs)) },
                diff: diff_val,
                output_preview: None,
            });
        }
        "mcpToolCall" | "mcp_tool_call" => {
            let tool = item
                .get("tool")
                .or_else(|| item.get("name"))
                .and_then(|v| v.as_str())
                .unwrap_or("mcp_tool")
                .to_string();
            let args = item
                .get("arguments")
                .cloned()
                .unwrap_or(Value::Null);
            out.push(ProviderEvent::ToolCall {
                call_id,
                name: tool,
                args,
                status: status.to_string(),
                kind: Some("execute".to_string()),
                locations: None,
                diff: None,
                output_preview: item
                    .get("result")
                    .and_then(|v| v.as_str())
                    .map(|s| s.chars().take(1200).collect()),
            });
        }
        "webSearch" | "web_search" => {
            let query = item
                .get("query")
                .and_then(|v| v.as_str())
                .unwrap_or("web search")
                .to_string();
            out.push(ProviderEvent::ToolCall {
                call_id,
                name: format!("WebSearch: {}", query),
                args: json!({ "query": query }),
                status: status.to_string(),
                kind: Some("search".to_string()),
                locations: None,
                diff: None,
                output_preview: None,
            });
        }
        "reasoning" if emit_agent_message_text && status == "completed" => {
            if let Some(txt) = item.get("text").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                out.push(ProviderEvent::ThoughtDelta {
                    text: txt.to_string(),
                });
            }
        }
        "agentMessage" | "agent_message" if emit_agent_message_text && status == "completed" => {
            if let Some(txt) = item.get("text").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                out.push(ProviderEvent::TextDelta {
                    text: txt.to_string(),
                });
            }
        }
        _ => {}
    }
}

/// Builds CLI arguments for legacy `codex exec --json` fallback (EC-55).
pub fn build_codex_exec_args(
    prompt: &str,
    local_image_paths: &[String],
    model: Option<&str>,
    mode: &str,
    allow_danger_full_access: bool,
    resume_thread_id: Option<&str>,
) -> Vec<String> {
    let (_, sandbox) = map_mode_to_codex_policy(mode, allow_danger_full_access);
    let mut args = vec!["exec".to_string()];
    if let Some(tid) = resume_thread_id.map(str::trim).filter(|s| !s.is_empty()) {
        args.push("resume".to_string());
        args.push(tid.to_string());
    }
    args.push("--json".to_string());
    args.push("--sandbox".to_string());
    args.push(sandbox.to_string());
    if let Some(m) = model.map(str::trim).filter(|s| !s.is_empty()) {
        args.push("--model".to_string());
        args.push(m.to_string());
    }
    for img in local_image_paths {
        args.push("-i".to_string());
        args.push(img.clone());
    }
    args.push(prompt.to_string());
    args
}

/// Translates a single NDJSON line from `codex exec --json` fallback (EC-55).
pub fn translate_codex_exec_value(val: &Value) -> Vec<ProviderEvent> {
    let mut out = Vec::new();
    let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
    match kind {
        "thread.started" => {
            if let Some(tid) = val.get("thread_id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                out.push(ProviderEvent::SessionReady {
                    provider_session_id: tid.to_string(),
                });
            }
        }
        "item.started" => {
            if let Some(item) = val.get("item") {
                translate_codex_item(item, "running", false, &mut out);
            }
        }
        "item.completed" => {
            if let Some(item) = val.get("item") {
                translate_codex_item(item, "completed", true, &mut out);
            }
        }
        "turn.completed" => {
            if let Some(usage) = val.get("usage") {
                let used = usage.get("input_tokens").and_then(|v| v.as_u64()).unwrap_or(0)
                    + usage.get("output_tokens").and_then(|v| v.as_u64()).unwrap_or(0);
                if used > 0 {
                    out.push(ProviderEvent::ContextUsage { used, size: 200_000 });
                }
            }
            out.push(ProviderEvent::TurnComplete {
                finish_reason: "stop".to_string(),
            });
        }
        "turn.failed" | "error" => {
            let msg = val
                .get("message")
                .or_else(|| val.get("error").and_then(|e| e.get("message")))
                .and_then(|v| v.as_str())
                .unwrap_or("Codex exec error")
                .to_string();
            out.push(ProviderEvent::Error { message: msg });
        }
        _ => {}
    }
    out
}

/// Fast local filesystem fingerprint of `~/.codex/sessions` (< 0.5ms, 0 subprocesses).
pub fn codex_conversations_fingerprint() -> u64 {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return 0;
    };
    codex_conversations_fingerprint_in(&PathBuf::from(home).join(".codex").join("sessions"))
}

pub fn codex_conversations_fingerprint_in(sessions_dir: &Path) -> u64 {
    use std::collections::hash_map::DefaultHasher;
    use std::hash::{Hash, Hasher};

    if !sessions_dir.is_dir() {
        return 0;
    }
    let mut files = Vec::new();
    collect_codex_rollout_files(sessions_dir, 0, &mut files);
    if files.is_empty() {
        return 0;
    }
    let mut hasher = DefaultHasher::new();
    files.len().hash(&mut hasher);
    for fpath in files {
        if let Ok(meta) = fs::metadata(&fpath) {
            fpath.file_name().and_then(|n| n.to_str()).unwrap_or("").hash(&mut hasher);
            meta.len().hash(&mut hasher);
            if let Ok(mt) = meta.modified() {
                if let Ok(d) = mt.duration_since(std::time::UNIX_EPOCH) {
                    d.as_millis().hash(&mut hasher);
                }
            }
        }
    }
    hasher.finish()
}

fn collect_codex_rollout_files(dir: &Path, depth: usize, out: &mut Vec<PathBuf>) {
    if depth > 4 {
        return;
    }
    let Ok(entries) = fs::read_dir(dir) else {
        return;
    };
    for e in entries.flatten() {
        let p = e.path();
        if p.is_dir() {
            collect_codex_rollout_files(&p, depth + 1, out);
        } else if p.extension().and_then(|x| x.to_str()) == Some("jsonl") {
            out.push(p);
        }
    }
}

/// Reads local OpenAI Codex rollout sessions from `~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl`
/// with 0 subprocesses (`session_meta` for `id`/`cwd`/`timestamp`).
pub fn list_local_codex_conversations() -> Vec<AcpConversationSummary> {
    let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) else {
        return Vec::new();
    };
    list_local_codex_conversations_in(&PathBuf::from(home).join(".codex").join("sessions"))
}

pub fn list_local_codex_conversations_in(sessions_dir: &Path) -> Vec<AcpConversationSummary> {
    if !sessions_dir.is_dir() {
        return Vec::new();
    }
    let mut files = Vec::new();
    collect_codex_rollout_files(sessions_dir, 0, &mut files);
    let mut by_id: HashMap<String, AcpConversationSummary> = HashMap::new();

    for fpath in files {
        if let Some(summary) = parse_codex_rollout_summary(&fpath) {
            let replace = by_id
                .get(&summary.session_id)
                .map(|prev| summary.updated_at > prev.updated_at)
                .unwrap_or(true);
            if replace {
                by_id.insert(summary.session_id.clone(), summary);
            }
        }
    }

    let mut out: Vec<AcpConversationSummary> = by_id.into_values().collect();
    out.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
    out.truncate(200);
    out
}

/// Finds an OpenAI Codex rollout `.jsonl` file under `~/.codex/sessions` matching `session_id` (`EC-107`).
pub fn find_codex_rollout_path(session_id: &str) -> Option<PathBuf> {
    let home = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME"))?;
    let sessions_dir = PathBuf::from(home).join(".codex").join("sessions");
    find_codex_rollout_path_in(&sessions_dir, session_id)
}

pub fn find_codex_rollout_path_in(sessions_dir: &Path, session_id: &str) -> Option<PathBuf> {
    let target = session_id.trim();
    if target.is_empty() || !sessions_dir.is_dir() {
        return None;
    }
    let mut files = Vec::new();
    collect_codex_rollout_files(sessions_dir, 0, &mut files);
    for f in &files {
        if let Some(stem) = f.file_stem().and_then(|s| s.to_str()) {
            if stem == target || stem.ends_with(target) {
                return Some(f.clone());
            }
        }
    }
    for f in files {
        if let Some(summary) = parse_codex_rollout_summary(&f) {
            if summary.session_id == target {
                return Some(f);
            }
        }
    }
    None
}

/// Parses a full OpenAI Codex rollout JSONL file into normalized Gravity Remote WS events (`EC-107`).
pub fn load_codex_jsonl_messages_from_path(path: &Path) -> Result<Vec<Value>, String> {
    let file = fs::File::open(path).map_err(|e| format!("Failed opening Codex rollout JSONL: {}", e))?;
    let reader = StdBufReader::new(file);
    let mut events = Vec::new();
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
        let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
        let payload = val.get("payload").unwrap_or(&val);

        match kind {
            "event_msg" => {
                let ptype = payload.get("type").and_then(|v| v.as_str()).unwrap_or("");
                match ptype {
                    "user_message" => {
                        if let Some(txt) = payload
                            .get("message")
                            .or_else(|| payload.get("text"))
                            .and_then(|v| v.as_str())
                        {
                            if !txt.trim().is_empty() {
                                if turn_open {
                                    events.push(json!({ "type": "turn_complete", "finish_reason": "end_turn" }));
                                    turn_open = false;
                                }
                                events.push(json!({ "type": "user_message", "text": txt }));
                            }
                        }
                    }
                    "agent_reasoning" => {
                        if let Some(txt) = payload.get("text").and_then(|v| v.as_str()) {
                            if !txt.is_empty() {
                                events.push(json!({ "type": "thought_delta", "text": txt }));
                                turn_open = true;
                            }
                        }
                    }
                    "agent_message" => {
                        if let Some(txt) = payload.get("message").or_else(|| payload.get("text")).and_then(|v| v.as_str()) {
                            if !txt.is_empty() {
                                events.push(json!({ "type": "text_delta", "text": txt }));
                                turn_open = true;
                            }
                        }
                    }
                    "turn_complete" if turn_open => {
                        events.push(json!({ "type": "turn_complete", "finish_reason": "end_turn" }));
                        turn_open = false;
                    }
                    _ => {}
                }
            }
            "response_item" => {
                let item_type = payload.get("type").and_then(|v| v.as_str()).unwrap_or("");
                let role = payload.get("role").and_then(|v| v.as_str()).unwrap_or("");
                if item_type == "function_call" || item_type == "custom_tool_call" {
                    let call_id = payload.get("call_id").and_then(|v| v.as_str()).unwrap_or("call").to_string();
                    let name = payload.get("name").and_then(|v| v.as_str()).unwrap_or("tool").to_string();
                    let args_val = payload
                        .get("arguments")
                        .and_then(|a| a.as_str().and_then(|s| serde_json::from_str::<Value>(s).ok()).or_else(|| Some(a.clone())))
                        .unwrap_or(Value::Null);
                    events.push(json!({
                        "type": "tool_call",
                        "call_id": call_id,
                        "name": name,
                        "args": args_val,
                        "status": "completed",
                    }));
                    turn_open = true;
                } else if item_type == "function_call_output" {
                    let call_id = payload.get("call_id").and_then(|v| v.as_str()).unwrap_or("call").to_string();
                    let out = payload.get("output").and_then(|v| v.as_str()).unwrap_or("").chars().take(600).collect::<String>();
                    events.push(json!({
                        "type": "tool_call_update",
                        "call_id": call_id,
                        "status": "completed",
                        "output_preview": out,
                    }));
                } else if role == "user" {
                    if let Some(arr) = payload.get("content").and_then(|v| v.as_array()) {
                        let txt = arr.iter().filter_map(|b| b.get("text").and_then(|t| t.as_str())).collect::<Vec<_>>().join("\n");
                        if !txt.trim().is_empty() {
                            events.push(json!({ "type": "user_message", "text": txt }));
                        }
                    }
                } else if role == "assistant" {
                    if let Some(arr) = payload.get("content").and_then(|v| v.as_array()) {
                        let txt = arr.iter().filter_map(|b| b.get("text").and_then(|t| t.as_str())).collect::<Vec<_>>().join("");
                        if !txt.is_empty() {
                            events.push(json!({ "type": "text_delta", "text": txt }));
                            turn_open = true;
                        }
                    }
                }
            }
            _ => {}
        }
    }

    if turn_open {
        events.push(json!({ "type": "turn_complete", "finish_reason": "end_turn" }));
    }
    Ok(events)
}

pub fn load_codex_jsonl_messages(session_id: &str) -> Result<Vec<Value>, String> {
    let path = find_codex_rollout_path(session_id)
        .ok_or_else(|| format!("Codex rollout JSONL not found for '{}'", session_id))?;
    load_codex_jsonl_messages_from_path(&path)
}

fn parse_codex_rollout_summary(path: &Path) -> Option<AcpConversationSummary> {
    let file = fs::File::open(path).ok()?;
    let meta = file.metadata().ok();
    let reader = StdBufReader::new(file);

    let fallback_id = path
        .file_stem()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_string();
    let mut session_id = fallback_id;
    let mut cwd = String::new();
    let mut title = String::new();
    let mut updated_at = String::new();

    for line in reader.lines().take(50).flatten() {
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let Ok(val) = serde_json::from_str::<Value>(trimmed) else {
            continue;
        };
        if let Some(ts) = val.get("timestamp").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
            if ts > updated_at.as_str() {
                updated_at = ts.to_string();
            }
        }
        let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
        let payload = val.get("payload").unwrap_or(&val);
        if kind == "session_meta" {
            if let Some(id) = payload.get("id").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                session_id = id.to_string();
            }
            if let Some(c) = payload.get("cwd").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                cwd = crate::config::normalize_windows_path_str(c);
            }
            if let Some(ts) = payload.get("timestamp").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                if ts > updated_at.as_str() {
                    updated_at = ts.to_string();
                }
            }
        } else if title.is_empty() && kind == "event_msg" {
            if payload.get("type").and_then(|v| v.as_str()) == Some("user_message") {
                if let Some(msg) = payload
                    .get("message")
                    .or_else(|| payload.get("text"))
                    .and_then(|v| v.as_str())
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                {
                    title = msg.lines().next().unwrap_or("").trim().chars().take(80).collect();
                }
            }
        } else if title.is_empty()
            && kind == "response_item"
            && payload.get("role").and_then(|v| v.as_str()) == Some("user")
        {
            if let Some(arr) = payload.get("content").and_then(|v| v.as_array()) {
                for b in arr {
                    if let Some(txt) = b.get("text").and_then(|v| v.as_str()).map(str::trim).filter(|s| !s.is_empty()) {
                        title = txt.lines().next().unwrap_or("").trim().chars().take(80).collect();
                        break;
                    }
                }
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
        title = "OpenAI Codex session".to_string();
    }
    if session_id.is_empty() {
        return None;
    }

    Some(AcpConversationSummary {
        session_id,
        cwd,
        title,
        updated_at,
        app_data_dir: "codex".to_string(),
    })
}

/// Discovers OpenAI Codex project capabilities (`AGENTS.md`, `.agents/skills`, `~/.codex/skills`, `~/.codex/config.toml`).
pub fn discover_codex_capabilities(project_dir: Option<&Path>) -> (Vec<String>, Vec<String>, bool, Vec<Value>) {
    let mut skills = Vec::new();
    let mut mcps = Vec::new();
    let mut seen_skills = HashSet::new();
    let mut seen_mcps = HashSet::new();
    let mut has_agents_md = false;

    if let Some(p) = project_dir {
        if p.join("AGENTS.md").is_file() || p.join("AGENTS.override.md").is_file() {
            has_agents_md = true;
        }
        let proj_skills = p.join(".agents").join("skills");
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
    }

    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        let codex_home = PathBuf::from(home).join(".codex");
        if let Ok(entries) = fs::read_dir(codex_home.join("skills")) {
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
        if let Ok(raw) = fs::read_to_string(codex_home.join("config.toml")) {
            for line in raw.lines() {
                let t = line.trim();
                if let Some(rest) = t.strip_prefix("[mcp_servers.").and_then(|s| s.strip_suffix(']')) {
                    let name = rest.split('.').next().unwrap_or("").trim().trim_matches('"');
                    if !name.is_empty() && seen_mcps.insert(name.to_string()) {
                        mcps.push(name.to_string());
                    }
                }
            }
        }
    }

    skills.sort();
    mcps.sort();
    let commands = vec![
        json!({"name": "/review", "description": "Review repository diff & issues"}),
        json!({"name": "/compact", "description": "Compact thread context"}),
    ];
    (skills, mcps, has_agents_md, commands)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_codex_mode_mapping_and_danger_guard() {
        assert_eq!(map_mode_to_codex_policy("default", false), ("on-request", "workspace-write"));
        assert_eq!(map_mode_to_codex_policy("plan", false), ("on-request", "read-only"));
        assert_eq!(map_mode_to_codex_policy("accept-edits", false), ("on-request", "workspace-write"));
        assert!(codex_auto_approves_file_changes("accept-edits"));
        assert!(!codex_auto_approves_file_changes("default"));
        assert_eq!(map_mode_to_codex_policy("auto", false), ("never", "workspace-write"));
        assert_eq!(map_mode_to_codex_policy("auto", true), ("never", "danger-full-access"));
    }

    #[test]
    fn test_golden_fixture_codex_app_server_and_exec_fallback() {
        // 1. app-server streaming reasoning + text + commandExecution + turn/completed
        let evs1 = translate_codex_notification(
            "item/reasoning/summaryTextDelta",
            &json!({"delta": "Checking Cargo.toml"}),
        );
        assert!(matches!(
            evs1.first(),
            Some(ProviderEvent::ThoughtDelta { text }) if text == "Checking Cargo.toml"
        ));

        let evs2 = translate_codex_notification(
            "item/agentMessage/delta",
            &json!({"delta": "All checks passed."}),
        );
        assert!(matches!(
            evs2.first(),
            Some(ProviderEvent::TextDelta { text }) if text == "All checks passed."
        ));

        let evs3 = translate_codex_notification(
            "item/completed",
            &json!({
                "item": {
                    "id": "cmd_1",
                    "type": "commandExecution",
                    "command": "cargo test",
                    "aggregatedOutput": "38 passed"
                }
            }),
        );
        assert!(matches!(
            evs3.first(),
            Some(ProviderEvent::ToolCall { status, output_preview: Some(out), .. })
            if status == "completed" && out.contains("38 passed")
        ));

        // 2. Approval response mapping (EC-49)
        assert_eq!(map_decision_to_codex_response("allow_once")["decision"], "accept");
        assert_eq!(map_decision_to_codex_response("allow_always")["decision"], "acceptForSession");
        assert_eq!(map_decision_to_codex_response("deny")["decision"], "decline");

        // 3. Legacy `codex exec --json` fallback codec (EC-55)
        let fb_start = translate_codex_exec_value(&json!({"type":"thread.started","thread_id":"th_99"}));
        assert!(matches!(
            fb_start.first(),
            Some(ProviderEvent::SessionReady { provider_session_id }) if provider_session_id == "th_99"
        ));
        let fb_msg = translate_codex_exec_value(&json!({
            "type":"item.completed",
            "item":{"id":"m1","type":"agent_message","text":"Fallback reply"}
        }));
        assert!(matches!(
            fb_msg.first(),
            Some(ProviderEvent::TextDelta { text }) if text == "Fallback reply"
        ));
        let fb_done = translate_codex_exec_value(&json!({
            "type":"turn.completed",
            "usage":{"input_tokens":500,"output_tokens":120}
        }));
        assert!(fb_done.iter().any(|e| matches!(e, ProviderEvent::ContextUsage { used: 620, .. })));
        assert!(fb_done.iter().any(|e| matches!(e, ProviderEvent::TurnComplete { .. })));
    }

    #[test]
    fn test_ec54_codex_local_history_with_unicode_windows_path() {
        let tmp = std::env::temp_dir().join(format!("gr_codex_hist_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        let day_dir = tmp.join("2026").join("12").join("07");
        fs::create_dir_all(&day_dir).unwrap();
        let rollout = day_dir.join("rollout-2026-12-07-abc.jsonl");
        let content = concat!(
            "{\"timestamp\":\"2026-12-07T11:00:00Z\",\"type\":\"session_meta\",\"payload\":{\"id\":\"codex-th-1\",\"cwd\":\"D:\\\\Dự án\\\\My App\",\"timestamp\":\"2026-12-07T11:00:00Z\"}}\n",
            "{\"timestamp\":\"2026-12-07T11:00:05Z\",\"type\":\"event_msg\",\"payload\":{\"type\":\"user_message\",\"message\":\"Tối ưu build Rust\"}}\n"
        );
        fs::write(&rollout, content).unwrap();

        let list = list_local_codex_conversations_in(&tmp);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].session_id, "codex-th-1");
        assert_eq!(list[0].cwd, "D:\\Dự án\\My App");
        assert_eq!(list[0].title, "Tối ưu build Rust");
        assert_eq!(list[0].app_data_dir, "codex");
        assert_ne!(codex_conversations_fingerprint_in(&tmp), 0);

        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec81_codex_opt_out_backoff_effort_clamp_and_worktree_trust() {
        assert!(CODEX_OPT_OUT_NOTIFICATIONS.len() >= 25);
        let init = build_codex_initialize_params("2.3.0");
        assert!(init["optOutNotificationMethods"].as_array().unwrap().len() >= 25);

        let resume = build_codex_thread_resume_params("th_123");
        assert_eq!(resume["excludeTurns"], true);

        assert_eq!(codex_overloaded_backoff_ms(0), Some(250));
        assert_eq!(codex_overloaded_backoff_ms(1), Some(500));
        assert_eq!(codex_overloaded_backoff_ms(2), Some(1000));
        assert_eq!(codex_overloaded_backoff_ms(3), None);

        let supported = vec!["low".to_string(), "medium".to_string(), "high".to_string()];
        assert_eq!(clamp_codex_reasoning_effort(Some("xhigh"), &supported).as_deref(), Some("high"));
        assert_eq!(clamp_codex_reasoning_effort(Some("minimal"), &supported).as_deref(), Some("low"));
        assert_eq!(clamp_codex_reasoning_effort(Some("medium"), &supported).as_deref(), Some("medium"));

        let tmp = std::env::temp_dir().join(format!("gr_codex_trust_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        let main_repo = tmp.join("main_repo");
        let main_git = main_repo.join(".git");
        let wt_gitdir = main_git.join("worktrees").join("wt1");
        let wt_dir = tmp.join("wt1");
        fs::create_dir_all(&wt_gitdir).unwrap();
        fs::create_dir_all(&wt_dir).unwrap();
        fs::write(wt_gitdir.join("commondir"), "../..\n").unwrap();
        fs::write(wt_dir.join(".git"), format!("gitdir: {}\n", wt_gitdir.display())).unwrap();

        let cfg_toml = tmp.join("config.toml");
        let roots = ensure_codex_worktree_trusted_in(&wt_dir, &cfg_toml).unwrap();
        assert_eq!(roots.len(), 2);
        let saved = fs::read_to_string(&cfg_toml).unwrap();
        assert!(saved.contains("trust_level = \"trusted\""));

        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec107_load_codex_jsonl_messages_full_replay() {
        let dir = std::env::temp_dir().join(format!("gr_codex_full_{}", std::process::id()));
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();
        let file = dir.join("rollout-2026-12-18-cdx1.jsonl");
        let lines = [
            json!({"type":"session_meta","payload":{"id":"cdx1","cwd":"D:\\App"}}),
            json!({"type":"event_msg","payload":{"type":"user_message","message":"Inspect cargo clippy"}}),
            json!({"type":"event_msg","payload":{"type":"agent_reasoning","text":"Checking workspace lints"}}),
            json!({"type":"response_item","payload":{"type":"function_call","call_id":"fc_1","name":"shell","arguments":"{\"cmd\":\"cargo clippy\"}"}}),
            json!({"type":"response_item","payload":{"type":"function_call_output","call_id":"fc_1","output":"0 warnings"}}),
            json!({"type":"event_msg","payload":{"type":"agent_message","message":"All clean."}}),
            json!({"type":"event_msg","payload":{"type":"turn_complete"}}),
        ];
        let body = lines.iter().map(|v| v.to_string()).collect::<Vec<_>>().join("\n");
        fs::write(&file, body).unwrap();

        let events = load_codex_jsonl_messages_from_path(&file).unwrap();
        assert!(events.iter().any(|e| e["type"] == "user_message" && e["text"] == "Inspect cargo clippy"));
        assert!(events.iter().any(|e| e["type"] == "thought_delta" && e["text"] == "Checking workspace lints"));
        assert!(events.iter().any(|e| e["type"] == "tool_call" && e["call_id"] == "fc_1"));
        assert!(events.iter().any(|e| e["type"] == "tool_call_update" && e["output_preview"] == "0 warnings"));
        assert!(events.iter().any(|e| e["type"] == "text_delta" && e["text"] == "All clean."));
        assert!(events.iter().any(|e| e["type"] == "turn_complete"));

        let _ = fs::remove_dir_all(&dir);
    }
}
