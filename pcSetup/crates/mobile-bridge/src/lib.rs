//! Android/Mobile Embedded Iroh + Authenticated Local HTTP/WebSocket Proxy (`libgravity_tunnel.so`).
//! Exported via UniFFI 0.33 (`GravityTunnelBridge`).

use std::collections::HashMap;
use std::net::SocketAddr;
use std::str::FromStr;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use iroh::endpoint::{presets, Connection, PortmapperConfig, TransportAddrUsage};
use iroh::{Endpoint, EndpointAddr, EndpointId, RelayMap, RelayMode, RelayUrl, SecretKey};
use rand::rngs::OsRng;
use rand::RngCore;
use serde::Deserialize;
use subtle::ConstantTimeEq;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};
use tokio::runtime::Runtime;
use tokio::sync::oneshot;

uniffi::setup_scaffolding!();

pub const ALPN_TUNNEL: &[u8] = b"gravity-remote/tunnel/1";
pub const ALPN_PAIR: &[u8] = b"gravity-remote/pair/1";
pub const LOCAL_SECRET_HEADER: &str = "X-Gravity-Local-Secret";

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum BridgeError {
    #[error("Invalid seed: expected 32 bytes")]
    InvalidSeed,
    #[error("Invalid node id: {msg}")]
    InvalidNodeId { msg: String },
    #[error("Invalid relay URL: {msg}")]
    InvalidRelayUrl { msg: String },
    #[error("Bridge is not started")]
    NotStarted,
    #[error("Connection error: {msg}")]
    ConnectionFailed { msg: String },
    #[error("IO error: {msg}")]
    IoFailed { msg: String },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum PeerTransportKind {
    DirectP2p,
    Relay,
    Connecting,
    Disconnected,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct LocalProxyInfo {
    pub port: u16,
    pub local_secret_hex: String,
    pub pc_node_id: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PeerStatus {
    pub node_id: String,
    pub connected: bool,
    pub transport: PeerTransportKind,
    pub rtt_ms: Option<u64>,
    pub relay_url: Option<String>,
    pub last_error: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PairHelloResult {
    pub status: String,
    pub challenge_id: String,
    pub sas: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct PairPollResult {
    pub status: String,
    pub sas: String,
    pub access_token: Option<String>,
    pub refresh_token: Option<String>,
    pub expires_at: Option<String>,
    pub token_id: Option<String>,
    pub scopes: Vec<String>,
}

struct ActiveLocalProxy {
    port: u16,
    local_secret_hex: String,
    shutdown_tx: Option<oneshot::Sender<()>>,
    active_conn: Arc<tokio::sync::Mutex<Option<Connection>>>,
    last_error: Arc<Mutex<Option<String>>>,
}

struct BridgeRuntimeState {
    endpoint: Endpoint,
    mobile_node_id_b32: String,
    proxies: HashMap<String, ActiveLocalProxy>,
}

#[derive(uniffi::Object)]
pub struct GravityTunnelBridge {
    rt: Runtime,
    inner: Arc<Mutex<Option<BridgeRuntimeState>>>,
}

impl Default for GravityTunnelBridge {
    fn default() -> Self {
        Self::new()
    }
}

#[uniffi::export]
impl GravityTunnelBridge {
    #[uniffi::constructor]
    pub fn new() -> Self {
        let rt = tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .worker_threads(2)
            .build()
            .expect("tokio runtime for gravity_tunnel");
        Self {
            rt,
            inner: Arc::new(Mutex::new(None)),
        }
    }

    /// Starts the embedded Iroh endpoint with a 32-byte Ed25519 seed (unwrapped from Android Keystore).
    /// Returns the mobile endpoint's lowercase base32 `node_id`.
    pub fn start(
        &self,
        seed32: Vec<u8>,
        custom_relay_url: Option<String>,
    ) -> Result<String, BridgeError> {
        self.start_with_relay_mode(seed32, custom_relay_url, false)
    }

    pub fn stop(&self) {
        let prev = self.inner.lock().unwrap().take();
        if let Some(mut st) = prev {
            for (_, mut proxy) in st.proxies.drain() {
                if let Some(tx) = proxy.shutdown_tx.take() {
                    let _ = tx.send(());
                }
            }
            self.rt.block_on(async move {
                st.endpoint.close().await;
            });
        }
    }

    pub fn mobile_node_id(&self) -> Option<String> {
        self.inner
            .lock()
            .unwrap()
            .as_ref()
            .map(|s| s.mobile_node_id_b32.clone())
    }

    /// Sends `POST /api/pair/v2/hello` to the PC over `ALPN_PAIR` (`gravity-remote/pair/1`).
    pub fn pair_hello(
        &self,
        pc_node_id: String,
        proof_hex: String,
        device_name: String,
        direct_addrs: Vec<String>,
        relay_url: Option<String>,
    ) -> Result<PairHelloResult, BridgeError> {
        let endpoint = self.clone_endpoint()?;
        let addr = build_endpoint_addr(&pc_node_id, &direct_addrs, relay_url.as_deref())?;
        let payload = serde_json::json!({
            "mobile_node_id": self.mobile_node_id().unwrap_or_default(),
            "proof": proof_hex,
            "device_name": device_name,
        })
        .to_string();

        let resp_body = self.rt.block_on(async move {
            let conn = tokio::time::timeout(
                Duration::from_secs(15),
                endpoint.connect(addr, ALPN_PAIR),
            )
            .await
            .map_err(|_| BridgeError::ConnectionFailed {
                msg: "Pairing connect timed out".to_string(),
            })?
            .map_err(|e| BridgeError::ConnectionFailed {
                msg: format!("Pairing QUIC connect failed: {e}"),
            })?;
            let out = send_http_json_over_quic(
                &conn,
                "POST",
                "/api/pair/v2/hello",
                Some(&payload),
            )
            .await;
            conn.close(0u32.into(), b"pair_hello_done");
            out
        })?;

        #[derive(Deserialize)]
        struct Resp {
            #[serde(default)]
            status: String,
            #[serde(default)]
            challenge_id: String,
            #[serde(default)]
            sas: String,
            #[serde(default)]
            error: Option<String>,
        }
        let parsed: Resp = serde_json::from_str(&resp_body).map_err(|e| BridgeError::IoFailed {
            msg: format!("Invalid pair_hello JSON: {e}"),
        })?;
        if let Some(err) = parsed.error {
            return Err(BridgeError::ConnectionFailed { msg: err });
        }
        Ok(PairHelloResult {
            status: parsed.status,
            challenge_id: parsed.challenge_id,
            sas: parsed.sas,
        })
    }

    /// Polls `GET /api/pair/v2/poll/{challenge_id}` over `ALPN_PAIR`.
    pub fn pair_poll(
        &self,
        pc_node_id: String,
        challenge_id: String,
        direct_addrs: Vec<String>,
        relay_url: Option<String>,
    ) -> Result<PairPollResult, BridgeError> {
        let endpoint = self.clone_endpoint()?;
        let addr = build_endpoint_addr(&pc_node_id, &direct_addrs, relay_url.as_deref())?;
        let path = format!("/api/pair/v2/poll/{}", challenge_id.trim());

        let resp_body = self.rt.block_on(async move {
            let conn = tokio::time::timeout(
                Duration::from_secs(15),
                endpoint.connect(addr, ALPN_PAIR),
            )
            .await
            .map_err(|_| BridgeError::ConnectionFailed {
                msg: "Pair poll connect timed out".to_string(),
            })?
            .map_err(|e| BridgeError::ConnectionFailed {
                msg: format!("Pair poll QUIC connect failed: {e}"),
            })?;
            let out = send_http_json_over_quic(&conn, "GET", &path, None).await;
            conn.close(0u32.into(), b"pair_poll_done");
            out
        })?;

        #[derive(Deserialize)]
        struct PollResp {
            #[serde(default)]
            status: String,
            #[serde(default)]
            sas: String,
            #[serde(default)]
            access_token: Option<String>,
            #[serde(default)]
            refresh_token: Option<String>,
            #[serde(default)]
            expires_at: Option<String>,
            #[serde(default)]
            token_id: Option<String>,
            #[serde(default)]
            scopes: Vec<String>,
            #[serde(default)]
            error: Option<String>,
        }
        let parsed: PollResp =
            serde_json::from_str(&resp_body).map_err(|e| BridgeError::IoFailed {
                msg: format!("Invalid pair_poll JSON: {e}"),
            })?;
        if let Some(err) = parsed.error {
            return Err(BridgeError::ConnectionFailed { msg: err });
        }
        Ok(PairPollResult {
            status: parsed.status,
            sas: parsed.sas,
            access_token: parsed.access_token,
            refresh_token: parsed.refresh_token,
            expires_at: parsed.expires_at,
            token_id: parsed.token_id,
            scopes: parsed.scopes,
        })
    }

    /// Opens an authenticated loopback TCP proxy (`127.0.0.1:<ephemeral>`) forwarding HTTP & WS
    /// traffic to `pc_node_id` over Embedded Iroh (`gravity-remote/tunnel/1`).
    /// Any local connection missing or failing `X-Gravity-Local-Secret` is immediately TCP-reset (`RST`).
    pub fn open_local_proxy_for_pc(
        &self,
        pc_node_id: String,
        direct_addrs: Vec<String>,
        relay_url: Option<String>,
    ) -> Result<LocalProxyInfo, BridgeError> {
        let key = pc_node_id.trim().to_ascii_lowercase();
        {
            let guard = self.inner.lock().unwrap();
            let Some(st) = guard.as_ref() else {
                return Err(BridgeError::NotStarted);
            };
            if let Some(existing) = st.proxies.get(&key) {
                return Ok(LocalProxyInfo {
                    port: existing.port,
                    local_secret_hex: existing.local_secret_hex.clone(),
                    pc_node_id: key,
                });
            }
        }

        let endpoint = self.clone_endpoint()?;
        let target_addr = build_endpoint_addr(&key, &direct_addrs, relay_url.as_deref())?;

        let mut secret_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut secret_bytes);
        let local_secret_hex = hex::encode(secret_bytes);

        let listener = self
            .rt
            .block_on(async { TcpListener::bind("127.0.0.1:0").await })
            .map_err(|e| BridgeError::IoFailed {
                msg: format!("Failed binding local proxy: {e}"),
            })?;
        let port = listener
            .local_addr()
            .map_err(|e| BridgeError::IoFailed {
                msg: format!("Local proxy addr error: {e}"),
            })?
            .port();

        let (shutdown_tx, mut shutdown_rx) = oneshot::channel::<()>();
        let active_conn: Arc<tokio::sync::Mutex<Option<Connection>>> =
            Arc::new(tokio::sync::Mutex::new(None));
        let last_error: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));

        let secret_for_loop = local_secret_hex.clone();
        let conn_slot = Arc::clone(&active_conn);
        let err_slot = Arc::clone(&last_error);

        self.rt.spawn(async move {
            loop {
                tokio::select! {
                    _ = &mut shutdown_rx => {
                        let mut cg = conn_slot.lock().await;
                        if let Some(c) = cg.take() {
                            c.close(0u32.into(), b"proxy_closed");
                        }
                        break;
                    }
                    accepted = listener.accept() => {
                        match accepted {
                            Ok((tcp, _)) => {
                                let ep = endpoint.clone();
                                let addr = target_addr.clone();
                                let sec = secret_for_loop.clone();
                                let slot = Arc::clone(&conn_slot);
                                let eslot = Arc::clone(&err_slot);
                                tokio::spawn(async move {
                                    handle_local_proxy_client(tcp, ep, addr, &sec, slot, eslot).await;
                                });
                            }
                            Err(_) => break,
                        }
                    }
                }
            }
        });

        let mut guard = self.inner.lock().unwrap();
        let Some(st) = guard.as_mut() else {
            let _ = shutdown_tx.send(());
            return Err(BridgeError::NotStarted);
        };
        st.proxies.insert(
            key.clone(),
            ActiveLocalProxy {
                port,
                local_secret_hex: local_secret_hex.clone(),
                shutdown_tx: Some(shutdown_tx),
                active_conn,
                last_error,
            },
        );

        Ok(LocalProxyInfo {
            port,
            local_secret_hex,
            pc_node_id: key,
        })
    }

    pub fn close_local_proxy(&self, pc_node_id: String) {
        let key = pc_node_id.trim().to_ascii_lowercase();
        let mut guard = self.inner.lock().unwrap();
        if let Some(st) = guard.as_mut() {
            if let Some(mut proxy) = st.proxies.remove(&key) {
                if let Some(tx) = proxy.shutdown_tx.take() {
                    let _ = tx.send(());
                }
            }
        }
    }

    pub fn get_peer_status(&self, pc_node_id: String) -> PeerStatus {
        let key = pc_node_id.trim().to_ascii_lowercase();
        let (endpoint, conn_slot, last_err) = {
            let guard = self.inner.lock().unwrap();
            let Some(st) = guard.as_ref() else {
                return PeerStatus {
                    node_id: key,
                    connected: false,
                    transport: PeerTransportKind::Disconnected,
                    rtt_ms: None,
                    relay_url: None,
                    last_error: Some("Bridge not started".to_string()),
                };
            };
            let proxy = st.proxies.get(&key);
            (
                st.endpoint.clone(),
                proxy.map(|p| Arc::clone(&p.active_conn)),
                proxy.and_then(|p| p.last_error.lock().unwrap().clone()),
            )
        };

        let Ok(eid) = parse_endpoint_id(&key) else {
            return PeerStatus {
                node_id: key,
                connected: false,
                transport: PeerTransportKind::Disconnected,
                rtt_ms: None,
                relay_url: None,
                last_error: Some("Invalid pc_node_id".to_string()),
            };
        };

        self.rt.block_on(async move {
            let conn_snapshot = if let Some(slot) = conn_slot {
                let g = slot.lock().await;
                g.clone().filter(|c| c.close_reason().is_none())
            } else {
                None
            };
            let conn_alive = conn_snapshot.is_some();

            let info = endpoint.remote_info(eid).await;
            let (transport, rtt_ms, relay_url) = if let Some(ri) = info {
                let mut has_active_ip = false;
                let mut has_active_relay = false;
                let mut active_relay: Option<String> = None;
                for addr_info in ri.addrs() {
                    let is_active = matches!(addr_info.usage(), TransportAddrUsage::Active);
                    if addr_info.addr().is_ip() {
                        if is_active {
                            has_active_ip = true;
                        }
                    } else if let iroh::TransportAddr::Relay(ref u) = addr_info.addr() {
                        if active_relay.is_none() || is_active {
                            active_relay = Some(u.to_string());
                        }
                        if is_active {
                            has_active_relay = true;
                        }
                    }
                }
                let rtt = conn_snapshot
                    .as_ref()
                    .and_then(|c| c.paths().iter().find_map(|p| c.rtt(p.id())))
                    .map(|d| d.as_millis() as u64);
                if has_active_ip {
                    (PeerTransportKind::DirectP2p, rtt, active_relay)
                } else if has_active_relay || active_relay.is_some() {
                    (PeerTransportKind::Relay, rtt, active_relay)
                } else if conn_alive {
                    (PeerTransportKind::Connecting, rtt, None)
                } else {
                    (PeerTransportKind::Disconnected, None, None)
                }
            } else if conn_alive {
                (PeerTransportKind::Connecting, None, None)
            } else {
                (PeerTransportKind::Disconnected, None, None)
            };

            PeerStatus {
                node_id: key,
                connected: conn_alive,
                transport,
                rtt_ms,
                relay_url,
                last_error: last_err,
            }
        })
    }

    /// Notifies Iroh that Android's active network changed (Wi-Fi <-> 4G/5G roaming).
    pub fn notify_network_changed(&self) {
        if let Ok(ep) = self.clone_endpoint() {
            self.rt.spawn(async move {
                ep.network_change().await;
            });
        }
    }
}

impl GravityTunnelBridge {
    /// Internal helper allowing tests to disable public relay/DNS lookup cleanly.
    pub fn start_with_relay_mode(
        &self,
        seed32: Vec<u8>,
        custom_relay_url: Option<String>,
        disable_relays: bool,
    ) -> Result<String, BridgeError> {
        let arr: [u8; 32] = seed32
            .try_into()
            .map_err(|_| BridgeError::InvalidSeed)?;
        let secret_key = SecretKey::from_bytes(&arr);

        let relay_mode = if disable_relays {
            RelayMode::Disabled
        } else if let Some(ref raw) = custom_relay_url {
            let trimmed = raw.trim();
            if trimmed.is_empty() {
                RelayMode::Default
            } else if !trimmed.starts_with("https://") {
                return Err(BridgeError::InvalidRelayUrl {
                    msg: "Custom relay URL must use https://".to_string(),
                });
            } else {
                let rurl = RelayUrl::from_str(trimmed).map_err(|e| BridgeError::InvalidRelayUrl {
                    msg: format!("{e}"),
                })?;
                RelayMode::Custom(RelayMap::from(rurl))
            }
        } else {
            RelayMode::Default
        };

        let endpoint = self.rt.block_on(async move {
            let mut builder = if disable_relays {
                Endpoint::builder(presets::Minimal).clear_address_lookup()
            } else {
                Endpoint::builder(presets::N0)
            };
            builder = builder
                .secret_key(secret_key)
                .relay_mode(relay_mode)
                .portmapper_config(PortmapperConfig::Disabled);
            builder
                .bind()
                .await
                .map_err(|e| BridgeError::ConnectionFailed {
                    msg: format!("Failed binding Iroh endpoint: {e}"),
                })
        })?;

        let mobile_node_id_b32 = encode_base32_lower(endpoint.id().as_bytes());
        let prev = self.inner.lock().unwrap().replace(BridgeRuntimeState {
            endpoint,
            mobile_node_id_b32: mobile_node_id_b32.clone(),
            proxies: HashMap::new(),
        });
        if let Some(mut old) = prev {
            for (_, mut p) in old.proxies.drain() {
                if let Some(tx) = p.shutdown_tx.take() {
                    let _ = tx.send(());
                }
            }
            self.rt.block_on(async move {
                old.endpoint.close().await;
            });
        }
        Ok(mobile_node_id_b32)
    }

    fn clone_endpoint(&self) -> Result<Endpoint, BridgeError> {
        self.inner
            .lock()
            .unwrap()
            .as_ref()
            .map(|s| s.endpoint.clone())
            .ok_or(BridgeError::NotStarted)
    }
}

impl Drop for GravityTunnelBridge {
    fn drop(&mut self) {
        self.stop();
    }
}

fn reset_tcp_immediately(tcp: TcpStream) {
    drop(tcp);
}

async fn get_or_connect_tunnel(
    endpoint: &Endpoint,
    addr: &EndpointAddr,
    conn_slot: &tokio::sync::Mutex<Option<Connection>>,
    err_slot: &Mutex<Option<String>>,
) -> Result<Connection, String> {
    let mut guard = conn_slot.lock().await;
    if let Some(ref existing) = *guard {
        if existing.close_reason().is_none() {
            return Ok(existing.clone());
        }
    }
    let conn = tokio::time::timeout(Duration::from_secs(15), endpoint.connect(addr.clone(), ALPN_TUNNEL))
        .await
        .map_err(|_| "Iroh tunnel connect timed out".to_string())?
        .map_err(|e| format!("Iroh tunnel connect failed: {e}"))?;
    *err_slot.lock().unwrap() = None;
    *guard = Some(conn.clone());
    Ok(conn)
}

async fn handle_local_proxy_client(
    mut tcp: TcpStream,
    endpoint: Endpoint,
    target_addr: EndpointAddr,
    expected_secret_hex: &str,
    conn_slot: Arc<tokio::sync::Mutex<Option<Connection>>>,
    err_slot: Arc<Mutex<Option<String>>>,
) {
    let mut buf = Vec::with_capacity(4096);
    let mut tmp = [0u8; 2048];

    let read_res = tokio::time::timeout(Duration::from_secs(5), async {
        loop {
            let n = tcp.read(&mut tmp).await.map_err(|_| ())?;
            if n == 0 {
                return Err(());
            }
            buf.extend_from_slice(&tmp[..n]);
            if let Some(pos) = find_http_header_end(&buf) {
                return Ok(pos);
            }
            if buf.len() > 32 * 1024 {
                return Err(());
            }
        }
    })
    .await;

    let hdr_end = match read_res {
        Ok(Ok(pos)) => pos,
        _ => {
            reset_tcp_immediately(tcp);
            return;
        }
    };
    let header_bytes = &buf[..hdr_end];
    let remainder = &buf[hdr_end..];

    let Some(sanitized_headers) = validate_and_strip_local_secret(header_bytes, expected_secret_hex)
    else {
        // EC-66: Missing or wrong X-Gravity-Local-Secret -> immediate TCP RST, 0 bytes forwarded!
        reset_tcp_immediately(tcp);
        return;
    };

    let conn = match get_or_connect_tunnel(&endpoint, &target_addr, &conn_slot, &err_slot).await {
        Ok(c) => c,
        Err(e) => {
            *err_slot.lock().unwrap() = Some(e);
            reset_tcp_immediately(tcp);
            return;
        }
    };

    let bi = match conn.open_bi().await {
        Ok(pair) => pair,
        Err(_) => {
            // Re-establish once if stale cached QUIC connection closed
            *conn_slot.lock().await = None;
            match get_or_connect_tunnel(&endpoint, &target_addr, &conn_slot, &err_slot).await {
                Ok(c2) => match c2.open_bi().await {
                    Ok(pair) => pair,
                    Err(e2) => {
                        *err_slot.lock().unwrap() = Some(format!("open_bi failed: {e2}"));
                        reset_tcp_immediately(tcp);
                        return;
                    }
                },
                Err(e2) => {
                    *err_slot.lock().unwrap() = Some(e2);
                    reset_tcp_immediately(tcp);
                    return;
                }
            }
        }
    };

    let (mut quic_send, mut quic_recv) = bi;
    if quic_send.write_all(&sanitized_headers).await.is_err() {
        reset_tcp_immediately(tcp);
        return;
    }
    if !remainder.is_empty() && quic_send.write_all(remainder).await.is_err() {
        reset_tcp_immediately(tcp);
        return;
    }

    let (mut tcp_read, mut tcp_write) = tcp.into_split();
    let c2s = tokio::spawn(async move {
        let _ = tokio::io::copy(&mut tcp_read, &mut quic_send).await;
        let _ = quic_send.finish();
    });
    let s2c = tokio::spawn(async move {
        let _ = tokio::io::copy(&mut quic_recv, &mut tcp_write).await;
        let _ = tcp_write.shutdown().await;
    });
    let _ = tokio::join!(c2s, s2c);
}

fn find_http_header_end(buf: &[u8]) -> Option<usize> {
    buf.windows(4)
        .position(|w| w == b"\r\n\r\n")
        .map(|i| i + 4)
}

/// Validates `X-Gravity-Local-Secret` in constant time (`subtle`), strips it from the HTTP header
/// block, and forces `Connection: close` on non-WebSocket HTTP requests so every request goes
/// through fresh header validation on the local proxy boundary.
pub fn validate_and_strip_local_secret(
    raw_headers: &[u8],
    expected_secret_hex: &str,
) -> Option<Vec<u8>> {
    let text = std::str::from_utf8(raw_headers).ok()?;
    let trimmed_text = text.strip_suffix("\r\n\r\n")?;
    let mut lines = trimmed_text.split("\r\n");
    let request_line = lines.next()?;
    if request_line.is_empty() {
        return None;
    }

    let mut secret_ok = false;
    let mut is_ws_upgrade = false;
    let mut out_lines: Vec<String> = Vec::new();
    out_lines.push(request_line.to_string());

    for line in lines {
        if let Some((name, val)) = line.split_once(':') {
            let name_trim = name.trim();
            let val_trim = val.trim();
            if name_trim.eq_ignore_ascii_case(LOCAL_SECRET_HEADER) {
                let eq = val_trim.len() == expected_secret_hex.len()
                    && bool::from(val_trim.as_bytes().ct_eq(expected_secret_hex.as_bytes()));
                if eq {
                    secret_ok = true;
                }
                continue;
            }
            if name_trim.eq_ignore_ascii_case("upgrade")
                && val_trim.eq_ignore_ascii_case("websocket")
            {
                is_ws_upgrade = true;
            }
            if name_trim.eq_ignore_ascii_case("connection")
                && !val_trim.to_ascii_lowercase().contains("upgrade")
            {
                continue;
            }
            out_lines.push(line.to_string());
        } else {
            out_lines.push(line.to_string());
        }
    }

    if !secret_ok {
        return None;
    }

    if !is_ws_upgrade {
        out_lines.retain(|l| {
            !l.split_once(':')
                .map(|(n, _)| n.trim().eq_ignore_ascii_case("connection"))
                .unwrap_or(false)
        });
        out_lines.push("Connection: close".to_string());
    }

    let mut out = out_lines.join("\r\n").into_bytes();
    out.extend_from_slice(b"\r\n\r\n");
    Some(out)
}

async fn send_http_json_over_quic(
    conn: &Connection,
    method: &str,
    path: &str,
    body_json: Option<&str>,
) -> Result<String, BridgeError> {
    let (mut send, mut recv) = conn.open_bi().await.map_err(|e| BridgeError::IoFailed {
        msg: format!("open_bi failed: {e}"),
    })?;
    let body = body_json.unwrap_or("");
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: iroh.local\r\nConnection: close\r\n"
    );
    if !body.is_empty() {
        req.push_str("Content-Type: application/json\r\n");
        req.push_str(&format!("Content-Length: {}\r\n", body.len()));
    }
    req.push_str("\r\n");
    req.push_str(body);

    send.write_all(req.as_bytes())
        .await
        .map_err(|e| BridgeError::IoFailed {
            msg: format!("QUIC write failed: {e}"),
        })?;
    let _ = send.finish();

    let raw = recv
        .read_to_end(256 * 1024)
        .await
        .map_err(|e| BridgeError::IoFailed {
            msg: format!("QUIC read failed: {e}"),
        })?;
    let text = String::from_utf8_lossy(&raw);
    let (_, body_part) = text.split_once("\r\n\r\n").unwrap_or(("", &text));
    Ok(body_part.trim().to_string())
}

fn parse_endpoint_id(raw: &str) -> Result<EndpointId, BridgeError> {
    EndpointId::from_str(raw.trim()).map_err(|e| BridgeError::InvalidNodeId {
        msg: format!("{e}"),
    })
}

fn build_endpoint_addr(
    pc_node_id: &str,
    direct_addrs: &[String],
    relay_url: Option<&str>,
) -> Result<EndpointAddr, BridgeError> {
    let eid = parse_endpoint_id(pc_node_id)?;
    let mut addr = EndpointAddr::new(eid);
    for raw_ip in direct_addrs {
        if let Ok(sock) = raw_ip.trim().parse::<SocketAddr>() {
            addr = addr.with_ip_addr(sock);
        }
    }
    if let Some(ru) = relay_url.map(str::trim).filter(|s| s.starts_with("https://")) {
        if let Ok(u) = RelayUrl::from_str(ru) {
            addr = addr.with_relay_url(u);
        }
    }
    Ok(addr)
}

fn encode_base32_lower(data: &[u8]) -> String {
    const ALPHABET: &[u8; 32] = b"abcdefghijklmnopqrstuvwxyz234567";
    let mut out = String::with_capacity((data.len() * 8).div_ceil(5));
    let mut buffer: u32 = 0;
    let mut bits_left: u32 = 0;
    for &byte in data {
        buffer = (buffer << 8) | (byte as u32);
        bits_left += 8;
        while bits_left >= 5 {
            bits_left -= 5;
            out.push(ALPHABET[((buffer >> bits_left) & 0x1F) as usize] as char);
        }
    }
    if bits_left > 0 {
        out.push(ALPHABET[((buffer << (5 - bits_left)) & 0x1F) as usize] as char);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_validate_and_strip_local_secret_rejects_missing_or_wrong_and_strips_valid() {
        let secret = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

        // Missing header -> None
        let no_hdr = b"GET /api/health HTTP/1.1\r\nHost: 127.0.0.1:12345\r\n\r\n";
        assert!(validate_and_strip_local_secret(no_hdr, secret).is_none());

        // Wrong secret -> None
        let bad_hdr = b"GET /api/health HTTP/1.1\r\nHost: 127.0.0.1:12345\r\nX-Gravity-Local-Secret: deadbeef\r\n\r\n";
        assert!(validate_and_strip_local_secret(bad_hdr, secret).is_none());

        // Valid secret -> stripped & Connection: close injected for HTTP
        let ok_hdr = format!(
            "GET /api/health HTTP/1.1\r\nHost: 127.0.0.1:12345\r\nX-Gravity-Local-Secret: {}\r\nConnection: keep-alive\r\n\r\n",
            secret
        );
        let cleaned = String::from_utf8(
            validate_and_strip_local_secret(ok_hdr.as_bytes(), secret).unwrap(),
        )
        .unwrap();
        assert!(!cleaned.to_ascii_lowercase().contains("x-gravity-local-secret"));
        assert!(cleaned.contains("Connection: close"));

        // WebSocket upgrade preserves Upgrade & Connection: Upgrade
        let ws_hdr = format!(
            "GET /ws/events HTTP/1.1\r\nHost: 127.0.0.1:12345\r\nConnection: Upgrade\r\nUpgrade: websocket\r\nX-Gravity-Local-Secret: {}\r\n\r\n",
            secret
        );
        let ws_cleaned = String::from_utf8(
            validate_and_strip_local_secret(ws_hdr.as_bytes(), secret).unwrap(),
        )
        .unwrap();
        assert!(!ws_cleaned.to_ascii_lowercase().contains("x-gravity-local-secret"));
        assert!(ws_cleaned.contains("Upgrade: websocket"));
        assert!(ws_cleaned.contains("Connection: Upgrade"));
    }

    #[test]
    fn test_ec66_local_proxy_resets_unauthorized_connections_immediately() {
        let bridge = GravityTunnelBridge::new();
        let mobile_nid = bridge
            .start_with_relay_mode(vec![5u8; 32], None, true)
            .unwrap();
        assert_eq!(mobile_nid.len(), 52);

        // Use a synthetic valid peer key as target
        let pc_sk = SecretKey::from_bytes(&[9u8; 32]);
        let pc_nid = encode_base32_lower(pc_sk.public().as_bytes());
        let info = bridge
            .open_local_proxy_for_pc(pc_nid.clone(), vec![], None)
            .unwrap();
        assert!(info.port > 0);
        assert_eq!(info.local_secret_hex.len(), 64);

        // External process (missing X-Gravity-Local-Secret) gets immediate TCP reset / EOF (0 bytes)
        let mut sock = std::net::TcpStream::connect(("127.0.0.1", info.port)).unwrap();
        use std::io::{Read, Write};
        sock.write_all(b"GET /api/health HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n")
            .unwrap();
        let mut out = Vec::new();
        let _ = sock.read_to_end(&mut out);
        assert!(out.is_empty(), "Unauthorized local proxy call must receive 0 bytes");

        bridge.close_local_proxy(pc_nid);
        bridge.stop();
    }
}
