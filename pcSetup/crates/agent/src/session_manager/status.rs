use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum BaseActivity {
    #[default]
    Idle,
    Running,
    Stopped,
    Error,
    Cancelling,
    Dormant,
}

impl BaseActivity {
    pub fn as_str(self) -> &'static str {
        match self {
            BaseActivity::Idle => "idle",
            BaseActivity::Running => "running",
            BaseActivity::Stopped => "stopped",
            BaseActivity::Error => "error",
            BaseActivity::Cancelling => "cancelling",
            BaseActivity::Dormant => "dormant",
        }
    }

    pub fn from_status_str(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "running" | "initializing" => BaseActivity::Running,
            "stopped" => BaseActivity::Stopped,
            "error" => BaseActivity::Error,
            "cancelling" => BaseActivity::Cancelling,
            "dormant" | "closed" => BaseActivity::Dormant,
            _ => BaseActivity::Idle,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum GateKind {
    Permission,
    Input,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OpenGate {
    pub gate_id: String,
    pub kind: GateKind,
    pub snapshot: Value,
    pub opened_at_ms: u64,
}

/// Deterministic session activity machine separating `base_activity` from `open_gates` (EC-87).
/// Eliminates stuck/flickering states when multiple approval/input gates overlap or reconnects occur.
#[derive(Debug, Clone)]
pub struct StatusMachine {
    pub base_activity: BaseActivity,
    pub open_gates: HashMap<String, OpenGate>,
    pub cancelled_gate_ids: Vec<String>,
    pub epoch: u64,
    pub seq: u64,
}

impl Default for StatusMachine {
    fn default() -> Self {
        Self::new()
    }
}

impl StatusMachine {
    pub fn new() -> Self {
        Self {
            base_activity: BaseActivity::Idle,
            open_gates: HashMap::new(),
            cancelled_gate_ids: Vec::new(),
            epoch: 1,
            seq: 0,
        }
    }

    pub fn set_base_activity(&mut self, activity: BaseActivity) {
        self.base_activity = activity;
        self.seq = self.seq.saturating_add(1);
    }

    pub fn bump_epoch(&mut self) {
        self.epoch = self.epoch.saturating_add(1);
        self.seq = self.seq.saturating_add(1);
    }

    pub fn open_gate(&mut self, gate_id: String, kind: GateKind, snapshot: Value, now_ms: u64) {
        self.cancelled_gate_ids.retain(|id| id != &gate_id);
        self.open_gates.insert(
            gate_id.clone(),
            OpenGate {
                gate_id,
                kind,
                snapshot,
                opened_at_ms: now_ms,
            },
        );
        self.seq = self.seq.saturating_add(1);
    }

    pub fn close_gate(&mut self, gate_id: &str, was_cancelled: bool) -> Option<OpenGate> {
        let removed = self.open_gates.remove(gate_id);
        if was_cancelled && !self.cancelled_gate_ids.iter().any(|id| id == gate_id) {
            self.cancelled_gate_ids.push(gate_id.to_string());
            if self.cancelled_gate_ids.len() > 64 {
                let excess = self.cancelled_gate_ids.len() - 64;
                self.cancelled_gate_ids.drain(0..excess);
            }
        }
        self.seq = self.seq.saturating_add(1);
        removed
    }

    /// Projects a single unambiguous UI status:
    /// `awaiting_permission` > `awaiting_input` > `base_activity`.
    pub fn effective_status(&self) -> &'static str {
        if self.open_gates.values().any(|g| g.kind == GateKind::Permission) {
            "awaiting_permission"
        } else if self.open_gates.values().any(|g| g.kind == GateKind::Input) {
            "awaiting_input"
        } else {
            self.base_activity.as_str()
        }
    }

    /// Snapshot emitted on WS connect/reconnect so clients reconcile open/cancelled gates cleanly.
    pub fn reconcile_snapshot(&self) -> Value {
        let mut gates: Vec<&OpenGate> = self.open_gates.values().collect();
        gates.sort_by_key(|g| g.opened_at_ms);
        json!({
            "type": "state_reconcile",
            "epoch": self.epoch,
            "seq": self.seq,
            "effective_status": self.effective_status(),
            "base_activity": self.base_activity.as_str(),
            "open_gates": gates,
            "cancelled_gate_ids": self.cancelled_gate_ids,
        })
    }
}

/// Dual echo-suppression (UUID set + text multiset with 60s TTL) preventing duplicate
/// user prompt bubbles or ghost gate echoes on WS reconnect/replay (EC-87).
#[derive(Debug, Default)]
pub struct PromptMirror {
    seen_uuids: HashMap<String, Instant>,
    seen_texts: HashMap<String, (usize, Instant)>,
}

impl PromptMirror {
    const TTL: Duration = Duration::from_secs(60);

    pub fn prune(&mut self, now: Instant) {
        self.seen_uuids
            .retain(|_, at| now.saturating_duration_since(*at) <= Self::TTL);
        self.seen_texts
            .retain(|_, (_, at)| now.saturating_duration_since(*at) <= Self::TTL);
    }

    pub fn record_outbound(&mut self, client_msg_id: Option<&str>, text: &str, now: Instant) {
        self.prune(now);
        if let Some(cid) = client_msg_id.map(str::trim).filter(|s| !s.is_empty()) {
            self.seen_uuids.insert(cid.to_string(), now);
        }
        let norm = text.trim();
        if !norm.is_empty() {
            let entry = self.seen_texts.entry(norm.to_string()).or_insert((0, now));
            entry.0 += 1;
            entry.1 = now;
        }
    }

    /// Returns `true` if this inbound event is an echo of an already-rendered local prompt.
    pub fn consume_if_echo(&mut self, client_msg_id: Option<&str>, text: &str, now: Instant) -> bool {
        self.prune(now);
        if let Some(cid) = client_msg_id.map(str::trim).filter(|s| !s.is_empty()) {
            if self.seen_uuids.remove(cid).is_some() {
                let norm = text.trim();
                if let Some((cnt, _)) = self.seen_texts.get_mut(norm) {
                    if *cnt > 1 {
                        *cnt -= 1;
                    } else {
                        self.seen_texts.remove(norm);
                    }
                }
                return true;
            }
        }
        let norm = text.trim();
        if !norm.is_empty() {
            if let Some((cnt, _)) = self.seen_texts.get_mut(norm) {
                if *cnt > 0 {
                    *cnt -= 1;
                    if *cnt == 0 {
                        self.seen_texts.remove(norm);
                    }
                    return true;
                }
            }
        }
        false
    }

    /// Returns `true` if `client_msg_id` was already seen within TTL; otherwise records it.
    pub fn is_duplicate_uuid_and_record(
        &mut self,
        client_msg_id: Option<&str>,
        text: &str,
        now: Instant,
    ) -> bool {
        self.prune(now);
        if let Some(cid) = client_msg_id.map(str::trim).filter(|s| !s.is_empty()) {
            if self.seen_uuids.contains_key(cid) {
                return true;
            }
            self.seen_uuids.insert(cid.to_string(), now);
        }
        let norm = text.trim();
        if !norm.is_empty() {
            let entry = self.seen_texts.entry(norm.to_string()).or_insert((0, now));
            entry.0 += 1;
            entry.1 = now;
        }
        false
    }

    pub fn active_gate_ids(gates: &[OpenGate]) -> HashSet<String> {
        gates.iter().map(|g| g.gate_id.clone()).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec87_status_machine_precedence_reconcile_and_prompt_mirror() {
        let mut sm = StatusMachine::new();
        sm.set_base_activity(BaseActivity::Running);
        assert_eq!(sm.effective_status(), "running");

        // Open Input gate + Permission gate -> Permission wins deterministically
        sm.open_gate("q_1".to_string(), GateKind::Input, json!({"call_id": "q_1"}), 100);
        assert_eq!(sm.effective_status(), "awaiting_input");
        sm.open_gate("p_1".to_string(), GateKind::Permission, json!({"request_id": "p_1"}), 200);
        assert_eq!(sm.effective_status(), "awaiting_permission");

        // Cancel permission gate while input gate remains open -> drops cleanly to awaiting_input
        sm.close_gate("p_1", true);
        assert_eq!(sm.effective_status(), "awaiting_input");

        let snap = sm.reconcile_snapshot();
        assert_eq!(snap["effective_status"], "awaiting_input");
        assert_eq!(snap["open_gates"].as_array().unwrap().len(), 1);
        assert_eq!(snap["open_gates"][0]["gate_id"], "q_1");
        assert_eq!(snap["cancelled_gate_ids"], json!(["p_1"]));

        // PromptMirror dual echo suppression (UUID + multiset 60s TTL)
        let mut mirror = PromptMirror::default();
        let t0 = Instant::now();
        mirror.record_outbound(Some("cid-1"), "hello", t0);
        assert!(mirror.consume_if_echo(Some("cid-1"), "hello", t0 + Duration::from_secs(5)));
        assert!(!mirror.consume_if_echo(Some("cid-1"), "hello", t0 + Duration::from_secs(6)));

        mirror.record_outbound(None, "repeat", t0);
        mirror.record_outbound(None, "repeat", t0 + Duration::from_secs(1));
        assert!(mirror.consume_if_echo(None, "repeat", t0 + Duration::from_secs(2)));
        assert!(mirror.consume_if_echo(None, "repeat", t0 + Duration::from_secs(3)));
        assert!(!mirror.consume_if_echo(None, "repeat", t0 + Duration::from_secs(4)));
        // Expired after 60s
        mirror.record_outbound(Some("cid-old"), "stale", t0);
        assert!(!mirror.consume_if_echo(Some("cid-old"), "stale", t0 + Duration::from_secs(65)));
    }
}
