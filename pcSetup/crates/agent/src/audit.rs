//! Append-only JSONL security audit logger (`audit.jsonl`) with automatic 10 MiB rotation
//! and mandatory privacy-safe secret/path scrubbing.

use std::fs::{self, OpenOptions};
use std::io::Write;
use std::path::PathBuf;
use std::sync::Mutex;

use serde_json::{json, Value};

use gravity_remote_core::config::audit_log_file_path;
use gravity_remote_core::error_scrub::scrub_json_value;
use gravity_remote_core::win::rename_retrying;

const MAX_AUDIT_FILE_BYTES: u64 = 10 * 1024 * 1024; // 10 MiB
const IN_MEMORY_RING_CAP: usize = 200;

pub struct AuditLogger {
    path: Option<PathBuf>,
    max_bytes: u64,
    lock: Mutex<Vec<Value>>,
}

impl AuditLogger {
    pub fn new(persist: bool) -> Self {
        Self::with_path(if persist { Some(audit_log_file_path()) } else { None }, MAX_AUDIT_FILE_BYTES)
    }

    pub fn with_path(path: Option<PathBuf>, max_bytes: u64) -> Self {
        Self {
            path,
            max_bytes: max_bytes.max(1024),
            lock: Mutex::new(Vec::new()),
        }
    }

    pub fn path(&self) -> Option<&PathBuf> {
        self.path.as_ref()
    }

    /// Records a scrubbed audit event to memory ring and (when persistent) append-only `audit.jsonl`.
    pub fn record(&self, event: &str, client_ip: Option<&str>, mut detail: Value) {
        scrub_json_value(&mut detail);
        let entry = json!({
            "ts": chrono::Utc::now().to_rfc3339(),
            "event": event,
            "client_ip": client_ip.unwrap_or("local"),
            "detail": detail,
        });

        let mut guard = self.lock.lock().unwrap();
        if guard.len() >= IN_MEMORY_RING_CAP {
            guard.remove(0);
        }
        guard.push(entry.clone());

        if let Some(ref path) = self.path {
            if let Some(parent) = path.parent() {
                let _ = fs::create_dir_all(parent);
            }
            if let Ok(meta) = fs::metadata(path) {
                if meta.len() >= self.max_bytes {
                    let rotated = path.with_extension("1.jsonl");
                    let _ = fs::remove_file(&rotated);
                    let _ = rename_retrying(path, &rotated);
                }
            }
            if let Ok(line) = serde_json::to_string(&entry) {
                if let Ok(mut file) = OpenOptions::new().create(true).append(true).open(path) {
                    let _ = writeln!(file, "{}", line);
                }
            }
        }
    }

    pub fn recent(&self, limit: usize) -> Vec<Value> {
        let guard = self.lock.lock().unwrap();
        let take = limit.min(guard.len());
        guard[guard.len() - take..].to_vec()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_audit_logger_scrubs_and_rotates() {
        let dir = std::env::temp_dir().join(format!(
            "gr_audit_test_{}_{}",
            std::process::id(),
            rand::random::<u32>()
        ));
        let path = dir.join("audit.jsonl");
        let logger = AuditLogger::with_path(Some(path.clone()), 1024);

        logger.record(
            "pair_failed",
            Some("192.168.1.9"),
            json!({
                "note": "Failed at C:\\Users\\Alice\\secret with sk-ant-1234567890abcdef",
                "access_token": "secret-token-value"
            }),
        );

        let raw = fs::read_to_string(&path).unwrap();
        assert!(!raw.contains("Alice"));
        assert!(!raw.contains("sk-ant-1234567890"));
        assert!(!raw.contains("secret-token-value"));
        assert!(raw.contains("[REDACTED]"));

        // Write enough lines to trigger rotation
        for i in 0..20 {
            logger.record("ping", Some("127.0.0.1"), json!({ "idx": i, "pad": "x".repeat(80) }));
        }
        let rotated = path.with_extension("1.jsonl");
        assert!(rotated.is_file(), "Expected audit.1.jsonl rotation");
        let _ = fs::remove_dir_all(&dir);
    }
}
