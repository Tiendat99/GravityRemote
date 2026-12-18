use std::net::SocketAddr;
use std::time::Duration;

use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::Json;
use futures_util::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};

use crate::session_manager::PromptImageAttachment;
use super::AppState;

#[derive(Deserialize)]
pub(super) struct WsQuery {
    token: Option<String>,
    ticket: Option<String>,
    last_event_id: Option<u64>,
    after_seq: Option<u64>,
}

pub(super) async fn ws_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<WsQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    // EC-72: Reject long-lived ?token= on WebSocket URLs
    if q.token.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden; use POST /api/auth/ws-ticket or first-frame auth" })),
        )
            .into_response();
    }
    if let Some(ticket) = q.ticket.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        if !state.auth.consume_ws_ticket(ticket) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid, expired, or already-used WebSocket ticket" })),
            )
                .into_response();
        }
        let last_eid = q.after_seq.or(q.last_event_id).unwrap_or(0);
        let sub = state.sessions.subscribe(&id, last_eid);
        let Some((replay, rx)) = sub else {
            return (
                StatusCode::NOT_FOUND,
                Json(json!({ "error": "Session not found" })),
            )
                .into_response();
        };
        return ws.on_upgrade(move |socket| {
            handle_ws_socket(socket, state, id, Some((replay, rx)), ip, true)
        });
    }

    // First-frame auth flow: upgrade, await {"type":"auth","token":"..."|"ticket":"...","last_event_id":0}
    ws.on_upgrade(move |socket| handle_ws_socket(socket, state, id, None, ip, false))
}

async fn handle_ws_socket(
    mut socket: WebSocket,
    state: AppState,
    session_id: String,
    initial_sub: Option<(Vec<Value>, tokio::sync::broadcast::Receiver<Value>)>,
    client_ip: String,
    already_authed: bool,
) {
    let (replay, mut rx) = if already_authed {
        initial_sub.unwrap()
    } else {
        let auth_result = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
        let Some((token, last_eid)) = parse_ws_auth_frame(auth_result) else {
            let _ = socket
                .send(Message::Text(
                    json!({"type":"error","message":"Unauthorized WebSocket auth frame"})
                        .to_string()
                        .into(),
                ))
                .await;
            let _ = socket.close().await;
            return;
        };
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip))
            && !state.auth.consume_ws_ticket(&token)
        {
            let _ = socket
                .send(Message::Text(
                    json!({"type":"error","message":"Invalid or expired token"})
                        .to_string()
                        .into(),
                ))
                .await;
            let _ = socket.close().await;
            return;
        }
        let Some(sub) = state.sessions.subscribe(&session_id, last_eid) else {
            let _ = socket
                .send(Message::Text(
                    json!({"type":"error","message":"Session not found"})
                        .to_string()
                        .into(),
                ))
                .await;
            let _ = socket.close().await;
            return;
        };
        sub
    };

    let (mut sender, mut receiver) = socket.split();

    for ev in replay {
        if let Ok(txt) = serde_json::to_string(&ev) {
            if sender.send(Message::Text(txt.into())).await.is_err() {
                return;
            }
        }
    }

    if let Some(reconcile) = state.sessions.reconcile_snapshot(&session_id) {
        if let Ok(txt) = serde_json::to_string(&reconcile) {
            if sender.send(Message::Text(txt.into())).await.is_err() {
                return;
            }
        }
    }

    let mut send_task = tokio::spawn(async move {
        loop {
            match rx.recv().await {
                Ok(ev) => {
                    if let Ok(txt) = serde_json::to_string(&ev) {
                        if sender.send(Message::Text(txt.into())).await.is_err() {
                            break;
                        }
                    }
                }
                Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                Err(_) => break,
            }
        }
    });

    let state_in = state.clone();
    let sid_in = session_id.clone();
    let mut recv_task = tokio::spawn(async move {
        while let Some(Ok(msg)) = receiver.next().await {
            match msg {
                Message::Text(txt) => {
                    if let Ok(val) = serde_json::from_str::<Value>(&txt) {
                        let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
                        match kind {
                            "prompt" => {
                                let text = val
                                    .get("text")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("")
                                    .to_string();
                                let client_msg_id = val
                                    .get("client_msg_id")
                                    .and_then(|v| v.as_str())
                                    .map(|s| s.to_string());
                                let images: Vec<PromptImageAttachment> = val
                                    .get("images")
                                    .and_then(|v| serde_json::from_value(v.clone()).ok())
                                    .unwrap_or_default();
                                if !text.is_empty() || !images.is_empty() {
                                    state_in.orchestration.notify_user_turn(&sid_in);
                                    if let Some((mins, loop_prompt)) =
                                        crate::scheduler::parse_loop_slash_command(&text)
                                    {
                                        let proj_id = state_in
                                            .sessions
                                            .session_summary(&sid_in)
                                            .map(|s| s.project_id)
                                            .unwrap_or_default();
                                        let _ = state_in.scheduler.create_session_loop(
                                            &proj_id,
                                            &sid_in,
                                            mins,
                                            &loop_prompt,
                                            chrono::Utc::now(),
                                        );
                                        let _ = state_in
                                            .sessions
                                            .send_prompt_rich(&sid_in, loop_prompt, images, client_msg_id)
                                            .await;
                                    } else {
                                        let _ = state_in
                                            .sessions
                                            .send_prompt_rich(&sid_in, text, images, client_msg_id)
                                            .await;
                                    }
                                }
                            }
                            "approval_response" => {
                                let req_id = val
                                    .get("request_id")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("");
                                let decision = val
                                    .get("decision")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("deny");
                                if let Ok(clamped) = state_in
                                    .sessions
                                    .resolve_approval_clamped(&sid_in, req_id, decision)
                                {
                                    if clamped.was_clamped {
                                        state_in.audit.record(
                                            "approval_clamped",
                                            None,
                                            json!({
                                                "session_id": sid_in,
                                                "request_id": req_id,
                                                "requested": decision,
                                                "effective": clamped.effective_decision,
                                                "reason": clamped.clamp_reason,
                                            }),
                                        );
                                    }
                                }
                            }
                            "cancel" => {
                                let _ = state_in.sessions.cancel_session(&sid_in).await;
                            }
                            "steer" => {
                                let text = val.get("text").and_then(|x| x.as_str()).unwrap_or("").to_string();
                                let mode = val.get("mode").and_then(|x| x.as_str()).unwrap_or("next_stop").to_string();
                                let _ = state_in.sessions.steer_session(&sid_in, text, mode).await;
                            }
                            "steer_withdraw" => {
                                if let Some(steer_id) = val.get("steer_id").and_then(|x| x.as_str()) {
                                    let _ = state_in.sessions.withdraw_steer(&sid_in, steer_id);
                                }
                            }
                            "steer_send_now" => {
                                if let Some(steer_id) = val.get("steer_id").and_then(|x| x.as_str()) {
                                    let _ = state_in.sessions.send_steer_now(&sid_in, steer_id).await;
                                }
                            }
                            "queue_add" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "add", val.clone()).await;
                            }
                            "queue_pause" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "pause", val.clone()).await;
                            }
                            "queue_resume" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "resume", val.clone()).await;
                            }
                            "queue_remove" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "remove", val.clone()).await;
                            }
                            "queue_reorder" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "reorder", val.clone()).await;
                            }
                            "queue_steer_in" => {
                                let _ = state_in.sessions.queue_action(&sid_in, "steer_in", val.clone()).await;
                            }
                            "ping" => {}
                            _ => {}
                        }
                    }
                }
                Message::Close(_) => break,
                _ => {}
            }
        }
    });

    tokio::select! {
        _ = &mut send_task => recv_task.abort(),
        _ = &mut recv_task => send_task.abort(),
    }
}

pub(super) async fn ws_events(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Query(q): Query<WsQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    if q.token.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden; use POST /api/auth/ws-ticket or first-frame auth" })),
        )
            .into_response();
    }
    if let Some(ticket) = q.ticket.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        if !state.auth.consume_ws_ticket(ticket) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid, expired, or already-used WebSocket ticket" })),
            )
                .into_response();
        }
        return ws.on_upgrade(move |socket| handle_events_socket(socket, state, ip, true));
    }

    ws.on_upgrade(move |socket| handle_events_socket(socket, state, ip, false))
}

async fn handle_events_socket(
    mut socket: WebSocket,
    state: AppState,
    client_ip: String,
    already_authed: bool,
) {
    if !already_authed {
        let auth_result = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
        let Some((token, _)) = parse_ws_auth_frame(auth_result) else {
            let _ = socket.close().await;
            return;
        };
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip))
            && !state.auth.consume_ws_ticket(&token)
        {
            let _ = socket.close().await;
            return;
        }
    }

    let mut rx = state.sessions.subscribe_pc_events();
    let (mut sender, mut receiver) = socket.split();
    let (direct_tx, mut direct_rx) = tokio::sync::mpsc::channel::<Value>(32);

    // Send initial sync_hello snapshot right upon connecting so clients get current versions & gaming mode
    let init_clock = state.sessions.sync_clock_snapshot();
    let _ = direct_tx
        .send(json!({
            "type": "sync_delta",
            "versions": {
                "projects_v": init_clock.projects_v,
                "conversations_v": init_clock.conversations_v,
                "sessions_v": init_clock.sessions_v,
                "config_v": init_clock.config_v,
                "providers_v": init_clock.providers_v,
            },
            "projects_changed": false,
            "conversations_changed": false,
            "sessions_changed": false,
            "config_changed": false,
            "providers_changed": false,
            "gaming_mode": state.sessions.is_gaming_mode(),
            "active_sessions_count": state.sessions.live_session_count(),
        }))
        .await;

    let mut send_task = tokio::spawn(async move {
        loop {
            tokio::select! {
                Some(direct_ev) = direct_rx.recv() => {
                    if let Ok(txt) = serde_json::to_string(&direct_ev) {
                        if sender.send(Message::Text(txt.into())).await.is_err() {
                            break;
                        }
                    }
                }
                res = rx.recv() => {
                    match res {
                        Ok(ev) => {
                            if let Ok(txt) = serde_json::to_string(&ev) {
                                if sender.send(Message::Text(txt.into())).await.is_err() {
                                    break;
                                }
                            }
                        }
                        Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(_) => break,
                    }
                }
            }
        }
    });

    let state_for_recv = state.clone();
    let mut recv_task = tokio::spawn(async move {
        while let Some(Ok(msg)) = receiver.next().await {
            match msg {
                Message::Text(txt) => {
                    if let Ok(val) = serde_json::from_str::<Value>(&txt) {
                        match val.get("type").and_then(|v| v.as_str()) {
                            Some("ping") => {
                                let _ = direct_tx
                                    .send(json!({
                                        "type": "pong",
                                        "ts": chrono::Utc::now().timestamp_millis(),
                                    }))
                                    .await;
                            }
                            Some("sync_hello") => {
                                let versions = val.get("versions");
                                let cp = versions
                                    .and_then(|v| v.get("projects_v"))
                                    .and_then(|v| v.as_u64())
                                    .unwrap_or(0);
                                let cc = versions
                                    .and_then(|v| v.get("conversations_v"))
                                    .and_then(|v| v.as_u64())
                                    .unwrap_or(0);
                                let cs = versions
                                    .and_then(|v| v.get("sessions_v"))
                                    .and_then(|v| v.as_u64())
                                    .unwrap_or(0);
                                let cfgv = versions
                                    .and_then(|v| v.get("config_v"))
                                    .and_then(|v| v.as_u64())
                                    .unwrap_or(0);
                                let cpv = versions
                                    .and_then(|v| v.get("providers_v"))
                                    .and_then(|v| v.as_u64())
                                    .unwrap_or(0);
                                let now = state_for_recv.sessions.sync_clock_snapshot();
                                let _ = direct_tx
                                    .send(json!({
                                        "type": "sync_delta",
                                        "versions": {
                                            "projects_v": now.projects_v,
                                            "conversations_v": now.conversations_v,
                                            "sessions_v": now.sessions_v,
                                            "config_v": now.config_v,
                                            "providers_v": now.providers_v,
                                        },
                                        "projects_changed": cp < now.projects_v,
                                        "conversations_changed": cc < now.conversations_v,
                                        "sessions_changed": cs < now.sessions_v,
                                        "config_changed": cfgv < now.config_v,
                                        "providers_changed": cpv < now.providers_v,
                                        "gaming_mode": state_for_recv.sessions.is_gaming_mode(),
                                        "active_sessions_count": state_for_recv.sessions.live_session_count(),
                                    }))
                                    .await;
                            }
                            _ => {}
                        }
                    }
                }
                Message::Close(_) => break,
                _ => {}
            }
        }
    });

    tokio::select! {
        _ = &mut send_task => recv_task.abort(),
        _ = &mut recv_task => send_task.abort(),
    }
}

pub(super) fn parse_ws_auth_frame(
    res: Result<Option<Result<Message, axum::Error>>, tokio::time::error::Elapsed>,
) -> Option<(String, u64)> {
    let Ok(Some(Ok(Message::Text(txt)))) = res else {
        return None;
    };
    let val = serde_json::from_str::<Value>(&txt).ok()?;
    if val.get("type").and_then(|v| v.as_str()) != Some("auth") {
        return None;
    }
    let token = val
        .get("ticket")
        .or_else(|| val.get("token"))
        .and_then(|v| v.as_str())?
        .trim()
        .to_string();
    if token.is_empty() {
        return None;
    }
    let last_eid = val
        .get("after_seq")
        .or_else(|| val.get("last_event_id"))
        .and_then(|v| v.as_u64())
        .unwrap_or(0);
    Some((token, last_eid))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_parse_ws_auth_frame_valid_and_invalid() {
        let ok_msg = Message::Text(r#"{"type":"auth","token":"abc123","last_event_id":42}"#.into());
        let parsed = parse_ws_auth_frame(Ok(Some(Ok(ok_msg))));
        assert_eq!(parsed, Some(("abc123".to_string(), 42)));

        let bad_msg = Message::Text(r#"{"type":"other","token":"abc123"}"#.into());
        assert_eq!(parse_ws_auth_frame(Ok(Some(Ok(bad_msg)))), None);
    }
}
