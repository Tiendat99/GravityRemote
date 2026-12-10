//! Embedded Iroh QUIC/TLS 1.3 remote tunnel (`gravity-remote/tunnel/1` & `gravity-remote/pair/1`).
//! Runs 100% in-process inside `GravityRemoteAgent.exe` (zero child processes, zero console windows),
//! enforces default-deny Ed25519 allowlist at QUIC handshake (`EndpointHooks::after_handshake`),
//! and bridges QUIC bi-streams directly into the Axum `Router` (HTTP/1.1 + WebSocket upgrades).

use std::collections::HashMap;
use std::net::SocketAddr;
use std::str::FromStr;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use axum::body::Body;
use axum::extract::ConnectInfo;
use axum::http::{Request, Response, StatusCode};
use axum::Router;
use hyper::body::Incoming as HyperIncoming;
use hyper::service::service_fn;
use hyper_util::rt::{TokioExecutor, TokioIo};
use hyper_util::server::conn::auto::Builder as AutoHttpBuilder;
use iroh::endpoint::{
    AfterHandshakeOutcome, Connection, EndpointHooks, PortmapperConfig, RecvStream, SendStream,
    WeakConnectionHandle,
};
use iroh::protocol::{AcceptError, ProtocolHandler, Router as IrohRouter};
use iroh::{Endpoint, RelayMap, RelayMode, RelayUrl, SecretKey};
use serde_json::json;
use tower::ServiceExt;

use gravity_remote_core::config::RemoteConfig;
use gravity_remote_core::dpapi::encode_base32_lower_nopad;
use gravity_remote_core::win::run_hidden_powershell;

use crate::server::security::PeerTransportContext;
use crate::server::{build_router, AppState};

pub const ALPN_TUNNEL: &[u8] = b"gravity-remote/tunnel/1";
pub const ALPN_PAIR: &[u8] = b"gravity-remote/pair/1";

const TOAST_COOLDOWN: Duration = Duration::from_secs(300);

#[derive(Debug, Clone)]
struct TrackedConn {
    peer_hex: String,
    peer_b32: String,
    handle: WeakConnectionHandle,
}

struct TunnelAllowHook {
    state: AppState,
}

impl std::fmt::Debug for TunnelAllowHook {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("TunnelAllowHook").finish()
    }
}

impl EndpointHooks for TunnelAllowHook {
    async fn after_handshake<'a>(&'a self, conn: &'a Connection) -> AfterHandshakeOutcome {
        if self.state.remote_paused.load(Ordering::Relaxed) {
            return AfterHandshakeOutcome::Reject {
                error_code: 403u32.into(),
                reason: b"remote_paused".to_vec(),
            };
        }

        let alpn = conn.alpn();
        let peer_id = conn.remote_id();
        let peer_hex = peer_id.to_string();
        let peer_b32 = encode_base32_lower_nopad(peer_id.as_bytes());

        if alpn == ALPN_PAIR {
            let snap = self.state.auth.pairing_status();
            if snap.window_open && !snap.circuit_breaker_active {
                return AfterHandshakeOutcome::Accept;
            }
            self.state.audit.record(
                "iroh_pair_handshake_denied",
                Some(&peer_b32),
                json!({ "window_open": snap.window_open, "breaker": snap.circuit_breaker_active }),
            );
            return AfterHandshakeOutcome::Reject {
                error_code: 403u32.into(),
                reason: b"pairing_closed".to_vec(),
            };
        }

        if alpn == ALPN_TUNNEL {
            if self.state.auth.is_endpoint_id_allowed(&peer_hex, &peer_b32) {
                return AfterHandshakeOutcome::Accept;
            }
            self.state.audit.record(
                "iroh_tunnel_handshake_denied",
                Some(&peer_b32),
                json!({ "reason": "unknown_mobile_node_id" }),
            );
            return AfterHandshakeOutcome::Reject {
                error_code: 403u32.into(),
                reason: b"forbidden".to_vec(),
            };
        }

        AfterHandshakeOutcome::Reject {
            error_code: 403u32.into(),
            reason: b"unsupported_alpn".to_vec(),
        }
    }
}

#[derive(Clone)]
struct TunnelProtocolHandler {
    state: AppState,
    axum_router: Router,
    active_conns: Arc<Mutex<Vec<TrackedConn>>>,
    toast_timestamps: Arc<Mutex<HashMap<String, Instant>>>,
}

impl std::fmt::Debug for TunnelProtocolHandler {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("TunnelProtocolHandler").finish()
    }
}

impl TunnelProtocolHandler {
    fn maybe_notify_connect(&self, peer_b32: &str) {
        if !self.state.persist_state || self.state.sessions.is_gaming_mode() {
            return;
        }
        let cfg = self.state.config_snapshot();
        if !cfg.remote.notify_on_remote_connect {
            return;
        }
        let should_notify = {
            let mut map = self.toast_timestamps.lock().unwrap();
            let now = Instant::now();
            match map.get(peer_b32) {
                Some(&prev) if now.duration_since(prev) < TOAST_COOLDOWN => false,
                _ => {
                    map.insert(peer_b32.to_string(), now);
                    true
                }
            }
        };
        if !should_notify {
            return;
        }
        let short_id: String = peer_b32.chars().take(10).collect();
        let ps = format!(
            "[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null; \
             $xml = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02); \
             $nodes = $xml.GetElementsByTagName('text'); \
             $nodes.Item(0).AppendChild($xml.CreateTextNode('Gravity Remote')) | Out-Null; \
             $nodes.Item(1).AppendChild($xml.CreateTextNode('Remote device connected ({short_id}...)')) | Out-Null; \
             $toast = [Windows.UI.Notifications.ToastNotification]::new($xml); \
             [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('GravityRemote').Show($toast)"
        );
        tokio::spawn(async move {
            let _ = tokio::task::spawn_blocking(move || {
                run_hidden_powershell(&ps, Duration::from_secs(5))
            })
            .await;
        });
    }
}

fn spawn_http_bi_bridge(
    send: SendStream,
    recv: RecvStream,
    router: Router,
    peer_id_str: String,
    pair_only: bool,
) {
    tokio::spawn(async move {
        let io = TokioIo::new(tokio::io::join(recv, send));
        let svc = service_fn(move |req: Request<HyperIncoming>| {
            let router = router.clone();
            let peer_id_str = peer_id_str.clone();
            async move {
                if pair_only {
                    let path = req.uri().path();
                    let allowed_pair_path = path == "/api/pair/v2/hello"
                        || path.starts_with("/api/pair/v2/poll/");
                    if !allowed_pair_path {
                        return Ok::<_, std::convert::Infallible>(
                            Response::builder()
                                .status(StatusCode::FORBIDDEN)
                                .body(Body::from(
                                    r#"{"error":"Only pair/v2 endpoints allowed on pair ALPN"}"#,
                                ))
                                .unwrap(),
                        );
                    }
                }
                let mut axum_req = req.map(Body::new);
                axum_req
                    .extensions_mut()
                    .insert(ConnectInfo(SocketAddr::from(([127, 0, 0, 1], 0))));
                axum_req.extensions_mut().insert(PeerTransportContext {
                    is_remote_mtls: true,
                    peer_node_id: Some(peer_id_str),
                });
                let resp = router.oneshot(axum_req).await;
                Ok::<_, std::convert::Infallible>(
                    resp.unwrap_or_else(|_| {
                        Response::builder()
                            .status(StatusCode::INTERNAL_SERVER_ERROR)
                            .body(Body::empty())
                            .unwrap()
                    }),
                )
            }
        });
        let mut http = AutoHttpBuilder::new(TokioExecutor::new());
        // QUIC single-request streams often FIN the send half right after writing the request;
        // enabling HTTP/1 half_close prevents Hyper from aborting before flushing the response.
        http.http1().half_close(true);
        if let Err(err) = http.serve_connection_with_upgrades(io, svc).await {
            eprintln!("[remote_tunnel] HTTP bridge error: {err}");
        }
    });
}

impl ProtocolHandler for TunnelProtocolHandler {
    async fn accept(&self, conn: Connection) -> Result<(), AcceptError> {
        let peer_id = conn.remote_id();
        let peer_hex = peer_id.to_string();
        let peer_b32 = encode_base32_lower_nopad(peer_id.as_bytes());

        // Double-check allowlist inside accept() as defense-in-depth
        if self.state.remote_paused.load(Ordering::Relaxed)
            || !self.state.auth.is_endpoint_id_allowed(&peer_hex, &peer_b32)
        {
            conn.close(403u32.into(), b"forbidden");
            return Err(AcceptError::from_err(std::io::Error::new(
                std::io::ErrorKind::PermissionDenied,
                "forbidden",
            )));
        }

        {
            let mut conns = self.active_conns.lock().unwrap();
            conns.retain(|c| c.handle.upgrade().is_some());
            conns.push(TrackedConn {
                peer_hex: peer_hex.clone(),
                peer_b32: peer_b32.clone(),
                handle: conn.weak_handle(),
            });
        }

        self.state.audit.record(
            "iroh_tunnel_connected",
            Some(&peer_b32),
            json!({ "alpn": "gravity-remote/tunnel/1" }),
        );
        self.maybe_notify_connect(&peer_b32);

        while let Ok((send, recv)) = conn.accept_bi().await {
            spawn_http_bi_bridge(send, recv, self.axum_router.clone(), peer_b32.clone(), false);
        }

        Ok(())
    }
}

#[derive(Clone)]
struct PairProtocolHandler {
    state: AppState,
    axum_router: Router,
    active_conns: Arc<Mutex<Vec<TrackedConn>>>,
}

impl std::fmt::Debug for PairProtocolHandler {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("PairProtocolHandler").finish()
    }
}

impl ProtocolHandler for PairProtocolHandler {
    async fn accept(&self, conn: Connection) -> Result<(), AcceptError> {
        let snap = self.state.auth.pairing_status();
        if !snap.window_open || snap.circuit_breaker_active || self.state.remote_paused.load(Ordering::Relaxed) {
            conn.close(403u32.into(), b"pairing_closed");
            return Err(AcceptError::from_err(std::io::Error::new(
                std::io::ErrorKind::PermissionDenied,
                "pairing_closed",
            )));
        }

        let peer_id = conn.remote_id();
        let peer_hex = peer_id.to_string();
        let peer_b32 = encode_base32_lower_nopad(peer_id.as_bytes());
        {
            let mut conns = self.active_conns.lock().unwrap();
            conns.retain(|c| c.handle.upgrade().is_some());
            conns.push(TrackedConn {
                peer_hex,
                peer_b32: peer_b32.clone(),
                handle: conn.weak_handle(),
            });
        }

        while let Ok((send, recv)) = conn.accept_bi().await {
            spawn_http_bi_bridge(send, recv, self.axum_router.clone(), peer_b32.clone(), true);
        }

        Ok(())
    }
}

pub fn build_relay_mode(cfg: &RemoteConfig) -> RelayMode {
    match cfg.relay_mode.trim().to_ascii_lowercase().as_str() {
        "disabled" | "none" | "off" => RelayMode::Disabled,
        "custom" => {
            if let Some(ref raw) = cfg.custom_relay_url {
                let trimmed = raw.trim();
                if trimmed.starts_with("https://") {
                    if let Ok(rurl) = RelayUrl::from_str(trimmed) {
                        return RelayMode::Custom(RelayMap::from(rurl));
                    }
                }
            }
            RelayMode::Default
        }
        _ => RelayMode::Default,
    }
}

#[derive(Clone)]
pub struct RemoteTunnelHandle {
    endpoint: Endpoint,
    router: IrohRouter,
    active_conns: Arc<Mutex<Vec<TrackedConn>>>,
}

impl RemoteTunnelHandle {
    /// Spawns an in-process Embedded Iroh endpoint & protocol router bound to `state`.
    pub async fn spawn(state: AppState) -> Result<Self, String> {
        let cfg = state.config_snapshot();
        let seed = state.auth.pc_identity_seed_bytes();
        let secret_key = SecretKey::from_bytes(&seed);
        let relay_mode = build_relay_mode(&cfg.remote);

        let mut builder = Endpoint::builder(iroh::endpoint::presets::N0)
            .secret_key(secret_key)
            .relay_mode(relay_mode)
            .portmapper_config(PortmapperConfig::Disabled)
            .hooks(TunnelAllowHook {
                state: state.clone(),
            });

        if matches!(build_relay_mode(&cfg.remote), RelayMode::Disabled) {
            builder = builder.clear_address_lookup();
        }

        let endpoint = builder
            .bind()
            .await
            .map_err(|e| format!("Failed binding Iroh endpoint: {e}"))?;

        let axum_router = build_router(state.clone());
        let active_conns: Arc<Mutex<Vec<TrackedConn>>> = Arc::new(Mutex::new(Vec::new()));
        let tunnel_handler = TunnelProtocolHandler {
            state: state.clone(),
            axum_router: axum_router.clone(),
            active_conns: Arc::clone(&active_conns),
            toast_timestamps: Arc::new(Mutex::new(HashMap::new())),
        };
        let pair_handler = PairProtocolHandler {
            state: state.clone(),
            axum_router,
            active_conns: Arc::clone(&active_conns),
        };

        let iroh_router = IrohRouter::builder(endpoint.clone())
            .accept(ALPN_TUNNEL, tunnel_handler)
            .accept(ALPN_PAIR, pair_handler)
            .spawn();

        let handle = Self {
            endpoint,
            router: iroh_router,
            active_conns,
        };
        state.attach_remote_tunnel(handle.clone());
        Ok(handle)
    }

    pub fn node_id_base32(&self) -> String {
        encode_base32_lower_nopad(self.endpoint.id().as_bytes())
    }

    pub fn node_id_hex(&self) -> String {
        self.endpoint.id().to_string()
    }

    pub fn endpoint_addr(&self) -> iroh::EndpointAddr {
        self.endpoint.addr()
    }

    pub fn active_peer_count(&self) -> usize {
        let mut conns = self.active_conns.lock().unwrap();
        conns.retain(|c| c.handle.upgrade().is_some());
        conns.len()
    }

    /// Immediately terminates all active QUIC connections belonging to `peer_node_id` (< 1s, EC-68).
    pub fn revoke_peer(&self, peer_node_id: &str) -> usize {
        let mut closed = 0usize;
        let mut conns = self.active_conns.lock().unwrap();
        conns.retain(|c| {
            let matches = c.peer_hex.eq_ignore_ascii_case(peer_node_id)
                || c.peer_b32.eq_ignore_ascii_case(peer_node_id);
            if matches {
                if let Some(strong) = c.handle.upgrade() {
                    strong.close(403u32.into(), b"revoked");
                    closed += 1;
                }
                false
            } else {
                c.handle.upgrade().is_some()
            }
        });
        closed
    }

    /// Immediately terminates every active remote QUIC connection (Kill-Switch Pause / Revoke All, EC-68).
    pub fn close_all_connections(&self, reason: &[u8]) -> usize {
        let mut closed = 0usize;
        let mut conns = self.active_conns.lock().unwrap();
        for c in conns.drain(..) {
            if let Some(strong) = c.handle.upgrade() {
                strong.close(403u32.into(), reason);
                closed += 1;
            }
        }
        closed
    }

    pub async fn shutdown(&self) {
        self.close_all_connections(b"shutdown");
        let _ = self.router.shutdown().await;
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gravity_remote_core::config::BridgeConfig;

    #[tokio::test]
    async fn test_ec64_ec68_ec75_iroh_default_deny_axum_bridge_and_instant_revoke() {
        let cfg = BridgeConfig {
            pairing_pin: "884422".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            remote: RemoteConfig {
                enabled: true,
                allow_lan: false,
                relay_mode: "disabled".to_string(),
                custom_relay_url: None,
                notify_on_remote_connect: false,
                remote_paused: false,
            },
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let tunnel = RemoteTunnelHandle::spawn(state.clone())
            .await
            .expect("spawn PC Iroh tunnel");
        let pc_addr = tunnel.endpoint_addr();

        // 1. EC-64: Rogue mobile endpoint (not in allowlist) MUST be rejected at QUIC handshake (0 HTTP requests)
        let rogue_ep = Endpoint::builder(iroh::endpoint::presets::Minimal)
            .relay_mode(RelayMode::Disabled)
            .portmapper_config(PortmapperConfig::Disabled)
            .bind()
            .await
            .unwrap();
        let rogue_res = rogue_ep.connect(pc_addr.clone(), ALPN_TUNNEL).await;
        if let Ok(conn) = rogue_res {
            let reason = conn.closed().await;
            let s = format!("{reason:?}");
            assert!(
                s.contains("403") || s.contains("forbidden") || s.contains("Closed"),
                "Unexpected connection outcome for rogue peer: {s}"
            );
        }
        rogue_ep.close().await;

        // 2. Pair a legitimate mobile node via Pair v2 -> allowlisted
        let mobile_sk = SecretKey::generate();
        let mobile_nid = encode_base32_lower_nopad(mobile_sk.public().as_bytes());
        let win = state.auth.open_pairing_window(None, None, "TestPC").unwrap();
        let sec_b64 = win
            .uri
            .split('&')
            .find_map(|kv| kv.strip_prefix("sec="))
            .unwrap();
        let secret = base64::Engine::decode(
            &base64::engine::general_purpose::URL_SAFE_NO_PAD,
            sec_b64,
        )
        .unwrap();
        let proof = crate::auth::AuthManager::compute_pair_v2_proof(
            &secret,
            &win.pc_node_id,
            &mobile_nid,
        );
        let ch = state
            .auth
            .submit_pair_v2_hello("iroh", &mobile_nid, &proof, Some("TestAndroid"))
            .unwrap();
        let issued = state.auth.confirm_pair_v2(&ch.challenge_id).unwrap();

        // 3. Allowed mobile endpoint connects over Iroh ALPN_TUNNEL and calls Axum HTTP
        let mobile_ep = Endpoint::builder(iroh::endpoint::presets::Minimal)
            .secret_key(mobile_sk)
            .relay_mode(RelayMode::Disabled)
            .portmapper_config(PortmapperConfig::Disabled)
            .bind()
            .await
            .unwrap();
        let conn = mobile_ep
            .connect(pc_addr.clone(), ALPN_TUNNEL)
            .await
            .expect("allowlisted peer connects");

        // Unauthenticated remote /api/health returns redacted {"status":"ok"} (EC-72)
        let (mut send, mut recv) = conn.open_bi().await.unwrap();
        send.write_all(b"GET /api/health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
            .await
            .unwrap();
        send.finish().unwrap();
        let raw_unauth = String::from_utf8_lossy(&recv.read_to_end(16_384).await.unwrap()).to_string();
        assert!(raw_unauth.contains("200 OK"), "{raw_unauth}");
        assert!(raw_unauth.contains(r#""status":"ok""#), "{raw_unauth}");
        assert!(!raw_unauth.contains("mac_addresses"), "Remote unauth health must be redacted");

        // Authenticated remote /api/security/status returns full status
        let (mut send2, mut recv2) = conn.open_bi().await.unwrap();
        let auth_req = format!(
            "GET /api/security/status HTTP/1.1\r\nHost: 127.0.0.1\r\nAuthorization: Bearer {}\r\nConnection: close\r\n\r\n",
            issued.access_token
        );
        send2.write_all(auth_req.as_bytes()).await.unwrap();
        send2.finish().unwrap();
        let raw_auth = String::from_utf8_lossy(&recv2.read_to_end(16_384).await.unwrap()).to_string();
        assert!(raw_auth.contains("200 OK"), "{raw_auth}");
        assert!(raw_auth.contains("pc_node_id"), "{raw_auth}");

        // 4. EC-68: Instant Revoke drops QUIC connection in < 1s
        let started = Instant::now();
        assert!(state.auth.revoke_device(&issued.token_id));
        let closed_count = tunnel.revoke_peer(&mobile_nid);
        assert_eq!(closed_count, 1);
        let closed_reason = tokio::time::timeout(Duration::from_secs(1), conn.closed())
            .await
            .expect("QUIC connection must close in < 1s on revoke");
        assert!(started.elapsed() < Duration::from_secs(1));
        let _ = closed_reason;

        // Reconnect after revoke is immediately rejected
        if let Ok(c2) = mobile_ep.connect(pc_addr, ALPN_TUNNEL).await {
            let r2 = c2.closed().await;
            assert!(format!("{r2:?}").contains("403") || format!("{r2:?}").contains("Closed"));
        }

        mobile_ep.close().await;
        tunnel.shutdown().await;
    }

    #[tokio::test]
    async fn test_ec65_pair_alpn_restricts_paths_and_relay_mode() {
        assert!(matches!(
            build_relay_mode(&RemoteConfig {
                relay_mode: "disabled".to_string(),
                ..Default::default()
            }),
            RelayMode::Disabled
        ));
        assert!(matches!(
            build_relay_mode(&RemoteConfig {
                relay_mode: "custom".to_string(),
                custom_relay_url: Some("https://relay.example.com".to_string()),
                ..Default::default()
            }),
            RelayMode::Custom(_)
        ));
        assert!(matches!(
            build_relay_mode(&RemoteConfig {
                relay_mode: "custom".to_string(),
                custom_relay_url: Some("http://insecure.example.com".to_string()),
                ..Default::default()
            }),
            RelayMode::Default
        ));

        let cfg = BridgeConfig {
            pairing_pin: "884422".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            remote: RemoteConfig {
                enabled: true,
                allow_lan: false,
                relay_mode: "disabled".to_string(),
                custom_relay_url: None,
                notify_on_remote_connect: false,
                remote_paused: false,
            },
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let tunnel = RemoteTunnelHandle::spawn(state.clone()).await.unwrap();
        let pc_addr = tunnel.endpoint_addr();

        // While pairing window is closed, ALPN_PAIR must fail handshake
        let ep = Endpoint::builder(iroh::endpoint::presets::Minimal)
            .relay_mode(RelayMode::Disabled)
            .portmapper_config(PortmapperConfig::Disabled)
            .bind()
            .await
            .unwrap();
        if let Ok(c) = ep.connect(pc_addr.clone(), ALPN_PAIR).await {
            let reason = format!("{:?}", c.closed().await);
            assert!(reason.contains("403") || reason.contains("pairing_closed") || reason.contains("Closed"));
        }

        // Open pairing window -> ALPN_PAIR connects, blocks non-pair routes with 403, allows /api/pair/v2/hello
        let _win = state.auth.open_pairing_window(None, None, "TestPC").unwrap();
        let conn = ep.connect(pc_addr, ALPN_PAIR).await.expect("pair ALPN connects");

        let (mut s1, mut r1) = conn.open_bi().await.unwrap();
        s1.write_all(b"GET /api/health HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n")
            .await
            .unwrap();
        s1.finish().unwrap();
        let resp1 = String::from_utf8_lossy(&r1.read_to_end(8_192).await.unwrap()).to_string();
        assert!(resp1.contains("403 Forbidden"), "{resp1}");

        let (mut s2, mut r2) = conn.open_bi().await.unwrap();
        let hello_body = r#"{"transport":"iroh","mobile_node_id":"test","proof":"00"}"#;
        let req2 = format!(
            "POST /api/pair/v2/hello HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
            hello_body.len(),
            hello_body
        );
        s2.write_all(req2.as_bytes()).await.unwrap();
        s2.finish().unwrap();
        let resp2 = String::from_utf8_lossy(&r2.read_to_end(8_192).await.unwrap()).to_string();
        // Reaches Pair v2 Axum handler (401/403 from invalid proof, NOT generic ALPN path block)
        assert!(resp2.contains("HTTP/1.1 40"), "{resp2}");

        ep.close().await;
        tunnel.shutdown().await;
    }
}
