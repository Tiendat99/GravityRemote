use std::collections::HashMap;
use std::fs::{self, File, OpenOptions};
use std::io::{BufRead, BufReader, Read, Seek, SeekFrom, Write};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use gravity_remote_core::config::timelines_dir;
use gravity_remote_core::win::atomic_write_bytes;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum FileProvenance {
    AgentOnly,
    UserModified,
    Unclassified,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TimelineFileSnapshot {
    pub path: String,
    #[serde(default)]
    pub before_content: Option<String>,
    #[serde(default)]
    pub after_content: Option<String>,
    #[serde(default)]
    pub after_sha256: String,
    #[serde(default = "default_unclassified")]
    pub provenance: FileProvenance,
}

fn default_unclassified() -> FileProvenance {
    FileProvenance::Unclassified
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TimelineEntry {
    pub entry_id: String,
    pub project_id: String,
    pub session_id: String,
    pub turn_index: usize,
    pub timestamp_unix: i64,
    #[serde(default)]
    pub provider: String,
    pub summary: String,
    #[serde(default)]
    pub gloss: String,
    #[serde(default)]
    pub files_touched: Vec<TimelineFileSnapshot>,
    #[serde(default)]
    pub diff_preview: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TimelineIndexEntry {
    pub entry_id: String,
    pub session_id: String,
    pub turn_index: usize,
    pub timestamp_unix: i64,
    pub provider: String,
    pub summary: String,
    pub gloss: String,
    pub files: Vec<String>,
    pub byte_offset: u64,
    pub byte_len: usize,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TurnGlossRecord {
    pub entry_id: String,
    pub session_id: String,
    pub turn_index: usize,
    pub gloss: String,
    pub timestamp_unix: i64,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ProvenanceCheckStatus {
    AgentOnlySafe,
    UserModified,
    Unclassified,
    Diverged,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RewindFileCheck {
    pub path: String,
    pub status: ProvenanceCheckStatus,
    pub recorded_sha256: String,
    pub current_sha256: Option<String>,
    pub safe_to_restore: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RewindPreviewResult {
    pub entry_id: String,
    pub session_id: String,
    pub turn_index: usize,
    pub tier: u8,
    pub has_provenance_conflict: bool,
    pub blocked_files: Vec<RewindFileCheck>,
    pub all_files: Vec<RewindFileCheck>,
    pub summary: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RewindExecuteResult {
    pub entry_id: String,
    pub session_id: String,
    pub turn_index: usize,
    pub tier: u8,
    pub restored_files: Vec<String>,
    pub conversation_rewound: bool,
    pub message: String,
}

#[derive(Debug, Clone)]
pub enum RewindError {
    NotFound(String),
    ProvenanceConflict(Box<RewindPreviewResult>),
    Io(String),
}

pub fn sha256_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(bytes);
    hex::encode(hasher.finalize())
}

fn safe_project_stem(project_id: &str) -> String {
    project_id
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect()
}

pub struct TimelineStore {
    root_dir: PathBuf,
    indices: Mutex<HashMap<String, Vec<TimelineIndexEntry>>>,
}

impl Default for TimelineStore {
    fn default() -> Self {
        Self::new()
    }
}

impl TimelineStore {
    pub fn new() -> Self {
        Self {
            root_dir: timelines_dir(),
            indices: Mutex::new(HashMap::new()),
        }
    }

    pub fn new_in_dir(root_dir: PathBuf) -> Self {
        Self {
            root_dir,
            indices: Mutex::new(HashMap::new()),
        }
    }

    fn jsonl_path(&self, project_id: &str) -> PathBuf {
        self.root_dir
            .join(format!("{}.jsonl", safe_project_stem(project_id)))
    }

    fn gloss_path(&self, project_id: &str) -> PathBuf {
        self.root_dir
            .join(format!("{}.gloss.json", safe_project_stem(project_id)))
    }

    pub fn append_entry(&self, entry: &TimelineEntry) -> Result<TimelineIndexEntry, String> {
        let _ = fs::create_dir_all(&self.root_dir);
        let jpath = self.jsonl_path(&entry.project_id);
        let mut line = serde_json::to_string(entry).map_err(|e| e.to_string())?;
        line.push('\n');
        let bytes = line.as_bytes();

        let mut file = OpenOptions::new()
            .create(true)
            .append(true)
            .open(&jpath)
            .map_err(|e| format!("Failed opening timeline JSONL '{}': {}", jpath.display(), e))?;
        let offset = file
            .seek(SeekFrom::End(0))
            .map_err(|e| format!("Failed seeking timeline end: {}", e))?;
        file.write_all(bytes)
            .map_err(|e| format!("Failed appending timeline entry: {}", e))?;
        file.flush().map_err(|e| e.to_string())?;

        let idx_entry = TimelineIndexEntry {
            entry_id: entry.entry_id.clone(),
            session_id: entry.session_id.clone(),
            turn_index: entry.turn_index,
            timestamp_unix: entry.timestamp_unix,
            provider: entry.provider.clone(),
            summary: entry.summary.clone(),
            gloss: entry.gloss.clone(),
            files: entry.files_touched.iter().map(|f| f.path.clone()).collect(),
            byte_offset: offset,
            byte_len: bytes.len(),
        };

        {
            let mut guard = self.indices.lock().unwrap();
            let list = guard.entry(entry.project_id.clone()).or_default();
            if list.is_empty() && offset > 0 {
                drop(guard);
                self.rebuild_index(&entry.project_id)?;
            } else {
                list.push(idx_entry.clone());
            }
        }

        if !entry.gloss.trim().is_empty() {
            let mut glosses = self.read_gloss_sidecar(&entry.project_id);
            glosses.push(TurnGlossRecord {
                entry_id: entry.entry_id.clone(),
                session_id: entry.session_id.clone(),
                turn_index: entry.turn_index,
                gloss: entry.gloss.clone(),
                timestamp_unix: entry.timestamp_unix,
            });
            if glosses.len() > 2000 {
                let excess = glosses.len() - 2000;
                glosses.drain(0..excess);
            }
            if let Ok(encoded) = serde_json::to_vec_pretty(&glosses) {
                let _ = atomic_write_bytes(&self.gloss_path(&entry.project_id), &encoded);
            }
        }

        Ok(idx_entry)
    }

    pub fn rebuild_index(&self, project_id: &str) -> Result<Vec<TimelineIndexEntry>, String> {
        let jpath = self.jsonl_path(project_id);
        if !jpath.exists() {
            let mut guard = self.indices.lock().unwrap();
            guard.insert(project_id.to_string(), Vec::new());
            return Ok(Vec::new());
        }
        let file = File::open(&jpath).map_err(|e| e.to_string())?;
        let mut reader = BufReader::with_capacity(64 * 1024, file);
        let mut entries = Vec::new();
        let mut offset: u64 = 0;
        let mut buf = Vec::with_capacity(1024);

        #[derive(Deserialize)]
        struct SlimEntry {
            entry_id: String,
            session_id: String,
            turn_index: usize,
            timestamp_unix: i64,
            #[serde(default)]
            provider: String,
            summary: String,
            #[serde(default)]
            gloss: String,
            #[serde(default)]
            files_touched: Vec<SlimFile>,
        }
        #[derive(Deserialize)]
        struct SlimFile {
            path: String,
        }

        loop {
            buf.clear();
            let read_bytes = reader.read_until(b'\n', &mut buf).map_err(|e| e.to_string())?;
            if read_bytes == 0 {
                break;
            }
            let trimmed = buf
                .strip_suffix(b"\n")
                .unwrap_or(&buf)
                .strip_suffix(b"\r")
                .unwrap_or(&buf);
            if !trimmed.is_empty() {
                if let Ok(parsed) = serde_json::from_slice::<SlimEntry>(trimmed) {
                    entries.push(TimelineIndexEntry {
                        entry_id: parsed.entry_id,
                        session_id: parsed.session_id,
                        turn_index: parsed.turn_index,
                        timestamp_unix: parsed.timestamp_unix,
                        provider: parsed.provider,
                        summary: parsed.summary,
                        gloss: parsed.gloss,
                        files: parsed.files_touched.into_iter().map(|f| f.path).collect(),
                        byte_offset: offset,
                        byte_len: read_bytes,
                    });
                }
            }
            offset += read_bytes as u64;
        }

        let mut guard = self.indices.lock().unwrap();
        guard.insert(project_id.to_string(), entries.clone());
        Ok(entries)
    }

    pub fn list_index(&self, project_id: &str) -> Result<Vec<TimelineIndexEntry>, String> {
        {
            let guard = self.indices.lock().unwrap();
            if let Some(cached) = guard.get(project_id) {
                return Ok(cached.clone());
            }
        }
        self.rebuild_index(project_id)
    }

    /// Reads full payload on demand using recorded JSONL `(byte_offset, byte_len)` via `seek + read_exact`.
    pub fn read_entry_by_id(&self, project_id: &str, entry_id: &str) -> Result<TimelineEntry, String> {
        let index = self.list_index(project_id)?;
        let meta = index
            .into_iter()
            .find(|e| e.entry_id == entry_id)
            .ok_or_else(|| format!("Timeline entry '{}' not found", entry_id))?;

        let jpath = self.jsonl_path(project_id);
        let mut file = File::open(&jpath).map_err(|e| e.to_string())?;
        file.seek(SeekFrom::Start(meta.byte_offset))
            .map_err(|e| e.to_string())?;
        let mut raw = vec![0u8; meta.byte_len];
        file.read_exact(&mut raw).map_err(|e| e.to_string())?;
        serde_json::from_slice::<TimelineEntry>(&raw)
            .map_err(|e| format!("Failed parsing timeline entry '{}': {}", entry_id, e))
    }

    pub fn read_gloss_sidecar(&self, project_id: &str) -> Vec<TurnGlossRecord> {
        let path = self.gloss_path(project_id);
        let Ok(raw) = fs::read_to_string(&path) else {
            return Vec::new();
        };
        serde_json::from_str(&raw).unwrap_or_default()
    }

    pub fn prune_older_than_days(&self, project_id: &str, max_age_days: i64, now_unix: i64) -> Result<usize, String> {
        let cutoff = now_unix.saturating_sub(max_age_days.max(1) * 86_400);
        let jpath = self.jsonl_path(project_id);
        if !jpath.exists() {
            return Ok(0);
        }
        let raw = fs::read_to_string(&jpath).map_err(|e| e.to_string())?;
        let mut kept_lines = String::new();
        let mut removed = 0usize;
        for line in raw.lines() {
            let trimmed = line.trim();
            if trimmed.is_empty() {
                continue;
            }
            if let Ok(v) = serde_json::from_str::<serde_json::Value>(trimmed) {
                let ts = v.get("timestamp_unix").and_then(|x| x.as_i64()).unwrap_or(now_unix);
                if ts >= cutoff {
                    kept_lines.push_str(trimmed);
                    kept_lines.push('\n');
                } else {
                    removed += 1;
                }
            }
        }
        if removed > 0 {
            atomic_write_bytes(&jpath, kept_lines.as_bytes())?;
            let glosses: Vec<TurnGlossRecord> = self
                .read_gloss_sidecar(project_id)
                .into_iter()
                .filter(|g| g.timestamp_unix >= cutoff)
                .collect();
            if let Ok(encoded) = serde_json::to_vec_pretty(&glosses) {
                let _ = atomic_write_bytes(&self.gloss_path(project_id), &encoded);
            }
            let _ = self.rebuild_index(project_id)?;
        }
        Ok(removed)
    }

    pub fn preview_rewind(
        &self,
        project_root: &Path,
        project_id: &str,
        entry_id: &str,
        tier: u8,
    ) -> Result<RewindPreviewResult, RewindError> {
        let entry = self
            .read_entry_by_id(project_id, entry_id)
            .map_err(RewindError::NotFound)?;

        let mut all_files = Vec::with_capacity(entry.files_touched.len());
        let mut blocked_files = Vec::new();

        for snap in &entry.files_touched {
            let disk_path = project_root.join(&snap.path);
            let current_sha = fs::read(&disk_path).ok().map(|b| sha256_hex(&b));
            let status = match snap.provenance {
                FileProvenance::UserModified => ProvenanceCheckStatus::UserModified,
                FileProvenance::Unclassified => ProvenanceCheckStatus::Unclassified,
                FileProvenance::AgentOnly => {
                    let expected = snap.after_sha256.trim();
                    if !expected.is_empty() && current_sha.as_deref() != Some(expected) {
                        ProvenanceCheckStatus::Diverged
                    } else {
                        ProvenanceCheckStatus::AgentOnlySafe
                    }
                }
            };
            let safe = status == ProvenanceCheckStatus::AgentOnlySafe;
            let item = RewindFileCheck {
                path: snap.path.clone(),
                status,
                recorded_sha256: snap.after_sha256.clone(),
                current_sha256: current_sha,
                safe_to_restore: safe,
            };
            if tier >= 2 && !safe {
                blocked_files.push(item.clone());
            }
            all_files.push(item);
        }

        let has_conflict = tier >= 2 && !blocked_files.is_empty();
        Ok(RewindPreviewResult {
            entry_id: entry.entry_id,
            session_id: entry.session_id,
            turn_index: entry.turn_index,
            tier,
            has_provenance_conflict: has_conflict,
            blocked_files,
            all_files,
            summary: entry.summary,
        })
    }

    /// Executes Two-Tier Rewind while enforcing FR-34 Provenance Gate (`409` on unclassified/diverged files unless `force_overwrite = true`).
    pub fn execute_rewind(
        &self,
        project_root: &Path,
        project_id: &str,
        entry_id: &str,
        tier: u8,
        force_overwrite: bool,
    ) -> Result<RewindExecuteResult, RewindError> {
        let preview = self.preview_rewind(project_root, project_id, entry_id, tier)?;
        if tier >= 2 && preview.has_provenance_conflict && !force_overwrite {
            return Err(RewindError::ProvenanceConflict(Box::new(preview)));
        }

        let entry = self
            .read_entry_by_id(project_id, entry_id)
            .map_err(RewindError::NotFound)?;

        let mut restored_files = Vec::new();
        if tier >= 2 {
            for snap in &entry.files_touched {
                let target = project_root.join(&snap.path);
                if snap.path.contains("..") || Path::new(&snap.path).is_absolute() {
                    return Err(RewindError::Io(format!("Refusing unsafe rewind path '{}'", snap.path)));
                }
                match &snap.before_content {
                    Some(prev) => {
                        atomic_write_bytes(&target, prev.as_bytes()).map_err(RewindError::Io)?;
                        restored_files.push(snap.path.clone());
                    }
                    None => {
                        if target.exists() {
                            fs::remove_file(&target).map_err(|e| RewindError::Io(e.to_string()))?;
                            restored_files.push(snap.path.clone());
                        }
                    }
                }
            }
        }

        Ok(RewindExecuteResult {
            entry_id: entry.entry_id,
            session_id: entry.session_id,
            turn_index: entry.turn_index,
            tier,
            restored_files,
            conversation_rewound: true,
            message: if tier >= 2 {
                format!("Tier 2 rewind restored conversation + {} file(s)", entry.files_touched.len())
            } else {
                "Tier 1 rewind restored conversation only (files untouched)".to_string()
            },
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;

    #[test]
    fn test_ec90_timeline_index_500_turns_seek_prune_and_fr34_gate() {
        let root = std::env::temp_dir().join(format!("gr_timeline_ec90_{}", std::process::id()));
        let _ = fs::remove_dir_all(&root);
        let proj_dir = root.join("proj");
        fs::create_dir_all(&proj_dir).unwrap();
        let store = TimelineStore::new_in_dir(root.join("timelines"));

        let now = 1_780_000_000i64;
        // 1. Append 500 entries (1 old >30d entry + 499 recent entries)
        for i in 0..500usize {
            let ts = if i == 0 { now - 35 * 86_400 } else { now - (500 - i as i64) };
            let f_rel = format!("src/file_{}.rs", i % 5);
            let after_txt = format!("// version {}\npub fn f() -> usize {{ {} }}\n", i, i);
            let e = TimelineEntry {
                entry_id: format!("tl_{:04}", i),
                project_id: "proj_ec90".to_string(),
                session_id: "sess_1".to_string(),
                turn_index: i,
                timestamp_unix: ts,
                provider: "antigravity".to_string(),
                summary: format!("Turn {} update", i),
                gloss: format!("Updated {}", f_rel),
                files_touched: vec![TimelineFileSnapshot {
                    path: f_rel,
                    before_content: Some("// prev\n".to_string()),
                    after_content: Some(after_txt.clone()),
                    after_sha256: sha256_hex(after_txt.as_bytes()),
                    provenance: FileProvenance::AgentOnly,
                }],
                diff_preview: "@@ -1 +1 @@".to_string(),
            };
            store.append_entry(&e).unwrap();
        }

        // Clear cache and measure byte-offset index rebuild for 500 turns
        let cold_store = TimelineStore::new_in_dir(root.join("timelines"));
        let t0 = Instant::now();
        let idx = cold_store.rebuild_index("proj_ec90").unwrap();
        let elapsed = t0.elapsed();
        assert_eq!(idx.len(), 500);
        assert!(elapsed.as_millis() < 250, "Index rebuild unexpectedly slow: {:?}", elapsed);

        // On-demand seek + read_exact fetch
        let fetched = cold_store.read_entry_by_id("proj_ec90", "tl_0420").unwrap();
        assert_eq!(fetched.turn_index, 420);
        assert_eq!(cold_store.read_gloss_sidecar("proj_ec90").len(), 500);

        // Atomic 30-day prune drops the 35-day-old entry cleanly
        let pruned = cold_store.prune_older_than_days("proj_ec90", 30, now).unwrap();
        assert_eq!(pruned, 1);
        assert_eq!(cold_store.list_index("proj_ec90").unwrap().len(), 499);

        // FR-34 Provenance Gate: test safe restore vs diverged conflict
        let safe_file = proj_dir.join("src").join("agent_file.rs");
        fs::create_dir_all(safe_file.parent().unwrap()).unwrap();
        let agent_after = "pub fn v2() { /* agent */ }\n";
        fs::write(&safe_file, agent_after).unwrap();
        cold_store
            .append_entry(&TimelineEntry {
                entry_id: "tl_safe".to_string(),
                project_id: "proj_ec90".to_string(),
                session_id: "sess_1".to_string(),
                turn_index: 500,
                timestamp_unix: now,
                provider: "claude_code".to_string(),
                summary: "Safe edit".to_string(),
                gloss: "Agent edited agent_file.rs".to_string(),
                files_touched: vec![TimelineFileSnapshot {
                    path: "src/agent_file.rs".to_string(),
                    before_content: Some("pub fn v1() {}\n".to_string()),
                    after_content: Some(agent_after.to_string()),
                    after_sha256: sha256_hex(agent_after.as_bytes()),
                    provenance: FileProvenance::AgentOnly,
                }],
                diff_preview: String::new(),
            })
            .unwrap();

        // Now simulate external user edit diverging the SHA-256 on disk
        fs::write(&safe_file, "pub fn user_edited_directly() {}\n").unwrap();

        // Tier 1 conversation-only always succeeds
        let t1 = cold_store
            .execute_rewind(&proj_dir, "proj_ec90", "tl_safe", 1, false)
            .unwrap();
        assert_eq!(t1.tier, 1);
        assert!(t1.restored_files.is_empty());

        // Tier 2 without force must fail with ProvenanceConflict (HTTP 409 semantics)
        let err = cold_store
            .execute_rewind(&proj_dir, "proj_ec90", "tl_safe", 2, false)
            .unwrap_err();
        match err {
            RewindError::ProvenanceConflict(prev) => {
                assert!(prev.has_provenance_conflict);
                assert_eq!(prev.blocked_files.len(), 1);
                assert_eq!(prev.blocked_files[0].status, ProvenanceCheckStatus::Diverged);
            }
            other => panic!("Expected ProvenanceConflict, got {:?}", other),
        }

        // Unclassified file also blocked by Tier 2 without force
        cold_store
            .append_entry(&TimelineEntry {
                entry_id: "tl_unclass".to_string(),
                project_id: "proj_ec90".to_string(),
                session_id: "sess_1".to_string(),
                turn_index: 501,
                timestamp_unix: now + 1,
                provider: "codex".to_string(),
                summary: "Unclassified edit".to_string(),
                gloss: String::new(),
                files_touched: vec![TimelineFileSnapshot {
                    path: "src/agent_file.rs".to_string(),
                    before_content: Some("pub fn v1() {}\n".to_string()),
                    after_content: None,
                    after_sha256: String::new(),
                    provenance: FileProvenance::Unclassified,
                }],
                diff_preview: String::new(),
            })
            .unwrap();
        assert!(matches!(
            cold_store.execute_rewind(&proj_dir, "proj_ec90", "tl_unclass", 2, false),
            Err(RewindError::ProvenanceConflict(_))
        ));

        // Explicit force_overwrite restores Tier 2
        let forced = cold_store
            .execute_rewind(&proj_dir, "proj_ec90", "tl_safe", 2, true)
            .unwrap();
        assert_eq!(forced.restored_files, vec!["src/agent_file.rs".to_string()]);
        assert_eq!(fs::read_to_string(&safe_file).unwrap(), "pub fn v1() {}\n");

        let _ = fs::remove_dir_all(&root);
    }
}
