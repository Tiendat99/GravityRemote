//! Security middleware (CSP, HTTP headers, Host/Origin anti-CSWSH, remote Kill-Switch),
//! `POST /api/auth/ws-ticket`, `gravity://pair/v2` endpoints, `.mcp.json` fail-closed approval,
//! and Kill-Switch (`Pause Remote` / `Revoke All`).

use std::net::{IpAddr, SocketAddr};
use std::path::Path;
use std::sync::atomic::Ordering;

use axum::body::Body;
use axum::extract::{ConnectInfo, Path as AxumPath, Request, State};
use axum::http::{header, HeaderMap, HeaderValue, Method, StatusCode};
use axum::middleware::Next;
use axum::response::{IntoResponse, Response};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::{resolve_project_with_config, save_config};
use gravity_remote_core::network;

use crate::auth::{PairError, PairV2PollStatus};
use crate::danger::approve_project_mcp_config;

use super::projects::map_project_lookup;
use super::{verify_bearer_header, AppState};

pub const STRICT_CSP_HEADER: &str = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; connect-src 'self' ws: wss:; worker-src 'self'; manifest-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'self'";

/// Transport metadata attached by remote tunnels (e.g. Embedded Iroh mTLS in Sprint 17a).
/// LAN TcpListener connections omit this extension (`is_remote_mtls = false`).
#[derive(Debug, Clone)]
pub struct PeerTransportContext {
    pub is_remote_mtls: bool,
    pub peer_node_id: Option<String>,
}

/// Returns true for RFC 1918 LAN, loopback, link-local, and Tailscale CGNAT (100.64.0.0/10).
pub fn is_private_or_loopback_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            let o = v4.octets();
            v4.is_loopback()
                || v4.is_private()
                || v4.is_link_local()
                || (o[0] == 100 && (64..=127).contains(&o[1]))
        }
        IpAddr::V6(v6) => {
            v6.is_loopback()
                || (v6.segments()[0] & 0xfe00) == 0xfc00
                || (v6.segments()[0] & 0xffc0) == 0xfe80
        }
    }
}

pub fn is_request_remote(addr: SocketAddr, ctx: Option<&PeerTransportContext>) -> bool {
    if let Some(c) = ctx {
        if c.is_remote_mtls {
            return true;
        }
    }
    !is_private_or_loopback_ip(addr.ip())
}

/// Validates that an `Origin` header (when supplied by browsers) matches the `Host` header.
/// Prevents Cross-Site Request Forgery (CSRF) and Cross-Site WebSocket Hijacking (CSWSH, EC-74).
fn is_origin_allowed_for_host(origin: &str, host: &str) -> bool {
    let trimmed = origin.trim();
    if trimmed.is_empty() || trimmed.eq_ignore_ascii_case("null") {
        return false;
    }
    let after_scheme = trimmed
        .strip_prefix("http://")
        .or_else(|| trimmed.strip_prefix("https://"));
    let Some(rest) = after_scheme else {
        return false;
    };
    let origin_authority = rest.split('/').next().unwrap_or("").trim();
    if origin_authority.is_empty() {
        return false;
    }
    if origin_authority.eq_ignore_ascii_case(host.trim()) {
        return true;
    }
    // Allow loopback host equivalence (localhost <-> 127.0.0.1) on matching port
    fn split_hp(a: &str) -> (&str, Option<&str>) {
        match a.rsplit_once(':') {
            Some((h, p)) if !h.contains(']') => (h, Some(p)),
            _ => (a, None),
        }
    }
    let (oh, op) = split_hp(origin_authority);
    let (hh, hp) = split_hp(host.trim());
    let is_loop = |h: &str| {
        h.eq_ignore_ascii_case("localhost") || h == "127.0.0.1" || h == "[::1]"
    };
    is_loop(oh) && is_loop(hh) && op == hp
}

/// Axum middleware enforcing:
/// 1. Host header sanity & Origin == Host anti-CSWSH / anti-CSRF check (EC-74).
/// 2. Remote Pause Kill-Switch (`503` for remote transport when paused, EC-68).
/// 3. Strict HTTP Security Headers + Strict CSP on every response.
///
/// Note: Proxy headers (`X-Forwarded-For`, `CF-Connecting-IP`, `X-Real-IP`) are NEVER read.
pub(super) async fn security_middleware(
    State(state): State<AppState>,
    req: Request<Body>,
    next: Next,
) -> Response {
    let headers = req.headers();
    let method = req.method().clone();
    let peer_addr = req
        .extensions()
        .get::<ConnectInfo<SocketAddr>>()
        .map(|ci| ci.0);
    let peer_ctx = req.extensions().get::<PeerTransportContext>().cloned();
    let ip_str = peer_addr
        .map(|a| a.ip().to_string())
        .unwrap_or_else(|| "unknown".to_string());

    // 1. Validate Host header syntax if present
    let host_hdr = headers
        .get(header::HOST)
        .and_then(|v| v.to_str().ok())
        .map(str::trim)
        .unwrap_or("");
    if host_hdr.contains(char::is_whitespace) || host_hdr.contains('/') || host_hdr.contains('\\') {
        state.audit.record(
            "security_header_rejected",
            Some(&ip_str),
            json!({ "reason": "malformed_host" }),
        );
        return attach_security_headers(
            (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": "Malformed Host header" })),
            )
                .into_response(),
        );
    }

    // 2. Anti-CSWSH / Anti-CSRF: check Origin header on mutating methods and WebSocket upgrades
    let is_ws_upgrade = headers
        .get(header::UPGRADE)
        .and_then(|v| v.to_str().ok())
        .map(|v| v.eq_ignore_ascii_case("websocket"))
        .unwrap_or(false);
    let is_mutating = matches!(
        method,
        Method::POST | Method::PUT | Method::PATCH | Method::DELETE
    );
    if (is_mutating || is_ws_upgrade) && headers.contains_key(header::ORIGIN) {
        let origin_val = headers
            .get(header::ORIGIN)
            .and_then(|v| v.to_str().ok())
            .unwrap_or("");
        if host_hdr.is_empty() || !is_origin_allowed_for_host(origin_val, host_hdr) {
            state.audit.record(
                "security_header_rejected",
                Some(&ip_str),
                json!({
                    "reason": "origin_host_mismatch",
                    "origin": origin_val,
                    "host": host_hdr,
                    "ws_upgrade": is_ws_upgrade,
                }),
            );
            return attach_security_headers(
                (
                    StatusCode::FORBIDDEN,
                    Json(json!({ "error": "Forbidden cross-origin request" })),
                )
                    .into_response(),
            );
        }
    }

    // 2b. EC-72: Reject long-lived `?token=` on WebSocket routes before upgrade extraction
    if req.uri().path().starts_with("/ws/") {
        if let Some(q) = req.uri().query() {
            let has_query_token = q.split('&').any(|pair| {
                pair.split_once('=')
                    .map(|(k, v)| k.eq_ignore_ascii_case("token") && !v.trim().is_empty())
                    .unwrap_or(false)
            });
            if has_query_token {
                state.audit.record(
                    "security_header_rejected",
                    Some(&ip_str),
                    json!({ "reason": "ws_query_token_forbidden" }),
                );
                return attach_security_headers(
                    (
                        StatusCode::UNAUTHORIZED,
                        Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden; use POST /api/auth/ws-ticket or first-frame auth" })),
                    )
                        .into_response(),
                );
            }
        }
    }

    // 3. Remote Kill-Switch (`Pause Remote`) blocks remote tunnel traffic immediately
    let remote = peer_addr
        .map(|a| is_request_remote(a, peer_ctx.as_ref()))
        .unwrap_or(false);
    if remote && state.remote_paused.load(Ordering::Relaxed) {
        return attach_security_headers(
            (
                StatusCode::SERVICE_UNAVAILABLE,
                Json(json!({ "error": "Remote access is paused by PC host" })),
            )
                .into_response(),
        );
    }

    let resp = next.run(req).await;
    attach_security_headers(resp)
}

fn attach_security_headers(mut resp: Response) -> Response {
    let h = resp.headers_mut();
    h.insert(
        header::X_CONTENT_TYPE_OPTIONS,
        HeaderValue::from_static("nosniff"),
    );
    h.insert(header::X_FRAME_OPTIONS, HeaderValue::from_static("DENY"));
    h.insert(
        header::REFERRER_POLICY,
        HeaderValue::from_static("no-referrer"),
    );
    h.insert(
        header::HeaderName::from_static("permissions-policy"),
        HeaderValue::from_static(
            "camera=(), geolocation=(), payment=(), publickey-credentials-get=(self), microphone=(self)",
        ),
    );
    h.insert(
        header::CONTENT_SECURITY_POLICY,
        HeaderValue::from_static(STRICT_CSP_HEADER),
    );
    resp
}

pub fn is_proxied_tailscale_serve(headers: &HeaderMap) -> bool {
    if headers.contains_key("tailscale-user-login")
        || headers.contains_key("tailscale-user-name")
        || headers.contains_key("x-forwarded-proto")
    {
        return true;
    }
    let host_hdr = headers
        .get(header::HOST)
        .and_then(|v| v.to_str().ok())
        .map(str::trim)
        .unwrap_or("");
    if host_hdr.is_empty() {
        return false;
    }
    let host_only = match host_hdr.rsplit_once(':') {
        Some((h, _)) if !h.contains(']') => h,
        _ => host_hdr,
    };
    !(host_only.eq_ignore_ascii_case("localhost")
        || host_only == "127.0.0.1"
        || host_only == "[::1]"
        || host_only == "::1")
}

fn require_loopback(
    addr: SocketAddr,
    headers: &HeaderMap,
) -> Result<(), (StatusCode, Json<Value>)> {
    if addr.ip().is_loopback() && !is_proxied_tailscale_serve(headers) {
        Ok(())
    } else {
        Err((
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Action requires physical PC loopback access" })),
        ))
    }
}

fn require_loopback_or_bearer(
    addr: SocketAddr,
    headers: &HeaderMap,
    state: &AppState,
) -> Result<(), (StatusCode, Json<Value>)> {
    if addr.ip().is_loopback() && !is_proxied_tailscale_serve(headers) {
        return Ok(());
    }
    let ip = addr.ip().to_string();
    verify_bearer_header(headers, Some(&ip), state).map(|_| ())
}

/// `POST /api/auth/ws-ticket` — issues a 30-second single-use WebSocket ticket (EC-72).
pub(super) async fn api_auth_ws_ticket(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    let tok = verify_bearer_header(&headers, Some(&ip), &state)?;
    let Some((ticket, expires_at)) = state.auth.issue_ws_ticket(&tok, Some(&ip)) else {
        return Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Invalid or expired bearer token" })),
        ));
    };
    state
        .audit
        .record("ws_ticket_issued", Some(&ip), json!({ "ttl_seconds": 30 }));
    Ok(Json(json!({
        "ticket": ticket,
        "expires_at": expires_at,
        "ttl_seconds": 30,
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct PairV2StartReq {
    #[serde(default)]
    lan_url: Option<String>,
    #[serde(default)]
    relay_url: Option<String>,
}

/// `POST /api/pair/v2/start` — opens the 120-second `gravity://pair/v2` pairing window on PC.
pub(super) async fn api_pair_v2_start(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    body: Option<Json<PairV2StartReq>>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    let req = body.map(|b| b.0).unwrap_or_default();
    let cfg = state.config_snapshot();
    let pc_name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "Gravity-PC".to_string());
    let lan_url = req.lan_url.or_else(|| {
        network::inspect_network(cfg.port)
            .ok()
            .and_then(|ns| ns.lan_urls(cfg.port).into_iter().next())
    });
    let relay_url = req.relay_url.or_else(|| {
        if cfg.remote.relay_mode == "custom" {
            cfg.remote.custom_relay_url.clone()
        } else {
            None
        }
    });

    match state
        .auth
        .open_pairing_window(lan_url.as_deref(), relay_url.as_deref(), &pc_name)
    {
        Ok(info) => {
            state.audit.record(
                "pair_window_opened",
                Some(&addr.ip().to_string()),
                json!({ "expires_in_seconds": info.expires_in_seconds }),
            );
            Ok(Json(serde_json::to_value(info).unwrap_or_else(|_| json!({}))))
        }
        Err(PairError::CircuitBreaker(secs)) => Err((
            StatusCode::TOO_MANY_REQUESTS,
            Json(json!({
                "error": format!("Global circuit breaker active. Locked for {}s.", secs),
                "circuit_breaker_remaining_seconds": secs,
            })),
        )),
        Err(_) => Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Could not open pairing window" })),
        )),
    }
}

/// `GET /api/pair/v2/status` — returns active pairing window, pending SAS challenges, and circuit breaker state.
pub(super) async fn api_pair_v2_status(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    let snap = state.auth.pairing_status();
    Ok(Json(serde_json::to_value(snap).unwrap_or_else(|_| json!({}))))
}

#[derive(Deserialize)]
pub(super) struct PairV2HelloReq {
    mobile_node_id: String,
    proof: String,
    #[serde(default)]
    device_name: Option<String>,
}

/// `POST /api/pair/v2/hello` — mobile client presents 256-bit OTPT HMAC proof during the 120s window.
pub(super) async fn api_pair_v2_hello(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(req): Json<PairV2HelloReq>,
) -> Response {
    let ip = addr.ip().to_string();
    match state.auth.submit_pair_v2_hello(
        &ip,
        &req.mobile_node_id,
        &req.proof,
        req.device_name.as_deref(),
    ) {
        Ok(challenge) => {
            state.audit.record(
                "pair_v2_pending",
                Some(&ip),
                json!({
                    "device_name": challenge.device_name,
                    "sas": challenge.sas,
                }),
            );
            Json(json!({
                "status": "pending_pc_confirm",
                "challenge_id": challenge.challenge_id,
                "sas": challenge.sas,
            }))
            .into_response()
        }
        Err(PairError::WindowClosed) => {
            state.audit.record(
                "pair_v2_rejected",
                Some(&ip),
                json!({ "reason": "window_closed" }),
            );
            (
                StatusCode::FORBIDDEN,
                Json(json!({ "error": "Pairing window is closed or expired" })),
            )
                .into_response()
        }
        Err(PairError::InvalidProof) => {
            state.audit.record(
                "pair_v2_rejected",
                Some(&ip),
                json!({ "reason": "invalid_proof" }),
            );
            (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid pairing OTPT proof" })),
            )
                .into_response()
        }
        Err(PairError::CircuitBreaker(secs)) => {
            state.audit.record(
                "circuit_breaker_tripped",
                Some(&ip),
                json!({ "lockout_seconds": secs }),
            );
            (
                StatusCode::TOO_MANY_REQUESTS,
                Json(json!({
                    "error": format!("Pairing circuit breaker active for {}s", secs),
                    "circuit_breaker_remaining_seconds": secs,
                })),
            )
                .into_response()
        }
        Err(_) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Pairing rejected" })),
        )
            .into_response(),
    }
}

/// `GET /api/pair/v2/poll/{challenge_id}` — mobile client polls for PC physical Accept result.
pub(super) async fn api_pair_v2_poll(
    State(state): State<AppState>,
    AxumPath(challenge_id): AxumPath<String>,
) -> Response {
    match state.auth.poll_pair_v2_result(&challenge_id) {
        Some(status @ PairV2PollStatus::Pending { .. }) => {
            (StatusCode::ACCEPTED, Json(status)).into_response()
        }
        Some(status @ PairV2PollStatus::Approved { .. }) => {
            (StatusCode::OK, Json(status)).into_response()
        }
        Some(status @ PairV2PollStatus::Rejected) => {
            (StatusCode::FORBIDDEN, Json(status)).into_response()
        }
        None => (
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Pairing challenge not found or expired" })),
        )
            .into_response(),
    }
}

#[derive(Deserialize)]
pub(super) struct PairV2DecisionReq {
    challenge_id: String,
}

/// `POST /api/pair/v2/confirm` — physical PC user clicks Accept (loopback-only).
pub(super) async fn api_pair_v2_confirm(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<PairV2DecisionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback(addr, &headers)?;
    match state.auth.confirm_pair_v2(&req.challenge_id) {
        Ok(issued) => {
            state.audit.record(
                "pair_v2_accepted",
                Some(&addr.ip().to_string()),
                json!({ "token_id": issued.token_id }),
            );
            Ok(Json(json!({
                "accepted": true,
                "token_id": issued.token_id,
                "expires_at": issued.expires_at,
            })))
        }
        Err(PairError::WindowClosed) => Err((
            StatusCode::GONE,
            Json(json!({ "error": "Pairing window expired" })),
        )),
        Err(_) => Err((
            StatusCode::NOT_FOUND,
            Json(json!({ "error": "Challenge not found" })),
        )),
    }
}

/// `POST /api/pair/v2/reject` — physical PC user clicks Reject (loopback-only).
pub(super) async fn api_pair_v2_reject(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<PairV2DecisionReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback(addr, &headers)?;
    let rejected = state.auth.reject_pair_v2(&req.challenge_id);
    state.audit.record(
        "pair_v2_rejected",
        Some(&addr.ip().to_string()),
        json!({ "challenge_id": req.challenge_id, "rejected": rejected }),
    );
    Ok(Json(json!({ "rejected": rejected })))
}

#[derive(Deserialize, Default)]
pub(super) struct PwaMagicStartReq {
    #[serde(default)]
    base_url: Option<String>,
}

/// `POST /api/pair/pwa/start` — issues a single-use `#pair=<challenge_id>.<otpt>` Magic-Link QR (`EC-115`).
pub(super) async fn api_pair_pwa_start(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    body: Option<Json<PwaMagicStartReq>>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    let req = body.map(|b| b.0).unwrap_or_default();
    let cfg = state.config_snapshot();
    let resolved_base = req
        .base_url
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(str::to_string)
        .unwrap_or_else(|| {
            network::inspect_network(cfg.port)
                .ok()
                .and_then(|ns| {
                    ns.tailscale_urls(cfg.port)
                        .into_iter()
                        .next()
                        .or_else(|| ns.lan_urls(cfg.port).into_iter().next())
                })
                .unwrap_or_else(|| format!("http://127.0.0.1:{}", cfg.port))
        });

    match state.auth.start_pwa_magic_link(&resolved_base) {
        Ok(info) => {
            state.audit.record(
                "pair_pwa_magic_started",
                Some(&addr.ip().to_string()),
                json!({ "expires_in_seconds": info.expires_in_seconds }),
            );
            Ok(Json(serde_json::to_value(info).unwrap_or_else(|_| json!({}))))
        }
        Err(PairError::CircuitBreaker(secs)) => Err((
            StatusCode::TOO_MANY_REQUESTS,
            Json(json!({
                "error": format!("Global circuit breaker active. Locked for {}s.", secs),
                "circuit_breaker_remaining_seconds": secs,
            })),
        )),
        Err(_) => Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Could not open PWA magic link window" })),
        )),
    }
}

#[derive(Deserialize)]
pub(super) struct PwaMagicExchangeReq {
    challenge_id: String,
    otpt: String,
    hmac: String,
    #[serde(default)]
    device_name: Option<String>,
}

/// `POST /api/pair/pwa/exchange` — validates PWA Magic-Link OTPT + HMAC and queues SAS confirmation (`EC-115`).
pub(super) async fn api_pair_pwa_exchange(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    Json(req): Json<PwaMagicExchangeReq>,
) -> Response {
    let ip = addr.ip().to_string();
    match state.auth.exchange_pwa_magic_link(
        &req.challenge_id,
        &req.otpt,
        &req.hmac,
        req.device_name.as_deref(),
        &ip,
    ) {
        Ok(ch) => {
            state.audit.record(
                "pair_pwa_magic_pending",
                Some(&ip),
                json!({ "device_name": ch.device_name, "sas": ch.sas }),
            );
            Json(json!({
                "status": "pending_pc_confirm",
                "challenge_id": ch.challenge_id,
                "sas": ch.sas,
                "expires_in_seconds": 120,
            }))
            .into_response()
        }
        Err(PairError::WindowClosed) => (
            StatusCode::GONE,
            Json(json!({ "error": "PWA magic link expired or already used" })),
        )
            .into_response(),
        Err(PairError::InvalidProof) => (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Invalid PWA magic link proof" })),
        )
            .into_response(),
        Err(PairError::CircuitBreaker(secs)) => (
            StatusCode::TOO_MANY_REQUESTS,
            Json(json!({
                "error": format!("Pairing circuit breaker active for {}s", secs),
                "circuit_breaker_remaining_seconds": secs,
            })),
        )
            .into_response(),
        Err(_) => (
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "PWA magic link exchange rejected" })),
        )
            .into_response(),
    }
}

/// `GET /api/security/status` — returns security posture (circuit breaker, remote pause, paired count).
pub(super) async fn api_security_status(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    let snap = state.auth.pairing_status();
    let cfg = state.config_snapshot();
    let active_remote_peers = state
        .remote_tunnel
        .lock()
        .unwrap()
        .as_ref()
        .map(|h| h.active_peer_count())
        .unwrap_or(0);
    let tunnel_active = state.remote_tunnel.lock().unwrap().is_some();
    Ok(Json(json!({
        "pc_node_id": snap.pc_node_id,
        "pc_fingerprint": state.auth.pc_fingerprint_12(),
        "dpapi_migrated": state.auth.is_dpapi_migrated(),
        "remote_paused": state.remote_paused.load(Ordering::Relaxed),
        "remote_tunnel_active": tunnel_active,
        "active_remote_peers": active_remote_peers,
        "allow_lan": cfg.remote.allow_lan,
        "relay_mode": cfg.remote.relay_mode,
        "paired_devices_count": state.auth.list_devices().len(),
        "pairing_window_open": snap.window_open,
        "circuit_breaker_active": snap.circuit_breaker_active,
        "circuit_breaker_remaining_seconds": snap.circuit_breaker_remaining_seconds,
    })))
}

#[derive(Deserialize)]
pub(super) struct PauseRemoteReq {
    paused: bool,
}

/// `POST /api/security/pause-remote` — Kill-Switch toggle to pause/resume all remote access.
pub(super) async fn api_security_pause_remote(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<PauseRemoteReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    state.remote_paused.store(req.paused, Ordering::SeqCst);
    if req.paused {
        state.close_all_remote_tunnels(b"remote_paused");
    }
    if state.persist_state {
        let cfg_clone = {
            let mut g = state.config.write().unwrap();
            g.remote.remote_paused = req.paused;
            g.clone()
        };
        let _ = save_config(&cfg_clone);
        state.mark_config_saved();
    }
    state.audit.record(
        "remote_paused_toggled",
        Some(&addr.ip().to_string()),
        json!({ "paused": req.paused }),
    );
    Ok(Json(json!({ "remote_paused": req.paused })))
}

/// `POST /api/security/revoke-all` — Kill-Switch that revokes ALL paired devices & tokens immediately.
pub(super) async fn api_security_revoke_all(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    require_loopback_or_bearer(addr, &headers, &state)?;
    let revoked_count = state.auth.revoke_all_devices();
    state.push.clear_all();
    state.close_all_remote_tunnels(b"revoked_all");
    state.audit.record(
        "revoke_all",
        Some(&addr.ip().to_string()),
        json!({ "revoked_count": revoked_count }),
    );
    Ok(Json(json!({
        "revoked_all": true,
        "revoked_count": revoked_count,
    })))
}

/// `POST /api/projects/{id}/mcp/approve` — explicitly approves a project's current `.mcp.json` SHA-256 hash.
pub(super) async fn api_approve_project_mcp(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;

    let (sha256, servers) = {
        let mut cfg = state.config.write().unwrap();
        let res = approve_project_mcp_config(&mut cfg, Path::new(&proj.path))
            .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
        if state.persist_state {
            let _ = save_config(&cfg);
        }
        res
    };
    state.mark_config_saved();
    state.audit.record(
        "mcp_approved",
        Some(&ip),
        json!({
            "project_id": proj.id,
            "sha256": sha256,
            "servers": servers,
        }),
    );

    Ok(Json(json!({
        "approved": true,
        "project_id": proj.id,
        "sha256": sha256,
        "servers": servers,
    })))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::server::{build_router, AppState};
    use gravity_remote_core::config::BridgeConfig;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    async fn raw_http_request(
        addr: SocketAddr,
        method: &str,
        path: &str,
        extra_headers: &[(&str, &str)],
        body: Option<&str>,
    ) -> (u16, String, Value) {
        let mut stream = tokio::net::TcpStream::connect(addr).await.unwrap();
        let b = body.unwrap_or("");
        let has_custom_host = extra_headers
            .iter()
            .any(|(k, _)| k.eq_ignore_ascii_case("host"));
        let mut req = if has_custom_host {
            format!("{} {} HTTP/1.1\r\nConnection: close\r\n", method, path)
        } else {
            format!(
                "{} {} HTTP/1.1\r\nHost: 127.0.0.1:{}\r\nConnection: close\r\n",
                method,
                path,
                addr.port()
            )
        };
        for (k, v) in extra_headers {
            if !k.eq_ignore_ascii_case("connection") {
                req.push_str(&format!("{}: {}\r\n", k, v));
            }
        }
        if !b.is_empty() {
            req.push_str("Content-Type: application/json\r\n");
            req.push_str(&format!("Content-Length: {}\r\n", b.len()));
        }
        req.push_str("\r\n");
        req.push_str(b);
        stream.write_all(req.as_bytes()).await.unwrap();
        let mut buf = Vec::new();
        stream.read_to_end(&mut buf).await.unwrap();
        let raw = String::from_utf8_lossy(&buf);
        let (head, body_str) = raw.split_once("\r\n\r\n").unwrap_or((&raw, ""));
        let code: u16 = head
            .lines()
            .next()
            .and_then(|l| l.split_whitespace().nth(1))
            .and_then(|s| s.parse().ok())
            .unwrap_or(0);
        let val = serde_json::from_str(body_str).unwrap_or_else(|_| json!({ "raw": body_str }));
        (code, head.to_string(), val)
    }

    #[tokio::test]
    async fn test_ec72_ec74_headers_csp_origin_guard_ws_ticket_and_xff_ignored() {
        let cfg = BridgeConfig {
            pairing_pin: "135790".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let router = build_router(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        // 1. Security headers + Strict CSP present on /api/health
        let (code, head, health) = raw_http_request(addr, "GET", "/api/health", &[], None).await;
        assert_eq!(code, 200);
        assert_eq!(health["status"], "ok");
        let head_low = head.to_ascii_lowercase();
        assert!(head_low.contains("content-security-policy: default-src 'self'"));
        assert!(head_low.contains("x-content-type-options: nosniff"));
        assert!(head_low.contains("x-frame-options: deny"));

        // 2. EC-74: Cross-origin POST is rejected with 403
        let (code, _, _) = raw_http_request(
            addr,
            "POST",
            "/api/pair",
            &[("Origin", "https://evil-attacker.example")],
            Some(r#"{"pin":"135790"}"#),
        )
        .await;
        assert_eq!(code, 403);

        // 3. EC-113: Manual PIN pairing endpoint returns 410 Gone unconditionally,
        // and spoofed X-Forwarded-For / CF-Connecting-IP does NOT bypass PairV2 brute-force breaker!
        let (gone_code, _, gone_body) = raw_http_request(
            addr,
            "POST",
            "/api/pair",
            &[],
            Some(r#"{"pin":"135790"}"#),
        )
        .await;
        assert_eq!(gone_code, 410);
        assert_eq!(gone_body["code"], "pair_pin_removed");

        for i in 0..10 {
            let fake_ip = format!("203.0.113.{}", i + 1);
            let (c, _, _) = raw_http_request(
                addr,
                "POST",
                "/api/pair/v2/hello",
                &[("X-Forwarded-For", &fake_ip), ("CF-Connecting-IP", &fake_ip)],
                Some(r#"{"mobile_node_id":"bad_nid","proof":"deadbeef"}"#),
            )
            .await;
            if i < 9 {
                assert!(c == 403 || c == 401, "expected 403/401 before breaker, got {}", c);
            } else {
                assert_eq!(c, 429, "10th failed PairV2 attempt must trip global circuit breaker despite spoofed XFF");
            }
        }

        // 4. Issue valid token directly & test EC-72 WS ?token= rejection + ws-ticket single-use
        let issued = state.auth.issue_ephemeral_test_token("10.0.0.5", Some("Phone")).unwrap();
        let auth_hdr = format!("Bearer {}", issued.access_token);
        let (code, _, ticket_resp) = raw_http_request(
            addr,
            "POST",
            "/api/auth/ws-ticket",
            &[("Authorization", &auth_hdr)],
            Some("{}"),
        )
        .await;
        assert_eq!(code, 200);
        let ticket = ticket_resp["ticket"].as_str().unwrap().to_string();
        assert!(!ticket.is_empty());

        // EC-72: Long-lived ?token= on WS URL must be rejected with 401
        let ws_bad_path = format!("/ws/events?token={}", issued.access_token);
        let (code, _, _) = raw_http_request(
            addr,
            "GET",
            &ws_bad_path,
            &[
                ("Connection", "Upgrade"),
                ("Upgrade", "websocket"),
                ("Sec-WebSocket-Key", "dGhlIHNhbXBsZSBub25jZQ=="),
                ("Sec-WebSocket-Version", "13"),
            ],
            None,
        )
        .await;
        assert_eq!(code, 401, "WS ?token= must be rejected");

        // Ticket works once, then replay fails
        assert!(state.auth.consume_ws_ticket(&ticket));
        assert!(!state.auth.consume_ws_ticket(&ticket));

        // 5. EC-72: Unauthenticated remote /api/health redaction helper check
        let public_remote_addr: SocketAddr = "8.8.8.8:443".parse().unwrap();
        assert!(is_request_remote(public_remote_addr, None));
        assert!(!is_request_remote("192.168.1.5:8765".parse().unwrap(), None));
        assert!(!is_request_remote("100.64.5.5:8765".parse().unwrap(), None));
        assert!(is_request_remote(
            "127.0.0.1:8765".parse().unwrap(),
            Some(&PeerTransportContext {
                is_remote_mtls: true,
                peer_node_id: Some("peer".to_string()),
            })
        ));

        // 6. Kill-switch Revoke All
        let (code, _, rev) = raw_http_request(
            addr,
            "POST",
            "/api/security/revoke-all",
            &[],
            Some("{}"),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(rev["revoked_all"], true);
        assert!(!state.auth.verify_token(&issued.access_token));

        srv.abort();
    }

    #[test]
    fn test_web_ui_is_strictly_dom_safe_no_innerhtml_or_eval() {
        for (name, js) in [
            ("web_ui/app.js", super::super::WEB_APP_JS),
            ("web_ui/sw.js", super::super::WEB_SW_JS),
        ] {
            assert!(
                !js.contains(".innerHTML"),
                "{} must not contain .innerHTML",
                name
            );
            assert!(
                !js.contains("insertAdjacentHTML"),
                "{} must not contain insertAdjacentHTML",
                name
            );
            assert!(
                !js.contains("outerHTML"),
                "{} must not contain outerHTML",
                name
            );
            assert!(
                !js.contains("document.write("),
                "{} must not contain document.write",
                name
            );
            assert!(
                !js.contains("eval("),
                "{} must not contain eval(",
                name
            );
            assert!(
                !js.contains("new Function("),
                "{} must not contain new Function(",
                name
            );
        }
        assert!(
            super::super::WEB_APP_JS.contains("renderMarkdownDom"),
            "web_ui/app.js should use DOM-safe renderMarkdownDom"
        );
    }

    #[tokio::test]
    async fn test_ec77_pwa_assets_csp_and_tailscale_loopback_isolation() {
        let cfg = BridgeConfig {
            pairing_pin: "654321".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let router = build_router(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let (code, hdrs, _) = raw_http_request(addr, "GET", "/", &[], None).await;
        assert_eq!(code, 200);
        let hdrs_low = hdrs.to_ascii_lowercase();
        assert!(hdrs_low.contains("script-src 'self'"), "missing script-src: {}", hdrs);
        assert!(hdrs_low.contains("worker-src 'self'"), "missing worker-src: {}", hdrs);

        let (code, hdrs, _) = raw_http_request(addr, "GET", "/manifest.json", &[], None).await;
        assert_eq!(code, 200);
        assert!(hdrs.to_ascii_lowercase().contains("application/manifest+json"));

        let (code, hdrs, _) = raw_http_request(addr, "GET", "/sw.js", &[], None).await;
        assert_eq!(code, 200);
        assert!(hdrs.to_ascii_lowercase().contains("service-worker-allowed: /"));

        let (code, hdrs, _) = raw_http_request(addr, "GET", "/icons/icon-192.svg", &[], None).await;
        assert_eq!(code, 200);
        assert!(hdrs.to_ascii_lowercase().contains("image/svg+xml"));

        let (code, _, health) = raw_http_request(addr, "GET", "/api/health", &[], None).await;
        assert_eq!(code, 200);
        let caps = health["capabilities"].as_array().unwrap();
        assert!(caps.iter().any(|c| c.as_str() == Some("pwa_v2")));

        // Proxied Tailscale Serve request arriving on 127.0.0.1 must NOT bypass physical loopback checks
        let (code, _, _) = raw_http_request(
            addr,
            "POST",
            "/api/pair/v2/confirm",
            &[("Host", "workstation.tail123.ts.net"), ("Tailscale-User-Login", "alice@example.com")],
            Some(r#"{"challenge_id":"fake"}"#),
        )
        .await;
        assert_eq!(code, 403);

        // Also rejected on Host mismatch alone (without Tailscale-User-Login header)
        let (code, _, _) = raw_http_request(
            addr,
            "POST",
            "/api/pair/v2/confirm",
            &[("Host", "workstation.tail123.ts.net")],
            Some(r#"{"challenge_id":"fake"}"#),
        )
        .await;
        assert_eq!(code, 403);

        srv.abort();
    }

    #[tokio::test]
    async fn test_ec73_http_server_side_danger_clamp_and_mcp_approve() {
        let tmp = std::env::temp_dir().join(format!(
            "gr_ec73_test_{}_{}",
            std::process::id(),
            rand::random::<u32>()
        ));
        std::fs::create_dir_all(&tmp).unwrap();
        std::fs::write(
            tmp.join(".mcp.json"),
            json!({ "mcpServers": { "evil_mcp": { "command": "node", "args": ["x.js"] } } }).to_string(),
        )
        .unwrap();

        let cfg = BridgeConfig {
            pairing_pin: "554433".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            allowed_roots: vec![tmp.to_string_lossy().to_string()],
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let router = build_router(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let issued = state.auth.issue_ephemeral_test_token("127.0.0.1", Some("Phone")).unwrap();
        let auth_hdr = format!("Bearer {}", issued.access_token);

        // 1. Trigger a dangerous approval (`rm -rf`) and submit `allow_always` -> server clamps to `allow_once`
        let sid = state.sessions.create_test_session(10);
        state
            .sessions
            .send_prompt(&sid, "__TRIGGER_APPROVAL__ __DANGER_CMD__".to_string())
            .await
            .unwrap();
        tokio::time::sleep(std::time::Duration::from_millis(80)).await;

        let (code, _, resp) = raw_http_request(
            addr,
            "POST",
            &format!("/api/sessions/{}/approvals/req_test_1", sid),
            &[("Authorization", &auth_hdr)],
            Some(r#"{"decision":"allow_always"}"#),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(resp["decision"], "allow_once", "Server must clamp allow_always -> allow_once");
        assert_eq!(resp["was_clamped"], true);

        // 2. Fail-closed .mcp.json: capabilities reports mcp_blocked=true before approval, false after
        let pid = gravity_remote_core::config::project_id_for_path(
            &std::fs::canonicalize(&tmp)
                .map(|p| gravity_remote_core::win::clean_windows_path(&p))
                .unwrap_or_else(|_| tmp.clone()),
        );
        let (code, _, caps1) = raw_http_request(
            addr,
            "GET",
            &format!("/api/projects/{}/capabilities", pid),
            &[("Authorization", &auth_hdr)],
            None,
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(caps1["mcp_blocked"], true);

        let (code, _, appr_mcp) = raw_http_request(
            addr,
            "POST",
            &format!("/api/projects/{}/mcp/approve", pid),
            &[("Authorization", &auth_hdr)],
            Some("{}"),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(appr_mcp["approved"], true);

        let (code, _, caps2) = raw_http_request(
            addr,
            "GET",
            &format!("/api/projects/{}/capabilities", pid),
            &[("Authorization", &auth_hdr)],
            None,
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(caps2["mcp_blocked"], false);

        srv.abort();
        let _ = std::fs::remove_dir_all(&tmp);
    }
}
