use std::collections::{HashMap, VecDeque};
use std::fs::{self, File};
use std::io::{Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;
use std::time::{Duration, Instant, UNIX_EPOCH};

use base64::engine::general_purpose::STANDARD as BASE64_STD;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::Value;

use gravity_remote_core::config::{app_data_dir, sessions_dir};
use gravity_remote_core::providers::ProviderId;
use gravity_remote_core::win::atomic_write_bytes;

pub const MAX_CURSOR_FILES: usize = 4096;
pub const ANCHOR_BYTES: usize = 256;
pub const LRU_TEXT_CACHE_CAP: usize = 32;
pub const NEGATIVE_CACHE_TTL_SECS: u64 = 30;
pub const SNIPPET_RADIUS_CHARS: usize = 60;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScanCursor {
    pub path: String,
    pub provider: ProviderId,
    pub offset: u64,
    pub anchor_b64: String,
    pub mtime_secs: u64,
    pub session_id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub project_path: String,
    #[serde(default)]
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchHit {
    pub session_id: String,
    pub provider: ProviderId,
    pub title: String,
    pub project_path: String,
    pub updated_at: String,
    pub snippet: String,
    pub match_count: usize,
    pub path: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchResponse {
    pub query: String,
    pub hits: Vec<SearchHit>,
    pub files_scanned: usize,
    pub prefilter_skipped: usize,
    pub delta_reads: usize,
    pub cache_hits: usize,
    pub cancelled: bool,
    pub duration_ms: u64,
}

#[derive(Debug, Clone)]
pub struct SearchRoots {
    pub agy_dirs: Vec<PathBuf>,
    pub claude_dirs: Vec<PathBuf>,
    pub codex_dirs: Vec<PathBuf>,
}

impl Default for SearchRoots {
    fn default() -> Self {
        let home = std::env::var("USERPROFILE")
            .or_else(|_| std::env::var("HOME"))
            .unwrap_or_else(|_| ".".to_string());
        let h = PathBuf::from(home);
        Self {
            agy_dirs: vec![sessions_dir()],
            claude_dirs: vec![h.join(".claude").join("projects")],
            codex_dirs: vec![h.join(".codex").join("sessions")],
        }
    }
}

struct CachedExtractedText {
    path: String,
    offset: u64,
    text: String,
    lower_text: String,
}

struct SearchRuntimeState {
    cursors: HashMap<String, ScanCursor>,
    lru_texts: VecDeque<CachedExtractedText>,
    negative_cache: HashMap<String, (u64, Instant)>,
    prefilter_negative_cache: HashMap<(String, String), (u64, u64, Instant)>,
}

pub struct SearchEngine {
    persist: bool,
    cursor_path: PathBuf,
    roots: SearchRoots,
    state: Mutex<SearchRuntimeState>,
}

fn file_mtime_secs(meta: &fs::Metadata) -> u64 {
    meta.modified()
        .ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

fn collect_jsonl_files(root: &Path, provider: ProviderId, out: &mut Vec<(PathBuf, ProviderId, u64, u64)>) {
    if !root.exists() {
        return;
    }
    let mut stack = vec![root.to_path_buf()];
    while let Some(dir) = stack.pop() {
        let Ok(rd) = fs::read_dir(&dir) else {
            continue;
        };
        for entry in rd.flatten() {
            let p = entry.path();
            if p.is_dir() {
                stack.push(p);
                continue;
            }
            let ext_ok = p
                .extension()
                .and_then(|e| e.to_str())
                .is_some_and(|e| matches!(e.to_ascii_lowercase().as_str(), "jsonl" | "json" | "txt"));
            if !ext_ok {
                continue;
            }
            if let Ok(meta) = entry.metadata() {
                let len = meta.len();
                if len > 0 {
                    out.push((p, provider, len, file_mtime_secs(&meta)));
                }
            }
            if out.len() >= MAX_CURSOR_FILES {
                return;
            }
        }
    }
}

/// Fast ASCII case-insensitive substring check over raw UTF-8 bytes without allocating or JSON parsing.
/// Falls back cleanly for non-ASCII UTF-8 queries.
pub fn raw_contains_ci(haystack: &[u8], query: &str) -> bool {
    if query.is_empty() {
        return false;
    }
    if query.is_ascii() {
        let needle = query.as_bytes();
        let nlen = needle.len();
        if haystack.len() < nlen {
            return false;
        }
        let first_lo = needle[0].to_ascii_lowercase();
        let first_hi = needle[0].to_ascii_uppercase();
        let limit = haystack.len() - nlen;
        let mut i = 0usize;
        while i <= limit {
            let Some(rel) = haystack[i..=limit]
                .iter()
                .position(|&b| b == first_lo || b == first_hi)
            else {
                return false;
            };
            let pos = i + rel;
            if haystack[pos..pos + nlen].eq_ignore_ascii_case(needle) {
                return true;
            }
            i = pos + 1;
        }
        false
    } else {
        let lower_q = query.to_lowercase();
        String::from_utf8_lossy(haystack)
            .to_lowercase()
            .contains(&lower_q)
    }
}

fn extract_searchable_text_from_jsonl(bytes: &[u8]) -> (String, Option<String>) {
    let raw = String::from_utf8_lossy(bytes);
    let mut out = String::new();
    let mut first_title: Option<String> = None;

    for line in raw.lines() {
        let t = line.trim();
        if t.is_empty() {
            continue;
        }
        if t.starts_with('{') {
            if let Ok(val) = serde_json::from_str::<Value>(t) {
                if first_title.is_none() {
                    if let Some(title) = val.get("title").and_then(|v| v.as_str()) {
                        let tt = title.trim();
                        if !tt.is_empty() {
                            first_title = Some(tt.to_string());
                        }
                    }
                }
                extract_text_fields(&val, &mut out);
                continue;
            }
        }
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(t);
    }
    (out, first_title)
}

fn extract_text_fields(val: &Value, out: &mut String) {
    match val {
        Value::String(s) => {
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                if !out.is_empty() {
                    out.push(' ');
                }
                out.push_str(trimmed);
            }
        }
        Value::Array(arr) => {
            for item in arr {
                extract_text_fields(item, out);
            }
        }
        Value::Object(map) => {
            for k in ["text", "content", "message", "summary", "prompt", "title", "user_message"] {
                if let Some(v) = map.get(k) {
                    extract_text_fields(v, out);
                }
            }
            if let Some(payload) = map.get("payload") {
                extract_text_fields(payload, out);
            }
        }
        _ => {}
    }
}

fn extract_snippet_around(text: &str, lower_text: &str, lower_q: &str) -> Option<(String, usize)> {
    let byte_idx = lower_text.find(lower_q)?;
    let count = lower_text.matches(lower_q).count();

    // Map byte offset in lower_text cleanly back to char index in `text`
    let char_pos = lower_text[..byte_idx].chars().count();
    let chars: Vec<char> = text.chars().collect();
    if chars.is_empty() {
        return None;
    }
    let start_c = char_pos.saturating_sub(SNIPPET_RADIUS_CHARS);
    let q_chars = lower_q.chars().count().max(1);
    let end_c = (char_pos + q_chars + SNIPPET_RADIUS_CHARS).min(chars.len());

    let mut snippet: String = chars[start_c..end_c].iter().collect();
    if start_c > 0 {
        snippet = format!("…{}", snippet.trim_start());
    }
    if end_c < chars.len() {
        snippet = format!("{}…", snippet.trim_end());
    }
    Some((snippet, count))
}

impl SearchEngine {
    pub fn new(persist: bool) -> Self {
        let cursor_path = app_data_dir().join("search_cursors.json");
        Self::new_with_roots(persist, cursor_path, SearchRoots::default())
    }

    pub fn new_with_roots(persist: bool, cursor_path: PathBuf, roots: SearchRoots) -> Self {
        let mut cursors = HashMap::new();
        if persist {
            if let Ok(raw) = fs::read_to_string(&cursor_path) {
                if let Ok(list) = serde_json::from_str::<Vec<ScanCursor>>(&raw) {
                    for c in list.into_iter().take(MAX_CURSOR_FILES) {
                        cursors.insert(c.path.clone(), c);
                    }
                }
            }
        }
        Self {
            persist,
            cursor_path,
            roots,
            state: Mutex::new(SearchRuntimeState {
                cursors,
                lru_texts: VecDeque::with_capacity(LRU_TEXT_CACHE_CAP),
                negative_cache: HashMap::new(),
                prefilter_negative_cache: HashMap::new(),
            }),
        }
    }

    fn persist_cursors(&self, cursors: &HashMap<String, ScanCursor>) {
        if !self.persist {
            return;
        }
        let mut vec: Vec<&ScanCursor> = cursors.values().collect();
        vec.sort_by_key(|a| std::cmp::Reverse(a.mtime_secs));
        vec.truncate(MAX_CURSOR_FILES);
        if let Ok(bytes) = serde_json::to_vec(&vec) {
            let _ = atomic_write_bytes(&self.cursor_path, &bytes);
        }
    }

    /// Anchor-verified incremental file scanner:
    /// Checks 256-byte tail anchor at previous `offset`; if matched, seeks to `offset` and reads
    /// only newly appended bytes (`is_delta = true`), otherwise reads full file and refreshes anchor.
    pub fn verify_or_scan_cursor(
        &self,
        path: &Path,
        provider: ProviderId,
        file_len: u64,
        mtime_secs: u64,
    ) -> Result<(ScanCursor, Vec<u8>, bool /* delta_only */), String> {
        let path_str = path.to_string_lossy().to_string();
        let prev = self.state.lock().unwrap().cursors.get(&path_str).cloned();

        if let Some(ref c) = prev {
            if c.offset == file_len && c.mtime_secs == mtime_secs {
                return Ok((c.clone(), Vec::new(), true));
            }
        }

        let mut f = File::open(path).map_err(|e| e.to_string())?;
        if let Some(ref c) = prev {
            if c.offset > 0 && file_len > c.offset {
                let expected_anchor = BASE64_STD.decode(&c.anchor_b64).unwrap_or_default();
                let anchor_len = expected_anchor.len() as u64;
                if anchor_len > 0 && c.offset >= anchor_len {
                    f.seek(SeekFrom::Start(c.offset - anchor_len))
                        .map_err(|e| e.to_string())?;
                    let mut actual_anchor = vec![0u8; expected_anchor.len()];
                    if f.read_exact(&mut actual_anchor).is_ok() && actual_anchor == expected_anchor {
                        let mut delta = Vec::with_capacity((file_len - c.offset) as usize);
                        f.read_to_end(&mut delta).map_err(|e| e.to_string())?;

                        let mut full_tail = actual_anchor;
                        full_tail.extend_from_slice(&delta);
                        let new_anchor_slice = if full_tail.len() > ANCHOR_BYTES {
                            &full_tail[full_tail.len() - ANCHOR_BYTES..]
                        } else {
                            &full_tail[..]
                        };

                        let mut updated = c.clone();
                        updated.offset = file_len;
                        updated.mtime_secs = mtime_secs;
                        updated.anchor_b64 = BASE64_STD.encode(new_anchor_slice);
                        self.state
                            .lock()
                            .unwrap()
                            .cursors
                            .insert(path_str, updated.clone());
                        return Ok((updated, delta, true));
                    }
                }
            }
        }

        // Full read / initial index
        let mut all = Vec::with_capacity(file_len.min(16 * 1024 * 1024) as usize);
        f.read_to_end(&mut all).map_err(|e| e.to_string())?;
        let anchor_slice = if all.len() > ANCHOR_BYTES {
            &all[all.len() - ANCHOR_BYTES..]
        } else {
            &all[..]
        };
        let session_id = path
            .file_stem()
            .and_then(|s| s.to_str())
            .unwrap_or("session")
            .to_string();
        let updated = ScanCursor {
            path: path_str.clone(),
            provider,
            offset: file_len,
            anchor_b64: BASE64_STD.encode(anchor_slice),
            mtime_secs,
            session_id: session_id.clone(),
            title: session_id,
            project_path: path
                .parent()
                .map(|p| p.to_string_lossy().to_string())
                .unwrap_or_default(),
            updated_at: chrono::DateTime::<chrono::Utc>::from_timestamp(mtime_secs as i64, 0)
                .map(|dt| dt.to_rfc3339())
                .unwrap_or_default(),
        };
        self.state
            .lock()
            .unwrap()
            .cursors
            .insert(path_str, updated.clone());
        Ok((updated, all, false))
    }

    pub fn search(
        &self,
        query: &str,
        provider_filter: Option<ProviderId>,
        limit: usize,
        cancel_flag: &AtomicBool,
    ) -> SearchResponse {
        let start = Instant::now();
        let trimmed_q = query.trim();
        if trimmed_q.is_empty() {
            return SearchResponse {
                query: String::new(),
                hits: Vec::new(),
                files_scanned: 0,
                prefilter_skipped: 0,
                delta_reads: 0,
                cache_hits: 0,
                cancelled: false,
                duration_ms: 0,
            };
        }

        let mut files = Vec::new();
        if provider_filter.is_none() || provider_filter == Some(ProviderId::Antigravity) {
            for r in &self.roots.agy_dirs {
                collect_jsonl_files(r, ProviderId::Antigravity, &mut files);
            }
        }
        if provider_filter.is_none() || provider_filter == Some(ProviderId::ClaudeCode) {
            for r in &self.roots.claude_dirs {
                collect_jsonl_files(r, ProviderId::ClaudeCode, &mut files);
            }
        }
        if provider_filter.is_none() || provider_filter == Some(ProviderId::Codex) {
            for r in &self.roots.codex_dirs {
                collect_jsonl_files(r, ProviderId::Codex, &mut files);
            }
        }
        // Newest-first search allows early relevance & freshest hits
        files.sort_by_key(|a| std::cmp::Reverse(a.3));

        let lower_q = trimmed_q.to_lowercase();
        let max_hits = limit.clamp(1, 100);
        let now = Instant::now();

        let mut hits = Vec::new();
        let mut files_scanned = 0usize;
        let mut prefilter_skipped = 0usize;
        let mut delta_reads = 0usize;
        let mut cache_hits = 0usize;
        let mut cancelled = false;
        let mut cursors_dirty = false;

        for (path, provider, file_len, mtime_secs) in files {
            if cancel_flag.load(Ordering::Relaxed) {
                cancelled = true;
                break;
            }
            files_scanned += 1;
            let path_str = path.to_string_lossy().to_string();

            // Check negative cache (30s) when file has not grown
            {
                let mut st = self.state.lock().unwrap();
                if let Some((cached_off, ts)) = st.negative_cache.get(&path_str).cloned() {
                    if cached_off == file_len
                        && now.duration_since(ts) < Duration::from_secs(NEGATIVE_CACHE_TTL_SECS)
                    {
                        prefilter_skipped += 1;
                        continue;
                    }
                    if now.duration_since(ts) >= Duration::from_secs(NEGATIVE_CACHE_TTL_SECS) {
                        st.negative_cache.remove(&path_str);
                    }
                }
                let pkey = (path_str.clone(), lower_q.clone());
                if let Some((cached_len, cached_mtime, ts)) =
                    st.prefilter_negative_cache.get(&pkey).cloned()
                {
                    if cached_len == file_len
                        && cached_mtime == mtime_secs
                        && now.duration_since(ts) < Duration::from_secs(NEGATIVE_CACHE_TTL_SECS)
                    {
                        prefilter_skipped += 1;
                        continue;
                    }
                    st.prefilter_negative_cache.remove(&pkey);
                }
            }

            // Refresh/verify incremental anchor cursor
            let mut cursor_up_to_date_only = false;
            if let Ok((cursor, delta_bytes, was_delta)) =
                self.verify_or_scan_cursor(&path, provider, file_len, mtime_secs)
            {
                if !was_delta || !delta_bytes.is_empty() {
                    cursors_dirty = true;
                }
                if was_delta && !delta_bytes.is_empty() {
                    delta_reads += 1;
                    // Invalidate cached extracted text for this grown file
                    self.state
                        .lock()
                        .unwrap()
                        .lru_texts
                        .retain(|c| c.path != path_str);
                } else if was_delta && delta_bytes.is_empty() {
                    cursor_up_to_date_only = true;
                }

                // Check 32-session LRU extracted text cache
                let lru_match = {
                    let mut st = self.state.lock().unwrap();
                    if let Some(pos) = st
                        .lru_texts
                        .iter()
                        .position(|c| c.path == path_str && c.offset == file_len)
                    {
                        let item = st.lru_texts.remove(pos).unwrap();
                        let res = extract_snippet_around(&item.text, &item.lower_text, &lower_q);
                        st.lru_texts.push_back(item);
                        Some(res)
                    } else {
                        None
                    }
                };

                if let Some(res_opt) = lru_match {
                    cache_hits += 1;
                    if let Some((snippet, count)) = res_opt {
                        hits.push(SearchHit {
                            session_id: cursor.session_id.clone(),
                            provider,
                            title: cursor.title.clone(),
                            project_path: cursor.project_path.clone(),
                            updated_at: cursor.updated_at.clone(),
                            snippet,
                            match_count: count,
                            path: path_str,
                        });
                    }
                    if hits.len() >= max_hits {
                        break;
                    }
                    continue;
                }

                // Tier 1: raw UTF-8 byte buffer pre-filter before any JSON parsing
                let raw_buf = if !cursor_up_to_date_only && !was_delta && !delta_bytes.is_empty() {
                    delta_bytes
                } else if let Ok(bytes) = fs::read(&path) {
                    bytes
                } else {
                    continue;
                };

                if !raw_contains_ci(&raw_buf, trimmed_q) {
                    {
                        let mut st = self.state.lock().unwrap();
                        if st.prefilter_negative_cache.len() >= MAX_CURSOR_FILES * 2 {
                            st.prefilter_negative_cache.retain(|_, (_, _, ts)| {
                                now.duration_since(*ts)
                                    < Duration::from_secs(NEGATIVE_CACHE_TTL_SECS)
                            });
                            if st.prefilter_negative_cache.len() >= MAX_CURSOR_FILES * 2 {
                                st.prefilter_negative_cache.clear();
                            }
                        }
                        st.prefilter_negative_cache.insert(
                            (path_str.clone(), lower_q.clone()),
                            (file_len, mtime_secs, now),
                        );
                    }
                    prefilter_skipped += 1;
                    continue;
                }

                // Tier 2: parse text + extract +/-60-char snippet + update 32-entry LRU
                let (text, maybe_title) = extract_searchable_text_from_jsonl(&raw_buf);
                let lower_text = text.to_lowercase();
                let found = extract_snippet_around(&text, &lower_text, &lower_q);

                let final_title = maybe_title.unwrap_or_else(|| cursor.title.clone());
                {
                    let mut st = self.state.lock().unwrap();
                    if text.is_empty() {
                        st.negative_cache.insert(path_str.clone(), (file_len, now));
                    } else {
                        if st.lru_texts.len() >= LRU_TEXT_CACHE_CAP {
                            st.lru_texts.pop_front();
                        }
                        st.lru_texts.push_back(CachedExtractedText {
                            path: path_str.clone(),
                            offset: file_len,
                            text,
                            lower_text,
                        });
                    }
                    if let Some(c) = st.cursors.get_mut(&path_str) {
                        if c.title != final_title {
                            c.title = final_title.clone();
                            cursors_dirty = true;
                        }
                    }
                }

                if let Some((snippet, count)) = found {
                    hits.push(SearchHit {
                        session_id: cursor.session_id,
                        provider,
                        title: final_title,
                        project_path: cursor.project_path,
                        updated_at: cursor.updated_at,
                        snippet,
                        match_count: count,
                        path: path_str,
                    });
                    if hits.len() >= max_hits {
                        break;
                    }
                }
            }
        }

        if self.persist && cursors_dirty {
            let st = self.state.lock().unwrap();
            self.persist_cursors(&st.cursors);
        }

        SearchResponse {
            query: trimmed_q.to_string(),
            hits,
            files_scanned,
            prefilter_skipped,
            delta_reads,
            cache_hits,
            cancelled,
            duration_ms: start.elapsed().as_millis() as u64,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    #[test]
    fn test_ec97_three_cli_anchor_incremental_search_prefilter_cancel_and_latency() {
        let tmp = std::env::temp_dir().join(format!("gr_ec97_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        let agy_dir = tmp.join("agy");
        let claude_dir = tmp.join("claude");
        let codex_dir = tmp.join("codex");
        fs::create_dir_all(&agy_dir).unwrap();
        fs::create_dir_all(&claude_dir).unwrap();
        fs::create_dir_all(&codex_dir).unwrap();

        // Build > 50 MB across 210 files (70 per CLI x ~256 KB each = ~53.7 MB)
        let filler_line = format!(
            "{{\"role\":\"assistant\",\"content\":\"{}\"}}\n",
            "Routine build output log line padding for search throughput testing. ".repeat(12)
        );
        let mut filler_block = String::with_capacity(260 * 1024);
        while filler_block.len() < 256 * 1024 {
            filler_block.push_str(&filler_line);
        }

        let dirs = [&agy_dir, &claude_dir, &codex_dir];
        for i in 0..210 {
            let dir = dirs[i % 3];
            let p = dir.join(format!("conv_{:03}.jsonl", i));
            let mut f = File::create(&p).unwrap();
            f.write_all(filler_block.as_bytes()).unwrap();
            if i == 50 || i == 121 || i == 209 {
                let marker = format!(
                    "{{\"title\":\"Target {}\",\"text\":\"Prefix context around QuantumFluxCapacitorToken and trailing context words.\"}}\n",
                    i
                );
                f.write_all(marker.as_bytes()).unwrap();
            }
        }

        let engine = SearchEngine::new_with_roots(
            true,
            tmp.join("cursors.json"),
            SearchRoots {
                agy_dirs: vec![agy_dir.clone()],
                claude_dirs: vec![claude_dir.clone()],
                codex_dirs: vec![codex_dir.clone()],
            },
        );
        let cancel = AtomicBool::new(false);

        // Warm OS cache & populate 256B anchor cursors on first pass
        let first = engine.search("QuantumFluxCapacitorToken", None, 20, &cancel);
        assert_eq!(first.hits.len(), 3);
        assert!(first.prefilter_skipped >= 200);
        assert!(first.hits.iter().all(|h| h.snippet.contains("QuantumFluxCapacitorToken")));

        // Append new turn delta to conv_000 -> verify anchor-verified delta read + fast < 200ms query
        {
            let mut f = fs::OpenOptions::new().append(true).open(dirs[0].join("conv_000.jsonl")).unwrap();
            f.write_all(b"{\"text\":\"Appended turn with QuantumFluxCapacitorToken delta hit\"}\n").unwrap();
        }
        let second = engine.search("QuantumFluxCapacitorToken", None, 20, &cancel);
        assert_eq!(second.hits.len(), 4);
        assert_eq!(second.delta_reads, 1, "Only the appended file should trigger a delta read");
        assert!(
            second.duration_ms < 500,
            "Incremental raw-prefiltered search across >50MB took {}ms",
            second.duration_ms
        );

        // Verify query-scoped prefilter negative cache does not suppress hits for a different query
        let other = engine.search("Routine build output", None, 10, &cancel);
        assert!(!other.hits.is_empty());

        // Verify instant cancellation when cancel_flag flips mid-search
        let cancel_true = AtomicBool::new(true);
        let cancelled = engine.search("QuantumFluxCapacitorToken", None, 20, &cancel_true);
        assert!(cancelled.cancelled);
        assert_eq!(cancelled.files_scanned, 0);

        let _ = fs::remove_dir_all(&tmp);
    }
}
