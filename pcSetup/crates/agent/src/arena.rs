use std::collections::HashMap;
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};

use chrono::Utc;
use serde::{Deserialize, Serialize};
use serde_json::json;
use tokio::sync::broadcast;

use gravity_remote_core::config::ProjectInfo;
use gravity_remote_core::providers::ProviderId;

use crate::git_service;
use crate::session_manager::{CreateSessionOptions, SessionManager};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArenaContender {
    pub provider: String,
    pub display_name: String,
    pub session_id: String,
    #[serde(default)]
    pub worktree_path: Option<String>,
    #[serde(default)]
    pub branch: Option<String>,
    #[serde(default)]
    pub repo_root: Option<String>,
    pub status: String, // "running" | "idle" | "error" | "merged" | "pruned"
    pub started_at_ms: i64,
    pub elapsed_ms: i64,
    pub files_changed: usize,
    pub insertions: usize,
    pub deletions: usize,
    pub merge_clean: Option<bool>,
    #[serde(default)]
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArenaRun {
    pub id: String,
    pub project_id: String,
    pub project_name: String,
    pub prompt: String,
    pub status: String, // "running" | "ready" | "picked" | "cancelled"
    pub created_at_ms: i64,
    #[serde(default)]
    pub winner_session_id: Option<String>,
    #[serde(default)]
    pub winner_provider: Option<String>,
    pub contenders: Vec<ArenaContender>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArenaPickResult {
    pub arena_id: String,
    pub winner_session_id: String,
    pub winner_provider: String,
    pub merged: bool,
    pub has_conflicts: bool,
    pub conflict_files: Vec<String>,
    pub pruned_losers: Vec<String>,
    pub message: String,
}

/// Counts `(insertions, deletions)` from unified diff text safely without extra subprocesses.
pub fn count_diff_line_stats(diff_text: &str) -> (usize, usize) {
    let mut ins = 0usize;
    let mut del = 0usize;
    for line in diff_text.lines() {
        if line.starts_with("+++") || line.starts_with("---") {
            continue;
        }
        if line.starts_with('+') {
            ins += 1;
        } else if line.starts_with('-') {
            del += 1;
        }
    }
    (ins, del)
}

/// Validates and deduplicates Arena contender providers (minimum 2, maximum 3).
pub fn validate_arena_providers(raw: &[ProviderId]) -> Result<Vec<ProviderId>, String> {
    let mut unique = Vec::new();
    for p in raw {
        if !unique.contains(p) {
            unique.push(*p);
        }
    }
    if unique.len() < 2 {
        return Err("Arena requires at least 2 distinct AI CLI providers".to_string());
    }
    if unique.len() > 3 {
        unique.truncate(3);
    }
    Ok(unique)
}

const MAX_STORED_ARENA_RUNS: usize = 32;

/// Evicts oldest terminal (`picked` / `cancelled`) runs when the map exceeds `MAX_STORED_ARENA_RUNS`.
fn prune_old_runs(map: &mut HashMap<String, ArenaRun>) {
    if map.len() <= MAX_STORED_ARENA_RUNS {
        return;
    }
    let mut terminal: Vec<(String, i64)> = map
        .iter()
        .filter(|(_, r)| r.status == "picked" || r.status == "cancelled")
        .map(|(k, r)| (k.clone(), r.created_at_ms))
        .collect();
    terminal.sort_by_key(|(_, ts)| *ts);
    let to_remove = map.len().saturating_sub(MAX_STORED_ARENA_RUNS);
    for (id, _) in terminal.into_iter().take(to_remove) {
        map.remove(&id);
    }
}

/// Multi-CLI Worktree Arena Manager (Sprint 32 · EC-131..EC-133).
/// Runs 1 prompt concurrently across 2–3 distinct AI CLIs in isolated Git worktrees,
/// compares diff/status metrics, dry-run merges the winner, and prunes losing worktrees.
pub struct ArenaManager {
    runs: Mutex<HashMap<String, ArenaRun>>,
    op_lock: tokio::sync::Mutex<()>,
    next_id: AtomicU64,
    pc_tx: broadcast::Sender<serde_json::Value>,
}

impl ArenaManager {
    pub fn new(pc_tx: broadcast::Sender<serde_json::Value>) -> Self {
        Self {
            runs: Mutex::new(HashMap::new()),
            op_lock: tokio::sync::Mutex::new(()),
            next_id: AtomicU64::new(1),
            pc_tx,
        }
    }

    pub fn list(&self) -> Vec<ArenaRun> {
        let mut items: Vec<ArenaRun> = self.runs.lock().unwrap().values().cloned().collect();
        items.sort_by(|a, b| b.created_at_ms.cmp(&a.created_at_ms));
        items
    }

    pub fn get_raw(&self, arena_id: &str) -> Option<ArenaRun> {
        self.runs.lock().unwrap().get(arena_id).cloned()
    }

    pub async fn start_arena(
        &self,
        sessions: &Arc<SessionManager>,
        project: ProjectInfo,
        prompt: String,
        providers: Vec<ProviderId>,
        carry_changes: bool,
    ) -> Result<ArenaRun, String> {
        let _guard = self.op_lock.lock().await;
        let clean_prompt = prompt.trim().to_string();
        if clean_prompt.is_empty() {
            return Err("Arena prompt cannot be empty".to_string());
        }
        if carry_changes {
            return Err(
                "Please commit or stash uncommitted changes before running multiple AI CLIs in parallel"
                    .to_string(),
            );
        }
        let chosen = validate_arena_providers(&providers)?;
        let now_ms = Utc::now().timestamp_millis();
        let seq = self.next_id.fetch_add(1, Ordering::SeqCst);
        let arena_id = format!("arena_{}_{}", now_ms, seq);

        let mut contenders = Vec::new();
        for pid in chosen {
            let started_at_ms = Utc::now().timestamp_millis();
            let opts = CreateSessionOptions {
                provider: Some(pid),
                model: None,
                mode: Some("accept-edits".to_string()),
                reasoning_effort: None,
                use_worktree: true,
                carry_changes: false,
                worktree_from_session_id: None,
                parent_session_id: None,
                nesting_depth: 0,
                unattended: false,
                approval_timeout_override_secs: None,
            };
            match sessions.create_session_with_options(project.clone(), opts).await {
                Ok((summary, _seeded, _carried)) => {
                    let wt = sessions.session_worktree_meta(&summary.id);
                    let send_err = sessions
                        .send_prompt(&summary.id, clean_prompt.clone())
                        .await
                        .err();
                    if send_err.is_some() {
                        let _ = sessions.stop_session_process(&summary.id).await;
                        let _ = sessions.remove_session_worktree(&summary.id).await;
                    }
                    contenders.push(ArenaContender {
                        provider: pid.as_str().to_string(),
                        display_name: pid.display_name().to_string(),
                        session_id: if send_err.is_some() {
                            String::new()
                        } else {
                            summary.id
                        },
                        worktree_path: if send_err.is_some() {
                            None
                        } else {
                            wt.as_ref().map(|m| m.worktree_path.clone())
                        },
                        branch: if send_err.is_some() {
                            None
                        } else {
                            wt.as_ref().map(|m| m.branch.clone())
                        },
                        repo_root: if send_err.is_some() {
                            None
                        } else {
                            wt.as_ref().map(|m| m.repo_root.clone())
                        },
                        status: if send_err.is_some() {
                            "error".to_string()
                        } else {
                            "running".to_string()
                        },
                        started_at_ms,
                        elapsed_ms: 0,
                        files_changed: 0,
                        insertions: 0,
                        deletions: 0,
                        merge_clean: None,
                        error: send_err,
                    });
                }
                Err(e) => {
                    contenders.push(ArenaContender {
                        provider: pid.as_str().to_string(),
                        display_name: pid.display_name().to_string(),
                        session_id: String::new(),
                        worktree_path: None,
                        branch: None,
                        repo_root: None,
                        status: "error".to_string(),
                        started_at_ms,
                        elapsed_ms: 0,
                        files_changed: 0,
                        insertions: 0,
                        deletions: 0,
                        merge_clean: None,
                        error: Some(e),
                    });
                }
            }
        }

        if contenders.iter().all(|c| c.session_id.is_empty()) {
            return Err("Failed to launch any Arena contender worktree session".to_string());
        }

        let run = ArenaRun {
            id: arena_id.clone(),
            project_id: project.id,
            project_name: project.name,
            prompt: clean_prompt,
            status: "running".to_string(),
            created_at_ms: now_ms,
            winner_session_id: None,
            winner_provider: None,
            contenders,
        };
        {
            let mut map = self.runs.lock().unwrap();
            map.insert(arena_id, run.clone());
            prune_old_runs(&mut map);
        }
        let _ = self.pc_tx.send(json!({
            "type": "arena_updated",
            "arena": run,
        }));
        Ok(run)
    }

    pub async fn refresh_arena(
        &self,
        sessions: &Arc<SessionManager>,
        arena_id: &str,
    ) -> Option<ArenaRun> {
        let _guard = self.op_lock.lock().await;
        let mut run = self.get_raw(arena_id)?;
        if run.status == "picked" || run.status == "cancelled" {
            return Some(run);
        }
        let session_map: HashMap<String, String> = sessions
            .list_sessions()
            .into_iter()
            .map(|s| (s.id, s.status))
            .collect();
        let now_ms = Utc::now().timestamp_millis();
        let mut any_running = false;

        for c in &mut run.contenders {
            if c.status == "merged" || c.status == "pruned" || c.status == "error" || c.session_id.is_empty() {
                continue;
            }
            if let Some(st) = session_map.get(&c.session_id) {
                c.status = st.clone();
            }
            if c.status == "running" {
                any_running = true;
                c.elapsed_ms = (now_ms - c.started_at_ms).max(0);
            } else if c.elapsed_ms == 0 {
                c.elapsed_ms = (now_ms - c.started_at_ms).max(0);
            }

            if let (Some(wt_path), Some(repo_root), Some(branch)) = (
                c.worktree_path.clone(),
                c.repo_root.clone(),
                c.branch.clone(),
            ) {
                let stats = tokio::task::spawn_blocking(move || {
                    let diff = git_service::get_project_diff_scoped(Path::new(&wt_path), None, 200_000);
                    let (ins, del) = count_diff_line_stats(&diff.diff_text);
                    let dry = git_service::merge_worktree(Path::new(&repo_root), &branch, true).ok();
                    (diff.files.len(), ins, del, dry.map(|d| !d.has_conflicts))
                })
                .await
                .ok();
                if let Some((files, ins, del, clean)) = stats {
                    c.files_changed = files;
                    c.insertions = ins;
                    c.deletions = del;
                    c.merge_clean = clean;
                }
            }
        }

        // Re-check terminal state before writing back so stale snapshots never resurrect a finished arena.
        {
            let mut map = self.runs.lock().unwrap();
            if let Some(latest) = map.get(arena_id) {
                if latest.status == "picked" || latest.status == "cancelled" {
                    return Some(latest.clone());
                }
            }
            run.status = if any_running { "running" } else { "ready" }.to_string();
            map.insert(arena_id.to_string(), run.clone());
        }
        Some(run)
    }

    pub async fn pick_winner(
        &self,
        sessions: &Arc<SessionManager>,
        arena_id: &str,
        winner_session_id: &str,
        dry_run_only: bool,
    ) -> Result<ArenaPickResult, String> {
        let _guard = self.op_lock.lock().await;
        let trimmed_winner = winner_session_id.trim();
        if trimmed_winner.is_empty() {
            return Err("Winner contender ID cannot be empty".to_string());
        }
        let mut run = self
            .get_raw(arena_id)
            .ok_or_else(|| "Arena not found".to_string())?;
        if run.status == "picked" || run.status == "cancelled" {
            return Err(format!("Arena is already {}", run.status));
        }
        let winner = run
            .contenders
            .iter()
            .find(|c| {
                !c.session_id.is_empty()
                    && c.status != "pruned"
                    && (c.session_id == trimmed_winner || c.provider == trimmed_winner)
            })
            .cloned()
            .ok_or_else(|| "Winner contender not found in arena".to_string())?;
        let (Some(repo_root), Some(branch), Some(wt_path)) = (
            winner.repo_root.clone(),
            winner.branch.clone(),
            winner.worktree_path.clone(),
        ) else {
            return Err("Winner contender has no isolated worktree branch".to_string());
        };

        let facts = tokio::task::spawn_blocking({
            let r = repo_root.clone();
            let w = wt_path.clone();
            let b = branch.clone();
            move || git_service::inspect_worktree_facts(Path::new(&r), Path::new(&w), &b, None, 0)
        })
        .await
        .map_err(|e| e.to_string())?;
        if !dry_run_only && (facts.uncommitted_files > 0 || facts.untracked_files > 0) {
            return Err(
                "Winning contender still has uncommitted changes — commit them in that session before merging"
                    .to_string(),
            );
        }

        let merge_res = tokio::task::spawn_blocking({
            let r = repo_root.clone();
            let b = branch.clone();
            move || git_service::merge_worktree(Path::new(&r), &b, dry_run_only)
        })
        .await
        .map_err(|e| e.to_string())??;

        let mut pruned_losers = Vec::new();
        if !dry_run_only && merge_res.merged {
            let losers: Vec<String> = run
                .contenders
                .iter()
                .filter(|c| c.session_id != winner.session_id && !c.session_id.is_empty())
                .map(|c| c.session_id.clone())
                .collect();
            for loser_id in losers {
                let _ = sessions.stop_session_process(&loser_id).await;
                if sessions.remove_session_worktree(&loser_id).await.is_ok() {
                    pruned_losers.push(loser_id.clone());
                }
                if let Some(c) = run.contenders.iter_mut().find(|c| c.session_id == loser_id) {
                    c.status = "pruned".to_string();
                }
            }
            if let Some(c) = run
                .contenders
                .iter_mut()
                .find(|c| c.session_id == winner.session_id)
            {
                c.status = "merged".to_string();
            }
            run.status = "picked".to_string();
            run.winner_session_id = Some(winner.session_id.clone());
            run.winner_provider = Some(winner.provider.clone());
            {
                let mut map = self.runs.lock().unwrap();
                map.insert(arena_id.to_string(), run.clone());
                prune_old_runs(&mut map);
            }
            let _ = self.pc_tx.send(json!({
                "type": "project_git_updated",
                "session_id": winner.session_id,
                "branch": branch,
                "merged": true,
            }));
            let _ = self.pc_tx.send(json!({
                "type": "arena_updated",
                "arena": run,
            }));
        }

        Ok(ArenaPickResult {
            arena_id: arena_id.to_string(),
            winner_session_id: winner.session_id,
            winner_provider: winner.provider,
            merged: merge_res.merged,
            has_conflicts: merge_res.has_conflicts,
            conflict_files: merge_res.conflict_files,
            pruned_losers,
            message: merge_res.message,
        })
    }

    pub async fn cancel_and_cleanup(
        &self,
        sessions: &Arc<SessionManager>,
        arena_id: &str,
    ) -> Result<ArenaRun, String> {
        let _guard = self.op_lock.lock().await;
        let mut run = self
            .get_raw(arena_id)
            .ok_or_else(|| "Arena not found".to_string())?;
        for c in &mut run.contenders {
            if !c.session_id.is_empty() && c.status != "merged" && c.status != "pruned" {
                let _ = sessions.stop_session_process(&c.session_id).await;
                let _ = sessions.remove_session_worktree(&c.session_id).await;
                c.status = "pruned".to_string();
            }
        }
        run.status = "cancelled".to_string();
        {
            let mut map = self.runs.lock().unwrap();
            map.insert(arena_id.to_string(), run.clone());
            prune_old_runs(&mut map);
        }
        let _ = self.pc_tx.send(json!({
            "type": "arena_updated",
            "arena": run,
        }));
        Ok(run)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec131_arena_validation_and_diff_stats() {
        assert!(validate_arena_providers(&[ProviderId::ClaudeCode]).is_err());
        assert!(validate_arena_providers(&[ProviderId::ClaudeCode, ProviderId::ClaudeCode]).is_err());
        let dedup = validate_arena_providers(&[
            ProviderId::ClaudeCode,
            ProviderId::Codex,
            ProviderId::ClaudeCode,
            ProviderId::Antigravity,
        ])
        .unwrap();
        assert_eq!(
            dedup,
            vec![
                ProviderId::ClaudeCode,
                ProviderId::Codex,
                ProviderId::Antigravity
            ]
        );

        let sample_diff = "--- a/src/lib.rs\n+++ b/src/lib.rs\n+pub fn hi() {}\n+let x = 1;\n-old();\n context\n";
        assert_eq!(count_diff_line_stats(sample_diff), (2, 1));
    }

    #[test]
    fn test_prune_old_runs_evicts_oldest_terminal_only() {
        let mut map = HashMap::new();
        for i in 0..(MAX_STORED_ARENA_RUNS + 3) {
            let status = if i == 0 { "running" } else { "picked" };
            let id = format!("arena_{}", i);
            map.insert(
                id.clone(),
                ArenaRun {
                    id,
                    project_id: "p1".to_string(),
                    project_name: "demo".to_string(),
                    prompt: "test".to_string(),
                    status: status.to_string(),
                    created_at_ms: i as i64,
                    winner_session_id: None,
                    winner_provider: None,
                    contenders: Vec::new(),
                },
            );
        }
        prune_old_runs(&mut map);
        assert_eq!(map.len(), MAX_STORED_ARENA_RUNS);
        assert!(map.contains_key("arena_0"));
        assert!(!map.contains_key("arena_1"));
        assert!(!map.contains_key("arena_2"));
        assert!(!map.contains_key("arena_3"));
        assert!(map.contains_key("arena_4"));
    }
}
