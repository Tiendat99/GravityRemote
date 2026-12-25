use std::net::SocketAddr;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::providers::ProviderId;

use super::{verify_bearer_header, AppState};

#[derive(Deserialize, Default)]
pub(super) struct ProvidersQuery {
    refresh: Option<u8>,
}

pub(super) async fn api_list_providers(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<ProvidersQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let gaming = state.sessions.is_gaming_mode();
    let list = if q.refresh == Some(1) {
        let refreshed = state.providers.refresh_all(gaming, true).await;
        let pv = state.sessions.bump_providers_version();
        state.sessions.broadcast_pc_event(json!({
            "type": "providers_updated",
            "providers": refreshed,
            "sync_version": pv,
        }));
        refreshed
    } else {
        state.providers.snapshot()
    };
    let configured_default = state.config.read().unwrap().default_provider;
    let effective_default =
        gravity_remote_core::providers::registry::ProviderRegistry::resolve_effective_default_from(
            &list,
            configured_default,
        );
    let custom_providers = gravity_remote_core::providers::custom::load_custom_providers();
    let near_limits = state.sessions.near_limit_alerts_snapshot();
    let failover_hint = near_limits
        .iter()
        .find_map(|a| {
            let pid = ProviderId::from_str_loose(&a.provider)?;
            crate::stats::recommend_failover_target(pid, &list, &near_limits, &a.message)
        });
    Ok(Json(json!({
        "default_provider": configured_default.as_str(),
        "effective_default_provider": effective_default.as_str(),
        "providers": list,
        "custom_providers": custom_providers,
        "custom_providers_experimental": true,
        "failover_hint": failover_hint,
        "gaming_mode": gaming,
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct RefreshProviderQuery {
    deep_auth: Option<u8>,
}

pub(super) async fn api_refresh_provider(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<RefreshProviderQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let Some(pid) = ProviderId::from_str_loose(&id) else {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": format!("Unknown provider '{}'", id) })),
        ));
    };
    let status = state
        .providers
        .refresh_one(pid, q.deep_auth.unwrap_or(1) == 1)
        .await;
    let all = state.providers.snapshot();
    let pv = state.sessions.bump_providers_version();
    state.sessions.broadcast_pc_event(json!({
        "type": "providers_updated",
        "provider": pid.as_str(),
        "providers": all,
        "sync_version": pv,
    }));
    Ok(Json(json!({
        "provider": status,
        "providers": all,
        "sync_version": pv,
    })))
}

#[cfg(test)]
mod tests {
    use std::net::SocketAddr;

    use serde_json::{json, Value};

    use gravity_remote_core::config::BridgeConfig;
    use gravity_remote_core::providers::ProviderId;

    use crate::server::{build_router, AppState};
    use crate::session_manager::SessionSummary;

    #[tokio::test]
    async fn test_ec43_ec56_ec63_providers_endpoints_and_hotplug_refresh() {
        let tmp = std::env::temp_dir().join(format!("gr_srv_prov_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();
        let fake_codex = tmp.join("codex.cmd");

        let mut cfg = BridgeConfig {
            pairing_pin: "654321".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        };
        cfg.providers.codex.executable = Some(fake_codex.to_string_lossy().to_string());

        let state = AppState::new(cfg, false);
        let token = state
            .auth
            .issue_ephemeral_test_token("127.0.0.1", Some("Test"))
            .unwrap()
            .access_token;
        let router = build_router(state);
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv_handle = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let base = format!("http://127.0.0.1:{}", addr.port());

        // 1. /api/health returns multi_provider capability + 3 providers fast (< 1s)
        let health_val = http_json("GET", &format!("{}/api/health", base), None, None).await;
        assert_eq!(health_val["status"], "ok");
        assert_eq!(health_val["default_provider"], "antigravity");
        assert!(health_val["effective_default_provider"].as_str().is_some());
        assert_eq!(health_val["providers"].as_array().unwrap().len(), 3);
        let caps = health_val["capabilities"].as_array().unwrap();
        assert!(caps.iter().any(|c| c.as_str() == Some("multi_provider")));

        // 2. Verify EC-113 (/api/pair -> 410 Gone) & query /api/providers
        let (gone_code, _) = {
            let mut st = tokio::net::TcpStream::connect(addr).await.unwrap();
            let body_str = r#"{"pin":"654321"}"#;
            let req = format!(
                "POST /api/pair HTTP/1.1\r\nHost: 127.0.0.1:{}\r\nConnection: close\r\nContent-Type: application/json\r\nContent-Length: {}\r\n\r\n{}",
                addr.port(),
                body_str.len(),
                body_str
            );
            use tokio::io::{AsyncReadExt, AsyncWriteExt};
            st.write_all(req.as_bytes()).await.unwrap();
            let mut raw = Vec::new();
            st.read_to_end(&mut raw).await.unwrap();
            let txt = String::from_utf8_lossy(&raw).to_string();
            let code: u16 = txt.lines().next().and_then(|l| l.split_whitespace().nth(1)).and_then(|s| s.parse().ok()).unwrap_or(0);
            (code, txt)
        };
        assert_eq!(gone_code, 410, "POST /api/pair must return 410 Gone (EC-113)");

        let prov_val = http_json("GET", &format!("{}/api/providers", base), Some(&token), None).await;
        assert_eq!(prov_val["providers"].as_array().unwrap().len(), 3);
        assert!(prov_val["effective_default_provider"].as_str().is_some());

        // 3. Hot-plug codex binary without restarting server -> POST /api/providers/codex/refresh (EC-63)
        std::fs::write(&fake_codex, "@echo off\r\necho codex-cli 0.35.0\r\n").unwrap();
        let ref_val = http_json(
            "POST",
            &format!("{}/api/providers/codex/refresh?deep_auth=0", base),
            Some(&token),
            Some(json!({})),
        )
        .await;
        assert_eq!(ref_val["provider"]["id"], "codex");
        assert_eq!(ref_val["provider"]["installed"], true);
        assert_eq!(ref_val["provider"]["version"], "0.35.0");
        assert_eq!(ref_val["provider"]["version_ok"], true);
        assert!(ref_val["sync_version"].as_u64().unwrap() >= 2);

        // 4. Backward compatibility: v1.5 SessionSummary JSON without provider defaults to antigravity (EC-56)
        let legacy_sess = r#"{
            "id":"s1","project_id":"p1","project_name":"Demo",
            "model":"flash","mode":"default","status":"idle","pending_approval":null
        }"#;
        let parsed: SessionSummary = serde_json::from_str(legacy_sess).unwrap();
        assert_eq!(parsed.provider, ProviderId::Antigravity);

        srv_handle.abort();
        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[tokio::test]
    async fn test_ec57_handoff_session_preserves_source_and_creates_target() {
        let tmp = std::env::temp_dir().join(format!("gr_srv_handoff_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();

        let cfg = BridgeConfig {
            pairing_pin: "135790".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            allowed_roots: vec![tmp.to_string_lossy().to_string()],
            ..Default::default()
        };

        let state = AppState::new(cfg, false);
        let proj = gravity_remote_core::config::ProjectInfo {
            id: "proj-handoff".to_string(),
            name: "HandoffRepo".to_string(),
            path: tmp.to_string_lossy().to_string(),
            is_git: false,
            source: "manual".to_string(),
            is_managed: true,
            pinned: false,
            default_model: None,
            default_mode: None,
            default_provider: Some(ProviderId::Antigravity),
        };
        let src_summary = state
            .sessions
            .create_session_with_provider(
                proj,
                Some(ProviderId::Antigravity),
                Some("gemini-4-hydrogen-high".to_string()),
                Some("default".to_string()),
                None,
            )
            .expect("create source session");
        state.sessions.seed_test_events(
            &src_summary.id,
            "Fix Login Flow",
            vec![
                json!({
                    "type": "user_message",
                    "text": "Investigate OAuth token refresh timeout on retry."
                }),
                json!({
                    "type": "text_delta",
                    "text": "Found stale lock in AuthRefreshManager."
                }),
            ],
        );

        let router = build_router(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv_handle = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let base = format!("http://127.0.0.1:{}", addr.port());
        let token = state
            .auth
            .issue_ephemeral_test_token("127.0.0.1", Some("Test"))
            .unwrap()
            .access_token;

        let handoff_val = http_json(
            "POST",
            &format!("{}/api/sessions/{}/handoff", base, src_summary.id),
            Some(&token),
            Some(json!({
                "target_provider": "claude_code",
                "model": "sonnet",
                "mode": "plan"
            })),
        )
        .await;

        let new_id = handoff_val["session_id"].as_str().unwrap().to_string();
        assert_ne!(new_id, src_summary.id);
        assert_eq!(handoff_val["source_session_id"], src_summary.id);
        assert_eq!(handoff_val["provider"], "claude_code");
        assert_eq!(handoff_val["model"], "sonnet");
        assert_eq!(handoff_val["mode"], "plan");
        assert!(handoff_val["title"]
            .as_str()
            .unwrap()
            .starts_with("Handoff · Fix Login Flow"));
        let ctx_bytes = handoff_val["handoff_context_bytes"].as_u64().unwrap();
        assert!(ctx_bytes > 0 && ctx_bytes <= 8_192);

        let hist_val = http_json(
            "GET",
            &format!("{}/api/sessions/{}/history", base, new_id),
            Some(&token),
            None,
        )
        .await;
        let hist_events = hist_val["events"].as_array().unwrap();
        let handoff_msg = hist_events
            .iter()
            .find(|e| e["type"] == "user_message")
            .and_then(|e| e["text"].as_str())
            .expect("handoff user_message in new session history");
        assert!(handoff_msg.contains("OAuth token refresh timeout"));
        assert!(handoff_msg.contains("AuthRefreshManager"));
        assert!(handoff_msg.len() <= 8_192);

        // Source session must remain intact alongside the new target session (EC-57)
        let list_val = http_json("GET", &format!("{}/api/sessions", base), Some(&token), None).await;
        let sessions = list_val["sessions"].as_array().unwrap();
        assert!(sessions
            .iter()
            .any(|s| s["id"] == src_summary.id && s["provider"] == "antigravity"));
        assert!(sessions
            .iter()
            .any(|s| s["id"] == new_id && s["provider"] == "claude_code"));

        srv_handle.abort();
        let _ = std::fs::remove_dir_all(&tmp);
    }

    async fn http_json(
        method: &str,
        url: &str,
        token: Option<&str>,
        body: Option<Value>,
    ) -> Value {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let rest = url.strip_prefix("http://").unwrap();
        let (host_port, path) = rest.split_once('/').unwrap();
        let mut stream = tokio::net::TcpStream::connect(host_port).await.unwrap();
        let body_str = body.map(|b| b.to_string()).unwrap_or_default();
        let mut req = format!(
            "{} /{} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n",
            method, path, host_port
        );
        if let Some(t) = token {
            req.push_str(&format!("Authorization: Bearer {}\r\n", t));
        }
        if !body_str.is_empty() {
            req.push_str("Content-Type: application/json\r\n");
            req.push_str(&format!("Content-Length: {}\r\n", body_str.len()));
        }
        req.push_str("\r\n");
        req.push_str(&body_str);
        stream.write_all(req.as_bytes()).await.unwrap();
        let mut buf = Vec::new();
        stream.read_to_end(&mut buf).await.unwrap();
        let raw = String::from_utf8_lossy(&buf);
        let (_, json_body) = raw.split_once("\r\n\r\n").unwrap();
        serde_json::from_str(json_body).unwrap_or_else(|e| {
            panic!("Invalid JSON from {} {}: {} (raw={})", method, url, e, raw)
        })
    }
}
