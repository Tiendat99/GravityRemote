use std::net::SocketAddr;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use super::{verify_bearer_header, AppState};

#[derive(Deserialize, Default)]
pub(super) struct PaginatedMessagesQuery {
    before_seq: Option<u64>,
    after_seq: Option<u64>,
    limit: Option<usize>,
}

/// `GET /api/conversations/{id}/messages?before_seq=&after_seq=&limit=80` (`EC-108`)
pub(super) async fn api_get_conversation_messages(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<PaginatedMessagesQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let limit = q.limit.unwrap_or(80).clamp(1, 200);
    let payload = state
        .sessions
        .get_paginated_messages(&id, q.before_seq, q.after_seq, limit)
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(payload))
}

/// `POST /api/projects/trust-from-conversation/{id}` (`EC-110`)
pub(super) async fn api_trust_from_conversation(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let summary = state
        .sessions
        .trust_project_from_conversation(&id)
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(summary).unwrap_or_else(|_| json!({}))))
}

/// `POST /api/conversations/{id}/continue-context` (`EC-111`)
pub(super) async fn api_continue_context(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let summary = state
        .sessions
        .continue_conversation_with_context(&id)
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(summary).unwrap_or_else(|_| json!({}))))
}
