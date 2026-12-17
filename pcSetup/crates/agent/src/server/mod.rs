use std::fs;
use std::net::SocketAddr;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant, SystemTime};

use axum::extract::{ConnectInfo, Extension, Path as AxumPath, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::middleware;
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

use crate::audit::AuditLogger;
use crate::auth::{AuthManager, PairError};
use crate::session_manager::SessionManager;

mod host_control;
mod media;
mod projects;
mod providers;
mod push;
pub mod security;
mod stage11;
mod tasks;
mod timeline;
mod transcribe;
mod worktree;
mod ws;

use host_control::{
    api_apply_host_update, api_focus_display_off, api_get_focus_mode, api_get_host_update,
    api_set_focus_mode, HostUpdateRuntimeState,
};
use media::{api_serve_local_media, api_serve_session_media};
use projects::{
    api_create_project, api_delete_project, api_desktop_projects, api_git_branches,
    api_git_checkout, api_git_commit, api_git_hunks, api_git_partial_commit, api_git_pull,
    api_git_push, api_git_push_recover, api_git_stage, api_git_suggest_commit,
    api_patch_project, api_project_capabilities, api_project_diff, api_project_file,
    api_project_review_start, api_project_tree, api_projects,
};
use providers::{api_list_providers, api_refresh_provider};
use push::{
    api_push_delete_subscription, api_push_list_subscriptions, api_push_register_subscription,
    api_push_test, api_push_vapid_public_key,
};
use security::{
    api_approve_project_mcp, api_auth_ws_ticket, api_pair_v2_confirm, api_pair_v2_hello,
    api_pair_v2_poll, api_pair_v2_reject, api_pair_v2_start, api_pair_v2_status,
    api_security_pause_remote, api_security_revoke_all, api_security_status, is_request_remote,
    security_middleware, PeerTransportContext,
};
use tasks::{
    api_close_terminal, api_open_project_terminal, api_project_tasks, api_project_terminals,
    api_run_project_task, api_smart_run_contract, api_smart_run_output, api_smart_run_restart,
    api_smart_run_runs, api_smart_run_stdin, api_smart_run_stop, api_smart_run_start,
    api_terminal_buffer, api_terminal_input, ws_project_task_stream, ws_smart_run_stream,
    ws_terminal_stream,
};
use ws::{ws_events, ws_session};

const WEB_INDEX_HTML: &str = include_str!("../../../../assets/web_ui/index.html");
const WEB_STYLE_CSS: &str = include_str!("../../../../assets/web_ui/style.css");
const WEB_APP_JS: &str = include_str!("../../../../assets/web_ui/app.js");
const WEB_MANIFEST_JSON: &str = include_str!("../../../../assets/web_ui/manifest.json");
const WEB_SW_JS: &str = include_str!("../../../../assets/web_ui/sw.js");
const WEB_ICON_192_SVG: &str = include_str!("../../../../assets/web_ui/icons/icon-192.svg");
const WEB_ICON_512_SVG: &str = include_str!("../../../../assets/web_ui/icons/icon-512.svg");
const WEB_ICON_MASKABLE_SVG: &str =
    include_str!("../../../../assets/web_ui/icons/icon-maskable.svg");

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
    pub audit: Arc<AuditLogger>,
    pub remote_paused: Arc<AtomicBool>,
    pub remote_tunnel: Arc<Mutex<Option<crate::remote_tunnel::RemoteTunnelHandle>>>,
    pub sessions: Arc<SessionManager>,
    pub providers: Arc<ProviderRegistry>,
    pub push: Arc<crate::push_service::PushService>,
    pub timeline: Arc<crate::timeline::TimelineStore>,
    pub smart_run: Arc<crate::smart_run::SmartRunManager>,
    pub terminals: Arc<crate::terminal::TerminalManager>,
    pub scheduler: Arc<crate::scheduler::SchedulerEngine>,
    pub orchestration: Arc<crate::orchestration::OrchestrationBus>,
    pub search: Arc<crate::search::SearchEngine>,
    pub provider_proxy: Arc<crate::provider_proxy::ProviderProxyService>,
    pub search_cancels: Arc<Mutex<std::collections::HashMap<String, Arc<AtomicBool>>>>,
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
        let (pin, ttl_hours, initial_remote_paused) = {
            let g = cfg.read().unwrap();
            (g.pairing_pin.clone(), g.token_ttl_hours, g.remote.remote_paused)
        };
        let auth = Arc::new(AuthManager::new(pin, ttl_hours, persist_state));
        let audit = Arc::new(AuditLogger::new(persist_state));
        let remote_paused = Arc::new(AtomicBool::new(initial_remote_paused));
        let remote_tunnel = Arc::new(Mutex::new(None));
        let sessions = Arc::new(SessionManager::new_with_persistence(
            Arc::clone(&cfg),
            persist_state,
        ));
        let providers = Arc::new(ProviderRegistry::new(Arc::clone(&cfg)));
        let push = Arc::new(crate::push_service::PushService::new(
            auth.pc_fingerprint_12(),
            persist_state,
            false,
        ));
        let timeline = Arc::new(if persist_state {
            crate::timeline::TimelineStore::new()
        } else {
            crate::timeline::TimelineStore::new_in_dir(
                std::env::temp_dir().join(format!("gr_test_timelines_{}", std::process::id())),
            )
        });
        let pc_tx = sessions.pc_events_sender();
        let smart_run = Arc::new(crate::smart_run::SmartRunManager::new(pc_tx.clone()));
        let terminals = Arc::new(crate::terminal::TerminalManager::new(pc_tx.clone()));
        let scheduler = Arc::new(crate::scheduler::SchedulerEngine::new(
            Arc::clone(&sessions),
            pc_tx.clone(),
            persist_state,
        ));
        let orchestration = Arc::new(crate::orchestration::OrchestrationBus::new(pc_tx));
        let search = Arc::new(crate::search::SearchEngine::new(persist_state));
        let provider_proxy = Arc::new(crate::provider_proxy::ProviderProxyService::new(
            persist_state,
        ));
        let state = Self {
            config: cfg,
            persist_state,
            auth,
            audit,
            remote_paused,
            remote_tunnel,
            sessions,
            providers,
            push,
            timeline,
            smart_run,
            terminals,
            scheduler,
            orchestration,
            search,
            provider_proxy,
            search_cancels: Arc::new(Mutex::new(std::collections::HashMap::new())),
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
            Arc::clone(&state.push).start_event_listener(Arc::clone(&state.sessions));
            if state.persist_state {
                Arc::clone(&state.scheduler).start_background_loop();
            }
        }
        state
    }

    pub fn attach_remote_tunnel(&self, handle: crate::remote_tunnel::RemoteTunnelHandle) {
        *self.remote_tunnel.lock().unwrap() = Some(handle);
    }

    pub fn revoke_remote_peer(&self, peer_node_id: &str) {
        if let Some(ref handle) = *self.remote_tunnel.lock().unwrap() {
            let _ = handle.revoke_peer(peer_node_id);
        }
    }

    pub fn close_all_remote_tunnels(&self, reason: &[u8]) {
        if let Some(ref handle) = *self.remote_tunnel.lock().unwrap() {
            let _ = handle.close_all_connections(reason);
        }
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
        .route("/manifest.json", get(serve_manifest))
        .route("/sw.js", get(serve_sw))
        .route("/icons/icon-192.svg", get(serve_icon_192))
        .route("/icons/icon-512.svg", get(serve_icon_512))
        .route("/icons/icon-maskable.svg", get(serve_icon_maskable))
        .route("/api/health", get(api_health))
        .route("/api/providers", get(api_list_providers))
        .route("/api/providers/{id}/refresh", post(api_refresh_provider))
        .route("/api/gaming-mode", get(api_get_gaming_mode).post(api_set_gaming_mode))
        .route("/api/focus-mode", get(api_get_focus_mode).post(api_set_focus_mode))
        .route("/api/focus-mode/display-off", post(api_focus_display_off))
        .route("/api/host/update", get(api_get_host_update))
        .route("/api/host/update/apply", post(api_apply_host_update))
        .route("/api/pair", post(api_pair))
        .route("/api/pair/v2/start", post(api_pair_v2_start))
        .route("/api/pair/v2/status", get(api_pair_v2_status))
        .route("/api/pair/v2/hello", post(api_pair_v2_hello))
        .route("/api/pair/v2/poll/{challenge_id}", get(api_pair_v2_poll))
        .route("/api/pair/v2/confirm", post(api_pair_v2_confirm))
        .route("/api/pair/v2/reject", post(api_pair_v2_reject))
        .route("/api/auth/refresh", post(api_auth_refresh))
        .route("/api/auth/ws-ticket", post(api_auth_ws_ticket))
        .route("/api/security/status", get(api_security_status))
        .route("/api/security/pause-remote", post(api_security_pause_remote))
        .route("/api/security/revoke-all", post(api_security_revoke_all))
        .route("/api/devices", get(api_list_devices))
        .route("/api/devices/{token_id}", delete(api_revoke_device))
        .route("/api/push/vapid-public-key", get(api_push_vapid_public_key))
        .route(
            "/api/push/subscriptions",
            get(api_push_list_subscriptions).post(api_push_register_subscription),
        )
        .route(
            "/api/push/subscriptions/{id}",
            delete(api_push_delete_subscription),
        )
        .route("/api/push/test", post(api_push_test))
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
        .route("/api/projects/{id}/mcp/approve", post(api_approve_project_mcp))
        .route("/api/projects/{id}/git/stage", post(api_git_stage))
        .route("/api/projects/{id}/git/commit", post(api_git_commit))
        .route("/api/projects/{id}/git/pull", post(api_git_pull))
        .route("/api/projects/{id}/git/push", post(api_git_push))
        .route("/api/projects/{id}/git/branches", get(api_git_branches))
        .route("/api/projects/{id}/git/checkout", post(api_git_checkout))
        .route("/api/projects/{id}/git/suggest-commit", post(api_git_suggest_commit))
        .route("/api/projects/{id}/git/hunks", get(api_git_hunks))
        .route("/api/projects/{id}/git/partial-commit", post(api_git_partial_commit))
        .route("/api/projects/{id}/git/push-recover", post(api_git_push_recover))
        .route("/api/projects/{id}/review/start", post(api_project_review_start))
        .route("/api/projects/{id}/timeline", get(timeline::api_project_timeline))
        .route("/api/projects/{id}/timeline/{entry_id}", get(timeline::api_project_timeline_entry))
        .route("/api/projects/{id}/gloss", get(timeline::api_project_gloss))
        .route("/api/sessions/{id}/rewind/preview", post(timeline::api_session_rewind_preview))
        .route("/api/sessions/{id}/rewind/execute", post(timeline::api_session_rewind_execute))
        .route("/api/projects/{id}/tasks", get(api_project_tasks))
        .route("/api/projects/{id}/tasks/run", post(api_run_project_task))
        .route("/ws/projects/{id}/tasks/stream", get(ws_project_task_stream))
        .route("/api/projects/{id}/smart-run/contract", get(api_smart_run_contract))
        .route("/api/projects/{id}/smart-run/start", post(api_smart_run_start))
        .route("/api/projects/{id}/smart-run/runs", get(api_smart_run_runs))
        .route("/api/smart-run/runs/{run_id}/stdin", post(api_smart_run_stdin))
        .route("/api/smart-run/runs/{run_id}/stop", post(api_smart_run_stop))
        .route("/api/smart-run/runs/{run_id}/restart", post(api_smart_run_restart))
        .route("/api/smart-run/runs/{run_id}/output", get(api_smart_run_output))
        .route("/ws/smart-run/runs/{run_id}", get(ws_smart_run_stream))
        .route(
            "/api/projects/{id}/terminals",
            get(api_project_terminals).post(api_open_project_terminal),
        )
        .route("/api/terminals/{tid}/buffer", get(api_terminal_buffer))
        .route("/api/terminals/{tid}/input", post(api_terminal_input))
        .route("/api/terminals/{tid}", delete(api_close_terminal))
        .route("/ws/terminals/{tid}", get(ws_terminal_stream))
        .route(
            "/api/schedules",
            get(stage11::api_list_schedules).post(stage11::api_create_schedule),
        )
        .route(
            "/api/schedules/{id}",
            patch(stage11::api_patch_schedule).delete(stage11::api_delete_schedule),
        )
        .route("/api/schedules/{id}/run-now", post(stage11::api_run_schedule_now))
        .route(
            "/api/schedules/holds/{provider}",
            delete(stage11::api_clear_engine_hold),
        )
        .route(
            "/api/sessions/{id}/message-peer",
            post(stage11::api_session_message_peer),
        )
        .route(
            "/api/sessions/{id}/children",
            post(stage11::api_session_start_child),
        )
        .route(
            "/api/sessions/{id}/orchestration",
            get(stage11::api_session_orchestration),
        )
        .route("/api/search", get(stage11::api_search_conversations))
        .route(
            "/api/provider-proxy",
            get(stage11::api_get_provider_proxy).post(stage11::api_configure_provider_proxy),
        )
        .route("/api/media", get(api_serve_local_media))
        .route("/api/models", get(api_models))
        .route("/api/usage", get(api_usage))
        .route("/api/stats/insights", get(api_stats_insights))
        .route("/api/conversations", get(api_list_conversations))
        .route("/api/conversations/{id}/open", post(api_open_conversation))
        .route("/api/sessions", get(api_list_sessions).post(api_create_session))
        .route(
            "/api/sessions/{id}",
            delete(api_delete_session).patch(api_patch_session),
        )
        .route("/api/sessions/{id}/history", get(api_session_history))
        .route("/api/sessions/{id}/handoff", post(api_handoff_session))
        .route("/api/sessions/{id}/burn-forecast", get(api_session_burn_forecast))
        .route("/api/sessions/{id}/triage-stop", post(api_session_triage_stop))
        .route("/api/sessions/{id}/aside", post(api_session_aside))
        .route("/api/sessions/{id}/asides", get(api_session_list_asides))
        .route("/api/sessions/{id}/steer", post(api_session_steer))
        .route("/api/sessions/{id}/fork", post(api_session_fork))
        .route("/api/sessions/{id}/reconcile", get(api_session_reconcile))
        .route("/api/sessions/{id}/media/{media_id}", get(api_serve_session_media))
        .route("/api/sessions/{id}/approvals/{request_id}", post(api_resolve_approval))
        .route("/api/sessions/{id}/diff", get(worktree::api_session_diff))
        .route("/api/sessions/{id}/worktree/facts", get(worktree::api_worktree_facts))
        .route("/api/sessions/{id}/worktree/carry", post(worktree::api_worktree_carry))
        .route("/api/sessions/{id}/worktree/merge", post(worktree::api_worktree_merge))
        .route("/api/sessions/{id}/worktree", delete(worktree::api_worktree_delete))
        .route(
            "/api/transcribe",
            post(transcribe::api_transcribe).layer(axum::extract::DefaultBodyLimit::max(
                transcribe::MAX_TRANSCRIBE_BYTES + 2 * 1024 * 1024,
            )),
        )
        .route("/ws/sessions/{id}", get(ws_session))
        .route("/ws/events", get(ws_events))
        .layer(middleware::from_fn_with_state(state.clone(), security_middleware))
        .with_state(state)
}

pub async fn run_server(state: AppState, bind_addr: SocketAddr) -> Result<(), String> {
    let mcp_deps = crate::app_mcp::McpRuntimeDeps {
        smart_run: Some(Arc::clone(&state.smart_run)),
        terminals: Some(Arc::clone(&state.terminals)),
        scheduler: Some(Arc::clone(&state.scheduler)),
        orchestration: Some(Arc::clone(&state.orchestration)),
    };
    let _app_mcp_guard =
        match crate::app_mcp::AppMcpServer::start_with_deps(Arc::clone(&state.sessions), mcp_deps)
            .await
        {
            Ok(srv) => {
                eprintln!("[gravity-agent] In-App Streamable-HTTP MCP listening on {}", srv.mcp_url());
                Some(srv)
            }
            Err(e) => {
                eprintln!("[gravity-agent] WARN: Failed to start In-App MCP server: {}", e);
                None
            }
        };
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

async fn serve_manifest() -> Response {
    (
        [(
            header::CONTENT_TYPE,
            "application/manifest+json; charset=utf-8",
        )],
        WEB_MANIFEST_JSON,
    )
        .into_response()
}

async fn serve_sw() -> Response {
    (
        [
            (header::CONTENT_TYPE, "application/javascript; charset=utf-8"),
            (
                header::HeaderName::from_static("service-worker-allowed"),
                "/",
            ),
            (header::CACHE_CONTROL, "no-cache"),
        ],
        WEB_SW_JS,
    )
        .into_response()
}

async fn serve_icon_192() -> Response {
    (
        [(header::CONTENT_TYPE, "image/svg+xml; charset=utf-8")],
        WEB_ICON_192_SVG,
    )
        .into_response()
}

async fn serve_icon_512() -> Response {
    (
        [(header::CONTENT_TYPE, "image/svg+xml; charset=utf-8")],
        WEB_ICON_512_SVG,
    )
        .into_response()
}

async fn serve_icon_maskable() -> Response {
    (
        [(header::CONTENT_TYPE, "image/svg+xml; charset=utf-8")],
        WEB_ICON_MASKABLE_SVG,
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

pub(super) fn verify_bearer_token_id(
    headers: &HeaderMap,
    client_ip: Option<&str>,
    state: &AppState,
) -> Result<String, (StatusCode, Json<Value>)> {
    let token = extract_bearer_token(headers);
    state.auth.verify_token_info(token, client_ip).ok_or_else(|| {
        (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Unauthorized: missing or invalid bearer token" })),
        )
    })
}

#[derive(Deserialize, Default)]
struct HealthQuery {
    refresh: Option<u8>,
}

async fn api_health(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    peer_ctx: Option<Extension<PeerTransportContext>>,
    Query(q): Query<HealthQuery>,
) -> Json<Value> {
    // EC-72: Unauthenticated remote probes receive ONLY {"status":"ok"} (0 leak of host/MAC/providers)
    let is_remote = is_request_remote(addr, peer_ctx.as_ref().map(|e| &e.0));
    if is_remote {
        let tok = extract_bearer_token(&headers);
        let ip = addr.ip().to_string();
        if tok.is_empty() || !state.auth.verify_token_with_ip(tok, Some(&ip)) {
            return Json(json!({ "status": "ok" }));
        }
    }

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

    let mut capabilities = vec![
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
        "remote_host_update",
        "security_v2",
        "ws_ticket",
        "danger_clamp",
        "pair_v2",
        "embedded_iroh",
        "zero_payload_push",
        "pwa_v2",
        "git_worktree",
        "transcribe_endpoint",
    ];
    if transcribe::find_local_whisper().is_some() {
        capabilities.push("local_whisper");
    }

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
        "remote_paused": state.remote_paused.load(Ordering::Relaxed),
        "circuit_breaker_active": state.auth.is_circuit_breaker_active().is_some(),
        "pc_node_id": state.auth.pc_node_id(),
        "pc_fingerprint": state.auth.pc_fingerprint_12(),
        "mac_addresses": mac_addresses,
        "capabilities": capabilities,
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
    peer_ctx: Option<Extension<PeerTransportContext>>,
    Json(body): Json<PairRequest>,
) -> Response {
    let client_ip = addr.ip().to_string();
    let cfg = state.config_snapshot();
    if is_request_remote(addr, peer_ctx.as_ref().map(|e| &e.0)) || !cfg.legacy_lan_pin_enabled {
        state.audit.record(
            "pair_pin_failed",
            Some(&client_ip),
            json!({ "reason": "pin_disabled_on_remote" }),
        );
        return (
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Legacy PIN pairing is disabled for remote connections. Use gravity://pair/v2." })),
        )
            .into_response();
    }
    match state
        .auth
        .pair_with_pin_full(&client_ip, body.pin.trim(), body.device_name.as_deref())
    {
        Ok(issued) => {
            state.audit.record(
                "pair_pin_success",
                Some(&client_ip),
                json!({ "token_id": issued.token_id }),
            );
            Json(json!({
                "access_token": issued.access_token,
                "refresh_token": issued.refresh_token,
                "expires_at": issued.expires_at,
                "scopes": issued.scopes,
            }))
            .into_response()
        }
        Err(PairError::LockedOut(secs)) => {
            state.audit.record(
                "pair_pin_failed",
                Some(&client_ip),
                json!({ "reason": "rate_limited", "lockout_secs": secs }),
            );
            (
                StatusCode::TOO_MANY_REQUESTS,
                Json(json!({ "error": format!("Too many failed PIN attempts. Locked for {}s.", secs) })),
            )
                .into_response()
        }
        Err(PairError::CircuitBreaker(secs)) => {
            state.audit.record(
                "circuit_breaker_tripped",
                Some(&client_ip),
                json!({ "lockout_secs": secs }),
            );
            (
                StatusCode::TOO_MANY_REQUESTS,
                Json(json!({ "error": format!("Global pairing circuit breaker active for {}s.", secs) })),
            )
                .into_response()
        }
        Err(_) => {
            state.audit.record(
                "pair_pin_failed",
                Some(&client_ip),
                json!({ "reason": "invalid_pin" }),
            );
            (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid pairing PIN" })),
            )
                .into_response()
        }
    }
}

#[derive(Deserialize, Default)]
struct RefreshTokenReq {
    #[serde(default)]
    refresh_token: Option<String>,
}

async fn api_auth_refresh(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    body: Option<Json<RefreshTokenReq>>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let candidate = body
        .and_then(|b| b.0.refresh_token)
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| extract_bearer_token(&headers).to_string());
    if candidate.is_empty() {
        return Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Missing bearer or refresh_token" })),
        ));
    }
    match state.auth.refresh_token_full(&candidate, Some(&ip)) {
        Some(issued) => {
            state.audit.record(
                "token_refreshed",
                Some(&ip),
                json!({ "token_id": issued.token_id }),
            );
            Ok(Json(json!({
                "access_token": issued.access_token,
                "refresh_token": issued.refresh_token,
                "expires_at": issued.expires_at,
                "scopes": issued.scopes,
            })))
        }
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
    let peer_nid = state.auth.node_id_for_token_id(&token_id);
    let revoked = state.auth.revoke_device(&token_id);
    if revoked {
        state.push.remove_by_token_id(&token_id);
        if let Some(ref nid) = peer_nid {
            state.revoke_remote_peer(nid);
        }
        state.audit.record(
            "device_revoked",
            Some(&ip),
            json!({ "token_id": token_id }),
        );
    }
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
    let quota_store = state.sessions.quota_buckets_snapshot();
    let near_limit = state.sessions.near_limit_alerts_snapshot();
    if let Some(obj) = base.as_object_mut() {
        obj.insert(
            "by_provider".to_string(),
            json!({
                "antigravity": agy_snap,
                "claude_code": claude_snap,
                "codex": codex_snap,
            }),
        );
        obj.insert("buckets".to_string(), json!(quota_store.buckets));
        obj.insert("history_8d".to_string(), json!(quota_store.history_8d));
        obj.insert("near_limit".to_string(), json!(near_limit));
    }
    Ok(Json(base))
}

async fn api_stats_insights(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let insights = state.sessions.cost_insights_snapshot();
    Ok(Json(serde_json::to_value(insights).unwrap_or_else(|_| json!({}))))
}

async fn api_session_burn_forecast(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let forecast = state
        .sessions
        .session_burn_forecast(&id)
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(forecast).unwrap_or_else(|_| json!({}))))
}

async fn api_session_triage_stop(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let summary = state
        .sessions
        .triage_stop_session(&id)
        .await
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "stopped": true, "session": summary })))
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
    #[serde(default)]
    use_worktree: bool,
    #[serde(default)]
    carry_changes: bool,
    #[serde(default)]
    worktree_from_session_id: Option<String>,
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

    let (summary, seeded_files, carried_changes) = state
        .sessions
        .create_session_with_options(
            proj,
            crate::session_manager::CreateSessionOptions {
                provider: requested_provider,
                model: body.model,
                mode: body.mode,
                reasoning_effort: body.reasoning_effort,
                use_worktree: body.use_worktree,
                carry_changes: body.carry_changes,
                worktree_from_session_id: body.worktree_from_session_id,
                ..Default::default()
            },
        )
        .await
        .map_err(|e| {
            let code = if e.contains("Git")
                || e.contains("disk space")
                || e.contains("carryChanges")
                || e.contains("initial commit")
            {
                StatusCode::BAD_REQUEST
            } else {
                StatusCode::INTERNAL_SERVER_ERROR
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
        "reasoning_effort": summary.reasoning_effort,
        "cwd": summary.cwd,
        "worktree_path": summary.worktree_path,
        "worktree_branch": summary.worktree_branch,
        "worktree_owner_session_id": summary.worktree_owner_session_id,
        "seeded_files": seeded_files,
        "carried_changes": carried_changes,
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
        .resolve_approval_clamped(&session_id, &request_id, req.decision.trim())
    {
        Ok(clamped) => {
            if clamped.was_clamped {
                state.audit.record(
                    "approval_clamped",
                    Some(&ip),
                    json!({
                        "session_id": session_id,
                        "request_id": request_id,
                        "requested": req.decision.trim(),
                        "effective": clamped.effective_decision,
                        "reason": clamped.clamp_reason,
                    }),
                );
            }
            Ok(Json(json!({
                "resolved": true,
                "session_id": session_id,
                "request_id": request_id,
                "decision": clamped.effective_decision,
                "was_clamped": clamped.was_clamped,
                "clamp_reason": clamped.clamp_reason,
                "command_prefix": clamped.command_prefix,
            })))
        }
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

#[derive(Deserialize)]
struct AsideQueryReq {
    #[serde(default)]
    anchor_message_id: Option<String>,
    #[serde(default)]
    anchor_snippet: Option<String>,
    question: String,
    #[serde(default)]
    simple_mode: bool,
    #[serde(default)]
    break_down: bool,
}

async fn api_session_aside(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<AsideQueryReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let entry = state
        .sessions
        .run_aside_query(
            &id,
            body.anchor_message_id,
            body.anchor_snippet,
            body.question,
            body.simple_mode,
            body.break_down,
        )
        .map_err(|e| {
            let code = if e.contains("not found") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
    Ok(Json(json!({ "aside": entry })))
}

async fn api_session_list_asides(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let asides = state.sessions.list_asides(&id).map_err(|e| {
        (StatusCode::NOT_FOUND, Json(json!({ "error": e })))
    })?;
    Ok(Json(json!({ "asides": asides })))
}

#[derive(Deserialize)]
struct SteerSessionReq {
    #[serde(default)]
    action: Option<String>,
    #[serde(default)]
    text: Option<String>,
    #[serde(default)]
    mode: Option<String>,
    #[serde(default)]
    steer_id: Option<String>,
    #[serde(default)]
    queue_id: Option<String>,
    #[serde(default)]
    direction: Option<String>,
}

async fn api_session_steer(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<SteerSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let action = body.action.as_deref().unwrap_or("steer").trim();
    match action {
        "withdraw" => {
            let sid = body.steer_id.as_deref().unwrap_or("");
            let entry = state.sessions.withdraw_steer(&id, sid).map_err(|e| {
                (StatusCode::BAD_REQUEST, Json(json!({ "error": e })))
            })?;
            Ok(Json(json!({ "ok": true, "steer": entry })))
        }
        "send_now" => {
            let sid = body.steer_id.as_deref().unwrap_or("");
            let entry = state.sessions.send_steer_now(&id, sid).await.map_err(|e| {
                (StatusCode::BAD_REQUEST, Json(json!({ "error": e })))
            })?;
            Ok(Json(json!({ "ok": true, "steer": entry })))
        }
        "queue_add" | "queue_pause" | "queue_resume" | "queue_remove" | "queue_reorder" | "queue_steer_in" => {
            let q_action = action.strip_prefix("queue_").unwrap_or("pause");
            let payload = json!({
                "text": body.text,
                "queue_id": body.queue_id,
                "direction": body.direction,
            });
            let snap = state.sessions.queue_action(&id, q_action, payload).await.map_err(|e| {
                (StatusCode::BAD_REQUEST, Json(json!({ "error": e })))
            })?;
            Ok(Json(snap))
        }
        _ => {
            let text = body.text.unwrap_or_default();
            let mode = body.mode.unwrap_or_else(|| "next_stop".to_string());
            let entry = state.sessions.steer_session(&id, text, mode).await.map_err(|e| {
                (StatusCode::BAD_REQUEST, Json(json!({ "error": e })))
            })?;
            Ok(Json(json!({ "ok": true, "steer": entry })))
        }
    }
}

#[derive(Deserialize)]
struct ForkSessionReq {
    #[serde(default)]
    turn_index: usize,
    #[serde(default)]
    target_provider: Option<String>,
    #[serde(default)]
    model: Option<String>,
    #[serde(default)]
    mode: Option<String>,
    #[serde(default)]
    use_worktree: bool,
}

async fn api_session_fork(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<ForkSessionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let target_provider = match body.target_provider.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        Some(raw) => Some(ProviderId::from_str_loose(raw).ok_or_else(|| {
            (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": format!("Unknown target_provider '{}'", raw) })),
            )
        })?),
        None => None,
    };
    let (summary, carry_bytes) = state
        .sessions
        .fork_session_at_turn(
            &id,
            body.turn_index,
            target_provider,
            body.model,
            body.mode,
            body.use_worktree,
        )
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
        "source_session_id": id,
        "turn_index": body.turn_index,
        "project_id": summary.project_id,
        "provider": summary.provider.as_str(),
        "model": summary.model,
        "mode": summary.mode,
        "title": summary.title,
        "status": summary.status,
        "carry_bytes": carry_bytes,
    })))
}

async fn api_session_reconcile(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let snap = state.sessions.reconcile_snapshot(&id).ok_or_else(|| {
        (
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Session not found" })),
        )
    })?;
    Ok(Json(snap))
}
