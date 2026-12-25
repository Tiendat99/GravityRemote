use std::collections::HashMap;
use std::fs::{self, File};
use std::io::{BufRead, BufReader, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use chrono::{DateTime, Duration as ChronoDuration, Timelike, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;

use gravity_remote_core::config::{
    quota_snapshots_file_path, sessions_dir, stats_checkpoint_file_path,
};
use gravity_remote_core::providers::ProviderId;
use gravity_remote_core::win::atomic_write_bytes;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QuotaBucketSnapshot {
    pub provider: String,
    pub bucket: String,
    pub plan_tier: String,
    pub remaining_pct: f64,
    #[serde(default)]
    pub resets_at: Option<String>,
    #[serde(default)]
    pub resets_at_unix: Option<i64>,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NearLimitAlert {
    pub provider: String,
    pub bucket: String,
    pub plan_tier: String,
    pub remaining_pct: f64,
    pub threshold_pct: f64,
    #[serde(default)]
    pub resets_at: Option<String>,
    pub resets_at_unix: i64,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ProviderQuotaDiskStore {
    #[serde(default)]
    pub buckets: Vec<QuotaBucketSnapshot>,
    #[serde(default)]
    pub history_8d: Vec<QuotaBucketSnapshot>,
}

/// Headroom threshold by plan/provider (EC-85):
/// - Claude Max: 3%
/// - Claude Pro: 15%
/// - Codex: 5%
/// - Antigravity: 10%
pub fn near_limit_threshold_pct(provider: ProviderId, plan_tier: &str) -> f64 {
    let tier = plan_tier.trim().to_ascii_lowercase();
    match provider {
        ProviderId::ClaudeCode => {
            if tier.contains("max") {
                3.0
            } else {
                15.0
            }
        }
        ProviderId::Codex => 5.0,
        ProviderId::Antigravity => 10.0,
    }
}

pub fn evaluate_near_limit_alerts(buckets: &[QuotaBucketSnapshot]) -> Vec<NearLimitAlert> {
    let mut alerts = Vec::new();
    for b in buckets {
        let Some(pid) = ProviderId::from_str_loose(&b.provider) else {
            continue;
        };
        let threshold = near_limit_threshold_pct(pid, &b.plan_tier);
        if b.remaining_pct <= threshold {
            let resets_unix = b
                .resets_at_unix
                .or_else(|| {
                    b.resets_at
                        .as_deref()
                        .and_then(|s| DateTime::parse_from_rfc3339(s).ok())
                        .map(|dt| dt.timestamp())
                })
                .unwrap_or_else(|| Utc::now().timestamp() / 600 * 600);
            alerts.push(NearLimitAlert {
                provider: pid.as_str().to_string(),
                bucket: b.bucket.clone(),
                plan_tier: b.plan_tier.clone(),
                remaining_pct: b.remaining_pct,
                threshold_pct: threshold,
                resets_at: b.resets_at.clone(),
                resets_at_unix: resets_unix,
                message: format!(
                    "{} ({}) còn {:.1}% headroom (ngưỡng {:.0}%)",
                    pid.display_name(),
                    b.bucket,
                    b.remaining_pct,
                    threshold
                ),
            });
        }
    }
    alerts
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct FailoverRecommendation {
    pub from_provider: String,
    pub target_provider: String,
    pub target_display_name: String,
    pub reason: String,
}

/// Classifies turn/session failure messages that warrant a 1-tap cross-CLI failover (EC-128).
pub fn classify_quota_or_rate_limit_error(message: &str) -> Option<&'static str> {
    let lower = message.to_ascii_lowercase();
    if lower.contains("verification required") || lower.contains("auth_verification") {
        return Some("auth_verification");
    }
    if lower.contains("weekly limit") || lower.contains("weekly_limit") {
        return Some("weekly_limit");
    }
    if lower.contains("quota exceeded")
        || lower.contains("quota_exhausted")
        || lower.contains("insufficient_quota")
        || lower.contains("resource_exhausted")
        || lower.contains("usage limit")
    {
        return Some("quota_exhausted");
    }
    if lower.contains("rate limit")
        || lower.contains("rate_limit")
        || lower.contains("too many requests")
        || lower.contains("http 429")
        || lower.contains("status 429")
        || lower.contains("error 429")
    {
        return Some("rate_limit");
    }
    None
}

/// Picks the best alternate ready CLI provider when `current` is near limit or failing (EC-128).
/// Prefers enabled + installed + authenticated providers NOT currently in `near_limits`.
pub fn recommend_failover_target(
    current: ProviderId,
    statuses: &[gravity_remote_core::providers::ProviderStatus],
    near_limits: &[NearLimitAlert],
    reason: &str,
) -> Option<FailoverRecommendation> {
    use gravity_remote_core::providers::ProviderAuthState;

    let is_near_limit = |id: ProviderId| {
        near_limits
            .iter()
            .any(|a| ProviderId::from_str_loose(&a.provider) == Some(id))
    };

    let healthy_ready = statuses.iter().find(|s| {
        s.id != current
            && s.enabled
            && s.installed
            && s.auth_state == ProviderAuthState::Authenticated
            && !is_near_limit(s.id)
    });
    let fallback_ready = statuses.iter().find(|s| {
        s.id != current
            && s.enabled
            && s.installed
            && s.auth_state == ProviderAuthState::Authenticated
    });
    let fallback_installed = statuses.iter().find(|s| {
        s.id != current
            && s.enabled
            && s.installed
            && s.auth_state != ProviderAuthState::Unauthenticated
            && !is_near_limit(s.id)
    });

    let chosen = healthy_ready.or(fallback_ready).or(fallback_installed)?;
    Some(FailoverRecommendation {
        from_provider: current.as_str().to_string(),
        target_provider: chosen.id.as_str().to_string(),
        target_display_name: chosen.display_name.clone(),
        reason: reason.to_string(),
    })
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ProviderCostBreakdown {
    pub provider: String,
    pub warm_tokens: u64,
    pub cold_tokens: u64,
    pub output_tokens: u64,
    pub warm_usd: f64,
    pub cold_usd: f64,
    pub output_usd: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct CostInsightsSnapshot {
    pub warm_usd: f64,
    pub cold_usd: f64,
    pub output_usd: f64,
    pub cache_hit_pct: f64,
    pub guardrails_saved_tokens: u64,
    pub guardrails_saved_usd: f64,
    pub total_warm_tokens: u64,
    pub total_cold_tokens: u64,
    pub total_output_tokens: u64,
    pub hourly_heatmap: [u32; 24],
    #[serde(default)]
    pub by_provider: Vec<ProviderCostBreakdown>,
    pub updated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct StatsCheckpoint {
    #[serde(default)]
    pub file_offsets: HashMap<String, u64>,
    #[serde(default)]
    pub insights: CostInsightsSnapshot,
}

pub struct StatsEngine {
    persist_to_disk: bool,
    quota_path: PathBuf,
    checkpoint_path: PathBuf,
    quota_store: Mutex<ProviderQuotaDiskStore>,
    checkpoint: Mutex<StatsCheckpoint>,
    dedup_near_limit: Mutex<HashMap<String, i64>>,
}

impl StatsEngine {
    pub fn new(persist_to_disk: bool) -> Self {
        Self::new_with_paths(
            persist_to_disk,
            quota_snapshots_file_path(),
            stats_checkpoint_file_path(),
        )
    }

    pub fn new_with_paths(
        persist_to_disk: bool,
        quota_path: PathBuf,
        checkpoint_path: PathBuf,
    ) -> Self {
        let quota_store = if persist_to_disk {
            fs::read_to_string(&quota_path)
                .ok()
                .and_then(|s| serde_json::from_str::<ProviderQuotaDiskStore>(&s).ok())
                .unwrap_or_default()
        } else {
            ProviderQuotaDiskStore::default()
        };
        let checkpoint = if persist_to_disk {
            fs::read_to_string(&checkpoint_path)
                .ok()
                .and_then(|s| serde_json::from_str::<StatsCheckpoint>(&s).ok())
                .unwrap_or_default()
        } else {
            StatsCheckpoint::default()
        };
        Self {
            persist_to_disk,
            quota_path,
            checkpoint_path,
            quota_store: Mutex::new(quota_store),
            checkpoint: Mutex::new(checkpoint),
            dedup_near_limit: Mutex::new(HashMap::new()),
        }
    }

    pub fn record_quota_buckets(&self, provider: ProviderId, raw: &Value) {
        let now_dt = Utc::now();
        let now_str = now_dt.to_rfc3339();
        let cutoff = (now_dt - ChronoDuration::days(8)).to_rfc3339();

        let parsed = extract_buckets_from_value(provider, raw, &now_str);
        if parsed.is_empty() {
            return;
        }
        let mut store = self.quota_store.lock().unwrap();
        for item in parsed {
            store
                .buckets
                .retain(|b| !(b.provider == item.provider && b.bucket == item.bucket));
            store.buckets.push(item.clone());
            store.history_8d.push(item);
        }
        store.history_8d.retain(|b| b.updated_at >= cutoff);
        if store.history_8d.len() > 512 {
            let drain = store.history_8d.len() - 512;
            store.history_8d.drain(0..drain);
        }
        if self.persist_to_disk {
            if let Some(p) = self.quota_path.parent() {
                let _ = fs::create_dir_all(p);
            }
            if let Ok(bytes) = serde_json::to_vec_pretty(&*store) {
                let _ = atomic_write_bytes(&self.quota_path, &bytes);
            }
        }
    }

    pub fn quota_snapshot(&self) -> ProviderQuotaDiskStore {
        self.quota_store.lock().unwrap().clone()
    }

    pub fn check_new_near_limit_alerts(&self) -> Vec<NearLimitAlert> {
        let buckets = self.quota_store.lock().unwrap().buckets.clone();
        let candidates = evaluate_near_limit_alerts(&buckets);
        let mut dedup = self.dedup_near_limit.lock().unwrap();
        let mut fresh = Vec::new();
        for alert in candidates {
            let key = format!("{}:{}", alert.provider, alert.bucket);
            if let Some(&prev_reset) = dedup.get(&key) {
                if (alert.resets_at_unix - prev_reset).abs() <= 600 {
                    continue;
                }
            }
            dedup.insert(key, alert.resets_at_unix);
            fresh.push(alert);
        }
        fresh
    }

    pub fn record_guardrails_saved(&self, tokens_saved: u64, usd_saved: f64) {
        let mut cp = self.checkpoint.lock().unwrap();
        cp.insights.guardrails_saved_tokens =
            cp.insights.guardrails_saved_tokens.saturating_add(tokens_saved);
        cp.insights.guardrails_saved_usd += usd_saved;
        cp.insights.updated_at = Utc::now().to_rfc3339();
    }

    /// Incrementally scans session JSONL files from saved byte offsets to compute Warm/Cold
    /// token cost insights without re-reading historical bytes (EC-85).
    pub fn refresh_insights(&self) -> CostInsightsSnapshot {
        self.refresh_insights_in(&sessions_dir())
    }

    pub fn refresh_insights_in(&self, dir: &Path) -> CostInsightsSnapshot {
        let mut cp = self.checkpoint.lock().unwrap();
        if let Ok(entries) = fs::read_dir(dir) {
            for entry in entries.flatten() {
                let p = entry.path();
                if p.extension().and_then(|e| e.to_str()) != Some("jsonl") {
                    continue;
                }
                let key = p.to_string_lossy().to_string();
                let Ok(meta) = fs::metadata(&p) else {
                    continue;
                };
                let len = meta.len();
                let prev_offset = *cp.file_offsets.get(&key).unwrap_or(&0);
                let start_offset = if len < prev_offset { 0 } else { prev_offset };
                if len == start_offset {
                    continue;
                }
                if let Ok(mut file) = File::open(&p) {
                    if file.seek(SeekFrom::Start(start_offset)).is_ok() {
                        let mut reader = BufReader::new(file);
                        let mut line = String::new();
                        let mut pos = start_offset;
                        while let Ok(read) = reader.read_line(&mut line) {
                            if read == 0 {
                                break;
                            }
                            let has_newline = line.ends_with('\n');
                            let trimmed = line.trim();
                            if !trimmed.is_empty() {
                                match serde_json::from_str::<Value>(trimmed) {
                                    Ok(val) => {
                                        apply_event_to_insights(&val, &mut cp.insights);
                                        pos += read as u64;
                                    }
                                    Err(_) if !has_newline => {
                                        // Trailing line may still be mid-write; retry next refresh.
                                        break;
                                    }
                                    Err(_) => {
                                        pos += read as u64;
                                    }
                                }
                            } else {
                                pos += read as u64;
                            }
                            line.clear();
                        }
                        cp.file_offsets.insert(key, pos);
                    }
                }
            }
        }
        recompute_cache_hit_pct(&mut cp.insights);
        cp.insights.updated_at = Utc::now().to_rfc3339();
        if self.persist_to_disk {
            if let Some(parent) = self.checkpoint_path.parent() {
                let _ = fs::create_dir_all(parent);
            }
            if let Ok(bytes) = serde_json::to_vec(&*cp) {
                let _ = atomic_write_bytes(&self.checkpoint_path, &bytes);
            }
        }
        cp.insights.clone()
    }
}

fn recompute_cache_hit_pct(ins: &mut CostInsightsSnapshot) {
    let total_in = ins.total_warm_tokens + ins.total_cold_tokens;
    ins.cache_hit_pct = if total_in > 0 {
        ((ins.total_warm_tokens as f64 / total_in as f64) * 1000.0).round() / 10.0
    } else {
        0.0
    };
}

fn apply_event_to_insights(ev: &Value, ins: &mut CostInsightsSnapshot) {
    let kind = ev.get("type").and_then(|v| v.as_str()).unwrap_or("");
    if let Some(ts) = ev
        .get("timestamp")
        .or_else(|| ev.get("ts"))
        .and_then(|v| v.as_str())
    {
        if let Ok(dt) = DateTime::parse_from_rfc3339(ts) {
            let h = dt.hour() as usize;
            if h < 24 {
                ins.hourly_heatmap[h] = ins.hourly_heatmap[h].saturating_add(1);
            }
        }
    }

    if kind == "context_usage" || kind == "token_usage" || kind == "result" {
        let provider = ev
            .get("provider")
            .and_then(|v| v.as_str())
            .unwrap_or("antigravity")
            .to_string();
        let warm = ev
            .get("cache_read_tokens")
            .or_else(|| ev.get("cache_read_input_tokens"))
            .or_else(|| ev.get("usage").and_then(|u| u.get("cache_read_input_tokens")))
            .and_then(|v| v.as_u64())
            .unwrap_or(0);
        let cold = ev
            .get("cold_tokens")
            .or_else(|| ev.get("input_tokens"))
            .or_else(|| ev.get("usage").and_then(|u| u.get("input_tokens")))
            .or_else(|| ev.get("used"))
            .and_then(|v| v.as_u64())
            .unwrap_or(0);
        let output = ev
            .get("output_tokens")
            .or_else(|| ev.get("usage").and_then(|u| u.get("output_tokens")))
            .and_then(|v| v.as_u64())
            .unwrap_or(0);
        let cache_write = ev
            .get("cache_creation_input_tokens")
            .or_else(|| ev.get("usage").and_then(|u| u.get("cache_creation_input_tokens")))
            .and_then(|v| v.as_u64())
            .unwrap_or(0);
        let cold_total = cold.saturating_add(cache_write);

        // Conservative blended per-1M pricing ($0.30 warm read, $3.00 cold input, $15.00 output)
        let warm_usd = (warm as f64 / 1_000_000.0) * 0.30;
        let cold_usd = (cold_total as f64 / 1_000_000.0) * 3.00;
        let out_usd = (output as f64 / 1_000_000.0) * 15.00;

        ins.total_warm_tokens = ins.total_warm_tokens.saturating_add(warm);
        ins.total_cold_tokens = ins.total_cold_tokens.saturating_add(cold_total);
        ins.total_output_tokens = ins.total_output_tokens.saturating_add(output);
        ins.warm_usd += warm_usd;
        ins.cold_usd += cold_usd;
        ins.output_usd += out_usd;

        if let Some(entry) = ins.by_provider.iter_mut().find(|p| p.provider == provider) {
            entry.warm_tokens = entry.warm_tokens.saturating_add(warm);
            entry.cold_tokens = entry.cold_tokens.saturating_add(cold_total);
            entry.output_tokens = entry.output_tokens.saturating_add(output);
            entry.warm_usd += warm_usd;
            entry.cold_usd += cold_usd;
            entry.output_usd += out_usd;
        } else {
            ins.by_provider.push(ProviderCostBreakdown {
                provider,
                warm_tokens: warm,
                cold_tokens: cold_total,
                output_tokens: output,
                warm_usd,
                cold_usd,
                output_usd: out_usd,
            });
        }
    }
}

fn extract_buckets_from_value(
    provider: ProviderId,
    raw: &Value,
    now_str: &str,
) -> Vec<QuotaBucketSnapshot> {
    let mut out = Vec::new();
    let plan_tier = raw
        .get("plan")
        .or_else(|| raw.get("plan_tier"))
        .or_else(|| raw.get("planType"))
        .and_then(|v| v.as_str())
        .unwrap_or("pro")
        .to_string();

    if let Some(arr) = raw.get("buckets").and_then(|v| v.as_array()) {
        for item in arr {
            let name = item
                .get("name")
                .or_else(|| item.get("bucket"))
                .and_then(|v| v.as_str())
                .unwrap_or("default")
                .to_string();
            let rem = item
                .get("remaining_pct")
                .or_else(|| item.get("remainingPct"))
                .or_else(|| item.get("remaining"))
                .and_then(|v| v.as_f64())
                .or_else(|| {
                    item.get("used_pct")
                        .or_else(|| item.get("usedPercent"))
                        .and_then(|v| v.as_f64())
                        .map(|u| 100.0 - u)
                });
            if let Some(pct) = rem {
                let resets_at = item
                    .get("resets_at")
                    .or_else(|| item.get("resetsAt"))
                    .and_then(|v| v.as_str())
                    .map(|s| s.to_string());
                let resets_unix = item
                    .get("resets_at_unix")
                    .or_else(|| item.get("resetsAtUnix"))
                    .and_then(|v| v.as_i64());
                out.push(QuotaBucketSnapshot {
                    provider: provider.as_str().to_string(),
                    bucket: name,
                    plan_tier: plan_tier.clone(),
                    remaining_pct: pct.clamp(0.0, 100.0),
                    resets_at,
                    resets_at_unix: resets_unix,
                    updated_at: now_str.to_string(),
                });
            }
        }
    }

    if out.is_empty() {
        for (key, label) in [
            ("five_hour", "5h"),
            ("5h", "5h"),
            ("seven_day", "7d"),
            ("7d", "7d"),
            ("primary", "primary"),
            ("secondary", "secondary"),
        ] {
            if let Some(obj) = raw.get(key) {
                let rem = obj
                    .get("remaining_pct")
                    .or_else(|| obj.get("remainingPct"))
                    .and_then(|v| v.as_f64())
                    .or_else(|| {
                        obj.get("utilization")
                            .and_then(|v| v.as_f64())
                            .map(|u| if u <= 1.0 { (1.0 - u) * 100.0 } else { 100.0 - u })
                            .or_else(|| {
                                obj.get("used_pct")
                                    .or_else(|| obj.get("usedPercent"))
                                    .and_then(|v| v.as_f64())
                                    .map(|u| 100.0 - u)
                            })
                    });
                if let Some(pct) = rem {
                    let resets_at = obj
                        .get("resets_at")
                        .or_else(|| obj.get("resetsAt"))
                        .and_then(|v| v.as_str())
                        .map(|s| s.to_string());
                    let resets_unix = obj
                        .get("resets_at_unix")
                        .and_then(|v| v.as_i64());
                    out.push(QuotaBucketSnapshot {
                        provider: provider.as_str().to_string(),
                        bucket: label.to_string(),
                        plan_tier: plan_tier.clone(),
                        remaining_pct: pct.clamp(0.0, 100.0),
                        resets_at,
                        resets_at_unix: resets_unix,
                        updated_at: now_str.to_string(),
                    });
                }
            }
        }
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn test_ec85_near_limit_thresholds_dedup_and_incremental_insights() {
        let tmp = std::env::temp_dir().join(format!("gr_stats_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();

        let engine = StatsEngine::new_with_paths(
            true,
            tmp.join("quota.json"),
            tmp.join("checkpoint.json"),
        );

        engine.record_quota_buckets(
            ProviderId::ClaudeCode,
            &json!({
                "plan": "max",
                "buckets": [
                    { "bucket": "5h", "remaining_pct": 2.5, "resets_at_unix": 1_800_000_000 },
                    { "bucket": "7d", "remaining_pct": 40.0, "resets_at_unix": 1_800_100_000 }
                ]
            }),
        );
        engine.record_quota_buckets(
            ProviderId::Codex,
            &json!({
                "plan": "plus",
                "buckets": [
                    { "bucket": "primary", "remaining_pct": 4.0, "resets_at_unix": 1_800_005_000 }
                ]
            }),
        );

        let alerts1 = engine.check_new_near_limit_alerts();
        assert_eq!(alerts1.len(), 2);
        // Same resetsAt ±10m must be deduplicated
        let alerts2 = engine.check_new_near_limit_alerts();
        assert!(alerts2.is_empty());

        // Incremental JSONL scan test
        let sess_dir = tmp.join("sessions");
        fs::create_dir_all(&sess_dir).unwrap();
        let jsonl = sess_dir.join("s1.jsonl");
        fs::write(
            &jsonl,
            "{\"type\":\"context_usage\",\"provider\":\"claude_code\",\"cache_read_tokens\":800000,\"cold_tokens\":200000,\"output_tokens\":50000,\"timestamp\":\"2026-12-15T10:00:00Z\"}\n",
        )
        .unwrap();

        let ins1 = engine.refresh_insights_in(&sess_dir);
        assert_eq!(ins1.total_warm_tokens, 800_000);
        assert_eq!(ins1.total_cold_tokens, 200_000);
        assert_eq!(ins1.cache_hit_pct, 80.0);
        assert!(ins1.warm_usd > 0.0 && ins1.cold_usd > 0.0 && ins1.output_usd > 0.0);
        assert_eq!(ins1.hourly_heatmap[10], 1);

        // Append second line -> only new bytes scanned
        use std::io::Write;
        let mut f = fs::OpenOptions::new().append(true).open(&jsonl).unwrap();
        writeln!(
            f,
            "{{\"type\":\"context_usage\",\"provider\":\"codex\",\"cache_read_tokens\":100000,\"cold_tokens\":100000,\"output_tokens\":10000,\"timestamp\":\"2026-12-15T11:00:00Z\"}}"
        )
        .unwrap();

        let ins2 = engine.refresh_insights_in(&sess_dir);
        assert_eq!(ins2.total_warm_tokens, 900_000);
        assert_eq!(ins2.total_cold_tokens, 300_000);
        assert_eq!(ins2.hourly_heatmap[11], 1);

        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec128_quota_failover_recommendation() {
        use gravity_remote_core::providers::registry::default_capabilities_for;
        use gravity_remote_core::providers::{ProviderAuthKind, ProviderAuthState, ProviderStatus};

        assert_eq!(
            classify_quota_or_rate_limit_error("Hit weekly limit, resets in 4d"),
            Some("weekly_limit")
        );
        assert_eq!(
            classify_quota_or_rate_limit_error("HTTP 429 Too Many Requests"),
            Some("rate_limit")
        );
        assert_eq!(
            classify_quota_or_rate_limit_error("Verification required for account"),
            Some("auth_verification")
        );
        assert_eq!(
            classify_quota_or_rate_limit_error("RESOURCE_EXHAUSTED: quota exceeded"),
            Some("quota_exhausted")
        );
        assert_eq!(
            classify_quota_or_rate_limit_error("Syntax error on line 4"),
            None
        );

        let mk = |id: ProviderId, installed: bool, auth: ProviderAuthState| ProviderStatus {
            id,
            display_name: id.display_name().to_string(),
            enabled: true,
            installed,
            executable: if installed {
                Some("/bin/cli".to_string())
            } else {
                None
            },
            version: Some("1.0.0".to_string()),
            min_supported_version: "1.0.0".to_string(),
            version_ok: true,
            auth_state: auth,
            auth_kind: ProviderAuthKind::None,
            auth_detail: String::new(),
            capabilities: default_capabilities_for(id),
            last_checked_at: String::new(),
            error: None,
        };

        let statuses = vec![
            mk(ProviderId::Antigravity, true, ProviderAuthState::Authenticated),
            mk(ProviderId::ClaudeCode, true, ProviderAuthState::Authenticated),
            mk(ProviderId::Codex, true, ProviderAuthState::Authenticated),
        ];
        let near_limits = vec![NearLimitAlert {
            provider: "claude_code".to_string(),
            bucket: "weekly".to_string(),
            plan_tier: "pro".to_string(),
            remaining_pct: 4.0,
            threshold_pct: 15.0,
            resets_at: None,
            resets_at_unix: 0,
            message: "near limit".to_string(),
        }];

        // Antigravity failing; Claude Code is near limit -> picks healthy Codex!
        let rec = recommend_failover_target(
            ProviderId::Antigravity,
            &statuses,
            &near_limits,
            "weekly_limit",
        )
        .expect("should pick codex");
        assert_eq!(rec.from_provider, "antigravity");
        assert_eq!(rec.target_provider, "codex");
    }
}
