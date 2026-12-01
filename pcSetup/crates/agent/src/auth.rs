use std::collections::HashMap;
use std::fs;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{Duration, Instant};

use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use gravity_remote_core::config::tokens_file_path;

const MAX_PIN_ATTEMPTS: u32 = 5;
const LOCKOUT_SECS: u64 = 300;

#[derive(Debug, Clone, Serialize, Deserialize)]
struct StoredToken {
    token_hash: String,
    expires_at_unix: i64,
    #[serde(default = "default_token_id")]
    token_id: String,
    #[serde(default)]
    device_name: String,
    #[serde(default)]
    created_at: String,
    #[serde(default)]
    last_used_at: String,
    #[serde(default)]
    last_ip: String,
}

fn default_token_id() -> String {
    String::new()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PairedDeviceInfo {
    pub token_id: String,
    pub device_name: String,
    pub created_at: String,
    pub last_used_at: String,
    pub last_ip: String,
    pub expires_at: String,
}

#[derive(Debug, Default)]
struct PinRateLimit {
    failures: u32,
    locked_until: Option<Instant>,
}

pub struct AuthManager {
    pairing_pin: String,
    ttl_hours: u64,
    tokens_path: Option<PathBuf>,
    tokens: Mutex<HashMap<String, StoredToken>>,
    rate_limit: Mutex<HashMap<String, PinRateLimit>>,
}

#[derive(Debug)]
pub enum PairError {
    LockedOut(u64),
    InvalidPin,
}

impl AuthManager {
    pub fn new(pairing_pin: String, ttl_hours: u64, persist: bool) -> Self {
        let tokens_path = if persist { Some(tokens_file_path()) } else { None };
        let mut initial = HashMap::new();
        if let Some(ref p) = tokens_path {
            if let Ok(raw) = fs::read_to_string(p) {
                if let Ok(list) = serde_json::from_str::<Vec<StoredToken>>(&raw) {
                    let now = chrono::Utc::now().timestamp();
                    for mut item in list {
                        if item.expires_at_unix > now {
                            if item.token_id.is_empty() {
                                item.token_id = item.token_hash.chars().take(12).collect();
                            }
                            initial.insert(item.token_hash.clone(), item);
                        }
                    }
                }
            }
        }
        Self {
            pairing_pin,
            ttl_hours,
            tokens_path,
            tokens: Mutex::new(initial),
            rate_limit: Mutex::new(HashMap::new()),
        }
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
        {
            let mut rl = self.rate_limit.lock().unwrap();
            let entry = rl.entry(client_key.to_string()).or_default();
            if let Some(until) = entry.locked_until {
                if Instant::now() < until {
                    let rem = until.saturating_duration_since(Instant::now()).as_secs().max(1);
                    return Err(PairError::LockedOut(rem));
                }
                entry.failures = 0;
                entry.locked_until = None;
            }
        }

        if pin != self.pairing_pin {
            let mut rl = self.rate_limit.lock().unwrap();
            let entry = rl.entry(client_key.to_string()).or_default();
            entry.failures += 1;
            if entry.failures >= MAX_PIN_ATTEMPTS {
                entry.locked_until = Some(Instant::now() + Duration::from_secs(LOCKOUT_SECS));
                return Err(PairError::LockedOut(LOCKOUT_SECS));
            }
            return Err(PairError::InvalidPin);
        }

        {
            let mut rl = self.rate_limit.lock().unwrap();
            rl.remove(client_key);
        }

        let mut raw_bytes = [0u8; 32];
        rand::thread_rng().fill_bytes(&mut raw_bytes);
        let token = hex::encode(raw_bytes);
        let hash = sha256_hex(&token);
        let now_dt = chrono::Utc::now();
        let expires_dt = now_dt + chrono::Duration::hours(self.ttl_hours as i64);
        let expires_unix = expires_dt.timestamp();
        let token_id: String = hash.chars().take(12).collect();
        let clean_name = device_name
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .unwrap_or("Mobile Device")
            .to_string();

        let record = StoredToken {
            token_hash: hash.clone(),
            expires_at_unix: expires_unix,
            token_id,
            device_name: clean_name,
            created_at: now_dt.to_rfc3339(),
            last_used_at: now_dt.to_rfc3339(),
            last_ip: client_key.to_string(),
        };

        {
            let mut guard = self.tokens.lock().unwrap();
            let now = now_dt.timestamp();
            guard.retain(|_, st| st.expires_at_unix > now);
            guard.insert(hash, record);
            self.persist_locked(&guard);
        }

        Ok((token, expires_dt.to_rfc3339()))
    }

    pub fn verify_token(&self, token: &str) -> bool {
        self.verify_token_with_ip(token, None)
    }

    pub fn verify_token_with_ip(&self, token: &str, client_ip: Option<&str>) -> bool {
        if token.is_empty() {
            return false;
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
                return true;
            }
            guard.remove(&hash);
            self.persist_locked(&guard);
        }
        false
    }

    pub fn refresh_token(&self, current_token: &str, client_ip: Option<&str>) -> Option<(String, String)> {
        if current_token.is_empty() {
            return None;
        }
        let old_hash = sha256_hex(current_token);
        let now_dt = chrono::Utc::now();
        let now = now_dt.timestamp();
        let mut guard = self.tokens.lock().unwrap();
        let old_record = guard.get(&old_hash)?.clone();
        if old_record.expires_at_unix <= now {
            guard.remove(&old_hash);
            self.persist_locked(&guard);
            return None;
        }

        let mut raw_bytes = [0u8; 32];
        rand::thread_rng().fill_bytes(&mut raw_bytes);
        let new_token = hex::encode(raw_bytes);
        let new_hash = sha256_hex(&new_token);
        let expires_dt = now_dt + chrono::Duration::hours(self.ttl_hours as i64);

        guard.remove(&old_hash);
        guard.insert(
            new_hash.clone(),
            StoredToken {
                token_hash: new_hash,
                expires_at_unix: expires_dt.timestamp(),
                token_id: old_record.token_id,
                device_name: old_record.device_name,
                created_at: old_record.created_at,
                last_used_at: now_dt.to_rfc3339(),
                last_ip: client_ip.unwrap_or(&old_record.last_ip).to_string(),
            },
        );
        self.persist_locked(&guard);
        Some((new_token, expires_dt.to_rfc3339()))
    }

    pub fn list_devices(&self) -> Vec<PairedDeviceInfo> {
        let now = chrono::Utc::now().timestamp();
        let guard = self.tokens.lock().unwrap();
        let mut list: Vec<PairedDeviceInfo> = guard
            .values()
            .filter(|st| st.expires_at_unix > now)
            .map(|st| {
                let exp_str = chrono::DateTime::<chrono::Utc>::from_timestamp(st.expires_at_unix, 0)
                    .map(|dt| dt.to_rfc3339())
                    .unwrap_or_default();
                PairedDeviceInfo {
                    token_id: st.token_id.clone(),
                    device_name: st.device_name.clone(),
                    created_at: st.created_at.clone(),
                    last_used_at: st.last_used_at.clone(),
                    last_ip: st.last_ip.clone(),
                    expires_at: exp_str,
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
            self.persist_locked(&guard);
        }
        removed
    }

    fn persist_locked(&self, map: &HashMap<String, StoredToken>) {
        if let Some(ref path) = self.tokens_path {
            if let Some(parent) = path.parent() {
                let _ = fs::create_dir_all(parent);
            }
            let list: Vec<StoredToken> = map.values().cloned().collect();
            if let Ok(json) = serde_json::to_string_pretty(&list) {
                let tmp = path.with_extension("json.tmp");
                if fs::write(&tmp, &json).is_ok() {
                    let _ = fs::rename(&tmp, path);
                }
            }
        }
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
            assert!(matches!(auth.pair_with_pin("127.0.0.1", "000000"), Err(PairError::InvalidPin)), "attempt {}", i);
        }
        assert!(matches!(auth.pair_with_pin("127.0.0.1", "000000"), Err(PairError::LockedOut(_))));
        let (tok, _) = auth.pair_with_pin("other", "482910").unwrap();
        assert!(auth.verify_token(&tok));
        assert!(!auth.verify_token("bad_token"));

        let devs = auth.list_devices();
        assert_eq!(devs.len(), 1);
        let (new_tok, _) = auth.refresh_token(&tok, Some("192.168.1.9")).unwrap();
        assert!(!auth.verify_token(&tok));
        assert!(auth.verify_token(&new_tok));
        assert!(auth.revoke_device(&devs[0].token_id));
        assert!(!auth.verify_token(&new_tok));
    }
}
