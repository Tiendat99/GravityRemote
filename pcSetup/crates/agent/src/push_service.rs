//! Zero-Payload Push Notification Service (`EC-76`):
//! - Web Push (VAPID ES256 + RFC 8291 / RFC 8188 `aes128gcm` E2EE)
//! - UnifiedPush / `ntfy` HTTP wakeup channel
//! - Strict Zero-Leak Wakeup Envelope (0 bytes of code, prompts, paths, or error text)
//! - Failure-streak deduplication & 10-minute quota-cycle deduplication
//! - Fail-closed Windows DPAPI subscription storage bound to `token_id`

use std::collections::HashMap;
use std::fs;
use std::sync::{Arc, Mutex, Once};
use std::time::Duration;

use base64::engine::general_purpose::{URL_SAFE, URL_SAFE_NO_PAD};
use base64::Engine;
use rand::rngs::OsRng;
use rand::RngCore;
use reqwest::Client;
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_128_GCM};
use ring::agreement::{agree_ephemeral, EphemeralPrivateKey, UnparsedPublicKey, ECDH_P256};
use ring::hkdf::{KeyType, Salt, HKDF_SHA256};
use ring::rand::SystemRandom;
use ring::signature::{EcdsaKeyPair, KeyPair, ECDSA_P256_SHA256_FIXED_SIGNING};
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::sync::broadcast;

use gravity_remote_core::config::{push_subscriptions_file_path, vapid_file_path};
use gravity_remote_core::dpapi::{read_protected_file, write_protected_file, ENTROPY_PUSH_STORE};
use gravity_remote_core::win::atomic_write_bytes;

use crate::session_manager::SessionManager;

const DEFAULT_VAPID_SUBJECT: &str = "mailto:notifications@gravity-remote.local";
const QUOTA_DEDUP_WINDOW_SECS: i64 = 600;
const PUSH_TIMEOUT_SECS: u64 = 5;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ZeroPayloadEnvelope {
    pub v: u8,
    pub kind: String,
    pub pc_fp: String,
    pub session_id: String,
    pub provider: String,
    pub ts: i64,
}

impl ZeroPayloadEnvelope {
    pub fn new(kind: &str, pc_fp: &str, session_id: &str, provider: &str) -> Self {
        Self {
            v: 1,
            kind: kind.to_string(),
            pc_fp: pc_fp.to_string(),
            session_id: session_id.to_string(),
            provider: if provider.trim().is_empty() {
                "antigravity".to_string()
            } else {
                provider.trim().to_string()
            },
            ts: chrono::Utc::now().timestamp(),
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum PushChannel {
    WebPush,
    UnifiedPush,
}

impl PushChannel {
    pub fn as_str(&self) -> &'static str {
        match self {
            PushChannel::WebPush => "web_push",
            PushChannel::UnifiedPush => "unified_push",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RegisterPushSubscriptionReq {
    pub channel: PushChannel,
    pub endpoint: String,
    #[serde(default)]
    pub p256dh: Option<String>,
    #[serde(default)]
    pub auth: Option<String>,
    #[serde(default)]
    pub auth_token: Option<String>,
    #[serde(default)]
    pub device_name: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PushSubscriptionRecord {
    pub id: String,
    pub token_id: String,
    pub channel: PushChannel,
    pub endpoint: String,
    #[serde(default)]
    pub p256dh: Option<String>,
    #[serde(default)]
    pub auth: Option<String>,
    #[serde(default)]
    pub auth_token: Option<String>,
    #[serde(default)]
    pub device_name: String,
    #[serde(default)]
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PushSubscriptionView {
    pub id: String,
    pub channel: PushChannel,
    pub endpoint_preview: String,
    pub device_name: String,
    pub created_at: String,
}

impl PushSubscriptionRecord {
    pub fn to_view(&self) -> PushSubscriptionView {
        PushSubscriptionView {
            id: self.id.clone(),
            channel: self.channel,
            endpoint_preview: mask_endpoint_preview(&self.endpoint),
            device_name: self.device_name.clone(),
            created_at: self.created_at.clone(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct PushDispatchReport {
    pub attempted: usize,
    pub delivered: usize,
    pub pruned: usize,
    pub errors: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct VapidKeyData {
    pkcs8_b64: String,
    public_key_b64url: String,
    subject: String,
}

struct VapidSigner {
    data: VapidKeyData,
    key_pair: EcdsaKeyPair,
}

impl VapidSigner {
    fn load_or_create(persist: bool) -> Result<Self, String> {
        let rng = SystemRandom::new();
        if persist {
            let path = vapid_file_path();
            if path.is_file() {
                if let Ok(raw) = fs::read_to_string(&path) {
                    if let Ok(data) = serde_json::from_str::<VapidKeyData>(&raw) {
                        if let Ok(pkcs8) = URL_SAFE_NO_PAD.decode(data.pkcs8_b64.trim()) {
                            if let Ok(kp) = EcdsaKeyPair::from_pkcs8(
                                &ECDSA_P256_SHA256_FIXED_SIGNING,
                                &pkcs8,
                                &rng,
                            ) {
                                return Ok(Self { data, key_pair: kp });
                            }
                        }
                    }
                }
            }
        }

        let pkcs8 = EcdsaKeyPair::generate_pkcs8(&ECDSA_P256_SHA256_FIXED_SIGNING, &rng)
            .map_err(|_| "Failed generating VAPID P-256 keypair".to_string())?;
        let kp = EcdsaKeyPair::from_pkcs8(&ECDSA_P256_SHA256_FIXED_SIGNING, pkcs8.as_ref(), &rng)
            .map_err(|_| "Failed loading generated VAPID P-256 keypair".to_string())?;
        let pub_bytes = kp.public_key().as_ref();
        let data = VapidKeyData {
            pkcs8_b64: URL_SAFE_NO_PAD.encode(pkcs8.as_ref()),
            public_key_b64url: URL_SAFE_NO_PAD.encode(pub_bytes),
            subject: DEFAULT_VAPID_SUBJECT.to_string(),
        };

        if persist {
            if let Ok(json_bytes) = serde_json::to_vec_pretty(&data) {
                let _ = atomic_write_bytes(&vapid_file_path(), &json_bytes);
            }
        }

        Ok(Self { data, key_pair: kp })
    }

    fn public_key_b64url(&self) -> &str {
        &self.data.public_key_b64url
    }

    fn build_authorization(&self, origin: &str) -> Result<String, String> {
        let header_json = serde_json::to_vec(&json!({
            "typ": "JWT",
            "alg": "ES256"
        }))
        .map_err(|e| e.to_string())?;
        let exp = chrono::Utc::now().timestamp() + 12 * 3600;
        let claims_json = serde_json::to_vec(&json!({
            "aud": origin,
            "exp": exp,
            "sub": self.data.subject,
        }))
        .map_err(|e| e.to_string())?;

        let signing_input = format!(
            "{}.{}",
            URL_SAFE_NO_PAD.encode(&header_json),
            URL_SAFE_NO_PAD.encode(&claims_json)
        );
        let rng = SystemRandom::new();
        let sig = self
            .key_pair
            .sign(&rng, signing_input.as_bytes())
            .map_err(|_| "Failed signing VAPID JWT".to_string())?;
        let jwt = format!(
            "{}.{}",
            signing_input,
            URL_SAFE_NO_PAD.encode(sig.as_ref())
        );
        Ok(format!("vapid t={}, k={}", jwt, self.data.public_key_b64url))
    }
}

struct HkdfLen(usize);

impl KeyType for HkdfLen {
    fn len(&self) -> usize {
        self.0
    }
}

fn decode_b64url_flexible(raw: &str) -> Result<Vec<u8>, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err("Empty base64url field".to_string());
    }
    URL_SAFE_NO_PAD
        .decode(trimmed)
        .or_else(|_| URL_SAFE.decode(trimmed))
        .map_err(|e| format!("Invalid base64url encoding: {}", e))
}

/// Encrypts `plaintext` according to RFC 8291 + RFC 8188 (`aes128gcm`) using the subscriber's
/// uncompressed P-256 public key (`p256dh`, 65 bytes) and 16-byte authentication secret (`auth`).
pub fn encrypt_rfc8291_aes128gcm(
    p256dh_b64: &str,
    auth_b64: &str,
    plaintext: &[u8],
) -> Result<Vec<u8>, String> {
    let ua_pub = decode_b64url_flexible(p256dh_b64)?;
    if ua_pub.len() != 65 || ua_pub[0] != 0x04 {
        return Err("p256dh must be a 65-byte uncompressed P-256 point".to_string());
    }
    let auth_secret = decode_b64url_flexible(auth_b64)?;
    if auth_secret.len() != 16 {
        return Err("auth secret must be 16 bytes".to_string());
    }

    let rng = SystemRandom::new();
    let mut salt = [0u8; 16];
    OsRng.fill_bytes(&mut salt);

    let as_priv = EphemeralPrivateKey::generate(&ECDH_P256, &rng)
        .map_err(|_| "Failed generating ephemeral P-256 key".to_string())?;
    let as_pub = as_priv
        .compute_public_key()
        .map_err(|_| "Failed computing ephemeral P-256 public key".to_string())?;
    let as_pub_bytes = as_pub.as_ref();
    if as_pub_bytes.len() != 65 {
        return Err("Unexpected ephemeral P-256 public key length".to_string());
    }

    let peer_pub = UnparsedPublicKey::new(&ECDH_P256, &ua_pub);
    let ikm = agree_ephemeral(as_priv, &peer_pub, |shared_secret| {
        let auth_salt = Salt::new(HKDF_SHA256, &auth_secret);
        let prk_key = auth_salt.extract(shared_secret);

        let mut key_info = Vec::with_capacity(14 + 65 + 65);
        key_info.extend_from_slice(b"WebPush: info\0");
        key_info.extend_from_slice(&ua_pub);
        key_info.extend_from_slice(as_pub_bytes);
        let key_info_slices = [key_info.as_slice()];
        let okm = prk_key
            .expand(&key_info_slices, HkdfLen(32))
            .map_err(|_| "HKDF expand ikm failed".to_string())?;
        let mut ikm_buf = [0u8; 32];
        okm.fill(&mut ikm_buf)
            .map_err(|_| "HKDF fill ikm failed".to_string())?;
        Ok::<[u8; 32], String>(ikm_buf)
    })
    .map_err(|_| "ECDH P-256 agreement failed".to_string())??;

    let msg_salt = Salt::new(HKDF_SHA256, &salt);
    let prk = msg_salt.extract(&ikm);

    let cek_info = [b"Content-Encoding: aes128gcm\0".as_slice()];
    let cek_okm = prk
        .expand(&cek_info, HkdfLen(16))
        .map_err(|_| "HKDF expand CEK failed".to_string())?;
    let mut cek = [0u8; 16];
    cek_okm
        .fill(&mut cek)
        .map_err(|_| "HKDF fill CEK failed".to_string())?;

    let nonce_info = [b"Content-Encoding: nonce\0".as_slice()];
    let nonce_okm = prk
        .expand(&nonce_info, HkdfLen(12))
        .map_err(|_| "HKDF expand nonce failed".to_string())?;
    let mut nonce_bytes = [0u8; 12];
    nonce_okm
        .fill(&mut nonce_bytes)
        .map_err(|_| "HKDF fill nonce failed".to_string())?;

    let mut record = Vec::with_capacity(plaintext.len() + 1 + 16);
    record.extend_from_slice(plaintext);
    record.push(0x02); // RFC 8188 final record delimiter

    let unbound = UnboundKey::new(&AES_128_GCM, &cek)
        .map_err(|_| "Failed initializing AES-128-GCM key".to_string())?;
    let aead_key = LessSafeKey::new(unbound);
    aead_key
        .seal_in_place_append_tag(
            Nonce::assume_unique_for_key(nonce_bytes),
            Aad::empty(),
            &mut record,
        )
        .map_err(|_| "AES-128-GCM seal failed".to_string())?;

    // RFC 8188 header: salt(16) || rs(4 BE = 4096) || idlen(1 = 65) || keyid(65)
    let mut out = Vec::with_capacity(16 + 4 + 1 + 65 + record.len());
    out.extend_from_slice(&salt);
    out.extend_from_slice(&4096u32.to_be_bytes());
    out.push(65u8);
    out.extend_from_slice(as_pub_bytes);
    out.extend_from_slice(&record);
    Ok(out)
}

/// Validates push endpoint URL and returns `(normalized_url, origin)`.
/// Only `https://` URLs are allowed in production (`allow_localhost_http = false`).
pub fn validate_push_endpoint(
    raw: &str,
    allow_localhost_http: bool,
) -> Result<(String, String), String> {
    let trimmed = raw.trim();
    if trimmed.is_empty()
        || trimmed.len() > 2048
        || trimmed.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err("Invalid push endpoint URL".to_string());
    }
    let parsed = reqwest::Url::parse(trimmed).map_err(|e| format!("Malformed push URL: {}", e))?;
    let scheme = parsed.scheme();
    let host = parsed
        .host_str()
        .ok_or_else(|| "Push endpoint missing host".to_string())?;
    let is_loopback = host.eq_ignore_ascii_case("localhost") || host == "127.0.0.1" || host == "::1";
    let allowed = match scheme {
        "https" => true,
        "http" if allow_localhost_http && is_loopback => true,
        _ => false,
    };
    if !allowed {
        return Err("Push endpoint must use HTTPS".to_string());
    }
    let origin = match parsed.port() {
        Some(p) => format!("{}://{}:{}", scheme, host, p),
        None => format!("{}://{}", scheme, host),
    };
    Ok((parsed.to_string(), origin))
}

fn mask_endpoint_preview(endpoint: &str) -> String {
    if let Ok(parsed) = reqwest::Url::parse(endpoint) {
        let host = parsed.host_str().unwrap_or("push");
        let path = parsed.path();
        let tail: String = path
            .chars()
            .rev()
            .take(6)
            .collect::<String>()
            .chars()
            .rev()
            .collect();
        if tail.is_empty() || tail == "/" {
            format!("{}://{}/...", parsed.scheme(), host)
        } else {
            format!("{}://{}/...{}", parsed.scheme(), host, tail)
        }
    } else {
        "...".to_string()
    }
}

fn normalize_reason_key(raw: &str) -> String {
    let mut out = String::with_capacity(48);
    let mut last_space = false;
    for ch in raw.trim().chars() {
        if out.len() >= 48 {
            break;
        }
        if ch.is_ascii_alphanumeric() {
            if !ch.is_ascii_digit() {
                out.push(ch.to_ascii_lowercase());
            } else {
                out.push('#');
            }
            last_space = false;
        } else if !last_space && !out.is_empty() {
            out.push(' ');
            last_space = true;
        }
    }
    let key = out.trim().to_string();
    if key.is_empty() {
        "unknown_error".to_string()
    } else {
        key
    }
}

pub struct PushService {
    pc_fingerprint: String,
    persist_state: bool,
    allow_localhost_http: bool,
    vapid: VapidSigner,
    http: Client,
    subscriptions: Mutex<Vec<PushSubscriptionRecord>>,
    error_streaks: Mutex<HashMap<(String, String), String>>,
    quota_notified: Mutex<HashMap<(String, String), i64>>,
}

static RUSTLS_INIT: Once = Once::new();

#[allow(deprecated)]
fn ensure_rustls_ring_provider() {
    RUSTLS_INIT.call_once(|| {
        let _ = rustls::crypto::ring::default_provider().install_default();
    });
}

impl PushService {
    pub fn new(pc_fingerprint: String, persist_state: bool, allow_localhost_http: bool) -> Self {
        ensure_rustls_ring_provider();
        let vapid = VapidSigner::load_or_create(persist_state)
            .expect("VAPID P-256 keypair initialization");
        let mut initial_subs = Vec::new();
        if persist_state {
            let path = push_subscriptions_file_path();
            if path.is_file() {
                if let Ok(plain) = read_protected_file(&path, Some(ENTROPY_PUSH_STORE)) {
                    if let Ok(list) = serde_json::from_slice::<Vec<PushSubscriptionRecord>>(&plain) {
                        initial_subs = list;
                    }
                }
            }
        }
        let http = Client::builder()
            .timeout(Duration::from_secs(PUSH_TIMEOUT_SECS))
            .build()
            .unwrap_or_else(|_| Client::new());

        Self {
            pc_fingerprint,
            persist_state,
            allow_localhost_http,
            vapid,
            http,
            subscriptions: Mutex::new(initial_subs),
            error_streaks: Mutex::new(HashMap::new()),
            quota_notified: Mutex::new(HashMap::new()),
        }
    }

    pub fn vapid_public_key(&self) -> &str {
        self.vapid.public_key_b64url()
    }

    pub fn pc_fingerprint(&self) -> &str {
        &self.pc_fingerprint
    }

    pub fn subscription_count(&self) -> usize {
        self.subscriptions.lock().unwrap().len()
    }

    fn persist_locked(&self, list: &[PushSubscriptionRecord]) {
        if !self.persist_state {
            return;
        }
        if let Ok(bytes) = serde_json::to_vec(list) {
            let _ = write_protected_file(
                &push_subscriptions_file_path(),
                &bytes,
                Some(ENTROPY_PUSH_STORE),
            );
        }
    }

    pub fn upsert_subscription(
        &self,
        token_id: &str,
        req: RegisterPushSubscriptionReq,
    ) -> Result<PushSubscriptionView, String> {
        let (endpoint, _) = validate_push_endpoint(&req.endpoint, self.allow_localhost_http)?;
        if req.channel == PushChannel::WebPush {
            let p256dh = req
                .p256dh
                .as_deref()
                .ok_or_else(|| "web_push subscription requires p256dh".to_string())?;
            let auth = req
                .auth
                .as_deref()
                .ok_or_else(|| "web_push subscription requires auth".to_string())?;
            let ua_pub = decode_b64url_flexible(p256dh)?;
            if ua_pub.len() != 65 || ua_pub[0] != 0x04 {
                return Err("Invalid p256dh public key".to_string());
            }
            let auth_bytes = decode_b64url_flexible(auth)?;
            if auth_bytes.len() != 16 {
                return Err("Invalid WebPush auth secret".to_string());
            }
        }

        let clean_name = req
            .device_name
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .unwrap_or("Mobile Device")
            .to_string();
        let clean_auth_token = req
            .auth_token
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .map(str::to_string);

        let mut guard = self.subscriptions.lock().unwrap();
        if let Some(existing) = guard
            .iter_mut()
            .find(|s| s.token_id == token_id && s.endpoint == endpoint)
        {
            existing.channel = req.channel;
            existing.p256dh = req.p256dh;
            existing.auth = req.auth;
            existing.auth_token = clean_auth_token;
            existing.device_name = clean_name;
            let view = existing.to_view();
            self.persist_locked(&guard);
            return Ok(view);
        }

        let mut id_bytes = [0u8; 8];
        OsRng.fill_bytes(&mut id_bytes);
        let rec = PushSubscriptionRecord {
            id: format!("ps_{}", hex::encode(id_bytes)),
            token_id: token_id.to_string(),
            channel: req.channel,
            endpoint,
            p256dh: req.p256dh,
            auth: req.auth,
            auth_token: clean_auth_token,
            device_name: clean_name,
            created_at: chrono::Utc::now().to_rfc3339(),
        };
        let view = rec.to_view();
        guard.push(rec);
        self.persist_locked(&guard);
        Ok(view)
    }

    pub fn list_for_token(&self, token_id: &str) -> Vec<PushSubscriptionView> {
        self.subscriptions
            .lock()
            .unwrap()
            .iter()
            .filter(|s| s.token_id == token_id)
            .map(PushSubscriptionRecord::to_view)
            .collect()
    }

    pub fn remove_by_id_for_token(&self, token_id: &str, id: &str) -> bool {
        let mut guard = self.subscriptions.lock().unwrap();
        let before = guard.len();
        guard.retain(|s| !(s.token_id == token_id && s.id == id));
        let removed = guard.len() < before;
        if removed {
            self.persist_locked(&guard);
        }
        removed
    }

    pub fn remove_by_token_id(&self, token_id: &str) -> usize {
        let mut guard = self.subscriptions.lock().unwrap();
        let before = guard.len();
        guard.retain(|s| s.token_id != token_id);
        let removed = before - guard.len();
        if removed > 0 {
            self.persist_locked(&guard);
        }
        removed
    }

    pub fn clear_all(&self) -> usize {
        let mut guard = self.subscriptions.lock().unwrap();
        let n = guard.len();
        if n > 0 {
            guard.clear();
            self.persist_locked(&guard);
        }
        n
    }

    /// Failure-streak dedup: dispatches at most once per consecutive identical error cause per session+provider.
    pub fn should_dispatch_error(&self, session_id: &str, provider: &str, raw_reason: &str) -> bool {
        let key = (session_id.to_string(), provider.to_string());
        let reason_key = normalize_reason_key(raw_reason);
        let mut guard = self.error_streaks.lock().unwrap();
        if guard.get(&key).map(|prev| prev == &reason_key).unwrap_or(false) {
            return false;
        }
        guard.insert(key, reason_key);
        true
    }

    pub fn reset_error_streak(&self, session_id: &str, provider: &str) {
        let key = (session_id.to_string(), provider.to_string());
        self.error_streaks.lock().unwrap().remove(&key);
    }

    /// Quota-cycle dedup: suppresses duplicate near-limit notifications within ±10 minutes of `resets_at_unix`.
    pub fn should_dispatch_quota(&self, provider: &str, bucket: &str, resets_at_unix: i64) -> bool {
        let key = (provider.to_string(), bucket.to_string());
        let mut guard = self.quota_notified.lock().unwrap();
        if let Some(&prev) = guard.get(&key) {
            if (resets_at_unix - prev).abs() <= QUOTA_DEDUP_WINDOW_SECS {
                return false;
            }
        }
        guard.insert(key, resets_at_unix);
        true
    }

    pub async fn notify_quota_near_limit(
        &self,
        provider: &str,
        bucket: &str,
        resets_at_unix: i64,
    ) -> PushDispatchReport {
        if !self.should_dispatch_quota(provider, bucket, resets_at_unix) {
            return PushDispatchReport::default();
        }
        let env = ZeroPayloadEnvelope::new("quota_near_limit", &self.pc_fingerprint, "", provider);
        self.dispatch_envelope(env).await
    }

    pub async fn notify_schedule_attention(
        &self,
        session_id: &str,
        provider: &str,
    ) -> PushDispatchReport {
        let env = ZeroPayloadEnvelope::new(
            "schedule_attention",
            &self.pc_fingerprint,
            session_id,
            provider,
        );
        self.dispatch_envelope(env).await
    }

    pub async fn dispatch_envelope(&self, envelope: ZeroPayloadEnvelope) -> PushDispatchReport {
        let targets = self.subscriptions.lock().unwrap().clone();
        self.dispatch_to_records(targets, envelope).await
    }

    pub async fn dispatch_to_token(
        &self,
        token_id: &str,
        envelope: ZeroPayloadEnvelope,
    ) -> PushDispatchReport {
        let targets: Vec<PushSubscriptionRecord> = self
            .subscriptions
            .lock()
            .unwrap()
            .iter()
            .filter(|s| s.token_id == token_id)
            .cloned()
            .collect();
        self.dispatch_to_records(targets, envelope).await
    }

    async fn dispatch_to_records(
        &self,
        targets: Vec<PushSubscriptionRecord>,
        envelope: ZeroPayloadEnvelope,
    ) -> PushDispatchReport {
        if targets.is_empty() {
            return PushDispatchReport::default();
        }
        let payload_bytes = match serde_json::to_vec(&envelope) {
            Ok(b) => b,
            Err(e) => {
                return PushDispatchReport {
                    attempted: 0,
                    delivered: 0,
                    pruned: 0,
                    errors: vec![e.to_string()],
                };
            }
        };

        let is_urgent = matches!(
            envelope.kind.as_str(),
            "approval_required" | "session_error" | "schedule_attention"
        );
        let ttl = if envelope.kind == "approval_required" {
            "60"
        } else {
            "300"
        };
        let urgency = if is_urgent { "high" } else { "normal" };

        let mut report = PushDispatchReport {
            attempted: targets.len(),
            ..Default::default()
        };
        let mut expired_ids: Vec<String> = Vec::new();

        for sub in targets {
            let res = match sub.channel {
                PushChannel::WebPush => {
                    self.send_web_push(&sub, &payload_bytes, ttl, urgency)
                        .await
                }
                PushChannel::UnifiedPush => {
                    self.send_unified_push(&sub, &payload_bytes, is_urgent)
                        .await
                }
            };
            match res {
                Ok(status) if status.is_success() => {
                    report.delivered += 1;
                }
                Ok(status) if status.as_u16() == 404 || status.as_u16() == 410 => {
                    expired_ids.push(sub.id);
                    report.pruned += 1;
                }
                Ok(status) => {
                    report.errors.push(format!("HTTP {}", status.as_u16()));
                }
                Err(e) => {
                    report.errors.push(e);
                }
            }
        }

        if !expired_ids.is_empty() {
            let mut guard = self.subscriptions.lock().unwrap();
            guard.retain(|s| !expired_ids.contains(&s.id));
            self.persist_locked(&guard);
        }

        report
    }

    async fn send_web_push(
        &self,
        sub: &PushSubscriptionRecord,
        payload_bytes: &[u8],
        ttl: &str,
        urgency: &str,
    ) -> Result<reqwest::StatusCode, String> {
        let (_, origin) = validate_push_endpoint(&sub.endpoint, self.allow_localhost_http)?;
        let p256dh = sub
            .p256dh
            .as_deref()
            .ok_or_else(|| "Missing p256dh".to_string())?;
        let auth = sub
            .auth
            .as_deref()
            .ok_or_else(|| "Missing auth".to_string())?;
        let body = encrypt_rfc8291_aes128gcm(p256dh, auth, payload_bytes)?;
        let auth_hdr = self.vapid.build_authorization(&origin)?;

        let resp = self
            .http
            .post(&sub.endpoint)
            .header("Content-Type", "application/octet-stream")
            .header("Content-Encoding", "aes128gcm")
            .header("TTL", ttl)
            .header("Urgency", urgency)
            .header("Authorization", auth_hdr)
            .body(body)
            .send()
            .await
            .map_err(|e| format!("WebPush request failed: {}", e))?;
        Ok(resp.status())
    }

    async fn send_unified_push(
        &self,
        sub: &PushSubscriptionRecord,
        payload_bytes: &[u8],
        is_urgent: bool,
    ) -> Result<reqwest::StatusCode, String> {
        validate_push_endpoint(&sub.endpoint, self.allow_localhost_http)?;
        let mut req = self
            .http
            .post(&sub.endpoint)
            .header("Content-Type", "application/json")
            .header("X-Priority", if is_urgent { "high" } else { "default" })
            .body(payload_bytes.to_vec());
        if let Some(ref tok) = sub.auth_token {
            if !tok.trim().is_empty() {
                req = req.header("Authorization", format!("Bearer {}", tok.trim()));
            }
        }
        let resp = req
            .send()
            .await
            .map_err(|e| format!("UnifiedPush request failed: {}", e))?;
        Ok(resp.status())
    }

    pub fn start_event_listener(self: Arc<Self>, sessions: Arc<SessionManager>) {
        let mut rx = sessions.subscribe_pc_events();
        tokio::spawn(async move {
            loop {
                match rx.recv().await {
                    Ok(msg) => {
                        let session_id = msg
                            .get("session_id")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .to_string();
                        let provider = msg
                            .get("provider")
                            .and_then(|v| v.as_str())
                            .unwrap_or("antigravity")
                            .to_string();
                        let ev = match msg.get("event") {
                            Some(v) => v,
                            None => continue,
                        };
                        let ev_type = ev.get("type").and_then(|v| v.as_str()).unwrap_or("");
                        match ev_type {
                            "approval_required" => {
                                self.reset_error_streak(&session_id, &provider);
                                if self.subscription_count() == 0 {
                                    continue;
                                }
                                let env = ZeroPayloadEnvelope::new(
                                    "approval_required",
                                    &self.pc_fingerprint,
                                    &session_id,
                                    &provider,
                                );
                                let svc = Arc::clone(&self);
                                tokio::spawn(async move {
                                    let _ = svc.dispatch_envelope(env).await;
                                });
                            }
                            "turn_complete" => {
                                self.reset_error_streak(&session_id, &provider);
                                if self.subscription_count() == 0 {
                                    continue;
                                }
                                let env = ZeroPayloadEnvelope::new(
                                    "turn_complete",
                                    &self.pc_fingerprint,
                                    &session_id,
                                    &provider,
                                );
                                let svc = Arc::clone(&self);
                                tokio::spawn(async move {
                                    let _ = svc.dispatch_envelope(env).await;
                                });
                            }
                            "rate_limits_updated" => {
                                if let Some(pid) = gravity_remote_core::providers::ProviderId::from_str_loose(&provider) {
                                    if let Some(buckets) = ev.get("buckets") {
                                        let stats = sessions.stats_engine();
                                        stats.record_quota_buckets(pid, buckets);
                                        let alerts = stats.check_new_near_limit_alerts();
                                        for alert in alerts {
                                            sessions.broadcast_pc_event(serde_json::json!({
                                                "type": "quota_near_limit",
                                                "provider": alert.provider,
                                                "bucket": alert.bucket,
                                                "plan_tier": alert.plan_tier,
                                                "remaining_pct": alert.remaining_pct,
                                                "threshold_pct": alert.threshold_pct,
                                                "resets_at": alert.resets_at,
                                                "resets_at_unix": alert.resets_at_unix,
                                                "message": alert.message,
                                            }));
                                            if self.subscription_count() > 0 {
                                                let svc = Arc::clone(&self);
                                                tokio::spawn(async move {
                                                    let _ = svc
                                                        .notify_quota_near_limit(
                                                            &alert.provider,
                                                            &alert.bucket,
                                                            alert.resets_at_unix,
                                                        )
                                                        .await;
                                                });
                                            }
                                        }
                                    }
                                }
                            }
                            "error" => {
                                let reason = ev
                                    .get("message")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("unknown_error");
                                if !self.should_dispatch_error(&session_id, &provider, reason) {
                                    continue;
                                }
                                if self.subscription_count() == 0 {
                                    continue;
                                }
                                let env = ZeroPayloadEnvelope::new(
                                    "session_error",
                                    &self.pc_fingerprint,
                                    &session_id,
                                    &provider,
                                );
                                let svc = Arc::clone(&self);
                                tokio::spawn(async move {
                                    let _ = svc.dispatch_envelope(env).await;
                                });
                            }
                            _ => {}
                        }
                    }
                    Err(broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(broadcast::error::RecvError::Closed) => break,
                }
            }
        });
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::{Arc, Mutex as StdMutex};

    use ring::signature::{UnparsedPublicKey as SigPublicKey, ECDSA_P256_SHA256_FIXED};
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    use gravity_remote_core::config::BridgeConfig;

    fn decrypt_rfc8291_aes128gcm_for_test(
        ua_priv: EphemeralPrivateKey,
        ua_pub: &[u8],
        auth_secret: &[u8],
        blob: &[u8],
    ) -> Result<Vec<u8>, String> {
        if blob.len() < 16 + 4 + 1 + 65 + 17 {
            return Err("Ciphertext too short".to_string());
        }
        let salt = &blob[0..16];
        let idlen = blob[20] as usize;
        if idlen != 65 {
            return Err(format!("Unexpected idlen {}", idlen));
        }
        let as_pub = &blob[21..21 + 65];
        let mut ciphertext = blob[21 + 65..].to_vec();

        let peer_pub = UnparsedPublicKey::new(&ECDH_P256, as_pub);
        let ikm = agree_ephemeral(ua_priv, &peer_pub, |shared| {
            let auth_salt = Salt::new(HKDF_SHA256, auth_secret);
            let prk_key = auth_salt.extract(shared);
            let mut key_info = Vec::with_capacity(14 + 65 + 65);
            key_info.extend_from_slice(b"WebPush: info\0");
            key_info.extend_from_slice(ua_pub);
            key_info.extend_from_slice(as_pub);
            let slices = [key_info.as_slice()];
            let okm = prk_key.expand(&slices, HkdfLen(32)).unwrap();
            let mut buf = [0u8; 32];
            okm.fill(&mut buf).unwrap();
            buf
        })
        .map_err(|_| "agree_ephemeral decrypt failed".to_string())?;

        let msg_salt = Salt::new(HKDF_SHA256, salt);
        let prk = msg_salt.extract(&ikm);
        let mut cek = [0u8; 16];
        prk.expand(&[b"Content-Encoding: aes128gcm\0".as_slice()], HkdfLen(16))
            .unwrap()
            .fill(&mut cek)
            .unwrap();
        let mut nonce = [0u8; 12];
        prk.expand(&[b"Content-Encoding: nonce\0".as_slice()], HkdfLen(12))
            .unwrap()
            .fill(&mut nonce)
            .unwrap();

        let key = LessSafeKey::new(UnboundKey::new(&AES_128_GCM, &cek).unwrap());
        let plain_padded = key
            .open_in_place(
                Nonce::assume_unique_for_key(nonce),
                Aad::empty(),
                &mut ciphertext,
            )
            .map_err(|_| "AES-128-GCM decrypt failed".to_string())?;
        let end = plain_padded
            .iter()
            .rposition(|&b| b == 0x02)
            .ok_or_else(|| "Missing RFC 8188 0x02 delimiter".to_string())?;
        Ok(plain_padded[..end].to_vec())
    }

    #[test]
    fn test_rfc8291_aes128gcm_encrypt_decrypt_roundtrip_and_zero_leak() {
        let rng = SystemRandom::new();
        let ua_priv = EphemeralPrivateKey::generate(&ECDH_P256, &rng).unwrap();
        let ua_pub = ua_priv.compute_public_key().unwrap();
        let mut auth_secret = [0u8; 16];
        OsRng.fill_bytes(&mut auth_secret);

        let p256dh_b64 = URL_SAFE_NO_PAD.encode(ua_pub.as_ref());
        let auth_b64 = URL_SAFE_NO_PAD.encode(auth_secret);

        let envelope = ZeroPayloadEnvelope::new(
            "approval_required",
            "deadbeef1234",
            "sess-123",
            "claude_code",
        );
        let plain = serde_json::to_vec(&envelope).unwrap();
        let secret_marker = "SECRET_PROMPT_OR_API_KEY";
        let plain_str = String::from_utf8_lossy(&plain);
        assert!(!plain_str.contains(secret_marker));

        let encrypted = encrypt_rfc8291_aes128gcm(&p256dh_b64, &auth_b64, &plain).unwrap();
        assert!(!encrypted.windows(12).any(|w| w == b"approval_req"));

        let decrypted = decrypt_rfc8291_aes128gcm_for_test(
            ua_priv,
            ua_pub.as_ref(),
            &auth_secret,
            &encrypted,
        )
        .unwrap();
        let decoded: ZeroPayloadEnvelope = serde_json::from_slice(&decrypted).unwrap();
        assert_eq!(decoded, envelope);
    }

    #[test]
    fn test_vapid_es256_jwt_signature_validates_with_public_key() {
        let signer = VapidSigner::load_or_create(false).unwrap();
        let auth_header = signer.build_authorization("https://updates.push.services.mozilla.com").unwrap();
        assert!(auth_header.starts_with("vapid t="));
        let rest = auth_header.strip_prefix("vapid t=").unwrap();
        let (jwt, key_part) = rest.split_once(", k=").unwrap();
        assert_eq!(key_part, signer.public_key_b64url());

        let parts: Vec<&str> = jwt.split('.').collect();
        assert_eq!(parts.len(), 3);
        let signing_input = format!("{}.{}", parts[0], parts[1]);
        let sig_bytes = URL_SAFE_NO_PAD.decode(parts[2]).unwrap();
        let pub_bytes = URL_SAFE_NO_PAD.decode(key_part).unwrap();

        let claims: serde_json::Value =
            serde_json::from_slice(&URL_SAFE_NO_PAD.decode(parts[1]).unwrap()).unwrap();
        assert_eq!(
            claims["aud"],
            "https://updates.push.services.mozilla.com"
        );

        let verifier = SigPublicKey::new(&ECDSA_P256_SHA256_FIXED, &pub_bytes);
        verifier
            .verify(signing_input.as_bytes(), &sig_bytes)
            .expect("VAPID ES256 signature must verify");
    }

    #[test]
    fn test_failure_streak_dedup_and_quota_10min_dedup() {
        let svc = PushService::new("abc123def456".to_string(), false, true);

        // Same normalized error twice in a row -> 2nd suppressed
        assert!(svc.should_dispatch_error("s1", "codex", "Network timeout after 5000ms"));
        assert!(!svc.should_dispatch_error("s1", "codex", "Network timeout after 8000ms"));
        // Different error cause -> dispatched
        assert!(svc.should_dispatch_error("s1", "codex", "Authentication expired"));
        // Reset on success -> original cause can fire again
        svc.reset_error_streak("s1", "codex");
        assert!(svc.should_dispatch_error("s1", "codex", "Network timeout after 3000ms"));

        // Quota dedup within +/- 10m of resets_at
        assert!(svc.should_dispatch_quota("claude_code", "5h", 1_700_000_000));
        assert!(!svc.should_dispatch_quota("claude_code", "5h", 1_700_000_300));
        assert!(svc.should_dispatch_quota("claude_code", "5h", 1_700_001_000));
    }

    #[tokio::test]
    async fn test_ec76_push_dispatch_revocation_and_410_prune() {
        #[derive(Clone)]
        struct CapturedReq {
            path: String,
            headers: String,
            body: Vec<u8>,
        }

        let captured: Arc<StdMutex<Vec<CapturedReq>>> = Arc::new(StdMutex::new(Vec::new()));
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        let cap_clone = Arc::clone(&captured);

        let mock_srv = tokio::spawn(async move {
            loop {
                let Ok((mut sock, _)) = listener.accept().await else {
                    break;
                };
                let cap = Arc::clone(&cap_clone);
                tokio::spawn(async move {
                    let mut buf = vec![0u8; 8192];
                    let mut total = 0usize;
                    let mut header_end = None;
                    let mut content_len = 0usize;
                    loop {
                        let n = sock.read(&mut buf[total..]).await.unwrap_or(0);
                        if n == 0 {
                            break;
                        }
                        total += n;
                        if header_end.is_none() {
                            if let Some(pos) = buf[..total].windows(4).position(|w| w == b"\r\n\r\n") {
                                header_end = Some(pos + 4);
                                let hdr_str = String::from_utf8_lossy(&buf[..pos]).to_string();
                                for line in hdr_str.lines() {
                                    if let Some((k, v)) = line.split_once(':') {
                                        if k.trim().eq_ignore_ascii_case("content-length") {
                                            content_len = v.trim().parse().unwrap_or(0);
                                        }
                                    }
                                }
                            }
                        }
                        if let Some(he) = header_end {
                            if total >= he + content_len {
                                break;
                            }
                        }
                    }
                    let he = header_end.unwrap_or(total);
                    let hdr_str = String::from_utf8_lossy(&buf[..he]).to_string();
                    let first_line = hdr_str.lines().next().unwrap_or("");
                    let path = first_line.split_whitespace().nth(1).unwrap_or("").to_string();
                    let body = buf[he..total.min(he + content_len)].to_vec();
                    cap.lock().unwrap().push(CapturedReq {
                        path: path.clone(),
                        headers: hdr_str,
                        body,
                    });
                    let resp = if path == "/gone" {
                        "HTTP/1.1 410 Gone\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    } else {
                        "HTTP/1.1 201 Created\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    };
                    let _ = sock.write_all(resp.as_bytes()).await;
                });
            }
        });

        let push = Arc::new(PushService::new("fp1234567890".to_string(), false, true));

        let rng = SystemRandom::new();
        let ua_priv = EphemeralPrivateKey::generate(&ECDH_P256, &rng).unwrap();
        let ua_pub = ua_priv.compute_public_key().unwrap();
        let mut auth_secret = [0u8; 16];
        OsRng.fill_bytes(&mut auth_secret);

        push.upsert_subscription(
            "tok_1",
            RegisterPushSubscriptionReq {
                channel: PushChannel::UnifiedPush,
                endpoint: format!("http://127.0.0.1:{}/up", port),
                p256dh: None,
                auth: None,
                auth_token: Some("up_secret".to_string()),
                device_name: Some("Pixel".to_string()),
            },
        )
        .unwrap();

        push.upsert_subscription(
            "tok_1",
            RegisterPushSubscriptionReq {
                channel: PushChannel::WebPush,
                endpoint: format!("http://127.0.0.1:{}/wp", port),
                p256dh: Some(URL_SAFE_NO_PAD.encode(ua_pub.as_ref())),
                auth: Some(URL_SAFE_NO_PAD.encode(auth_secret)),
                auth_token: None,
                device_name: Some("iPhone".to_string()),
            },
        )
        .unwrap();

        push.upsert_subscription(
            "tok_1",
            RegisterPushSubscriptionReq {
                channel: PushChannel::UnifiedPush,
                endpoint: format!("http://127.0.0.1:{}/gone", port),
                p256dh: None,
                auth: None,
                auth_token: None,
                device_name: Some("Stale".to_string()),
            },
        )
        .unwrap();

        let cfg = std::sync::Arc::new(std::sync::RwLock::new(BridgeConfig {
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        }));
        let sessions = Arc::new(SessionManager::new_with_persistence(cfg, false));
        Arc::clone(&push).start_event_listener(Arc::clone(&sessions));

        let sid = sessions.create_test_session(10);
        sessions
            .send_prompt(&sid, "__TRIGGER_APPROVAL__ rm -rf /tmp/secret_prompt_check".to_string())
            .await
            .unwrap();

        // Wait up to 2s for all 3 mock deliveries
        for _ in 0..40 {
            if captured.lock().unwrap().len() >= 3 {
                break;
            }
            tokio::time::sleep(Duration::from_millis(50)).await;
        }

        let reqs = captured.lock().unwrap().clone();
        assert_eq!(reqs.len(), 3, "Expected 3 push requests, got {}", reqs.len());

        let up_req = reqs.iter().find(|r| r.path == "/up").unwrap();
        let up_body_str = String::from_utf8_lossy(&up_req.body);
        assert!(!up_body_str.contains("secret_prompt_check"));
        assert!(!up_body_str.contains("rm -rf"));
        let up_json: ZeroPayloadEnvelope = serde_json::from_slice(&up_req.body).unwrap();
        assert_eq!(up_json.v, 1);
        assert_eq!(up_json.kind, "approval_required");
        assert_eq!(up_json.pc_fp, "fp1234567890");
        assert_eq!(up_json.session_id, sid);

        let wp_req = reqs.iter().find(|r| r.path == "/wp").unwrap();
        assert!(wp_req.headers.to_ascii_lowercase().contains("content-encoding: aes128gcm"));
        assert!(wp_req.headers.to_ascii_lowercase().contains("authorization: vapid t="));
        let wp_plain = decrypt_rfc8291_aes128gcm_for_test(
            ua_priv,
            ua_pub.as_ref(),
            &auth_secret,
            &wp_req.body,
        )
        .unwrap();
        let wp_json: ZeroPayloadEnvelope = serde_json::from_slice(&wp_plain).unwrap();
        assert_eq!(wp_json.kind, "approval_required");

        // 410 Gone subscription must have been automatically pruned
        assert_eq!(push.subscription_count(), 2);

        // Device revocation must purge remaining subscriptions for tok_1
        assert_eq!(push.remove_by_token_id("tok_1"), 2);
        assert_eq!(push.subscription_count(), 0);

        mock_srv.abort();
    }
}
