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

use gravity_remote_core::acp::{self, AcpConversationSummary, AcpIncoming, AcpProcess};
use gravity_remote_core::agy::{self, ModelInfo, UsageResponse};
use gravity_remote_core::config::{
    discover_projects_with_config, normalize_windows_path_str, project_id_for_path, sessions_dir,
    BridgeConfig, ProjectInfo,
};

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
    tx: oneshot::Sender<String>,
}

struct SessionInner {
    id: String,
    acp_session_id: Mutex<Option<String>>,
    project_id: String,
    project_name: String,
    cwd: String,
    title: Mutex<String>,
    model: Mutex<String>,
    mode: Mutex<String>,
    status: Mutex<String>,
    source: Mutex<String>,
    app_data_dir: Mutex<String>,
    updated_at: Mutex<String>,
    last_activity: Mutex<Instant>,
    context_used: Mutex<Option<u64>>,
    context_size: Mutex<Option<u64>>,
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
}

impl SessionInner {
    fn touch_updated(&self) {
        *self.updated_at.lock().unwrap() = chrono::Utc::now().to_rfc3339();
        *self.last_activity.lock().unwrap() = Instant::now();
    }

    fn emit(&self, payload: Value) -> Value {
        self.emit_with_options(payload, true, true)
    }

    fn emit_with_options(
        &self,
        mut payload: Value,
        record_replay: bool,
        forward_pc_events: bool,
    ) -> Value {
        let eid = self.next_event_id.fetch_add(1, Ordering::SeqCst);
        if let Some(obj) = payload.as_object_mut() {
            obj.insert("event_id".to_string(), json!(eid));
        }

        if record_replay {
            {
                let mut buf = self.replay_buffer.lock().unwrap();
                if buf.len() >= self.replay_capacity {
                    buf.pop_front();
                }
                buf.push_back(payload.clone());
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
            ) {
                let _ = self.pc_events_tx.send(json!({
                    "type": "pc_event",
                    "session_id": self.id,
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
        let mut stored = Vec::with_capacity(coalesced_events.len());
        {
            let mut buf = self.replay_buffer.lock().unwrap();
            buf.clear();
            for mut ev in coalesced_events {
                let eid = self.next_event_id.fetch_add(1, Ordering::SeqCst);
                if let Some(obj) = ev.as_object_mut() {
                    obj.insert("event_id".to_string(), json!(eid));
                }
                if buf.len() >= self.replay_capacity {
                    buf.pop_front();
                }
                buf.push_back(ev.clone());
                stored.push(ev);
            }
        }

        if self.persist_to_disk {
            self.rewrite_jsonl_on_disk(&stored);
            self.persist_meta();
        }

        let last_eid = self.next_event_id.load(Ordering::SeqCst).saturating_sub(1);
        let _ = self.broadcast_tx.send(json!({
            "type": "history_replace",
            "event_id": last_eid,
            "events": stored,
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
        *self.status.lock().unwrap() = new_status.to_string();
        self.touch_updated();
        let model = self.model.lock().unwrap().clone();
        let mode = self.mode.lock().unwrap().clone();
        let used = *self.context_used.lock().unwrap();
        let size = *self.context_size.lock().unwrap();
        self.emit_with_options(
            json!({
                "type": "session_state",
                "status": new_status,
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
        SessionSummary {
            id: self.id.clone(),
            project_id: self.project_id.clone(),
            project_name: self.project_name.clone(),
            model: self.model.lock().unwrap().clone(),
            mode: self.mode.lock().unwrap().clone(),
            status: self.status.lock().unwrap().clone(),
            pending_approval: pending,
            title: self.title.lock().unwrap().clone(),
            updated_at: self.updated_at.lock().unwrap().clone(),
            acp_session_id: self.acp_session_id.lock().unwrap().clone(),
            cwd: self.cwd.clone(),
            source: self.source.lock().unwrap().clone(),
            app_data_dir: self.app_data_dir.lock().unwrap().clone(),
            context_used: *self.context_used.lock().unwrap(),
            context_size: *self.context_size.lock().unwrap(),
        }
    }

    fn persist_meta(&self) {
        if !self.persist_to_disk {
            return;
        }
        let dir = sessions_dir();
        if fs::create_dir_all(&dir).is_err() {
            return;
        }
        let meta = PersistedSessionMeta {
            id: self.id.clone(),
            acp_session_id: self.acp_session_id.lock().unwrap().clone(),
            project_id: self.project_id.clone(),
            project_name: self.project_name.clone(),
            cwd: self.cwd.clone(),
            title: self.title.lock().unwrap().clone(),
            model: self.model.lock().unwrap().clone(),
            mode: self.mode.lock().unwrap().clone(),
            source: self.source.lock().unwrap().clone(),
            app_data_dir: self.app_data_dir.lock().unwrap().clone(),
            updated_at: self.updated_at.lock().unwrap().clone(),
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
}

struct SyncClock {
    projects_v: AtomicU64,
    conversations_v: AtomicU64,
    sessions_v: AtomicU64,
    config_v: AtomicU64,
}

impl SyncClock {
    fn new() -> Self {
        Self {
            projects_v: AtomicU64::new(1),
            conversations_v: AtomicU64::new(1),
            sessions_v: AtomicU64::new(1),
            config_v: AtomicU64::new(1),
        }
    }

    fn snapshot(&self) -> SyncClockSnapshot {
        SyncClockSnapshot {
            projects_v: self.projects_v.load(Ordering::Relaxed),
            conversations_v: self.conversations_v.load(Ordering::Relaxed),
            sessions_v: self.sessions_v.load(Ordering::Relaxed),
            config_v: self.config_v.load(Ordering::Relaxed),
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
    sync_clock: SyncClock,
}

impl SessionManager {
    pub fn new(config: Arc<RwLock<BridgeConfig>>) -> Self {
        Self::new_with_persistence(config, true)
    }

    pub fn new_with_persistence(config: Arc<RwLock<BridgeConfig>>, persist_sessions: bool) -> Self {
        let (pc_events_tx, _) = broadcast::channel(512);
        let manual_gaming = config.read().unwrap().gaming_mode_manual;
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
            sync_clock: SyncClock::new(),
        };
        if persist_sessions {
            mgr.load_persisted_sessions();
        }
        mgr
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

    pub fn is_gaming_mode(&self) -> bool {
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
        self.gaming_mode_override.store(enabled, Ordering::SeqCst);
        gravity_remote_core::win::set_current_process_priority(enabled);
        let active_sessions = self.live_session_count();
        self.broadcast_pc_event(json!({
            "type": "pc_status_updated",
            "gaming_mode": self.is_gaming_mode(),
            "gaming_mode_manual": enabled,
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
                    gravity_remote_core::win::set_current_process_priority(now_gaming);
                    mgr.broadcast_pc_event(json!({
                        "type": "pc_status_updated",
                        "gaming_mode": now_gaming,
                        "gaming_mode_manual": mgr.gaming_mode_manual(),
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
        let cfg_mins = self.config.read().unwrap().idle_session_timeout_minutes.max(1);
        let ttl = if gaming {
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
            let (broadcast_tx, _) = broadcast::channel(256);
            let (cmd_tx, _) = mpsc::channel(1);
            let inner = Arc::new(SessionInner {
                id: meta.id.clone(),
                acp_session_id: Mutex::new(meta.acp_session_id),
                project_id: meta.project_id,
                project_name: meta.project_name,
                cwd: meta.cwd,
                title: Mutex::new(meta.title),
                model: Mutex::new(meta.model),
                mode: Mutex::new(meta.mode),
                status: Mutex::new("dormant".to_string()),
                source: Mutex::new(meta.source),
                app_data_dir: Mutex::new(if meta.app_data_dir.is_empty() {
                    "antigravity-cli".to_string()
                } else {
                    meta.app_data_dir
                }),
                updated_at: Mutex::new(meta.updated_at),
                last_activity: Mutex::new(Instant::now()),
                context_used: Mutex::new(None),
                context_size: Mutex::new(None),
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

    fn find_session(&self, id_or_acp: &str) -> Option<Arc<SessionInner>> {
        let guard = self.sessions.lock().unwrap();
        if let Some(s) = guard.get(id_or_acp) {
            return Some(Arc::clone(s));
        }
        guard
            .values()
            .find(|s| {
                s.acp_session_id
                    .lock()
                    .unwrap()
                    .as_deref()
                    == Some(id_or_acp)
            })
            .cloned()
    }

    pub fn create_session(
        &self,
        project: ProjectInfo,
        model: Option<String>,
        mode: Option<String>,
    ) -> Result<SessionSummary, String> {
        let cfg_snap = self.config.read().unwrap().clone();
        let session_num = self.next_session_num.fetch_add(1, Ordering::SeqCst);
        let session_id = format!("sess_{}_{}", chrono::Utc::now().timestamp_millis(), session_num);
        let model_name = model
            .filter(|s| !s.trim().is_empty())
            .or_else(|| project.default_model.clone().filter(|s| !s.trim().is_empty()))
            .unwrap_or_else(|| cfg_snap.default_model.clone());
        let mode_name = mode
            .filter(|s| !s.trim().is_empty())
            .or_else(|| project.default_mode.clone().filter(|s| !s.trim().is_empty()))
            .unwrap_or_else(|| cfg_snap.default_mode.clone());
        let (broadcast_tx, _) = broadcast::channel(256);
        let (cmd_tx, cmd_rx) = mpsc::channel(32);
        let now = chrono::Utc::now().to_rfc3339();
        let app_dir = if project.source == "desktop" {
            "antigravity".to_string()
        } else {
            "antigravity-cli".to_string()
        };

        let inner = Arc::new(SessionInner {
            id: session_id.clone(),
            acp_session_id: Mutex::new(None),
            project_id: project.id.clone(),
            project_name: project.name.clone(),
            cwd: project.path.clone(),
            title: Mutex::new("Cuộc trò chuyện mới".to_string()),
            model: Mutex::new(model_name.clone()),
            mode: Mutex::new(mode_name.clone()),
            status: Mutex::new("initializing".to_string()),
            source: Mutex::new("mobile".to_string()),
            app_data_dir: Mutex::new(app_dir.clone()),
            updated_at: Mutex::new(now),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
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
        });
        inner.persist_meta();
        self.enforce_live_session_cap(&session_id);

        let agy_exe = cfg_snap.agy_executable.clone();
        let cwd = PathBuf::from(&project.path);
        let approval_timeout = cfg_snap.approval_timeout_seconds;
        let inner_clone = Arc::clone(&inner);

        tokio::spawn(async move {
            run_acp_session_loop(
                inner_clone,
                agy_exe,
                app_dir,
                cwd,
                approval_timeout,
                None,
                cmd_rx,
            )
            .await;
        });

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
            "sync_version": sv,
        }));

        Ok(inner.to_summary())
    }

    async fn fetch_acp_conversations_cached(&self, force_refresh: bool) -> Option<Vec<AcpConversationSummary>> {
        let gaming = self.is_gaming_mode();
        let disk_fp = acp::local_conversations_fingerprint();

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

        // Singleflight dedupe: only one ACP discovery process runs at a time even under burst requests
        let _inflight = self.conversations_inflight.lock().await;
        let fresh_fp = acp::local_conversations_fingerprint();
        if !force_refresh {
            let guard = self.conversations_cache.lock().unwrap();
            let last_fp = *self.conversations_disk_fp.lock().unwrap();
            if let Some((at, ref list)) = *guard {
                if (fresh_fp != 0 && fresh_fp == last_fp) || at.elapsed() < Duration::from_secs(120) {
                    return Some(list.clone());
                }
            }
        }

        let exe = self.config.read().unwrap().agy_executable.clone();
        if let Ok(Ok(list)) = tokio::task::spawn(async move {
            acp::list_all_acp_conversations(&exe).await
        })
        .await
        {
            *self.conversations_cache.lock().unwrap() = Some((Instant::now(), list.clone()));
            *self.conversations_disk_fp.lock().unwrap() = fresh_fp;
            Some(list)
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
            if c.app_data_dir != "antigravity" || c.cwd.trim().is_empty() {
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

                out.push(ConversationSummary {
                    id: c.session_id.clone(),
                    acp_session_id: Some(c.session_id),
                    title: c.title,
                    project_id: proj_id,
                    project_name: proj_name,
                    cwd: norm_cwd,
                    model: cfg_snap.default_model.clone(),
                    mode: cfg_snap.default_mode.clone(),
                    status: "pc_saved".to_string(),
                    source,
                    app_data_dir: c.app_data_dir,
                    updated_at: c.updated_at,
                    in_allowed_roots: in_allowed,
                    active_session_id: None,
                    pending_approval: None,
                });
            }
        }

        out.sort_by(|a, b| b.updated_at.cmp(&a.updated_at));
        out
    }

    pub async fn open_conversation(&self, conv_id: &str) -> Result<SessionSummary, String> {
        if let Some(existing) = self.find_session(conv_id) {
            self.ensure_live_acp(&existing);
            return Ok(existing.to_summary());
        }

        let convs = self.list_conversations(false).await;
        let conv = convs
            .into_iter()
            .find(|c| c.id == conv_id || c.acp_session_id.as_deref() == Some(conv_id))
            .ok_or_else(|| format!("Conversation '{}' not found", conv_id))?;

        if !conv.in_allowed_roots {
            return Err(format!(
                "Workspace '{}' chưa được thêm vào danh sách Project quản lý. Hãy thêm project này trong mục Quản lý Project để mở.",
                if conv.cwd.is_empty() { "(Ngoài Project)" } else { &conv.cwd }
            ));
        }

        let cwd_path = PathBuf::from(&conv.cwd);
        if !cwd_path.is_dir() {
            return Err(format!("Workspace directory does not exist: {}", conv.cwd));
        }

        let cfg_snap = self.config.read().unwrap().clone();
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
        let inner = Arc::new(SessionInner {
            id: conv.id.clone(),
            acp_session_id: Mutex::new(conv.acp_session_id.clone()),
            project_id: conv.project_id.clone(),
            project_name: conv.project_name.clone(),
            cwd: conv.cwd.clone(),
            title: Mutex::new(conv.title.clone()),
            model: Mutex::new(conv.model.clone()),
            mode: Mutex::new(conv.mode.clone()),
            status: Mutex::new("initializing".to_string()),
            source: Mutex::new(conv.source.clone()),
            app_data_dir: Mutex::new(app_dir.clone()),
            updated_at: Mutex::new(conv.updated_at.clone()),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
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
        });
        inner.persist_meta();

        self.enforce_live_session_cap(&conv.id);

        let agy_exe = cfg_snap.agy_executable.clone();
        let approval_timeout = cfg_snap.approval_timeout_seconds;
        let resume_id = conv.acp_session_id.clone().or_else(|| Some(conv.id.clone()));
        let inner_clone = Arc::clone(&inner);

        tokio::spawn(async move {
            run_acp_session_loop(
                inner_clone,
                agy_exe,
                app_dir,
                cwd_path,
                approval_timeout,
                resume_id,
                cmd_rx,
            )
            .await;
        });

        self.sessions
            .lock()
            .unwrap()
            .insert(conv.id.clone(), Arc::clone(&inner));

        Ok(inner.to_summary())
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
            let agy_exe = cfg_snap.agy_executable.clone();
            let app_dir = inner.app_data_dir.lock().unwrap().clone();
            let cwd = PathBuf::from(&inner.cwd);
            let approval_timeout = cfg_snap.approval_timeout_seconds;
            let resume_id = inner.acp_session_id.lock().unwrap().clone();
            let inner_clone = Arc::clone(inner);
            tokio::spawn(async move {
                run_acp_session_loop(
                    inner_clone,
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
    }

    /// Creates an isolated deterministic mock session for self-tests (approval timeout, WS replay).
    pub fn create_test_session(&self, approval_timeout_secs: u64) -> String {
        let session_num = self.next_session_num.fetch_add(1, Ordering::SeqCst);
        let session_id = format!("test_sess_{}", session_num);
        let (broadcast_tx, _) = broadcast::channel(256);
        let (cmd_tx, mut cmd_rx) = mpsc::channel::<SessionCommand>(32);

        let inner = Arc::new(SessionInner {
            id: session_id.clone(),
            acp_session_id: Mutex::new(None),
            project_id: "test".to_string(),
            project_name: "Test".to_string(),
            cwd: std::env::temp_dir().to_string_lossy().to_string(),
            title: Mutex::new("Test Session".to_string()),
            model: Mutex::new("test-model".to_string()),
            mode: Mutex::new("default".to_string()),
            status: Mutex::new("idle".to_string()),
            source: Mutex::new("mobile".to_string()),
            app_data_dir: Mutex::new("antigravity-cli".to_string()),
            updated_at: Mutex::new(chrono::Utc::now().to_rfc3339()),
            last_activity: Mutex::new(Instant::now()),
            context_used: Mutex::new(None),
            context_size: Mutex::new(None),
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
                            let snap = inner_clone.emit(json!({
                                "type": "approval_required",
                                "request_id": req_id,
                                "title": "Test Shell Command",
                                "detail": "echo test",
                                "options": ["allow_once", "allow_always", "deny"],
                                "timeout_seconds": approval_timeout_secs,
                            }));
                            *inner_clone.pending_approval.lock().unwrap() = Some(PendingApproval {
                                request_id: req_id.clone(),
                                event_snapshot: snap,
                                tx,
                            });
                            let decision = match tokio::time::timeout(
                                Duration::from_secs(approval_timeout_secs),
                                rx,
                            )
                            .await
                            {
                                Ok(Ok(d)) => d,
                                _ => "deny".to_string(),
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

    pub async fn close_session(&self, session_id: &str) -> bool {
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
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        self.ensure_live_acp(&s);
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

    pub async fn cancel_session(&self, session_id: &str) -> Result<(), String> {
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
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
        let s = self
            .find_session(session_id)
            .ok_or_else(|| "Session not found".to_string())?;
        let mut guard = s.pending_approval.lock().unwrap();
        if let Some(pending) = guard.take() {
            if pending.request_id != request_id {
                *guard = Some(pending);
                return Err("Mismatched request_id".to_string());
            }
            let _ = pending.tx.send(decision.to_string());
            Ok(())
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
}

struct PendingPrompt {
    text: String,
    images: Vec<PromptImageAttachment>,
    client_msg_id: Option<String>,
}

struct PendingConfigBatch {
    remaining: usize,
    first_err: Option<String>,
    reply: Option<oneshot::Sender<Result<(), String>>>,
}

#[derive(Default)]
struct HistoryAccumulator {
    events: Vec<Value>,
}

impl HistoryAccumulator {
    fn push_text(&mut self, kind: &str, text: &str) {
        if text.is_empty() {
            return;
        }
        if let Some(last) = self.events.last_mut() {
            if last.get("type").and_then(|v| v.as_str()) == Some(kind) {
                if let Some(existing) = last.get("text").and_then(|v| v.as_str()) {
                    let combined = format!("{}{}", existing, text);
                    last.as_object_mut()
                        .unwrap()
                        .insert("text".to_string(), json!(combined));
                    return;
                }
            }
        }
        self.events.push(json!({ "type": kind, "text": text }));
    }

    fn push_event(&mut self, event: Value) {
        self.events.push(event);
    }

    #[allow(clippy::too_many_arguments)]
    fn push_tool_call_rich(
        &mut self,
        call_id: &str,
        name: &str,
        args: Value,
        status: &str,
        kind: Option<&str>,
        locations: Option<Value>,
        diff: Option<Value>,
        output_preview: Option<String>,
    ) {
        if !call_id.is_empty() {
            if let Some(existing) = self.events.iter_mut().rev().find(|ev| {
                ev.get("type").and_then(|v| v.as_str()) == Some("tool_call")
                    && ev.get("call_id").and_then(|v| v.as_str()) == Some(call_id)
            }) {
                if let Some(obj) = existing.as_object_mut() {
                    if !name.is_empty() && name != "tool" {
                        obj.insert("name".to_string(), json!(name));
                    }
                    if !args.is_null() {
                        obj.insert("args".to_string(), args);
                    }
                    obj.insert("status".to_string(), json!(status));
                    if let Some(k) = kind.filter(|s| !s.is_empty()) {
                        obj.insert("kind".to_string(), json!(k));
                    }
                    if let Some(locs) = locations {
                        obj.insert("locations".to_string(), locs);
                    }
                    if let Some(d) = diff {
                        obj.insert("diff".to_string(), d);
                    }
                    if let Some(out) = output_preview {
                        obj.insert("output_preview".to_string(), json!(out));
                    }
                }
                return;
            }
        }
        let mut ev = json!({
            "type": "tool_call",
            "call_id": call_id,
            "name": name,
            "args": args,
            "status": status,
        });
        if let Some(obj) = ev.as_object_mut() {
            if let Some(k) = kind.filter(|s| !s.is_empty()) {
                obj.insert("kind".to_string(), json!(k));
            }
            if let Some(locs) = locations {
                obj.insert("locations".to_string(), locs);
            }
            if let Some(d) = diff {
                obj.insert("diff".to_string(), d);
            }
            if let Some(out) = output_preview {
                obj.insert("output_preview".to_string(), json!(out));
            }
        }
        self.events.push(ev);
    }

    #[cfg(test)]
    fn push_tool_call(&mut self, call_id: &str, name: &str, args: Value, status: &str) {
        self.push_tool_call_rich(call_id, name, args, status, None, None, None, None);
    }
}

fn decode_base64_bytes(raw: &str) -> Option<Vec<u8>> {
    let cleaned = raw
        .split_once("base64,")
        .map(|(_, b)| b)
        .unwrap_or(raw);
    let mut out = Vec::with_capacity((cleaned.len() * 3) / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in cleaned.bytes() {
        let val = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            b'=' | b'\r' | b'\n' | b' ' | b'\t' => continue,
            _ => return None,
        };
        buf = (buf << 6) | (val as u32);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    Some(out)
}

fn extension_for_mime(mime: &str) -> &'static str {
    match mime.to_ascii_lowercase().as_str() {
        "image/png" => "png",
        "image/jpeg" | "image/jpg" => "jpg",
        "image/webp" => "webp",
        "image/gif" => "gif",
        _ => "bin",
    }
}

fn save_session_media_base64(
    session_id: &str,
    base64_data: &str,
    mime_type: &str,
) -> Option<(String, String)> {
    let bytes = decode_base64_bytes(base64_data)?;
    if bytes.is_empty() || bytes.len() > 10 * 1024 * 1024 {
        return None;
    }
    let dir = gravity_remote_core::config::attachments_dir(session_id);
    fs::create_dir_all(&dir).ok()?;
    let ext = extension_for_mime(mime_type);
    let media_id = format!(
        "m_{}_{}.{}",
        chrono::Utc::now().timestamp_millis(),
        rand::random::<u32>(),
        ext
    );
    let path = dir.join(&media_id);
    fs::write(&path, &bytes).ok()?;
    let url = format!("/api/sessions/{}/media/{}", session_id, media_id);
    Some((media_id, url))
}

async fn dispatch_prompt_to_acp(
    inner: &SessionInner,
    proc: &mut AcpProcess,
    acp_sid: &str,
    prompt: PendingPrompt,
) -> Result<u64, String> {
    {
        let mut title_guard = inner.title.lock().unwrap();
        if title_guard.is_empty() || *title_guard == "Cuộc trò chuyện mới" {
            let clean = prompt.text.lines().next().unwrap_or("").trim();
            if !clean.is_empty() {
                let preview: String = clean.chars().take(64).collect();
                *title_guard = preview;
            }
        }
    }
    inner.touch_updated();
    inner.persist_meta();

    let mut saved_attachments: Vec<Value> = Vec::new();
    for (idx, img) in prompt.images.iter().enumerate() {
        let filename = img
            .filename
            .clone()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| format!("image_{}.{}", idx + 1, extension_for_mime(&img.mime_type)));
        if let Some((media_id, url)) =
            save_session_media_base64(&inner.id, &img.base64_data, &img.mime_type)
        {
            saved_attachments.push(json!({
                "media_id": media_id,
                "url": url,
                "mime_type": img.mime_type,
                "filename": filename,
            }));
        }
    }

    inner.emit(json!({
        "type": "user_message",
        "text": prompt.text,
        "has_images": !prompt.images.is_empty(),
        "attachments": saved_attachments,
        "client_msg_id": prompt.client_msg_id,
    }));

    let mut content_blocks: Vec<Value> = Vec::new();
    for img in &prompt.images {
        content_blocks.push(json!({
            "type": "image",
            "data": img.base64_data,
            "mimeType": img.mime_type,
        }));
    }
    if !prompt.text.is_empty() {
        content_blocks.push(json!({
            "type": "text",
            "text": prompt.text,
        }));
    }

    inner.set_status("running");
    proc.send_request(
        "session/prompt",
        json!({
            "sessionId": acp_sid,
            "prompt": content_blocks,
        }),
    )
    .await
}

async fn run_acp_session_loop(
    inner: Arc<SessionInner>,
    agy_exe: String,
    app_data_dir: String,
    cwd: PathBuf,
    approval_timeout_secs: u64,
    resume_acp_session_id: Option<String>,
    mut cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    let initial_mode = inner.mode.lock().unwrap().clone();
    let mut extra: Vec<&str> = Vec::new();
    if !app_data_dir.is_empty() {
        extra.push("--app-data-dir");
        extra.push(&app_data_dir);
    }
    if initial_mode == "auto" {
        extra.push("--dangerously-skip-permissions");
    }

    let (mut proc, mut acp_rx) = match AcpProcess::spawn(&agy_exe, &cwd, &extra) {
        Ok(pair) => pair,
        Err(err) => {
            inner.emit(json!({ "type": "error", "message": err }));
            inner.live_loop_running.store(false, Ordering::SeqCst);
            inner.set_status("dormant");
            return;
        }
    };

    let init_req = proc
        .send_request(
            "initialize",
            json!({
                "protocolVersion": 1,
                "clientCapabilities": {
                    "fs": { "readTextFile": true, "writeTextFile": true }
                },
                "clientInfo": {
                    "name": "gravity-remote-agent",
                    "version": env!("CARGO_PKG_VERSION")
                }
            }),
        )
        .await;
    if let Err(e) = init_req {
        inner.emit(json!({ "type": "error", "message": e }));
        proc.terminate().await;
        inner.live_loop_running.store(false, Ordering::SeqCst);
        inner.set_status("dormant");
        return;
    }

    let mut acp_session_id: Option<String> = None;
    let mut new_or_load_req_id: Option<u64> = None;
    let mut active_prompt_req_id: Option<u64> = None;
    let mut pending_prompt_queue: VecDeque<PendingPrompt> = VecDeque::new();
    let mut pending_config_reqs: HashMap<u64, Arc<Mutex<PendingConfigBatch>>> = HashMap::new();
    let mut replaying_history = false;
    let mut history_acc = HistoryAccumulator::default();
    let mut req_seq: u64 = 1;
    let mut closed_explicitly = false;

    loop {
        tokio::select! {
            Some(cmd) = cmd_rx.recv() => {
                match cmd {
                    SessionCommand::Prompt { text, images, client_msg_id } => {
                        let prompt = PendingPrompt { text, images, client_msg_id };
                        if let Some(ref sid) = acp_session_id {
                            if active_prompt_req_id.is_none() {
                                match dispatch_prompt_to_acp(&inner, &mut proc, sid, prompt).await {
                                    Ok(pid) => active_prompt_req_id = Some(pid),
                                    Err(e) => {
                                        inner.emit(json!({ "type": "error", "message": e }));
                                        inner.set_status("idle");
                                    }
                                }
                            } else {
                                pending_prompt_queue.push_back(prompt);
                            }
                        } else {
                            pending_prompt_queue.push_back(prompt);
                        }
                    }
                    SessionCommand::SetConfig { model, mode, reply } => {
                        let desired_model = model.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
                        let desired_mode = mode.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());

                        if let Some(ref m) = desired_model {
                            *inner.model.lock().unwrap() = m.clone();
                        }
                        if let Some(ref md) = desired_mode {
                            *inner.mode.lock().unwrap() = md.clone();
                        }
                        inner.persist_meta();

                        if let Some(ref sid) = acp_session_id {
                            let mut sent_rids: Vec<u64> = Vec::new();
                            let mut err_msg: Option<String> = None;
                            if let Some(ref m) = desired_model {
                                match proc.send_request("session/set_model", json!({
                                    "sessionId": sid,
                                    "modelId": m,
                                })).await {
                                    Ok(rid) => sent_rids.push(rid),
                                    Err(e) => err_msg = Some(e),
                                }
                            }
                            if err_msg.is_none() {
                                if let Some(ref md) = desired_mode {
                                    match proc.send_request("session/set_mode", json!({
                                        "sessionId": sid,
                                        "modeId": md,
                                    })).await {
                                        Ok(rid) => sent_rids.push(rid),
                                        Err(e) => err_msg = Some(e),
                                    }
                                }
                            }
                            if let Some(e) = err_msg {
                                let _ = reply.send(Err(e));
                            } else if !sent_rids.is_empty() {
                                let batch = Arc::new(Mutex::new(PendingConfigBatch {
                                    remaining: sent_rids.len(),
                                    first_err: None,
                                    reply: Some(reply),
                                }));
                                for rid in sent_rids {
                                    pending_config_reqs.insert(rid, Arc::clone(&batch));
                                }
                            } else {
                                let _ = reply.send(Ok(()));
                            }
                        } else {
                            let _ = reply.send(Ok(()));
                        }
                    }
                    SessionCommand::Cancel => {
                        if let Some(ref sid) = acp_session_id {
                            let _ = proc.send_notification("session/cancel", json!({ "sessionId": sid })).await;
                        }
                        if active_prompt_req_id.is_some() {
                            inner.set_status("cancelling");
                        } else {
                            inner.set_status("idle");
                        }
                    }
                    SessionCommand::Sleep => {
                        proc.terminate().await;
                        break;
                    }
                    SessionCommand::Close => {
                        closed_explicitly = true;
                        proc.terminate().await;
                        break;
                    }
                }
            }
            Some(incoming) = acp_rx.recv() => {
                match incoming {
                    AcpIncoming::Response { id, result, error } => {
                        let id_num = id.as_u64();
                        if id_num == Some(1) {
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": format!("ACP initialize error: {}", err) }));
                                break;
                            }
                            if let Some(ref target_sid) = resume_acp_session_id {
                                replaying_history = true;
                                if let Ok(lid) = proc.send_request("session/load", json!({
                                    "sessionId": target_sid,
                                    "cwd": cwd.to_string_lossy(),
                                    "mcpServers": []
                                })).await {
                                    new_or_load_req_id = Some(lid);
                                }
                            } else if let Ok(nid) = proc.send_request("session/new", json!({
                                "cwd": cwd.to_string_lossy(),
                                "mcpServers": []
                            })).await {
                                new_or_load_req_id = Some(nid);
                            }
                        } else if id_num.is_some() && id_num == new_or_load_req_id {
                            new_or_load_req_id = None;
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": format!("ACP session error: {}", err) }));
                                break;
                            }
                            let sid = result
                                .as_ref()
                                .and_then(|r| r.get("sessionId"))
                                .and_then(|s| s.as_str())
                                .map(|s| s.to_string())
                                .or_else(|| resume_acp_session_id.clone())
                                .unwrap_or_else(|| "default".to_string());
                            acp_session_id = Some(sid.clone());
                            *inner.acp_session_id.lock().unwrap() = Some(sid.clone());

                            if replaying_history {
                                replaying_history = false;
                                let events = std::mem::take(&mut history_acc.events);
                                inner.replace_history_from_acp(events);
                            }

                            let desired_model = inner.model.lock().unwrap().clone();
                            let current_model = result
                                .as_ref()
                                .and_then(|r| r.get("models"))
                                .and_then(|m| m.get("currentModelId"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("");
                            if !desired_model.is_empty() && desired_model != current_model {
                                let _ = proc.send_request("session/set_model", json!({
                                    "sessionId": sid,
                                    "modelId": desired_model,
                                })).await;
                            }

                            let desired_mode = inner.mode.lock().unwrap().clone();
                            let current_mode = result
                                .as_ref()
                                .and_then(|r| r.get("modes"))
                                .and_then(|m| m.get("currentModeId"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("default");
                            if !desired_mode.is_empty() && desired_mode != current_mode {
                                let _ = proc.send_request("session/set_mode", json!({
                                    "sessionId": sid,
                                    "modeId": desired_mode,
                                })).await;
                            }

                            inner.persist_meta();

                            if let Some(next_prompt) = pending_prompt_queue.pop_front() {
                                match dispatch_prompt_to_acp(&inner, &mut proc, &sid, next_prompt).await {
                                    Ok(pid) => active_prompt_req_id = Some(pid),
                                    Err(e) => {
                                        inner.emit(json!({ "type": "error", "message": e }));
                                        inner.set_status("idle");
                                    }
                                }
                            } else {
                                inner.set_status("idle");
                            }
                        } else if id_num.is_some() && id_num == active_prompt_req_id {
                            active_prompt_req_id = None;
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": err.to_string() }));
                            }
                            let stop_reason = result
                                .as_ref()
                                .and_then(|r| r.get("stopReason"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("stop");
                            inner.emit(json!({ "type": "turn_complete", "finish_reason": stop_reason }));

                            if let Some(next_prompt) = pending_prompt_queue.pop_front() {
                                if let Some(ref sid) = acp_session_id {
                                    match dispatch_prompt_to_acp(&inner, &mut proc, sid, next_prompt).await {
                                        Ok(pid) => active_prompt_req_id = Some(pid),
                                        Err(e) => {
                                            inner.emit(json!({ "type": "error", "message": e }));
                                            inner.set_status("idle");
                                        }
                                    }
                                } else {
                                    inner.set_status("idle");
                                }
                            } else {
                                inner.set_status("idle");
                            }
                        } else if let Some(rid) = id_num {
                            if let Some(batch) = pending_config_reqs.remove(&rid) {
                                let mut guard = batch.lock().unwrap();
                                guard.remaining = guard.remaining.saturating_sub(1);
                                if let Some(err) = error {
                                    if guard.first_err.is_none() {
                                        guard.first_err = Some(err.to_string());
                                    }
                                }
                                if guard.remaining == 0 {
                                    if let Some(tx) = guard.reply.take() {
                                        if let Some(err_msg) = guard.first_err.take() {
                                            let _ = tx.send(Err(err_msg));
                                        } else {
                                            let model_now = inner.model.lock().unwrap().clone();
                                            let mode_now = inner.mode.lock().unwrap().clone();
                                            inner.emit(json!({
                                                "type": "session_config_updated",
                                                "model": model_now,
                                                "mode": mode_now,
                                            }));
                                            inner.set_status(if active_prompt_req_id.is_some() { "running" } else { "idle" });
                                            let _ = tx.send(Ok(()));
                                        }
                                    }
                                }
                            }
                        }
                    }
                    AcpIncoming::Notification { method, params } => {
                        if method == "session/update" {
                            if replaying_history {
                                collect_history_update(&mut history_acc, &inner, &params);
                            } else {
                                translate_session_update(&inner, &params);
                            }
                        }
                    }
                    AcpIncoming::ServerRequest { id, method, params } => {
                        if method == "session/request_permission" {
                            let req_id = format!("req_{}", req_seq);
                            req_seq += 1;
                            let title = params
                                .get("toolCall")
                                .and_then(|tc| tc.get("title"))
                                .and_then(|t| t.as_str())
                                .unwrap_or("Permission Required")
                                .to_string();
                            let detail = serde_json::to_string_pretty(&params).unwrap_or_default();
                            let options = params.get("options").cloned().unwrap_or_else(|| json!([]));

                            let (tx, mut rx) = oneshot::channel::<String>();
                            let snap = inner.emit(json!({
                                "type": "approval_required",
                                "request_id": req_id,
                                "title": title,
                                "detail": detail,
                                "options": options.clone(),
                                "timeout_seconds": approval_timeout_secs,
                            }));
                            *inner.pending_approval.lock().unwrap() = Some(PendingApproval {
                                request_id: req_id.clone(),
                                event_snapshot: snap,
                                tx,
                            });

                            let deadline = tokio::time::Instant::now() + Duration::from_secs(approval_timeout_secs);
                            let mut decision = "deny".to_string();
                            loop {
                                tokio::select! {
                                    res = &mut rx => {
                                        if let Ok(d) = res {
                                            decision = d;
                                        }
                                        break;
                                    }
                                    _ = tokio::time::sleep_until(deadline) => {
                                        decision = "deny".to_string();
                                        break;
                                    }
                                    Some(cmd) = cmd_rx.recv() => {
                                        match cmd {
                                            SessionCommand::Prompt { text, images, client_msg_id } => {
                                                pending_prompt_queue.push_back(PendingPrompt { text, images, client_msg_id });
                                            }
                                            SessionCommand::SetConfig { reply, .. } => {
                                                let _ = reply.send(Err("Cannot change config while waiting for approval".to_string()));
                                            }
                                            SessionCommand::Cancel => {
                                                if let Some(ref sid) = acp_session_id {
                                                    let _ = proc.send_notification("session/cancel", json!({ "sessionId": sid })).await;
                                                }
                                                inner.set_status("cancelling");
                                                decision = "deny".to_string();
                                                break;
                                            }
                                            SessionCommand::Sleep => {
                                                decision = "deny".to_string();
                                                break;
                                            }
                                            SessionCommand::Close => {
                                                closed_explicitly = true;
                                                decision = "deny".to_string();
                                                break;
                                            }
                                        }
                                    }
                                }
                            }
                            *inner.pending_approval.lock().unwrap() = None;

                            let outcome = map_decision_to_acp_outcome(&decision, &options);
                            let _ = proc.send_permission_response(id, outcome).await;
                            inner.emit(json!({
                                "type": "approval_resolved",
                                "request_id": req_id,
                                "decision": decision,
                            }));
                            if closed_explicitly {
                                proc.terminate().await;
                                break;
                            }
                        }
                    }
                    AcpIncoming::Exited(code) => {
                        let tail = proc.stderr_tail(12);
                        let msg = if tail.is_empty() {
                            format!("agy acp process exited ({:?})", code)
                        } else {
                            format!("agy acp exited: {}", tail)
                        };
                        inner.emit(json!({ "type": "error", "message": msg }));
                        break;
                    }
                }
            }
        }
    }

    for (_, batch) in pending_config_reqs.drain() {
        if let Ok(mut guard) = batch.lock() {
            if let Some(tx) = guard.reply.take() {
                let _ = tx.send(Err("ACP session ended".to_string()));
            }
        }
    }
    proc.terminate().await;
    inner.live_loop_running.store(false, Ordering::SeqCst);
    if closed_explicitly {
        inner.set_status("closed");
    } else {
        inner.set_status("dormant");
    }
}

type ToolCallDetailsTuple = (
    String,
    String,
    Value,
    String,
    Option<String>,
    Option<Value>,
    Option<Value>,
    Option<String>,
);

fn extract_tool_call_details(update: &Value) -> ToolCallDetailsTuple {
    let call_id = update
        .get("toolCallId")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let name = update
        .get("title")
        .or_else(|| update.get("name"))
        .and_then(|v| v.as_str())
        .unwrap_or("tool")
        .to_string();
    let args = update
        .get("rawInput")
        .or_else(|| update.get("args"))
        .cloned()
        .unwrap_or(Value::Null);
    let status = update
        .get("status")
        .and_then(|v| v.as_str())
        .unwrap_or("running")
        .to_string();
    let kind = update
        .get("kind")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());
    let locations = update
        .get("locations")
        .filter(|v| v.is_array() && !v.as_array().unwrap().is_empty())
        .cloned();

    let mut diff: Option<Value> = None;
    let mut output_preview: Option<String> = None;

    if let Some(content_arr) = update.get("content").and_then(|v| v.as_array()) {
        for item in content_arr {
            let item_type = item.get("type").and_then(|v| v.as_str()).unwrap_or("");
            if item_type == "diff" {
                diff = Some(item.clone());
            } else if output_preview.is_none() {
                if let Some(txt) = item
                    .get("content")
                    .and_then(|c| c.get("text"))
                    .and_then(|t| t.as_str())
                    .or_else(|| item.get("text").and_then(|t| t.as_str()))
                {
                    let trimmed = txt.trim();
                    if !trimmed.is_empty() {
                        let clipped: String = trimmed.chars().take(4000).collect();
                        output_preview = Some(clipped);
                    }
                }
            }
        }
    }
    if output_preview.is_none() {
        if let Some(raw_out) = update.get("rawOutput") {
            let s = match raw_out {
                Value::String(st) => st.clone(),
                Value::Null => String::new(),
                other => serde_json::to_string_pretty(other).unwrap_or_default(),
            };
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                output_preview = Some(trimmed.chars().take(4000).collect());
            }
        }
    }

    (
        call_id,
        name,
        args,
        status,
        kind,
        locations,
        diff,
        output_preview,
    )
}

fn maybe_extract_special_tool_event(
    call_id: &str,
    name: &str,
    args: &Value,
    status: &str,
) -> Option<Value> {
    let lower = name.to_ascii_lowercase();
    if lower.contains("update_steps") || args.get("steps").and_then(|v| v.as_array()).is_some() {
        if let Some(steps) = args.get("steps").and_then(|v| v.as_array()) {
            let mapped: Vec<Value> = steps
                .iter()
                .filter_map(|s| {
                    let title = s.get("title").and_then(|v| v.as_str())?.trim();
                    if title.is_empty() {
                        return None;
                    }
                    let st = s.get("status").and_then(|v| v.as_str()).unwrap_or("pending");
                    Some(json!({ "title": title, "status": st }))
                })
                .collect();
            if !mapped.is_empty() {
                return Some(json!({
                    "type": "plan_updated",
                    "steps": mapped,
                }));
            }
        }
    }
    if (lower.contains("ask_question") || args.get("questions").and_then(|v| v.as_array()).is_some())
        && status != "completed"
        && status != "failed"
    {
        if let Some(questions) = args.get("questions").and_then(|v| v.as_array()) {
            if !questions.is_empty() {
                return Some(json!({
                    "type": "choice_prompt",
                    "call_id": call_id,
                    "questions": questions,
                }));
            }
        }
    }
    None
}

fn translate_content_value_to_events(
    session_id: &str,
    text_event_type: &str,
    role: &str,
    content: &Value,
) -> Vec<Value> {
    let items: Vec<&Value> = if let Some(arr) = content.as_array() {
        arr.iter().collect()
    } else if content.is_object() {
        vec![content]
    } else {
        Vec::new()
    };

    let mut events = Vec::new();
    for block in items {
        let btype = block.get("type").and_then(|v| v.as_str()).unwrap_or("text");
        match btype {
            "image" => {
                let mime = block
                    .get("mimeType")
                    .or_else(|| block.get("mime_type"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("image/png");
                let alt = block
                    .get("alt")
                    .or_else(|| block.get("name"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Image");
                if let Some(data) = block.get("data").and_then(|v| v.as_str()) {
                    if let Some((media_id, url)) = save_session_media_base64(session_id, data, mime) {
                        events.push(json!({
                            "type": "media_block",
                            "role": role,
                            "media_id": media_id,
                            "url": url,
                            "mime_type": mime,
                            "alt": alt,
                        }));
                    }
                } else if let Some(uri) = block.get("uri").and_then(|v| v.as_str()) {
                    events.push(json!({
                        "type": "media_block",
                        "role": role,
                        "media_id": "",
                        "url": uri,
                        "mime_type": mime,
                        "alt": alt,
                    }));
                }
            }
            "resource_link" | "resource" => {
                let res_obj = block.get("resource").unwrap_or(block);
                let uri = res_obj
                    .get("uri")
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                let name = block
                    .get("name")
                    .or_else(|| res_obj.get("title"))
                    .or_else(|| res_obj.get("uri"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Resource");
                let mime = res_obj
                    .get("mimeType")
                    .or_else(|| block.get("mimeType"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                let preview = res_obj
                    .get("text")
                    .and_then(|v| v.as_str())
                    .map(|s| s.chars().take(600).collect::<String>())
                    .unwrap_or_default();
                if !uri.is_empty() || !preview.is_empty() {
                    events.push(json!({
                        "type": "resource_card",
                        "role": role,
                        "uri": uri,
                        "name": name,
                        "mime_type": mime,
                        "preview_text": preview,
                    }));
                }
            }
            _ => {
                if let Some(txt) = block.get("text").and_then(|t| t.as_str()) {
                    if !txt.is_empty() {
                        events.push(json!({ "type": text_event_type, "text": txt }));
                    }
                }
            }
        }
    }
    events
}

fn collect_history_update(
    acc: &mut HistoryAccumulator,
    inner: &SessionInner,
    params: &Value,
) {
    let update = params.get("update").unwrap_or(params);
    let kind = update
        .get("sessionUpdate")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    match kind {
        "user_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "user_message", "user", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("user_message") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("user_message", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "agent_thought_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "thought_delta", "assistant", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("thought_delta") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("thought_delta", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "agent_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "text_delta", "assistant", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("text_delta") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("text_delta", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "tool_call" | "tool_call_update" => {
            let (call_id, name, args, mut status, tool_kind, locations, diff, output_preview) =
                extract_tool_call_details(update);
            if update.get("status").is_none() {
                status = "completed".to_string();
            }
            if let Some(special) = maybe_extract_special_tool_event(&call_id, &name, &args, &status) {
                acc.push_event(special);
            }
            acc.push_tool_call_rich(
                &call_id,
                &name,
                args,
                &status,
                tool_kind.as_deref(),
                locations,
                diff,
                output_preview,
            );
        }
        _ => translate_meta_only_update(inner, update, kind),
    }
}

fn translate_session_update(inner: &SessionInner, params: &Value) {
    let update = params.get("update").unwrap_or(params);
    let kind = update
        .get("sessionUpdate")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    match kind {
        "user_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "user_message", "user", content) {
                    inner.emit(ev);
                }
            }
        }
        "agent_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "text_delta", "assistant", content) {
                    inner.emit(ev);
                }
            }
        }
        "agent_thought_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "thought_delta", "assistant", content) {
                    inner.emit(ev);
                }
            }
        }
        "tool_call" | "tool_call_update" => {
            let (call_id, name, args, status, tool_kind, locations, diff, output_preview) =
                extract_tool_call_details(update);
            if let Some(special) = maybe_extract_special_tool_event(&call_id, &name, &args, &status) {
                inner.emit(special);
            }
            let mut ev = json!({
                "type": "tool_call",
                "call_id": call_id,
                "name": name,
                "args": args,
                "status": status,
            });
            if let Some(obj) = ev.as_object_mut() {
                if let Some(k) = tool_kind.filter(|s| !s.is_empty()) {
                    obj.insert("kind".to_string(), json!(k));
                }
                if let Some(locs) = locations {
                    obj.insert("locations".to_string(), locs);
                }
                if let Some(d) = diff {
                    obj.insert("diff".to_string(), d);
                }
                if let Some(out) = output_preview {
                    obj.insert("output_preview".to_string(), json!(out));
                }
            }
            inner.emit(ev);
        }
        _ => translate_meta_only_update(inner, update, kind),
    }
}

fn translate_meta_only_update(inner: &SessionInner, update: &Value, kind: &str) {
    match kind {
        "available_commands_update" => {
            if let Some(arr) = update.get("availableCommands").and_then(|v| v.as_array()) {
                let cmds: Vec<SlashCommandInfo> = arr
                    .iter()
                    .filter_map(|c| {
                        let name = c.get("name").and_then(|v| v.as_str())?.trim().to_string();
                        if name.is_empty() {
                            return None;
                        }
                        let desc = c
                            .get("description")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .trim()
                            .to_string();
                        Some(SlashCommandInfo {
                            name,
                            description: desc,
                        })
                    })
                    .collect();
                *inner.shared_commands.lock().unwrap() = cmds.clone();
                inner.emit_with_options(
                    json!({ "type": "commands_updated", "commands": cmds }),
                    false,
                    false,
                );
            }
        }
        "usage_update" => {
            let used = update.get("used").and_then(|v| v.as_u64());
            let size = update.get("size").and_then(|v| v.as_u64());
            *inner.context_used.lock().unwrap() = used;
            *inner.context_size.lock().unwrap() = size;
            inner.emit_with_options(
                json!({ "type": "context_usage", "used": used, "size": size }),
                false,
                false,
            );
        }
        "current_mode_update" => {
            if let Some(mode_id) = update.get("currentModeId").and_then(|v| v.as_str()) {
                *inner.mode.lock().unwrap() = mode_id.to_string();
                let model = inner.model.lock().unwrap().clone();
                inner.emit_with_options(
                    json!({
                        "type": "session_config_updated",
                        "model": model,
                        "mode": mode_id,
                    }),
                    false,
                    false,
                );
            }
        }
        _ => {}
    }
}

fn map_decision_to_acp_outcome(decision: &str, options: &Value) -> Value {
    // 1. Direct optionId match first (supports arbitrary dynamic ACP permission options!)
    if let Some(arr) = options.as_array() {
        for opt in arr {
            if opt.get("optionId").and_then(|v| v.as_str()) == Some(decision) {
                return json!({ "outcome": "selected", "optionId": decision });
            }
        }
    }

    if decision == "deny" || decision == "reject" {
        if let Some(arr) = options.as_array() {
            for opt in arr {
                let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
                if kind.contains("reject") {
                    if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                        return json!({ "outcome": "selected", "optionId": oid });
                    }
                }
            }
        }
        return json!({ "outcome": "cancelled" });
    }

    let wanted_kind = if decision == "allow_always" {
        "allow_always"
    } else {
        "allow_once"
    };
    if let Some(arr) = options.as_array() {
        for opt in arr {
            let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
            if kind == wanted_kind {
                if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                    return json!({ "outcome": "selected", "optionId": oid });
                }
            }
        }
        for opt in arr {
            let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
            if kind.starts_with("allow") {
                if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                    return json!({ "outcome": "selected", "optionId": oid });
                }
            }
        }
    }
    json!({ "outcome": "selected", "optionId": wanted_kind })
}

fn safe_file_stem(id: &str) -> String {
    id.chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_history_accumulator_coalesces_chunks() {
        let mut acc = HistoryAccumulator::default();
        acc.push_text("user_message", "Hello ");
        acc.push_text("user_message", "world");
        acc.push_text("thought_delta", "A");
        acc.push_text("thought_delta", "B");
        acc.push_tool_call("c1", "run_command", json!({"cmd":"ls"}), "running");
        acc.push_tool_call("c1", "", Value::Null, "completed");
        acc.push_text("text_delta", "Done ");
        acc.push_text("text_delta", "now.");

        assert_eq!(acc.events.len(), 4);
        assert_eq!(acc.events[0]["text"], "Hello world");
        assert_eq!(acc.events[1]["text"], "AB");
        assert_eq!(acc.events[2]["status"], "completed");
        assert_eq!(acc.events[3]["text"], "Done now.");
    }

    #[test]
    fn test_map_decision_prefers_exact_option_id() {
        let options = json!([
            { "optionId": "custom_read_only", "name": "Read Only", "kind": "allow_once" },
            { "optionId": "allow_all_ws", "name": "Allow Workspace", "kind": "allow_always" },
            { "optionId": "reject_once", "name": "Reject", "kind": "reject_once" }
        ]);
        let exact = map_decision_to_acp_outcome("custom_read_only", &options);
        assert_eq!(exact["optionId"], "custom_read_only");
        let deny = map_decision_to_acp_outcome("deny", &options);
        assert_eq!(deny["optionId"], "reject_once");
    }

    #[test]
    fn test_rich_content_blocks_and_special_tools() {
        let content = json!([
            { "type": "text", "text": "Look at this:" },
            { "type": "resource_link", "uri": "file:///D:/repo/PLAN.md", "name": "PLAN.md", "mimeType": "text/markdown" }
        ]);
        let evs = translate_content_value_to_events("sess_test", "text_delta", "assistant", &content);
        assert_eq!(evs.len(), 2);
        assert_eq!(evs[0]["type"], "text_delta");
        assert_eq!(evs[1]["type"], "resource_card");
        assert_eq!(evs[1]["name"], "PLAN.md");

        let plan_ev = maybe_extract_special_tool_event(
            "c1",
            "update_steps",
            &json!({"steps": [{"title": "Build", "status": "in_progress"}]}),
            "running",
        )
        .unwrap();
        assert_eq!(plan_ev["type"], "plan_updated");

        let choice_ev = maybe_extract_special_tool_event(
            "c2",
            "ask_question",
            &json!({"questions": [{"question": "Pick one", "options": ["A", "B"]}]}),
            "running",
        )
        .unwrap();
        assert_eq!(choice_ev["type"], "choice_prompt");
    }
}
