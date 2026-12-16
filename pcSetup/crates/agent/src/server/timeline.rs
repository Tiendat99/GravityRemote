use std::net::SocketAddr;
use std::path::Path;

use axum::{
    extract::{ConnectInfo, Path as AxumPath, Query, State},
    http::{HeaderMap, StatusCode},
    Json,
};
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::resolve_project_with_config;

use crate::timeline::RewindError;

use super::projects::map_project_lookup;
use super::{verify_bearer_header, AppState};

#[derive(Deserialize, Default)]
pub(super) struct TimelineListQuery {
    #[serde(default)]
    session_id: Option<String>,
    #[serde(default)]
    limit: Option<usize>,
}

pub(super) async fn api_project_timeline(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(project_id): AxumPath<String>,
    Query(q): Query<TimelineListQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let entries = state
        .timeline
        .list_index(&project_id)
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e }))))?;
    let mut filtered: Vec<_> = entries
        .into_iter()
        .filter(|e| {
            q.session_id
                .as_deref()
                .map(|sid| e.session_id == sid)
                .unwrap_or(true)
        })
        .collect();
    filtered.reverse();
    let max_items = q.limit.unwrap_or(200).clamp(1, 500);
    filtered.truncate(max_items);
    Ok(Json(json!({
        "project_id": project_id,
        "entries": filtered,
    })))
}

pub(super) async fn api_project_timeline_entry(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath((project_id, entry_id)): AxumPath<(String, String)>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let entry = state
        .timeline
        .read_entry_by_id(&project_id, &entry_id)
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "entry": entry })))
}

pub(super) async fn api_project_gloss(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(project_id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let glosses = state.timeline.read_gloss_sidecar(&project_id);
    Ok(Json(json!({
        "project_id": project_id,
        "glosses": glosses,
    })))
}

#[derive(Deserialize)]
pub(super) struct RewindReq {
    pub entry_id: String,
    #[serde(default = "default_tier")]
    pub tier: u8,
    #[serde(default)]
    pub force_overwrite: bool,
    #[serde(default)]
    pub project_id: Option<String>,
}

fn default_tier() -> u8 {
    1
}

fn resolve_session_project(state: &AppState, session_id: &str, fallback_project_id: Option<&str>) -> Result<(String, String), (StatusCode, Json<Value>)> {
    if let Some((pid, cwd)) = state.sessions.session_project_and_cwd(session_id) {
        return Ok((pid, cwd));
    }
    if let Some(pid) = fallback_project_id {
        let cfg = state.config_snapshot();
        let proj = map_project_lookup(resolve_project_with_config(&cfg, pid))?;
        return Ok((proj.id, proj.path));
    }
    Err((StatusCode::NOT_FOUND, Json(json!({ "error": "Session not found" }))))
}

pub(super) async fn api_session_rewind_preview(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(session_id): AxumPath<String>,
    Json(body): Json<RewindReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let (project_id, cwd) = resolve_session_project(&state, &session_id, body.project_id.as_deref())?;
    let preview = state
        .timeline
        .preview_rewind(Path::new(&cwd), &project_id, &body.entry_id, body.tier)
        .map_err(|e| match e {
            RewindError::NotFound(msg) => (StatusCode::NOT_FOUND, Json(json!({ "error": msg }))),
            RewindError::ProvenanceConflict(p) => (StatusCode::CONFLICT, Json(serde_json::to_value(p).unwrap_or_default())),
            RewindError::Io(msg) => (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": msg }))),
        })?;
    Ok(Json(serde_json::to_value(preview).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_session_rewind_execute(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(session_id): AxumPath<String>,
    Json(body): Json<RewindReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let (project_id, cwd) = resolve_session_project(&state, &session_id, body.project_id.as_deref())?;
    let outcome = state
        .timeline
        .execute_rewind(
            Path::new(&cwd),
            &project_id,
            &body.entry_id,
            body.tier,
            body.force_overwrite,
        )
        .map_err(|e| match e {
            RewindError::NotFound(msg) => (StatusCode::NOT_FOUND, Json(json!({ "error": msg }))),
            RewindError::ProvenanceConflict(p) => (
                StatusCode::CONFLICT,
                Json(json!({
                    "error": "FR-34 Provenance Gate blocked Tier 2 overwrite on unclassified or diverged files",
                    "code": "FR34_PROVENANCE_CONFLICT",
                    "preview": p,
                })),
            ),
            RewindError::Io(msg) => (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": msg }))),
        })?;

    let _ = state
        .sessions
        .truncate_replay_to_turn_if_active(&session_id, outcome.turn_index);
    Ok(Json(serde_json::to_value(outcome).unwrap_or_else(|_| json!({}))))
}
