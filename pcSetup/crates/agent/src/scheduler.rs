use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

use chrono::{DateTime, Datelike, Timelike, Utc};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use tokio::sync::broadcast;

use gravity_remote_core::config::{app_data_dir, resolve_project_with_config};
use gravity_remote_core::providers::ProviderId;
use gravity_remote_core::win::{atomic_write_bytes, run_hidden_cmd};

use crate::git_service;
use crate::session_manager::{CreateSessionOptions, SessionManager};

pub const SCHEDULER_TICK_SECS: u64 = 30;
pub const MIN_SCHEDULE_INTERVAL_MINS: u64 = 5;
pub const SLEEP_GAP_THRESHOLD_SECS: i64 = 5 * 60;
pub const WAKE_STABILIZE_SECS: i64 = 60;
pub const MAX_CATCHUP_JOBS_PER_TICK: usize = 3;
pub const SESSION_LOOP_TTL_DAYS: i64 = 7;
pub const WORKTREE_HISTORY_RETENTION: usize = 10;
pub const UNATTENDED_GATE_TIMEOUT_SECS: u64 = 45 * 60;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum ScheduleTrigger {
    Cron { expression: String },
    Every { minutes: u64 },
    Once { run_at: String },
    SessionLoop {
        session_id: String,
        interval_minutes: u64,
        expires_at: String,
    },
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScheduleRunRecord {
    pub run_id: String,
    pub ran_at: String,
    #[serde(default)]
    pub session_id: Option<String>,
    pub status: String, // "dispatched" | "held_fail_fast" | "deferred" | "succeeded" | "failed"
    #[serde(default)]
    pub summary: String,
    #[serde(default)]
    pub worktree_path: Option<String>,
    #[serde(default)]
    pub worktree_branch: Option<String>,
    #[serde(default)]
    pub repo_root: Option<String>,
    #[serde(default)]
    pub worktree_cleaned: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScheduledTask {
    pub id: String,
    pub name: String,
    pub project_id: String,
    pub prompt: String,
    pub trigger: ScheduleTrigger,
    #[serde(default)]
    pub provider: Option<ProviderId>,
    #[serde(default)]
    pub model: Option<String>,
    #[serde(default = "default_safe_mode")]
    pub mode: String,
    #[serde(default)]
    pub use_worktree: bool,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default)]
    pub created_by_ai: bool,
    #[serde(default)]
    pub pending_confirmation: bool,
    #[serde(default)]
    pub last_run_at: Option<String>,
    #[serde(default)]
    pub last_status: Option<String>,
    #[serde(default)]
    pub last_error: Option<String>,
    #[serde(default)]
    pub run_history: Vec<ScheduleRunRecord>,
}

fn default_safe_mode() -> String {
    "default".to_string()
}
fn default_true() -> bool {
    true
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EngineHold {
    pub provider: ProviderId,
    pub reason: String, // "signed_out" | "usage_limit" | etc.
    #[serde(default)]
    pub resets_at: Option<String>,
    pub recorded_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
struct PersistedSchedulerStore {
    #[serde(default)]
    schedules: Vec<ScheduledTask>,
    #[serde(default)]
    holds: HashMap<String, EngineHold>,
}

#[derive(Debug, Clone)]
pub struct TickOutcome {
    pub deferred_for_wake_stabilization: bool,
    pub dispatched_ids: Vec<String>,
    pub held_fail_fast_ids: Vec<String>,
    pub deferred_running_loop_ids: Vec<String>,
    pub expired_loop_ids: Vec<String>,
}

/// Validates and enforces Bypass Safety (`EC-94`):
/// - AI callers (`created_by_ai == true`) are strictly forbidden from using `auto`/`bypass`/`bypassPermissions`.
/// - Minimum repeating interval is 5 minutes.
pub fn validate_schedule_request(
    mode: &str,
    trigger: &ScheduleTrigger,
    created_by_ai: bool,
) -> Result<(), String> {
    let m = mode.trim().to_ascii_lowercase();
    if created_by_ai && matches!(m.as_str(), "auto" | "bypass" | "bypasspermissions" | "danger") {
        return Err(
            "Safety block: AI cannot create scheduled tasks in 'auto' or 'bypass' permission mode"
                .to_string(),
        );
    }
    match trigger {
        ScheduleTrigger::Cron { expression } => {
            CronMatcher::parse(expression)?;
        }
        ScheduleTrigger::Every { minutes } => {
            if *minutes < MIN_SCHEDULE_INTERVAL_MINS {
                return Err(format!(
                    "Minimum repeating schedule interval is {} minutes",
                    MIN_SCHEDULE_INTERVAL_MINS
                ));
            }
        }
        ScheduleTrigger::Once { run_at } => {
            DateTime::parse_from_rfc3339(run_at)
                .map_err(|e| format!("Invalid 'run_at' RFC3339 timestamp: {}", e))?;
        }
        ScheduleTrigger::SessionLoop {
            interval_minutes,
            expires_at,
            ..
        } => {
            if *interval_minutes < MIN_SCHEDULE_INTERVAL_MINS {
                return Err(format!(
                    "Minimum /loop interval is {} minutes",
                    MIN_SCHEDULE_INTERVAL_MINS
                ));
            }
            DateTime::parse_from_rfc3339(expires_at)
                .map_err(|e| format!("Invalid 'expires_at' RFC3339 timestamp: {}", e))?;
        }
    }
    Ok(())
}

/// Parses a `/loop <interval> <prompt>` command from chat (e.g. `/loop 10m Check CI tests` or `/loop 1h Review logs`).
pub fn parse_loop_slash_command(raw: &str) -> Option<(u64, String)> {
    let trimmed = raw.trim();
    let rest = trimmed.strip_prefix("/loop")?.trim();
    let mut parts = rest.splitn(2, char::is_whitespace);
    let interval_tok = parts.next()?.trim().to_ascii_lowercase();
    let prompt = parts.next().map(str::trim).unwrap_or("").to_string();
    if prompt.is_empty() {
        return None;
    }
    let mins = if let Some(h) = interval_tok.strip_suffix('h') {
        h.parse::<u64>().ok()?.saturating_mul(60)
    } else if let Some(m) = interval_tok.strip_suffix('m') {
        m.parse::<u64>().ok()?
    } else {
        interval_tok.parse::<u64>().ok()?
    };
    Some((mins.max(MIN_SCHEDULE_INTERVAL_MINS), prompt))
}

#[derive(Debug, Clone)]
pub struct CronMatcher {
    mins: Vec<bool>,
    hours: Vec<bool>,
    doms: Vec<bool>,
    months: Vec<bool>,
    dows: Vec<bool>,
}

impl CronMatcher {
    pub fn parse(expr: &str) -> Result<Self, String> {
        let fields: Vec<&str> = expr.split_whitespace().collect();
        if fields.len() != 5 {
            return Err(format!(
                "Cron expression '{}' must have exactly 5 fields (min hour dom month dow)",
                expr
            ));
        }
        Ok(Self {
            mins: Self::parse_field(fields[0], 0, 59)?,
            hours: Self::parse_field(fields[1], 0, 23)?,
            doms: Self::parse_field(fields[2], 1, 31)?,
            months: Self::parse_field(fields[3], 1, 12)?,
            dows: Self::parse_field(fields[4], 0, 6)?,
        })
    }

    fn parse_field(field: &str, min_val: usize, max_val: usize) -> Result<Vec<bool>, String> {
        let mut bits = vec![false; max_val + 1];
        for part in field.split(',') {
            let (range_part, step) = if let Some((l, r)) = part.split_once('/') {
                let s = r
                    .parse::<usize>()
                    .map_err(|_| format!("Invalid cron step '{}'", part))?;
                if s == 0 {
                    return Err("Cron step cannot be 0".to_string());
                }
                (l, s)
            } else {
                (part, 1)
            };

            let (start, end) = if range_part == "*" {
                (min_val, max_val)
            } else if let Some((a, b)) = range_part.split_once('-') {
                let sa = a
                    .parse::<usize>()
                    .map_err(|_| format!("Invalid cron bound '{}'", a))?;
                let sb = b
                    .parse::<usize>()
                    .map_err(|_| format!("Invalid cron bound '{}'", b))?;
                (sa, sb)
            } else {
                let mut v = range_part
                    .parse::<usize>()
                    .map_err(|_| format!("Invalid cron token '{}'", range_part))?;
                if max_val == 6 && v == 7 {
                    v = 0; // Sunday alias
                }
                (v, v)
            };

            if start < min_val || end > max_val || start > end {
                return Err(format!("Cron value '{}' out of range {}..{}", part, min_val, max_val));
            }
            let mut cur = start;
            while cur <= end {
                bits[cur] = true;
                cur += step;
            }
        }
        Ok(bits)
    }

    pub fn matches(&self, dt: DateTime<Utc>) -> bool {
        let m = dt.minute() as usize;
        let h = dt.hour() as usize;
        let d = dt.day() as usize;
        let mo = dt.month() as usize;
        let w = dt.weekday().num_days_from_sunday() as usize;
        self.mins.get(m).copied().unwrap_or(false)
            && self.hours.get(h).copied().unwrap_or(false)
            && self.doms.get(d).copied().unwrap_or(false)
            && self.months.get(mo).copied().unwrap_or(false)
            && self.dows.get(w).copied().unwrap_or(false)
    }
}

pub fn is_worktree_clean_and_no_new_commits(repo_root: &Path, wt_path: &Path) -> bool {
    if !wt_path.is_dir() {
        return false;
    }
    let st = match run_hidden_cmd(
        "git.exe",
        &["status", "--porcelain"],
        Some(wt_path),
        Duration::from_secs(6),
    ) {
        Ok(r) if r.success() => r,
        _ => return false,
    };
    if !st.stdout.trim().is_empty() {
        return false;
    }
    let wt_head = match run_hidden_cmd(
        "git.exe",
        &["rev-parse", "HEAD"],
        Some(wt_path),
        Duration::from_secs(6),
    ) {
        Ok(r) if r.success() => r.stdout.trim().to_string(),
        _ => return false,
    };
    let repo_head = match run_hidden_cmd(
        "git.exe",
        &["rev-parse", "HEAD"],
        Some(repo_root),
        Duration::from_secs(6),
    ) {
        Ok(r) if r.success() => r.stdout.trim().to_string(),
        _ => return false,
    };
    !wt_head.is_empty() && wt_head == repo_head
}

struct SchedulerState {
    schedules: HashMap<String, ScheduledTask>,
    holds: HashMap<String, EngineHold>,
    last_tick_wall: Option<DateTime<Utc>>,
    wake_stabilize_until: Option<DateTime<Utc>>,
}

pub struct SchedulerEngine {
    persist: bool,
    store_path: PathBuf,
    next_id: AtomicU64,
    state: Mutex<SchedulerState>,
    sessions: Arc<SessionManager>,
    pc_events_tx: broadcast::Sender<Value>,
}

impl SchedulerEngine {
    pub fn new(
        sessions: Arc<SessionManager>,
        pc_events_tx: broadcast::Sender<Value>,
        persist: bool,
    ) -> Self {
        let store_path = app_data_dir().join("schedules.json");
        Self::new_in_path(sessions, pc_events_tx, persist, store_path)
    }

    pub fn new_in_path(
        sessions: Arc<SessionManager>,
        pc_events_tx: broadcast::Sender<Value>,
        persist: bool,
        store_path: PathBuf,
    ) -> Self {
        let mut schedules = HashMap::new();
        let mut holds = HashMap::new();
        if persist {
            if let Ok(raw) = fs::read_to_string(&store_path) {
                if let Ok(parsed) = serde_json::from_str::<PersistedSchedulerStore>(&raw) {
                    for s in parsed.schedules {
                        schedules.insert(s.id.clone(), s);
                    }
                    holds = parsed.holds;
                }
            }
        }
        Self {
            persist,
            store_path,
            next_id: AtomicU64::new(1),
            state: Mutex::new(SchedulerState {
                schedules,
                holds,
                last_tick_wall: None,
                wake_stabilize_until: None,
            }),
            sessions,
            pc_events_tx,
        }
    }

    pub fn start_background_loop(self: Arc<Self>) {
        if tokio::runtime::Handle::try_current().is_err() {
            return;
        }
        tokio::spawn(async move {
            let mut interval = tokio::time::interval(Duration::from_secs(SCHEDULER_TICK_SECS));
            loop {
                interval.tick().await;
                let _ = self.tick_at(Utc::now()).await;
            }
        });
    }

    fn persist_locked(&self, st: &SchedulerState) {
        if !self.persist {
            return;
        }
        let mut list: Vec<ScheduledTask> = st.schedules.values().cloned().collect();
        list.sort_by(|a, b| a.id.cmp(&b.id));
        let payload = PersistedSchedulerStore {
            schedules: list,
            holds: st.holds.clone(),
        };
        if let Ok(bytes) = serde_json::to_vec_pretty(&payload) {
            let _ = atomic_write_bytes(&self.store_path, &bytes);
        }
    }

    pub fn list_schedules(&self) -> Vec<ScheduledTask> {
        let st = self.state.lock().unwrap();
        let mut out: Vec<ScheduledTask> = st.schedules.values().cloned().collect();
        out.sort_by(|a, b| a.id.cmp(&b.id));
        out
    }

    pub fn list_holds(&self, now: DateTime<Utc>) -> Vec<EngineHold> {
        let mut st = self.state.lock().unwrap();
        st.holds.retain(|_, h| {
            h.resets_at
                .as_deref()
                .and_then(|s| DateTime::parse_from_rfc3339(s).ok())
                .map(|dt| dt.with_timezone(&Utc) > now)
                .unwrap_or(true)
        });
        st.holds.values().cloned().collect()
    }

    pub fn record_engine_hold(
        &self,
        provider: ProviderId,
        reason: &str,
        resets_at: Option<DateTime<Utc>>,
        now: DateTime<Utc>,
    ) {
        let mut st = self.state.lock().unwrap();
        let hold = EngineHold {
            provider,
            reason: reason.to_string(),
            resets_at: resets_at.map(|t| t.to_rfc3339()),
            recorded_at: now.to_rfc3339(),
        };
        st.holds.insert(provider.as_str().to_string(), hold.clone());
        self.persist_locked(&st);
        let _ = self.pc_events_tx.send(json!({
            "type": "engine_hold_updated",
            "hold": hold,
        }));
    }

    pub fn clear_engine_hold(&self, provider: ProviderId) -> bool {
        let mut st = self.state.lock().unwrap();
        let removed = st.holds.remove(provider.as_str()).is_some();
        if removed {
            self.persist_locked(&st);
        }
        removed
    }

    pub fn active_hold_for(&self, provider: ProviderId, now: DateTime<Utc>) -> Option<EngineHold> {
        let mut st = self.state.lock().unwrap();
        let key = provider.as_str();
        if let Some(h) = st.holds.get(key).cloned() {
            let still_held = h
                .resets_at
                .as_deref()
                .and_then(|s| DateTime::parse_from_rfc3339(s).ok())
                .map(|dt| dt.with_timezone(&Utc) > now)
                .unwrap_or(true);
            if still_held {
                return Some(h);
            }
            st.holds.remove(key);
            self.persist_locked(&st);
        }
        None
    }

    pub fn save_schedule(&self, mut task: ScheduledTask) -> Result<ScheduledTask, String> {
        validate_schedule_request(&task.mode, &task.trigger, task.created_by_ai)?;
        if task.id.trim().is_empty() {
            let n = self.next_id.fetch_add(1, Ordering::SeqCst);
            task.id = format!("sched_{}", n);
        }
        if task.created_by_ai {
            // Bypass Safety: AI-initiated schedule ALWAYS requires explicit user confirmation before activation
            task.pending_confirmation = true;
            task.enabled = false;
        }
        let mut st = self.state.lock().unwrap();
        st.schedules.insert(task.id.clone(), task.clone());
        self.persist_locked(&st);
        let _ = self.pc_events_tx.send(json!({
            "type": "schedule_updated",
            "schedule": task,
        }));
        Ok(task)
    }

    pub fn confirm_schedule(&self, id: &str, approved: bool) -> Result<Option<ScheduledTask>, String> {
        let mut st = self.state.lock().unwrap();
        if !approved {
            let removed = st.schedules.remove(id);
            self.persist_locked(&st);
            return Ok(removed);
        }
        let task = st
            .schedules
            .get_mut(id)
            .ok_or_else(|| format!("Schedule '{}' not found", id))?;
        task.pending_confirmation = false;
        task.enabled = true;
        let out = task.clone();
        self.persist_locked(&st);
        Ok(Some(out))
    }

    pub fn set_enabled(&self, id: &str, enabled: bool) -> Result<ScheduledTask, String> {
        let mut st = self.state.lock().unwrap();
        let task = st
            .schedules
            .get_mut(id)
            .ok_or_else(|| format!("Schedule '{}' not found", id))?;
        task.enabled = enabled;
        let out = task.clone();
        self.persist_locked(&st);
        Ok(out)
    }

    pub fn delete_schedule(&self, id: &str, initiated_by_ai: bool) -> Result<bool, String> {
        let mut st = self.state.lock().unwrap();
        if initiated_by_ai {
            if let Some(t) = st.schedules.get_mut(id) {
                t.pending_confirmation = true;
                t.enabled = false;
                self.persist_locked(&st);
                return Ok(true);
            }
            return Err(format!("Schedule '{}' not found", id));
        }
        let existed = st.schedules.remove(id).is_some();
        if existed {
            self.persist_locked(&st);
        }
        Ok(existed)
    }

    pub fn create_session_loop(
        &self,
        project_id: &str,
        session_id: &str,
        interval_minutes: u64,
        prompt: &str,
        now: DateTime<Utc>,
    ) -> Result<ScheduledTask, String> {
        let expires_at = (now + chrono::Duration::days(SESSION_LOOP_TTL_DAYS)).to_rfc3339();
        self.save_schedule(ScheduledTask {
            id: String::new(),
            name: format!("/loop {}m", interval_minutes),
            project_id: project_id.to_string(),
            prompt: prompt.to_string(),
            trigger: ScheduleTrigger::SessionLoop {
                session_id: session_id.to_string(),
                interval_minutes: interval_minutes.max(MIN_SCHEDULE_INTERVAL_MINS),
                expires_at,
            },
            provider: None,
            model: None,
            mode: "default".to_string(),
            use_worktree: false,
            enabled: true,
            created_by_ai: false,
            pending_confirmation: false,
            last_run_at: None,
            last_status: None,
            last_error: None,
            run_history: Vec::new(),
        })
    }

    fn is_task_due(task: &ScheduledTask, now: DateTime<Utc>) -> (bool, bool /* expired */) {
        if !task.enabled || task.pending_confirmation {
            return (false, false);
        }
        let last_dt = task
            .last_run_at
            .as_deref()
            .and_then(|s| DateTime::parse_from_rfc3339(s).ok())
            .map(|d| d.with_timezone(&Utc));

        match &task.trigger {
            ScheduleTrigger::Cron { expression } => {
                let Ok(m) = CronMatcher::parse(expression) else {
                    return (false, false);
                };
                if !m.matches(now) {
                    return (false, false);
                }
                // Guard against firing twice in same minute
                let same_minute = last_dt.is_some_and(|l| {
                    l.year() == now.year()
                        && l.month() == now.month()
                        && l.day() == now.day()
                        && l.hour() == now.hour()
                        && l.minute() == now.minute()
                });
                (!same_minute, false)
            }
            ScheduleTrigger::Every { minutes } => {
                let due = match last_dt {
                    None => true,
                    Some(l) => now.signed_duration_since(l).num_minutes() >= (*minutes as i64),
                };
                (due, false)
            }
            ScheduleTrigger::Once { run_at } => {
                if last_dt.is_some() {
                    return (false, true);
                }
                let Ok(target) = DateTime::parse_from_rfc3339(run_at) else {
                    return (false, true);
                };
                (now >= target.with_timezone(&Utc), false)
            }
            ScheduleTrigger::SessionLoop {
                interval_minutes,
                expires_at,
                ..
            } => {
                if let Ok(exp) = DateTime::parse_from_rfc3339(expires_at) {
                    if now >= exp.with_timezone(&Utc) {
                        return (false, true);
                    }
                }
                let due = match last_dt {
                    None => true,
                    Some(l) => now.signed_duration_since(l).num_minutes() >= (*interval_minutes as i64),
                };
                (due, false)
            }
        }
    }

    /// Evaluates one scheduler tick at `now`, handling Sleep/Wake 60s catch-up stabilization,
    /// `MAX_CATCHUP_JOBS_PER_TICK = 3`, `EngineHolds` fail-fast, `/loop` deferral/expiry, and
    /// stale clean-worktree cleanup above 10 runs (`EC-94`).
    pub async fn tick_at(&self, now: DateTime<Utc>) -> TickOutcome {
        let mut outcome = TickOutcome {
            deferred_for_wake_stabilization: false,
            dispatched_ids: Vec::new(),
            held_fail_fast_ids: Vec::new(),
            deferred_running_loop_ids: Vec::new(),
            expired_loop_ids: Vec::new(),
        };

        let due_ids: Vec<String> = {
            let mut st = self.state.lock().unwrap();
            if let Some(prev) = st.last_tick_wall {
                let gap = now.signed_duration_since(prev).num_seconds();
                if gap > SLEEP_GAP_THRESHOLD_SECS {
                    st.wake_stabilize_until = Some(now + chrono::Duration::seconds(WAKE_STABILIZE_SECS));
                }
            }
            st.last_tick_wall = Some(now);

            if let Some(until) = st.wake_stabilize_until {
                if now < until {
                    outcome.deferred_for_wake_stabilization = true;
                    return outcome;
                }
                st.wake_stabilize_until = None;
            }

            let mut due = Vec::new();
            let mut expired = Vec::new();
            for (id, task) in st.schedules.iter_mut() {
                let (is_due, is_exp) = Self::is_task_due(task, now);
                if is_exp {
                    task.enabled = false;
                    expired.push(id.clone());
                } else if is_due {
                    due.push(id.clone());
                }
            }
            outcome.expired_loop_ids = expired;
            due.sort();
            due
        };

        for id in due_ids.into_iter().take(MAX_CATCHUP_JOBS_PER_TICK) {
            let task_opt = { self.state.lock().unwrap().schedules.get(&id).cloned() };
            if let Some(task) = task_opt {
                let target_provider = task.provider.unwrap_or(ProviderId::Antigravity);
                if let Some(hold) = self.active_hold_for(target_provider, now) {
                    let mut st = self.state.lock().unwrap();
                    if let Some(t) = st.schedules.get_mut(&id) {
                        t.last_run_at = Some(now.to_rfc3339());
                        t.last_status = Some("held_fail_fast".to_string());
                        t.last_error = Some(format!(
                            "Engine '{}' held ({}) until {:?}",
                            hold.provider.as_str(),
                            hold.reason,
                            hold.resets_at
                        ));
                        t.run_history.push(ScheduleRunRecord {
                            run_id: format!("srun_{}", self.next_id.fetch_add(1, Ordering::SeqCst)),
                            ran_at: now.to_rfc3339(),
                            session_id: None,
                            status: "held_fail_fast".to_string(),
                            summary: t.last_error.clone().unwrap_or_default(),
                            worktree_path: None,
                            worktree_branch: None,
                            repo_root: None,
                            worktree_cleaned: false,
                        });
                        self.persist_locked(&st);
                    }
                    outcome.held_fail_fast_ids.push(id);
                    continue;
                }

                if let ScheduleTrigger::SessionLoop { ref session_id, .. } = task.trigger {
                    if let Some(summary) = self.sessions.session_summary(session_id) {
                        if matches!(
                            summary.status.as_str(),
                            "running" | "initializing" | "cancelling"
                        ) {
                            outcome.deferred_running_loop_ids.push(id);
                            continue;
                        }
                    }
                }

                let res = self.execute_task_once(&task, now).await;
                if res.is_ok() {
                    outcome.dispatched_ids.push(id);
                }
            }
        }

        outcome
    }

    pub async fn run_now(&self, id: &str) -> Result<ScheduleRunRecord, String> {
        let now = Utc::now();
        let task = self
            .state
            .lock()
            .unwrap()
            .schedules
            .get(id)
            .cloned()
            .ok_or_else(|| format!("Schedule '{}' not found", id))?;
        self.execute_task_once(&task, now).await
    }

    async fn execute_task_once(
        &self,
        task: &ScheduledTask,
        now: DateTime<Utc>,
    ) -> Result<ScheduleRunRecord, String> {
        let run_id = format!("srun_{}", self.next_id.fetch_add(1, Ordering::SeqCst));
        let mut session_id_out = None;
        let mut wt_path_out = None;
        let mut wt_branch_out = None;
        let mut repo_root_out = None;
        let mut status = "dispatched".to_string();
        let summary;
        let mut err_msg = None;

        match &task.trigger {
            ScheduleTrigger::SessionLoop { session_id, .. } => {
                match self
                    .sessions
                    .send_prompt(session_id, task.prompt.clone())
                    .await
                {
                    Ok(()) => {
                        session_id_out = Some(session_id.clone());
                        summary = format!("Sent /loop prompt to {}", session_id);
                    }
                    Err(e) => {
                        status = "failed".to_string();
                        err_msg = Some(e.clone());
                        summary = e;
                    }
                }
            }
            _ => {
                // Standalone task: resolve project & create unattended session (45m deadline latch)
                let cfg_opt = {
                    let cfg = self.sessions.config_snapshot();
                    resolve_project_with_config(&cfg, &task.project_id)
                };
                match cfg_opt {
                    Ok(proj) => {
                        let opts = CreateSessionOptions {
                            provider: task.provider,
                            model: task.model.clone(),
                            mode: Some(task.mode.clone()),
                            use_worktree: task.use_worktree,
                            unattended: true,
                            approval_timeout_override_secs: Some(UNATTENDED_GATE_TIMEOUT_SECS),
                            ..Default::default()
                        };
                        match self
                            .sessions
                            .create_session_with_options(proj, opts)
                            .await
                        {
                            Ok((sess, _, _)) => {
                                session_id_out = Some(sess.id.clone());
                                wt_path_out = sess.worktree_path.clone();
                                wt_branch_out = sess.worktree_branch.clone();
                                repo_root_out = sess.worktree_repo_root.clone();
                                let _ = self
                                    .sessions
                                    .send_prompt(&sess.id, task.prompt.clone())
                                    .await;
                                summary = format!(
                                    "Started scheduled session {} ({})",
                                    sess.id, sess.model
                                );
                            }
                            Err(e) => {
                                status = "failed".to_string();
                                err_msg = Some(e.clone());
                                summary = e;
                            }
                        }
                    }
                    Err(e) => {
                        status = "failed".to_string();
                        err_msg = Some(e.clone());
                        summary = e;
                    }
                }
            }
        }

        let record = ScheduleRunRecord {
            run_id,
            ran_at: now.to_rfc3339(),
            session_id: session_id_out,
            status: status.clone(),
            summary,
            worktree_path: wt_path_out,
            worktree_branch: wt_branch_out,
            repo_root: repo_root_out,
            worktree_cleaned: false,
        };

        let to_prune = {
            let mut st = self.state.lock().unwrap();
            if let Some(t) = st.schedules.get_mut(&task.id) {
                t.last_run_at = Some(now.to_rfc3339());
                t.last_status = Some(status);
                t.last_error = err_msg;
                if matches!(t.trigger, ScheduleTrigger::Once { .. }) {
                    t.enabled = false;
                }
                t.run_history.push(record.clone());
            }
            self.persist_locked(&st);
            st.schedules
                .get(&task.id)
                .map(|t| t.run_history.clone())
                .unwrap_or_default()
        };

        if to_prune.len() > WORKTREE_HISTORY_RETENTION {
            let cleanup_count = to_prune.len() - WORKTREE_HISTORY_RETENTION;
            for (idx, rec) in to_prune.iter().take(cleanup_count).enumerate() {
                if rec.worktree_cleaned {
                    continue;
                }
                if let (Some(ref repo), Some(ref wt)) = (&rec.repo_root, &rec.worktree_path) {
                    let repo_p = PathBuf::from(repo);
                    let wt_p = PathBuf::from(wt);
                    let branch = rec.worktree_branch.clone();
                    let cleaned = tokio::task::spawn_blocking(move || {
                        if is_worktree_clean_and_no_new_commits(&repo_p, &wt_p) {
                            let _ = git_service::remove_worktree(&repo_p, &wt_p, branch.as_deref());
                            true
                        } else {
                            false
                        }
                    })
                    .await
                    .unwrap_or(false);
                    if cleaned {
                        let mut st = self.state.lock().unwrap();
                        if let Some(t) = st.schedules.get_mut(&task.id) {
                            if let Some(entry) = t.run_history.get_mut(idx) {
                                entry.worktree_cleaned = true;
                            }
                        }
                        self.persist_locked(&st);
                    }
                }
            }
        }

        let _ = self.pc_events_tx.send(json!({
            "type": "schedule_run",
            "schedule_id": task.id,
            "record": record,
        }));
        Ok(record)
    }

    pub fn record_run_and_prune_for_test(
        &self,
        schedule_id: &str,
        record: ScheduleRunRecord,
    ) -> usize {
        let mut cleaned_now = 0usize;
        let snapshot = {
            let mut st = self.state.lock().unwrap();
            let Some(t) = st.schedules.get_mut(schedule_id) else {
                return 0;
            };
            t.run_history.push(record);
            t.run_history.clone()
        };
        if snapshot.len() > WORKTREE_HISTORY_RETENTION {
            let cutoff = snapshot.len() - WORKTREE_HISTORY_RETENTION;
            for (idx, rec) in snapshot.iter().take(cutoff).enumerate() {
                if rec.worktree_cleaned {
                    continue;
                }
                if let (Some(ref repo), Some(ref wt)) = (&rec.repo_root, &rec.worktree_path) {
                    let repo_p = PathBuf::from(repo);
                    let wt_p = PathBuf::from(wt);
                    if is_worktree_clean_and_no_new_commits(&repo_p, &wt_p) {
                        let _ = git_service::remove_worktree(
                            &repo_p,
                            &wt_p,
                            rec.worktree_branch.as_deref(),
                        );
                        let mut st = self.state.lock().unwrap();
                        if let Some(t) = st.schedules.get_mut(schedule_id) {
                            if let Some(item) = t.run_history.get_mut(idx) {
                                item.worktree_cleaned = true;
                            }
                        }
                        cleaned_now += 1;
                    }
                }
            }
        }
        cleaned_now
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use gravity_remote_core::config::BridgeConfig;
    use std::sync::RwLock;

    #[tokio::test]
    async fn test_ec94_scheduler_cron_loop_sleep_wake_engine_holds_bypass_safety_and_worktree_cleanup() {
        let cfg = Arc::new(RwLock::new(BridgeConfig::default()));
        let sessions = Arc::new(SessionManager::new_with_persistence(cfg, false));
        let (tx, _) = broadcast::channel(32);
        let tmp = std::env::temp_dir().join(format!("gr_ec94_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();

        let sched = SchedulerEngine::new_in_path(
            Arc::clone(&sessions),
            tx,
            false,
            tmp.join("schedules.json"),
        );

        // 1. Bypass Safety blocks AI schedule in "auto" / "bypass" mode
        let bad_ai = ScheduledTask {
            id: "ai_bad".to_string(),
            name: "Unsafe".to_string(),
            project_id: "p".to_string(),
            prompt: "do".to_string(),
            trigger: ScheduleTrigger::Cron { expression: "*/5 * * * *".to_string() },
            provider: None,
            model: None,
            mode: "auto".to_string(),
            use_worktree: false,
            enabled: true,
            created_by_ai: true,
            pending_confirmation: false,
            last_run_at: None,
            last_status: None,
            last_error: None,
            run_history: Vec::new(),
        };
        assert!(sched.save_schedule(bad_ai).is_err());

        // Safe AI schedule stays pending_confirmation = true and enabled = false until user confirms
        let safe_ai = ScheduledTask {
            id: "ai_safe".to_string(),
            name: "Nightly check".to_string(),
            project_id: "p".to_string(),
            prompt: "check".to_string(),
            trigger: ScheduleTrigger::Cron { expression: "0 2 * * *".to_string() },
            provider: None,
            model: None,
            mode: "default".to_string(),
            use_worktree: false,
            enabled: true,
            created_by_ai: true,
            pending_confirmation: false,
            last_run_at: None,
            last_status: None,
            last_error: None,
            run_history: Vec::new(),
        };
        let saved_ai = sched.save_schedule(safe_ai).unwrap();
        assert!(saved_ai.pending_confirmation);
        assert!(!saved_ai.enabled);

        // 2. Sleep/Wake > 5 min -> defers 60s, then catch-up max 3 jobs/tick + EngineHold fail-fast
        let t0 = Utc::now();
        for i in 1..=5 {
            sched
                .save_schedule(ScheduledTask {
                    id: format!("job_{}", i),
                    name: format!("Job {}", i),
                    project_id: "missing_proj".to_string(),
                    prompt: "echo hi".to_string(),
                    trigger: ScheduleTrigger::Every { minutes: 10 },
                    provider: Some(if i == 1 { ProviderId::ClaudeCode } else { ProviderId::Antigravity }),
                    model: None,
                    mode: "default".to_string(),
                    use_worktree: false,
                    enabled: true,
                    created_by_ai: false,
                    pending_confirmation: false,
                    last_run_at: None,
                    last_status: None,
                    last_error: None,
                    run_history: Vec::new(),
                })
                .unwrap();
        }
        // Record usage_limit hold on ClaudeCode until +30m
        sched.record_engine_hold(
            ProviderId::ClaudeCode,
            "usage_limit",
            Some(t0 + chrono::Duration::minutes(30)),
            t0,
        );

        // Initial tick sets last_tick_wall = t0 (and executes up to 3 jobs)
        let _ = sched.tick_at(t0).await;
        // Now simulate PC sleep for 20 minutes -> wake at t0 + 20m -> must defer for 60s!
        let wake = t0 + chrono::Duration::minutes(20);
        let wake_res = sched.tick_at(wake).await;
        assert!(wake_res.deferred_for_wake_stabilization);
        assert!(wake_res.dispatched_ids.is_empty());

        // Still within 60s stabilization window (+30s)
        let stabilize_mid = wake + chrono::Duration::seconds(30);
        assert!(sched.tick_at(stabilize_mid).await.deferred_for_wake_stabilization);

        // After 60s (+65s), catch-up dispatches at most 3 jobs, failing fast on job_1 (Claude held)
        let after_wake = wake + chrono::Duration::seconds(65);
        let catchup = sched.tick_at(after_wake).await;
        assert!(!catchup.deferred_for_wake_stabilization);
        assert!(catchup.held_fail_fast_ids.contains(&"job_1".to_string()));
        let total_handled = catchup.held_fail_fast_ids.len() + catchup.dispatched_ids.len();
        assert!(total_handled <= MAX_CATCHUP_JOBS_PER_TICK);

        // 3. Clean stale worktree auto-cleanup after >10 runs (preserving summary)
        let repo = tmp.join("repo");
        fs::create_dir_all(&repo).unwrap();
        run_hidden_cmd("git.exe", &["init"], Some(&repo), Duration::from_secs(5)).unwrap();
        run_hidden_cmd("git.exe", &["config", "user.email", "t@e.com"], Some(&repo), Duration::from_secs(5)).unwrap();
        run_hidden_cmd("git.exe", &["config", "user.name", "Tester"], Some(&repo), Duration::from_secs(5)).unwrap();
        fs::write(repo.join("README.md"), "init\n").unwrap();
        run_hidden_cmd("git.exe", &["add", "."], Some(&repo), Duration::from_secs(5)).unwrap();
        run_hidden_cmd("git.exe", &["commit", "-m", "init"], Some(&repo), Duration::from_secs(5)).unwrap();

        let wt = git_service::create_worktree_in_base(
            &repo,
            &tmp.join("wts"),
            "p1",
            "sched_old_wt",
            "antigravity",
            false,
        )
        .unwrap();
        assert!(Path::new(&wt.worktree_path).is_dir());

        sched
            .save_schedule(ScheduledTask {
                id: "wt_prune_job".to_string(),
                name: "WT Prune".to_string(),
                project_id: "p1".to_string(),
                prompt: "p".to_string(),
                trigger: ScheduleTrigger::Cron { expression: "0 0 1 1 *".to_string() },
                provider: None,
                model: None,
                mode: "default".to_string(),
                use_worktree: true,
                enabled: false,
                created_by_ai: false,
                pending_confirmation: false,
                last_run_at: None,
                last_status: None,
                last_error: None,
                run_history: Vec::new(),
            })
            .unwrap();

        // Push 11 runs (run #0 has the clean worktree with 0 new commits)
        for idx in 0..11 {
            let rec = if idx == 0 {
                ScheduleRunRecord {
                    run_id: format!("r{}", idx),
                    ran_at: t0.to_rfc3339(),
                    session_id: None,
                    status: "succeeded".to_string(),
                    summary: "Keep my reply summary".to_string(),
                    worktree_path: Some(wt.worktree_path.clone()),
                    worktree_branch: Some(wt.branch.clone()),
                    repo_root: Some(wt.repo_root.clone()),
                    worktree_cleaned: false,
                }
            } else {
                ScheduleRunRecord {
                    run_id: format!("r{}", idx),
                    ran_at: t0.to_rfc3339(),
                    session_id: None,
                    status: "succeeded".to_string(),
                    summary: "ok".to_string(),
                    worktree_path: None,
                    worktree_branch: None,
                    repo_root: None,
                    worktree_cleaned: false,
                }
            };
            sched.record_run_and_prune_for_test("wt_prune_job", rec);
        }
        assert!(!Path::new(&wt.worktree_path).exists(), "Clean worktree >10 runs must be removed");
        let list = sched.list_schedules();
        let job = list.into_iter().find(|j| j.id == "wt_prune_job").unwrap();
        assert_eq!(job.run_history[0].summary, "Keep my reply summary");
        assert!(job.run_history[0].worktree_cleaned);

        let _ = fs::remove_dir_all(&tmp);
    }

    #[tokio::test]
    async fn test_ec95_unattended_45m_gate_deadline_latch_zero_delay_subsequent_denies() {
        let cfg = Arc::new(RwLock::new(BridgeConfig::default()));
        let sessions = Arc::new(SessionManager::new_with_persistence(cfg, false));
        let sid = sessions.create_test_session(1);
        sessions.set_session_unattended(&sid, true);

        // First gate uses 45m deadline (2700s; our test session override=1s unless cleared, verify on fresh unattended option!)
        assert!(!sessions.is_session_unattended_latched(&sid));
        // Simulate first gate timing out
        assert!(sessions.record_session_gate_timeout(&sid));
        assert!(sessions.is_session_unattended_latched(&sid));

        // Second gate MUST resolve effective timeout to 0 (instant auto-deny, delay = 0)
        assert_eq!(sessions.effective_session_approval_timeout_secs(&sid), Some(0));

        // Also send a prompt triggering approval on latched session and verify instant deny
        let (_replay, mut rx) = sessions.subscribe(&sid, 0).unwrap();
        sessions
            .send_prompt(&sid, "__TRIGGER_APPROVAL__".to_string())
            .await
            .unwrap();
        let resolved_ev = tokio::time::timeout(Duration::from_millis(500), async {
            loop {
                if let Ok(ev) = rx.recv().await {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("approval_resolved") {
                        return ev;
                    }
                }
            }
        })
        .await
        .expect("Subsequent gate must auto-deny with 0 delay (<500ms)");
        assert_eq!(resolved_ev["decision"], "deny");
    }
}
