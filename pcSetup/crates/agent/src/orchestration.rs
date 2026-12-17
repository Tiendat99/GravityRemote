use std::collections::{HashMap, VecDeque};
use std::fs;
use std::path::Path;
use std::sync::Mutex;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::sync::broadcast;

use gravity_remote_core::config::resolve_project_with_config;
use gravity_remote_core::providers::ProviderId;

use crate::session_manager::{CreateSessionOptions, SessionManager, SessionSummary};

pub const MAX_NESTING_DEPTH: u8 = 1;
pub const PEER_HOP_HINT_AT: u32 = 6;
pub const PEER_HOP_CONFIRM_AT: u32 = 10;
pub const PEER_MAX_SAME_TARGET_PER_TURN: u32 = 5;
pub const ASK_GATE_MIN_CHARS: usize = 12;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "decision", rename_all = "snake_case")]
pub enum PeerHopDecision {
    Allow,
    AllowWithHint { hint: String, hops: u32 },
    RequireUserConfirmation { reason: String, hops: u32, target_count: u32 },
}

#[derive(Debug, Default)]
struct PeerSessionState {
    hops_since_user: u32,
    per_turn_target_counts: HashMap<String, u32>,
}

/// Prevents runaway AI-to-AI ping-pong loops (`EC-96`):
/// - Soft hint starting at `hop 6`
/// - Blocks and requires user confirmation card at `hop 10` or `> 5` sends/turn to the same target
#[derive(Debug, Default)]
pub struct PeerLoopGuard {
    states: HashMap<String, PeerSessionState>,
}

impl PeerLoopGuard {
    pub fn record_user_turn(&mut self, session_id: &str) {
        self.states.remove(session_id);
    }

    pub fn check_and_advance(
        &mut self,
        from_session_id: &str,
        to_session_id: &str,
        confirmed_by_user: bool,
    ) -> PeerHopDecision {
        let entry = self.states.entry(from_session_id.to_string()).or_default();
        let next_hops = entry.hops_since_user + 1;
        let next_target_count = entry
            .per_turn_target_counts
            .get(to_session_id)
            .copied()
            .unwrap_or(0)
            + 1;

        if !confirmed_by_user
            && (next_hops >= PEER_HOP_CONFIRM_AT
                || next_target_count > PEER_MAX_SAME_TARGET_PER_TURN)
        {
            return PeerHopDecision::RequireUserConfirmation {
                reason: format!(
                    "PeerLoopGuard paused: {} hops since user input ({} to target '{}')",
                    next_hops, next_target_count, to_session_id
                ),
                hops: next_hops,
                target_count: next_target_count,
            };
        }

        entry.hops_since_user = next_hops;
        entry
            .per_turn_target_counts
            .insert(to_session_id.to_string(), next_target_count);

        if next_hops >= PEER_HOP_HINT_AT && !confirmed_by_user {
            PeerHopDecision::AllowWithHint {
                hint: format!(
                    "PeerLoopGuard notice: {} hops since last human message (confirmation required at {})",
                    next_hops, PEER_HOP_CONFIRM_AT
                ),
                hops: next_hops,
            }
        } else {
            PeerHopDecision::Allow
        }
    }

    pub fn hops_for(&self, session_id: &str) -> u32 {
        self.states
            .get(session_id)
            .map(|s| s.hops_since_user)
            .unwrap_or(0)
    }
}

fn normalize_ws(input: &str) -> String {
    input
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .to_ascii_lowercase()
}

/// Anti-Hallucination `ask-gate` (`EC-96`):
/// Verifies `user_request` (>= 12 chars, mentions an engine keyword + an action verb) appears
/// verbatim (whitespace-normalized) in recent user messages OR workspace rule files.
pub fn verify_cross_engine_ask_gate(
    user_request: &str,
    recent_user_messages: &[String],
    project_dir: Option<&Path>,
) -> Result<(), String> {
    let trimmed = user_request.trim();
    if trimmed.chars().count() < ASK_GATE_MIN_CHARS {
        return Err(format!(
            "ask-gate rejected: 'user_request' must be at least {} characters",
            ASK_GATE_MIN_CHARS
        ));
    }

    let lower = trimmed.to_ascii_lowercase();
    let engine_keywords = [
        "claude", "codex", "antigravity", "agy", "gemini", "opus", "sonnet", "gpt",
        "cross-engine", "cross engine", "other engine", "engine khác", "cli khác",
    ];
    let action_verbs = [
        "ask", "run", "review", "check", "verify", "delegate", "use", "have", "audit",
        "test", "inspect", "hỏi", "chạy", "kiểm tra", "dùng", "nhờ", "giao", "đánh giá",
    ];
    if !engine_keywords.iter().any(|k| lower.contains(k)) {
        return Err("ask-gate rejected: 'user_request' must name an explicit target AI engine".to_string());
    }
    if !action_verbs.iter().any(|v| lower.contains(v)) {
        return Err("ask-gate rejected: 'user_request' must contain an explicit action verb".to_string());
    }

    let needle = normalize_ws(trimmed);
    if recent_user_messages
        .iter()
        .any(|m| normalize_ws(m).contains(&needle))
    {
        return Ok(());
    }

    if let Some(dir) = project_dir {
        for rel in [".gravity/rules.md", "AGENTS.md", "CLAUDE.md", ".cursorrules"] {
            let p = dir.join(rel);
            if let Ok(raw) = fs::read_to_string(&p) {
                if normalize_ws(&raw).contains(&needle) {
                    return Ok(());
                }
            }
        }
    }

    Err(
        "ask-gate rejected: verbatim 'user_request' does not exist in recent human messages or workspace rules"
            .to_string(),
    )
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PeerMessageEvent {
    pub id: String,
    pub from_session_id: String,
    pub to_session_id: String,
    pub message: String,
    pub hops: u32,
    pub timestamp: String,
}

pub struct OrchestrationBus {
    loop_guard: Mutex<PeerLoopGuard>,
    recent_events: Mutex<VecDeque<PeerMessageEvent>>,
    children_by_parent: Mutex<HashMap<String, Vec<String>>>,
    pc_events_tx: broadcast::Sender<Value>,
}

impl OrchestrationBus {
    pub fn new(pc_events_tx: broadcast::Sender<Value>) -> Self {
        Self {
            loop_guard: Mutex::new(PeerLoopGuard::default()),
            recent_events: Mutex::new(VecDeque::with_capacity(64)),
            children_by_parent: Mutex::new(HashMap::new()),
            pc_events_tx,
        }
    }

    pub fn notify_user_turn(&self, session_id: &str) {
        self.loop_guard.lock().unwrap().record_user_turn(session_id);
    }

    pub fn projects_are_connected(
        &self,
        sessions: &SessionManager,
        proj_a: &str,
        proj_b: &str,
    ) -> bool {
        if proj_a == proj_b {
            return true;
        }
        let cfg = sessions.config_snapshot();
        cfg.managed_projects.iter().any(|m| {
            (m.id == proj_a && m.linked_project_ids.iter().any(|id| id == proj_b))
                || (m.id == proj_b && m.linked_project_ids.iter().any(|id| id == proj_a))
        })
    }

    pub fn send_message_to_session(
        &self,
        sessions: &SessionManager,
        from_session_id: &str,
        to_session_id: &str,
        message: &str,
        confirmed_by_user: bool,
    ) -> Result<Value, String> {
        let from = sessions
            .session_summary(from_session_id)
            .ok_or_else(|| format!("Source session '{}' not found", from_session_id))?;
        let to = sessions
            .session_summary(to_session_id)
            .ok_or_else(|| format!("Target session '{}' not found", to_session_id))?;
        if !self.projects_are_connected(sessions, &from.project_id, &to.project_id) {
            return Err(format!(
                "Cross-project messaging denied: '{}' and '{}' are not linked",
                from.project_id, to.project_id
            ));
        }

        let decision = self.loop_guard.lock().unwrap().check_and_advance(
            from_session_id,
            to_session_id,
            confirmed_by_user,
        );
        match decision {
            PeerHopDecision::RequireUserConfirmation {
                reason,
                hops,
                target_count,
            } => {
                let _ = self.pc_events_tx.send(json!({
                    "type": "peer_loop_confirmation_required",
                    "from_session_id": from_session_id,
                    "to_session_id": to_session_id,
                    "hops": hops,
                    "target_count": target_count,
                    "reason": reason,
                }));
                Err(reason)
            }
            PeerHopDecision::Allow | PeerHopDecision::AllowWithHint { .. } => {
                sessions.deliver_peer_message(to_session_id, from_session_id, message)?;
                let hops = self.loop_guard.lock().unwrap().hops_for(from_session_id);
                let ev = PeerMessageEvent {
                    id: format!("pmsg_{}", chrono::Utc::now().timestamp_millis()),
                    from_session_id: from_session_id.to_string(),
                    to_session_id: to_session_id.to_string(),
                    message: message.to_string(),
                    hops,
                    timestamp: chrono::Utc::now().to_rfc3339(),
                };
                {
                    let mut q = self.recent_events.lock().unwrap();
                    if q.len() >= 64 {
                        q.pop_front();
                    }
                    q.push_back(ev.clone());
                }
                let _ = self.pc_events_tx.send(json!({
                    "type": "peer_message_routed",
                    "event": ev,
                }));
                let hint = match decision {
                    PeerHopDecision::AllowWithHint { hint, .. } => Some(hint),
                    _ => None,
                };
                Ok(json!({
                    "ok": true,
                    "hops": hops,
                    "hint": hint,
                    "event": ev,
                }))
            }
        }
    }

    pub async fn start_child_session(
        &self,
        sessions: &SessionManager,
        parent_session_id: &str,
        provider: Option<ProviderId>,
        model: Option<String>,
        prompt: &str,
        parallel_count: usize,
    ) -> Result<SessionSummary, String> {
        let parent = sessions
            .session_summary(parent_session_id)
            .ok_or_else(|| format!("Parent session '{}' not found", parent_session_id))?;

        if parent.nesting_depth >= MAX_NESTING_DEPTH {
            return Err(format!(
                "Nested session limit reached: depth {} cannot spawn child sessions (max depth = {})",
                parent.nesting_depth, MAX_NESTING_DEPTH
            ));
        }

        let auto_worktree = parallel_count > 1 && Path::new(&parent.cwd).join(".git").exists();
        let opts = CreateSessionOptions {
            provider: provider.or(Some(parent.provider)),
            model,
            mode: Some(parent.mode.clone()),
            use_worktree: auto_worktree,
            parent_session_id: Some(parent_session_id.to_string()),
            nesting_depth: parent.nesting_depth + 1,
            unattended: parent.unattended,
            ..Default::default()
        };

        let cfg = sessions.config_snapshot();
        let proj = resolve_project_with_config(&cfg, &parent.project_id)
            .or_else(|_| resolve_project_with_config(&cfg, &parent.cwd))
            .unwrap_or(gravity_remote_core::config::ProjectInfo {
                id: parent.project_id.clone(),
                name: parent.project_name.clone(),
                path: parent.cwd.clone(),
                is_git: Path::new(&parent.cwd).join(".git").exists(),
                source: parent.source.clone(),
                is_managed: true,
                pinned: false,
                default_model: Some(parent.model.clone()),
                default_mode: Some(parent.mode.clone()),
                default_provider: Some(parent.provider),
            });

        let (child, _, _) = sessions
            .create_session_with_options(proj, opts)
            .await?;

        self.children_by_parent
            .lock()
            .unwrap()
            .entry(parent_session_id.to_string())
            .or_default()
            .push(child.id.clone());

        if !prompt.trim().is_empty() {
            let _ = sessions.send_prompt(&child.id, prompt.to_string()).await;
        }
        let _ = self.pc_events_tx.send(json!({
            "type": "child_session_started",
            "parent_session_id": parent_session_id,
            "child": child,
        }));
        Ok(child)
    }

    pub async fn run_cross_engine_agent(
        &self,
        sessions: &SessionManager,
        parent_session_id: &str,
        target_provider: ProviderId,
        user_request: &str,
        task_prompt: &str,
    ) -> Result<SessionSummary, String> {
        let parent = sessions
            .session_summary(parent_session_id)
            .ok_or_else(|| format!("Parent session '{}' not found", parent_session_id))?;
        let recent_msgs = sessions.recent_user_messages(parent_session_id);
        verify_cross_engine_ask_gate(
            user_request,
            &recent_msgs,
            Some(Path::new(&parent.cwd)),
        )?;
        self.start_child_session(
            sessions,
            parent_session_id,
            Some(target_provider),
            None,
            task_prompt,
            1,
        )
        .await
    }

    pub fn summary_for_session(&self, session_id: &str) -> Value {
        let children = self
            .children_by_parent
            .lock()
            .unwrap()
            .get(session_id)
            .cloned()
            .unwrap_or_default();
        let hops = self.loop_guard.lock().unwrap().hops_for(session_id);
        let events: Vec<PeerMessageEvent> = self
            .recent_events
            .lock()
            .unwrap()
            .iter()
            .filter(|e| e.from_session_id == session_id || e.to_session_id == session_id)
            .cloned()
            .collect();
        json!({
            "session_id": session_id,
            "hops_since_user": hops,
            "children_ids": children,
            "recent_messages": events,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gravity_remote_core::config::BridgeConfig;
    use std::sync::{Arc, RwLock};

    #[tokio::test]
    async fn test_ec96_peer_loop_guard_ask_gate_and_depth1_nesting_limit() {
        // 1. PeerLoopGuard hops & per-turn target cap
        let mut guard = PeerLoopGuard::default();
        for hop in 1..=5 {
            assert_eq!(
                guard.check_and_advance("sA", &format!("target_{}", hop), false),
                PeerHopDecision::Allow
            );
        }
        assert!(matches!(
            guard.check_and_advance("sA", "target_6", false),
            PeerHopDecision::AllowWithHint { hops: 6, .. }
        ));
        for hop in 7..=9 {
            assert!(matches!(
                guard.check_and_advance("sA", &format!("target_{}", hop), false),
                PeerHopDecision::AllowWithHint { .. }
            ));
        }
        // Hop 10 -> RequireUserConfirmation
        assert!(matches!(
            guard.check_and_advance("sA", "target_10", false),
            PeerHopDecision::RequireUserConfirmation { hops: 10, .. }
        ));

        // Same target > 5 times in a single turn -> RequireUserConfirmation
        guard.record_user_turn("sB");
        for _ in 0..5 {
            assert_eq!(
                guard.check_and_advance("sB", "sC", false),
                PeerHopDecision::Allow
            );
        }
        assert!(matches!(
            guard.check_and_advance("sB", "sC", false),
            PeerHopDecision::RequireUserConfirmation { target_count: 6, .. }
        ));

        // 2. Anti-Hallucination ask-gate rejects unrequested cross-engine call, allows verbatim match
        let tmp = std::env::temp_dir().join(format!("gr_ec96_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();
        let cfg = Arc::new(RwLock::new(BridgeConfig {
            allowed_roots: vec![tmp.to_string_lossy().to_string()],
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        }));
        let sessions = Arc::new(SessionManager::new_with_persistence(cfg, false));
        let (tx, _) = broadcast::channel(32);
        let bus = OrchestrationBus::new(tx);

        // Unrequested hallucination (no user prompt or rule mentions it) -> REJECT
        assert!(verify_cross_engine_ask_gate(
            "ask codex to review auth.rs",
            &["Fix the button color".to_string()],
            Some(&tmp)
        )
        .is_err());

        // User actually asked verbatim -> ALLOW
        assert!(verify_cross_engine_ask_gate(
            "ask codex to review auth.rs",
            &["Please ask codex to review auth.rs for edge cases".to_string()],
            Some(&tmp)
        )
        .is_ok());

        // 3. Depth-1 nesting hard cap
        let canon_tmp = fs::canonicalize(&tmp)
            .map(|p| gravity_remote_core::win::clean_windows_path(&p))
            .unwrap_or_else(|_| tmp.clone());
        let proj = resolve_project_with_config(
            &sessions.config_snapshot(),
            &gravity_remote_core::config::project_id_for_path(&canon_tmp),
        )
        .unwrap();
        let (parent, _, _) = sessions
            .create_session_with_options(
                proj,
                CreateSessionOptions {
                    provider: Some(ProviderId::Antigravity),
                    ..Default::default()
                },
            )
            .await
            .unwrap();
        let child = bus
            .start_child_session(&sessions, &parent.id, Some(ProviderId::Antigravity), None, "", 1)
            .await
            .unwrap();
        assert_eq!(child.nesting_depth, 1);
        assert_eq!(child.parent_session_id.as_deref(), Some(parent.id.as_str()));

        // Child attempting to spawn grandchild (depth > 1) MUST be rejected
        let err = bus
            .start_child_session(&sessions, &child.id, Some(ProviderId::Antigravity), None, "", 1)
            .await
            .unwrap_err();
        assert!(err.contains("max depth = 1"));

        let _ = sessions.close_session(&child.id).await;
        let _ = sessions.close_session(&parent.id).await;
        let _ = fs::remove_dir_all(&tmp);
    }
}
