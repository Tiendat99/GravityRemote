use std::net::SocketAddr;
use std::path::Path;
use std::time::{Duration, Instant};

use futures_util::{SinkExt, StreamExt};
use serde_json::{json, Value};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio_tungstenite::connect_async;
use tokio_tungstenite::tungstenite::Message as WsMsg;

use gravity_remote_core::config::BridgeConfig;
use gravity_remote_core::diagnostics::run_acp_smoke_check;
use gravity_remote_core::i18n::Lang;
use gravity_remote_core::network;
use gravity_remote_core::{CheckItem, CheckStatus};

use crate::server::{build_router, AppState};

pub async fn run_edge_case_suite(cfg: &BridgeConfig) -> Vec<CheckItem> {
    let lang = Lang::from_code(&cfg.language);
    let mut results = Vec::new();

    // Spin up an isolated ephemeral test server on 0.0.0.0:0
    let mut test_cfg = cfg.clone();
    test_cfg.pairing_pin = "654321".to_string();
    test_cfg.approval_timeout_seconds = 1;

    let state = AppState::new(test_cfg.clone(), false);
    let router = build_router(state.clone());

    let listener = match tokio::net::TcpListener::bind("0.0.0.0:0").await {
        Ok(l) => l,
        Err(e) => {
            results.push(CheckItem {
                id: "bind_ephemeral".to_string(),
                name: "Bind 0.0.0.0 Ephemeral Server".to_string(),
                status: CheckStatus::Fail,
                detail: format!("Failed binding test listener: {}", e),
                duration_ms: 0,
            });
            return results;
        }
    };
    let port = listener.local_addr().map(|a| a.port()).unwrap_or(0);
    let srv_handle = tokio::spawn(async move {
        let _ = axum::serve(
            listener,
            router.into_make_service_with_connect_info::<SocketAddr>(),
        )
        .await;
    });

    // Case 1: Loopback & LAN IP reachability (/api/health)
    let t1 = Instant::now();
    let mut hosts = vec!["127.0.0.1".to_string()];
    if let Ok(ns) = network::inspect_network(cfg.port) {
        for entry in ns.ips {
            if !entry.is_virtual && !entry.is_tailscale {
                hosts.push(entry.ip);
                break;
            }
        }
    }
    let mut reach_ok = Vec::new();
    let mut reach_err = Vec::new();
    for host in &hosts {
        match http_request(host, port, "GET", "/api/health", None, None).await {
            Ok((200, body)) if body.contains("\"status\":\"ok\"") => {
                reach_ok.push(format!("{}:{}", host, port));
            }
            Ok((code, body)) => reach_err.push(format!("{}:{} -> HTTP {} {}", host, port, code, body)),
            Err(e) => reach_err.push(format!("{}:{} -> {}", host, port, e)),
        }
    }
    results.push(CheckItem {
        id: "test_lan_bind".to_string(),
        name: lang
            .tr(
                "Kiểm tra kết nối HTTP nội bộ & LAN (/api/health)",
                "Loopback & LAN HTTP Bind (/api/health)",
            )
            .to_string(),
        status: if reach_err.is_empty() {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if reach_err.is_empty() {
            match lang {
                Lang::Vi => format!("Sẵn sàng trên {}", reach_ok.join(", ")),
                Lang::En => format!("OK on {}", reach_ok.join(", ")),
            }
        } else {
            format!("OK: [{}] | Error: [{}]", reach_ok.join(", "), reach_err.join("; "))
        },
        duration_ms: t1.elapsed().as_millis(),
    });

    // Case 2: Auth 401, /api/pair 410 Gone (EC-113), PairV2 Breaker 429 & Ephemeral Token
    let t2 = Instant::now();
    let unauth_ok = matches!(
        http_request("127.0.0.1", port, "GET", "/api/projects", None, None).await,
        Ok((401, _))
    );
    let pair_gone_ok = matches!(
        http_request("127.0.0.1", port, "POST", "/api/pair", None, Some(r#"{"pin":"000000"}"#)).await,
        Ok((410, _))
    );
    let mut got_lockout = false;
    for attempt in 1..=10 {
        if let Ok((code, _)) = http_request(
            "127.0.0.1",
            port,
            "POST",
            "/api/pair/v2/hello",
            None,
            Some(r#"{"mobile_node_id":"bad_nid","proof":"0000"}"#),
        )
        .await
        {
            if attempt == 10 && code == 429 {
                got_lockout = true;
            }
        }
    }
    let valid_token = state
        .auth
        .issue_ephemeral_test_token("test-client-2", Some("SelfTest"))
        .map(|t| t.access_token);
    let authed_projects_ok = match valid_token.as_deref() {
        Some(tok) => matches!(
            http_request("127.0.0.1", port, "GET", "/api/projects", Some(tok), None).await,
            Ok((200, _))
        ),
        None => false,
    };

    results.push(CheckItem {
        id: "test_auth_bruteforce".to_string(),
        name: lang
            .tr(
                "Bảo mật Token (401), /api/pair 410 Gone & Chống dò PairV2 (429)",
                "Token Security (401), /api/pair 410 Gone & PairV2 Breaker (429)",
            )
            .to_string(),
        status: if unauth_ok && pair_gone_ok && got_lockout && authed_projects_ok {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: format!(
            "unauth_401={}, pair_410={}, lockout_429={}, valid_token_200={}",
            unauth_ok, pair_gone_ok, got_lockout, authed_projects_ok
        ),
        duration_ms: t2.elapsed().as_millis(),
    });

    // Case 3: Path Traversal 403 Forbidden
    let t3 = Instant::now();
    let traversal_blocked = match valid_token.as_deref() {
        Some(tok) => matches!(
            http_request(
                "127.0.0.1",
                port,
                "GET",
                "/api/projects/..%5CWindows/diff",
                Some(tok),
                None,
            )
            .await,
            Ok((403, _))
        ),
        None => false,
    };
    results.push(CheckItem {
        id: "test_path_traversal".to_string(),
        name: lang
            .tr(
                "Chặn vượt thư mục cho phép (403 Forbidden)",
                "Path Traversal Guard (.. -> 403 Forbidden)",
            )
            .to_string(),
        status: if traversal_blocked {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if traversal_blocked {
            lang.tr(
                "Chặn chính xác đường dẫn vượt ra ngoài thư mục cho phép",
                "Blocked paths escaping allowed workspace roots",
            )
            .to_string()
        } else {
            lang.tr(
                "Không trả về mã 403 khi truy cập ngoài thư mục",
                "Did not return 403 for path traversal attempt",
            )
            .to_string()
        },
        duration_ms: t3.elapsed().as_millis(),
    });

    // Case 4: Approval Timeout Auto-Deny
    let t4 = Instant::now();
    let approval_timeout_ok = if let Some(ref tok) = valid_token {
        test_approval_timeout_flow(&state, port, tok).await
    } else {
        false
    };
    results.push(CheckItem {
        id: "test_approval_timeout".to_string(),
        name: lang
            .tr(
                "Tự động từ chối khi quá thời gian phê duyệt",
                "Approval Timeout Auto-Deny",
            )
            .to_string(),
        status: if approval_timeout_ok {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if approval_timeout_ok {
            lang.tr(
                "Hết thời gian chờ tự động từ chối an toàn, không treo dịch vụ",
                "Timed out approvals safely resolved to deny without hanging",
            )
            .to_string()
        } else {
            lang.tr(
                "Không nhận được trạng thái từ chối khi quá thời gian",
                "Did not receive approval_resolved=deny on timeout",
            )
            .to_string()
        },
        duration_ms: t4.elapsed().as_millis(),
    });

    // Case 5: WebSocket Disconnect & ReplayBuffer Recovery
    let t5 = Instant::now();
    let replay_ok = if let Some(ref tok) = valid_token {
        test_ws_replay_flow(&state, port, tok).await
    } else {
        false
    };
    results.push(CheckItem {
        id: "test_ws_replay".to_string(),
        name: lang
            .tr(
                "Khôi phục sự kiện WebSocket khi rớt mạng",
                "WebSocket Disconnect & ReplayBuffer Recovery",
            )
            .to_string(),
        status: if replay_ok {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if replay_ok {
            lang.tr(
                "Kết nối lại khôi phục đầy đủ 100% sự kiện bị lỡ",
                "Reconnecting with last_event_id replayed 100% of missed events",
            )
            .to_string()
        } else {
            lang.tr(
                "Mất sự kiện hoặc không kết nối lại được WebSocket",
                "Missed events or failed reconnecting WebSocket",
            )
            .to_string()
        },
        duration_ms: t5.elapsed().as_millis(),
    });

    // Case 6: PATCH session config + /ws/events + First-frame WS Auth + Device Revocation
    let t6 = Instant::now();
    let contract_ok = test_patch_ws_auth_and_device_revoke(&state, port).await;
    results.push(CheckItem {
        id: "test_patch_and_revoke".to_string(),
        name: lang
            .tr(
                "Đổi cấu hình phiên, xác thực WS & thu hồi thiết bị",
                "PATCH Session, WS First-Frame Auth & Device Revocation",
            )
            .to_string(),
        status: if contract_ok {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if contract_ok {
            lang.tr(
                "Đổi mô hình/chế độ, xác thực WS và thu hồi thiết bị hoạt động chính xác",
                "PATCH model/mode, WS first-frame auth, and token revocation succeeded",
            )
            .to_string()
        } else {
            lang.tr(
                "Lỗi đổi cấu hình phiên, xác thực WS hoặc thu hồi thiết bị",
                "Failed PATCH session, WS first-frame auth, or token revocation",
            )
            .to_string()
        },
        duration_ms: t6.elapsed().as_millis(),
    });

    // Case 7: Project Management CRUD (POST / PATCH / DELETE /api/projects + traversal check)
    let t7 = Instant::now();
    let proj_crud_ok = test_project_management_crud(&state, port).await;
    results.push(CheckItem {
        id: "test_project_management".to_string(),
        name: lang
            .tr(
                "Quản lý dự án (Thêm / Sửa / Xóa + Chặn vượt thư mục)",
                "Project Management (Add / Edit / Delete + Traversal Guard)",
            )
            .to_string(),
        status: if proj_crud_ok {
            CheckStatus::Pass
        } else {
            CheckStatus::Fail
        },
        detail: if proj_crud_ok {
            lang.tr(
                "Thêm, đổi tên, ghim và xóa dự án qua API hoạt động chính xác",
                "Adding, renaming, pinning, and deleting projects via API succeeded",
            )
            .to_string()
        } else {
            lang.tr(
                "Lỗi thêm/sửa/xóa dự án qua REST API",
                "Failed project CRUD via REST API",
            )
            .to_string()
        },
        duration_ms: t7.elapsed().as_millis(),
    });

    // Case 8: Live `agy acp` initialize + session/new + session/cancel + clean exit
    if let Some(agy_exe) = gravity_remote_core::agy::discover_agy_executable() {
        let cwd = cfg
            .allowed_roots
            .first()
            .map(|s| Path::new(s).to_path_buf())
            .filter(|p| p.is_dir())
            .unwrap_or_else(std::env::temp_dir);
        results.push(run_acp_smoke_check(&agy_exe, &cwd).await);
    } else {
        results.push(CheckItem {
            id: "acp_lifecycle".to_string(),
            name: "ACP JSON-RPC (initialize + session/new + cancel)".to_string(),
            status: CheckStatus::Skip,
            detail: lang
                .tr("Bỏ qua vì chưa cài agy CLI", "Skipped because agy CLI is not installed")
                .to_string(),
            duration_ms: 0,
        });
    }

    srv_handle.abort();
    results
}

async fn test_approval_timeout_flow(state: &AppState, port: u16, token: &str) -> bool {
    let sid = state.sessions.create_test_session(1);
    let Some((ticket, _)) = state.auth.issue_ws_ticket(token, Some("127.0.0.1")) else {
        return false;
    };
    let url = format!("ws://127.0.0.1:{}/ws/sessions/{}?ticket={}", port, sid, ticket);
    let Ok((mut ws, _)) = connect_async(&url).await else {
        return false;
    };
    let prompt_msg = json!({ "type": "prompt", "text": "__TRIGGER_APPROVAL__" }).to_string();
    if ws.send(WsMsg::Text(prompt_msg.into())).await.is_err() {
        return false;
    }

    let mut saw_required = false;
    let mut saw_denied = false;
    let deadline = tokio::time::Instant::now() + Duration::from_secs(4);
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(Duration::from_millis(500), ws.next()).await {
            Ok(Some(Ok(WsMsg::Text(txt)))) => {
                if let Ok(v) = serde_json::from_str::<Value>(&txt) {
                    let t = v.get("type").and_then(|s| s.as_str()).unwrap_or("");
                    if t == "approval_required" {
                        saw_required = true;
                    } else if t == "approval_resolved"
                        && v.get("decision").and_then(|d| d.as_str()) == Some("deny")
                    {
                        saw_denied = true;
                    } else if t == "turn_complete" && saw_required && saw_denied {
                        return true;
                    }
                }
            }
            _ => continue,
        }
    }
    false
}

async fn test_ws_replay_flow(state: &AppState, port: u16, token: &str) -> bool {
    let sid = state.sessions.create_test_session(1);
    let Some((ticket1, _)) = state.auth.issue_ws_ticket(token, Some("127.0.0.1")) else {
        return false;
    };
    let url1 = format!("ws://127.0.0.1:{}/ws/sessions/{}?ticket={}", port, sid, ticket1);
    let Ok((mut ws1, _)) = connect_async(&url1).await else {
        return false;
    };

    let _ = ws1
        .send(WsMsg::Text(json!({ "type": "prompt", "text": "part1" }).to_string().into()))
        .await;

    let mut last_eid = 0u64;
    let deadline1 = tokio::time::Instant::now() + Duration::from_secs(3);
    while tokio::time::Instant::now() < deadline1 {
        match tokio::time::timeout(Duration::from_millis(300), ws1.next()).await {
            Ok(Some(Ok(WsMsg::Text(txt)))) => {
                if let Ok(v) = serde_json::from_str::<Value>(&txt) {
                    if let Some(eid) = v.get("event_id").and_then(|e| e.as_u64()) {
                        last_eid = last_eid.max(eid);
                    }
                    if v.get("type").and_then(|t| t.as_str()) == Some("turn_complete") {
                        break;
                    }
                }
            }
            _ => continue,
        }
    }
    let _ = ws1.close(None).await;
    if last_eid == 0 {
        return false;
    }

    // Trigger a prompt while disconnected
    if state.sessions.send_prompt(&sid, "missed_while_offline".to_string()).await.is_err() {
        return false;
    }
    tokio::time::sleep(Duration::from_millis(150)).await;

    // Reconnect with last_event_id and verify missed event arrives (via fresh 1-use ticket)
    let Some((ticket2, _)) = state.auth.issue_ws_ticket(token, Some("127.0.0.1")) else {
        return false;
    };
    let url2 = format!(
        "ws://127.0.0.1:{}/ws/sessions/{}?ticket={}&last_event_id={}",
        port, sid, ticket2, last_eid
    );
    let Ok((mut ws2, _)) = connect_async(&url2).await else {
        return false;
    };
    let deadline2 = tokio::time::Instant::now() + Duration::from_secs(3);
    while tokio::time::Instant::now() < deadline2 {
        match tokio::time::timeout(Duration::from_millis(300), ws2.next()).await {
            Ok(Some(Ok(WsMsg::Text(txt)))) => {
                if txt.contains("missed_while_offline") {
                    return true;
                }
            }
            _ => break,
        }
    }
    false
}

async fn test_patch_ws_auth_and_device_revoke(state: &AppState, port: u16) -> bool {
    let Some(issued) = state
        .auth
        .issue_ephemeral_test_token("127.0.0.10", Some("TestPhone"))
    else {
        return false;
    };
    let tok = issued.access_token;

    let sid = state.sessions.create_test_session(1);

    let patch_body = r#"{"model":"gemini-4-hydrogen-xhigh","mode":"plan"}"#;
    let Ok((200, patch_resp)) = http_request(
        "127.0.0.1",
        port,
        "PATCH",
        &format!("/api/sessions/{}", sid),
        Some(&tok),
        Some(patch_body),
    )
    .await
    else {
        return false;
    };
    if !patch_resp.contains("gemini-4-hydrogen-xhigh") || !patch_resp.contains("plan") {
        return false;
    }

    let ev_url = format!("ws://127.0.0.1:{}/ws/events", port);
    let Ok((mut ev_ws, _)) = connect_async(&ev_url).await else {
        return false;
    };
    let auth_frame = json!({ "type": "auth", "token": tok, "last_event_id": 0 }).to_string();
    if ev_ws.send(WsMsg::Text(auth_frame.into())).await.is_err() {
        return false;
    }
    tokio::time::sleep(Duration::from_millis(80)).await;
    if state
        .sessions
        .send_prompt(&sid, "multiplex_ping".to_string())
        .await
        .is_err()
    {
        return false;
    }

    let mut saw_pc_event = false;
    let deadline = tokio::time::Instant::now() + Duration::from_secs(3);
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(Duration::from_millis(300), ev_ws.next()).await {
            Ok(Some(Ok(WsMsg::Text(txt)))) => {
                if txt.contains("pc_event") && txt.contains("turn_complete") {
                    saw_pc_event = true;
                    break;
                }
            }
            _ => continue,
        }
    }
    let _ = ev_ws.close(None).await;
    if !saw_pc_event {
        return false;
    }

    let Ok((200, devs_json)) = http_request("127.0.0.1", port, "GET", "/api/devices", Some(&tok), None).await else {
        return false;
    };
    let Ok(devs_val) = serde_json::from_str::<Value>(&devs_json) else {
        return false;
    };
    let Some(token_id) = devs_val
        .get("devices")
        .and_then(|d| d.as_array())
        .and_then(|arr| {
            arr.iter().find(|item| item.get("device_name").and_then(|n| n.as_str()) == Some("TestPhone"))
        })
        .and_then(|item| item.get("token_id").and_then(|v| v.as_str()))
        .map(|s| s.to_string())
    else {
        return false;
    };

    let Ok((200, del_resp)) = http_request(
        "127.0.0.1",
        port,
        "DELETE",
        &format!("/api/devices/{}", token_id),
        Some(&tok),
        None,
    )
    .await
    else {
        return false;
    };
    if !del_resp.contains("true") {
        return false;
    }

    matches!(
        http_request("127.0.0.1", port, "GET", "/api/sessions", Some(&tok), None).await,
        Ok((401, _))
    )
}

async fn test_project_management_crud(state: &AppState, port: u16) -> bool {
    let Some(issued) = state
        .auth
        .issue_ephemeral_test_token("127.0.0.20", Some("ProjectTester"))
    else {
        return false;
    };
    let tok = issued.access_token;

    let tmp_dir = std::env::temp_dir().join(format!("gr_api_proj_test_{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&tmp_dir);

    // 1. Path traversal must be rejected (403)
    let bad_body = json!({ "path": "C:\\Users\\..\\Windows", "name": "Bad" }).to_string();
    let Ok((403, _)) = http_request(
        "127.0.0.1",
        port,
        "POST",
        "/api/projects",
        Some(&tok),
        Some(&bad_body),
    )
    .await
    else {
        return false;
    };

    // 2. Create project with create_if_missing = true
    let add_body = json!({
        "path": tmp_dir.to_string_lossy(),
        "name": "Desktop Alpha",
        "source": "desktop",
        "pinned": true,
        "create_if_missing": true
    })
    .to_string();
    let Ok((200, add_resp)) = http_request(
        "127.0.0.1",
        port,
        "POST",
        "/api/projects",
        Some(&tok),
        Some(&add_body),
    )
    .await
    else {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    };
    let Ok(add_val) = serde_json::from_str::<Value>(&add_resp) else {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    };
    let Some(proj_id) = add_val
        .get("project")
        .and_then(|p| p.get("id"))
        .and_then(|v| v.as_str())
        .map(|s| s.to_string())
    else {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    };

    // 3. Edit project alias
    let patch_body = json!({ "name": "Desktop Beta", "pinned": false }).to_string();
    let Ok((200, patch_resp)) = http_request(
        "127.0.0.1",
        port,
        "PATCH",
        &format!("/api/projects/{}", proj_id),
        Some(&tok),
        Some(&patch_body),
    )
    .await
    else {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    };
    if !patch_resp.contains("Desktop Beta") {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    }

    // 4. Delete project from config
    let Ok((200, del_resp)) = http_request(
        "127.0.0.1",
        port,
        "DELETE",
        &format!("/api/projects/{}", proj_id),
        Some(&tok),
        None,
    )
    .await
    else {
        let _ = std::fs::remove_dir_all(&tmp_dir);
        return false;
    };
    let _ = std::fs::remove_dir_all(&tmp_dir);
    del_resp.contains("\"removed\":true")
}

async fn http_request(
    host: &str,
    port: u16,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&str>,
) -> Result<(u16, String), String> {
    let addr = format!("{}:{}", host, port);
    let mut stream = tokio::time::timeout(Duration::from_secs(3), TcpStream::connect(&addr))
        .await
        .map_err(|_| format!("Connect timeout {}", addr))?
        .map_err(|e| format!("Connect failed {}: {}", addr, e))?;

    let mut req = format!("{} {} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n", method, path, addr);
    if let Some(tok) = token {
        req.push_str(&format!("Authorization: Bearer {}\r\n", tok));
    }
    if let Some(b) = body {
        req.push_str("Content-Type: application/json\r\n");
        req.push_str(&format!("Content-Length: {}\r\n", b.len()));
        req.push_str("\r\n");
        req.push_str(b);
    } else {
        req.push_str("\r\n");
    }

    stream
        .write_all(req.as_bytes())
        .await
        .map_err(|e| format!("Write error: {}", e))?;

    let mut raw = Vec::new();
    let _ = tokio::time::timeout(Duration::from_secs(3), stream.read_to_end(&mut raw)).await;
    let text = String::from_utf8_lossy(&raw).to_string();
    let status = text
        .lines()
        .next()
        .and_then(|l| l.split_whitespace().nth(1))
        .and_then(|s| s.parse::<u16>().ok())
        .ok_or_else(|| format!("Invalid HTTP response: {}", text))?;
    let body_part = text
        .split_once("\r\n\r\n")
        .map(|(_, b)| b.to_string())
        .unwrap_or_default();
    Ok((status, body_part))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn test_bridge_edge_cases_end_to_end() {
        let cfg = BridgeConfig {
            agy_executable: "nonexistent-agy-for-unit-test".to_string(),
            ..Default::default()
        };
        let items = run_edge_case_suite(&cfg).await;
        for item in &items {
            if item.id != "acp_lifecycle" {
                assert_eq!(
                    item.status,
                    CheckStatus::Pass,
                    "Edge case '{}' failed: {}",
                    item.name,
                    item.detail
                );
            }
        }
    }
}
