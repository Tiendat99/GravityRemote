pub mod tools;

use std::collections::HashMap;
use std::net::SocketAddr;
use std::sync::{Arc, Mutex};

use axum::extract::{Path as AxumPath, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::routing::post;
use axum::{Json, Router};
use rand::rngs::OsRng;
use rand::RngCore;
use serde_json::{json, Value};
use subtle::ConstantTimeEq;

use crate::session_manager::SessionManager;
use tools::{enforce_max_words, mcp_tools_list, validate_mermaid_syntax, MAIN_SESSION_ONLY_TOOLS};

#[derive(Debug, Clone)]
pub struct McpLease {
    pub token: String,
    pub session_id: String,
    pub run_id: String,
    pub is_subagent: bool,
}

#[derive(Clone, Default)]
pub struct McpRuntimeDeps {
    pub smart_run: Option<Arc<crate::smart_run::SmartRunManager>>,
    pub terminals: Option<Arc<crate::terminal::TerminalManager>>,
    pub scheduler: Option<Arc<crate::scheduler::SchedulerEngine>>,
    pub orchestration: Option<Arc<crate::orchestration::OrchestrationBus>>,
}

#[derive(Clone)]
pub struct AppMcpState {
    pub expected_host: String,
    pub leases: Arc<Mutex<HashMap<String, McpLease>>>,
    pub sessions: Arc<SessionManager>,
    pub deps: McpRuntimeDeps,
}

/// In-App Streamable-HTTP MCP Server bound strictly to `127.0.0.1:0` (EC-86):
/// - Rejects ANY request carrying an `Origin` header (`403 Forbidden`)
/// - Requires exact `Host: 127.0.0.1:<port>` (`403 Forbidden`)
/// - Requires 32-byte constant-time Bearer Lease bound to `session_id` + `run_id`
/// - Restricts `wrap_up` and `update_plan` from sub-agent leases
pub struct AppMcpServer {
    pub addr: SocketAddr,
    pub state: AppMcpState,
    task: tokio::task::JoinHandle<()>,
}

impl AppMcpServer {
    pub async fn start(sessions: Arc<SessionManager>) -> Result<Self, String> {
        Self::start_with_deps(sessions, McpRuntimeDeps::default()).await
    }

    pub async fn start_with_deps(
        sessions: Arc<SessionManager>,
        deps: McpRuntimeDeps,
    ) -> Result<Self, String> {
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .map_err(|e| format!("Failed binding In-App MCP loopback listener: {}", e))?;
        let addr = listener
            .local_addr()
            .map_err(|e| format!("Failed reading In-App MCP local_addr: {}", e))?;
        let state = AppMcpState {
            expected_host: format!("127.0.0.1:{}", addr.port()),
            leases: Arc::new(Mutex::new(HashMap::new())),
            sessions,
            deps,
        };
        let router = build_mcp_router(state.clone());
        let task = tokio::spawn(async move {
            let _ = axum::serve(listener, router).await;
        });
        Ok(Self { addr, state, task })
    }

    pub fn mcp_url(&self) -> String {
        format!("http://{}/mcp/gravity", self.state.expected_host)
    }

    pub fn issue_lease(&self, session_id: &str, run_id: &str, is_subagent: bool) -> String {
        let mut raw = [0u8; 32];
        OsRng.fill_bytes(&mut raw);
        let token = hex::encode(raw);
        let lease = McpLease {
            token: token.clone(),
            session_id: session_id.to_string(),
            run_id: run_id.to_string(),
            is_subagent,
        };
        self.state.leases.lock().unwrap().insert(token.clone(), lease);
        token
    }

    pub fn revoke_lease(&self, token: &str) {
        self.state.leases.lock().unwrap().remove(token);
    }

    pub fn revoke_session_leases(&self, session_id: &str) {
        self.state
            .leases
            .lock()
            .unwrap()
            .retain(|_, v| v.session_id != session_id);
    }
}

impl Drop for AppMcpServer {
    fn drop(&mut self) {
        self.task.abort();
    }
}

pub fn build_mcp_router(state: AppMcpState) -> Router {
    Router::new()
        .route("/mcp/{server}", post(handle_mcp_post))
        .with_state(state)
}

fn verify_mcp_request_headers(
    headers: &HeaderMap,
    state: &AppMcpState,
) -> Result<McpLease, (StatusCode, Json<Value>)> {
    // 1. Reject ANY Origin header (browser CSRF / DNS rebinding guard)
    if headers.contains_key(header::ORIGIN) {
        return Err((
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Origin header forbidden on loopback MCP" })),
        ));
    }

    // 2. Enforce exact Host: 127.0.0.1:<port>
    let host = headers
        .get(header::HOST)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .trim();
    if host != state.expected_host {
        return Err((
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Invalid Host header for loopback MCP" })),
        ));
    }

    // 3. Constant-time 32-byte Bearer Lease verification
    let auth_hdr = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    let candidate = auth_hdr
        .strip_prefix("Bearer ")
        .or_else(|| auth_hdr.strip_prefix("bearer "))
        .unwrap_or("")
        .trim();
    if candidate.is_empty() {
        return Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Missing MCP Bearer lease token" })),
        ));
    }

    let leases = state.leases.lock().unwrap();
    let cand_bytes = candidate.as_bytes();
    let mut matched: Option<McpLease> = None;
    for (tok, lease) in leases.iter() {
        let tok_bytes = tok.as_bytes();
        if tok_bytes.len() == cand_bytes.len() && tok_bytes.ct_eq(cand_bytes).into() {
            matched = Some(lease.clone());
        }
    }
    matched.ok_or_else(|| {
        (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Invalid or expired MCP Bearer lease token" })),
        )
    })
}

async fn handle_mcp_post(
    State(state): State<AppMcpState>,
    AxumPath(_server): AxumPath<String>,
    headers: HeaderMap,
    Json(body): Json<Value>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let lease = verify_mcp_request_headers(&headers, &state)?;
    let id = body.get("id").cloned().unwrap_or(Value::Null);
    let method = body.get("method").and_then(|v| v.as_str()).unwrap_or("");
    let params = body.get("params").cloned().unwrap_or_else(|| json!({}));

    let resp = match method {
        "initialize" => json!({
            "jsonrpc": "2.0",
            "id": id,
            "result": {
                "protocolVersion": "2025-03-26",
                "capabilities": { "tools": { "listChanged": false } },
                "serverInfo": { "name": "gravity-app-mcp", "version": env!("CARGO_PKG_VERSION") }
            }
        }),
        "notifications/initialized" => json!({ "jsonrpc": "2.0", "id": id, "result": {} }),
        "tools/list" => {
            let mut list = mcp_tools_list();
            if lease.is_subagent {
                list.retain(|t| {
                    let n = t.get("name").and_then(|v| v.as_str()).unwrap_or("");
                    !MAIN_SESSION_ONLY_TOOLS.contains(&n)
                });
            }
            json!({
                "jsonrpc": "2.0",
                "id": id,
                "result": { "tools": list }
            })
        }
        "tools/call" => {
            let tool_name = params.get("name").and_then(|v| v.as_str()).unwrap_or("");
            let args = params.get("arguments").cloned().unwrap_or_else(|| json!({}));
            if lease.is_subagent && MAIN_SESSION_ONLY_TOOLS.contains(&tool_name) {
                json!({
                    "jsonrpc": "2.0",
                    "id": id,
                    "error": {
                        "code": -32003,
                        "message": format!("Tool '{}' is restricted to main session leases", tool_name)
                    }
                })
            } else {
                let result = execute_mcp_tool(&state, &lease, tool_name, args).await;
                match result {
                    Ok(payload) => json!({
                        "jsonrpc": "2.0",
                        "id": id,
                        "result": {
                            "content": [{
                                "type": "text",
                                "text": serde_json::to_string(&payload).unwrap_or_else(|_| "{}".to_string())
                            }],
                            "structuredContent": payload,
                            "isError": false
                        }
                    }),
                    Err(err_msg) => json!({
                        "jsonrpc": "2.0",
                        "id": id,
                        "error": { "code": -32602, "message": err_msg }
                    }),
                }
            }
        }
        _ => json!({
            "jsonrpc": "2.0",
            "id": id,
            "error": { "code": -32601, "message": format!("Unknown MCP method '{}'", method) }
        }),
    };
    Ok(Json(resp))
}

async fn execute_mcp_tool(
    state: &AppMcpState,
    lease: &McpLease,
    tool_name: &str,
    args: Value,
) -> Result<Value, String> {
    let sessions = &state.sessions;
    match tool_name {
        "wrap_up" => {
            let raw_summary = args.get("summary").and_then(|v| v.as_str()).unwrap_or("").trim();
            if raw_summary.is_empty() {
                return Err("wrap_up requires non-empty 'summary'".to_string());
            }
            let summary = enforce_max_words(raw_summary, 40);
            let question = args
                .get("question")
                .and_then(|v| v.as_str())
                .map(str::trim)
                .filter(|s| !s.is_empty())
                .map(str::to_string);
            let mut actions = Vec::new();
            if let Some(arr) = args.get("actions").and_then(|v| v.as_array()) {
                for a in arr.iter().take(2) {
                    let label = a.get("label").and_then(|v| v.as_str()).unwrap_or("").trim();
                    let prompt = a.get("prompt").and_then(|v| v.as_str()).unwrap_or("").trim();
                    if !label.is_empty() && !prompt.is_empty() {
                        actions.push(json!({
                            "label": label,
                            "prompt": prompt,
                            "kind": a.get("kind").and_then(|v| v.as_str()).unwrap_or("prompt"),
                        }));
                    }
                }
            }
            sessions.emit_wrap_up_card(&lease.session_id, &lease.run_id, summary.clone(), question.clone(), actions.clone());
            Ok(json!({ "ok": true, "summary": summary, "question": question, "actions": actions }))
        }
        "update_plan" => {
            let steps = sessions.apply_mcp_plan_update(&lease.session_id, &args)?;
            Ok(json!({ "ok": true, "steps": steps }))
        }
        "report_code_review" => {
            let snapshot = sessions.record_code_review_report(&lease.session_id, &args)?;
            Ok(json!({ "ok": true, "review": snapshot }))
        }
        "check_mermaid" => {
            let source = args.get("source").and_then(|v| v.as_str()).unwrap_or("");
            let res = validate_mermaid_syntax(source);
            serde_json::to_value(res).map_err(|e| e.to_string())
        }
        "read_run_output" => {
            let mgr = state
                .deps
                .smart_run
                .as_ref()
                .ok_or_else(|| "SmartRunManager not attached".to_string())?;
            let run_id = args.get("run_id").and_then(|v| v.as_str());
            let mut project_id = args.get("project_id").and_then(|v| v.as_str()).map(str::to_string);
            if project_id.is_none() {
                project_id = sessions.session_summary(&lease.session_id).map(|s| s.project_id);
            }
            let step_id = args.get("step_id").and_then(|v| v.as_str());
            let max_bytes = args.get("max_bytes").and_then(|v| v.as_u64()).map(|n| n as usize);
            mgr.read_run_output(run_id, project_id.as_deref(), step_id, max_bytes)
        }
        "list_terminals" => {
            let mgr = state
                .deps
                .terminals
                .as_ref()
                .ok_or_else(|| "TerminalManager not attached".to_string())?;
            let project_id = args
                .get("project_id")
                .and_then(|v| v.as_str())
                .map(str::to_string)
                .or_else(|| sessions.session_summary(&lease.session_id).map(|s| s.project_id));
            Ok(json!({ "terminals": mgr.list_terminals(project_id.as_deref()) }))
        }
        "open_terminal" => {
            let mgr = state
                .deps
                .terminals
                .as_ref()
                .ok_or_else(|| "TerminalManager not attached".to_string())?;
            let sess = sessions
                .session_summary(&lease.session_id)
                .ok_or_else(|| "Session not found".to_string())?;
            let pid = args
                .get("project_id")
                .and_then(|v| v.as_str())
                .unwrap_or(&sess.project_id);
            let title = args.get("title").and_then(|v| v.as_str());
            let term = mgr.open_terminal(pid, &sess.cwd, title, 120, 32)?;
            Ok(json!({ "terminal": term }))
        }
        "read_terminal" => {
            let mgr = state
                .deps
                .terminals
                .as_ref()
                .ok_or_else(|| "TerminalManager not attached".to_string())?;
            let tid = args
                .get("terminal_id")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "read_terminal requires 'terminal_id'".to_string())?;
            let since = args.get("since").and_then(|v| v.as_u64()).unwrap_or(0);
            let wait_for = args.get("wait_for").and_then(|v| v.as_str());
            let timeout_ms = args.get("timeout_ms").and_then(|v| v.as_u64()).unwrap_or(500);
            mgr.read_terminal_wait(tid, since, wait_for, timeout_ms).await
        }
        "run_in_terminal" => {
            let mgr = state
                .deps
                .terminals
                .as_ref()
                .ok_or_else(|| "TerminalManager not attached".to_string())?;
            let tid = args
                .get("terminal_id")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "run_in_terminal requires 'terminal_id'".to_string())?;
            let cmd = args
                .get("command")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "run_in_terminal requires 'command'".to_string())?;
            let mode = sessions.session_summary(&lease.session_id).map(|s| s.mode);
            mgr.run_command(tid, cmd, false, mode.as_deref())?;
            Ok(json!({ "ok": true, "terminal_id": tid }))
        }
        "send_keys" => {
            let mgr = state
                .deps
                .terminals
                .as_ref()
                .ok_or_else(|| "TerminalManager not attached".to_string())?;
            let tid = args
                .get("terminal_id")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "send_keys requires 'terminal_id'".to_string())?;
            let keys = args
                .get("keys")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "send_keys requires 'keys'".to_string())?;
            let mode = sessions.session_summary(&lease.session_id).map(|s| s.mode);
            mgr.send_input(tid, keys, false, mode.as_deref())?;
            Ok(json!({ "ok": true, "terminal_id": tid }))
        }
        "save_schedule" => {
            let sched = state
                .deps
                .scheduler
                .as_ref()
                .ok_or_else(|| "SchedulerEngine not attached".to_string())?;
            let sess = sessions.session_summary(&lease.session_id);
            let name = args.get("name").and_then(|v| v.as_str()).unwrap_or("AI Task").to_string();
            let prompt = args.get("prompt").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let project_id = args
                .get("project_id")
                .and_then(|v| v.as_str())
                .map(str::to_string)
                .or_else(|| sess.as_ref().map(|s| s.project_id.clone()))
                .unwrap_or_default();
            let kind = args.get("trigger_kind").and_then(|v| v.as_str()).unwrap_or("every");
            let trigger = match kind.trim().to_ascii_lowercase().as_str() {
                "cron" => crate::scheduler::ScheduleTrigger::Cron {
                    expression: args.get("expression").and_then(|v| v.as_str()).unwrap_or("0 * * * *").to_string(),
                },
                "once" => crate::scheduler::ScheduleTrigger::Once {
                    run_at: args.get("run_at").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                },
                _ => crate::scheduler::ScheduleTrigger::Every {
                    minutes: args.get("minutes").and_then(|v| v.as_u64()).unwrap_or(15),
                },
            };
            let mode = args.get("mode").and_then(|v| v.as_str()).unwrap_or("default").to_string();
            let task = crate::scheduler::ScheduledTask {
                id: args.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                name,
                project_id,
                prompt,
                trigger,
                provider: sess.as_ref().map(|s| s.provider),
                model: sess.as_ref().map(|s| s.model.clone()),
                mode,
                use_worktree: false,
                enabled: false,
                created_by_ai: true,
                pending_confirmation: true,
                last_run_at: None,
                last_status: None,
                last_error: None,
                run_history: Vec::new(),
            };
            let saved = sched.save_schedule(task)?;
            Ok(json!({ "ok": true, "pending_confirmation": true, "schedule": saved }))
        }
        "delete_schedule" => {
            let sched = state
                .deps
                .scheduler
                .as_ref()
                .ok_or_else(|| "SchedulerEngine not attached".to_string())?;
            let id = args
                .get("id")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "delete_schedule requires 'id'".to_string())?;
            let proposed = sched.delete_schedule(id, true)?;
            Ok(json!({ "ok": true, "pending_confirmation": proposed, "id": id }))
        }
        "send_message_to_session" => {
            let bus = state
                .deps
                .orchestration
                .as_ref()
                .ok_or_else(|| "OrchestrationBus not attached".to_string())?;
            let to = args
                .get("to_session_id")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "send_message_to_session requires 'to_session_id'".to_string())?;
            let msg = args
                .get("message")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "send_message_to_session requires 'message'".to_string())?;
            bus.send_message_to_session(sessions, &lease.session_id, to, msg, false)
        }
        "start_session" => {
            let bus = state
                .deps
                .orchestration
                .as_ref()
                .ok_or_else(|| "OrchestrationBus not attached".to_string())?;
            let prompt = args.get("prompt").and_then(|v| v.as_str()).unwrap_or("");
            let provider = args.get("provider").and_then(|v| v.as_str()).and_then(|p| match p.trim().to_ascii_lowercase().as_str() {
                "claude" | "claude_code" => Some(gravity_remote_core::providers::ProviderId::ClaudeCode),
                "codex" => Some(gravity_remote_core::providers::ProviderId::Codex),
                "agy" | "antigravity" => Some(gravity_remote_core::providers::ProviderId::Antigravity),
                _ => None,
            });
            let model = args.get("model").and_then(|v| v.as_str()).map(str::to_string);
            let parallel = args.get("parallel_count").and_then(|v| v.as_u64()).unwrap_or(1) as usize;
            let child = bus
                .start_child_session(sessions, &lease.session_id, provider, model, prompt, parallel)
                .await?;
            Ok(json!({ "ok": true, "child": child }))
        }
        "run_cross_engine_agent" => {
            let bus = state
                .deps
                .orchestration
                .as_ref()
                .ok_or_else(|| "OrchestrationBus not attached".to_string())?;
            let target_str = args
                .get("target_provider")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "run_cross_engine_agent requires 'target_provider'".to_string())?;
            let target_provider = match target_str.trim().to_ascii_lowercase().as_str() {
                "claude" | "claude_code" => gravity_remote_core::providers::ProviderId::ClaudeCode,
                "codex" => gravity_remote_core::providers::ProviderId::Codex,
                _ => gravity_remote_core::providers::ProviderId::Antigravity,
            };
            let user_req = args
                .get("user_request")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "run_cross_engine_agent requires 'user_request'".to_string())?;
            let task_prompt = args
                .get("task_prompt")
                .and_then(|v| v.as_str())
                .ok_or_else(|| "run_cross_engine_agent requires 'task_prompt'".to_string())?;
            let child = bus
                .run_cross_engine_agent(
                    sessions,
                    &lease.session_id,
                    target_provider,
                    user_req,
                    task_prompt,
                )
                .await?;
            Ok(json!({ "ok": true, "child": child }))
        }
        other => Err(format!("Unknown tool '{}'", other)),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gravity_remote_core::config::BridgeConfig;
    use std::sync::RwLock;

    async fn post_mcp(
        port: u16,
        host_header: &str,
        origin: Option<&str>,
        bearer: Option<&str>,
        body: &Value,
    ) -> (u16, Value) {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};
        let mut stream = tokio::net::TcpStream::connect(format!("127.0.0.1:{}", port))
            .await
            .unwrap();
        let body_str = body.to_string();
        let mut req = format!(
            "POST /mcp/gravity HTTP/1.1\r\nHost: {}\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: {}\r\n",
            host_header,
            body_str.len()
        );
        if let Some(org) = origin {
            req.push_str(&format!("Origin: {}\r\n", org));
        }
        if let Some(tok) = bearer {
            req.push_str(&format!("Authorization: Bearer {}\r\n", tok));
        }
        req.push_str("\r\n");
        req.push_str(&body_str);
        stream.write_all(req.as_bytes()).await.unwrap();
        let mut buf = Vec::new();
        stream.read_to_end(&mut buf).await.unwrap();
        let raw = String::from_utf8_lossy(&buf);
        let (head, json_body) = raw.split_once("\r\n\r\n").unwrap();
        let code = head
            .lines()
            .next()
            .and_then(|l| l.split_whitespace().nth(1))
            .and_then(|s| s.parse::<u16>().ok())
            .unwrap_or(0);
        let val = serde_json::from_str(json_body).unwrap_or_else(|_| json!({ "raw": json_body }));
        (code, val)
    }

    #[tokio::test]
    async fn test_ec86_in_app_mcp_security_and_four_tools() {
        let cfg = Arc::new(RwLock::new(BridgeConfig::default()));
        let sessions = Arc::new(SessionManager::new_with_persistence(cfg, false));
        let sid = sessions.create_test_session(5);

        let mcp = AppMcpServer::start(Arc::clone(&sessions)).await.unwrap();
        let port = mcp.addr.port();
        let host = format!("127.0.0.1:{}", port);
        let main_tok = mcp.issue_lease(&sid, "run_1", false);
        let sub_tok = mcp.issue_lease(&sid, "run_sub", true);

        let list_req = json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list", "params": {} });

        // 1. Origin header MUST be rejected 403
        let (c_org, _) = post_mcp(port, &host, Some("https://evil.example"), Some(&main_tok), &list_req).await;
        assert_eq!(c_org, 403);

        // 2. Spoofed Host header MUST be rejected 403
        let (c_host, _) = post_mcp(port, "evil.local:80", None, Some(&main_tok), &list_req).await;
        assert_eq!(c_host, 403);

        // 3. Invalid Bearer token MUST be rejected 401
        let (c_auth, _) = post_mcp(port, &host, None, Some("wrong_token"), &list_req).await;
        assert_eq!(c_auth, 401);

        // 4. Valid main lease sees all Stage 10 + Stage 11 tools
        let (c_ok, tools_resp) = post_mcp(port, &host, None, Some(&main_tok), &list_req).await;
        assert_eq!(c_ok, 200);
        let listed = tools_resp["result"]["tools"].as_array().unwrap();
        assert!(listed.len() >= 15);
        assert!(listed.iter().any(|t| t["name"] == "wrap_up"));
        assert!(listed.iter().any(|t| t["name"] == "read_run_output"));
        assert!(listed.iter().any(|t| t["name"] == "run_cross_engine_agent"));

        // 5. Sub-agent lease blocked from calling wrap_up / update_plan (-32003)
        let wrap_req = json!({
            "jsonrpc": "2.0", "id": 2, "method": "tools/call",
            "params": {
                "name": "wrap_up",
                "arguments": {
                    "summary": "Fixed auth token refresh and verified unit tests.",
                    "question": "Run full release check?",
                    "actions": [{ "label": "Run Tests", "prompt": "cargo test" }]
                }
            }
        });
        let (c_sub, sub_resp) = post_mcp(port, &host, None, Some(&sub_tok), &wrap_req).await;
        assert_eq!(c_sub, 200);
        assert_eq!(sub_resp["error"]["code"], -32003);

        // 6. Main lease executes wrap_up, update_plan, check_mermaid (valid & invalid)
        let (c_wrap, wrap_resp) = post_mcp(port, &host, None, Some(&main_tok), &wrap_req).await;
        assert_eq!(c_wrap, 200);
        assert_eq!(wrap_resp["result"]["structuredContent"]["ok"], true);

        let plan_req = json!({
            "jsonrpc": "2.0", "id": 3, "method": "tools/call",
            "params": {
                "name": "update_plan",
                "arguments": {
                    "items": [
                        { "id": "s1", "title": "Inspect bug", "status": "done" },
                        { "id": "s2", "title": "Write fix", "status": "in_progress" }
                    ]
                }
            }
        });
        let (c_plan, plan_resp) = post_mcp(port, &host, None, Some(&main_tok), &plan_req).await;
        assert_eq!(c_plan, 200);
        assert_eq!(plan_resp["result"]["structuredContent"]["steps"].as_array().unwrap().len(), 2);

        let bad_mmd = json!({
            "jsonrpc": "2.0", "id": 4, "method": "tools/call",
            "params": {
                "name": "check_mermaid",
                "arguments": { "source": "flowchart TD\nA[Label (Info)] --> B" }
            }
        });
        let (_, mmd_bad_resp) = post_mcp(port, &host, None, Some(&main_tok), &bad_mmd).await;
        assert_eq!(mmd_bad_resp["result"]["structuredContent"]["valid"], false);

        let good_mmd = json!({
            "jsonrpc": "2.0", "id": 5, "method": "tools/call",
            "params": {
                "name": "check_mermaid",
                "arguments": { "source": "flowchart TD\nA[\"Label (Info)\"] --> B[\"Done\"]" }
            }
        });
        let (_, mmd_good_resp) = post_mcp(port, &host, None, Some(&main_tok), &good_mmd).await;
        assert_eq!(mmd_good_resp["result"]["structuredContent"]["valid"], true);

        // Verify capability-checked fallback helpers
        assert!(tools::antigravity_mcp_servers_value(Some(&mcp.mcp_url()), Some(&main_tok), false).as_array().unwrap().is_empty());
        assert_eq!(tools::antigravity_mcp_servers_value(Some(&mcp.mcp_url()), Some(&main_tok), true).as_array().unwrap().len(), 1);
    }
}
