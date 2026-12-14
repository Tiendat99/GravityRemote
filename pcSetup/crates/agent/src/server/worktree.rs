use std::net::SocketAddr;
use std::path::Path;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use crate::git_service;

use super::{verify_bearer_header, AppState};

#[derive(Deserialize, Default)]
pub(super) struct SessionDiffQuery {
    file: Option<String>,
    max_bytes: Option<usize>,
}

pub(super) async fn api_session_diff(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<SessionDiffQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let Some(cwd) = state.sessions.session_cwd(&id) else {
        return Err((
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Session not found" })),
        ));
    };
    let max_bytes = q.max_bytes.unwrap_or(250_000).clamp(4096, 1_000_000);
    let file_filter = q.file;
    let diff = tokio::task::spawn_blocking(move || {
        git_service::get_project_diff_scoped(Path::new(&cwd), file_filter.as_deref(), max_bytes)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    Ok(Json(serde_json::to_value(diff).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_worktree_facts(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let Some(exists_cwd) = state.sessions.session_cwd(&id) else {
        return Err((
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Session not found" })),
        ));
    };
    let _ = exists_cwd;

    let Some(meta) = state.sessions.session_worktree_meta(&id) else {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Session is not running in an isolated Git worktree" })),
        ));
    };

    let wt_path = meta.worktree_path.clone();
    let branch = meta.branch.clone();
    let repo_root = meta.repo_root.clone();
    let created_at = meta.created_at.clone();
    let active_sessions = meta.active_sessions_count;

    let facts = tokio::task::spawn_blocking(move || {
        git_service::inspect_worktree_facts(
            Path::new(&repo_root),
            Path::new(&wt_path),
            &branch,
            created_at.as_deref(),
            active_sessions,
        )
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    let mut val = serde_json::to_value(&facts).unwrap_or_else(|_| json!({}));
    if let Some(obj) = val.as_object_mut() {
        obj.insert(
            "owner_session_id".to_string(),
            json!(meta.owner_session_id),
        );
    }
    Ok(Json(val))
}

pub(super) async fn api_worktree_carry(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let (summary, seeded_files, carried_changes) = state
        .sessions
        .carry_session_to_worktree(&id)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(json!({
        "session_id": summary.id,
        "project_id": summary.project_id,
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
        "provider": summary.provider.as_str(),
        "cwd": summary.cwd,
        "worktree_path": summary.worktree_path,
        "worktree_branch": summary.worktree_branch,
        "worktree_owner_session_id": summary.worktree_owner_session_id,
        "carried_changes": carried_changes,
        "seeded_files": seeded_files,
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct WorktreeMergeReq {
    #[serde(default)]
    dry_run: Option<bool>,
    #[serde(default)]
    confirm: bool,
}

pub(super) async fn api_worktree_merge(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    body: Option<Json<WorktreeMergeReq>>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    if state.sessions.session_cwd(&id).is_none() {
        return Err((
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Session not found" })),
        ));
    }
    let Some(meta) = state.sessions.session_worktree_meta(&id) else {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Session is not running in an isolated Git worktree" })),
        ));
    };

    let req = body.map(|b| b.0).unwrap_or_default();
    let effective_dry_run = req.dry_run.unwrap_or(!req.confirm);
    if !effective_dry_run && !req.confirm {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "2-step confirmation required: set confirm=true after dry_run=true" })),
        ));
    }

    let repo_root = meta.repo_root.clone();
    let branch = meta.branch.clone();
    let result = tokio::task::spawn_blocking(move || {
        git_service::merge_worktree(Path::new(&repo_root), &branch, effective_dry_run)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;

    if !effective_dry_run && result.has_conflicts {
        return Err((
            StatusCode::CONFLICT,
            Json(serde_json::to_value(&result).unwrap_or_else(|_| json!({ "has_conflicts": true }))),
        ));
    }
    if result.merged {
        state.sessions.broadcast_pc_event(json!({
            "type": "project_git_updated",
            "session_id": id,
            "branch": meta.branch,
            "merged": true,
        }));
    }
    Ok(Json(serde_json::to_value(result).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_worktree_delete(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let outcome = state
        .sessions
        .remove_session_worktree(&id)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(serde_json::to_value(outcome).unwrap_or_else(|_| json!({}))))
}
