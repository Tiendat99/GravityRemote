use std::collections::{HashMap, HashSet, VecDeque};
use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex, RwLock};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::sync::{broadcast, mpsc, oneshot};

use gravity_remote_core::acp::{self, AcpConversationSummary};
use gravity_remote_core::agy::{self, ModelInfo, UsageResponse};
use gravity_remote_core::config::{
    add_or_update_managed_project, discover_projects_with_config, normalize_windows_path_str,
    project_id_for_path, save_config, sessions_dir, BridgeConfig, ProjectInfo,
};
use gravity_remote_core::providers::claude::{
    claude_conversations_fingerprint, find_claude_jsonl_path, list_local_claude_conversations,
    ClaudeCodeDriver,
};
use gravity_remote_core::providers::codex::{
    codex_conversations_fingerprint, find_codex_rollout_path, list_local_codex_conversations,
    CodexDriver,
};
use gravity_remote_core::providers::registry::discover_provider_executable;
use gravity_remote_core::providers::{default_provider, ProviderDriver, ProviderId};

mod acp_codec;
mod acp_loop;
pub mod coalescer;
mod provider_loops;
pub mod status;
pub mod warm_pool;

use acp_codec::safe_file_stem;
use acp_loop::run_acp_session_loop;
use coalescer::DeltaCoalescer;
use provider_loops::{run_claude_session_loop, run_codex_session_loop};
use status::{BaseActivity, GateKind, PromptMirror, StatusMachine};
use warm_pool::{
    compute_burn_forecast, compute_turn_config_fingerprint, should_trigger_idle_auto_compact,
    BurnForecast, CrashLoopBreaker, HeldCard, HeldCardsStore, WarmPoolManager,
    DEFAULT_WARM_TTL_SECS,
};
use crate::danger::{
    assess_approval, clamp_approval_decision, filter_options_for_assessment, ClampedDecision,
    DangerAssessment,
};
use crate::stats::{CostInsightsSnapshot, NearLimitAlert, ProviderQuotaDiskStore, StatsEngine};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionSummary {
    pub id: String,
    pub project_id: String,
    pub project_name: String,
    pub model: String,
    pub mode: String,
    pub status: String,
    pub pending_approval: Option<Value>,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub updated_at: String,
    #[serde(default)]
    pub acp_session_id: Option<String>,
    #[serde(default)]
    pub cwd: String,
    #[serde(default)]
    pub source: String,
    #[serde(default)]
    pub app_data_dir: String,
    #[serde(default)]
    pub context_used: Option<u64>,
    #[serde(default)]
    pub context_size: Option<u64>,
    #[serde(default = "default_provider")]
    pub provider: ProviderId,
    #[serde(default)]
    pub provider_session_id: Option<String>,
    #[serde(default)]
    pub reasoning_effort: Option<String>,
    #[serde(default)]
    pub worktree_path: Option<String>,
    #[serde(default)]
    pub worktree_branch: Option<String>,
    #[serde(default)]
    pub worktree_repo_root: Option<String>,
    #[serde(default)]
    pub worktree_owner_session_id: Option<String>,
    #[serde(default)]
    pub worktree_created_at: Option<String>,
    #[serde(default)]
    pub burn_forecast: Option<BurnForecast>,
    #[serde(default)]
    pub parent_session_id: Option<String>,
    #[serde(default)]
    pub nesting_depth: u8,
    #[serde(default)]
    pub unattended: bool,
    #[serde(default)]
    pub unattended_latch_tripped: bool,
    #[serde(default)]
    pub canonical_id: String,
    #[serde(default = "default_access_mode_ready")]
    pub access_mode: String,
    #[serde(default = "default_resume_capable_true")]
    pub resume_capable: bool,
    #[serde(default)]
    pub resume_error: Option<String>,
    #[serde(default)]
    pub sync_revision: u64,
    #[serde(default)]
    pub total_events: usize,
}

fn default_access_mode_ready() -> String {
    "ready".to_string()
}

fn default_resume_capable_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ConversationSummary {
    pub id: String,
    pub acp_session_id: Option<String>,
    pub title: String,
    pub project_id: String,
    pub project_name: String,
    pub cwd: String,
    pub model: String,
    pub mode: String,
    pub status: String,
    pub source: String,
    #[serde(default)]
    pub app_data_dir: String,
    pub updated_at: String,
    pub in_allowed_roots: bool,
    pub active_session_id: Option<String>,
    pub pending_approval: Option<Value>,
    #[serde(default = "default_provider")]
    pub provider: ProviderId,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DesktopProjectInfo {
    pub id: String,
    pub name: String,
    pub path: String,
    pub conversation_count: usize,
    pub last_active_at: String,
    pub is_managed: bool,
    pub is_git: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SlashCommandInfo {
    pub name: String,
    pub description: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PromptImageAttachment {
    pub mime_type: String,
    pub base64_data: String,
    #[serde(default)]
    pub filename: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
struct PersistedSessionMeta {
    id: String,
    acp_session_id: Option<String>,
    project_id: String,
    project_name: String,
    cwd: String,
    title: String,
    model: String,
    mode: String,
    source: String,
    #[serde(default)]
    app_data_dir: String,
    updated_at: String,
    #[serde(default = "default_provider")]
    provider: ProviderId,
    #[serde(default)]
    provider_session_id: Option<String>,
    #[serde(default)]
    reasoning_effort: Option<String>,
    #[serde(default)]
    created_at: String,
    #[serde(default)]
    worktree_path: Option<String>,
    #[serde(default)]
    worktree_branch: Option<String>,
    #[serde(default)]
    worktree_repo_root: Option<String>,
    #[serde(default)]
    worktree_owner_session_id: Option<String>,
    #[serde(default)]
    worktree_created_at: Option<String>,
    #[serde(default)]
    parent_session_id: Option<String>,
    #[serde(default)]
    nesting_depth: u8,
    #[serde(default)]
    unattended: bool,
}

#[derive(Debug, Clone, Default)]
pub struct CreateSessionOptions {
    pub provider: Option<ProviderId>,
    pub model: Option<String>,
    pub mode: Option<String>,
    pub reasoning_effort: Option<String>,
    pub use_worktree: bool,
    pub carry_changes: bool,
    pub worktree_from_session_id: Option<String>,
    pub parent_session_id: Option<String>,
    pub nesting_depth: u8,
    pub unattended: bool,
    pub approval_timeout_override_secs: Option<u64>,
}

#[derive(Debug, Clone)]
pub struct SessionWorktreeMeta {
    pub worktree_path: String,
    pub branch: String,
    pub repo_root: String,
    pub owner_session_id: Option<String>,
    pub created_at: Option<String>,
    pub active_sessions_count: usize,
}

#[derive(Debug, Clone)]
struct WorktreeOverride {
    cwd: String,
    path: Option<String>,
    branch: Option<String>,
    repo_root: Option<String>,
    owner_session_id: Option<String>,
    created_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SessionWorktreeRemoveOutcome {
    pub removed: bool,
    pub handed_over_to: Option<String>,
    pub worktree_path: String,
    pub branch: String,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AsideEntry {
    pub aside_id: String,
    #[serde(default)]
    pub anchor_message_id: Option<String>,
    #[serde(default)]
    pub anchor_snippet: Option<String>,
    pub question: String,
    pub answer: String,
    #[serde(default)]
    pub decision_needed: Option<String>,
    pub simple_mode: bool,
    pub read_only: bool,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SteerEntry {
    pub steer_id: String,
    pub text: String,
    pub mode: String, // "next_stop" | "immediate"
    pub status: String, // "pending" | "landed" | "withdrawn"
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QueuedPromptEntry {
    pub queue_id: String,
    pub text: String,
    #[serde(default)]
    pub images: Vec<PromptImageAttachment>,
    #[serde(default)]
    pub client_msg_id: Option<String>,
}

#[derive(Default)]
struct SessionTurnState {
    status_machine: StatusMachine,
    prompt_mirror: PromptMirror,
    asides: Vec<AsideEntry>,
    plan_steps: Vec<Value>,
    code_review: Option<Value>,
    steer_queue: VecDeque<SteerEntry>,
    queued_prompts: VecDeque<QueuedPromptEntry>,
    queue_paused: bool,
    active_turn_has_output: bool,
    last_user_prompt: Option<(String, Value, Option<String>)>,
}

enum SessionCommand {
    Prompt {
        text: String,
        images: Vec<PromptImageAttachment>,
        client_msg_id: Option<String>,
    },
    SetConfig {
        model: Option<String>,
        mode: Option<String>,
        reply: oneshot::Sender<Result<(), String>>,
    },
    Cancel,
    Sleep,
    Close,
}

struct PendingApproval {
    request_id: String,
    event_snapshot: Value,
    assessment: DangerAssessment,
    tx: oneshot::Sender<String>,
}

struct SessionInner {
    id: String,
    provider: ProviderId,
    acp_session_id: Mutex<Option<String>>,
    project_id: String,
    project_name: String,
    cwd: String,
    title: Mutex<String>,
    model: Mutex<String>,
    mode: Mutex<String>,
    reasoning_effort: Mutex<Option<String>>,
    status: Mutex<String>,
    source: Mutex<String>,
    app_data_dir: Mutex<String>,
    created_at: String,
    updated_at: Mutex<String>,
    last_activity: Mutex<Instant>,
    context_used: Mutex<Option<u64>>,
    context_size: Mutex<Option<u64>>,
    worktree_path: Mutex<Option<String>>,
    worktree_branch: Mutex<Option<String>>,
    worktree_repo_root: Mutex<Option<String>>,
    worktree_owner_session_id: Mutex<Option<String>>,
    worktree_created_at: Mutex<Option<String>>,
    is_test: bool,
    persist_to_disk: bool,
    next_event_id: AtomicU64,
    replay_capacity: usize,
    replay_buffer: Mutex<VecDeque<Value>>,
    pending_approval: Mutex<Option<PendingApproval>>,
    broadcast_tx: broadcast::Sender<Value>,
    pc_events_tx: broadcast::Sender<Value>,
    shared_commands: Arc<Mutex<Vec<SlashCommandInfo>>>,
    live_loop_running: AtomicBool,
    cmd_tx: Mutex<mpsc::Sender<SessionCommand>>,
    coalescer: Mutex<DeltaCoalescer>,
    reopened: AtomicBool,
    model_changed: AtomicBool,
    turn_state: Mutex<SessionTurnState>,
    parent_session_id: Option<String>,
    nesting_depth: u8,
    unattended: AtomicBool,
    unattended_latch_tripped: AtomicBool,
    approval_timeout_override_secs: Option<u64>,
    recent_user_messages: Mutex<VecDeque<String>>,
    canonical_id: String,
    access_mode: Mutex<String>,
    resume_capable: AtomicBool,
    resume_error: Mutex<Option<String>>,
    full_history: Mutex<Vec<Value>>,
    sync_revision: AtomicU64,
    source_path: Mutex<Option<PathBuf>>,
}

impl SessionInner {
    fn touch_updated(&self) {
        *self.updated_at.lock().unwrap() = chrono::Utc::now().to_rfc3339();
        *self.last_activity.lock().unwrap() = Instant::now();
    }

    fn next_coalesce_deadline(&self) -> Option<Instant> {
        self.coalescer.lock().unwrap().next_flush_deadline()
    }

    fn flush_due_deltas(&self) {
        let flushed = self.coalescer.lock().unwrap().flush_due(Instant::now());
        for ev in flushed {
            self.emit_raw(ev, true, true);
        }
    }

    fn emit(&self, payload: Value) -> Value {
        self.emit_with_options(payload, true, true)
    }

    fn emit_with_options(
        &self,
        payload: Value,
        record_replay: bool,
        forward_pc_events: bool,
    ) -> Value {
        let kind = payload.get("type").and_then(|v| v.as_str()).unwrap_or("");
        if record_replay && matches!(kind, "text_delta" | "thought_delta" | "output_delta") {
            let emitted = self
                .coalescer
                .lock()
                .unwrap()
                .push(payload.clone(), Instant::now());
            let mut last = payload;
            for ev in emitted {
                last = self.emit_raw(ev, true, forward_pc_events);
            }
            return last;
        }
        if record_replay {
            let buffered = self.coalescer.lock().unwrap().flush_all();
            for ev in buffered {
                self.emit_raw(ev, true, true);
            }
        }
        self.emit_raw(payload, record_replay, forward_pc_events)
    }

    fn emit_raw(
        &self,
        mut payload: Value,
        record_replay: bool,
        forward_pc_events: bool,
    ) -> Value {
        let eid = self.next_event_id.fetch_add(1, Ordering::SeqCst);
        if let Some(obj) = payload.as_object_mut() {
            obj.insert("event_id".to_string(), json!(eid));
            obj.insert("event_seq".to_string(), json!(eid));
        }

        // Update StatusMachine gates & early-stop output tracking deterministically (EC-87, EC-89)
        {
            let kind = payload.get("type").and_then(|v| v.as_str()).unwrap_or("");
            let mut ts = self.turn_state.lock().unwrap();
            match kind {
                "user_message" => {
                    ts.active_turn_has_output = false;
                    let txt = payload
                        .get("text")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string();
                    let atts = payload
                        .get("attachments")
                        .cloned()
                        .unwrap_or_else(|| json!([]));
                    let cid = payload
                        .get("client_msg_id")
                        .and_then(|v| v.as_str())
                        .map(str::to_string);
                    ts.last_user_prompt = Some((txt, atts, cid));
                }
                "text_delta" | "thought_delta" | "tool_call" | "media_block" | "resource_card" => {
                    ts.active_turn_has_output = true;
                }
                "approval_required" => {
                    ts.active_turn_has_output = true;
                    let req_id = payload
                        .get("request_id")
                        .and_then(|v| v.as_str())
                        .unwrap_or("req")
                        .to_string();
                    ts.status_machine.open_gate(
                        req_id,
                        GateKind::Permission,
                        payload.clone(),
                        chrono::Utc::now().timestamp_millis().max(0) as u64,
                    );
                }
                "approval_resolved" => {
                    let req_id = payload
                        .get("request_id")
                        .and_then(|v| v.as_str())
                        .unwrap_or("");
                    let dec = payload
                        .get("decision")
                        .and_then(|v| v.as_str())
                        .unwrap_or("");
                    ts.status_machine.close_gate(req_id, dec == "deny");
                }
                "choice_prompt" => {
                    let call_id = payload
                        .get("call_id")
                        .and_then(|v| v.as_str())
                        .unwrap_or("choice")
                        .to_string();
                    ts.status_machine.open_gate(
                        call_id,
                        GateKind::Input,
                        payload.clone(),
                        chrono::Utc::now().timestamp_millis().max(0) as u64,
                    );
                }
                "turn_complete" => {
                    let input_ids: Vec<String> = ts
                        .status_machine
                        .open_gates
                        .iter()
                        .filter(|(_, g)| g.kind == GateKind::Input)
                        .map(|(k, _)| k.clone())
                        .collect();
                    for gid in input_ids {
                        ts.status_machine.close_gate(&gid, false);
                    }
                    ts.last_user_prompt = None;
                }
                _ => {}
            }
        }

        if record_replay {
            if payload.get("type").and_then(|v| v.as_str()) == Some("choice_prompt") {
                let fp = acp_codec::choice_prompt_fingerprint(&payload);
                let mut buf = self.replay_buffer.lock().unwrap();
                if let Some(existing) = buf.iter_mut().rev().find(|ev| {
                    ev.get("type").and_then(|v| v.as_str()) == Some("choice_prompt")
                        && acp_codec::choice_prompt_fingerprint(ev) == fp
                }) {
                    if existing.get("questions") == payload.get("questions") {
                        return existing.clone();
                    }
                    *existing = payload.clone();
                    drop(buf);
                    if self.persist_to_disk {
                        self.append_event_to_disk(&payload);
                    }
                    let _ = self.broadcast_tx.send(payload.clone());
                    return payload;
                }
            }
            {
                let mut buf = self.replay_buffer.lock().unwrap();
                if buf.len() >= self.replay_capacity {
                    buf.pop_front();
                }
                buf.push_back(payload.clone());
            }
            {
                let mut fh = self.full_history.lock().unwrap();
                fh.push(payload.clone());
                self.sync_revision.store(eid, Ordering::SeqCst);
            }
            if self.persist_to_disk {
                self.append_event_to_disk(&payload);
            }
        }

        let _ = self.broadcast_tx.send(payload.clone());

        if forward_pc_events {
            let kind = payload.get("type").and_then(|v| v.as_str()).unwrap_or("");
            if matches!(
                kind,
                "approval_required"
                    | "approval_resolved"
                    | "turn_complete"
                    | "error"
                    | "session_state"
                    | "session_config_updated"
                    | "rate_limits_updated"
            ) {
                let _ = self.pc_events_tx.send(json!({
                    "type": "pc_event",
                    "session_id": self.id,
                    "provider": self.provider.as_str(),
                    "project_id": self.project_id,
                    "project_name": self.project_name,
                    "title": self.title.lock().unwrap().clone(),
                    "event": payload,
                }));
            }
        }

        payload
    }

    fn replace_history_from_acp(&self, coalesced_events: Vec<Value>) {
        if coalesced_events.is_empty() {
            return;
        }
        let existing_len = self.full_history.lock().unwrap().len();
        if existing_len > coalesced_events.len() {
            return;
        }
        let mut stored = Vec::with_capacity(coalesced_events.len());
        {
            let mut buf = self.replay_buffer.lock().unwrap();
            buf.clear();
            self.next_event_id.store(1, Ordering::SeqCst);
            for mut ev in coalesced_events {
                let eid = self.next_event_id.fetch_add(1, Ordering::SeqCst);
                if let Some(obj) = ev.as_object_mut() {
                    obj.insert("event_id".to_string(), json!(eid));
                    obj.insert("event_seq".to_string(), json!(eid));
                }
                if buf.len() >= self.replay_capacity {
                    buf.pop_front();
                }
                buf.push_back(ev.clone());
                stored.push(ev);
            }
        }
        {
            let mut fh = self.full_history.lock().unwrap();
            *fh = stored.clone();
        }
        let last_eid = self.next_event_id.load(Ordering::SeqCst).saturating_sub(1);
        self.sync_revision.store(last_eid, Ordering::SeqCst);

        if self.persist_to_disk {
            self.rewrite_jsonl_on_disk(&stored);
            self.persist_meta();
        }

        let _ = self.broadcast_tx.send(json!({
            "type": "history_replace",
            "event_id": last_eid,
            "sync_revision": last_eid,
            "events": stored,
        }));
    }

    pub(crate) fn mark_resume_unavailable(&self, reason: String) {
        self.resume_capable.store(false, Ordering::SeqCst);
        *self.resume_error.lock().unwrap() = Some(reason.clone());
        let _ = self.broadcast_tx.send(json!({
            "type": "resume_unavailable",
            "canonical_id": self.canonical_id,
            "reason": reason,
        }));
    }

    fn replay_since(&self, last_event_id: u64) -> Vec<Value> {
        let buf = self.replay_buffer.lock().unwrap();
        let mut out: Vec<Value> = buf
            .iter()
            .filter(|ev| {
                ev.get("event_id")
                    .and_then(|v| v.as_u64())
                    .map(|id| id > last_event_id)
                    .unwrap_or(false)
            })
            .cloned()
            .collect();
        drop(buf);

        if let Some(ref pending) = *self.pending_approval.lock().unwrap() {
            let pending_eid = pending
                .event_snapshot
                .get("event_id")
                .and_then(|v| v.as_u64())
                .unwrap_or(0);
            if pending_eid <= last_event_id {
                out.push(pending.event_snapshot.clone());
            }
        }
        out
    }

    fn snapshot_history(&self) -> Vec<Value> {
        self.replay_buffer.lock().unwrap().iter().cloned().collect()
    }

    fn set_status(&self, new_status: &str) {
        let effective = {
            let mut ts = self.turn_state.lock().unwrap();
            ts.status_machine
                .set_base_activity(BaseActivity::from_status_str(new_status));
            ts.status_machine.effective_status()
        };
        *self.status.lock().unwrap() = effective.to_string();
        self.touch_updated();
        let model = self.model.lock().unwrap().clone();
        let mode = self.mode.lock().unwrap().clone();
        let used = *self.context_used.lock().unwrap();
        let size = *self.context_size.lock().unwrap();
        self.emit_with_options(
            json!({
                "type": "session_state",
                "status": effective,
                "model": model,
                "mode": mode,
                "title": self.title.lock().unwrap().clone(),
                "acp_session_id": self.acp_session_id.lock().unwrap().clone(),
                "context_used": used,
                "context_size": size,
            }),
            false,
            true,
        );
    }

    fn to_summary(&self) -> SessionSummary {
        let pending = self
            .pending_approval
            .lock()
            .unwrap()
            .as_ref()
            .map(|p| p.event_snapshot.clone());
        let acp_sid = self.acp_session_id.lock().unwrap().clone();
        let model = self.model.lock().unwrap().clone();
        let mode = self.mode.lock().unwrap().clone();
        let status = self.status.lock().unwrap().clone();
        let title = self.title.lock().unwrap().clone();
        let updated_at = self.updated_at.lock().unwrap().clone();
        let source = self.source.lock().unwrap().clone();
        let app_data_dir = self.app_data_dir.lock().unwrap().clone();
        let context_used = *self.context_used.lock().unwrap();
        let context_size = *self.context_size.lock().unwrap();
        let reasoning_effort = self.reasoning_effort.lock().unwrap().clone();
        let worktree_path = self.worktree_path.lock().unwrap().clone();
        let worktree_branch = self.worktree_branch.lock().unwrap().clone();
        let worktree_repo_root = self.worktree_repo_root.lock().unwrap().clone();
        let worktree_owner_session_id = self.worktree_owner_session_id.lock().unwrap().clone();
        let worktree_created_at = self.worktree_created_at.lock().unwrap().clone();
        let burn_forecast = Some(self.compute_burn_forecast_now());
        SessionSummary {
            id: self.id.clone(),
            project_id: self.project_id.clone(),
            project_name: self.project_name.clone(),
            model,
            mode,
            status,
            pending_approval: pending,
            title,
            updated_at,
            acp_session_id: acp_sid.clone(),
            cwd: self.cwd.clone(),
            source,
            app_data_dir,
            context_used,
            context_size,
            provider: self.provider,
            provider_session_id: acp_sid,
            reasoning_effort,
            worktree_path,
            worktree_branch,
            worktree_repo_root,
            worktree_owner_session_id,
            worktree_created_at,
            burn_forecast,
            parent_session_id: self.parent_session_id.clone(),
            nesting_depth: self.nesting_depth,
            unattended: self.unattended.load(Ordering::Relaxed),
            unattended_latch_tripped: self.unattended_latch_tripped.load(Ordering::Acquire),
            canonical_id: self.canonical_id.clone(),
            access_mode: self.access_mode.lock().unwrap().clone(),
            resume_capable: self.resume_capable.load(Ordering::Relaxed),
            resume_error: self.resume_error.lock().unwrap().clone(),
            sync_revision: self.sync_revision.load(Ordering::Relaxed),
            total_events: self.full_history.lock().unwrap().len(),
        }
    }

    pub(crate) fn effective_approval_timeout_secs(&self, cfg_default_secs: u64) -> u64 {
        if self.unattended.load(Ordering::Relaxed)
            && self.unattended_latch_tripped.load(Ordering::Acquire)
        {
            return 0;
        }
        if let Some(ovr) = self.approval_timeout_override_secs {
            return ovr;
        }
        if self.unattended.load(Ordering::Relaxed) {
            return 45 * 60;
        }
        cfg_default_secs
    }

    pub(crate) fn is_unattended_latched(&self) -> bool {
        self.unattended.load(Ordering::Relaxed)
            && self.unattended_latch_tripped.load(Ordering::Acquire)
    }

    pub(crate) fn trip_unattended_latch_on_timeout(&self) -> bool {
        if !self.unattended.load(Ordering::Relaxed) {
            return false;
        }
        let prev = self.unattended_latch_tripped.swap(true, Ordering::AcqRel);
        if !prev {
            self.emit(json!({
                "type": "approval_unattended_latched",
                "session_id": self.id,
                "reason": "Unattended 45m gate deadline expired; subsequent gates auto-deny with delay=0",
            }));
        }
        true
    }

    pub(crate) fn record_human_user_message(&self, text: &str) {
        let trimmed = text.trim();
        if trimmed.is_empty() {
            return;
        }
        let mut q = self.recent_user_messages.lock().unwrap();
        if q.len() >= 10 {
            q.pop_front();
        }
        q.push_back(trimmed.to_string());
    }

    fn compute_burn_forecast_now(&self) -> BurnForecast {
        let idle_secs = self.last_activity.lock().unwrap().elapsed().as_secs();
        let ctx_used = *self.context_used.lock().unwrap();
        let model_changed = self.model_changed.load(Ordering::Relaxed);
        let reopened = self.reopened.load(Ordering::Relaxed);
        compute_burn_forecast(
            idle_secs,
            DEFAULT_WARM_TTL_SECS,
            ctx_used,
            model_changed,
            reopened,
        )
    }

    fn persist_meta(&self) {
        if !self.persist_to_disk {
            return;
        }
        let dir = sessions_dir();
        if fs::create_dir_all(&dir).is_err() {
            return;
        }
        let acp_sid = self.acp_session_id.lock().unwrap().clone();
        let meta = PersistedSessionMeta {
            id: self.id.clone(),
            acp_session_id: acp_sid.clone(),
            project_id: self.project_id.clone(),
            project_name: self.project_name.clone(),
            cwd: self.cwd.clone(),
            title: self.title.lock().unwrap().clone(),
            model: self.model.lock().unwrap().clone(),
            mode: self.mode.lock().unwrap().clone(),
            source: self.source.lock().unwrap().clone(),
            app_data_dir: self.app_data_dir.lock().unwrap().clone(),
            updated_at: self.updated_at.lock().unwrap().clone(),
            provider: self.provider,
            provider_session_id: acp_sid,
            reasoning_effort: self.reasoning_effort.lock().unwrap().clone(),
            created_at: self.created_at.clone(),
            worktree_path: self.worktree_path.lock().unwrap().clone(),
            worktree_branch: self.worktree_branch.lock().unwrap().clone(),
            worktree_repo_root: self.worktree_repo_root.lock().unwrap().clone(),
            worktree_owner_session_id: self.worktree_owner_session_id.lock().unwrap().clone(),
            worktree_created_at: self.worktree_created_at.lock().unwrap().clone(),
            parent_session_id: self.parent_session_id.clone(),
            nesting_depth: self.nesting_depth,
            unattended: self.unattended.load(Ordering::Relaxed),
        };
        let path = dir.join(format!("{}.meta.json", safe_file_stem(&self.id)));
        let tmp = dir.join(format!("{}.meta.json.tmp", safe_file_stem(&self.id)));
        if let Ok(json_str) = serde_json::to_string_pretty(&meta) {
            if fs::write(&tmp, json_str).is_ok() {
                let _ = fs::rename(&tmp, &path);
            }
        }
    }

    fn append_event_to_disk(&self, ev: &Value) {
        let dir = sessions_dir();
        if fs::create_dir_all(&dir).is_err() {
            return;
        }
        let path = dir.join(format!("{}.jsonl", safe_file_stem(&self.id)));
        if let Ok(line) = serde_json::to_string(ev) {
            if let Ok(mut file) = OpenOptions::new().create(true).append(true).open(&path) {
                let _ = writeln!(file, "{}", line);
            }
        }
    }

    fn rewrite_jsonl_on_disk(&self, events: &[Value]) {
        let dir = sessions_dir();
        if fs::create_dir_all(&dir).is_err() {
            return;
        }
        let stem = safe_file_stem(&self.id);
        let path = dir.join(format!("{}.jsonl", stem));
        let tmp = dir.join(format!("{}.jsonl.tmp", stem));
        let mut out = String::new();
        for ev in events {
            if let Ok(line) = serde_json::to_string(ev) {
                out.push_str(&line);
                out.push('\n');
            }
        }
        if fs::write(&tmp, out).is_ok() {
            let _ = fs::rename(&tmp, &path);
        }
    }
}

pub struct SyncClockSnapshot {
    pub projects_v: u64,
    pub conversations_v: u64,
    pub sessions_v: u64,
    pub config_v: u64,
    pub providers_v: u64,
}

struct SyncClock {
    projects_v: AtomicU64,
    conversations_v: AtomicU64,
    sessions_v: AtomicU64,
    config_v: AtomicU64,
    providers_v: AtomicU64,
}

impl SyncClock {
    fn new() -> Self {
        Self {
            projects_v: AtomicU64::new(1),
            conversations_v: AtomicU64::new(1),
            sessions_v: AtomicU64::new(1),
            config_v: AtomicU64::new(1),
            providers_v: AtomicU64::new(1),
        }
    }

    fn snapshot(&self) -> SyncClockSnapshot {
        SyncClockSnapshot {
            projects_v: self.projects_v.load(Ordering::Relaxed),
            conversations_v: self.conversations_v.load(Ordering::Relaxed),
            sessions_v: self.sessions_v.load(Ordering::Relaxed),
            config_v: self.config_v.load(Ordering::Relaxed),
            providers_v: self.providers_v.load(Ordering::Relaxed),
        }
    }
}

pub struct SessionManager {
    config: Arc<RwLock<BridgeConfig>>,
    persist_sessions: bool,
    sessions: Mutex<HashMap<String, Arc<SessionInner>>>,
    next_session_num: AtomicU64,
    usage_cache: Mutex<Option<(Instant, UsageResponse)>>,
    models_cache: Mutex<Option<(Instant, Vec<ModelInfo>)>>,
    conversations_cache: Mutex<Option<(Instant, Vec<AcpConversationSummary>)>>,
    conversations_disk_fp: Mutex<u64>,
    conversations_inflight: tokio::sync::Mutex<()>,
    shared_commands: Arc<Mutex<Vec<SlashCommandInfo>>>,
    pc_events_tx: broadcast::Sender<Value>,
    gaming_mode_override: AtomicBool,
    focus_mode: AtomicBool,
    focus_started_at: Mutex<Option<String>>,
    focus_power: gravity_remote_core::win::FocusPowerGuard,
    sync_clock: SyncClock,
    stats: Arc<StatsEngine>,
    crash_loops: Mutex<CrashLoopBreaker>,
    warm_pool: Mutex<WarmPoolManager>,
    held_cards: Mutex<HeldCardsStore>,
    claude_proxy_env: Mutex<Vec<(String, String)>>,
    history_store: Arc<crate::history_store::HistoryStore>,
}

impl SessionManager {
    pub fn new(config: Arc<RwLock<BridgeConfig>>) -> Self {
        Self::new_with_persistence(config, true)
    }

    pub fn new_with_persistence(config: Arc<RwLock<BridgeConfig>>, persist_sessions: bool) -> Self {
        let (pc_events_tx, _) = broadcast::channel(512);
        let manual_gaming = config.read().unwrap().gaming_mode_manual;
        let focus_power = gravity_remote_core::win::FocusPowerGuard::new();
        let ev_tx_overlay = pc_events_tx.clone();
        focus_power.set_on_overlay_dismissed(Arc::new(move || {
            let _ = ev_tx_overlay.send(json!({
                "type": "focus_mode_changed",
                "enabled": true,
                "black_overlay_active": false,
            }));
        }));
        let history_store = Arc::new(
            crate::history_store::HistoryStore::new(persist_sessions)
                .unwrap_or_else(|_| crate::history_store::HistoryStore::open_at(None).unwrap()),
        );
        let mgr = Self {
            config,
            persist_sessions,
            sessions: Mutex::new(HashMap::new()),
            next_session_num: AtomicU64::new(1),
            usage_cache: Mutex::new(None),
            models_cache: Mutex::new(None),
            conversations_cache: Mutex::new(None),
            conversations_disk_fp: Mutex::new(0),
            conversations_inflight: tokio::sync::Mutex::new(()),
            shared_commands: Arc::new(Mutex::new(Vec::new())),
            pc_events_tx,
            gaming_mode_override: AtomicBool::new(manual_gaming),
            focus_mode: AtomicBool::new(false),
            focus_started_at: Mutex::new(None),
            focus_power,
            sync_clock: SyncClock::new(),
            stats: Arc::new(StatsEngine::new(persist_sessions)),
            crash_loops: Mutex::new(CrashLoopBreaker::default()),
            warm_pool: Mutex::new(WarmPoolManager::default()),
            held_cards: Mutex::new(HeldCardsStore::default()),
            claude_proxy_env: Mutex::new(Vec::new()),
            history_store,
        };
        if persist_sessions {
            mgr.load_persisted_sessions();
        }
        mgr
    }

    pub fn config_snapshot(&self) -> BridgeConfig {
        self.config.read().unwrap().clone()
    }

    pub fn pc_events_sender(&self) -> broadcast::Sender<Value> {
        self.pc_events_tx.clone()
    }

    pub fn set_claude_proxy_env(&self, envs: Vec<(String, String)>) {
        *self.claude_proxy_env.lock().unwrap() = envs;
    }

    pub fn sync_clock_snapshot(&self) -> SyncClockSnapshot {
        self.sync_clock.snapshot()
    }

    pub fn bump_projects_and_config_version(&self) -> u64 {
        self.sync_clock.config_v.fetch_add(1, Ordering::SeqCst);
        self.sync_clock.projects_v.fetch_add(1, Ordering::SeqCst) + 1
    }

    pub fn bump_conversations_version(&self) -> u64 {
        self.sync_clock.conversations_v.fetch_add(1, Ordering::SeqCst) + 1
    }

    pub fn bump_sessions_version(&self) -> u64 {
        self.sync_clock.sessions_v.fetch_add(1, Ordering::SeqCst) + 1
    }

    pub fn bump_providers_version(&self) -> u64 {
        self.sync_clock.providers_v.fetch_add(1, Ordering::SeqCst) + 1
    }

    pub fn running_sessions_count(&self) -> usize {
        self.sessions
            .lock()
            .unwrap()
            .values()
            .filter(|s| {
                let st = s.status.lock().unwrap();
                *st == "running" || *st == "initializing" || *st == "cancelling"
            })
            .count()
    }

    /// Returns `(total_live, agy, claude, codex)` active session counts for System Tray tooltip.
    pub fn active_provider_breakdown(&self) -> (usize, usize, usize, usize) {
        let guard = self.sessions.lock().unwrap();
        let mut agy = 0usize;
        let mut claude = 0usize;
        let mut codex = 0usize;
        for s in guard.values() {
            if !s.live_loop_running.load(Ordering::Relaxed) {
                continue;
            }
            match s.provider {
                ProviderId::Antigravity => agy += 1,
                ProviderId::ClaudeCode => claude += 1,
                ProviderId::Codex => codex += 1,
            }
        }
        (agy + claude + codex, agy, claude, codex)
    }

    /// Returns the working directory of the most recently active session (for Tray Desktop Handoff).
    pub fn most_recent_session_cwd(&self) -> Option<String> {
        let guard = self.sessions.lock().unwrap();
        guard
            .values()
            .filter(|s| !s.cwd.trim().is_empty())
            .max_by(|a, b| {
                a.updated_at
                    .lock()
                    .unwrap()
                    .cmp(&b.updated_at.lock().unwrap())
            })
            .map(|s| s.cwd.clone())
    }

    /// Creates a new session on `target_provider` in the same project, carrying a bounded
    /// 6-8 KB conversation summary + `git status` snapshot while preserving the source session (EC-57).
    pub async fn create_handoff_session(
        &self,
        source_session_id: &str,
        target_provider: ProviderId,
        target_model: Option<String>,
        target_mode: Option<String>,
    ) -> Result<(SessionSummary, String), String> {
        let source = self
            .find_session(source_session_id)
            .ok_or_else(|| format!("Source session '{}' not found", source_session_id))?;

        let src_title = source.title.lock().unwrap().clone();
        let src_provider = source.provider;
        let src_cwd = source.cwd.clone();
        let src_project_id = source.project_id.clone();
        let src_project_name = source.project_name.clone();
        let events = source.snapshot_history();

        let mut summary_buf = String::new();
        summary_buf.push_str(&format!(
            "[Handoff Context from {} session '{}']\nProject: {} ({})\n",
            src_provider.display_name(),
            src_title,
            src_project_name,
            src_cwd
        ));

        let cwd_for_git = src_cwd.clone();
        let git_snippet = tokio::task::spawn_blocking(move || {
            let p = Path::new(&cwd_for_git);
            if p.join(".git").exists() {
                gravity_remote_core::win::run_hidden_cmd(
                    "git.exe",
                    &["status", "-sb"],
                    Some(p),
                    Duration::from_secs(4),
                )
                .ok()
                .filter(|r| r.success())
                .map(|r| r.stdout.trim().to_string())
            } else {
                None
            }
        })
        .await
        .ok()
        .flatten();

        if let Some(gs) = git_snippet.filter(|s| !s.is_empty()) {
            let clipped: String = gs.chars().take(1200).collect();
            summary_buf.push_str(&format!("\nGit status:\n```\n{}\n```\n", clipped));
        }

        summary_buf.push_str("\nRecent conversation transcript (bounded):\n");
        let mut turn_lines = Vec::new();
        for ev in events.iter().rev().take(40) {
            let kind = ev.get("type").and_then(|v| v.as_str()).unwrap_or("");
            match kind {
                "user_message" => {
                    if let Some(t) = ev.get("text").and_then(|v| v.as_str()) {
                        turn_lines.push(format!("User: {}", t.chars().take(500).collect::<String>()));
                    }
                }
                "text_delta" => {
                    if let Some(t) = ev.get("text").and_then(|v| v.as_str()) {
                        turn_lines.push(format!("Assistant: {}", t.chars().take(600).collect::<String>()));
                    }
                }
                "tool_call" => {
                    if let Some(name) = ev.get("name").and_then(|v| v.as_str()).filter(|s| !s.is_empty()) {
                        turn_lines.push(format!("Tool: {}", name));
                    }
                }
                _ => {}
            }
        }
        turn_lines.reverse();
        for line in turn_lines {
            if summary_buf.len() + line.len() + 2 > 7_500 {
                break;
            }
            summary_buf.push_str(&line);
            summary_buf.push('\n');
        }
        summary_buf.push_str(
            "\nPlease acknowledge this handoff context briefly and wait for my next instruction.",
        );

        let proj = ProjectInfo {
            id: src_project_id,
            name: src_project_name,
            path: src_cwd,
            is_git: Path::new(&source.cwd).join(".git").exists(),
            source: source.source.lock().unwrap().clone(),
            is_managed: true,
            pinned: false,
            default_model: None,
            default_mode: None,
            default_provider: Some(target_provider),
        };

        let wt_from = if source.worktree_path.lock().unwrap().is_some() {
            Some(source_session_id.to_string())
        } else {
            None
        };
        let (mut new_summary, _, _) = self
            .create_session_with_options(
                proj,
                CreateSessionOptions {
                    provider: Some(target_provider),
                    model: target_model,
                    mode: target_mode,
                    reasoning_effort: None,
                    use_worktree: false,
                    carry_changes: false,
                    worktree_from_session_id: wt_from,
                    ..Default::default()
                },
            )
            .await?;

        if let Some(new_inner) = self.find_session(&new_summary.id) {
            let handoff_title = format!(
                "Handoff · {}",
                if src_title.is_empty() {
                    new_summary.project_name.clone()
                } else {
                    src_title
                }
            );
            *new_inner.title.lock().unwrap() = handoff_title.clone();
            new_inner.persist_meta();
            new_summary.title = handoff_title;
            // Record handoff context cleanly into session history so UI immediately displays it
            new_inner.emit(json!({
                "type": "user_message",
                "text": summary_buf,
                "has_images": false,
            }));
        }

        Ok((new_summary, summary_buf))
    }

    pub fn last_activity_at(&self) -> Option<String> {
        let mut latest = self
            .sessions
            .lock()
            .unwrap()
            .values()
            .map(|s| s.updated_at.lock().unwrap().clone())
            .filter(|s| !s.is_empty())
            .max();
        if let Some((_, ref convs)) = *self.conversations_cache.lock().unwrap() {
            if let Some(conv_max) = convs
                .iter()
                .map(|c| c.updated_at.clone())
                .filter(|s| !s.is_empty())
                .max()
            {
                if latest.as_ref().map(|l| conv_max > *l).unwrap_or(true) {
                    latest = Some(conv_max);
                }
            }
        }
        latest
    }

    pub fn is_focus_mode(&self) -> bool {
        self.focus_mode.load(Ordering::Relaxed)
    }

    pub fn focus_started_at(&self) -> Option<String> {
        self.focus_started_at.lock().unwrap().clone()
    }

    pub fn is_black_overlay_active(&self) -> bool {
        self.focus_power.is_overlay_active()
    }

    pub fn set_focus_mode(&self, enabled: bool, black_overlay: bool) {
        self.focus_mode.store(enabled, Ordering::SeqCst);
        gravity_remote_core::win::set_focus_child_priority(enabled);
        let started_at = if enabled {
            // Focus Mode takes priority over Gaming Mode throttling
            self.gaming_mode_override.store(false, Ordering::SeqCst);
            gravity_remote_core::win::set_current_process_priority_mode(
                gravity_remote_core::win::ProcessPriorityMode::Normal,
            );
            let ts = chrono::Utc::now().to_rfc3339();
            *self.focus_started_at.lock().unwrap() = Some(ts.clone());
            self.focus_power.enable(black_overlay);
            Some(ts)
        } else {
            *self.focus_started_at.lock().unwrap() = None;
            self.focus_power.disable();
            gravity_remote_core::win::set_current_process_priority(self.is_gaming_mode());
            None
        };
        let active_sessions = self.live_session_count();
        self.broadcast_pc_event(json!({
            "type": "focus_mode_changed",
            "enabled": enabled,
            "black_overlay_active": enabled && black_overlay,
            "started_at": started_at,
        }));
        self.broadcast_pc_event(json!({
            "type": "pc_status_updated",
            "gaming_mode": self.is_gaming_mode(),
            "gaming_mode_manual": self.gaming_mode_manual(),
            "focus_mode": enabled,
            "black_overlay_active": enabled && black_overlay,
            "active_sessions_count": active_sessions,
        }));
    }

    pub fn set_black_overlay(&self, enabled: bool) {
        if enabled && !self.is_focus_mode() {
            self.set_focus_mode(true, true);
            return;
        }
        self.focus_power.set_black_overlay(enabled);
        self.broadcast_pc_event(json!({
            "type": "focus_mode_changed",
            "enabled": self.is_focus_mode(),
            "black_overlay_active": enabled,
            "started_at": self.focus_started_at(),
        }));
    }

    pub fn turn_off_host_display(&self) {
        // Legacy safe alias: opens reversible pure-black Win32 overlay instead of SC_MONITORPOWER.
        self.set_black_overlay(true);
    }

    pub fn is_gaming_mode(&self) -> bool {
        if self.focus_mode.load(Ordering::Relaxed) {
            return false;
        }
        if self.gaming_mode_override.load(Ordering::Relaxed) {
            return true;
        }
        let auto_enabled = self.config.read().unwrap().gaming_mode_auto;
        auto_enabled && gravity_remote_core::win::is_fullscreen_gaming_active()
    }

    pub fn gaming_mode_manual(&self) -> bool {
        self.gaming_mode_override.load(Ordering::Relaxed)
    }

    pub fn set_gaming_mode_manual(&self, enabled: bool) {
        if enabled && self.focus_mode.load(Ordering::Relaxed) {
            self.set_focus_mode(false, false);
        }
        self.gaming_mode_override.store(enabled, Ordering::SeqCst);
        gravity_remote_core::win::set_current_process_priority(enabled);
        let active_sessions = self.live_session_count();
        self.broadcast_pc_event(json!({
            "type": "pc_status_updated",
            "gaming_mode": self.is_gaming_mode(),
            "gaming_mode_manual": enabled,
            "focus_mode": self.is_focus_mode(),
            "active_sessions_count": active_sessions,
        }));
    }

    pub fn live_session_count(&self) -> usize {
        self.sessions
            .lock()
            .unwrap()
            .values()
            .filter(|s| s.live_loop_running.load(Ordering::Relaxed) && !s.is_test)
            .count()
    }

    pub fn broadcast_pc_event(&self, event: Value) {
        let _ = self.pc_events_tx.send(event);
    }

    pub fn start_background_reaper(self: &Arc<Self>) {
        let mgr = Arc::clone(self);
        tokio::spawn(async move {
            let mut last_gaming = mgr.is_gaming_mode();
            let mut interval = tokio::time::interval(Duration::from_secs(30));
            loop {
                interval.tick().await;
                let now_gaming = mgr.is_gaming_mode();
                if now_gaming != last_gaming {
                    last_gaming = now_gaming;
                    if !mgr.is_focus_mode() {
                        gravity_remote_core::win::set_current_process_priority(now_gaming);
                    }
                    mgr.broadcast_pc_event(json!({
                        "type": "pc_status_updated",
                        "gaming_mode": now_gaming,
                        "gaming_mode_manual": mgr.gaming_mode_manual(),
                        "focus_mode": mgr.is_focus_mode(),
                        "active_sessions_count": mgr.live_session_count(),
                    }));
                }
                mgr.reap_idle_sessions();
            }
        });
    }

    /// Puts idle ACP sessions to sleep (dormant) once they exceed idle TTL (3m in Gaming Mode,
    /// otherwise `idle_session_timeout_minutes`, default 10m), releasing `agy.exe` + MCP processes.
    pub fn reap_idle_sessions(&self) {
        let gaming = self.is_gaming_mode();
        let focus = self.is_focus_mode();
        let cfg_mins = self.config.read().unwrap().idle_session_timeout_minutes.max(1);
        let ttl = if focus {
            Duration::from_secs(cfg_mins.max(30) * 60)
        } else if gaming {
            Duration::from_secs(3 * 60)
        } else {
            Duration::from_secs(cfg_mins * 60)
        };

        let to_sleep: Vec<Arc<SessionInner>> = {
            let guard = self.sessions.lock().unwrap();
            guard
                .values()
                .filter(|s| {
                    !s.is_test
                        && s.live_loop_running.load(Ordering::Relaxed)
                        && *s.status.lock().unwrap() == "idle"
                        && s.pending_approval.lock().unwrap().is_none()
                        && s.last_activity.lock().unwrap().elapsed() >= ttl
                })
                .cloned()
                .collect()
        };

        for s in to_sleep {
            let tx = s.cmd_tx.lock().unwrap().clone();
            let _ = tx.try_send(SessionCommand::Sleep);
        }
    }

    /// Enforces `max_live_acp_sessions` (default 2) by sleeping the least-recently-used idle session.
    fn enforce_live_session_cap(&self, except_session_id: &str) {
        let max_live = self.config.read().unwrap().max_live_acp_sessions.max(1);
        let mut live_idle: Vec<(Instant, Arc<SessionInner>)> = Vec::new();
        let mut live_total = 0usize;
        {
            let guard = self.sessions.lock().unwrap();
            for s in guard.values() {
                if s.is_test || !s.live_loop_running.load(Ordering::Relaxed) {
                    continue;
                }
                live_total += 1;
                if s.id == except_session_id {
                    continue;
                }
                if *s.status.lock().unwrap() == "idle" && s.pending_approval.lock().unwrap().is_none() {
                    let last = *s.last_activity.lock().unwrap();
                    live_idle.push((last, Arc::clone(s)));
                }
            }
        }
        if live_total >= max_live && !live_idle.is_empty() {
            live_idle.sort_by_key(|(at, _)| *at);
            let excess = (live_total + 1).saturating_sub(max_live);
            for (_, s) in live_idle.into_iter().take(excess) {
                let tx = s.cmd_tx.lock().unwrap().clone();
                let _ = tx.try_send(SessionCommand::Sleep);
            }
        }
    }

    pub fn subscribe_pc_events(&self) -> broadcast::Receiver<Value> {
        self.pc_events_tx.subscribe()
    }

    pub fn invalidate_conversations_cache(&self) {
        *self.conversations_cache.lock().unwrap() = None;
    }

    pub fn notify_projects_updated(&self) {
        self.invalidate_conversations_cache();
        let v = self.bump_projects_and_config_version();
        let _ = self.pc_events_tx.send(json!({
            "type": "projects_updated",
            "sync_version": v,
        }));
    }

    pub fn cached_conversation_counts(&self) -> HashMap<String, usize> {
        let mut counts: HashMap<String, usize> = HashMap::new();
        let mut seen_ids: HashSet<String> = HashSet::new();
        for s in self.list_sessions() {
            if let Some(ref acp_id) = s.acp_session_id {
                seen_ids.insert(acp_id.clone());
            }
            seen_ids.insert(s.id.clone());
            *counts.entry(s.project_id).or_insert(0) += 1;
        }
        if let Some((_, ref cached)) = *self.conversations_cache.lock().unwrap() {
            for c in cached {
                if seen_ids.contains(&c.session_id) {
                    continue;
                }
                if !c.cwd.trim().is_empty() {
                    let norm = normalize_windows_path_str(&c.cwd);
                    let pid = project_id_for_path(Path::new(&norm));
                    *counts.entry(pid).or_insert(0) += 1;
                }
            }
        }
        counts
    }

    pub fn cached_slash_commands(&self) -> Vec<SlashCommandInfo> {
        self.shared_commands.lock().unwrap().clone()
    }

    fn load_persisted_sessions(&self) {
        let dir = sessions_dir();
        let Ok(entries) = fs::read_dir(&dir) else {
            return;
        };
        let mut metas: Vec<PersistedSessionMeta> = Vec::new();
        for entry in entries.flatten() {
            let p = entry.path();
            if p.extension().and_then(|e| e.to_str()) == Some("json")
                && p.file_name()
                    .and_then(|n| n.to_str())
                    .map(|n| n.ends_with(".meta.json"))
                    .unwrap_or(false)
            {
                if let Ok(raw) = fs::read_to_string(&p) {
                    if let Ok(m) = serde_json::from_str::<PersistedSessionMeta>(&raw) {
                        metas.push(m);
                    }
                }
            }
        }
        metas.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        for meta in metas.into_iter().take(60) {
            let jsonl_path = dir.join(format!("{}.jsonl", safe_file_stem(&meta.id)));
            let mut replay = VecDeque::new();
            let mut max_eid = 0u64;
            let cap = self.config.read().unwrap().replay_buffer_size.max(200);
            if let Ok(raw) = fs::read_to_string(&jsonl_path) {
                for line in raw.lines() {
                    if let Ok(val) = serde_json::from_str::<Value>(line) {
                        if let Some(eid) = val.get("event_id").and_then(|v| v.as_u64()) {
                            max_eid = max_eid.max(eid);
                        }
                        if replay.len() >= cap {
                            replay.pop_front();
                        }
                        replay.push_back(val);
                    }
                }
            }
            let persisted_access = if Path::new(&meta.cwd).is_dir() {
                "ready".to_string()
            } else {
                "read_only".to_string()
            };
            let full_events: Vec<Value> = replay.iter().cloned().collect();
            let (broadcast_tx, _) = broadcast::channel(256);
            let (cmd_tx, _) = mpsc::channel(1);
            let inner = Arc::new(SessionInner {
                id: meta.id.clone(),
                provider: meta.provider,
                acp_session_id: Mutex::new(meta.acp_session_id.or(meta.provider_session_id)),
                project_id: meta.project_id,
                project_name: meta.project_name,
                cwd: meta.cwd,
                title: Mutex::new(meta.title),
                model: Mutex::new(meta.model),
                mode: Mutex::new(meta.mode),
                reasoning_effort: Mutex::new(meta.reasoning_effort),
                status: Mutex::new("dormant".to_string()),
                source: Mutex::new(meta.source),
                app_data_dir: Mutex::new(if meta.app_data_dir.is_empty() {
                    "antigravity-cli".to_string()
                } else {
                    meta.app_data_dir
                }),
                created_at: if meta.created_at.is_empty() {
                    meta.updated_at.clone()
                } else {
                    meta.created_at
                },
                updated_at: Mutex::new(meta.updated_at),
                last_activity: Mutex::new(Instant::now()),
                context_used: Mutex::new(None),
                context_size: Mutex::new(None),
                worktree_path: Mutex::new(meta.worktree_path),
                worktree_branch: Mutex::new(meta.worktree_branch),
                worktree_repo_root: Mutex::new(meta.worktree_repo_root),
                worktree_owner_session_id: Mutex::new(meta.worktree_owner_session_id),
                worktree_created_at: Mutex::new(meta.worktree_created_at),
                is_test: false,
                persist_to_disk: true,
                next_event_id: AtomicU64::new(max_eid + 1),
                replay_capacity: cap,
                replay_buffer: Mutex::new(replay),
                pending_approval: Mutex::new(None),
                broadcast_tx,
                pc_events_tx: self.pc_events_tx.clone(),
                shared_commands: Arc::clone(&self.shared_commands),
                live_loop_running: AtomicBool::new(false),
                cmd_tx: Mutex::new(cmd_tx),
                coalescer: Mutex::new(DeltaCoalescer::default()),
                reopened: AtomicBool::new(true),
                model_changed: AtomicBool::new(false),
                turn_state: Mutex::new(SessionTurnState::default()),
                parent_session_id: meta.parent_session_id,
                nesting_depth: meta.nesting_depth,
                unattended: AtomicBool::new(meta.unattended),
                unattended_latch_tripped: AtomicBool::new(false),
                approval_timeout_override_secs: None,
                recent_user_messages: Mutex::new(VecDeque::new()),
                canonical_id: meta.id.clone(),
                access_mode: Mutex::new(persisted_access),
                resume_capable: AtomicBool::new(true),
                resume_error: Mutex::new(None),
                full_history: Mutex::new(full_events),
                sync_revision: AtomicU64::new(max_eid),
                source_path: Mutex::new(None),
            });
            self.sessions.lock().unwrap().insert(meta.id, inner);
        }
    }

    pub fn list_sessions(&self) -> Vec<SessionSummary> {
        let guard = self.sessions.lock().unwrap();
        let mut list: Vec<SessionSummary> = guard.values().map(|s| s.to_summary()).collect();
        list.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        list
    }

    pub fn get_session_history(&self, session_id: &str) -> Option<Vec<Value>> {
        let s = self.find_session(session_id)?;
        Some(s.snapshot_history())
    }

    #[cfg(test)]
    pub(crate) fn seed_test_events(&self, session_id: &str, title: &str, events: Vec<Value>) {
        if let Some(inner) = self.find_session(session_id) {
            *inner.title.lock().unwrap() = title.to_string();
            for ev in events {
                inner.emit(ev);
            }
            let flushed = inner.coalescer.lock().unwrap().flush_all();
            for ev in flushed {
                inner.emit_raw(ev, true, true);
            }
        }
    }

    #[cfg(test)]
    pub(crate) fn set_test_status(&self, session_id: &str, status: &str) {
        if let Some(inner) = self.find_session(session_id) {
            *inner.status.lock().unwrap() = status.to_string();
        }
    }

    fn find_session(&self, id_or_acp: &str) -> Option<Arc<SessionInner>> {
        let resolved = self.history_store.resolve_canonical_id(id_or_acp);
        let guard = self.sessions.lock().unwrap();
        if let Some(s) = guard.get(id_or_acp) {
            return Some(Arc::clone(s));
        }
        if !resolved.is_empty() && resolved != id_or_acp {
            if let Some(s) = guard.get(&resolved) {
                return Some(Arc::clone(s));
            }
        }
        guard
            .values()
            .find(|s| {
                s.canonical_id == id_or_acp
                    || (!resolved.is_empty() && s.canonical_id == resolved)
                    || s.acp_session_id.lock().unwrap().as_deref() == Some(id_or_acp)
                    || (!resolved.is_empty()
                        && s.acp_session_id.lock().unwrap().as_deref() == Some(resolved.as_str()))
            })
            .cloned()
    }

    pub fn session_cwd(&self, session_id: &str) -> Option<String> {
        self.find_session(session_id).map(|s| s.cwd.clone())
    }

    pub fn session_worktree_meta(&self, session_id: &str) -> Option<SessionWorktreeMeta> {
        let s = self.find_session(session_id)?;
        let wt_path = s.worktree_path.lock().unwrap().clone()?;
        let branch = s.worktree_branch.lock().unwrap().clone().unwrap_or_default();
        let repo_root = s.worktree_repo_root.lock().unwrap().clone().unwrap_or_default();
        let owner = s.worktree_owner_session_id.lock().unwrap().clone();
        let created_at = s.worktree_created_at.lock().unwrap().clone();
        let norm_target = normalize_windows_path_str(&wt_path);
        let active_sessions_count = {
            let guard = self.sessions.lock().unwrap();
            guard
                .values()
                .filter(|other| {
                    *other.status.lock().unwrap() != "closed"
                        && other
                            .worktree_path
                            .lock()
                            .unwrap()
                            .as_deref()
                            .map(|p| normalize_windows_path_str(p).eq_ignore_ascii_case(&norm_target))
                            .unwrap_or(false)
                })
                .count()
        };
        Some(SessionWorktreeMeta {
            worktree_path: wt_path,
            branch,
            repo_root,
            owner_session_id: owner,
            created_at,
            active_sessions_count,
        })
    }

    fn handover_worktree_owner(&self, departing_session_id: &str, worktree_path: &str) -> Option<String> {
        let norm_target = normalize_windows_path_str(worktree_path);
        let borrowers: Vec<Arc<SessionInner>> = {
            let guard = self.sessions.lock().unwrap();
            guard
                .values()
                .filter(|s| {
                    s.id != departing_session_id
                        && *s.status.lock().unwrap() != "closed"
                        && s.worktree_path
                            .lock()
                            .unwrap()
                            .as_deref()
                            .map(|p| normalize_windows_path_str(p).eq_ignore_ascii_case(&norm_target))
                            .unwrap_or(false)
                })
                .cloned()
                .collect()
        };
        if borrowers.is_empty() {
            return None;
        }
        let next_owner = borrowers
            .iter()
            .min_by(|a, b| a.created_at.cmp(&b.created_at).then_with(|| a.id.cmp(&b.id)))
            .map(|s| s.id.clone())?;
        for b in &borrowers {
            *b.worktree_owner_session_id.lock().unwrap() = Some(next_owner.clone());
            b.persist_meta();
        }
        let _ = self.pc_events_tx.send(json!({
            "type": "worktree_owner_changed",
            "worktree_path": worktree_path,
            "previous_owner": departing_session_id,
            "new_owner": next_owner,
        }));
        Some(next_owner)
    }

    pub fn create_session(
        &self,
        project: ProjectInfo,
        model: Option<String>,
        mode: Option<String>,
    ) -> Result<SessionSummary, String> {
        self.create_session_with_provider(project, None, model, mode, None)
    }

    pub fn create_session_with_provider(
        &self,
        project: ProjectInfo,
        provider: Option<ProviderId>,
        model: Option<String>,
        mode: Option<String>,
        reasoning_effort: Option<String>,
    ) -> Result<SessionSummary, String> {
        self.create_session_inner(
            project,
            CreateSessionOptions {
                provider,
                model,
                mode,
                reasoning_effort,
                use_worktree: false,
                carry_changes: false,
                worktree_from_session_id: None,
                ..Default::default()
            },
            None,
        )
    }

    pub async fn create_session_with_options(
        &self,
        project: ProjectInfo,
        opts: CreateSessionOptions,
    ) -> Result<(SessionSummary, Vec<String>, bool), String> {
        let cfg_snap = self.config.read().unwrap().clone();
        let chosen_provider = opts
            .provider
            .or(project.default_provider)
            .unwrap_or(cfg_snap.default_provider);

        let preallocated_num = self.next_session_num.fetch_add(1, Ordering::SeqCst);
        let session_id = format!(
            "sess_{}_{}",
            chrono::Utc::now().timestamp_millis(),
            preallocated_num
        );

        let mut wt_override: Option<WorktreeOverride> = None;
        let mut seeded_files = Vec::new();
        let mut carried_changes = false;

        if let Some(ref src_id) = opts.worktree_from_session_id {
            if let Some(src) = self.find_session(src_id) {
                if let Some(wt_p) = src.worktree_path.lock().unwrap().clone() {
                    let wt_b = src.worktree_branch.lock().unwrap().clone();
                    let wt_r = src.worktree_repo_root.lock().unwrap().clone();
                    let wt_o = src.worktree_owner_session_id.lock().unwrap().clone();
                    let wt_c = src.worktree_created_at.lock().unwrap().clone();
                    wt_override = Some(WorktreeOverride {
                        cwd: wt_p.clone(),
                        path: Some(wt_p),
                        branch: wt_b,
                        repo_root: wt_r,
                        owner_session_id: wt_o,
                        created_at: wt_c,
                    });
                }
            }
        } else if opts.use_worktree || opts.carry_changes {
            let repo_root = PathBuf::from(&project.path);
            let proj_id = project.id.clone();
            let sid = session_id.clone();
            let prov_slug = chosen_provider.as_str().to_string();
            let carry = opts.carry_changes;
            let wt_res = tokio::task::spawn_blocking(move || {
                crate::git_service::create_worktree(&repo_root, &proj_id, &sid, &prov_slug, carry)
            })
            .await
            .map_err(|e| format!("Worktree task join error: {}", e))??;
            seeded_files = wt_res.seeded_files;
            carried_changes = wt_res.carried_changes;
            let now_ts = chrono::Utc::now().to_rfc3339();
            wt_override = Some(WorktreeOverride {
                cwd: wt_res.worktree_path.clone(),
                path: Some(wt_res.worktree_path),
                branch: Some(wt_res.branch),
                repo_root: Some(wt_res.repo_root),
                owner_session_id: Some(session_id.clone()),
                created_at: Some(now_ts),
            });
        }

        let summary = self.create_session_inner(
            project,
            opts,
            Some((session_id, wt_override)),
        )?;
        Ok((summary, seeded_files, carried_changes))
    }

    pub async fn carry_session_to_worktree(
        &self,
        session_id: &str,
    ) -> Result<(SessionSummary, Vec<String>, bool), String> {
        let existing = self
            .find_session(session_id)
            .ok_or_else(|| format!("Session '{}' not found", session_id))?;
        if existing.worktree_path.lock().unwrap().is_some() {
            return Err("Session is already isolated in a Git worktree".to_string());
        }
        let proj = ProjectInfo {
            id: existing.project_id.clone(),
            name: existing.project_name.clone(),
            path: existing.cwd.clone(),
            is_git: Path::new(&existing.cwd).join(".git").exists(),
            source: existing.source.lock().unwrap().clone(),
            is_managed: true,
            pinned: false,
            default_model: Some(existing.model.lock().unwrap().clone()),
            default_mode: Some(existing.mode.lock().unwrap().clone()),
            default_provider: Some(existing.provider),
        };
        let opts = CreateSessionOptions {
            provider: Some(existing.provider),
            model: Some(existing.model.lock().unwrap().clone()),
            mode: Some(existing.mode.lock().unwrap().clone()),
            reasoning_effort: existing.reasoning_effort.lock().unwrap().clone(),
            use_worktree: true,
            carry_changes: true,
            worktree_from_session_id: None,
            ..Default::default()
        };
        self.create_session_with_options(proj, opts).await
    }

    pub async fn remove_session_worktree(
        &self,
        session_id: &str,
    ) -> Result<SessionWorktreeRemoveOutcome, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| format!("Session '{}' not found", session_id))?;
        let wt_path = s
            .worktree_path
            .lock()
            .unwrap()
            .clone()
            .ok_or_else(|| "Session is not attached to a Git worktree".to_string())?;
        let branch = s
            .worktree_branch
            .lock()
            .unwrap()
            .clone()
            .unwrap_or_default();
        let repo_root = s
            .worktree_repo_root
            .lock()
            .unwrap()
            .clone()
            .unwrap_or_else(|| s.cwd.clone());

        if let Some(new_owner) = self.handover_worktree_owner(session_id, &wt_path) {
            *s.worktree_path.lock().unwrap() = None;
            *s.worktree_branch.lock().unwrap() = None;
            *s.worktree_repo_root.lock().unwrap() = None;
            *s.worktree_owner_session_id.lock().unwrap() = None;
            *s.worktree_created_at.lock().unwrap() = None;
            s.persist_meta();
            self.bump_sessions_version();
            return Ok(SessionWorktreeRemoveOutcome {
                removed: false,
                handed_over_to: Some(new_owner.clone()),
                worktree_path: wt_path,
                branch,
                message: format!(
                    "Worktree kept because another active session borrows it; ownership transferred to {}",
                    new_owner
                ),
            });
        }

        let repo_clone = repo_root.clone();
        let wt_clone = wt_path.clone();
        let br_clone = branch.clone();
        let rm = tokio::task::spawn_blocking(move || {
            crate::git_service::remove_worktree(
                Path::new(&repo_clone),
                Path::new(&wt_clone),
                Some(&br_clone),
            )
        })
        .await
        .map_err(|e| format!("Worktree remove join error: {}", e))??;

        *s.worktree_path.lock().unwrap() = None;
        *s.worktree_branch.lock().unwrap() = None;
        *s.worktree_repo_root.lock().unwrap() = None;
        *s.worktree_owner_session_id.lock().unwrap() = None;
        *s.worktree_created_at.lock().unwrap() = None;
        s.persist_meta();
        let sv = self.bump_sessions_version();
        let _ = self.pc_events_tx.send(json!({
            "type": "worktree_removed",
            "session_id": session_id,
            "worktree_path": wt_path,
            "branch": branch,
            "sync_version": sv,
        }));

        Ok(SessionWorktreeRemoveOutcome {
            removed: rm.removed,
            handed_over_to: None,
            worktree_path: rm.worktree_path,
            branch: rm.branch,
            message: rm.message,
        })
    }

    fn create_session_inner(
        &self,
        project: ProjectInfo,
        opts: CreateSessionOptions,
        preallocated: Option<(String, Option<WorktreeOverride>)>,
    ) -> Result<SessionSummary, String> {
        let CreateSessionOptions {
            provider,
            model,
            mode,
            reasoning_effort,
            parent_session_id,
            nesting_depth,
            unattended,
            approval_timeout_override_secs,
            ..
        } = opts;
        let cfg_snap = self.config.read().unwrap().clone();
        let chosen_provider = provider
            .or(project.default_provider)
            .unwrap_or(cfg_snap.default_provider);
        let (session_id, wt_override) = match preallocated {
            Some(pair) => pair,
            None => {
                let session_num = self.next_session_num.fetch_add(1, Ordering::SeqCst);
                (
                    format!("sess_{}_{}", chrono::Utc::now().timestamp_millis(), session_num),
                    None,
                )
            }
        };
        let model_name = model
            .filter(|s| !s.trim().is_empty())
            .or_else(|| project.default_model.clone().filter(|s| !s.trim().is_empty()))
            .or_else(|| {
                cfg_snap
                    .providers
                    .get(chosen_provider)
                    .default_model
                    .clone()
                    .filter(|s| !s.trim().is_empty())
            })
            .unwrap_or_else(|| cfg_snap.default_model.clone());
        let mode_name = mode
            .filter(|s| !s.trim().is_empty())
            .or_else(|| project.default_mode.clone().filter(|s| !s.trim().is_empty()))
            .or_else(|| {
                cfg_snap
                    .providers
                    .get(chosen_provider)
                    .default_mode
                    .clone()
                    .filter(|s| !s.trim().is_empty())
            })
            .unwrap_or_else(|| cfg_snap.default_mode.clone());
        let effort_val = reasoning_effort
            .filter(|s| !s.trim().is_empty())
            .or_else(|| {
                cfg_snap
                    .providers
                    .get(chosen_provider)
                    .default_effort
                    .clone()
                    .filter(|s| !s.trim().is_empty())
            });
        let (broadcast_tx, _) = broadcast::channel(256);
        let (cmd_tx, cmd_rx) = mpsc::channel(32);
        let now = chrono::Utc::now().to_rfc3339();
        let app_dir = match chosen_provider {
            ProviderId::ClaudeCode => "claude_code".to_string(),
            ProviderId::Codex => "codex".to_string(),
            ProviderId::Antigravity => {
                if project.source == "desktop" {
                    "antigravity".to_string()
                } else {
                    "antigravity-cli".to_string()
                }
            }
        };

        let (effective_cwd, wt_path, wt_branch, wt_repo_root, wt_owner, wt_created_at) =
            match wt_override {
                Some(o) => (
                    o.cwd,
                    o.path,
                    o.branch,
                    o.repo_root,
                    o.owner_session_id,
                    o.created_at,
                ),
                None => (project.path.clone(), None, None, None, None, None),
            };
        let inner = Arc::new(SessionInner {
            id: session_id.clone(),
            provider: chosen_provider,
            acp_session_id: Mutex::new(None),
            project_id: project.id.clone(),
            project_name: project.name.clone(),
            cwd: effective_cwd,
            title: Mutex::new("Cuộc trò chuyện mới".to_string()),
            model: Mutex::new(model_name.clone()),
            mode: Mutex::new(mode_name.clone()),
            reasoning_effort: Mutex::new(effort_val),
            status: Mutex::new("initializing".to_string()),
            source: Mutex::new("mobile".to_string()),
            app_data_dir: Mutex::new(app_dir.clone()),
            created_at: now.clone(),
            updated_at: Mutex::new(now),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
            worktree_path: Mutex::new(wt_path),
            worktree_branch: Mutex::new(wt_branch),
            worktree_repo_root: Mutex::new(wt_repo_root),
            worktree_owner_session_id: Mutex::new(wt_owner),
            worktree_created_at: Mutex::new(wt_created_at),
            is_test: false,
            persist_to_disk: self.persist_sessions,
            next_event_id: AtomicU64::new(1),
            replay_capacity: cfg_snap.replay_buffer_size.max(200),
            replay_buffer: Mutex::new(VecDeque::new()),
            pending_approval: Mutex::new(None),
            broadcast_tx,
            pc_events_tx: self.pc_events_tx.clone(),
            shared_commands: Arc::clone(&self.shared_commands),
            live_loop_running: AtomicBool::new(true),
            cmd_tx: Mutex::new(cmd_tx),
            coalescer: Mutex::new(DeltaCoalescer::default()),
            reopened: AtomicBool::new(false),
            model_changed: AtomicBool::new(false),
            turn_state: Mutex::new(SessionTurnState::default()),
            parent_session_id: parent_session_id.clone(),
            nesting_depth,
            unattended: AtomicBool::new(unattended),
            unattended_latch_tripped: AtomicBool::new(false),
            approval_timeout_override_secs,
            recent_user_messages: Mutex::new(VecDeque::new()),
            canonical_id: session_id.clone(),
            access_mode: Mutex::new("ready".to_string()),
            resume_capable: AtomicBool::new(true),
            resume_error: Mutex::new(None),
            full_history: Mutex::new(Vec::new()),
            sync_revision: AtomicU64::new(0),
            source_path: Mutex::new(None),
        });
        self.history_store
            .upsert_conversation(&crate::history_store::CanonicalConversationRecord {
                canonical_id: session_id.clone(),
                provider: chosen_provider,
                native_session_id: None,
                cwd: inner.cwd.clone(),
                project_id: project.id.clone(),
                title: "Cuộc trò chuyện mới".to_string(),
                access_mode: "ready".to_string(),
                updated_at: inner.created_at.clone(),
                last_event_seq: 0,
                source: "mobile".to_string(),
                source_path: None,
                parent_canonical_id: parent_session_id,
            });
        inner.persist_meta();
        self.enforce_live_session_cap(&session_id);
        self.spawn_provider_loop(Arc::clone(&inner), &cfg_snap, None, cmd_rx);

        self.sessions
            .lock()
            .unwrap()
            .insert(session_id.clone(), Arc::clone(&inner));
        *self.conversations_cache.lock().unwrap() = None;
        let sv = self.bump_sessions_version();
        let _ = self.pc_events_tx.send(json!({
            "type": "session_created",
            "session_id": session_id,
            "project_id": project.id,
            "provider": chosen_provider.as_str(),
            "sync_version": sv,
        }));

        Ok(inner.to_summary())
    }

    fn spawn_provider_loop(
        &self,
        inner: Arc<SessionInner>,
        cfg_snap: &BridgeConfig,
        resume_id: Option<String>,
        cmd_rx: mpsc::Receiver<SessionCommand>,
    ) {
        let cwd = PathBuf::from(&inner.cwd);
        let approval_timeout = cfg_snap.approval_timeout_seconds;
        match inner.provider {
            ProviderId::Antigravity => {
                let agy_exe = cfg_snap
                    .providers
                    .antigravity
                    .executable
                    .clone()
                    .filter(|s| !s.trim().is_empty())
                    .unwrap_or_else(|| cfg_snap.agy_executable.clone());
                let app_dir = inner.app_data_dir.lock().unwrap().clone();
                tokio::spawn(async move {
                    run_acp_session_loop(
                        inner,
                        agy_exe,
                        app_dir,
                        cwd,
                        approval_timeout,
                        resume_id,
                        cmd_rx,
                    )
                    .await;
                });
            }
            ProviderId::ClaudeCode => {
                let exe = discover_provider_executable(
                    ProviderId::ClaudeCode,
                    cfg_snap.providers.claude_code.executable.as_deref(),
                )
                .unwrap_or_else(|| {
                    cfg_snap
                        .providers
                        .claude_code
                        .executable
                        .clone()
                        .unwrap_or_else(|| "claude".to_string())
                });
                let claude_env = self.claude_proxy_env.lock().unwrap().clone();
                tokio::spawn(async move {
                    run_claude_session_loop(
                        inner,
                        exe,
                        cwd,
                        approval_timeout,
                        resume_id,
                        claude_env,
                        cmd_rx,
                    )
                    .await;
                });
            }
            ProviderId::Codex => {
                let exe = discover_provider_executable(
                    ProviderId::Codex,
                    cfg_snap.providers.codex.executable.as_deref(),
                )
                .unwrap_or_else(|| {
                    cfg_snap
                        .providers
                        .codex
                        .executable
                        .clone()
                        .unwrap_or_else(|| "codex".to_string())
                });
                let allow_danger = cfg_snap.providers.codex.allow_danger_full_access;
                tokio::spawn(async move {
                    run_codex_session_loop(
                        inner,
                        exe,
                        cwd,
                        approval_timeout,
                        allow_danger,
                        resume_id,
                        cmd_rx,
                    )
                    .await;
                });
            }
        }
    }

    fn combined_local_conversations_fingerprint() -> u64 {
        let a = acp::local_conversations_fingerprint();
        let c = claude_conversations_fingerprint();
        let x = codex_conversations_fingerprint();
        a ^ c.rotate_left(21) ^ x.rotate_left(43)
    }

    async fn fetch_acp_conversations_cached(&self, force_refresh: bool) -> Option<Vec<AcpConversationSummary>> {
        let gaming = self.is_gaming_mode();
        let disk_fp = Self::combined_local_conversations_fingerprint();

        if !force_refresh {
            let guard = self.conversations_cache.lock().unwrap();
            let last_fp = *self.conversations_disk_fp.lock().unwrap();
            if let Some((at, ref list)) = *guard {
                if gaming {
                    return Some(list.clone());
                }
                if (disk_fp != 0 && disk_fp == last_fp) || at.elapsed() < Duration::from_secs(120) {
                    return Some(list.clone());
                }
            } else if gaming {
                return Some(Vec::new());
            }
        }

        // Singleflight dedupe: only one local history scan runs at a time even under burst requests
        let _inflight = self.conversations_inflight.lock().await;
        let fresh_fp = Self::combined_local_conversations_fingerprint();
        if !force_refresh {
            let guard = self.conversations_cache.lock().unwrap();
            let last_fp = *self.conversations_disk_fp.lock().unwrap();
            if let Some((at, ref list)) = *guard {
                if (fresh_fp != 0 && fresh_fp == last_fp) || at.elapsed() < Duration::from_secs(120) {
                    return Some(list.clone());
                }
            }
        }

        // Zero-subprocess merged read across all 3 local CLI history stores:
        // Antigravity SQLite + Claude Code ~/.claude/projects + OpenAI Codex ~/.codex/sessions
        let mut local_list = tokio::task::spawn_blocking(|| {
            let mut merged = acp::list_local_acp_conversations();
            merged.extend(list_local_claude_conversations());
            merged.extend(list_local_codex_conversations());
            merged.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
            merged
        })
        .await
        .unwrap_or_default();

        if !local_list.is_empty() {
            *self.conversations_cache.lock().unwrap() = Some((Instant::now(), local_list.clone()));
            *self.conversations_disk_fp.lock().unwrap() = fresh_fp;
            return Some(local_list);
        }

        // Only fall back to spawning `agy acp --stdio` when explicitly force-refreshed AND local stores are empty
        if !force_refresh || gaming {
            return self
                .conversations_cache
                .lock()
                .unwrap()
                .as_ref()
                .map(|(_, list)| list.clone())
                .or_else(|| Some(Vec::new()));
        }

        let exe = self.config.read().unwrap().agy_executable.clone();
        if let Ok(Ok(list)) = tokio::task::spawn(async move {
            acp::list_all_acp_conversations(&exe).await
        })
        .await
        {
            local_list = list;
            *self.conversations_cache.lock().unwrap() = Some((Instant::now(), local_list.clone()));
            *self.conversations_disk_fp.lock().unwrap() = fresh_fp;
            Some(local_list)
        } else {
            self.conversations_cache
                .lock()
                .unwrap()
                .as_ref()
                .map(|(_, list)| list.clone())
        }
    }

    pub async fn discover_desktop_projects(&self) -> Vec<DesktopProjectInfo> {
        let cfg_snap = self.config.read().unwrap().clone();
        let existing_projects = discover_projects_with_config(&cfg_snap);
        let acp_list = self.fetch_acp_conversations_cached(false).await.unwrap_or_default();

        let mut by_path: HashMap<String, DesktopProjectInfo> = HashMap::new();
        for c in acp_list {
            if c.cwd.trim().is_empty()
                || (c.app_data_dir != "antigravity"
                    && c.app_data_dir != "claude_code"
                    && c.app_data_dir != "codex")
            {
                continue;
            }
            let norm = normalize_windows_path_str(&c.cwd);
            let p = Path::new(&norm);
            if !p.is_dir() || p.parent().is_none() {
                continue;
            }
            let key = norm.to_ascii_lowercase();
            let entry = by_path.entry(key).or_insert_with(|| {
                let matched = existing_projects.iter().find(|ep| {
                    normalize_windows_path_str(&ep.path).eq_ignore_ascii_case(&norm)
                });
                let id = matched
                    .map(|m| m.id.clone())
                    .unwrap_or_else(|| project_id_for_path(p));
                let name = matched
                    .map(|m| m.name.clone())
                    .unwrap_or_else(|| {
                        p.file_name()
                            .and_then(|n| n.to_str())
                            .unwrap_or(&norm)
                            .to_string()
                    });
                DesktopProjectInfo {
                    id,
                    name,
                    path: norm.clone(),
                    conversation_count: 0,
                    last_active_at: c.updated_at.clone(),
                    is_managed: matched.is_some(),
                    is_git: p.join(".git").exists(),
                }
            });
            entry.conversation_count += 1;
            if c.updated_at > entry.last_active_at {
                entry.last_active_at = c.updated_at;
            }
        }

        let mut list: Vec<DesktopProjectInfo> = by_path.into_values().collect();
        list.sort_by(|a, b| {
            b.last_active_at
                .cmp(&a.last_active_at)
                .then_with(|| b.conversation_count.cmp(&a.conversation_count))
        });
        list
    }

    pub async fn list_conversations(&self, force_refresh: bool) -> Vec<ConversationSummary> {
        let cfg_snap = self.config.read().unwrap().clone();
        let projects = discover_projects_with_config(&cfg_snap);
        let acp_list = self.fetch_acp_conversations_cached(force_refresh).await;

        let mut out = Vec::new();
        let mut seen_acp_ids = HashSet::new();
        let local_sessions = self.list_sessions();

        for s in &local_sessions {
            if let Some(ref acp_id) = s.acp_session_id {
                seen_acp_ids.insert(acp_id.clone());
            }
            seen_acp_ids.insert(s.id.clone());
            let norm_cwd = normalize_windows_path_str(&s.cwd);
            let matched_proj = projects.iter().find(|p| {
                p.id == s.project_id
                    || normalize_windows_path_str(&p.path).eq_ignore_ascii_case(&norm_cwd)
            });
            let resolved_project_name = matched_proj
                .map(|p| p.name.clone())
                .unwrap_or_else(|| s.project_name.clone());
            out.push(ConversationSummary {
                id: s.acp_session_id.clone().unwrap_or_else(|| s.id.clone()),
                acp_session_id: s.acp_session_id.clone(),
                title: if s.title.is_empty() {
                    resolved_project_name.clone()
                } else {
                    s.title.clone()
                },
                project_id: s.project_id.clone(),
                project_name: resolved_project_name,
                cwd: s.cwd.clone(),
                model: s.model.clone(),
                mode: s.mode.clone(),
                status: s.status.clone(),
                source: s.source.clone(),
                app_data_dir: s.app_data_dir.clone(),
                updated_at: s.updated_at.clone(),
                in_allowed_roots: true,
                active_session_id: Some(s.id.clone()),
                pending_approval: s.pending_approval.clone(),
                provider: s.provider,
            });
        }

        if let Some(remote_list) = acp_list {
            for c in remote_list {
                if seen_acp_ids.contains(&c.session_id) {
                    continue;
                }
                let norm_cwd = if c.cwd.trim().is_empty() {
                    String::new()
                } else {
                    normalize_windows_path_str(&c.cwd)
                };
                let matched_proj = if norm_cwd.is_empty() {
                    None
                } else {
                    projects.iter().find(|p| {
                        normalize_windows_path_str(&p.path).eq_ignore_ascii_case(&norm_cwd)
                    })
                };
                let in_allowed = !norm_cwd.is_empty()
                    && (matched_proj.is_some()
                        || cfg_snap.allowed_roots.iter().any(|r| {
                            norm_cwd
                                .to_ascii_lowercase()
                                .starts_with(&normalize_windows_path_str(r).to_ascii_lowercase())
                        }));
                let proj_name = matched_proj
                    .map(|p| p.name.clone())
                    .unwrap_or_else(|| {
                        if norm_cwd.is_empty() {
                            "Ngoài Project".to_string()
                        } else {
                            Path::new(&norm_cwd)
                                .file_name()
                                .and_then(|n| n.to_str())
                                .unwrap_or("Workspace")
                                .to_string()
                        }
                    });
                let proj_id = matched_proj
                    .map(|p| p.id.clone())
                    .unwrap_or_else(|| {
                        if norm_cwd.is_empty() {
                            "outside-of-project".to_string()
                        } else {
                            project_id_for_path(Path::new(&norm_cwd))
                        }
                    });
                let source = if c.app_data_dir == "antigravity" {
                    "desktop".to_string()
                } else {
                    "cli".to_string()
                };
                let conv_provider = match c.app_data_dir.as_str() {
                    "claude_code" => ProviderId::ClaudeCode,
                    "codex" => ProviderId::Codex,
                    _ => ProviderId::Antigravity,
                };

                out.push(ConversationSummary {
                    id: c.session_id.clone(),
                    acp_session_id: Some(c.session_id),
                    title: c.title,
                    project_id: proj_id,
                    project_name: proj_name,
                    cwd: norm_cwd,
                    model: cfg_snap
                        .providers
                        .get(conv_provider)
                        .default_model
                        .clone()
                        .unwrap_or_else(|| cfg_snap.default_model.clone()),
                    mode: cfg_snap
                        .providers
                        .get(conv_provider)
                        .default_mode
                        .clone()
                        .unwrap_or_else(|| cfg_snap.default_mode.clone()),
                    status: "pc_saved".to_string(),
                    source,
                    app_data_dir: c.app_data_dir,
                    updated_at: c.updated_at,
                    in_allowed_roots: in_allowed,
                    active_session_id: None,
                    pending_approval: None,
                    provider: conv_provider,
                });
            }
        }

        out.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        out
    }

    pub async fn open_conversation(&self, conv_id: &str) -> Result<SessionSummary, String> {
        let resolved_id = self.history_store.resolve_canonical_id(conv_id);
        let lookup_id = if resolved_id.is_empty() {
            conv_id.to_string()
        } else {
            resolved_id
        };

        if let Some(existing) = self
            .find_session(&lookup_id)
            .or_else(|| self.find_session(conv_id))
        {
            if existing.access_mode.lock().unwrap().as_str() == "ready" {
                self.ensure_live_acp(&existing);
            }
            return Ok(existing.to_summary());
        }

        let convs = self.list_conversations(false).await;
        let conv = convs
            .into_iter()
            .find(|c| {
                c.id == conv_id
                    || c.id == lookup_id
                    || c.acp_session_id.as_deref() == Some(conv_id)
                    || c.acp_session_id.as_deref() == Some(lookup_id.as_str())
            })
            .or_else(|| {
                self.history_store.get_conversation(&lookup_id).map(|rec| ConversationSummary {
                    id: rec.canonical_id.clone(),
                    acp_session_id: rec.native_session_id,
                    title: rec.title,
                    project_id: rec.project_id,
                    project_name: Path::new(&rec.cwd)
                        .file_name()
                        .and_then(|n| n.to_str())
                        .unwrap_or("Workspace")
                        .to_string(),
                    cwd: rec.cwd.clone(),
                    model: String::new(),
                    mode: "default".to_string(),
                    status: "dormant".to_string(),
                    source: rec.source,
                    app_data_dir: String::new(),
                    updated_at: rec.updated_at,
                    in_allowed_roots: rec.access_mode == "ready",
                    active_session_id: None,
                    pending_approval: None,
                    provider: rec.provider,
                })
            })
            .ok_or_else(|| format!("Conversation '{}' not found", conv_id))?;

        let cfg_snap = self.config.read().unwrap().clone();
        let norm_cwd = if conv.cwd.trim().is_empty() {
            String::new()
        } else {
            normalize_windows_path_str(&conv.cwd)
        };
        let cwd_exists = !norm_cwd.is_empty() && PathBuf::from(&norm_cwd).is_dir();
        let access_mode = if cwd_exists && conv.in_allowed_roots {
            "ready".to_string()
        } else if cwd_exists {
            "needs_trust".to_string()
        } else {
            "read_only".to_string()
        };

        let native_sid = conv.acp_session_id.clone().or_else(|| Some(conv.id.clone()));
        let native_source_path = self.history_store.resolve_native_source_path(
            &conv.id,
            conv.provider,
            native_sid.as_deref(),
            None,
        );
        let hydrated_events = self.history_store.load_full_events(
            &conv.id,
            conv.provider,
            native_sid.as_deref(),
            native_source_path.as_deref(),
        );
        let total_hydrated = hydrated_events.len() as u64;
        let cap = cfg_snap.replay_buffer_size.max(200);
        let mut replay_q = VecDeque::with_capacity(hydrated_events.len().min(cap));
        for ev in hydrated_events
            .iter()
            .skip(hydrated_events.len().saturating_sub(cap))
        {
            replay_q.push_back(ev.clone());
        }

        let app_dir = if conv.app_data_dir.is_empty() {
            if conv.source == "desktop" {
                "antigravity".to_string()
            } else {
                "antigravity-cli".to_string()
            }
        } else {
            conv.app_data_dir.clone()
        };

        let (broadcast_tx, _) = broadcast::channel(256);
        let (cmd_tx, cmd_rx) = mpsc::channel(32);
        let is_ready = access_mode == "ready";
        let inner = Arc::new(SessionInner {
            id: conv.id.clone(),
            provider: conv.provider,
            acp_session_id: Mutex::new(conv.acp_session_id.clone()),
            project_id: conv.project_id.clone(),
            project_name: conv.project_name.clone(),
            cwd: if norm_cwd.is_empty() { conv.cwd.clone() } else { norm_cwd.clone() },
            title: Mutex::new(conv.title.clone()),
            model: Mutex::new(conv.model.clone()),
            mode: Mutex::new(conv.mode.clone()),
            reasoning_effort: Mutex::new(None),
            status: Mutex::new(if is_ready {
                "initializing".to_string()
            } else {
                "idle".to_string()
            }),
            source: Mutex::new(conv.source.clone()),
            app_data_dir: Mutex::new(app_dir.clone()),
            created_at: conv.updated_at.clone(),
            updated_at: Mutex::new(conv.updated_at.clone()),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
            worktree_path: Mutex::new(None),
            worktree_branch: Mutex::new(None),
            worktree_repo_root: Mutex::new(None),
            worktree_owner_session_id: Mutex::new(None),
            worktree_created_at: Mutex::new(None),
            is_test: false,
            persist_to_disk: self.persist_sessions,
            next_event_id: AtomicU64::new(total_hydrated + 1),
            replay_capacity: cap,
            replay_buffer: Mutex::new(replay_q),
            pending_approval: Mutex::new(None),
            broadcast_tx,
            pc_events_tx: self.pc_events_tx.clone(),
            shared_commands: Arc::clone(&self.shared_commands),
            live_loop_running: AtomicBool::new(is_ready),
            cmd_tx: Mutex::new(cmd_tx),
            coalescer: Mutex::new(DeltaCoalescer::default()),
            reopened: AtomicBool::new(true),
            model_changed: AtomicBool::new(false),
            turn_state: Mutex::new(SessionTurnState::default()),
            parent_session_id: None,
            nesting_depth: 0,
            unattended: AtomicBool::new(false),
            unattended_latch_tripped: AtomicBool::new(false),
            approval_timeout_override_secs: None,
            recent_user_messages: Mutex::new(VecDeque::new()),
            canonical_id: conv.id.clone(),
            access_mode: Mutex::new(access_mode.clone()),
            resume_capable: AtomicBool::new(true),
            resume_error: Mutex::new(None),
            full_history: Mutex::new(hydrated_events),
            sync_revision: AtomicU64::new(total_hydrated),
            source_path: Mutex::new(native_source_path.clone()),
        });

        self.history_store
            .upsert_conversation(&crate::history_store::CanonicalConversationRecord {
                canonical_id: conv.id.clone(),
                provider: conv.provider,
                native_session_id: conv.acp_session_id.clone(),
                cwd: inner.cwd.clone(),
                project_id: conv.project_id.clone(),
                title: conv.title.clone(),
                access_mode: access_mode.clone(),
                updated_at: conv.updated_at.clone(),
                last_event_seq: total_hydrated,
                source: conv.source.clone(),
                source_path: native_source_path.as_ref().map(|p| p.to_string_lossy().to_string()),
                parent_canonical_id: None,
            });
        self.history_store.register_alias(conv_id, &conv.id);

        if is_ready {
            inner.persist_meta();
            self.enforce_live_session_cap(&conv.id);
            let resume_id = conv.acp_session_id.clone().or_else(|| Some(conv.id.clone()));
            self.spawn_provider_loop(Arc::clone(&inner), &cfg_snap, resume_id, cmd_rx);
        }

        self.sessions
            .lock()
            .unwrap()
            .insert(conv.id.clone(), Arc::clone(&inner));

        Ok(inner.to_summary())
    }

    pub fn get_paginated_messages(
        &self,
        conv_id: &str,
        before_seq: Option<u64>,
        after_seq: Option<u64>,
        limit: usize,
    ) -> Result<Value, String> {
        let canon_id = self.history_store.resolve_canonical_id(conv_id);
        let lookup = if canon_id.is_empty() { conv_id } else { &canon_id };

        if let Some(s) = self.find_session(lookup) {
            let fh = s.full_history.lock().unwrap();
            let page = crate::history_store::paginate_events(&fh, before_seq, after_seq, limit);
            return Ok(json!({
                "canonical_id": s.canonical_id,
                "sync_revision": s.sync_revision.load(Ordering::Relaxed),
                "access_mode": s.access_mode.lock().unwrap().clone(),
                "resume_capable": s.resume_capable.load(Ordering::Relaxed),
                "resume_error": s.resume_error.lock().unwrap().clone(),
                "total_events": page.total_events,
                "has_more": page.has_more,
                "oldest_seq": page.oldest_seq,
                "newest_seq": page.newest_seq,
                "events": page.events,
            }));
        }

        let rec = self
            .history_store
            .get_conversation(lookup)
            .ok_or_else(|| format!("Conversation '{}' not found", conv_id))?;
        let hint = rec.source_path.as_deref().map(Path::new);
        let events = self.history_store.load_full_events(
            &rec.canonical_id,
            rec.provider,
            rec.native_session_id.as_deref(),
            hint,
        );
        let page = crate::history_store::paginate_events(&events, before_seq, after_seq, limit);
        Ok(json!({
            "canonical_id": rec.canonical_id,
            "sync_revision": events.len(),
            "access_mode": rec.access_mode,
            "resume_capable": true,
            "resume_error": Value::Null,
            "total_events": page.total_events,
            "has_more": page.has_more,
            "oldest_seq": page.oldest_seq,
            "newest_seq": page.newest_seq,
            "events": page.events,
        }))
    }

    pub async fn trust_project_from_conversation(&self, conv_id: &str) -> Result<SessionSummary, String> {
        let s = self
            .find_session(conv_id)
            .ok_or_else(|| format!("Conversation '{}' not found", conv_id))?;
        let cwd = s.cwd.trim().to_string();
        if cwd.is_empty() || !Path::new(&cwd).is_dir() {
            return Err("Workspace folder no longer exists on PC".to_string());
        }
        {
            let mut cfg = self.config.write().unwrap();
            let _ = add_or_update_managed_project(
                &mut cfg,
                &cwd,
                None,
                "history_trust",
                None,
                None,
                None,
                false,
            )?;
            let _ = save_config(&cfg);
        }
        *s.access_mode.lock().unwrap() = "ready".to_string();
        self.ensure_live_acp(&s);
        let _ = s.broadcast_tx.send(json!({
            "type": "session_access_updated",
            "canonical_id": s.canonical_id,
            "access_mode": "ready",
        }));
        self.notify_projects_updated();
        Ok(s.to_summary())
    }

    pub async fn continue_conversation_with_context(
        &self,
        conv_id: &str,
    ) -> Result<SessionSummary, String> {
        let s = self
            .find_session(conv_id)
            .ok_or_else(|| format!("Conversation '{}' not found", conv_id))?;
        let (summary, _seed_prompt) = self
            .create_handoff_session(&s.id, s.provider, None, None)
            .await?;
        Ok(summary)
    }

    pub fn live_tailed_native_targets(&self) -> Vec<(String, ProviderId, PathBuf)> {
        let guard = self.sessions.lock().unwrap();
        let mut out = Vec::new();
        for s in guard.values() {
            if s.is_test {
                continue;
            }
            if !matches!(s.provider, ProviderId::ClaudeCode | ProviderId::Codex) {
                continue;
            }
            let cached = s.source_path.lock().unwrap().clone();
            let path_opt = cached.or_else(|| {
                let sid = s.acp_session_id.lock().unwrap().clone();
                let target = sid.as_deref().unwrap_or(&s.canonical_id);
                let found = match s.provider {
                    ProviderId::ClaudeCode => find_claude_jsonl_path(target),
                    ProviderId::Codex => find_codex_rollout_path(target),
                    ProviderId::Antigravity => None,
                };
                if let Some(ref f) = found {
                    *s.source_path.lock().unwrap() = Some(f.clone());
                }
                found
            });
            if let Some(p) = path_opt {
                out.push((s.canonical_id.clone(), s.provider, p));
            }
        }
        out
    }

    pub fn append_external_history_events(&self, canonical_id: &str, new_events: Vec<Value>) {
        if new_events.is_empty() {
            return;
        }
        let Some(s) = self.find_session(canonical_id) else {
            return;
        };
        let recent_users: Vec<String> = s.recent_user_messages.lock().unwrap().iter().cloned().collect();
        let mut added = Vec::new();
        for mut ev in new_events {
            if ev.get("type").and_then(|v| v.as_str()) == Some("user_message") {
                let txt = ev.get("text").and_then(|v| v.as_str()).unwrap_or("").trim();
                if !txt.is_empty() && recent_users.iter().any(|u| u.trim() == txt) {
                    continue;
                }
            }
            let eid = s.next_event_id.fetch_add(1, Ordering::SeqCst);
            if let Some(obj) = ev.as_object_mut() {
                obj.insert("event_id".to_string(), json!(eid));
                obj.insert("event_seq".to_string(), json!(eid));
            }
            {
                let mut buf = s.replay_buffer.lock().unwrap();
                if buf.len() >= s.replay_capacity {
                    buf.pop_front();
                }
                buf.push_back(ev.clone());
            }
            s.full_history.lock().unwrap().push(ev.clone());
            s.sync_revision.store(eid, Ordering::SeqCst);
            added.push(ev);
        }
        if added.is_empty() {
            return;
        }
        let rev = s.sync_revision.load(Ordering::Relaxed);
        let _ = s.broadcast_tx.send(json!({
            "type": "history_sync_delta",
            "canonical_id": s.canonical_id,
            "sync_revision": rev,
            "events": added,
        }));
    }

    fn ensure_live_acp(&self, inner: &Arc<SessionInner>) {
        if inner.is_test {
            return;
        }
        if inner
            .live_loop_running
            .compare_exchange(false, true, Ordering::SeqCst, Ordering::SeqCst)
            .is_ok()
        {
            self.enforce_live_session_cap(&inner.id);
            inner.touch_updated();
            let cfg_snap = self.config.read().unwrap().clone();
            let (cmd_tx, cmd_rx) = mpsc::channel(32);
            *inner.cmd_tx.lock().unwrap() = cmd_tx;
            *inner.status.lock().unwrap() = "initializing".to_string();
            let resume_id = inner.acp_session_id.lock().unwrap().clone();
            self.spawn_provider_loop(Arc::clone(inner), &cfg_snap, resume_id, cmd_rx);
        }
    }

    /// Creates an isolated deterministic mock session for self-tests (approval timeout, WS replay).
    pub fn create_test_session(&self, approval_timeout_secs: u64) -> String {
        let session_num = self.next_session_num.fetch_add(1, Ordering::SeqCst);
        let session_id = format!("test_sess_{}", session_num);
        let (broadcast_tx, _) = broadcast::channel(256);
        let (cmd_tx, mut cmd_rx) = mpsc::channel::<SessionCommand>(32);

        let inner = Arc::new(SessionInner {
            id: session_id.clone(),
            provider: ProviderId::Antigravity,
            acp_session_id: Mutex::new(None),
            project_id: "test".to_string(),
            project_name: "Test".to_string(),
            cwd: std::env::temp_dir().to_string_lossy().to_string(),
            title: Mutex::new("Test Session".to_string()),
            model: Mutex::new("test-model".to_string()),
            mode: Mutex::new("default".to_string()),
            reasoning_effort: Mutex::new(None),
            status: Mutex::new("idle".to_string()),
            source: Mutex::new("mobile".to_string()),
            app_data_dir: Mutex::new("antigravity-cli".to_string()),
            created_at: chrono::Utc::now().to_rfc3339(),
            updated_at: Mutex::new(chrono::Utc::now().to_rfc3339()),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
            worktree_path: Mutex::new(None),
            worktree_branch: Mutex::new(None),
            worktree_repo_root: Mutex::new(None),
            worktree_owner_session_id: Mutex::new(None),
            worktree_created_at: Mutex::new(None),
            is_test: true,
            persist_to_disk: false,
            next_event_id: AtomicU64::new(1),
            replay_capacity: 50,
            replay_buffer: Mutex::new(VecDeque::new()),
            pending_approval: Mutex::new(None),
            broadcast_tx,
            pc_events_tx: self.pc_events_tx.clone(),
            shared_commands: Arc::clone(&self.shared_commands),
            live_loop_running: AtomicBool::new(true),
            cmd_tx: Mutex::new(cmd_tx),
            coalescer: Mutex::new(DeltaCoalescer::default()),
            reopened: AtomicBool::new(false),
            model_changed: AtomicBool::new(false),
            turn_state: Mutex::new(SessionTurnState::default()),
            parent_session_id: None,
            nesting_depth: 0,
            unattended: AtomicBool::new(false),
            unattended_latch_tripped: AtomicBool::new(false),
            approval_timeout_override_secs: Some(approval_timeout_secs),
            recent_user_messages: Mutex::new(VecDeque::new()),
            canonical_id: session_id.clone(),
            access_mode: Mutex::new("ready".to_string()),
            resume_capable: AtomicBool::new(true),
            resume_error: Mutex::new(None),
            full_history: Mutex::new(Vec::new()),
            sync_revision: AtomicU64::new(0),
            source_path: Mutex::new(None),
        });

        let inner_clone = Arc::clone(&inner);
        tokio::spawn(async move {
            while let Some(cmd) = cmd_rx.recv().await {
                match cmd {
                    SessionCommand::Prompt { text, .. } => {
                        inner_clone.set_status("running");
                        inner_clone.emit(json!({
                            "type": "text_delta",
                            "text": format!("Echo: {}", text),
                        }));
                        if text.contains("__TRIGGER_APPROVAL__") {
                            let (tx, rx) = oneshot::channel::<String>();
                            let req_id = "req_test_1".to_string();
                            let detail_str = if text.contains("__DANGER_CMD__") {
                                r#"{"command":"rm -rf ./important"}"#
                            } else {
                                "echo test"
                            };
                            let assess = assess_approval(
                                "Bash",
                                "Test Shell Command",
                                detail_str,
                                &inner_clone.cwd,
                                false,
                            );
                            let opts = filter_options_for_assessment(
                                json!(["allow_once", "allow_always", "deny"]),
                                &assess,
                            );
                            let snap = inner_clone.emit(json!({
                                "type": "approval_required",
                                "request_id": req_id,
                                "title": "Test Shell Command",
                                "detail": detail_str,
                                "options": opts,
                                "timeout_seconds": approval_timeout_secs,
                                "is_dangerous": assess.is_dangerous,
                                "danger_kinds": assess.kinds,
                                "requires_step_up": assess.requires_step_up,
                                "clamp_to_allow_once": assess.clamp_to_allow_once,
                                "command_prefix": assess.command_prefix,
                                "danger_reason": assess.reason,
                            }));
                            *inner_clone.pending_approval.lock().unwrap() = Some(PendingApproval {
                                request_id: req_id.clone(),
                                event_snapshot: snap,
                                assessment: assess,
                                tx,
                            });
                            let decision = if inner_clone.is_unattended_latched() {
                                "deny".to_string()
                            } else {
                                let eff_secs = inner_clone.effective_approval_timeout_secs(approval_timeout_secs);
                                match tokio::time::timeout(
                                    Duration::from_secs(eff_secs),
                                    rx,
                                )
                                .await
                                {
                                    Ok(Ok(d)) => d,
                                    _ => {
                                        inner_clone.trip_unattended_latch_on_timeout();
                                        "deny".to_string()
                                    }
                                }
                            };
                            *inner_clone.pending_approval.lock().unwrap() = None;
                            inner_clone.emit(json!({
                                "type": "approval_resolved",
                                "request_id": req_id,
                                "decision": decision,
                            }));
                        }
                        inner_clone.emit(json!({
                            "type": "turn_complete",
                            "finish_reason": "stop",
                        }));
                        inner_clone.set_status("idle");
                    }
                    SessionCommand::SetConfig { model, mode, reply } => {
                        if let Some(m) = model {
                            *inner_clone.model.lock().unwrap() = m;
                        }
                        if let Some(md) = mode {
                            *inner_clone.mode.lock().unwrap() = md;
                        }
                        let m_now = inner_clone.model.lock().unwrap().clone();
                        let md_now = inner_clone.mode.lock().unwrap().clone();
                        inner_clone.emit(json!({
                            "type": "session_config_updated",
                            "model": m_now,
                            "mode": md_now,
                        }));
                        inner_clone.set_status("idle");
                        let _ = reply.send(Ok(()));
                    }
                    SessionCommand::Cancel => {
                        inner_clone.set_status("idle");
                    }
                    SessionCommand::Sleep => break,
                    SessionCommand::Close => break,
                }
            }
        });

        self.sessions.lock().unwrap().insert(session_id.clone(), inner);
        session_id
    }

    /// Signals a session's CLI subprocess to shut down without removing metadata from the registry,
    /// allowing callers such as Arena cleanup to read and remove its Git worktree safely afterward.
    pub async fn stop_session_process(&self, session_id: &str) -> bool {
        let Some(s) = self.find_session(session_id) else {
            return false;
        };
        let tx = s.cmd_tx.lock().unwrap().clone();
        let _ = tx.send(SessionCommand::Close).await;
        s.set_status("closed");
        self.bump_sessions_version();
        true
    }

    pub async fn close_session(&self, session_id: &str) -> bool {
        let handed_over_wt: Option<(String, Option<String>)> = {
            if let Some(s) = self.find_session(session_id) {
                let wt = s.worktree_path.lock().unwrap().clone();
                if let Some(wt_path) = wt {
                    let owner = s.worktree_owner_session_id.lock().unwrap().clone();
                    if owner.as_deref() == Some(&s.id) {
                        let new_owner = self.handover_worktree_owner(&s.id, &wt_path);
                        Some((wt_path, new_owner))
                    } else {
                        Some((wt_path, owner))
                    }
                } else {
                    None
                }
            } else {
                None
            }
        };
        let _ = handed_over_wt;

        let entry = self.sessions.lock().unwrap().remove(session_id);
        if let Some(s) = entry {
            let tx = s.cmd_tx.lock().unwrap().clone();
            let _ = tx.send(SessionCommand::Close).await;
            s.set_status("closed");
            if self.persist_sessions {
                let dir = sessions_dir();
                let stem = safe_file_stem(&s.id);
                let _ = fs::remove_file(dir.join(format!("{}.meta.json", stem)));
                let _ = fs::remove_file(dir.join(format!("{}.jsonl", stem)));
            }
            *self.conversations_cache.lock().unwrap() = None;
            let sv = self.bump_sessions_version();
            let _ = self.pc_events_tx.send(json!({
                "type": "session_closed",
                "session_id": s.id,
                "project_id": s.project_id,
                "sync_version": sv,
            }));
            true
        } else {
            false
        }
    }

    pub fn subscribe(
        &self,
        session_id: &str,
        last_event_id: u64,
    ) -> Option<(Vec<Value>, broadcast::Receiver<Value>)> {
        let s = self.find_session(session_id)?;
        let replay = s.replay_since(last_event_id);
        let rx = s.broadcast_tx.subscribe();
        Some((replay, rx))
    }

    pub async fn send_prompt(&self, session_id: &str, text: String) -> Result<(), String> {
        self.send_prompt_rich(session_id, text, Vec::new(), None).await
    }

    pub async fn send_prompt_rich(
        &self,
        session_id: &str,
        text: String,
        images: Vec<PromptImageAttachment>,
        client_msg_id: Option<String>,
    ) -> Result<(), String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        if s.access_mode.lock().unwrap().as_str() != "ready" {
            return Err("Workspace requires trust or is read-only. Trust folder first to send messages.".to_string());
        }
        s.record_human_user_message(&text);
        if s.turn_state
            .lock()
            .unwrap()
            .prompt_mirror
            .is_duplicate_uuid_and_record(client_msg_id.as_deref(), &text, Instant::now())
        {
            return Ok(());
        }
        s.reopened.store(false, Ordering::Relaxed);
        s.model_changed.store(false, Ordering::Relaxed);
        let fp = compute_turn_config_fingerprint(
            s.provider,
            &s.model.lock().unwrap(),
            &s.mode.lock().unwrap(),
            s.reasoning_effort.lock().unwrap().as_deref(),
            &s.cwd,
        );
        self.warm_pool.lock().unwrap().mark_warm(
            session_id,
            fp,
            Instant::now(),
            false,
            s.pending_approval.lock().unwrap().is_some(),
        );
        if let Some(cooldown) = self
            .crash_loops
            .lock()
            .unwrap()
            .remaining_cooldown_secs(&s.id, Instant::now())
        {
            return Err(format!(
                "Driver crash-loop breaker open for {}s — please retry shortly",
                cooldown
            ));
        }
        self.ensure_live_acp(&s);
        let tx = s.cmd_tx.lock().unwrap().clone();
        tx.send(SessionCommand::Prompt {
            text,
            images,
            client_msg_id,
        })
        .await
        .map_err(|_| "Session closed".to_string())
    }

    pub async fn update_session_config(
        &self,
        session_id: &str,
        model: Option<String>,
        mode: Option<String>,
    ) -> Result<SessionSummary, String> {
        self.update_session_config_with_effort(session_id, model, mode, None)
            .await
    }

    pub async fn update_session_config_with_effort(
        &self,
        session_id: &str,
        model: Option<String>,
        mode: Option<String>,
        reasoning_effort: Option<String>,
    ) -> Result<SessionSummary, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        if let Some(eff) = reasoning_effort.filter(|v| !v.trim().is_empty()) {
            *s.reasoning_effort.lock().unwrap() = Some(eff);
            s.persist_meta();
        }
        if model.is_none() && mode.is_none() {
            return Ok(s.to_summary());
        }
        self.ensure_live_acp(&s);
        let prev_model = s.model.lock().unwrap().clone();
        if let Some(ref new_m) = model {
            if !new_m.trim().is_empty() && new_m.trim() != prev_model {
                s.model_changed.store(true, Ordering::Relaxed);
            }
        }
        let (reply_tx, reply_rx) = oneshot::channel();
        let tx = s.cmd_tx.lock().unwrap().clone();
        tx.send(SessionCommand::SetConfig {
            model,
            mode,
            reply: reply_tx,
        })
        .await
        .map_err(|_| "Session closed".to_string())?;
        match tokio::time::timeout(Duration::from_secs(10), reply_rx).await {
            Ok(Ok(Ok(()))) => Ok(s.to_summary()),
            Ok(Ok(Err(e))) => Err(e),
            Ok(Err(_)) => Err("Config update cancelled".to_string()),
            Err(_) => Err("Timed out updating session config".to_string()),
        }
    }

    pub async fn list_conversations_filtered(
        &self,
        provider: Option<ProviderId>,
        force_refresh: bool,
    ) -> Vec<ConversationSummary> {
        let all = self.list_conversations(force_refresh).await;
        match provider {
            Some(p) => all.into_iter().filter(|c| c.provider == p).collect(),
            None => all,
        }
    }

    pub async fn cancel_session(&self, session_id: &str) -> Result<(), String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let (unsent_prompt, queue_paused_snapshot) = {
            let mut ts = s.turn_state.lock().unwrap();
            let was_running =
                matches!(ts.status_machine.base_activity, BaseActivity::Running)
                    || !ts.status_machine.open_gates.is_empty();
            let unsent = if !ts.active_turn_has_output && (was_running || ts.last_user_prompt.is_some()) {
                ts.last_user_prompt.take()
            } else {
                None
            };
            let paused_snap = if !ts.queued_prompts.is_empty() && !ts.queue_paused {
                ts.queue_paused = true;
                Some(ts.queued_prompts.iter().cloned().collect::<Vec<_>>())
            } else {
                None
            };
            (unsent, paused_snap)
        };
        if let Some((text, attachments, client_msg_id)) = unsent_prompt {
            {
                let mut buf = s.replay_buffer.lock().unwrap();
                if buf
                    .back()
                    .and_then(|v| v.get("type").and_then(|t| t.as_str()))
                    == Some("user_message")
                    && buf
                        .back()
                        .and_then(|v| v.get("text").and_then(|t| t.as_str()))
                        == Some(text.as_str())
                {
                    buf.pop_back();
                }
            }
            s.emit_with_options(
                json!({
                    "type": "prompt_unsent",
                    "session_id": session_id,
                    "text": text,
                    "attachments": attachments,
                    "client_msg_id": client_msg_id,
                }),
                false,
                true,
            );
        }
        if let Some(queue) = queue_paused_snapshot {
            s.emit_with_options(
                json!({
                    "type": "queue_updated",
                    "session_id": session_id,
                    "paused": true,
                    "reason": "cancelled",
                    "queue": queue,
                }),
                false,
                true,
            );
        }
        let tx = s.cmd_tx.lock().unwrap().clone();
        tx.send(SessionCommand::Cancel)
            .await
            .map_err(|_| "Session closed".to_string())
    }

    pub fn resolve_approval(
        &self,
        session_id: &str,
        request_id: &str,
        decision: &str,
    ) -> Result<(), String> {
        self.resolve_approval_clamped(session_id, request_id, decision)
            .map(|_| ())
    }

    pub fn set_session_unattended(&self, session_id: &str, unattended: bool) -> bool {
        let Some(s) = self.find_session(session_id) else {
            return false;
        };
        s.unattended.store(unattended, Ordering::Release);
        true
    }

    pub fn is_session_unattended_latched(&self, session_id: &str) -> bool {
        self.find_session(session_id)
            .is_some_and(|s| s.is_unattended_latched())
    }

    pub fn effective_session_approval_timeout_secs(&self, session_id: &str) -> Option<u64> {
        let cfg_default = self.config.read().unwrap().approval_timeout_seconds;
        self.find_session(session_id)
            .map(|s| s.effective_approval_timeout_secs(cfg_default))
    }

    pub fn record_session_gate_timeout(&self, session_id: &str) -> bool {
        self.find_session(session_id)
            .is_some_and(|s| s.trip_unattended_latch_on_timeout())
    }

    pub fn recent_user_messages(&self, session_id: &str) -> Vec<String> {
        self.find_session(session_id)
            .map(|s| s.recent_user_messages.lock().unwrap().iter().cloned().collect())
            .unwrap_or_default()
    }

    pub fn session_summary(&self, session_id: &str) -> Option<SessionSummary> {
        self.find_session(session_id).map(|s| s.to_summary())
    }

    pub fn deliver_peer_message(&self, to_session_id: &str, from_session_id: &str, message: &str) -> Result<(), String> {
        let target = self
            .find_session(to_session_id)
            .ok_or_else(|| format!("Target session '{}' not found", to_session_id))?;
        target.emit(json!({
            "type": "peer_message",
            "from_session_id": from_session_id,
            "to_session_id": to_session_id,
            "message": message,
            "timestamp": chrono::Utc::now().to_rfc3339(),
        }));
        Ok(())
    }

    /// Resolves a pending approval while enforcing server-side Danger Clamp (14 `DangerKind`s +
    /// `Edit`/`Write` session-to-turn downgrade). Always clamps `allow_always -> allow_once`
    /// when flagged, regardless of what the client submitted.
    pub fn resolve_approval_clamped(
        &self,
        session_id: &str,
        request_id: &str,
        decision: &str,
    ) -> Result<ClampedDecision, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let mut guard = s.pending_approval.lock().unwrap();
        if let Some(pending) = guard.take() {
            if pending.request_id != request_id {
                *guard = Some(pending);
                return Err("Mismatched request_id".to_string());
            }
            let clamped = clamp_approval_decision(decision, &pending.assessment);
            let _ = pending.tx.send(clamped.effective_decision.clone());
            Ok(clamped)
        } else {
            Err("No pending approval".to_string())
        }
    }

    pub async fn get_models(&self) -> Vec<ModelInfo> {
        let gaming = self.is_gaming_mode();
        {
            let guard = self.models_cache.lock().unwrap();
            if let Some((at, ref list)) = *guard {
                if gaming || at.elapsed() < Duration::from_secs(300) {
                    return list.clone();
                }
            }
        }
        if gaming {
            return vec![
                ModelInfo {
                    id: "gemini-4-hydrogen-high".to_string(),
                    name: "Gemini 4 Hydrogen (High)".to_string(),
                },
                ModelInfo {
                    id: "gemini-4-hydrogen-xhigh".to_string(),
                    name: "Gemini 4 Hydrogen (XHigh)".to_string(),
                },
                ModelInfo {
                    id: "gemini-4-hydrogen-medium".to_string(),
                    name: "Gemini 4 Hydrogen (Medium)".to_string(),
                },
                ModelInfo {
                    id: "gemini-4-hydrogen-low".to_string(),
                    name: "Gemini 4 Hydrogen (Low)".to_string(),
                },
            ];
        }
        let exe = self.config.read().unwrap().agy_executable.clone();
        let fetched = tokio::task::spawn_blocking(move || agy::fetch_models(&exe))
            .await
            .ok()
            .and_then(|r| r.ok())
            .unwrap_or_else(|| {
                vec![
                    ModelInfo {
                        id: "gemini-4-hydrogen-high".to_string(),
                        name: "Gemini 4 Hydrogen (High)".to_string(),
                    },
                    ModelInfo {
                        id: "gemini-4-hydrogen-xhigh".to_string(),
                        name: "Gemini 4 Hydrogen (XHigh)".to_string(),
                    },
                    ModelInfo {
                        id: "gemini-4-hydrogen-medium".to_string(),
                        name: "Gemini 4 Hydrogen (Medium)".to_string(),
                    },
                    ModelInfo {
                        id: "gemini-4-hydrogen-low".to_string(),
                        name: "Gemini 4 Hydrogen (Low)".to_string(),
                    },
                ]
            });
        *self.models_cache.lock().unwrap() = Some((Instant::now(), fetched.clone()));
        fetched
    }

    pub async fn get_usage(&self) -> Result<UsageResponse, String> {
        let gaming = self.is_gaming_mode();
        let cache_ttl = Duration::from_secs(self.config.read().unwrap().usage_cache_seconds.max(60));
        {
            let guard = self.usage_cache.lock().unwrap();
            if let Some((at, ref cached)) = *guard {
                if gaming || at.elapsed() < cache_ttl {
                    return Ok(cached.clone());
                }
            }
        }
        if gaming {
            return Ok(UsageResponse {
                cached_at: chrono::Utc::now().to_rfc3339(),
                parsed: None,
                raw_text: "PC is in Gaming Mode (cached quota unavailable yet)".to_string(),
            });
        }
        let exe = self.config.read().unwrap().agy_executable.clone();
        let res = tokio::task::spawn_blocking(move || agy::fetch_usage(&exe))
            .await
            .map_err(|e| format!("Task join error: {}", e))??;
        *self.usage_cache.lock().unwrap() = Some((Instant::now(), res.clone()));
        Ok(res)
    }

    pub async fn get_models_for_provider(&self, provider: ProviderId) -> Vec<ModelInfo> {
        match provider {
            ProviderId::Antigravity => self.get_models().await,
            ProviderId::ClaudeCode => ClaudeCodeDriver::default_models(),
            ProviderId::Codex => CodexDriver::default_models(),
        }
    }

    pub async fn get_usage_for_provider(&self, provider: ProviderId) -> Result<UsageResponse, String> {
        match provider {
            ProviderId::Antigravity => self.get_usage().await,
            ProviderId::ClaudeCode => ClaudeCodeDriver.fetch_usage("claude"),
            ProviderId::Codex => CodexDriver.fetch_usage("codex"),
        }
    }

    pub fn stats_engine(&self) -> Arc<StatsEngine> {
        Arc::clone(&self.stats)
    }

    pub fn quota_buckets_snapshot(&self) -> ProviderQuotaDiskStore {
        self.stats.quota_snapshot()
    }

    pub fn near_limit_alerts_snapshot(&self) -> Vec<NearLimitAlert> {
        warm_pool_alerts(&self.stats)
    }

    pub fn cost_insights_snapshot(&self) -> CostInsightsSnapshot {
        self.stats.refresh_insights()
    }

    pub fn session_burn_forecast(&self, session_id: &str) -> Result<BurnForecast, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        Ok(s.compute_burn_forecast_now())
    }

    pub async fn triage_stop_session(&self, session_id: &str) -> Result<SessionSummary, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let tx = s.cmd_tx.lock().unwrap().clone();
        let _ = tx.send(SessionCommand::Cancel).await;
        s.emit(json!({
            "type": "queue_paused",
            "reason": "near_limit_triage",
        }));
        Ok(s.to_summary())
    }

    pub fn park_held_card_for_compact(&self, card: HeldCard) {
        self.held_cards.lock().unwrap().park(card);
    }

    pub fn take_held_card(&self, session_id: &str) -> Option<HeldCard> {
        self.held_cards.lock().unwrap().take(session_id)
    }

    pub fn record_driver_abnormal_exit(&self, session_id: &str) -> Option<u64> {
        self.crash_loops
            .lock()
            .unwrap()
            .record_abnormal_exit(session_id, Instant::now())
    }

    pub fn check_idle_auto_compact_candidates(&self) -> Vec<String> {
        let near_limit = !self.near_limit_alerts_snapshot().is_empty();
        let guard = self.sessions.lock().unwrap();
        let mut candidates = Vec::new();
        for s in guard.values() {
            if s.is_test || !s.live_loop_running.load(Ordering::Relaxed) {
                continue;
            }
            if *s.status.lock().unwrap() != "idle" {
                continue;
            }
            let idle_secs = s.last_activity.lock().unwrap().elapsed().as_secs();
            let used = s.context_used.lock().unwrap().unwrap_or(0);
            let size = s.context_size.lock().unwrap().unwrap_or(0);
            let supports_compact = matches!(s.provider, ProviderId::ClaudeCode);
            if should_trigger_idle_auto_compact(
                idle_secs,
                used,
                size,
                None,
                near_limit,
                supports_compact,
            ) {
                candidates.push(s.id.clone());
            }
        }
        candidates
    }

    // -----------------------------------------------------------------------
    // Sprint 22: In-App MCP Hooks, Status Reconcile, Side Chats, Steer/Queue, Fork
    // -----------------------------------------------------------------------

    pub fn emit_wrap_up_card(
        &self,
        session_id: &str,
        run_id: &str,
        summary: String,
        question: Option<String>,
        actions: Vec<Value>,
    ) {
        let Some(s) = self.find_session(session_id) else {
            return;
        };
        s.emit(json!({
            "type": "wrap_up_card",
            "session_id": session_id,
            "run_id": run_id,
            "summary": summary,
            "question": question,
            "actions": actions,
        }));
    }

    pub fn apply_mcp_plan_update(&self, session_id: &str, args: &Value) -> Result<Vec<Value>, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let raw_steps = args
            .get("steps")
            .or_else(|| args.get("items"))
            .and_then(|v| v.as_array())
            .ok_or_else(|| "update_plan requires 'steps' or 'items' array".to_string())?;
        let mut normalized = Vec::with_capacity(raw_steps.len());
        for item in raw_steps {
            let title = item
                .get("step")
                .or_else(|| item.get("title"))
                .and_then(|v| v.as_str())
                .unwrap_or("")
                .trim();
            if title.is_empty() {
                continue;
            }
            let status = item
                .get("status")
                .and_then(|v| v.as_str())
                .unwrap_or("pending");
            let note = item.get("note").and_then(|v| v.as_str());
            let mut obj = json!({ "title": title, "status": status });
            if let Some(n) = note {
                obj["note"] = json!(n);
            }
            normalized.push(obj);
        }
        {
            let mut ts = s.turn_state.lock().unwrap();
            ts.plan_steps = normalized.clone();
        }
        let explanation = args.get("explanation").and_then(|v| v.as_str());
        s.emit(json!({
            "type": "plan_updated",
            "steps": normalized,
            "explanation": explanation,
            "source": "mcp",
        }));
        Ok(normalized)
    }

    pub fn record_code_review_report(&self, session_id: &str, args: &Value) -> Result<Value, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let findings_arr = args
            .get("findings")
            .and_then(|v| v.as_array())
            .cloned()
            .unwrap_or_default();
        let summary = args
            .get("summary")
            .and_then(|v| v.as_str())
            .unwrap_or("Code review completed.")
            .to_string();
        let branch = args
            .get("branch")
            .and_then(|v| v.as_str())
            .map(str::to_string)
            .or_else(|| s.worktree_branch.lock().unwrap().clone());
        let base_branch = args
            .get("base_branch")
            .and_then(|v| v.as_str())
            .unwrap_or("main")
            .to_string();
        let snapshot = json!({
            "summary": summary,
            "branch": branch,
            "base_branch": base_branch,
            "findings": findings_arr,
            "findings_count": findings_arr.len(),
            "created_at": chrono::Utc::now().to_rfc3339(),
        });
        {
            let mut ts = s.turn_state.lock().unwrap();
            ts.code_review = Some(snapshot.clone());
        }
        s.emit(json!({
            "type": "code_review_report",
            "session_id": session_id,
            "review": snapshot,
        }));
        Ok(snapshot)
    }

    pub fn reconcile_snapshot(&self, session_id: &str) -> Option<Value> {
        let s = self.find_session(session_id)?;
        let ts = s.turn_state.lock().unwrap();
        let mut snap = ts.status_machine.reconcile_snapshot();
        if let Some(obj) = snap.as_object_mut() {
            obj.insert("session_id".to_string(), json!(session_id));
            obj.insert("plan_steps".to_string(), json!(ts.plan_steps));
            obj.insert(
                "queue".to_string(),
                json!(ts.queued_prompts.iter().cloned().collect::<Vec<_>>()),
            );
            obj.insert("queue_paused".to_string(), json!(ts.queue_paused));
            obj.insert(
                "steers".to_string(),
                json!(ts.steer_queue.iter().cloned().collect::<Vec<_>>()),
            );
            obj.insert("asides_count".to_string(), json!(ts.asides.len()));
            if let Some(ref rev) = ts.code_review {
                obj.insert("code_review".to_string(), rev.clone());
            }
        }
        Some(snap)
    }

    /// Read-Only Side Chat (EC-88): reads replay_buffer context without mutating
    /// main transcript history, disk JSONL, or session activity state.
    pub fn run_aside_query(
        &self,
        session_id: &str,
        anchor_message_id: Option<String>,
        anchor_snippet: Option<String>,
        question: String,
        simple_mode: bool,
        break_down: bool,
    ) -> Result<AsideEntry, String> {
        let trimmed_q = question.trim();
        if trimmed_q.is_empty() {
            return Err("Aside question cannot be empty".to_string());
        }
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;

        // Snapshot relevant context from replay_buffer in read-only fashion
        let context_snippet = {
            let buf = s.replay_buffer.lock().unwrap();
            let anchored = anchor_message_id.as_deref().and_then(|aid| {
                let target_eid = aid.parse::<u64>().ok();
                buf.iter().rev().find(|ev| {
                    target_eid
                        .map(|eid| ev.get("event_id").and_then(|v| v.as_u64()) == Some(eid))
                        .unwrap_or(false)
                })
            });
            let recent_text = anchored
                .and_then(|ev| ev.get("text").and_then(|v| v.as_str()).map(str::to_string))
                .or_else(|| {
                    anchor_snippet
                        .as_deref()
                        .map(str::trim)
                        .filter(|s| !s.is_empty())
                        .map(str::to_string)
                })
                .unwrap_or_else(|| {
                    buf.iter()
                        .rev()
                        .filter_map(|ev| ev.get("text").and_then(|v| v.as_str()))
                        .take(3)
                        .collect::<Vec<_>>()
                        .into_iter()
                        .rev()
                        .collect::<Vec<_>>()
                        .join(" ")
                });
            let clipped: String = recent_text.chars().take(280).collect();
            clipped
        };

        let lower_ctx = context_snippet.to_ascii_lowercase();
        let lower_q = trimmed_q.to_ascii_lowercase();
        let decision_needed = if lower_ctx.contains("decision")
            || lower_ctx.contains("choose")
            || lower_ctx.contains("option")
            || lower_ctx.contains("?")
            || lower_q.contains("should i")
            || lower_q.contains("which")
        {
            Some(
                "Cần bạn quyết định: chọn phương án ưu tiên trước khi tiếp tục luồng chính."
                    .to_string(),
            )
        } else {
            None
        };

        let ctx_preview = if context_snippet.is_empty() {
            "the active workspace turn".to_string()
        } else {
            format!("\"{}\"", context_snippet.trim())
        };

        let answer = if break_down {
            format!(
                "Step-by-step breakdown for \"{}\":\n1. Scope: Inspecting {}.\n2. Impact: Read-only side query — main session history and files remain untouched.\n3. Next step: Reply here or return to the main stream to act.",
                trimmed_q, ctx_preview
            )
        } else if simple_mode {
            format!(
                "Plain takeaway: Based on {}, {}. Nothing in your main conversation or files was changed by asking this side question.",
                ctx_preview, trimmed_q
            )
        } else {
            format!(
                "Aside analysis (read-only) anchored to {}: Regarding \"{}\", this inspection summarizes the current turn state without altering main transcript or git state.",
                ctx_preview, trimmed_q
            )
        };

        let entry = AsideEntry {
            aside_id: format!("aside_{}", chrono::Utc::now().timestamp_millis()),
            anchor_message_id,
            anchor_snippet: if context_snippet.is_empty() {
                anchor_snippet
            } else {
                Some(context_snippet)
            },
            question: trimmed_q.to_string(),
            answer,
            decision_needed,
            simple_mode,
            read_only: true,
            created_at: chrono::Utc::now().to_rfc3339(),
        };

        {
            let mut ts = s.turn_state.lock().unwrap();
            ts.asides.push(entry.clone());
        }
        // Broadcast only on live socket without recording into main replay_buffer/JSONL
        s.emit_with_options(
            json!({
                "type": "aside_reply",
                "session_id": session_id,
                "aside": entry,
            }),
            false,
            false,
        );
        Ok(entry)
    }

    pub fn list_asides(&self, session_id: &str) -> Result<Vec<AsideEntry>, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let asides = s.turn_state.lock().unwrap().asides.clone();
        Ok(asides)
    }

    pub async fn steer_session(
        &self,
        session_id: &str,
        text: String,
        mode: String,
    ) -> Result<SteerEntry, String> {
        let trimmed = text.trim();
        if trimmed.is_empty() {
            return Err("Steer text cannot be empty".to_string());
        }
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let norm_mode = if mode == "immediate" {
            "immediate".to_string()
        } else {
            "next_stop".to_string()
        };
        let entry = SteerEntry {
            steer_id: format!("steer_{}", chrono::Utc::now().timestamp_millis()),
            text: trimmed.to_string(),
            mode: norm_mode.clone(),
            status: if norm_mode == "immediate" {
                "landed".to_string()
            } else {
                "pending".to_string()
            },
            created_at: chrono::Utc::now().to_rfc3339(),
        };
        let steers_snap = {
            let mut ts = s.turn_state.lock().unwrap();
            if norm_mode == "next_stop" {
                ts.steer_queue.push_back(entry.clone());
            }
            ts.steer_queue.iter().cloned().collect::<Vec<_>>()
        };
        s.emit_with_options(
            json!({
                "type": "steer_updated",
                "session_id": session_id,
                "steer": entry,
                "steers": steers_snap,
            }),
            false,
            true,
        );
        if norm_mode == "immediate" {
            let _ = self.send_prompt_rich(session_id, trimmed.to_string(), Vec::new(), None).await;
        }
        Ok(entry)
    }

    pub fn withdraw_steer(&self, session_id: &str, steer_id: &str) -> Result<SteerEntry, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let (removed, steers_snap) = {
            let mut ts = s.turn_state.lock().unwrap();
            let pos = ts
                .steer_queue
                .iter()
                .position(|x| x.steer_id == steer_id)
                .ok_or_else(|| "Pending steer not found".to_string())?;
            let mut item = ts.steer_queue.remove(pos).unwrap();
            item.status = "withdrawn".to_string();
            (item, ts.steer_queue.iter().cloned().collect::<Vec<_>>())
        };
        s.emit_with_options(
            json!({
                "type": "steer_updated",
                "session_id": session_id,
                "steer": removed,
                "steers": steers_snap,
            }),
            false,
            true,
        );
        Ok(removed)
    }

    pub async fn send_steer_now(
        &self,
        session_id: &str,
        steer_id: &str,
    ) -> Result<SteerEntry, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let (mut item, steers_snap) = {
            let mut ts = s.turn_state.lock().unwrap();
            let pos = ts
                .steer_queue
                .iter()
                .position(|x| x.steer_id == steer_id)
                .ok_or_else(|| "Pending steer not found".to_string())?;
            let item = ts.steer_queue.remove(pos).unwrap();
            (item, ts.steer_queue.iter().cloned().collect::<Vec<_>>())
        };
        item.status = "landed".to_string();
        s.emit_with_options(
            json!({
                "type": "steer_updated",
                "session_id": session_id,
                "steer": item,
                "steers": steers_snap,
            }),
            false,
            true,
        );
        let _ = self
            .send_prompt_rich(session_id, item.text.clone(), Vec::new(), None)
            .await;
        Ok(item)
    }

    pub async fn queue_action(
        &self,
        session_id: &str,
        action: &str,
        payload: Value,
    ) -> Result<Value, String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let mut dispatch_front: Option<QueuedPromptEntry> = None;
        let mut steer_text: Option<String> = None;
        let (queue_snap, paused) = {
            let mut ts = s.turn_state.lock().unwrap();
            match action {
                "add" => {
                    let txt = payload
                        .get("text")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .trim();
                    if txt.is_empty() {
                        return Err("Queued prompt text cannot be empty".to_string());
                    }
                    let qid = payload
                        .get("queue_id")
                        .and_then(|v| v.as_str())
                        .filter(|s| !s.is_empty())
                        .map(str::to_string)
                        .unwrap_or_else(|| {
                            format!("q_{}_{}", chrono::Utc::now().timestamp_millis(), ts.queued_prompts.len())
                        });
                    ts.queued_prompts.push_back(QueuedPromptEntry {
                        queue_id: qid,
                        text: txt.to_string(),
                        images: Vec::new(),
                        client_msg_id: payload
                            .get("client_msg_id")
                            .and_then(|v| v.as_str())
                            .map(str::to_string),
                    });
                }
                "pause" => {
                    ts.queue_paused = true;
                }
                "resume" => {
                    ts.queue_paused = false;
                    let is_idle = ts.status_machine.effective_status() == "idle";
                    if is_idle {
                        dispatch_front = ts.queued_prompts.pop_front();
                    }
                }
                "remove" => {
                    let qid = payload.get("queue_id").and_then(|v| v.as_str()).unwrap_or("");
                    ts.queued_prompts.retain(|q| q.queue_id != qid);
                }
                "reorder" => {
                    let qid = payload.get("queue_id").and_then(|v| v.as_str()).unwrap_or("");
                    let direction = payload.get("direction").and_then(|v| v.as_str()).unwrap_or("up");
                    if let Some(idx) = ts.queued_prompts.iter().position(|q| q.queue_id == qid) {
                        if direction == "up" && idx > 0 {
                            ts.queued_prompts.swap(idx, idx - 1);
                        } else if direction == "down" && idx + 1 < ts.queued_prompts.len() {
                            ts.queued_prompts.swap(idx, idx + 1);
                        }
                    }
                }
                "steer_in" => {
                    let qid = payload.get("queue_id").and_then(|v| v.as_str()).unwrap_or("");
                    if let Some(idx) = ts.queued_prompts.iter().position(|q| q.queue_id == qid) {
                        if let Some(removed) = ts.queued_prompts.remove(idx) {
                            steer_text = Some(removed.text);
                        }
                    }
                }
                other => return Err(format!("Unsupported queue action '{}'", other)),
            }
            (
                ts.queued_prompts.iter().cloned().collect::<Vec<_>>(),
                ts.queue_paused,
            )
        };

        let snapshot = json!({
            "type": "queue_updated",
            "session_id": session_id,
            "paused": paused,
            "queue": queue_snap,
        });
        s.emit_with_options(snapshot.clone(), false, true);

        if let Some(front) = dispatch_front {
            let _ = self
                .send_prompt_rich(session_id, front.text, front.images, front.client_msg_id)
                .await;
        }
        if let Some(st) = steer_text {
            let _ = self
                .steer_session(session_id, st, "next_stop".to_string())
                .await;
        }
        Ok(snapshot)
    }

    /// Cross-Engine Turn Fork (EC-89): forks from `turn_index` (0-based user turn) into a
    /// new session on any chosen engine with structured <= 8 KB transcript carry (+ 2-hop carry metadata for Codex).
    pub async fn fork_session_at_turn(
        &self,
        source_session_id: &str,
        turn_index: usize,
        target_provider: Option<ProviderId>,
        target_model: Option<String>,
        target_mode: Option<String>,
        use_worktree: bool,
    ) -> Result<(SessionSummary, usize), String> {
        let src = self
            .find_session(source_session_id)
            .ok_or_else(|| "Source session not found".to_string())?;
        let dest_provider = target_provider.unwrap_or(src.provider);

        let mut lines = Vec::new();
        let mut current_turn: isize = -1;
        {
            let buf = src.replay_buffer.lock().unwrap();
            for ev in buf.iter() {
                let kind = ev.get("type").and_then(|v| v.as_str()).unwrap_or("");
                if kind == "user_message" {
                    current_turn += 1;
                }
                if current_turn >= 0 && (current_turn as usize) > turn_index {
                    break;
                }
                match kind {
                    "user_message" => {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            lines.push(format!("[User T{}] {}", current_turn.max(0), txt.trim()));
                        }
                    }
                    "text_delta" => {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            if !txt.trim().is_empty() {
                                lines.push(format!("[Assistant] {}", txt.trim()));
                            }
                        }
                    }
                    "tool_call" => {
                        let name = ev.get("name").and_then(|v| v.as_str()).unwrap_or("tool");
                        lines.push(format!("[Tool: {}]", name));
                    }
                    _ => {}
                }
            }
        }

        const MAX_CARRY_BYTES: usize = 8192;
        let raw_carry = format!(
            "# Forked Context (from {} turn {}, engine: {})\n{}",
            src.id,
            turn_index,
            src.provider.as_str(),
            lines.join("\n")
        );
        let mut carry_bytes = raw_carry.len().min(MAX_CARRY_BYTES);
        while carry_bytes > 0 && !raw_carry.is_char_boundary(carry_bytes) {
            carry_bytes -= 1;
        }
        let bounded_carry = raw_carry[..carry_bytes].to_string();

        let opts = CreateSessionOptions {
            provider: Some(dest_provider),
            model: target_model,
            mode: target_mode,
            use_worktree,
            ..Default::default()
        };

        let proj = {
            let cfg_snap = self.config.read().unwrap().clone();
            discover_projects_with_config(&cfg_snap)
                .into_iter()
                .find(|p| p.id == src.project_id)
                .unwrap_or_else(|| ProjectInfo {
                    id: src.project_id.clone(),
                    name: src.project_name.clone(),
                    path: src.cwd.clone(),
                    source: src.source.lock().unwrap().clone(),
                    default_model: opts.model.clone(),
                    default_mode: opts.mode.clone(),
                    default_provider: Some(dest_provider),
                    is_managed: true,
                    is_git: false,
                    pinned: false,
                })
        };

        let (forked_summary, _, _) = self.create_session_with_options(proj, opts).await?;

        let codex_two_hop = dest_provider == ProviderId::Codex && src.provider != ProviderId::Codex;
        if let Some(forked) = self.find_session(&forked_summary.id) {
            *forked.title.lock().unwrap() = format!("Fork · {}", forked_summary.title);
            forked.emit(json!({
                "type": "fork_context",
                "source_session_id": src.id,
                "source_provider": src.provider.as_str(),
                "target_provider": dest_provider.as_str(),
                "turn_index": turn_index,
                "carry_bytes": bounded_carry.len(),
                "codex_two_hop": codex_two_hop,
                "carry_preview": bounded_carry,
            }));
        }
        Ok((self.find_session(&forked_summary.id).map(|s| s.to_summary()).unwrap_or(forked_summary), bounded_carry.len()))
    }

    pub fn session_project_and_cwd(&self, session_id: &str) -> Option<(String, String)> {
        let s = self.find_session(session_id)?;
        Some((s.project_id.clone(), s.cwd.clone()))
    }

    pub fn truncate_replay_to_turn_if_active(&self, session_id: &str, turn_index: usize) -> bool {
        let Some(s) = self.find_session(session_id) else {
            return false;
        };
        let events_kept = {
            let mut buf = s.replay_buffer.lock().unwrap();
            let mut kept = VecDeque::new();
            let mut current_turn: isize = -1;
            for ev in buf.iter() {
                if ev.get("type").and_then(|v| v.as_str()) == Some("user_message") {
                    current_turn += 1;
                }
                if current_turn <= turn_index as isize {
                    kept.push_back(ev.clone());
                } else {
                    break;
                }
            }
            *buf = kept.clone();
            kept.into_iter().collect::<Vec<_>>()
        };
        s.emit_with_options(
            json!({
                "type": "history_replace",
                "events": events_kept,
                "rewound_to_turn": turn_index,
            }),
            false,
            true,
        );
        true
    }
}

fn warm_pool_alerts(stats: &StatsEngine) -> Vec<NearLimitAlert> {
    crate::stats::evaluate_near_limit_alerts(&stats.quota_snapshot().buckets)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn test_ec78_worktree_ownership_handover_on_parent_close() {
        let cfg = Arc::new(RwLock::new(BridgeConfig {
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        }));
        let mgr = SessionManager::new_with_persistence(cfg, false);

        let wt_tmp = std::env::temp_dir().join(format!("gr_handover_wt_{}", std::process::id()));
        let _ = fs::remove_dir_all(&wt_tmp);
        fs::create_dir_all(&wt_tmp).unwrap();
        let wt_str = wt_tmp.to_string_lossy().to_string();

        let make_mock_sess = |id: &str, created_at: &str, owner: &str| {
            let (btx, _) = broadcast::channel(16);
            let (ctx, _) = mpsc::channel(4);
            Arc::new(SessionInner {
                id: id.to_string(),
                provider: ProviderId::Antigravity,
                acp_session_id: Mutex::new(None),
                project_id: "proj1".to_string(),
                project_name: "Proj 1".to_string(),
                cwd: wt_str.clone(),
                title: Mutex::new(id.to_string()),
                model: Mutex::new("m".to_string()),
                mode: Mutex::new("default".to_string()),
                reasoning_effort: Mutex::new(None),
                status: Mutex::new("idle".to_string()),
                source: Mutex::new("mobile".to_string()),
                app_data_dir: Mutex::new("antigravity-cli".to_string()),
                created_at: created_at.to_string(),
                updated_at: Mutex::new(created_at.to_string()),
                last_activity: Mutex::new(Instant::now()),
                context_used: Mutex::new(None),
                context_size: Mutex::new(None),
                worktree_path: Mutex::new(Some(wt_str.clone())),
                worktree_branch: Mutex::new(Some("gr/agy/abc12345".to_string())),
                worktree_repo_root: Mutex::new(Some(wt_str.clone())),
                worktree_owner_session_id: Mutex::new(Some(owner.to_string())),
                worktree_created_at: Mutex::new(Some(created_at.to_string())),
                is_test: true,
                persist_to_disk: false,
                next_event_id: AtomicU64::new(1),
                replay_capacity: 16,
                replay_buffer: Mutex::new(VecDeque::new()),
                pending_approval: Mutex::new(None),
                broadcast_tx: btx,
                pc_events_tx: mgr.pc_events_tx.clone(),
                shared_commands: Arc::clone(&mgr.shared_commands),
                live_loop_running: AtomicBool::new(false),
                cmd_tx: Mutex::new(ctx),
                coalescer: Mutex::new(DeltaCoalescer::default()),
                reopened: AtomicBool::new(false),
                model_changed: AtomicBool::new(false),
                turn_state: Mutex::new(SessionTurnState::default()),
                parent_session_id: None,
                nesting_depth: 0,
                unattended: AtomicBool::new(false),
                unattended_latch_tripped: AtomicBool::new(false),
                approval_timeout_override_secs: None,
                recent_user_messages: Mutex::new(VecDeque::new()),
                canonical_id: id.to_string(),
                access_mode: Mutex::new("ready".to_string()),
                resume_capable: AtomicBool::new(true),
                resume_error: Mutex::new(None),
                full_history: Mutex::new(Vec::new()),
                sync_revision: AtomicU64::new(0),
                source_path: Mutex::new(None),
            })
        };

        let parent = make_mock_sess("sess_parent", "2026-01-01T00:00:00Z", "sess_parent");
        let child_older = make_mock_sess("sess_child_1", "2026-01-01T00:01:00Z", "sess_parent");
        let child_newer = make_mock_sess("sess_child_2", "2026-01-01T00:02:00Z", "sess_parent");

        {
            let mut g = mgr.sessions.lock().unwrap();
            g.insert("sess_parent".to_string(), parent);
            g.insert("sess_child_1".to_string(), child_older);
            g.insert("sess_child_2".to_string(), child_newer);
        }

        // Closing parent must hand over ownership to oldest surviving child (`sess_child_1`) and preserve directory
        assert!(mgr.close_session("sess_parent").await);
        assert!(wt_tmp.is_dir(), "worktree dir must NOT be deleted while children live");
        let m1 = mgr.session_worktree_meta("sess_child_1").unwrap();
        let m2 = mgr.session_worktree_meta("sess_child_2").unwrap();
        assert_eq!(m1.owner_session_id.as_deref(), Some("sess_child_1"));
        assert_eq!(m2.owner_session_id.as_deref(), Some("sess_child_1"));
        assert_eq!(m1.active_sessions_count, 2);

        // Removing worktree from child_1 while child_2 lives hands over ownership to child_2
        let rm_partial = mgr.remove_session_worktree("sess_child_1").await.unwrap();
        assert!(!rm_partial.removed);
        assert_eq!(rm_partial.handed_over_to.as_deref(), Some("sess_child_2"));
        assert!(wt_tmp.is_dir());

        let _ = fs::remove_dir_all(&wt_tmp);
    }

    #[tokio::test]
    async fn test_ec88_read_only_side_chats_preserve_main_history() {
        let cfg = Arc::new(RwLock::new(BridgeConfig {
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        }));
        let mgr = SessionManager::new_with_persistence(cfg, false);
        let sid = mgr.create_test_session(2);
        let s = mgr.find_session(&sid).unwrap();
        let before_replay_len = s.replay_buffer.lock().unwrap().len();

        let entry = mgr
            .run_aside_query(
                &sid,
                None,
                Some("Should we refactor auth or keep existing tokens?".to_string()),
                "Explain trade-offs simply".to_string(),
                true,
                false,
            )
            .unwrap();
        assert!(entry.read_only);
        assert!(entry.simple_mode);
        assert!(entry.decision_needed.is_some());
        assert_eq!(s.replay_buffer.lock().unwrap().len(), before_replay_len);
        assert_eq!(mgr.list_asides(&sid).unwrap().len(), 1);
    }

    #[tokio::test]
    async fn test_ec89_steer_queue_early_unsend_and_cross_engine_fork() {
        let cfg = Arc::new(RwLock::new(BridgeConfig {
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        }));
        let mgr = SessionManager::new_with_persistence(cfg, false);
        let sid = mgr.create_test_session(4);
        let s = mgr.find_session(&sid).unwrap();

        // Steer next_stop + withdraw + queue actions
        let steer = mgr
            .steer_session(&sid, "Prefer tests over mocks".to_string(), "next_stop".to_string())
            .await
            .unwrap();
        assert_eq!(steer.status, "pending");
        let withdrawn = mgr.withdraw_steer(&sid, &steer.steer_id).unwrap();
        assert_eq!(withdrawn.status, "withdrawn");

        mgr.queue_action(&sid, "add", json!({ "queue_id": "q1", "text": "Step A" }))
            .await
            .unwrap();
        mgr.queue_action(&sid, "add", json!({ "queue_id": "q2", "text": "Step B" }))
            .await
            .unwrap();
        let reordered = mgr
            .queue_action(&sid, "reorder", json!({ "queue_id": "q2", "direction": "up" }))
            .await
            .unwrap();
        assert_eq!(reordered["queue"][0]["queue_id"], "q2");

        // Early-stop unsend: emit user_message without any output, then cancel
        s.emit(json!({ "type": "user_message", "text": "Early stop me", "client_msg_id": "cid-early-1" }));
        let mut rx = s.broadcast_tx.subscribe();
        let _ = mgr.cancel_session(&sid).await;
        let mut saw_unsent = false;
        let mut saw_paused = false;
        while let Ok(ev) = rx.try_recv() {
            if ev["type"] == "prompt_unsent" && ev["text"] == "Early stop me" {
                saw_unsent = true;
            }
            if ev["type"] == "queue_updated" && ev["paused"] == true {
                saw_paused = true;
            }
        }
        assert!(saw_unsent, "Early cancel before output must emit prompt_unsent");
        assert!(saw_paused, "Cancel must auto-pause pending queue");

        // Cross-engine Turn Fork with <= 8 KB transcript carry + Codex 2-hop flag
        let huge_prompt = "X".repeat(12_000);
        s.emit(json!({ "type": "user_message", "text": huge_prompt }));
        let (forked, carry_bytes) = mgr
            .fork_session_at_turn(&sid, 1, Some(ProviderId::Codex), None, None, false)
            .await
            .unwrap();
        assert_eq!(forked.provider, ProviderId::Codex);
        assert!(carry_bytes <= 8192, "Fork transcript carry must stay <= 8 KB");
        let forked_inner = mgr.find_session(&forked.id).unwrap();
        let buf = forked_inner.replay_buffer.lock().unwrap();
        assert!(buf.iter().any(|e| e["type"] == "fork_context" && e["codex_two_hop"] == true));
    }
}
