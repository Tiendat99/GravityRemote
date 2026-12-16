use std::collections::{HashMap, VecDeque};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::Value;

use gravity_remote_core::providers::ProviderId;

/// Default warm park TTL (60m + 5m linger matching 1h Anthropic/provider prompt cache).
pub const DEFAULT_WARM_TTL_SECS: u64 = 60 * 60;
pub const DEFAULT_WARM_LINGER_SECS: u64 = 5 * 60;
pub const IDLE_AUTO_COMPACT_WARM_SECS: u64 = 55 * 60;
pub const IDLE_AUTO_COMPACT_HIGH_CTX_SECS: u64 = 5 * 60;

/// Tracks abnormal driver exits in a 60s sliding window; 3 crashes open a 60s cooldown (EC-83).
#[derive(Debug, Default)]
pub struct CrashLoopBreaker {
    windows: HashMap<String, VecDeque<Instant>>,
    cooldown_until: HashMap<String, Instant>,
}

impl CrashLoopBreaker {
    pub fn record_abnormal_exit(&mut self, key: &str, now: Instant) -> Option<u64> {
        let q = self.windows.entry(key.to_string()).or_default();
        while let Some(&front) = q.front() {
            if now.saturating_duration_since(front) > Duration::from_secs(60) {
                q.pop_front();
            } else {
                break;
            }
        }
        q.push_back(now);
        if q.len() >= 3 {
            let until = now + Duration::from_secs(60);
            self.cooldown_until.insert(key.to_string(), until);
            q.clear();
            return Some(60);
        }
        None
    }

    pub fn remaining_cooldown_secs(&mut self, key: &str, now: Instant) -> Option<u64> {
        if let Some(&until) = self.cooldown_until.get(key) {
            if until > now {
                return Some((until - now).as_secs().max(1));
            }
            self.cooldown_until.remove(key);
        }
        None
    }

    pub fn reset(&mut self, key: &str) {
        self.windows.remove(key);
        self.cooldown_until.remove(key);
    }
}

/// Fingerprint matching a warm parked CLI process to a session's active turn configuration.
pub fn compute_turn_config_fingerprint(
    provider: ProviderId,
    model: &str,
    mode: &str,
    effort: Option<&str>,
    cwd: &str,
) -> String {
    format!(
        "{}|{}|{}|{}|{}",
        provider.as_str(),
        model.trim(),
        mode.trim(),
        effort.unwrap_or("").trim(),
        cwd.trim().to_ascii_lowercase()
    )
}

#[derive(Debug, Clone)]
pub struct WarmParkedEntry {
    pub session_id: String,
    pub fingerprint: String,
    pub parked_at: Instant,
    pub last_used_at: Instant,
    pub has_background_task: bool,
    pub has_open_gate: bool,
    pub last_compacted_at: Option<Instant>,
}

#[derive(Debug, Default)]
pub struct WarmPoolManager {
    entries: HashMap<String, WarmParkedEntry>,
}

impl WarmPoolManager {
    pub fn mark_warm(
        &mut self,
        session_id: &str,
        fingerprint: String,
        now: Instant,
        has_background_task: bool,
        has_open_gate: bool,
    ) {
        let entry = self
            .entries
            .entry(session_id.to_string())
            .or_insert_with(|| WarmParkedEntry {
                session_id: session_id.to_string(),
                fingerprint: fingerprint.clone(),
                parked_at: now,
                last_used_at: now,
                has_background_task,
                has_open_gate,
                last_compacted_at: None,
            });
        entry.fingerprint = fingerprint;
        entry.last_used_at = now;
        entry.has_background_task = has_background_task;
        entry.has_open_gate = has_open_gate;
    }

    pub fn can_reuse_warm(&self, session_id: &str, fingerprint: &str, now: Instant) -> bool {
        let Some(entry) = self.entries.get(session_id) else {
            return false;
        };
        let ttl = Duration::from_secs(DEFAULT_WARM_TTL_SECS + DEFAULT_WARM_LINGER_SECS);
        entry.fingerprint == fingerprint && now.saturating_duration_since(entry.last_used_at) <= ttl
    }

    pub fn evict_candidates(&self, now: Instant, ttl: Duration) -> Vec<String> {
        self.entries
            .values()
            .filter(|e| {
                !e.has_background_task
                    && !e.has_open_gate
                    && now.saturating_duration_since(e.last_used_at) >= ttl
            })
            .map(|e| e.session_id.clone())
            .collect()
    }

    pub fn mark_compacted(&mut self, session_id: &str, now: Instant) {
        if let Some(entry) = self.entries.get_mut(session_id) {
            entry.last_compacted_at = Some(now);
        }
    }

    pub fn remove(&mut self, session_id: &str) {
        self.entries.remove(session_id);
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BurnForecast {
    pub is_cold: bool,
    #[serde(default)]
    pub reason: Option<String>,
    pub idle_minutes: u64,
    pub estimated_cold_write_tokens: u64,
    pub message_vi: String,
    pub message_en: String,
}

/// Predicts whether the next prompt on a session will incur a cold prompt-cache write (EC-84).
pub fn compute_burn_forecast(
    idle_secs: u64,
    warm_ttl_secs: u64,
    context_used: Option<u64>,
    model_changed: bool,
    reopened: bool,
) -> BurnForecast {
    let idle_minutes = idle_secs / 60;
    let est_tokens = context_used.unwrap_or(0);
    let reason = if model_changed {
        Some("model_changed".to_string())
    } else if reopened {
        Some("reopened".to_string())
    } else if idle_secs >= warm_ttl_secs {
        Some("idle_expired".to_string())
    } else {
        None
    };

    let is_cold = reason.is_some() && est_tokens >= 2_000;
    let tok_k = ((est_tokens + 500) / 1000).max(1);
    let (message_vi, message_en) = if is_cold {
        let vi = match reason.as_deref() {
            Some("model_changed") => format!(
                "Đã đổi model — gửi tiếp sẽ ghi mới ~{}k token",
                tok_k
            ),
            Some("reopened") => format!(
                "Phiên vừa mở lại — gửi tiếp sẽ ghi mới ~{}k token",
                tok_k
            ),
            _ => format!(
                "Phiên nguội {}p — gửi tiếp sẽ ghi mới ~{}k token",
                idle_minutes.max(1),
                tok_k
            ),
        };
        let en = match reason.as_deref() {
            Some("model_changed") => format!(
                "Model changed — next send writes ~{}k cold tokens",
                tok_k
            ),
            Some("reopened") => format!(
                "Session reopened — next send writes ~{}k cold tokens",
                tok_k
            ),
            _ => format!(
                "Idle {}m — next send writes ~{}k cold tokens",
                idle_minutes.max(1),
                tok_k
            ),
        };
        (vi, en)
    } else {
        (String::new(), String::new())
    };

    BurnForecast {
        is_cold,
        reason,
        idle_minutes,
        estimated_cold_write_tokens: if is_cold { est_tokens } else { 0 },
        message_vi,
        message_en,
    }
}

/// Evaluates whether idle auto-compact should trigger while a session is still warm (EC-84).
pub fn should_trigger_idle_auto_compact(
    idle_secs: u64,
    context_used: u64,
    context_size: u64,
    last_compacted_elapsed_secs: Option<u64>,
    near_limit_active: bool,
    provider_supports_idle_compact: bool,
) -> bool {
    if !provider_supports_idle_compact || near_limit_active || context_size == 0 {
        return false;
    }
    if let Some(since_compact) = last_compacted_elapsed_secs {
        if since_compact < 15 * 60 {
            return false;
        }
    }
    let ctx_pct = (context_used.saturating_mul(100)) / context_size.max(1);
    let near_cache_expiry = idle_secs >= IDLE_AUTO_COMPACT_WARM_SECS && context_used >= 20_000;
    let high_context_idle = ctx_pct >= 90 && idle_secs >= IDLE_AUTO_COMPACT_HIGH_CTX_SECS;
    near_cache_expiry || high_context_idle
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct HeldCard {
    pub session_id: String,
    pub request_id: String,
    pub card_kind: String, // "approval" | "choice"
    pub event_snapshot: Value,
    pub held_at_unix: i64,
}

/// Preserves open approval/choice cards on Mobile/PWA when CLI is released for idle auto-compact (EC-84).
#[derive(Debug, Default)]
pub struct HeldCardsStore {
    cards: HashMap<String, HeldCard>, // keyed by session_id
}

impl HeldCardsStore {
    pub fn park(&mut self, card: HeldCard) {
        self.cards.insert(card.session_id.clone(), card);
    }

    pub fn get(&self, session_id: &str) -> Option<&HeldCard> {
        self.cards.get(session_id)
    }

    pub fn take(&mut self, session_id: &str) -> Option<HeldCard> {
        self.cards.remove(session_id)
    }

    pub fn has_held_card(&self, session_id: &str) -> bool {
        self.cards.contains_key(session_id)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec83_crash_loop_circuit_breaker() {
        let mut breaker = CrashLoopBreaker::default();
        let t0 = Instant::now();
        assert!(breaker.record_abnormal_exit("s1", t0).is_none());
        assert!(breaker.record_abnormal_exit("s1", t0 + Duration::from_secs(10)).is_none());
        let cooldown = breaker.record_abnormal_exit("s1", t0 + Duration::from_secs(20));
        assert_eq!(cooldown, Some(60));
        assert!(breaker.remaining_cooldown_secs("s1", t0 + Duration::from_secs(25)).is_some());
        assert!(breaker.remaining_cooldown_secs("s1", t0 + Duration::from_secs(85)).is_none());
    }

    #[test]
    fn test_ec84_burn_forecast_idle_compact_and_held_cards() {
        let cold = compute_burn_forecast(24 * 60, 20 * 60, Some(64_000), false, false);
        assert!(cold.is_cold);
        assert_eq!(cold.reason.as_deref(), Some("idle_expired"));
        assert!(cold.message_vi.contains("64k"));

        let warm = compute_burn_forecast(5 * 60, 60 * 60, Some(64_000), false, false);
        assert!(!warm.is_cold);

        assert!(should_trigger_idle_auto_compact(55 * 60, 40_000, 200_000, None, false, true));
        assert!(should_trigger_idle_auto_compact(5 * 60, 182_000, 200_000, None, false, true));
        // Suppressed when near-limit or within 15m anti-loop cooldown
        assert!(!should_trigger_idle_auto_compact(55 * 60, 182_000, 200_000, Some(300), false, true));
        assert!(!should_trigger_idle_auto_compact(55 * 60, 182_000, 200_000, None, true, true));

        let mut held = HeldCardsStore::default();
        held.park(HeldCard {
            session_id: "s1".to_string(),
            request_id: "req_1".to_string(),
            card_kind: "approval".to_string(),
            event_snapshot: serde_json::json!({"type": "approval_required", "request_id": "req_1"}),
            held_at_unix: 1_700_000_000,
        });
        assert!(held.has_held_card("s1"));
        assert_eq!(held.take("s1").unwrap().request_id, "req_1");
        assert!(!held.has_held_card("s1"));
    }
}
