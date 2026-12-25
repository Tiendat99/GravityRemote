use std::net::SocketAddr;

use axum::extract::{ConnectInfo, Path as AxumPath, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::resolve_project_with_config;
use gravity_remote_core::providers::ProviderId;

use super::{verify_bearer_header, AppState};

#[derive(Deserialize)]
pub(super) struct ArenaStartReq {
    pub project_id: String,
    pub prompt: String,
    #[serde(default)]
    pub providers: Vec<String>,
    #[serde(default)]
    pub carry_changes: bool,
}

fn default_true() -> bool {
    true
}

#[derive(Deserialize)]
pub(super) struct ArenaPickReq {
    pub winner: String,
    #[serde(default = "default_true")]
    pub dry_run: bool,
}

pub(super) async fn api_list_arenas(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(json!({ "arenas": state.arena.list() })))
}

pub(super) async fn api_start_arena(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<ArenaStartReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let project = resolve_project_with_config(&cfg, &req.project_id)
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;

    let mut parsed_providers = Vec::new();
    for raw in &req.providers {
        let Some(pid) = ProviderId::from_str_loose(raw) else {
            return Err((
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": format!("Unknown or unsupported Arena provider: '{}'", raw) })),
            ));
        };
        parsed_providers.push(pid);
    }
    if parsed_providers.is_empty() {
        parsed_providers = state
            .providers
            .snapshot()
            .into_iter()
            .filter(|p| p.enabled && p.installed)
            .map(|p| p.id)
            .collect();
    }

    let run = state
        .arena
        .start_arena(
            &state.sessions,
            project,
            req.prompt,
            parsed_providers,
            req.carry_changes,
        )
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(run).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_get_arena(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let run = state
        .arena
        .refresh_arena(&state.sessions, &id)
        .await
        .ok_or_else(|| (StatusCode::NOT_FOUND, Json(json!({ "error": "Arena not found" }))))?;
    Ok(Json(serde_json::to_value(run).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_pick_arena(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<ArenaPickReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let res = state
        .arena
        .pick_winner(&state.sessions, &id, &req.winner, req.dry_run)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else if e.contains("already ") || e.contains("uncommitted") {
                StatusCode::CONFLICT
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    if !req.dry_run && res.has_conflicts {
        return Err((
            StatusCode::CONFLICT,
            Json(serde_json::to_value(res).unwrap_or_else(|_| json!({ "has_conflicts": true }))),
        ));
    }
    Ok(Json(serde_json::to_value(res).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_delete_arena(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let run = state
        .arena
        .cancel_and_cleanup(&state.sessions, &id)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::INTERNAL_SERVER_ERROR
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(serde_json::to_value(run).unwrap_or_else(|_| json!({}))))
}
