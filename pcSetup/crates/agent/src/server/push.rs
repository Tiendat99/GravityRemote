use std::net::SocketAddr;

use axum::extract::{ConnectInfo, Path as AxumPath, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde_json::{json, Value};

use crate::push_service::{RegisterPushSubscriptionReq, ZeroPayloadEnvelope};

use super::{verify_bearer_token_id, AppState};

pub(super) async fn api_push_vapid_public_key(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_token_id(&headers, Some(&ip), &state)?;
    Ok(Json(json!({
        "public_key": state.push.vapid_public_key(),
        "pc_fingerprint": state.push.pc_fingerprint(),
        "enabled": true,
    })))
}

pub(super) async fn api_push_list_subscriptions(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let token_id = verify_bearer_token_id(&headers, Some(&ip), &state)?;
    let list = state.push.list_for_token(&token_id);
    Ok(Json(json!({
        "subscriptions": list,
        "pc_fingerprint": state.push.pc_fingerprint(),
    })))
}

pub(super) async fn api_push_register_subscription(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<RegisterPushSubscriptionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let token_id = verify_bearer_token_id(&headers, Some(&ip), &state)?;
    let channel_str = req.channel.as_str().to_string();
    let view = state
        .push
        .upsert_subscription(&token_id, req)
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    state.audit.record(
        "push_subscription_registered",
        Some(&ip),
        json!({
            "token_id": token_id,
            "sub_id": view.id,
            "channel": channel_str,
        }),
    );
    Ok(Json(json!({
        "subscription": view,
        "pc_fingerprint": state.push.pc_fingerprint(),
    })))
}

pub(super) async fn api_push_delete_subscription(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let token_id = verify_bearer_token_id(&headers, Some(&ip), &state)?;
    let deleted = state.push.remove_by_id_for_token(&token_id, &id);
    if deleted {
        state.audit.record(
            "push_subscription_deleted",
            Some(&ip),
            json!({ "token_id": token_id, "sub_id": id }),
        );
    }
    Ok(Json(json!({ "deleted": deleted })))
}

pub(super) async fn api_push_test(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let token_id = verify_bearer_token_id(&headers, Some(&ip), &state)?;
    let env = ZeroPayloadEnvelope::new(
        "test_wakeup",
        state.push.pc_fingerprint(),
        "",
        "antigravity",
    );
    let report = state.push.dispatch_to_token(&token_id, env).await;
    Ok(Json(json!({
        "attempted": report.attempted,
        "delivered": report.delivered,
        "pruned": report.pruned,
        "errors": report.errors,
    })))
}
