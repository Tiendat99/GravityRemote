use std::fs;
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant, SystemTime};

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{Html, IntoResponse, Response};
use axum::routing::{delete, get, patch, post};
use axum::{Json, Router};
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::agy;
use gravity_remote_core::config::{
    config_file_path, resolve_project_with_config, save_config, BridgeConfig,
};
use gravity_remote_core::network;
use gravity_remote_core::providers::registry::ProviderRegistry;
use gravity_remote_core::providers::ProviderId;

use crate::auth::{AuthManager, PairError};
use crate::session_manager::SessionManager;

mod host_control;
mod media;
mod projects;
mod providers;
mod tasks;
mod ws;

use host_control::{
    api_apply_host_update, api_focus_display_off, api_get_focus_mode, api_get_host_update,
    api_set_focus_mode, HostUpdateRuntimeState,
};
use media::{api_serve_local_media, api_serve_session_media};
use projects::{
    api_create_project, api_delete_project, api_desktop_projects, api_git_branches,
    api_git_checkout, api_git_commit, api_git_pull, api_git_push, api_git_stage,
    api_git_suggest_commit, api_patch_project, api_project_capabilities, api_project_diff,
    api_project_file, api_project_tree, api_projects,
};
use providers::{api_list_providers, api_refresh_provider};
use tasks::{api_project_tasks, api_run_project_task, ws_project_task_stream};
use ws::{ws_events, ws_session};

const WEB_INDEX_HTML: &str = include_str!("../../../../assets/web_ui/index.html");
const WEB_STYLE_CSS: &str = include_str!("../../../../assets/web_ui/style.css");
const WEB_APP_JS: &str = include_str!("../../../../assets/web_ui/app.js");

struct HealthSnapshotCache {
    refreshed_at: Instant,
    agy_version: String,
    mac_addresses: Vec<String>,
    initialized: bool,
}

#[derive(Clone)]
pub struct AppState {
    pub config: Arc<RwLock<BridgeConfig>>,
    pub persist_state: bool,
    pub auth: Arc<AuthManager>,
    pub sessions: Arc<SessionManager>,
    pub providers: Arc<ProviderRegistry>,
    pub host_update: Arc<Mutex<HostUpdateRuntimeState>>,
    config_mtime: Arc<Mutex<Option<SystemTime>>>,
    health_cache: Arc<RwLock<HealthSnapshotCache>>,
    health_refreshing: Arc<AtomicBool>,
}

fn current_config_mtime() -> Option<SystemTime> {
    fs::metadata(config_file_path())
        .and_then(|m| m.modified())
        .ok()
}

impl AppState {
    pub fn sync_config_from_disk_if_changed(&self) {
        if !self.persist_state {
            return;
        }
        let disk_mtime = current_config_mtime();
        let mut mtime_guard = self.config_mtime.lock().unwrap();
        if disk_mtime != *mtime_guard {
            if let Ok(raw) = fs::read_to_string(config_file_path()) {
                if let Ok(fresh) = serde_json::from_str::<BridgeConfig>(&raw) {
                    *self.config.write().unwrap() = fresh;
                    self.sessions.invalidate_conversations_cache();
                }
            }
            *mtime_guard = disk_mtime;
        }
    }

    pub fn mark_config_saved(&self) {
        if self.persist_state {
            *self.config_mtime.lock().unwrap() = current_config_mtime();
        }
    }

    pub fn config_snapshot(&self) -> BridgeConfig {
        self.sync_config_from_disk_if_changed();
        self.config.read().unwrap().clone()
    }

    pub fn new(config: BridgeConfig, persist_state: bool) -> Self {
        let initial_mtime = if persist_state { current_config_mtime() } else { None };
        let cfg = Arc::new(RwLock::new(config));
        let (pin, ttl_hours) = {
            let g = cfg.read().unwrap();
            (g.pairing_pin.clone(), g.token_ttl_hours)
        };
        let auth = Arc::new(AuthManager::new(pin, ttl_hours, persist_state));
        let sessions = Arc::new(SessionManager::new_with_persistence(
            Arc::clone(&cfg),
            persist_state,
        ));
        let providers = Arc::new(ProviderRegistry::new(Arc::clone(&cfg)));
        let state = Self {
            config: cfg,
            persist_state,
            auth,
            sessions,
            providers,
            host_update: Arc::new(Mutex::new(HostUpdateRuntimeState::default())),
            config_mtime: Arc::new(Mutex::new(initial_mtime)),
            health_cache: Arc::new(RwLock::new(HealthSnapshotCache {
                refreshed_at: Instant::now() - Duration::from_secs(600),
                agy_version: "unknown".to_string(),
                mac_addresses: Vec::new(),
                initialized: false,
            })),
            health_refreshing: Arc::new(AtomicBool::new(false)),
        };

        if tokio::runtime::Handle::try_current().is_ok() {
            state.sessions.start_background_reaper();
            state.trigger_background_health_refresh();
        }
        state
    }

    fn trigger_background_health_refresh(&self) {
        if self
            .health_refreshing
            .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
            .is_err()
        {
            return;
        }
        let exe = self.config.read().unwrap().agy_executable.clone();
        let cache = Arc::clone(&self.health_cache);
        let flag = Arc::clone(&self.health_refreshing);
        let providers = Arc::clone(&self.providers);
        let gaming = self.sessions.is_gaming_mode();
        tokio::spawn(async move {
            let (ver, macs) = tokio::task::spawn_blocking(move || {
                let macs = network::discover_mac_addresses_native();
                let ver = if gaming {
                    "cached".to_string()
                } else {
                    agy::agy_version(&exe).unwrap_or_else(|_| "unknown".to_string())
                };
                (ver, macs)
            })
            .await
            .unwrap_or_else(|_| ("unknown".to_string(), Vec::new()));

            if let Ok(mut guard) = cache.write() {
                if ver != "cached" || !guard.initialized {
                    guard.agy_version = ver;
                }
                guard.mac_addresses = macs;
                guard.refreshed_at = Instant::now();
                guard.initialized = true;
            }
            let _ = providers.refresh_all(gaming, false).await;
            flag.store(false, Ordering::SeqCst);
        });
    }
}

pub fn build_router(state: AppState) -> Router {
    Router::new()
        .route("/", get(serve_index))
        .route("/style.css", get(serve_css))
        .route("/app.js", get(serve_js))
        .route("/api/health", get(api_health))
        .route("/api/providers", get(api_list_providers))
        .route("/api/providers/{id}/refresh", post(api_refresh_provider))
        .route("/api/gaming-mode", get(api_get_gaming_mode).post(api_set_gaming_mode))
        .route("/api/focus-mode", get(api_get_focus_mode).post(api_set_focus_mode))
        .route("/api/focus-mode/display-off", post(api_focus_display_off))
        .route("/api/host/update", get(api_get_host_update))
        .route("/api/host/update/apply", post(api_apply_host_update))
        .route("/api/pair", post(api_pair))
        .route("/api/auth/refresh", post(api_auth_refresh))
        .route("/api/devices", get(api_list_devices))
        .route("/api/devices/{token_id}", delete(api_revoke_device))
        .route("/api/projects", get(api_projects).post(api_create_project))
        .route(
            "/api/projects/{id}",
            patch(api_patch_project).delete(api_delete_project),
        )
        .route("/api/desktop/projects", get(api_desktop_projects))
        .route("/api/projects/{id}/diff", get(api_project_diff))
        .route("/api/projects/{id}/tree", get(api_project_tree))
        .route("/api/projects/{id}/file", get(api_project_file))
        .route("/api/projects/{id}/capabilities", get(api_project_capabilities))
        .route("/api/projects/{id}/git/stage", post(api_git_stage))
        .route("/api/projects/{id}/git/commit", post(api_git_commit))
        .route("/api/projects/{id}/git/pull", post(api_git_pull))
        .route("/api/projects/{id}/git/push", post(api_git_push))
        .route("/api/projects/{id}/git/branches", get(api_git_branches))
        .route("/api/projects/{id}/git/checkout", post(api_git_checkout))
        .route("/api/projects/{id}/git/suggest-commit", post(api_git_suggest_commit))
        .route("/api/projects/{id}/tasks", get(api_project_tasks))
        .route("/api/projects/{id}/tasks/run", post(api_run_project_task))
        .route("/ws/projects/{id}/tasks/stream", get(ws_project_task_stream))
        .route("/api/media", get(api_serve_local_media))
        .route("/api/models", get(api_models))
        .route("/api/usage", get(api_usage))
        .route("/api/conversations", get(api_list_conversations))
        .route("/api/conversations/{id}/open", post(api_open_conversation))
        .route("/api/sessions", get(api_list_sessions).post(api_create_session))
        .route(
            "/api/sessions/{id}",
            delete(api_delete_session).patch(api_patch_session),
        )
        .route("/api/sessions/{id}/history", get(api_session_history))
        .route("/api/sessions/{id}/handoff", post(api_handoff_session))
        .route("/api/sessions/{id}/media/{media_id}", get(api_serve_session_media))
        .route("/api/sessions/{id}/approvals/{request_id}", post(api_resolve_approval))
        .route("/ws/sessions/{id}", get(ws_session))
        .route("/ws/events", get(ws_events))
        .with_state(state)
}

pub async fn run_server(state: AppState, bind_addr: SocketAddr) -> Result<(), String> {
    let listener = tokio::net::TcpListener::bind(bind_addr)
        .await
        .map_err(|e| format!("Failed binding {}: {}", bind_addr, e))?;
    let router = build_router(state);
    axum::serve(
        listener,
        router.into_make_service_with_connect_info::<SocketAddr>(),
    )
    .await
    .map_err(|e| format!("Server error: {}", e))
}

async fn serve_index() -> Html<&'static str> {
    Html(WEB_INDEX_HTML)
}

async fn serve_css() -> Response {
    ([(header::CONTENT_TYPE, "text/css; charset=utf-8")], WEB_STYLE_CSS).into_response()
}

async fn serve_js() -> Response {
    (
        [(header::CONTENT_TYPE, "application/javascript; charset=utf-8")],
        WEB_APP_JS,
    )
        .into_response()
}

fn extract_bearer_token(headers: &HeaderMap) -> &str {
    let auth_val = headers
        .get(header::AUTHORIZATION)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    auth_val.strip_prefix("Bearer ").unwrap_or("").trim()
}

fn verify_bearer_header(
    headers: &HeaderMap,
    client_ip: Option<&str>,
    state: &AppState,
) -> Result<String, (StatusCode, Json<Value>)> {
    let token = extract_bearer_token(headers);
    if state.auth.verify_token_with_ip(token, client_ip) {
        Ok(token.to_string())
    } else {
        Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Unauthorized: missing or invalid bearer token" })),
        ))
    }
}

#[derive(Deserialize, Default)]
struct HealthQuery {
    refresh: Option<u8>,
}

async fn api_health(
    State(state): State<AppState>,
    Query(q): Query<HealthQuery>,
) -> Json<Value> {
    let force_refresh = q.refresh == Some(1);
    let gaming_mode = state.sessions.is_gaming_mode();
    let focus_mode = state.sessions.is_focus_mode();
    if force_refresh {
        let exe = state.config.read().unwrap().agy_executable.clone();
        let (ver, macs) = tokio::task::spawn_blocking(move || {
            let ver = agy::agy_version(&exe).unwrap_or_else(|_| "unknown".to_string());
            let macs = network::discover_mac_addresses_native();
            (ver, macs)
        })
        .await
        .unwrap_or_else(|_| ("unknown".to_string(), Vec::new()));
        if let Ok(mut guard) = state.health_cache.write() {
            guard.agy_version = ver;
            guard.mac_addresses = macs;
            guard.refreshed_at = Instant::now();
            guard.initialized = true;
        }
    } else {
        let needs_refresh = {
            let guard = state.health_cache.read().unwrap();
            !guard.initialized
                || (!gaming_mode
                    && !focus_mode
                    && guard.refreshed_at.elapsed() >= Duration::from_secs(300))
        };
        if needs_refresh {
            state.trigger_background_health_refresh();
        }
    }

    let (agy_ver, mac_addresses) = {
        let guard = state.health_cache.read().unwrap();
        (guard.agy_version.clone(), guard.mac_addresses.clone())
    };
    let host_name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "windows-pc".to_string());
    let active_sessions = state
        .sessions
        .list_sessions()
        .into_iter()
        .filter(|s| s.status == "running" || s.status == "idle")
        .count();
    let running_sessions_count = state.sessions.running_sessions_count();
    let last_activity_at = state.sessions.last_activity_at();
    let providers_snapshot = state.providers.snapshot();
    let (port, default_provider) = {
        let g = state.config.read().unwrap();
        (g.port, g.default_provider)
    };

    let host_update_status = state.host_update.lock().unwrap().status.clone();
    let focus_started_at = state.sessions.focus_started_at();

    Json(json!({
        "status": "ok",
        "protocol_version": 2,
        "agent_version": gravity_remote_core::APP_VERSION,
        "agy_version": agy_ver,
        "host_name": host_name,
        "port": port,
        "active_sessions": active_sessions,
        "running_sessions_count": running_sessions_count,
        "last_activity_at": last_activity_at,
        "default_provider": default_provider.as_str(),
        "providers": providers_snapshot,
        "gaming_mode": gaming_mode,
        "gaming_mode_manual": state.sessions.gaming_mode_manual(),
        "focus_mode": focus_mode,
        "focus_started_at": focus_started_at,
        "host_update_status": host_update_status,
        "mac_addresses": mac_addresses,
        "capabilities": [
            "mdns",
            "patch_session",
            "multiplex_ws",
            "conversations_sync",
            "desktop_sync",
            "project_management",
            "file_explorer",
            "image_prompt",
            "wol",
            "git_actions",
            "gaming_mode",
            "auto_sync",
            "rich_chat",
            "rest_approval",
            "multi_provider",
            "focus_mode",
            "remote_host_update"
        ],
    }))
}

#[derive(Deserialize)]
struct GamingModeReq {
    enabled: bool,
}

async fn api_get_gaming_mode(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(json!({
        "gaming_mode": state.sessions.is_gaming_mode(),
        "gaming_mode_manual": state.sessions.gaming_mode_manual(),
        "gaming_mode_auto": state.config.read().unwrap().gaming_mode_auto,
    })))
}

async fn api_set_gaming_mode(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<GamingModeReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    state.sessions.set_gaming_mode_manual(req.enabled);
    if state.persist_state {
        let cfg_clone = {
            let mut g = state.config.write().unwrap();
            g.gaming_mode_manual = req.enabled;
            g.clone()
        };
        let _ = save_config(&cfg_clone);
        state.mark_config_saved();
    }
    Ok(Json(json!({
        "gaming_mode": state.sessions.is_gaming_mode(),
        "gaming_mode_manual": req.enabled,
    })))
}

#[derive(Deserialize)]
struct PairRequest {
    pin: String,
    #[serde(default)]
    device_name: Option<String>,
}

async fn api_pair(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(body): Json<PairRequest>,
) -> Response {
    let client_ip = addr.ip().to_string();
    match state
        .auth
        .pair_with_pin_for_device(&client_ip, body.pin.trim(), body.device_name.as_deref())
    {
        Ok((access_token, expires_at)) => Json(json!({
            "access_token": access_token,
            "expires_at": expires_at,
        }))
        .into_response(),
        Err(PairError::LockedOut(secs)) => (
            StatusCode::TOO_MANY_REQUESTS,
            Json(json!({ "error": format!("Too many failed PIN attempts. Locked for {}s.", secs) })),
        )
            .into_response(),
        Err(PairError::InvalidPin) => (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Invalid pairing PIN" })),
        )
            .into_response(),
    }
}

async fn api_auth_refresh(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let tok = verify_bearer_header(&headers, Some(&ip), &state)?;
    match state.auth.refresh_token(&tok, Some(&ip)) {
        Some((new_tok, expires_at)) => Ok(Json(json!({
            "access_token": new_tok,
            "expires_at": expires_at,
        }))),
        None => Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Token could not be refreshed" })),
        )),
    }
}

async fn api_list_devices(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let devices = state.auth.list_devices();
    Ok(Json(json!({ "devices": devices })))
}

async fn api_revoke_device(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(token_id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let revoked = state.auth.revoke_device(&token_id);
    Ok(Json(json!({ "revoked": revoked })))
}


#[derive(Deserialize, Default)]
struct ProviderFilterQuery {
    provider: Option<String>,
}

async fn api_models(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<ProviderFilterQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let agy_models = state.sessions.get_models_for_provider(ProviderId::Antigravity).await;
    let claude_models = state.sessions.get_models_for_provider(ProviderId::ClaudeCode).await;
    let codex_models = state.sessions.get_models_for_provider(ProviderId::Codex).await;
    let cfg = state.config.read().unwrap().clone();
    let requested = q
        .provider
        .as_deref()
        .filter(|s| !s.eq_ignore_ascii_case("all"))
        .and_then(ProviderId::from_str_loose);
    let primary_models = match requested {
        Some(ProviderId::Antigravity) | None => agy_models.clone(),
        Some(ProviderId::ClaudeCode) => claude_models.clone(),
        Some(ProviderId::Codex) => codex_models.clone(),
    };
    let claude_default = cfg
        .providers
        .claude_code
        .default_model
        .clone()
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "sonnet".to_string());
    let codex_default = cfg
        .providers
        .codex
        .default_model
        .clone()
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "gpt-5.3-codex".to_string());
    let agy_default = cfg
        .providers
        .antigravity
        .default_model
        .clone()
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| cfg.default_model.clone());
    let primary_default = match requested {
        Some(ProviderId::Antigravity) | None => agy_default.clone(),
        Some(ProviderId::ClaudeCode) => claude_default.clone(),
        Some(ProviderId::Codex) => codex_default.clone(),
    };
    Ok(Json(json!({
        "models": primary_models,
        "default_model": primary_default,
        "models_by_provider": {
            "antigravity": agy_models,
            "claude_code": claude_models,
            "codex": codex_models,
        },
        "default_model_by_provider": {
            "antigravity": agy_default,
            "claude_code": claude_default,
            "codex": codex_default,
        },
    })))
}

async fn api_usage(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(_q): Query<ProviderFilterQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let mut base = match state.sessions.get_usage().await {
        Ok(usage) => serde_json::to_value(usage).unwrap_or_else(|_| json!({})),
        Err(e) => json!({
            "cached_at": chrono::Utc::now().to_rfc3339(),
            "parsed": null,
            "raw_text": e,
        }),
    };
    let agy_snap = base.clone();
    let claude_snap = state
        .sessions
        .get_usage_for_provider(ProviderId::ClaudeCode)
        .await
        .ok()
        .and_then(|u| serde_json::to_value(u).ok())
        .unwrap_or(Value::Null);
    let codex_snap = state
        .sessions
        .get_usage_for_provider(ProviderId::Codex)
        .await
        .ok()
        .and_then(|u| serde_json::to_value(u).ok())
        .unwrap_or(Value::Null);
    if let Some(obj) = base.as_object_mut() {
        obj.insert(
            "by_provider".to_string(),
            json!({
                "antigravity": agy_snap,
                "claude_code": claude_snap,
                "codex": codex_snap,
            }),
        );
    }
    Ok(Json(base))
}

#[derive(Deserialize, Default)]
struct ConversationsQuery {
    refresh: Option<u8>,
    provider: Option<String>,
}

async fn api_list_conversations(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<ConversationsQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let gaming_mode = state.sessions.is_gaming_mode();
    let provider_filter = q
        .provider
        .as_deref()
        .filter(|s| !s.eq_ignore_ascii_case("all"))
        .and_then(ProviderId::from_str_loose);
    let list = state
        .sessions
        .list_conversations_filtered(provider_filter, q.refresh == Some(1))
        .await;
    Ok(Json(json!({ "conversations": list, "gaming_mode": gaming_mode })))
}

async fn api_open_conversation(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let summary = state
        .sessions
        .open_conversation(&id)
        .await
        .map_err(|e| {
            let code = if e.contains("allowed_roots") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::NOT_FOUND
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(json!({
        "session_id": summary.id,
        "project_id": summary.project_id,
        "project_name": summary.project_name,
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
        "acp_session_id": summary.acp_session_id,
        "provider": summary.provider.as_str(),
        "provider_session_id": summary.provider_session_id,
    })))
}

async fn api_list_sessions(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let list = state.sessions.list_sessions();
    Ok(Json(json!({ "sessions": list })))
}

#[derive(Deserialize)]
struct CreateSessionReq {
    project_id: String,
    model: Option<String>,
    mode: Option<String>,
    #[serde(default)]
    provider: Option<String>,
    #[serde(default)]
    reasoning_effort: Option<String>,
}

async fn api_create_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(body): Json<CreateSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = resolve_project_with_config(&cfg_snap, &body.project_id)
        .map_err(|e| {
            let code = if e.contains("traversal") || e.contains("outside") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    let requested_provider = match body.provider.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        Some(raw) => Some(ProviderId::from_str_loose(raw).ok_or_else(|| {
            (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": format!("Unknown provider '{}'", raw) })),
            )
        })?),
        None => None,
    };

    let summary = state
        .sessions
        .create_session_with_provider(
            proj,
            requested_provider,
            body.model,
            body.mode,
            body.reasoning_effort,
        )
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e }))))?;

    Ok(Json(json!({
        "session_id": summary.id,
        "project_id": summary.project_id,
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
        "provider": summary.provider.as_str(),
        "reasoning_effort": summary.reasoning_effort,
    })))
}

#[derive(Deserialize)]
struct PatchSessionReq {
    model: Option<String>,
    mode: Option<String>,
    #[serde(default)]
    reasoning_effort: Option<String>,
}

async fn api_patch_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<PatchSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let summary = state
        .sessions
        .update_session_config_with_effort(&id, body.model, body.mode, body.reasoning_effort)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(serde_json::to_value(summary).unwrap_or_else(|_| json!({}))))
}

async fn api_session_history(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let events = state.sessions.get_session_history(&id).ok_or_else(|| {
        (
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Session not found" })),
        )
    })?;
    Ok(Json(json!({ "events": events })))
}

#[derive(Deserialize)]
struct ApprovalDecisionReq {
    decision: String,
}

async fn api_resolve_approval(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath((session_id, request_id)): AxumPath<(String, String)>,
    Json(req): Json<ApprovalDecisionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    match state
        .sessions
        .resolve_approval(&session_id, &request_id, req.decision.trim())
    {
        Ok(()) => Ok(Json(json!({
            "resolved": true,
            "session_id": session_id,
            "request_id": request_id,
            "decision": req.decision.trim(),
        }))),
        Err(e) => Err((StatusCode::CONFLICT, Json(json!({ "error": e })))),
    }
}

async fn api_delete_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let closed = state.sessions.close_session(&id).await;
    Ok(Json(json!({ "closed": closed })))
}

#[derive(Deserialize)]
struct HandoffSessionReq {
    target_provider: String,
    #[serde(default)]
    model: Option<String>,
    #[serde(default)]
    mode: Option<String>,
}

async fn api_handoff_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<HandoffSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let Some(target) = ProviderId::from_str_loose(&body.target_provider) else {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": format!("Unknown target_provider '{}'", body.target_provider) })),
        ));
    };
    let (summary, handoff_prompt) = state
        .sessions
        .create_handoff_session(&id, target, body.model, body.mode)
        .await
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::INTERNAL_SERVER_ERROR
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(json!({
        "session_id": summary.id,
        "source_session_id": id,
        "project_id": summary.project_id,
        "project_name": summary.project_name,
        "provider": summary.provider.as_str(),
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
        "handoff_context_bytes": handoff_prompt.len(),
    })))
}
