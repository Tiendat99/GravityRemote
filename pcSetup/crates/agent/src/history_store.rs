use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

use gravity_remote_core::acp::load_session_jsonl_events;
use gravity_remote_core::config::{history_index_db_path, sessions_dir};
use gravity_remote_core::providers::claude::{
    find_claude_jsonl_path, load_claude_jsonl_messages_from_path,
};
use gravity_remote_core::providers::codex::{
    find_codex_rollout_path, load_codex_jsonl_messages_from_path,
};
use gravity_remote_core::providers::ProviderId;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CanonicalConversationRecord {
    pub canonical_id: String,
    pub provider: ProviderId,
    pub native_session_id: Option<String>,
    pub cwd: String,
    pub project_id: String,
    pub title: String,
    pub access_mode: String,
    pub updated_at: String,
    pub last_event_seq: u64,
    pub source: String,
    pub source_path: Option<String>,
    pub parent_canonical_id: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct PaginatedMessages {
    pub total_events: usize,
    pub has_more: bool,
    pub oldest_seq: Option<u64>,
    pub newest_seq: Option<u64>,
    pub events: Vec<Value>,
}

pub struct HistoryStore {
    conn: Mutex<Connection>,
}

impl HistoryStore {
    pub fn new(persist: bool) -> Result<Self, String> {
        if persist {
            let db_path = history_index_db_path();
            if let Some(parent) = db_path.parent() {
                fs::create_dir_all(parent)
                    .map_err(|e| format!("Failed creating history DB dir: {}", e))?;
            }
            Self::open_at(Some(&db_path))
        } else {
            Self::open_at(None)
        }
    }

    pub fn open_at(path: Option<&Path>) -> Result<Self, String> {
        let conn = match path {
            Some(p) => Connection::open(p)
                .map_err(|e| format!("Failed opening history_index.db: {}", e))?,
            None => Connection::open_in_memory()
                .map_err(|e| format!("Failed opening in-memory history DB: {}", e))?,
        };
        conn.execute_batch(
            "PRAGMA journal_mode=WAL;
             PRAGMA synchronous=NORMAL;
             CREATE TABLE IF NOT EXISTS conversations (
               canonical_id TEXT PRIMARY KEY,
               provider TEXT NOT NULL,
               native_session_id TEXT,
               cwd TEXT NOT NULL,
               project_id TEXT NOT NULL,
               title TEXT NOT NULL,
               access_mode TEXT NOT NULL,
               updated_at TEXT NOT NULL,
               last_event_seq INTEGER NOT NULL DEFAULT 0,
               source TEXT NOT NULL,
               source_path TEXT,
               parent_canonical_id TEXT
             );
             CREATE TABLE IF NOT EXISTS session_aliases (
               alias_id TEXT PRIMARY KEY,
               canonical_id TEXT NOT NULL
             );
             CREATE INDEX IF NOT EXISTS idx_conv_native ON conversations(native_session_id);
             CREATE INDEX IF NOT EXISTS idx_alias_canon ON session_aliases(canonical_id);",
        )
        .map_err(|e| format!("Failed initializing history_index.db schema: {}", e))?;

        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn resolve_canonical_id(&self, id: &str) -> String {
        let trimmed = id.trim();
        if trimmed.is_empty() {
            return String::new();
        }
        let Ok(conn) = self.conn.lock() else {
            return trimmed.to_string();
        };
        if let Ok(Some(canon)) = conn
            .query_row(
                "SELECT canonical_id FROM session_aliases WHERE alias_id = ?1 LIMIT 1",
                params![trimmed],
                |r| r.get::<_, String>(0),
            )
            .optional()
        {
            return canon;
        }
        if let Ok(Some(canon)) = conn
            .query_row(
                "SELECT canonical_id FROM conversations WHERE canonical_id = ?1 OR native_session_id = ?1 LIMIT 1",
                params![trimmed],
                |r| r.get::<_, String>(0),
            )
            .optional()
        {
            return canon;
        }
        trimmed.to_string()
    }

    pub fn register_alias(&self, alias_id: &str, canonical_id: &str) {
        let a = alias_id.trim();
        let c = canonical_id.trim();
        if a.is_empty() || c.is_empty() || a == c {
            return;
        }
        if let Ok(conn) = self.conn.lock() {
            let _ = conn.execute(
                "INSERT OR REPLACE INTO session_aliases (alias_id, canonical_id) VALUES (?1, ?2)",
                params![a, c],
            );
        }
    }

    pub fn upsert_conversation(&self, rec: &CanonicalConversationRecord) {
        let Ok(conn) = self.conn.lock() else {
            return;
        };
        let _ = conn.execute(
            "INSERT INTO conversations (
                canonical_id, provider, native_session_id, cwd, project_id,
                title, access_mode, updated_at, last_event_seq, source, source_path, parent_canonical_id
             ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)
             ON CONFLICT(canonical_id) DO UPDATE SET
                provider = excluded.provider,
                native_session_id = COALESCE(excluded.native_session_id, conversations.native_session_id),
                cwd = CASE WHEN excluded.cwd != '' THEN excluded.cwd ELSE conversations.cwd END,
                project_id = CASE WHEN excluded.project_id != '' THEN excluded.project_id ELSE conversations.project_id END,
                title = CASE WHEN excluded.title != '' THEN excluded.title ELSE conversations.title END,
                access_mode = excluded.access_mode,
                updated_at = excluded.updated_at,
                last_event_seq = MAX(conversations.last_event_seq, excluded.last_event_seq),
                source = excluded.source,
                source_path = COALESCE(excluded.source_path, conversations.source_path),
                parent_canonical_id = COALESCE(excluded.parent_canonical_id, conversations.parent_canonical_id)",
            params![
                rec.canonical_id,
                rec.provider.as_str(),
                rec.native_session_id,
                rec.cwd,
                rec.project_id,
                rec.title,
                rec.access_mode,
                rec.updated_at,
                rec.last_event_seq as i64,
                rec.source,
                rec.source_path,
                rec.parent_canonical_id,
            ],
        );
        if let Some(ref native_id) = rec.native_session_id {
            if !native_id.trim().is_empty() && native_id != &rec.canonical_id {
                let _ = conn.execute(
                    "INSERT OR REPLACE INTO session_aliases (alias_id, canonical_id) VALUES (?1, ?2)",
                    params![native_id, rec.canonical_id],
                );
            }
        }
    }

    pub fn get_conversation(&self, id: &str) -> Option<CanonicalConversationRecord> {
        let canon = self.resolve_canonical_id(id);
        let conn = self.conn.lock().ok()?;
        conn.query_row(
            "SELECT canonical_id, provider, native_session_id, cwd, project_id, title, access_mode,
                    updated_at, last_event_seq, source, source_path, parent_canonical_id
             FROM conversations WHERE canonical_id = ?1 LIMIT 1",
            params![canon],
            |r| {
                let prov_str: String = r.get(1)?;
                Ok(CanonicalConversationRecord {
                    canonical_id: r.get(0)?,
                    provider: ProviderId::from_str_loose(&prov_str).unwrap_or(ProviderId::Antigravity),
                    native_session_id: r.get(2)?,
                    cwd: r.get(3)?,
                    project_id: r.get(4)?,
                    title: r.get(5)?,
                    access_mode: r.get(6)?,
                    updated_at: r.get(7)?,
                    last_event_seq: r.get::<_, i64>(8)?.max(0) as u64,
                    source: r.get(9)?,
                    source_path: r.get(10)?,
                    parent_canonical_id: r.get(11)?,
                })
            },
        )
        .optional()
        .ok()?
    }

    pub fn resolve_native_source_path(
        &self,
        canonical_id: &str,
        provider: ProviderId,
        native_id: Option<&str>,
        hint_path: Option<&Path>,
    ) -> Option<PathBuf> {
        if let Some(p) = hint_path.filter(|p| p.is_file()) {
            return Some(p.to_path_buf());
        }
        let lookup_id = native_id.filter(|s| !s.trim().is_empty()).unwrap_or(canonical_id);
        match provider {
            ProviderId::ClaudeCode => find_claude_jsonl_path(lookup_id),
            ProviderId::Codex => find_codex_rollout_path(lookup_id),
            ProviderId::Antigravity => None,
        }
    }

    /// Synchronously loads & merges canonical events from `data/sessions/<id>.jsonl` and
    /// native Claude/Codex JSONL files (zero subprocesses) and assigns contiguous `event_seq` (`EC-107`, `EC-108`).
    pub fn load_full_events(
        &self,
        canonical_id: &str,
        provider: ProviderId,
        native_id: Option<&str>,
        source_path: Option<&Path>,
    ) -> Vec<Value> {
        let stem: String = canonical_id
            .chars()
            .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
            .collect();
        let persisted_path = sessions_dir().join(format!("{}.jsonl", stem));
        let persisted = if persisted_path.is_file() {
            load_session_jsonl_events(&persisted_path)
        } else {
            Vec::new()
        };

        let native_path = self.resolve_native_source_path(canonical_id, provider, native_id, source_path);
        let native_events = match (provider, native_path.as_deref()) {
            (ProviderId::ClaudeCode, Some(p)) => load_claude_jsonl_messages_from_path(p).unwrap_or_default(),
            (ProviderId::Codex, Some(p)) => load_codex_jsonl_messages_from_path(p).unwrap_or_default(),
            _ => Vec::new(),
        };

        let mut merged = if !persisted.is_empty() && native_events.is_empty() {
            persisted
        } else if persisted.is_empty() && !native_events.is_empty() {
            native_events
        } else if persisted.len() >= native_events.len() {
            persisted
        } else {
            native_events
        };

        for (idx, ev) in merged.iter_mut().enumerate() {
            let seq = (idx + 1) as u64;
            if let Some(obj) = ev.as_object_mut() {
                obj.insert("event_seq".to_string(), json!(seq));
                obj.insert("event_id".to_string(), json!(seq));
            }
        }
        merged
    }
}

pub fn event_seq_of(ev: &Value) -> u64 {
    ev.get("event_seq")
        .or_else(|| ev.get("event_id"))
        .and_then(|v| v.as_u64())
        .unwrap_or(0)
}

pub fn paginate_events(
    events: &[Value],
    before_seq: Option<u64>,
    after_seq: Option<u64>,
    limit: usize,
) -> PaginatedMessages {
    let clamped = limit.clamp(1, 200);
    let total_events = events.len();

    let (slice, has_more): (Vec<Value>, bool) = if let Some(after) = after_seq {
        let filtered: Vec<Value> = events
            .iter()
            .filter(|ev| event_seq_of(ev) > after)
            .cloned()
            .collect();
        let has_more = filtered.len() > clamped;
        let page: Vec<Value> = filtered.into_iter().take(clamped).collect();
        (page, has_more)
    } else if let Some(before) = before_seq {
        let filtered: Vec<Value> = events
            .iter()
            .filter(|ev| {
                let s = event_seq_of(ev);
                s > 0 && s < before
            })
            .cloned()
            .collect();
        let has_more = filtered.len() > clamped;
        let start = filtered.len().saturating_sub(clamped);
        (filtered[start..].to_vec(), has_more)
    } else {
        let has_more = events.len() > clamped;
        let start = events.len().saturating_sub(clamped);
        (events[start..].to_vec(), has_more)
    };

    let oldest_seq = slice.first().map(event_seq_of).filter(|&s| s > 0);
    let newest_seq = slice.last().map(event_seq_of).filter(|&s| s > 0);

    PaginatedMessages {
        total_events,
        has_more,
        oldest_seq,
        newest_seq,
        events: slice,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec109_canonical_alias_resolution() {
        let store = HistoryStore::open_at(None).unwrap();
        let rec = CanonicalConversationRecord {
            canonical_id: "canon-abc".to_string(),
            provider: ProviderId::ClaudeCode,
            native_session_id: Some("native-claude-99".to_string()),
            cwd: "D:\\Repo".to_string(),
            project_id: "proj_1".to_string(),
            title: "Build Auth".to_string(),
            access_mode: "ready".to_string(),
            updated_at: "2026-12-18T10:00:00Z".to_string(),
            last_event_seq: 12,
            source: "cli".to_string(),
            source_path: None,
            parent_canonical_id: None,
        };
        store.upsert_conversation(&rec);
        store.register_alias("legacy-sess-1", "canon-abc");

        assert_eq!(store.resolve_canonical_id("canon-abc"), "canon-abc");
        assert_eq!(store.resolve_canonical_id("native-claude-99"), "canon-abc");
        assert_eq!(store.resolve_canonical_id("legacy-sess-1"), "canon-abc");
        assert_eq!(store.get_conversation("native-claude-99").unwrap().title, "Build Auth");
    }

    #[test]
    fn test_ec108_cursor_pagination_over_1000_events() {
        let events: Vec<Value> = (1..=1050)
            .map(|i| json!({ "event_seq": i, "event_id": i, "type": "text_delta", "text": format!("m{}", i) }))
            .collect();

        // Initial page returns newest 80 events (971..=1050)
        let p1 = paginate_events(&events, None, None, 80);
        assert_eq!(p1.total_events, 1050);
        assert!(p1.has_more);
        assert_eq!(p1.oldest_seq, Some(971));
        assert_eq!(p1.newest_seq, Some(1050));
        assert_eq!(p1.events.len(), 80);

        // Scroll up with before_seq=971 returns 891..=970
        let p2 = paginate_events(&events, p1.oldest_seq, None, 80);
        assert!(p2.has_more);
        assert_eq!(p2.oldest_seq, Some(891));
        assert_eq!(p2.newest_seq, Some(970));

        // Incremental delta with after_seq=1048 returns 1049..=1050
        let delta = paginate_events(&events, None, Some(1048), 80);
        assert!(!delta.has_more);
        assert_eq!(delta.events.len(), 2);
        assert_eq!(delta.oldest_seq, Some(1049));
        assert_eq!(delta.newest_seq, Some(1050));
    }
}
