use std::fs;
use std::net::SocketAddr;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant, SystemTime};

use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{Html, IntoResponse, Response};
use axum::routing::{delete, get, patch, post};
use axum::{Json, Router};
use futures_util::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::agy;
use gravity_remote_core::config::{
    add_or_update_managed_project, config_file_path, discover_antigravity_capabilities,
    discover_projects_with_config, edit_managed_project, list_project_tree,
    remove_managed_project, resolve_project_with_config, resolve_safe_project_file_with_config,
    save_config, BridgeConfig, ProjectInfo,
};
use gravity_remote_core::network;
use gravity_remote_core::win::{run_hidden_cmd, ProcessJobObject, HIDDEN_BG_CREATION_FLAGS};

use crate::auth::{AuthManager, PairError};
use crate::git_service;
use crate::session_manager::{PromptImageAttachment, SessionManager};

const WEB_INDEX_HTML: &str = include_str!("../../../assets/web_ui/index.html");
const WEB_STYLE_CSS: &str = include_str!("../../../assets/web_ui/style.css");
const WEB_APP_JS: &str = include_str!("../../../assets/web_ui/app.js");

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
        let state = Self {
            config: cfg,
            persist_state,
            auth,
            sessions,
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
        .route("/api/gaming-mode", get(api_get_gaming_mode).post(api_set_gaming_mode))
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
                || (!gaming_mode && guard.refreshed_at.elapsed() >= Duration::from_secs(300))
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

    Json(json!({
        "status": "ok",
        "protocol_version": 2,
        "agent_version": gravity_remote_core::APP_VERSION,
        "agy_version": agy_ver,
        "host_name": host_name,
        "port": state.config.read().unwrap().port,
        "active_sessions": active_sessions,
        "gaming_mode": gaming_mode,
        "gaming_mode_manual": state.sessions.gaming_mode_manual(),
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
            "rest_approval"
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

fn serialize_project_json(
    p: ProjectInfo,
    active_session_count: usize,
    conversation_count: usize,
    allow_git_spawn: bool,
) -> Value {
    let (branch, dirty) = if p.is_git {
        git_service::get_git_status_cached(Path::new(&p.path), allow_git_spawn)
    } else {
        (None, false)
    };
    json!({
        "id": p.id,
        "name": p.name,
        "path": p.path,
        "git_branch": branch,
        "dirty": dirty,
        "source": p.source,
        "is_managed": p.is_managed,
        "pinned": p.pinned,
        "default_model": p.default_model,
        "default_mode": p.default_mode,
        "active_session_count": active_session_count,
        "conversation_count": conversation_count,
    })
}

async fn api_projects(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let sessions = state.sessions.list_sessions();
    let conv_counts = state.sessions.cached_conversation_counts();

    let gaming_mode = state.sessions.is_gaming_mode();

    let list = tokio::task::spawn_blocking(move || {
        let projects = discover_projects_with_config(&cfg_snap);
        projects
            .into_iter()
            .map(|p| {
                let active_cnt = sessions
                    .iter()
                    .filter(|s| s.project_id == p.id && s.status != "closed")
                    .count();
                let conv_cnt = conv_counts.get(&p.id).copied().unwrap_or(active_cnt);
                // Avoid spawning 2xN git.exe processes when listing projects; branch comes from .git/HEAD!
                serialize_project_json(p, active_cnt, conv_cnt, false)
            })
            .collect::<Vec<Value>>()
    })
    .await
    .unwrap_or_default();

    Ok(Json(json!({ "projects": list, "gaming_mode": gaming_mode })))
}

#[derive(Deserialize)]
struct CreateProjectReq {
    path: String,
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    source: Option<String>,
    #[serde(default)]
    default_model: Option<String>,
    #[serde(default)]
    default_mode: Option<String>,
    #[serde(default)]
    pinned: Option<bool>,
    #[serde(default)]
    create_if_missing: bool,
    #[serde(default)]
    init_git: bool,
}

async fn api_create_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(body): Json<CreateProjectReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let persist = state.persist_state;
    let source = body
        .source
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("custom")
        .to_string();

    state.sync_config_from_disk_if_changed();
    let proj = {
        let mut cfg = state.config.write().unwrap();
        let added = add_or_update_managed_project(
            &mut cfg,
            &body.path,
            body.name.as_deref(),
            &source,
            body.default_model,
            body.default_mode,
            body.pinned,
            body.create_if_missing,
        )
        .map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        added
    };
    state.mark_config_saved();

    if body.init_git && !proj.is_git {
        let p_path = proj.path.clone();
        let _ = tokio::task::spawn_blocking(move || {
            run_hidden_cmd("git.exe", &["init"], Some(Path::new(&p_path)), Duration::from_secs(10))
        })
        .await;
    }

    state.sessions.notify_projects_updated();
    let proj_json = tokio::task::spawn_blocking(move || {
        let mut updated = proj;
        updated.is_git = Path::new(&updated.path).join(".git").exists();
        serialize_project_json(updated, 0, 0, false)
    })
    .await
    .unwrap_or_else(|_| json!({}));

    Ok(Json(json!({ "project": proj_json })))
}

#[derive(Deserialize, Default)]
struct PatchProjectReq {
    name: Option<String>,
    path: Option<String>,
    default_model: Option<String>,
    default_mode: Option<String>,
    pinned: Option<bool>,
}

async fn api_patch_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<PatchProjectReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let persist = state.persist_state;
    let model_opt = body.default_model.map(|s| {
        let t = s.trim().to_string();
        if t.is_empty() { None } else { Some(t) }
    });
    let mode_opt = body.default_mode.map(|s| {
        let t = s.trim().to_string();
        if t.is_empty() { None } else { Some(t) }
    });

    state.sync_config_from_disk_if_changed();
    let updated = {
        let mut cfg = state.config.write().unwrap();
        let res = edit_managed_project(
            &mut cfg,
            &id,
            body.name.as_deref(),
            body.path.as_deref(),
            model_opt,
            mode_opt,
            body.pinned,
        )
        .map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else if e.contains("Unknown project") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        res
    };
    state.mark_config_saved();

    state.sessions.notify_projects_updated();
    let active_cnt = state
        .sessions
        .list_sessions()
        .iter()
        .filter(|s| s.project_id == updated.id && s.status != "closed")
        .count();
    let conv_cnt = state
        .sessions
        .cached_conversation_counts()
        .get(&updated.id)
        .copied()
        .unwrap_or(active_cnt);
    let proj_json = tokio::task::spawn_blocking(move || serialize_project_json(updated, active_cnt, conv_cnt, false))
        .await
        .unwrap_or_else(|_| json!({}));

    Ok(Json(json!({ "project": proj_json })))
}

async fn api_delete_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let persist = state.persist_state;

    state.sync_config_from_disk_if_changed();
    let removed_id = {
        let mut cfg = state.config.write().unwrap();
        let res = remove_managed_project(&mut cfg, &id).map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::NOT_FOUND
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        res
    };
    state.mark_config_saved();

    state.sessions.notify_projects_updated();
    Ok(Json(json!({ "removed": true, "id": removed_id })))
}

async fn api_desktop_projects(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let list = state.sessions.discover_desktop_projects().await;
    Ok(Json(json!({ "desktop_projects": list })))
}

#[derive(Deserialize, Default)]
struct DiffQuery {
    file: Option<String>,
    max_bytes: Option<usize>,
}

async fn api_project_diff(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<DiffQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let max_bytes = q.max_bytes.unwrap_or(250_000).clamp(4096, 1_000_000);
    let file_filter = q.file;

    let diff = tokio::task::spawn_blocking(move || {
        git_service::get_project_diff_scoped(Path::new(&proj.path), file_filter.as_deref(), max_bytes)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    Ok(Json(serde_json::to_value(diff).unwrap_or_else(|_| json!({}))))
}

async fn api_project_tree(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let files = tokio::task::spawn_blocking(move || list_project_tree(Path::new(&proj.path), 1500))
        .await
        .unwrap_or_default();
    Ok(Json(json!({ "files": files })))
}

#[derive(Deserialize)]
struct FileReadQuery {
    path: String,
}

async fn api_project_file(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<FileReadQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let (_proj, file_path) = resolve_safe_project_file_with_config(&cfg_snap, &id, &q.path)
        .map_err(|e| {
            let code = if e.contains("forbidden") || e.contains("escapes") || e.contains("outside") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::NOT_FOUND
            };
            (code, Json(json!({ "error": e })))
        })?;

    let rel = q.path.clone();
    let payload = tokio::task::spawn_blocking(move || -> Result<Value, String> {
        let bytes = fs::read(&file_path).map_err(|e| format!("Failed reading file: {}", e))?;
        let is_binary = bytes.iter().take(1024).any(|&b| b == 0);
        if is_binary {
            return Ok(json!({
                "path": rel,
                "is_binary": true,
                "truncated": false,
                "size_bytes": bytes.len(),
                "content": "[Binary file preview not supported]",
            }));
        }
        let max_len = 250_000usize;
        let truncated = bytes.len() > max_len;
        let slice = if truncated { &bytes[..max_len] } else { &bytes[..] };
        let content = String::from_utf8_lossy(slice).to_string();
        Ok(json!({
            "path": rel,
            "is_binary": false,
            "truncated": truncated,
            "size_bytes": bytes.len(),
            "content": content,
        }))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e }))))?;

    Ok(Json(payload))
}

async fn api_project_capabilities(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let proj_path = proj.path.clone();
    let (skills, mcps, has_agents_md, quick_commands) = tokio::task::spawn_blocking(move || {
        let p = Path::new(&proj_path);
        let (skills, mcps, has_agents) = discover_antigravity_capabilities(Some(p));
        let mut quick = vec![json!({"label": "Git Status", "prompt": "/status"})];
        if p.join("Cargo.toml").is_file() || p.join("pcSetup").join("Cargo.toml").is_file() {
            quick.push(json!({"label": "Cargo Test", "prompt": "Hãy chạy cargo test cho dự án Rust và báo cáo kết quả."}));
        }
        if p.join("build.gradle.kts").is_file() || p.join("mobileSetup").join("build.gradle.kts").is_file() {
            quick.push(json!({"label": "Gradle Test", "prompt": "Hãy chạy ./gradlew testDebugUnitTest và báo cáo kết quả."}));
        }
        if p.join("package.json").is_file() {
            quick.push(json!({"label": "NPM Test", "prompt": "Hãy chạy npm test và kiểm tra build."}));
        }
        if p.join("pyproject.toml").is_file() || p.join("pytest.ini").is_file() {
            quick.push(json!({"label": "Pytest", "prompt": "Hãy chạy pytest và báo cáo kết quả."}));
        }
        (skills, mcps, has_agents, quick)
    })
    .await
    .unwrap_or_default();

    let acp_commands = state.sessions.cached_slash_commands();
    Ok(Json(json!({
        "skills": skills,
        "mcp_servers": mcps,
        "has_agents_md": has_agents_md,
        "acp_commands": acp_commands,
        "quick_commands": quick_commands,
    })))
}

#[derive(Deserialize, Default)]
struct GitStageReq {
    #[serde(default)]
    paths: Vec<String>,
}

async fn api_git_stage(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<GitStageReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_stage(Path::new(&proj.path), &body.paths))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

#[derive(Deserialize)]
struct GitCommitReq {
    message: String,
}

async fn api_git_commit(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<GitCommitReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_commit(Path::new(&proj.path), &body.message))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

async fn api_git_pull(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_pull(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

async fn api_git_push(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_push(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

async fn api_models(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let models = state.sessions.get_models().await;
    Ok(Json(json!({
        "models": models,
        "default_model": state.config.read().unwrap().default_model,
    })))
}

async fn api_usage(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    match state.sessions.get_usage().await {
        Ok(usage) => Ok(Json(serde_json::to_value(usage).unwrap_or_else(|_| json!({})))),
        Err(e) => Ok(Json(json!({
            "cached_at": chrono::Utc::now().to_rfc3339(),
            "parsed": null,
            "raw_text": e,
        }))),
    }
}

#[derive(Deserialize, Default)]
struct ConversationsQuery {
    refresh: Option<u8>,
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
    let list = state.sessions.list_conversations(q.refresh == Some(1)).await;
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

    let summary = state
        .sessions
        .create_session(proj, body.model, body.mode)
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e }))))?;

    Ok(Json(json!({
        "session_id": summary.id,
        "project_id": summary.project_id,
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
    })))
}

#[derive(Deserialize)]
struct PatchSessionReq {
    model: Option<String>,
    mode: Option<String>,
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
        .update_session_config(&id, body.model, body.mode)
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
struct WsQuery {
    token: Option<String>,
    last_event_id: Option<u64>,
}

async fn ws_session(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<WsQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    let tok = q.token.unwrap_or_default();
    if !tok.is_empty() {
        if !state.auth.verify_token_with_ip(&tok, Some(&ip)) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Unauthorized WebSocket token" })),
            )
                .into_response();
        }
        let last_eid = q.last_event_id.unwrap_or(0);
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

    // First-frame auth flow: upgrade, await {"type":"auth","token":"...","last_event_id":0}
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
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip)) {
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
                                    let _ = state_in
                                        .sessions
                                        .send_prompt_rich(&sid_in, text, images, client_msg_id)
                                        .await;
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
                                let _ = state_in
                                    .sessions
                                    .resolve_approval(&sid_in, req_id, decision);
                            }
                            "cancel" => {
                                let _ = state_in.sessions.cancel_session(&sid_in).await;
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

async fn ws_events(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Query(q): Query<WsQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    let tok = q.token.unwrap_or_default();
    if !tok.is_empty() {
        if !state.auth.verify_token_with_ip(&tok, Some(&ip)) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Unauthorized WebSocket token" })),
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
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip)) {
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
            },
            "projects_changed": false,
            "conversations_changed": false,
            "sessions_changed": false,
            "config_changed": false,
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
                                let now = state_for_recv.sessions.sync_clock_snapshot();
                                let _ = direct_tx
                                    .send(json!({
                                        "type": "sync_delta",
                                        "versions": {
                                            "projects_v": now.projects_v,
                                            "conversations_v": now.conversations_v,
                                            "sessions_v": now.sessions_v,
                                            "config_v": now.config_v,
                                        },
                                        "projects_changed": cp < now.projects_v,
                                        "conversations_changed": cc < now.conversations_v,
                                        "sessions_changed": cs < now.sessions_v,
                                        "config_changed": cfgv < now.config_v,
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

#[derive(Deserialize, Default)]
struct MediaQuery {
    path: Option<String>,
    token: Option<String>,
}

fn verify_header_or_query_token(
    headers: &HeaderMap,
    query_token: Option<&str>,
    ip: &str,
    state: &AppState,
) -> Result<(), (StatusCode, Json<Value>)> {
    let bearer = extract_bearer_token(headers);
    if !bearer.is_empty() && state.auth.verify_token_with_ip(bearer, Some(ip)) {
        return Ok(());
    }
    if let Some(tok) = query_token.map(str::trim).filter(|s| !s.is_empty()) {
        if state.auth.verify_token_with_ip(tok, Some(ip)) {
            return Ok(());
        }
    }
    Err((
        StatusCode::UNAUTHORIZED,
        Json(json!({ "error": "Unauthorized token" })),
    ))
}

fn image_mime_for_path(path: &Path) -> Option<&'static str> {
    let ext = path.extension()?.to_str()?.to_ascii_lowercase();
    match ext.as_str() {
        "png" => Some("image/png"),
        "jpg" | "jpeg" => Some("image/jpeg"),
        "webp" => Some("image/webp"),
        "gif" => Some("image/gif"),
        _ => None,
    }
}

fn build_image_file_response(path: &Path) -> Response {
    let Some(mime) = image_mime_for_path(path) else {
        return (
            StatusCode::UNSUPPORTED_MEDIA_TYPE,
            Json(json!({ "error": "Unsupported media type" })),
        )
            .into_response();
    };
    let Ok(meta) = fs::metadata(path) else {
        return (StatusCode::NOT_FOUND, Json(json!({ "error": "Media not found" }))).into_response();
    };
    if !meta.is_file() || meta.len() > 10 * 1024 * 1024 {
        return (
            StatusCode::PAYLOAD_TOO_LARGE,
            Json(json!({ "error": "Media exceeds 10MB limit" })),
        )
            .into_response();
    }
    match fs::read(path) {
        Ok(bytes) => (
            [(header::CONTENT_TYPE, mime), (header::CACHE_CONTROL, "private, max-age=3600")],
            bytes,
        )
            .into_response(),
        Err(_) => (StatusCode::NOT_FOUND, Json(json!({ "error": "Failed reading media" })))
            .into_response(),
    }
}

async fn api_serve_session_media(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath((session_id, media_id)): AxumPath<(String, String)>,
    Query(q): Query<MediaQuery>,
) -> Response {
    let ip = addr.ip().to_string();
    if let Err(err) = verify_header_or_query_token(&headers, q.token.as_deref(), &ip, &state) {
        return err.into_response();
    }
    if media_id.contains("..")
        || media_id.contains('/')
        || media_id.contains('\\')
        || media_id.contains('\0')
    {
        return (StatusCode::FORBIDDEN, Json(json!({ "error": "Invalid media_id" }))).into_response();
    }
    let dir = gravity_remote_core::config::attachments_dir(&session_id);
    let target = dir.join(&media_id);
    build_image_file_response(&target)
}

async fn api_serve_local_media(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<MediaQuery>,
) -> Response {
    let ip = addr.ip().to_string();
    if let Err(err) = verify_header_or_query_token(&headers, q.token.as_deref(), &ip, &state) {
        return err.into_response();
    }
    let raw = q.path.unwrap_or_default();
    let norm = gravity_remote_core::acp::normalize_acp_cwd(&raw);
    if norm.is_empty() || norm.contains("..") || norm.contains('\0') {
        return (StatusCode::FORBIDDEN, Json(json!({ "error": "Invalid media path" }))).into_response();
    }
    let candidate = Path::new(&norm);
    let Ok(canon) = fs::canonicalize(candidate).map(|p| gravity_remote_core::win::clean_windows_path(&p)) else {
        return (StatusCode::NOT_FOUND, Json(json!({ "error": "Media file not found" }))).into_response();
    };

    let cfg = state.config_snapshot();
    let mut allowed_bases: Vec<std::path::PathBuf> = cfg
        .allowed_roots
        .iter()
        .map(std::path::PathBuf::from)
        .collect();
    for mp in &cfg.managed_projects {
        allowed_bases.push(std::path::PathBuf::from(&mp.path));
    }
    allowed_bases.push(gravity_remote_core::config::app_data_dir().join("attachments"));
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        let gemini = std::path::PathBuf::from(home).join(".gemini");
        allowed_bases.push(gemini.join("antigravity").join("brain"));
        allowed_bases.push(gemini.join("antigravity-cli").join("brain"));
    }

    let is_allowed = allowed_bases.iter().any(|base| {
        fs::canonicalize(base)
            .map(|b| gravity_remote_core::win::clean_windows_path(&b))
            .map(|b| canon.starts_with(&b))
            .unwrap_or(false)
    });
    if !is_allowed {
        return (
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Media path is outside allowed roots" })),
        )
            .into_response();
    }
    build_image_file_response(&canon)
}

async fn api_git_branches(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let info = tokio::task::spawn_blocking(move || git_service::git_list_branches(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(info).unwrap_or_else(|_| json!({}))))
}

#[derive(Deserialize)]
struct GitCheckoutReq {
    branch: String,
}

async fn api_git_checkout(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<GitCheckoutReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let branch = req.branch.clone();
    let out = tokio::task::spawn_blocking(move || {
        git_service::git_checkout_branch(Path::new(&proj.path), &branch)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    state.sessions.broadcast_pc_event(json!({
        "type": "project_git_updated",
        "project_id": id,
        "branch": req.branch,
    }));
    Ok(Json(json!({ "output": out, "branch": req.branch })))
}

async fn api_git_suggest_commit(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let suggestion = tokio::task::spawn_blocking(move || {
        git_service::suggest_commit_message(Path::new(&proj.path))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;
    Ok(Json(json!({ "message": suggestion })))
}

fn discover_project_tasks(project_dir: &Path) -> Vec<Value> {
    let mut tasks = Vec::new();
    if project_dir.join("Cargo.toml").is_file() || project_dir.join("pcSetup").join("Cargo.toml").is_file() {
        tasks.push(json!({ "id": "cargo_check", "label": "Cargo Check", "command": "cargo check" }));
        tasks.push(json!({ "id": "cargo_test", "label": "Cargo Test", "command": "cargo test" }));
    }
    if project_dir.join("gradlew.bat").is_file() || project_dir.join("mobileSetup").join("gradlew.bat").is_file() {
        tasks.push(json!({ "id": "gradle_test", "label": "Android Unit Tests", "command": "gradlew testDebugUnitTest" }));
    }
    if project_dir.join("package.json").is_file() {
        tasks.push(json!({ "id": "npm_test", "label": "NPM Test", "command": "npm test" }));
    }
    if project_dir.join("pyproject.toml").is_file() || project_dir.join("pytest.ini").is_file() {
        tasks.push(json!({ "id": "pytest", "label": "Pytest", "command": "pytest" }));
    }
    if project_dir.join(".git").exists() {
        tasks.push(json!({ "id": "git_status", "label": "Git Status", "command": "git status -sb" }));
        tasks.push(json!({ "id": "git_log", "label": "Recent Commits", "command": "git log -n 10 --oneline" }));
    }
    tasks
}

async fn api_project_tasks(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let tasks = discover_project_tasks(Path::new(&proj.path));
    Ok(Json(json!({ "tasks": tasks })))
}

#[derive(Deserialize)]
struct RunTaskReq {
    task_id: String,
}

fn resolve_project_task_command(
    base_dir: &Path,
    task_id: &str,
) -> Result<(&'static str, Vec<&'static str>, std::path::PathBuf), String> {
    match task_id.trim() {
        "cargo_check" => {
            let wd = if base_dir.join("Cargo.toml").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("pcSetup")
            };
            Ok(("cargo", vec!["check"], wd))
        }
        "cargo_test" => {
            let wd = if base_dir.join("Cargo.toml").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("pcSetup")
            };
            Ok(("cargo", vec!["test"], wd))
        }
        "gradle_test" => {
            let wd = if base_dir.join("gradlew.bat").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("mobileSetup")
            };
            Ok(("cmd.exe", vec!["/C", "gradlew.bat", "testDebugUnitTest"], wd))
        }
        "npm_test" => Ok(("npm.cmd", vec!["test"], base_dir.to_path_buf())),
        "pytest" => Ok(("pytest", vec![], base_dir.to_path_buf())),
        "git_status" => Ok(("git.exe", vec!["status", "-sb"], base_dir.to_path_buf())),
        "git_log" => Ok(("git.exe", vec!["log", "-n", "10", "--oneline"], base_dir.to_path_buf())),
        other => Err(format!("Unsupported task_id '{}'", other)),
    }
}

async fn api_run_project_task(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<RunTaskReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let task_id = req.task_id.trim().to_string();
    let base_dir = std::path::PathBuf::from(&proj.path);

    let result = tokio::task::spawn_blocking(move || -> Result<Value, String> {
        let start = Instant::now();
        let (prog, args, workdir) = resolve_project_task_command(&base_dir, &task_id)?;

        let res = run_hidden_cmd(prog, &args, Some(&workdir), Duration::from_secs(90))?;
        let combined = if res.stderr.trim().is_empty() {
            res.stdout
        } else if res.stdout.trim().is_empty() {
            res.stderr
        } else {
            format!("{}\n{}", res.stdout.trim_end(), res.stderr.trim_end())
        };
        let clipped: String = combined.chars().take(16_000).collect();
        Ok(json!({
            "task_id": task_id,
            "exit_code": res.code,
            "success": !res.timed_out && res.code == 0,
            "timed_out": res.timed_out,
            "duration_ms": start.elapsed().as_millis(),
            "output": clipped,
        }))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;

    Ok(Json(result))
}

#[derive(Deserialize)]
struct TaskStreamQuery {
    token: Option<String>,
    task_id: Option<String>,
}

async fn ws_project_task_stream(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(project_id): AxumPath<String>,
    Query(q): Query<TaskStreamQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    let tok = q.token.unwrap_or_default();
    let already_authed = if !tok.is_empty() {
        if !state.auth.verify_token_with_ip(&tok, Some(&ip)) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Unauthorized WebSocket token" })),
            )
                .into_response();
        }
        true
    } else {
        false
    };

    let initial_task = q.task_id;
    ws.on_upgrade(move |socket| {
        handle_project_task_stream_socket(socket, state, project_id, ip, already_authed, initial_task)
    })
}

async fn handle_project_task_stream_socket(
    mut socket: WebSocket,
    state: AppState,
    project_id: String,
    client_ip: String,
    already_authed: bool,
    initial_task_id: Option<String>,
) {
    use tokio::io::AsyncReadExt;

    if !already_authed {
        let auth_result = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
        let Some((token, _)) = parse_ws_auth_frame(auth_result) else {
            let _ = socket.close().await;
            return;
        };
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip)) {
            let _ = socket.close().await;
            return;
        }
    }

    let cfg = state.config_snapshot();
    let proj = match resolve_project_with_config(&cfg, &project_id) {
        Ok(p) => p,
        Err(err) => {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": err }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let task_id = if let Some(tid) = initial_task_id.filter(|s| !s.trim().is_empty()) {
        tid.trim().to_string()
    } else {
        match tokio::time::timeout(Duration::from_secs(10), socket.next()).await {
            Ok(Some(Ok(Message::Text(txt)))) => serde_json::from_str::<Value>(&txt)
                .ok()
                .filter(|v| v.get("type").and_then(|t| t.as_str()) == Some("start"))
                .and_then(|v| v.get("task_id").and_then(|t| t.as_str()).map(|s| s.trim().to_string()))
                .unwrap_or_default(),
            _ => String::new(),
        }
    };

    if task_id.is_empty() {
        let _ = socket
            .send(Message::Text(
                json!({ "type": "error", "message": "Missing task_id" }).to_string().into(),
            ))
            .await;
        let _ = socket.close().await;
        return;
    }

    let base_dir = std::path::PathBuf::from(&proj.path);
    let (prog, args, workdir) = match resolve_project_task_command(&base_dir, &task_id) {
        Ok(resolved) => resolved,
        Err(err) => {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": err }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let lower = prog.to_ascii_lowercase();
    let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
        let mut c = tokio::process::Command::new("cmd.exe");
        c.arg("/C").arg(prog).args(&args);
        c
    } else {
        let mut c = tokio::process::Command::new(prog);
        c.args(&args);
        c
    };
    cmd.current_dir(&workdir)
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .env("CLICOLOR_FORCE", "1")
        .env("FORCE_COLOR", "1")
        .env("CARGO_TERM_COLOR", "always");
    #[cfg(windows)]
    {
        cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
    }

    let mut child = match cmd.spawn() {
        Ok(c) => c,
        Err(e) => {
            let _ = socket
                .send(Message::Text(
                    json!({ "type": "error", "message": format!("Failed spawning '{}': {}", prog, e) })
                        .to_string()
                        .into(),
                ))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let job = ProcessJobObject::new();
    if let (Some(ref j), Some(pid)) = (&job, child.id()) {
        let _ = j.assign_pid(pid);
    }

    let start_ts = Instant::now();
    let cmd_preview = if args.is_empty() {
        prog.to_string()
    } else {
        format!("{} {}", prog, args.join(" "))
    };
    let _ = socket
        .send(Message::Text(
            json!({
                "type": "started",
                "task_id": task_id,
                "command": cmd_preview,
            })
            .to_string()
            .into(),
        ))
        .await;

    let (tx, mut rx) = tokio::sync::mpsc::channel::<Value>(128);
    if let Some(mut stdout) = child.stdout.take() {
        let tx_out = tx.clone();
        tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            while let Ok(n) = stdout.read(&mut buf).await {
                if n == 0 {
                    break;
                }
                let text = String::from_utf8_lossy(&buf[..n]).to_string();
                if tx_out
                    .send(json!({ "type": "chunk", "stream": "stdout", "data": text }))
                    .await
                    .is_err()
                {
                    break;
                }
            }
        });
    }
    if let Some(mut stderr) = child.stderr.take() {
        let tx_err = tx.clone();
        tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            while let Ok(n) = stderr.read(&mut buf).await {
                if n == 0 {
                    break;
                }
                let text = String::from_utf8_lossy(&buf[..n]).to_string();
                if tx_err
                    .send(json!({ "type": "chunk", "stream": "stderr", "data": text }))
                    .await
                    .is_err()
                {
                    break;
                }
            }
        });
    }
    drop(tx);

    let (mut sender, mut receiver) = socket.split();
    let cancelled = Arc::new(AtomicBool::new(false));
    let mut exit_code: i32 = -1;
    let mut child_done = false;
    let mut rx_closed = false;

    loop {
        if child_done && rx_closed {
            break;
        }
        tokio::select! {
            chunk_opt = rx.recv(), if !rx_closed => {
                match chunk_opt {
                    Some(ev) => {
                        if sender.send(Message::Text(ev.to_string().into())).await.is_err() {
                            cancelled.store(true, Ordering::SeqCst);
                            if let Some(ref j) = job { j.terminate_all(); }
                            let _ = child.kill().await;
                            break;
                        }
                    }
                    None => {
                        rx_closed = true;
                    }
                }
            }
            wait_res = child.wait(), if !child_done => {
                child_done = true;
                exit_code = wait_res.ok().and_then(|s| s.code()).unwrap_or(-1);
            }
            ws_msg = receiver.next() => {
                match ws_msg {
                    Some(Ok(Message::Text(txt))) => {
                        if let Ok(val) = serde_json::from_str::<Value>(&txt) {
                            let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
                            if kind == "stop" || kind == "cancel" {
                                cancelled.store(true, Ordering::SeqCst);
                                if let Some(ref j) = job { j.terminate_all(); }
                                let _ = child.kill().await;
                            } else if kind == "ping" {
                                let _ = sender.send(Message::Text(json!({ "type": "pong" }).to_string().into())).await;
                            }
                        }
                    }
                    Some(Ok(Message::Close(_))) | None | Some(Err(_)) => {
                        cancelled.store(true, Ordering::SeqCst);
                        if let Some(ref j) = job { j.terminate_all(); }
                        let _ = child.kill().await;
                        break;
                    }
                    _ => {}
                }
            }
        }
    }

    let was_cancelled = cancelled.load(Ordering::SeqCst);
    let _ = sender
        .send(Message::Text(
            json!({
                "type": "done",
                "task_id": task_id,
                "exit_code": exit_code,
                "success": !was_cancelled && exit_code == 0,
                "cancelled": was_cancelled,
                "duration_ms": start_ts.elapsed().as_millis(),
            })
            .to_string()
            .into(),
        ))
        .await;
    let _ = sender.close().await;
}

fn parse_ws_auth_frame(
    res: Result<Option<Result<Message, axum::Error>>, tokio::time::error::Elapsed>,
) -> Option<(String, u64)> {
    let Ok(Some(Ok(Message::Text(txt)))) = res else {
        return None;
    };
    let val = serde_json::from_str::<Value>(&txt).ok()?;
    if val.get("type").and_then(|v| v.as_str()) != Some("auth") {
        return None;
    }
    let token = val.get("token").and_then(|v| v.as_str())?.trim().to_string();
    if token.is_empty() {
        return None;
    }
    let last_eid = val
        .get("last_event_id")
        .and_then(|v| v.as_u64())
        .unwrap_or(0);
    Some((token, last_eid))
}

fn map_project_lookup<T>(res: Result<T, String>) -> Result<T, (StatusCode, Json<Value>)> {
    res.map_err(|e| {
        let code = if e.contains("traversal") || e.contains("outside") {
            StatusCode::FORBIDDEN
        } else {
            StatusCode::NOT_FOUND
        };
        (code, Json(json!({ "error": e })))
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_resolve_project_task_command_whitelists_and_blocks_arbitrary() {
        let tmp = std::env::temp_dir().join("gr_task_resolve_test");
        let _ = fs::create_dir_all(&tmp);
        let (prog, args, wd) = resolve_project_task_command(&tmp, "git_status").unwrap();
        assert_eq!(prog, "git.exe");
        assert_eq!(args, vec!["status", "-sb"]);
        assert_eq!(wd, tmp);

        let err = resolve_project_task_command(&tmp, "rm -rf / && calc").unwrap_err();
        assert!(err.contains("Unsupported task_id"));
        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_parse_ws_auth_frame_valid_and_invalid() {
        let ok_msg = Message::Text(r#"{"type":"auth","token":"abc123","last_event_id":42}"#.into());
        let parsed = parse_ws_auth_frame(Ok(Some(Ok(ok_msg))));
        assert_eq!(parsed, Some(("abc123".to_string(), 42)));

        let bad_msg = Message::Text(r#"{"type":"other","token":"abc123"}"#.into());
        assert_eq!(parse_ws_auth_frame(Ok(Some(Ok(bad_msg)))), None);
    }
}
