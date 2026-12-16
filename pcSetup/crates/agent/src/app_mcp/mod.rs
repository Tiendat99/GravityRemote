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

#[derive(Clone)]
pub struct AppMcpState {
    pub expected_host: String,
    pub leases: Arc<Mutex<HashMap<String, McpLease>>>,
    pub sessions: Arc<SessionManager>,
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
                let result = execute_mcp_tool(&state.sessions, &lease, tool_name, args);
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

fn execute_mcp_tool(
    sessions: &SessionManager,
    lease: &McpLease,
    tool_name: &str,
    args: Value,
) -> Result<Value, String> {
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

        // 4. Valid main lease sees all 4 tools
        let (c_ok, tools_resp) = post_mcp(port, &host, None, Some(&main_tok), &list_req).await;
        assert_eq!(c_ok, 200);
        assert_eq!(tools_resp["result"]["tools"].as_array().unwrap().len(), 4);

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
