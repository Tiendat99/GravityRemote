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
use gravity_remote_core::win::run_hidden_cmd;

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
        let (exe, port) = {
            let g = self.config.read().unwrap();
            (g.agy_executable.clone(), g.port)
        };
        let cache = Arc::clone(&self.health_cache);
        let flag = Arc::clone(&self.health_refreshing);
        tokio::spawn(async move {
            let (ver, macs) = tokio::task::spawn_blocking(move || {
                let ver = agy::agy_version(&exe).unwrap_or_else(|_| "unknown".to_string());
                let macs = network::inspect_network(port)
                    .map(|ns| ns.mac_addresses)
                    .unwrap_or_default();
                (ver, macs)
            })
            .await
            .unwrap_or_else(|_| ("unknown".to_string(), Vec::new()));

            if let Ok(mut guard) = cache.write() {
                guard.agy_version = ver;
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
    if force_refresh {
        let (exe, port) = {
            let g = state.config.read().unwrap();
            (g.agy_executable.clone(), g.port)
        };
        let (ver, macs) = tokio::task::spawn_blocking(move || {
            let ver = agy::agy_version(&exe).unwrap_or_else(|_| "unknown".to_string());
            let macs = network::inspect_network(port)
                .map(|ns| ns.mac_addresses)
                .unwrap_or_default();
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
            !guard.initialized || guard.refreshed_at.elapsed() >= Duration::from_secs(300)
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
            "git_actions"
        ],
    }))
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
) -> Value {
    let (branch, dirty) = if p.is_git {
        git_service::get_git_status_summary(Path::new(&p.path))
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
                serialize_project_json(p, active_cnt, conv_cnt)
            })
            .collect::<Vec<Value>>()
    })
    .await
    .unwrap_or_default();

    Ok(Json(json!({ "projects": list })))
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
        serialize_project_json(updated, 0, 0)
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
    let proj_json = tokio::task::spawn_blocking(move || serialize_project_json(updated, active_cnt, conv_cnt))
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
    let list = state.sessions.list_conversations(q.refresh == Some(1)).await;
    Ok(Json(json!({ "conversations": list })))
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

    let mut recv_task = tokio::spawn(async move {
        while let Some(Ok(msg)) = receiver.next().await {
            if matches!(msg, Message::Close(_)) {
                break;
            }
        }
    });

    tokio::select! {
        _ = &mut send_task => recv_task.abort(),
        _ = &mut recv_task => send_task.abort(),
    }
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
