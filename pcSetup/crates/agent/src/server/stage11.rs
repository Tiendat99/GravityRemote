use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use chrono::{DateTime, Utc};
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::providers::ProviderId;

use crate::scheduler::{ScheduledTask, ScheduleTrigger};

use super::{verify_bearer_header, AppState};

#[derive(Deserialize)]
pub(super) struct CreateScheduleReq {
    #[serde(default)]
    id: String,
    name: String,
    project_id: String,
    prompt: String,
    trigger_kind: String, // "cron" | "every" | "once" | "session_loop"
    #[serde(default)]
    expression: Option<String>,
    #[serde(default)]
    minutes: Option<u64>,
    #[serde(default)]
    run_at: Option<String>,
    #[serde(default)]
    session_id: Option<String>,
    #[serde(default)]
    provider: Option<ProviderId>,
    #[serde(default)]
    model: Option<String>,
    #[serde(default = "default_mode_str")]
    mode: String,
    #[serde(default)]
    use_worktree: bool,
}

fn default_mode_str() -> String {
    "default".to_string()
}

pub(super) async fn api_list_schedules(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let schedules = state.scheduler.list_schedules();
    let holds = state.scheduler.list_holds(Utc::now());
    Ok(Json(json!({
        "schedules": schedules,
        "holds": holds,
    })))
}

pub(super) async fn api_create_schedule(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<CreateScheduleReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let trigger = match req.trigger_kind.trim().to_ascii_lowercase().as_str() {
        "cron" => ScheduleTrigger::Cron {
            expression: req.expression.unwrap_or_else(|| "0 * * * *".to_string()),
        },
        "every" => ScheduleTrigger::Every {
            minutes: req.minutes.unwrap_or(15),
        },
        "once" => ScheduleTrigger::Once {
            run_at: req
                .run_at
                .unwrap_or_else(|| (Utc::now() + chrono::Duration::minutes(5)).to_rfc3339()),
        },
        "session_loop" | "loop" => {
            let sid = req.session_id.unwrap_or_default();
            if sid.trim().is_empty() {
                return Err((
                    StatusCode::BAD_REQUEST,
                    Json(json!({ "error": "session_loop requires session_id" })),
                ));
            }
            ScheduleTrigger::SessionLoop {
                session_id: sid,
                interval_minutes: req.minutes.unwrap_or(10),
                expires_at: (Utc::now() + chrono::Duration::days(7)).to_rfc3339(),
            }
        }
        other => {
            return Err((
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": format!("Unsupported trigger_kind '{}'", other) })),
            ));
        }
    };

    let task = ScheduledTask {
        id: req.id,
        name: req.name,
        project_id: req.project_id,
        prompt: req.prompt,
        trigger,
        provider: req.provider,
        model: req.model,
        mode: req.mode,
        use_worktree: req.use_worktree,
        enabled: true,
        created_by_ai: false,
        pending_confirmation: false,
        last_run_at: None,
        last_status: None,
        last_error: None,
        run_history: Vec::new(),
    };

    let saved = state
        .scheduler
        .save_schedule(task)
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "schedule": saved })))
}

#[derive(Deserialize)]
pub(super) struct PatchScheduleReq {
    #[serde(default)]
    enabled: Option<bool>,
    #[serde(default)]
    confirm: Option<bool>,
}

pub(super) async fn api_patch_schedule(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<PatchScheduleReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    if let Some(approved) = req.confirm {
        let res = state
            .scheduler
            .confirm_schedule(&id, approved)
            .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
        return Ok(Json(json!({ "schedule": res })));
    }
    if let Some(en) = req.enabled {
        let res = state
            .scheduler
            .set_enabled(&id, en)
            .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
        return Ok(Json(json!({ "schedule": res })));
    }
    Err((
        StatusCode::BAD_REQUEST,
        Json(json!({ "error": "Provide 'enabled' or 'confirm'" })),
    ))
}

pub(super) async fn api_delete_schedule(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let deleted = state
        .scheduler
        .delete_schedule(&id, false)
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "deleted": deleted, "id": id })))
}

pub(super) async fn api_run_schedule_now(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let rec = state
        .scheduler
        .run_now(&id)
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "record": rec })))
}

pub(super) async fn api_clear_engine_hold(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(provider_str): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let pid = match provider_str.trim().to_ascii_lowercase().as_str() {
        "claude" | "claude_code" => ProviderId::ClaudeCode,
        "codex" => ProviderId::Codex,
        _ => ProviderId::Antigravity,
    };
    let cleared = state.scheduler.clear_engine_hold(pid);
    Ok(Json(json!({ "cleared": cleared, "provider": pid.as_str() })))
}

#[derive(Deserialize)]
pub(super) struct MessagePeerReq {
    to_session_id: String,
    message: String,
    #[serde(default)]
    confirmed_by_user: bool,
}

pub(super) async fn api_session_message_peer(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(from_id): AxumPath<String>,
    Json(req): Json<MessagePeerReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let res = state
        .orchestration
        .send_message_to_session(
            &state.sessions,
            &from_id,
            &req.to_session_id,
            &req.message,
            req.confirmed_by_user,
        )
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(res))
}

#[derive(Deserialize)]
pub(super) struct StartChildSessionReq {
    #[serde(default)]
    provider: Option<ProviderId>,
    #[serde(default)]
    model: Option<String>,
    #[serde(default)]
    prompt: String,
    #[serde(default = "default_one")]
    parallel_count: usize,
}

fn default_one() -> usize {
    1
}

pub(super) async fn api_session_start_child(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(parent_id): AxumPath<String>,
    Json(req): Json<StartChildSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let child = state
        .orchestration
        .start_child_session(
            &state.sessions,
            &parent_id,
            req.provider,
            req.model,
            &req.prompt,
            req.parallel_count,
        )
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "child": child })))
}

pub(super) async fn api_session_orchestration(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(state.orchestration.summary_for_session(&id)))
}

#[derive(Deserialize, Default)]
pub(super) struct SearchQueryParams {
    q: Option<String>,
    provider: Option<String>,
    limit: Option<usize>,
    cancel_key: Option<String>,
}

pub(super) async fn api_search_conversations(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(params): Query<SearchQueryParams>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let q = params.q.unwrap_or_default();
    let provider = params.provider.as_deref().and_then(|p| match p.trim().to_ascii_lowercase().as_str() {
        "agy" | "antigravity" => Some(ProviderId::Antigravity),
        "claude" | "claude_code" => Some(ProviderId::ClaudeCode),
        "codex" => Some(ProviderId::Codex),
        _ => None,
    });
    let limit = params.limit.unwrap_or(25);
    let cancel_key = params
        .cancel_key
        .unwrap_or_else(|| ip.clone());

    // Cancel any previously running search for this client immediately
    let token = Arc::new(AtomicBool::new(false));
    {
        let mut map = state.search_cancels.lock().unwrap();
        if let Some(prev) = map.insert(cancel_key, Arc::clone(&token)) {
            prev.store(true, Ordering::Relaxed);
        }
    }

    let search = Arc::clone(&state.search);
    let res = tokio::task::spawn_blocking(move || search.search(&q, provider, limit, &token))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    Ok(Json(serde_json::to_value(res).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_get_provider_proxy(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(json!({ "proxy": state.provider_proxy.status() })))
}

#[derive(Deserialize)]
pub(super) struct ConfigureProviderProxyReq {
    enabled: bool,
    upstream_url: String,
    #[serde(default)]
    model_override: Option<String>,
    #[serde(default)]
    api_key: Option<String>,
    #[serde(default)]
    allow_insecure_http_remote: bool,
}

pub(super) async fn api_configure_provider_proxy(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<ConfigureProviderProxyReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let status = state
        .provider_proxy
        .configure(
            req.enabled,
            &req.upstream_url,
            req.model_override,
            req.api_key,
            req.allow_insecure_http_remote,
        )
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    state
        .sessions
        .set_claude_proxy_env(state.provider_proxy.claude_env_overrides());
    Ok(Json(json!({ "proxy": status })))
}

#[allow(dead_code)]
pub(super) fn parse_optional_rfc3339(raw: Option<&str>) -> Option<DateTime<Utc>> {
    raw.and_then(|s| DateTime::parse_from_rfc3339(s).ok())
        .map(|d| d.with_timezone(&Utc))
}
