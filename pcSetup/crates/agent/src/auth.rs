//! Authentication, ephemeral `gravity://pair/v2` OTPT/SAS pairing, dual rate-limit +
//! 15-minute Global Circuit Breaker, scoped tokens + refresh rotation, 30s 1-use WS tickets,
//! and fail-closed Windows DPAPI token persistence.

use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use base64::Engine;
use hmac::{Hmac, Mac};
use rand::rngs::OsRng;
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;

use gravity_remote_core::config::{
    pc_identity_file_path, tokens_dpapi_file_path, tokens_file_path,
};
use gravity_remote_core::dpapi::{
    archive_unreadable_dpapi_file, load_or_create_pc_identity_portable, read_protected_file,
    write_protected_file, PcIdentity, ENTROPY_TOKEN_STORE,
};
use gravity_remote_core::network::{encode_uri_component, generate_qr_svg_raw};

type HmacSha256 = Hmac<Sha256>;

const MAX_PIN_ATTEMPTS_PER_IP: u32 = 5;
const PIN_LOCKOUT_SECS: u64 = 300;
const PAIR_V2_WINDOW_SECS: u64 = 120;
const PAIR_V2_MAX_FAILURES: u32 = 3;
const GLOBAL_BREAKER_THRESHOLD: u32 = 10;
const GLOBAL_BREAKER_WINDOW_SECS: u64 = 600;
const GLOBAL_BREAKER_LOCKOUT_SECS: u64 = 900; // 15 minutes
const WS_TICKET_TTL_SECS: u64 = 30;

const SAS_ALPHABET: &[u8; 32] = b"ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

#[derive(Debug, Clone, Serialize, Deserialize)]
struct StoredToken {
    token_hash: String,
    expires_at_unix: i64,
    #[serde(default)]
    token_id: String,
    #[serde(default)]
    device_name: String,
    #[serde(default)]
    created_at: String,
    #[serde(default)]
    last_used_at: String,
    #[serde(default)]
    last_ip: String,
    #[serde(default)]
    mobile_node_id: Option<String>,
    #[serde(default = "default_scopes")]
    scopes: Vec<String>,
    #[serde(default)]
    refresh_hash: Option<String>,
}

fn default_scopes() -> Vec<String> {
    vec![
        "sessions:rw".to_string(),
        "projects:rw".to_string(),
        "approvals:write".to_string(),
        "host:control".to_string(),
    ]
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairedDeviceInfo {
    pub token_id: String,
    pub device_name: String,
    pub created_at: String,
    pub last_used_at: String,
    pub last_ip: String,
    pub expires_at: String,
    #[serde(default)]
    pub mobile_node_id: Option<String>,
    #[serde(default)]
    pub scopes: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct IssuedTokenPair {
    pub access_token: String,
    pub refresh_token: String,
    pub expires_at: String,
    pub token_id: String,
    pub scopes: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairingWindowInfo {
    pub uri: String,
    pub qr_svg: String,
    pub pc_node_id: String,
    pub expires_at_unix: i64,
    pub expires_in_seconds: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PwaMagicLinkInfo {
    pub challenge_id: String,
    pub magic_url: String,
    pub qr_svg: String,
    pub pc_node_id: String,
    pub expires_at_unix: i64,
    pub expires_in_seconds: u64,
}

struct ActivePwaMagicLink {
    challenge_id: String,
    otpt_hex: String,
    expires_at: Instant,
    consumed: bool,
}

impl Drop for ActivePwaMagicLink {
    fn drop(&mut self) {
        self.otpt_hex.clear();
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PendingPairChallengeView {
    pub challenge_id: String,
    pub mobile_node_id: String,
    pub device_name: String,
    pub sas: String,
    pub client_ip: String,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairingStatusSnapshot {
    pub window_open: bool,
    pub expires_in_seconds: u64,
    pub pc_node_id: String,
    pub pending_challenges: Vec<PendingPairChallengeView>,
    pub circuit_breaker_active: bool,
    pub circuit_breaker_remaining_seconds: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "status", rename_all = "snake_case")]
pub enum PairV2PollStatus {
    Pending {
        sas: String,
    },
    Approved {
        access_token: String,
        refresh_token: String,
        expires_at: String,
        token_id: String,
        scopes: Vec<String>,
    },
    Rejected,
}

#[derive(Debug, Default)]
struct PinRateLimit {
    failures: u32,
    locked_until: Option<Instant>,
}

#[derive(Debug, Default)]
struct GlobalCircuitBreaker {
    recent_failures: Vec<Instant>,
    locked_until: Option<Instant>,
}

impl GlobalCircuitBreaker {
    fn remaining_lockout_secs(&mut self, now: Instant) -> Option<u64> {
        if let Some(until) = self.locked_until {
            if now < until {
                return Some(until.saturating_duration_since(now).as_secs().max(1));
            }
            self.locked_until = None;
            self.recent_failures.clear();
        }
        None
    }

    fn record_failure(&mut self, now: Instant, weight: u32) -> Option<u64> {
        let cutoff = now
            .checked_sub(Duration::from_secs(GLOBAL_BREAKER_WINDOW_SECS))
            .unwrap_or(now);
        self.recent_failures.retain(|&ts| ts >= cutoff);
        for _ in 0..weight {
            self.recent_failures.push(now);
        }
        if self.recent_failures.len() as u32 >= GLOBAL_BREAKER_THRESHOLD {
            self.locked_until = Some(now + Duration::from_secs(GLOBAL_BREAKER_LOCKOUT_SECS));
            return Some(GLOBAL_BREAKER_LOCKOUT_SECS);
        }
        None
    }
}

struct ActivePairingWindow {
    secret: [u8; 32],
    opened_at: Instant,
    expires_at: Instant,
    failed_attempts: u32,
    pending: HashMap<String, PendingPairChallenge>,
}

impl Drop for ActivePairingWindow {
    fn drop(&mut self) {
        self.secret.fill(0);
    }
}

struct PendingPairChallenge {
    challenge_id: String,
    mobile_node_id: String,
    device_name: String,
    sas: String,
    client_ip: String,
    created_at: String,
}

struct CompletedPairDelivery {
    status: PairV2PollStatus,
    expires_at: Instant,
}

struct WsTicketEntry {
    token_id: String,
    expires_at: Instant,
}

#[derive(Debug, PartialEq, Eq)]
pub enum PairError {
    LockedOut(u64),
    CircuitBreaker(u64),
    InvalidPin,
    WindowClosed,
    InvalidProof,
    ChallengeNotFound,
}

pub struct AuthManager {
    pairing_pin: String,
    ttl_hours: u64,
    persist: bool,
    dpapi_tokens_path: Option<PathBuf>,
    legacy_tokens_path: Option<PathBuf>,
    pc_identity: PcIdentity,
    dpapi_migrated: bool,
    tokens: Mutex<HashMap<String, StoredToken>>,
    rate_limit: Mutex<HashMap<String, PinRateLimit>>,
    circuit_breaker: Mutex<GlobalCircuitBreaker>,
    pairing_window: Mutex<Option<ActivePairingWindow>>,
    pwa_magic_link: Mutex<Option<ActivePwaMagicLink>>,
    completed_deliveries: Mutex<HashMap<String, CompletedPairDelivery>>,
    ws_tickets: Mutex<HashMap<String, WsTicketEntry>>,
}

impl AuthManager {
    pub fn new(pairing_pin: String, ttl_hours: u64, persist: bool) -> Self {
        let dpapi_tokens_path = if persist {
            Some(tokens_dpapi_file_path())
        } else {
            None
        };
        let legacy_tokens_path = if persist {
            Some(tokens_file_path())
        } else {
            None
        };
        let (pc_identity, mut dpapi_migrated) = if persist {
            load_or_create_pc_identity_portable(&pc_identity_file_path())
                .unwrap_or_else(|_| (PcIdentity::generate_ephemeral(), false))
        } else {
            (PcIdentity::generate_ephemeral(), false)
        };

        let mut initial = HashMap::new();
        let mut migrated_from_legacy = false;

        if let Some(ref dp_path) = dpapi_tokens_path {
            if dp_path.is_file() {
                match read_protected_file(dp_path, Some(ENTROPY_TOKEN_STORE)) {
                    Ok(plain) => {
                        if let Ok(list) = serde_json::from_slice::<Vec<StoredToken>>(&plain) {
                            Self::ingest_valid_tokens(list, &mut initial);
                        }
                    }
                    Err(_) => {
                        // Cross-machine/cross-user DPAPI tokens cannot be decrypted: archive & clean reset (`EC-104`).
                        let _ = archive_unreadable_dpapi_file(dp_path);
                        dpapi_migrated = true;
                    }
                }
            } else if let Some(ref leg_path) = legacy_tokens_path {
                if leg_path.is_file() {
                    if let Ok(raw) = fs::read_to_string(leg_path) {
                        if let Ok(list) = serde_json::from_str::<Vec<StoredToken>>(&raw) {
                            Self::ingest_valid_tokens(list, &mut initial);
                            migrated_from_legacy = true;
                        }
                    }
                }
            }
        }

        let mgr = Self {
            pairing_pin,
            ttl_hours,
            persist,
            dpapi_tokens_path,
            legacy_tokens_path,
            pc_identity,
            dpapi_migrated,
            tokens: Mutex::new(initial),
            rate_limit: Mutex::new(HashMap::new()),
            circuit_breaker: Mutex::new(GlobalCircuitBreaker::default()),
            pairing_window: Mutex::new(None),
            pwa_magic_link: Mutex::new(None),
            completed_deliveries: Mutex::new(HashMap::new()),
            ws_tickets: Mutex::new(HashMap::new()),
        };

        if migrated_from_legacy {
            let guard = mgr.tokens.lock().unwrap();
            if mgr.persist_locked(&guard) {
                if let Some(ref leg_path) = mgr.legacy_tokens_path {
                    let _ = fs::remove_file(leg_path);
                }
            }
        }

        mgr
    }

    fn ingest_valid_tokens(list: Vec<StoredToken>, target: &mut HashMap<String, StoredToken>) {
        let now = chrono::Utc::now().timestamp();
        for mut item in list {
            if item.expires_at_unix > now {
                if item.token_id.is_empty() {
                    item.token_id = item.token_hash.chars().take(12).collect();
                }
                if item.scopes.is_empty() {
                    item.scopes = default_scopes();
                }
                target.insert(item.token_hash.clone(), item);
            }
        }
    }

    pub fn pc_node_id(&self) -> String {
        self.pc_identity.node_id_base32()
    }

    pub fn pc_identity_seed_bytes(&self) -> [u8; 32] {
        *self.pc_identity.seed_bytes()
    }

    pub fn pc_fingerprint_12(&self) -> String {
        self.pc_identity.fingerprint_12()
    }

    pub fn is_dpapi_migrated(&self) -> bool {
        self.dpapi_migrated
    }

    pub fn is_circuit_breaker_active(&self) -> Option<u64> {
        let mut cb = self.circuit_breaker.lock().unwrap();
        cb.remaining_lockout_secs(Instant::now())
    }

    /// Computes `HMAC-SHA256(secret, pc_nid || mobile_nid || "pair-v2")` hex for `gravity://pair/v2`.
    pub fn compute_pair_v2_proof(
        secret: &[u8],
        pc_node_id: &str,
        mobile_node_id: &str,
    ) -> String {
        let mut mac = HmacSha256::new_from_slice(secret).expect("HMAC key");
        mac.update(pc_node_id.as_bytes());
        mac.update(mobile_node_id.as_bytes());
        mac.update(b"pair-v2");
        hex::encode(mac.finalize().into_bytes())
    }

    /// Computes deterministic 6-character SAS (`XXX-XXX`) from `SHA-256(secret || pc_nid || mobile_nid)`.
    pub fn compute_pair_v2_sas(secret: &[u8], pc_node_id: &str, mobile_node_id: &str) -> String {
        let mut hasher = Sha256::new();
        hasher.update(secret);
        hasher.update(pc_node_id.as_bytes());
        hasher.update(mobile_node_id.as_bytes());
        let digest = hasher.finalize();
        let mut chars = [b'A'; 6];
        for (i, slot) in chars.iter_mut().enumerate() {
            *slot = SAS_ALPHABET[(digest[i] & 0x1F) as usize];
        }
        format!(
            "{}-{}",
            std::str::from_utf8(&chars[..3]).unwrap_or("AAA"),
            std::str::from_utf8(&chars[3..6]).unwrap_or("AAA")
        )
    }

    /// Opens the ephemeral 120-second `gravity://pair/v2` pairing window with a fresh 256-bit RAM-only OTPT.
    pub fn open_pairing_window(
        &self,
        lan_url: Option<&str>,
        relay_url: Option<&str>,
        pc_name: &str,
    ) -> Result<PairingWindowInfo, PairError> {
        if let Some(rem) = self.is_circuit_breaker_active() {
            return Err(PairError::CircuitBreaker(rem));
        }

        let mut secret = [0u8; 32];
        OsRng.fill_bytes(&mut secret);
        let sec_b64 = base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(secret);
        let now = Instant::now();
        let expires_at = now + Duration::from_secs(PAIR_V2_WINDOW_SECS);
        let expires_at_unix = chrono::Utc::now().timestamp() + PAIR_V2_WINDOW_SECS as i64;
        let pc_nid = self.pc_node_id();

        let mut uri = format!(
            "gravity://pair/v2?nid={}&sec={}&exp={}",
            encode_uri_component(&pc_nid),
            encode_uri_component(&sec_b64),
            expires_at_unix
        );
        if let Some(lan) = lan_url.map(str::trim).filter(|s| !s.is_empty()) {
            uri.push_str("&lan=");
            uri.push_str(&encode_uri_component(lan));
        }
        if let Some(relay) = relay_url.map(str::trim).filter(|s| !s.is_empty()) {
            uri.push_str("&relay=");
            uri.push_str(&encode_uri_component(relay));
        }
        let clean_name = pc_name.trim();
        if !clean_name.is_empty() {
            uri.push_str("&name=");
            uri.push_str(&encode_uri_component(clean_name));
        }
        let qr_svg = generate_qr_svg_raw(&uri).unwrap_or_default();

        *self.pairing_window.lock().unwrap() = Some(ActivePairingWindow {
            secret,
            opened_at: now,
            expires_at,
            failed_attempts: 0,
            pending: HashMap::new(),
        });

        Ok(PairingWindowInfo {
            uri,
            qr_svg,
            pc_node_id: pc_nid,
            expires_at_unix,
            expires_in_seconds: PAIR_V2_WINDOW_SECS,
        })
    }

    pub fn compute_pwa_magic_hmac(otpt_hex: &str, challenge_id: &str, device_name: &str) -> String {
        let mut mac = HmacSha256::new_from_slice(otpt_hex.as_bytes()).expect("HMAC key");
        mac.update(format!("{}:{}", challenge_id, device_name).as_bytes());
        hex::encode(mac.finalize().into_bytes())
    }

    /// Opens a single-use 120s PWA Magic-Link QR (`#pair=<challenge_id>.<otpt>`) with SAS confirmation (`EC-115`).
    pub fn start_pwa_magic_link(&self, pwa_base_url: &str) -> Result<PwaMagicLinkInfo, PairError> {
        if let Some(rem) = self.is_circuit_breaker_active() {
            return Err(PairError::CircuitBreaker(rem));
        }
        let mut cid_bytes = [0u8; 16];
        OsRng.fill_bytes(&mut cid_bytes);
        let challenge_id = hex::encode(cid_bytes);

        let mut otpt_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut otpt_bytes);
        let otpt_hex = hex::encode(otpt_bytes);

        let clean_base = pwa_base_url.trim().trim_end_matches('/');
        let magic_url = format!("{}/#pair={}.{}", clean_base, challenge_id, otpt_hex);
        let qr_svg = generate_qr_svg_raw(&magic_url).unwrap_or_default();
        let now = Instant::now();
        let expires_at = now + Duration::from_secs(PAIR_V2_WINDOW_SECS);
        let expires_at_unix = chrono::Utc::now().timestamp() + PAIR_V2_WINDOW_SECS as i64;

        *self.pwa_magic_link.lock().unwrap() = Some(ActivePwaMagicLink {
            challenge_id: challenge_id.clone(),
            otpt_hex,
            expires_at,
            consumed: false,
        });

        Ok(PwaMagicLinkInfo {
            challenge_id,
            magic_url,
            qr_svg,
            pc_node_id: self.pc_node_id(),
            expires_at_unix,
            expires_in_seconds: PAIR_V2_WINDOW_SECS,
        })
    }

    /// Exchanges a PWA Magic-Link `(challenge_id, otpt, hmac)` for a pending SAS challenge (`EC-115`).
    /// OTPT is strictly single-use; replaying fails closed with `InvalidProof` / `WindowClosed`.
    pub fn exchange_pwa_magic_link(
        &self,
        link_challenge_id: &str,
        otpt: &str,
        client_hmac_hex: &str,
        device_name: Option<&str>,
        client_ip: &str,
    ) -> Result<PendingPairChallengeView, PairError> {
        let now = Instant::now();
        if let Some(rem) = self.is_circuit_breaker_active() {
            return Err(PairError::CircuitBreaker(rem));
        }

        let clean_cid = link_challenge_id.trim();
        let clean_otpt = otpt.trim().to_ascii_lowercase();
        let clean_hmac = client_hmac_hex.trim().to_ascii_lowercase();
        let clean_name = device_name
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("Web PWA")
            .to_string();

        let mut pwa_guard = self.pwa_magic_link.lock().unwrap();
        let Some(link) = pwa_guard.as_mut() else {
            let mut cb = self.circuit_breaker.lock().unwrap();
            if let Some(secs) = cb.record_failure(now, 1) {
                return Err(PairError::CircuitBreaker(secs));
            }
            return Err(PairError::WindowClosed);
        };
        if link.consumed || now >= link.expires_at {
            *pwa_guard = None;
            return Err(PairError::WindowClosed);
        }

        let id_match = link.challenge_id.len() == clean_cid.len()
            && bool::from(link.challenge_id.as_bytes().ct_eq(clean_cid.as_bytes()));
        let otpt_match = link.otpt_hex.len() == clean_otpt.len()
            && bool::from(link.otpt_hex.as_bytes().ct_eq(clean_otpt.as_bytes()));
        let expected_hmac = Self::compute_pwa_magic_hmac(&link.otpt_hex, clean_cid, &clean_name);
        let hmac_match = expected_hmac.len() == clean_hmac.len()
            && bool::from(expected_hmac.as_bytes().ct_eq(clean_hmac.as_bytes()));

        if !id_match || !otpt_match || !hmac_match {
            link.consumed = true;
            *pwa_guard = None;
            let mut cb = self.circuit_breaker.lock().unwrap();
            if let Some(secs) = cb.record_failure(now, 4) {
                return Err(PairError::CircuitBreaker(secs));
            }
            return Err(PairError::InvalidProof);
        }

        // Single-use OTPT consumed immediately!
        let remaining = link.expires_at.saturating_duration_since(now);
        let sas = Self::compute_pair_v2_sas(link.otpt_hex.as_bytes(), clean_cid, &clean_name);
        link.consumed = true;
        *pwa_guard = None;
        drop(pwa_guard);

        let mut win_guard = self.pairing_window.lock().unwrap();
        let needs_new_win = match win_guard.as_ref() {
            Some(w) => now >= w.expires_at,
            None => true,
        };
        if needs_new_win {
            let mut ephem = [0u8; 32];
            OsRng.fill_bytes(&mut ephem);
            *win_guard = Some(ActivePairingWindow {
                secret: ephem,
                opened_at: now,
                expires_at: now + remaining.max(Duration::from_secs(30)),
                failed_attempts: 0,
                pending: HashMap::new(),
            });
        }
        let window = win_guard.as_mut().unwrap();
        let created_at = chrono::Utc::now().to_rfc3339();
        let view = PendingPairChallengeView {
            challenge_id: clean_cid.to_string(),
            mobile_node_id: "pwa-browser".to_string(),
            device_name: clean_name.clone(),
            sas: sas.clone(),
            client_ip: client_ip.to_string(),
            created_at: created_at.clone(),
        };
        window.pending.insert(
            clean_cid.to_string(),
            PendingPairChallenge {
                challenge_id: clean_cid.to_string(),
                mobile_node_id: "pwa-browser".to_string(),
                device_name: clean_name,
                sas,
                client_ip: client_ip.to_string(),
                created_at,
            },
        );
        Ok(view)
    }

    pub fn close_pairing_window(&self) {
        *self.pairing_window.lock().unwrap() = None;
    }

    pub fn pairing_status(&self) -> PairingStatusSnapshot {
        let now = Instant::now();
        let breaker_rem = self.is_circuit_breaker_active().unwrap_or(0);
        let mut win_guard = self.pairing_window.lock().unwrap();
        if let Some(ref w) = *win_guard {
            if now >= w.expires_at {
                *win_guard = None;
            }
        }
        let (window_open, expires_in, pending_challenges) = match &*win_guard {
            Some(w) => {
                let rem = w.expires_at.saturating_duration_since(now).as_secs();
                let list: Vec<PendingPairChallengeView> = w
                    .pending
                    .values()
                    .map(|c| PendingPairChallengeView {
                        challenge_id: c.challenge_id.clone(),
                        mobile_node_id: c.mobile_node_id.clone(),
                        device_name: c.device_name.clone(),
                        sas: c.sas.clone(),
                        client_ip: c.client_ip.clone(),
                        created_at: c.created_at.clone(),
                    })
                    .collect();
                (true, rem, list)
            }
            None => (false, 0, Vec::new()),
        };

        PairingStatusSnapshot {
            window_open,
            expires_in_seconds: expires_in,
            pc_node_id: self.pc_node_id(),
            pending_challenges,
            circuit_breaker_active: breaker_rem > 0,
            circuit_breaker_remaining_seconds: breaker_rem,
        }
    }

    /// Processes an incoming `PairHello` from Android during the 120s window.
    /// Verifies 256-bit OTPT HMAC in constant time; 3 failures cancel the window immediately.
    pub fn submit_pair_v2_hello(
        &self,
        client_key: &str,
        mobile_node_id: &str,
        proof_hex: &str,
        device_name: Option<&str>,
    ) -> Result<PendingPairChallengeView, PairError> {
        let now = Instant::now();
        if let Some(rem) = self.is_circuit_breaker_active() {
            return Err(PairError::CircuitBreaker(rem));
        }

        let mobile_nid = mobile_node_id.trim();
        if mobile_nid.is_empty() || mobile_nid.len() > 128 {
            return Err(PairError::InvalidProof);
        }

        let mut win_guard = self.pairing_window.lock().unwrap();
        let Some(window) = win_guard.as_mut() else {
            let mut cb = self.circuit_breaker.lock().unwrap();
            if let Some(secs) = cb.record_failure(now, 1) {
                return Err(PairError::CircuitBreaker(secs));
            }
            return Err(PairError::WindowClosed);
        };

        if now >= window.expires_at {
            *win_guard = None;
            return Err(PairError::WindowClosed);
        }

        let pc_nid = self.pc_node_id();
        let expected_hex = Self::compute_pair_v2_proof(&window.secret, &pc_nid, mobile_nid);
        let supplied = proof_hex.trim().to_ascii_lowercase();
        let valid = expected_hex.len() == supplied.len()
            && bool::from(expected_hex.as_bytes().ct_eq(supplied.as_bytes()));

        if !valid {
            window.failed_attempts += 1;
            let hit_window_limit = window.failed_attempts >= PAIR_V2_MAX_FAILURES;
            if hit_window_limit {
                // Immediately cancel window on 3rd failure (EC-65)
                *win_guard = None;
            }
            let mut cb = self.circuit_breaker.lock().unwrap();
            let weight = if hit_window_limit { 4 } else { 1 };
            if let Some(secs) = cb.record_failure(now, weight) {
                return Err(PairError::CircuitBreaker(secs));
            }
            return Err(PairError::InvalidProof);
        }

        let sas = Self::compute_pair_v2_sas(&window.secret, &pc_nid, mobile_nid);
        let mut cid_bytes = [0u8; 16];
        OsRng.fill_bytes(&mut cid_bytes);
        let challenge_id = hex::encode(cid_bytes);
        let clean_name = device_name
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("Mobile Device")
            .to_string();
        let created_at = chrono::Utc::now().to_rfc3339();

        let view = PendingPairChallengeView {
            challenge_id: challenge_id.clone(),
            mobile_node_id: mobile_nid.to_string(),
            device_name: clean_name.clone(),
            sas: sas.clone(),
            client_ip: client_key.to_string(),
            created_at: created_at.clone(),
        };
        window.pending.insert(
            challenge_id.clone(),
            PendingPairChallenge {
                challenge_id,
                mobile_node_id: mobile_nid.to_string(),
                device_name: clean_name,
                sas,
                client_ip: client_key.to_string(),
                created_at,
            },
        );
        let _ = window.opened_at;

        Ok(view)
    }

    /// Physical user clicks Accept on PC -> approves `challenge_id`, issues scoped token + refresh token,
    /// saves `mobile_node_id` to DPAPI allowlist, and immediately closes/wipes the Pairing Window.
    pub fn confirm_pair_v2(&self, challenge_id: &str) -> Result<IssuedTokenPair, PairError> {
        let mut win_guard = self.pairing_window.lock().unwrap();
        let Some(window) = win_guard.as_mut() else {
            return Err(PairError::WindowClosed);
        };
        if Instant::now() >= window.expires_at {
            *win_guard = None;
            return Err(PairError::WindowClosed);
        }
        let Some(challenge) = window.pending.remove(challenge_id) else {
            return Err(PairError::ChallengeNotFound);
        };

        let issued = self.mint_token_record(
            &challenge.client_ip,
            Some(&challenge.device_name),
            Some(challenge.mobile_node_id.clone()),
        );

        // Immediately close pairing window and zero OTPT secret (single-use QR!)
        *win_guard = None;

        // Store one-time poll delivery (TTL 60s)
        let mut del = self.completed_deliveries.lock().unwrap();
        let now = Instant::now();
        del.retain(|_, v| v.expires_at > now);
        del.insert(
            challenge.challenge_id,
            CompletedPairDelivery {
                status: PairV2PollStatus::Approved {
                    access_token: issued.access_token.clone(),
                    refresh_token: issued.refresh_token.clone(),
                    expires_at: issued.expires_at.clone(),
                    token_id: issued.token_id.clone(),
                    scopes: issued.scopes.clone(),
                },
                expires_at: now + Duration::from_secs(60),
            },
        );

        Ok(issued)
    }

    pub fn reject_pair_v2(&self, challenge_id: &str) -> bool {
        let mut win_guard = self.pairing_window.lock().unwrap();
        let removed = win_guard
            .as_mut()
            .and_then(|w| w.pending.remove(challenge_id))
            .is_some();
        if removed {
            let mut del = self.completed_deliveries.lock().unwrap();
            del.insert(
                challenge_id.to_string(),
                CompletedPairDelivery {
                    status: PairV2PollStatus::Rejected,
                    expires_at: Instant::now() + Duration::from_secs(60),
                },
            );
        }
        removed
    }

    /// One-time poll for mobile client waiting on PC Accept click.
    pub fn poll_pair_v2_result(&self, challenge_id: &str) -> Option<PairV2PollStatus> {
        let now = Instant::now();
        {
            let mut del = self.completed_deliveries.lock().unwrap();
            del.retain(|_, v| v.expires_at > now);
            if let Some(done) = del.remove(challenge_id) {
                return Some(done.status);
            }
        }
        let win_guard = self.pairing_window.lock().unwrap();
        if let Some(ref w) = *win_guard {
            if now < w.expires_at {
                if let Some(ch) = w.pending.get(challenge_id) {
                    return Some(PairV2PollStatus::Pending {
                        sas: ch.sas.clone(),
                    });
                }
            }
        }
        None
    }

    pub fn pair_with_pin(&self, client_key: &str, pin: &str) -> Result<(String, String), PairError> {
        self.pair_with_pin_for_device(client_key, pin, None)
    }

    pub fn pair_with_pin_for_device(
        &self,
        client_key: &str,
        pin: &str,
        device_name: Option<&str>,
    ) -> Result<(String, String), PairError> {
        let issued = self.pair_with_pin_full(client_key, pin, device_name)?;
        Ok((issued.access_token, issued.expires_at))
    }

    pub fn pair_with_pin_full(
        &self,
        client_key: &str,
        pin: &str,
        device_name: Option<&str>,
    ) -> Result<IssuedTokenPair, PairError> {
        let now = Instant::now();
        if let Some(rem) = self.is_circuit_breaker_active() {
            return Err(PairError::CircuitBreaker(rem));
        }

        {
            let mut rl = self.rate_limit.lock().unwrap();
            let entry = rl.entry(client_key.to_string()).or_default();
            if let Some(until) = entry.locked_until {
                if now < until {
                    let rem = until.saturating_duration_since(now).as_secs().max(1);
                    return Err(PairError::LockedOut(rem));
                }
                entry.failures = 0;
                entry.locked_until = None;
            }
        }

        // Constant-time PIN comparison
        let pin_ok = pin.len() == self.pairing_pin.len()
            && bool::from(pin.as_bytes().ct_eq(self.pairing_pin.as_bytes()));
        if !pin_ok {
            let per_ip_locked = {
                let mut rl = self.rate_limit.lock().unwrap();
                let entry = rl.entry(client_key.to_string()).or_default();
                entry.failures += 1;
                if entry.failures >= MAX_PIN_ATTEMPTS_PER_IP {
                    entry.locked_until = Some(now + Duration::from_secs(PIN_LOCKOUT_SECS));
                    true
                } else {
                    false
                }
            };
            let global_locked = {
                let mut cb = self.circuit_breaker.lock().unwrap();
                cb.record_failure(now, 1)
            };
            if let Some(secs) = global_locked {
                return Err(PairError::CircuitBreaker(secs));
            }
            if per_ip_locked {
                return Err(PairError::LockedOut(PIN_LOCKOUT_SECS));
            }
            return Err(PairError::InvalidPin);
        }

        {
            let mut rl = self.rate_limit.lock().unwrap();
            rl.remove(client_key);
        }

        Ok(self.mint_token_record(client_key, device_name, None))
    }

    /// Issues a scoped token only when running in non-persistent test / self-test mode (`persist == false`).
    pub fn issue_ephemeral_test_token(
        &self,
        client_key: &str,
        device_name: Option<&str>,
    ) -> Option<IssuedTokenPair> {
        if self.persist {
            return None;
        }
        Some(self.mint_token_record(client_key, device_name, None))
    }

    fn mint_token_record(
        &self,
        client_key: &str,
        device_name: Option<&str>,
        mobile_node_id: Option<String>,
    ) -> IssuedTokenPair {
        let mut raw_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut raw_bytes);
        let token = hex::encode(raw_bytes);
        let hash = sha256_hex(&token);

        let mut refresh_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut refresh_bytes);
        let refresh_token = hex::encode(refresh_bytes);
        let refresh_hash = sha256_hex(&refresh_token);

        let now_dt = chrono::Utc::now();
        let expires_dt = now_dt + chrono::Duration::hours(self.ttl_hours as i64);
        let expires_unix = expires_dt.timestamp();
        let token_id: String = hash.chars().take(12).collect();
        let clean_name = device_name
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("Mobile Device")
            .to_string();
        let scopes = default_scopes();

        let record = StoredToken {
            token_hash: hash.clone(),
            expires_at_unix: expires_unix,
            token_id: token_id.clone(),
            device_name: clean_name,
            created_at: now_dt.to_rfc3339(),
            last_used_at: now_dt.to_rfc3339(),
            last_ip: client_key.to_string(),
            mobile_node_id,
            scopes: scopes.clone(),
            refresh_hash: Some(refresh_hash),
        };

        {
            let mut guard = self.tokens.lock().unwrap();
            let now = now_dt.timestamp();
            guard.retain(|_, st| st.expires_at_unix > now);
            guard.insert(hash, record);
            let _ = self.persist_locked(&guard);
        }

        IssuedTokenPair {
            access_token: token,
            refresh_token,
            expires_at: expires_dt.to_rfc3339(),
            token_id,
            scopes,
        }
    }

    pub fn verify_token(&self, token: &str) -> bool {
        self.verify_token_with_ip(token, None)
    }

    pub fn verify_token_with_ip(&self, token: &str, client_ip: Option<&str>) -> bool {
        self.verify_token_info(token, client_ip).is_some()
    }

    pub fn verify_token_info(&self, token: &str, client_ip: Option<&str>) -> Option<String> {
        if token.is_empty() {
            return None;
        }
        let hash = sha256_hex(token);
        let now = chrono::Utc::now().timestamp();
        let mut guard = self.tokens.lock().unwrap();
        if let Some(entry) = guard.get_mut(&hash) {
            if entry.expires_at_unix > now {
                entry.last_used_at = chrono::Utc::now().to_rfc3339();
                if let Some(ip) = client_ip {
                    if !ip.is_empty() {
                        entry.last_ip = ip.to_string();
                    }
                }
                return Some(entry.token_id.clone());
            }
            guard.remove(&hash);
            let _ = self.persist_locked(&guard);
        }
        None
    }

    /// Checks whether a remote Ed25519 `mobile_node_id` is in the active DPAPI allowlist.
    pub fn is_node_id_allowed(&self, mobile_node_id: &str) -> bool {
        self.is_endpoint_id_allowed(mobile_node_id, mobile_node_id)
    }

    /// Checks whether either the 64-hex or 52-base32 form of a peer `EndpointId` is allowlisted.
    pub fn is_endpoint_id_allowed(&self, hex_id: &str, base32_id: &str) -> bool {
        let now = chrono::Utc::now().timestamp();
        let guard = self.tokens.lock().unwrap();
        guard.values().any(|st| {
            st.expires_at_unix > now
                && st
                    .mobile_node_id
                    .as_deref()
                    .map(|nid| {
                        let eq_hex = nid.len() == hex_id.len()
                            && bool::from(nid.as_bytes().ct_eq(hex_id.as_bytes()));
                        let eq_b32 = nid.len() == base32_id.len()
                            && bool::from(nid.as_bytes().ct_eq(base32_id.as_bytes()));
                        eq_hex || eq_b32
                    })
                    .unwrap_or(false)
        })
    }

    pub fn node_id_for_token_id(&self, token_id: &str) -> Option<String> {
        let guard = self.tokens.lock().unwrap();
        guard
            .values()
            .find(|st| st.token_id == token_id)
            .and_then(|st| st.mobile_node_id.clone())
    }

    /// Issues a 30-second single-use WebSocket ticket bound to a valid Bearer token.
    pub fn issue_ws_ticket(
        &self,
        access_token: &str,
        client_ip: Option<&str>,
    ) -> Option<(String, String)> {
        let token_id = self.verify_token_info(access_token, client_ip)?;
        let mut raw = [0u8; 32];
        OsRng.fill_bytes(&mut raw);
        let ticket = hex::encode(raw);
        let hash = sha256_hex(&ticket);
        let now = Instant::now();
        let expires_at_dt = chrono::Utc::now() + chrono::Duration::seconds(WS_TICKET_TTL_SECS as i64);

        let mut tickets = self.ws_tickets.lock().unwrap();
        tickets.retain(|_, v| v.expires_at > now);
        tickets.insert(
            hash,
            WsTicketEntry {
                token_id,
                expires_at: now + Duration::from_secs(WS_TICKET_TTL_SECS),
            },
        );
        Some((ticket, expires_at_dt.to_rfc3339()))
    }

    /// Atomically validates and consumes a single-use WebSocket ticket.
    pub fn consume_ws_ticket(&self, ticket: &str) -> bool {
        if ticket.trim().is_empty() {
            return false;
        }
        let hash = sha256_hex(ticket.trim());
        let now = Instant::now();
        let entry = {
            let mut tickets = self.ws_tickets.lock().unwrap();
            tickets.retain(|_, v| v.expires_at > now);
            tickets.remove(&hash)
        };
        let Some(entry) = entry else {
            return false;
        };
        if entry.expires_at <= now {
            return false;
        }
        // Verify the parent device token has not been revoked in the meantime
        let now_unix = chrono::Utc::now().timestamp();
        let guard = self.tokens.lock().unwrap();
        guard
            .values()
            .any(|st| st.token_id == entry.token_id && st.expires_at_unix > now_unix)
    }

    /// Rotates both `access_token` and `refresh_token`, accepting either the current bearer token
    /// (backward compatibility) or the issued `refresh_token`.
    pub fn refresh_token(
        &self,
        current_token_or_refresh: &str,
        client_ip: Option<&str>,
    ) -> Option<(String, String)> {
        self.refresh_token_full(current_token_or_refresh, client_ip)
            .map(|p| (p.access_token, p.expires_at))
    }

    pub fn refresh_token_full(
        &self,
        current_token_or_refresh: &str,
        client_ip: Option<&str>,
    ) -> Option<IssuedTokenPair> {
        if current_token_or_refresh.is_empty() {
            return None;
        }
        let candidate_hash = sha256_hex(current_token_or_refresh);
        let now_dt = chrono::Utc::now();
        let now = now_dt.timestamp();
        let mut guard = self.tokens.lock().unwrap();

        let matched_key = if guard.contains_key(&candidate_hash) {
            Some(candidate_hash.clone())
        } else {
            guard
                .iter()
                .find(|(_, st)| {
                    st.refresh_hash
                        .as_deref()
                        .map(|rh| {
                            rh.len() == candidate_hash.len()
                                && bool::from(rh.as_bytes().ct_eq(candidate_hash.as_bytes()))
                        })
                        .unwrap_or(false)
                })
                .map(|(k, _)| k.clone())
        }?;

        let old_record = guard.remove(&matched_key)?;
        if old_record.expires_at_unix <= now {
            let _ = self.persist_locked(&guard);
            return None;
        }

        let mut raw_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut raw_bytes);
        let new_token = hex::encode(raw_bytes);
        let new_hash = sha256_hex(&new_token);

        let mut ref_bytes = [0u8; 32];
        OsRng.fill_bytes(&mut ref_bytes);
        let new_refresh = hex::encode(ref_bytes);
        let new_refresh_hash = sha256_hex(&new_refresh);

        let expires_dt = now_dt + chrono::Duration::hours(self.ttl_hours as i64);
        let scopes = if old_record.scopes.is_empty() {
            default_scopes()
        } else {
            old_record.scopes.clone()
        };

        guard.insert(
            new_hash.clone(),
            StoredToken {
                token_hash: new_hash,
                expires_at_unix: expires_dt.timestamp(),
                token_id: old_record.token_id.clone(),
                device_name: old_record.device_name,
                created_at: old_record.created_at,
                last_used_at: now_dt.to_rfc3339(),
                last_ip: client_ip.unwrap_or(&old_record.last_ip).to_string(),
                mobile_node_id: old_record.mobile_node_id,
                scopes: scopes.clone(),
                refresh_hash: Some(new_refresh_hash),
            },
        );
        let _ = self.persist_locked(&guard);

        Some(IssuedTokenPair {
            access_token: new_token,
            refresh_token: new_refresh,
            expires_at: expires_dt.to_rfc3339(),
            token_id: old_record.token_id,
            scopes,
        })
    }

    pub fn list_devices(&self) -> Vec<PairedDeviceInfo> {
        let now = chrono::Utc::now().timestamp();
        let guard = self.tokens.lock().unwrap();
        let mut list: Vec<PairedDeviceInfo> = guard
            .values()
            .filter(|st| st.expires_at_unix > now)
            .map(|st| {
                let exp_str =
                    chrono::DateTime::<chrono::Utc>::from_timestamp(st.expires_at_unix, 0)
                        .map(|dt| dt.to_rfc3339())
                        .unwrap_or_default();
                PairedDeviceInfo {
                    token_id: st.token_id.clone(),
                    device_name: st.device_name.clone(),
                    created_at: st.created_at.clone(),
                    last_used_at: st.last_used_at.clone(),
                    last_ip: st.last_ip.clone(),
                    expires_at: exp_str,
                    mobile_node_id: st.mobile_node_id.clone(),
                    scopes: st.scopes.clone(),
                }
            })
            .collect();
        list.sort_by(|a, b| b.last_used_at.cmp(&a.last_used_at));
        list
    }

    pub fn revoke_device(&self, token_id: &str) -> bool {
        let mut guard = self.tokens.lock().unwrap();
        let before = guard.len();
        guard.retain(|_, st| st.token_id != token_id);
        let removed = guard.len() < before;
        if removed {
            let _ = self.persist_locked(&guard);
            let mut tickets = self.ws_tickets.lock().unwrap();
            tickets.retain(|_, t| t.token_id != token_id);
        }
        removed
    }

    /// Kill-switch: revokes every paired device token, node allowlist entry, and pending WS ticket.
    pub fn revoke_all_devices(&self) -> usize {
        let count = {
            let mut guard = self.tokens.lock().unwrap();
            let n = guard.len();
            guard.clear();
            let _ = self.persist_locked(&guard);
            n
        };
        self.ws_tickets.lock().unwrap().clear();
        self.close_pairing_window();
        count
    }

    fn persist_locked(&self, map: &HashMap<String, StoredToken>) -> bool {
        if !self.persist {
            return true;
        }
        if let Some(ref dp_path) = self.dpapi_tokens_path {
            let list: Vec<StoredToken> = map.values().cloned().collect();
            if let Ok(json_bytes) = serde_json::to_vec_pretty(&list) {
                return write_protected_file(dp_path, &json_bytes, Some(ENTROPY_TOKEN_STORE))
                    .is_ok();
            }
        }
        false
    }
}

fn sha256_hex(input: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(input.as_bytes());
    hex::encode(hasher.finalize())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_pin_lockout_and_valid_token() {
        let auth = AuthManager::new("482910".to_string(), 24, false);
        for i in 0..4 {
            assert!(
                matches!(auth.pair_with_pin("127.0.0.1", "000000"), Err(PairError::InvalidPin)),
                "attempt {}",
                i
            );
        }
        assert!(matches!(
            auth.pair_with_pin("127.0.0.1", "000000"),
            Err(PairError::LockedOut(_))
        ));
        let issued = auth
            .pair_with_pin_full("other", "482910", Some("Pixel 9"))
            .unwrap();
        assert!(auth.verify_token(&issued.access_token));
        assert!(!auth.verify_token("bad_token"));

        // Refresh rotation via refresh_token invalidates old access_token & old refresh_token
        let rotated = auth
            .refresh_token_full(&issued.refresh_token, Some("192.168.1.9"))
            .unwrap();
        assert!(!auth.verify_token(&issued.access_token));
        assert!(auth.verify_token(&rotated.access_token));
        assert!(auth.refresh_token_full(&issued.refresh_token, None).is_none());

        // Single-use WS ticket
        let (ticket, _) = auth
            .issue_ws_ticket(&rotated.access_token, Some("192.168.1.9"))
            .unwrap();
        assert!(auth.consume_ws_ticket(&ticket));
        assert!(!auth.consume_ws_ticket(&ticket), "WS ticket must be single-use");

        let devs = auth.list_devices();
        assert_eq!(devs.len(), 1);
        assert!(auth.revoke_device(&devs[0].token_id));
        assert!(!auth.verify_token(&rotated.access_token));
    }

    #[test]
    fn test_ec65_pair_v2_window_gate_sas_single_use_and_circuit_breaker() {
        let auth = AuthManager::new("482910".to_string(), 24, false);
        let mobile_nid = "mobile_ed25519_node_id_sample_12345";

        // 1. Pairing window is closed by default
        assert_eq!(
            auth.submit_pair_v2_hello("10.0.0.2", mobile_nid, "deadbeef", Some("Phone"))
                .unwrap_err(),
            PairError::WindowClosed
        );

        // 2. Open 120s window -> extract secret from gravity://pair/v2 URI
        let win = auth
            .open_pairing_window(Some("http://192.168.1.10:8765"), None, "Workstation-PC")
            .unwrap();
        assert!(win.uri.starts_with("gravity://pair/v2?nid="));
        assert!(win.qr_svg.contains("<svg"));

        let sec_b64 = win
            .uri
            .split('&')
            .find_map(|kv| kv.strip_prefix("sec="))
            .unwrap();
        let secret = base64::engine::general_purpose::URL_SAFE_NO_PAD
            .decode(sec_b64)
            .unwrap();
        assert_eq!(secret.len(), 32);

        let proof = AuthManager::compute_pair_v2_proof(&secret, &win.pc_node_id, mobile_nid);
        let expected_sas = AuthManager::compute_pair_v2_sas(&secret, &win.pc_node_id, mobile_nid);

        // 3. Valid PairHello -> pending PC Accept with matching 6-char SAS
        let ch = auth
            .submit_pair_v2_hello("10.0.0.2", mobile_nid, &proof, Some("Galaxy S25"))
            .unwrap();
        assert_eq!(ch.sas, expected_sas);
        assert_eq!(ch.sas.len(), 7); // XXX-XXX
        assert!(matches!(
            auth.poll_pair_v2_result(&ch.challenge_id),
            Some(PairV2PollStatus::Pending { .. })
        ));

        // 4. Physical Accept issues token, adds node_id to allowlist, and immediately closes window
        let issued = auth.confirm_pair_v2(&ch.challenge_id).unwrap();
        assert!(auth.verify_token(&issued.access_token));
        assert!(auth.is_node_id_allowed(mobile_nid));
        assert!(!auth.pairing_status().window_open);

        // Poll delivers token once, then disappears
        assert!(matches!(
            auth.poll_pair_v2_result(&ch.challenge_id),
            Some(PairV2PollStatus::Approved { .. })
        ));
        assert!(auth.poll_pair_v2_result(&ch.challenge_id).is_none());

        // Reusing the same QR after pairing must fail (window closed)
        assert_eq!(
            auth.submit_pair_v2_hello("10.0.0.2", mobile_nid, &proof, Some("Replay"))
                .unwrap_err(),
            PairError::WindowClosed
        );

        // 5. 3 wrong proofs cancel window immediately & repeated abuse trips 15m Global Circuit Breaker
        let _ = auth.open_pairing_window(None, None, "PC").unwrap();
        assert_eq!(
            auth.submit_pair_v2_hello("10.0.0.9", "attacker", "00".repeat(32).as_str(), None)
                .unwrap_err(),
            PairError::InvalidProof
        );
        assert_eq!(
            auth.submit_pair_v2_hello("10.0.0.9", "attacker", "11".repeat(32).as_str(), None)
                .unwrap_err(),
            PairError::InvalidProof
        );
        // 3rd wrong proof closes window!
        let _ = auth.submit_pair_v2_hello("10.0.0.9", "attacker", "22".repeat(32).as_str(), None);
        assert!(!auth.pairing_status().window_open);

        // Repeat once more -> trips 15-minute Global Circuit Breaker (EC-65)
        let _ = auth.open_pairing_window(None, None, "PC").unwrap();
        let _ = auth.submit_pair_v2_hello("10.0.0.9", "attacker", "33".repeat(32).as_str(), None);
        let _ = auth.submit_pair_v2_hello("10.0.0.9", "attacker", "44".repeat(32).as_str(), None);
        let err = auth
            .submit_pair_v2_hello("10.0.0.9", "attacker", "55".repeat(32).as_str(), None)
            .unwrap_err();
        assert!(matches!(err, PairError::CircuitBreaker(secs) if secs >= 600));
        assert!(auth.is_circuit_breaker_active().is_some());

        // Kill-switch Revoke All clears everything
        assert_eq!(auth.revoke_all_devices(), 1);
        assert!(!auth.verify_token(&issued.access_token));
        assert!(!auth.is_node_id_allowed(mobile_nid));
    }

    #[test]
    fn test_ec115_pwa_magic_link_hmac_sas_and_single_use() {
        let auth = AuthManager::new("".to_string(), 24, false);
        let link = auth
            .start_pwa_magic_link("https://workstation.tail1234.ts.net:8765")
            .unwrap();
        assert!(link.magic_url.contains("/#pair="));
        assert!(link.qr_svg.contains("<svg"));

        let fragment = link.magic_url.split("#pair=").nth(1).unwrap();
        let (cid, otpt) = fragment.split_once('.').unwrap();
        assert_eq!(cid, link.challenge_id);

        let hmac_hex = AuthManager::compute_pwa_magic_hmac(otpt, cid, "Edge Desktop");
        let ch = auth
            .exchange_pwa_magic_link(cid, otpt, &hmac_hex, Some("Edge Desktop"), "100.64.0.9")
            .unwrap();
        assert_eq!(ch.sas.len(), 7);

        // Single-use OTPT: second exchange with the same fragment must fail closed
        assert_eq!(
            auth.exchange_pwa_magic_link(cid, otpt, &hmac_hex, Some("Edge Desktop"), "100.64.0.9")
                .unwrap_err(),
            PairError::WindowClosed
        );

        let issued = auth.confirm_pair_v2(&ch.challenge_id).unwrap();
        assert!(auth.verify_token(&issued.access_token));
        assert!(matches!(
            auth.poll_pair_v2_result(&ch.challenge_id),
            Some(PairV2PollStatus::Approved { .. })
        ));
    }
}
