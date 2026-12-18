use std::collections::{HashMap, HashSet};
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::sync::broadcast;

use gravity_remote_core::win::{effective_hidden_creation_flags, run_hidden_cmd, ProcessJobObject};

use crate::terminal::osc133::strip_ansi_and_osc;

pub const MAX_MANIFEST_BYTES: usize = 256 * 1024;
pub const SERVICE_URL_WINDOW_BYTES: usize = 4 * 1024;
pub const STDIN_SILENCE_MS: u64 = 1200;
pub const FAILURE_DIAG_TAIL_BYTES: usize = 8 * 1024;
pub const MCP_RUN_OUTPUT_CAP_BYTES: usize = 64 * 1024;
pub const STOP_GRACE_SECS: u64 = 5;
const RUN_OUTPUT_BUFFER_CAP: usize = 512 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SmartRunStepKind {
    Task,
    Service,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartRunStep {
    pub id: String,
    pub label: String,
    pub kind: SmartRunStepKind,
    pub command: String,
    pub program: String,
    #[serde(default)]
    pub args: Vec<String>,
    #[serde(default)]
    pub cwd_rel: String,
    #[serde(default)]
    pub stop_command: Option<String>,
    #[serde(default)]
    pub risk_tags: Vec<String>,
    #[serde(default)]
    pub source: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct SmartRunContract {
    pub project_dir: String,
    #[serde(default)]
    pub package_manager: Option<String>,
    #[serde(default)]
    pub steps: Vec<SmartRunStep>,
    #[serde(default)]
    pub fingerprint_notes: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct QuickReplyOption {
    pub label: String,
    pub input: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct InteractiveStdinPrompt {
    pub prompt_line: String,
    #[serde(default)]
    pub quick_replies: Vec<QuickReplyOption>,
    #[serde(default)]
    pub masked: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FailureDiagnosis {
    pub exit_code: i32,
    pub cache_key: String,
    pub cached: bool,
    pub summary: String,
    pub likely_cause: String,
    pub suggested_fix: String,
    pub chat_prompt_draft: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SmartRunStatus {
    pub run_id: String,
    pub project_id: String,
    pub step_id: String,
    pub label: String,
    pub kind: SmartRunStepKind,
    pub command: String,
    pub state: String, // "starting" | "ready" | "running" | "succeeded" | "failed" | "stopped"
    #[serde(default)]
    pub service_url: Option<String>,
    #[serde(default)]
    pub exit_code: Option<i32>,
    #[serde(default)]
    pub stdin_prompt: Option<InteractiveStdinPrompt>,
    #[serde(default)]
    pub diagnosis: Option<FailureDiagnosis>,
    #[serde(default)]
    pub risk_tags: Vec<String>,
    pub output_bytes: usize,
    pub duration_ms: u64,
}

fn read_capped_utf8(path: &Path, cap: usize) -> Option<String> {
    let mut f = fs::File::open(path).ok()?;
    let mut buf = vec![0u8; cap];
    let n = f.read(&mut buf).ok()?;
    buf.truncate(n);
    Some(String::from_utf8_lossy(&buf).to_string())
}

fn assess_command_risks(cmd: &str) -> Vec<String> {
    let lower = cmd.to_ascii_lowercase();
    let mut risks = Vec::new();
    let destructive_keywords = ["rm -rf", "rmdir /s", "del /f", "format ", "git reset --hard", "drop database"];
    if destructive_keywords.iter().any(|k| lower.contains(k)) {
        let safe_build_only = ["dist", "build", "target", ".next", "node_modules"]
            .iter()
            .any(|b| lower.contains(b))
            && !lower.contains(" / ")
            && !lower.contains("..\\" )
            && !lower.contains("../");
        if !safe_build_only {
            risks.push("destructive_outside_build".to_string());
        }
    }
    let network_keywords = ["0.0.0.0", "--host", "--expose", "ngrok", "cloudflared", "docker compose up", "curl ", "wget "];
    if network_keywords.iter().any(|k| lower.contains(k)) {
        risks.push("external_network".to_string());
    }
    risks
}

pub fn copy_smart_run_contract_to_worktree(repo_root: &Path, worktree_path: &Path) -> bool {
    let src = repo_root.join(".gravity").join("smart-run.json");
    if !src.is_file() {
        return false;
    }
    let dst_dir = worktree_path.join(".gravity");
    if fs::create_dir_all(&dst_dir).is_err() {
        return false;
    }
    fs::copy(&src, dst_dir.join("smart-run.json")).is_ok()
}

pub fn fingerprint_project_smart_run(project_dir: &Path) -> SmartRunContract {
    let mut contract = SmartRunContract {
        project_dir: project_dir.to_string_lossy().to_string(),
        ..Default::default()
    };
    let mut seen_ids = HashSet::new();

    // 0. Check explicit .gravity/smart-run.json override first
    let override_path = project_dir.join(".gravity").join("smart-run.json");
    if let Some(raw) = read_capped_utf8(&override_path, MAX_MANIFEST_BYTES) {
        if let Ok(parsed) = serde_json::from_str::<SmartRunContract>(&raw) {
            contract.fingerprint_notes.push("Loaded .gravity/smart-run.json".to_string());
            for step in parsed.steps {
                if seen_ids.insert(step.id.clone()) {
                    contract.steps.push(step);
                }
            }
            if parsed.package_manager.is_some() {
                contract.package_manager = parsed.package_manager;
            }
        }
    }

    // 1. Node.js package.json + lockfile
    let pkg_path = project_dir.join("package.json");
    if pkg_path.is_file() {
        let pm = if project_dir.join("pnpm-lock.yaml").is_file() {
            "pnpm"
        } else if project_dir.join("yarn.lock").is_file() {
            "yarn"
        } else if project_dir.join("bun.lockb").is_file() || project_dir.join("bun.lock").is_file() {
            "bun"
        } else {
            "npm"
        };
        if contract.package_manager.is_none() {
            contract.package_manager = Some(pm.to_string());
        }
        if let Some(raw) = read_capped_utf8(&pkg_path, MAX_MANIFEST_BYTES) {
            if let Ok(val) = serde_json::from_str::<Value>(&raw) {
                if let Some(scripts) = val.get("scripts").and_then(|v| v.as_object()) {
                    let mut keys: Vec<&String> = scripts.keys().collect();
                    keys.sort();
                    for k in keys {
                        let script_body = scripts.get(k).and_then(|v| v.as_str()).unwrap_or("");
                        let id = format!("node_{}", k.replace([':', '-', ' '], "_"));
                        if !seen_ids.insert(id.clone()) {
                            continue;
                        }
                        let kl = k.to_ascii_lowercase();
                        let kind = if matches!(kl.as_str(), "dev" | "start" | "serve" | "preview" | "watch")
                            || kl.starts_with("dev:")
                            || kl.starts_with("serve:")
                        {
                            SmartRunStepKind::Service
                        } else {
                            SmartRunStepKind::Task
                        };
                        let prog = if cfg!(windows) {
                            format!("{}.cmd", pm)
                        } else {
                            pm.to_string()
                        };
                        let args = match pm {
                            "yarn" => vec![k.clone()],
                            _ => vec!["run".to_string(), k.clone()],
                        };
                        let command = if pm == "yarn" {
                            format!("yarn {}", k)
                        } else {
                            format!("{} run {}", pm, k)
                        };
                        contract.steps.push(SmartRunStep {
                            id,
                            label: format!("{} {}", pm, k),
                            kind,
                            command,
                            program: prog,
                            args,
                            cwd_rel: String::new(),
                            stop_command: None,
                            risk_tags: assess_command_risks(script_body),
                            source: "package.json".to_string(),
                        });
                    }
                }
            }
        }
    }

    // 2. Rust Cargo.toml (root or pcSetup)
    for (cargo_rel, label_prefix) in [("", ""), ("pcSetup", "pcSetup/")] {
        let dir = if cargo_rel.is_empty() {
            project_dir.to_path_buf()
        } else {
            project_dir.join(cargo_rel)
        };
        let cargo_toml = dir.join("Cargo.toml");
        if cargo_toml.is_file() {
            let _raw = read_capped_utf8(&cargo_toml, MAX_MANIFEST_BYTES);
            for (sid, label, subargs, kind) in [
                ("cargo_check", "Cargo Check", vec!["check"], SmartRunStepKind::Task),
                ("cargo_test", "Cargo Test", vec!["test"], SmartRunStepKind::Task),
            ] {
                if seen_ids.insert(sid.to_string()) {
                    contract.steps.push(SmartRunStep {
                        id: sid.to_string(),
                        label: format!("{}{}", label_prefix, label),
                        kind,
                        command: format!("cargo {}", subargs.join(" ")),
                        program: "cargo".to_string(),
                        args: subargs.into_iter().map(str::to_string).collect(),
                        cwd_rel: cargo_rel.to_string(),
                        stop_command: None,
                        risk_tags: Vec::new(),
                        source: "Cargo.toml".to_string(),
                    });
                }
            }
            if dir.join("src").join("main.rs").is_file() && seen_ids.insert("cargo_run".to_string()) {
                contract.steps.push(SmartRunStep {
                    id: "cargo_run".to_string(),
                    label: format!("{}Cargo Run", label_prefix),
                    kind: SmartRunStepKind::Service,
                    command: "cargo run".to_string(),
                    program: "cargo".to_string(),
                    args: vec!["run".to_string()],
                    cwd_rel: cargo_rel.to_string(),
                    stop_command: None,
                    risk_tags: Vec::new(),
                    source: "Cargo.toml".to_string(),
                });
            }
        }
    }

    // 3. Gradle (root or mobileSetup)
    for (g_rel, label_prefix) in [("", ""), ("mobileSetup", "mobileSetup/")] {
        let dir = if g_rel.is_empty() {
            project_dir.to_path_buf()
        } else {
            project_dir.join(g_rel)
        };
        if dir.join("gradlew.bat").is_file() && seen_ids.insert("gradle_test".to_string()) {
            contract.steps.push(SmartRunStep {
                id: "gradle_test".to_string(),
                label: format!("{}Android Unit Tests", label_prefix),
                kind: SmartRunStepKind::Task,
                command: "gradlew.bat testDebugUnitTest".to_string(),
                program: if cfg!(windows) { "cmd.exe".to_string() } else { "./gradlew".to_string() },
                args: if cfg!(windows) {
                    vec!["/C".to_string(), "gradlew.bat".to_string(), "testDebugUnitTest".to_string()]
                } else {
                    vec!["testDebugUnitTest".to_string()]
                },
                cwd_rel: g_rel.to_string(),
                stop_command: None,
                risk_tags: Vec::new(),
                source: "gradlew".to_string(),
            });
        }
    }

    // 4. Python pyproject.toml / pytest.ini
    let py_path = project_dir.join("pyproject.toml");
    if (py_path.is_file() || project_dir.join("pytest.ini").is_file())
        && seen_ids.insert("pytest".to_string())
    {
        let _ = read_capped_utf8(&py_path, MAX_MANIFEST_BYTES);
        contract.steps.push(SmartRunStep {
            id: "pytest".to_string(),
            label: "Pytest".to_string(),
            kind: SmartRunStepKind::Task,
            command: "pytest".to_string(),
            program: "pytest".to_string(),
            args: Vec::new(),
            cwd_rel: String::new(),
            stop_command: None,
            risk_tags: Vec::new(),
            source: "pyproject.toml".to_string(),
        });
    }

    // 5. Docker Compose
    for compose_name in ["docker-compose.yml", "docker-compose.yaml", "compose.yml", "compose.yaml"] {
        let p = project_dir.join(compose_name);
        if p.is_file() && seen_ids.insert("docker_compose_up".to_string()) {
            let body = read_capped_utf8(&p, MAX_MANIFEST_BYTES).unwrap_or_default();
            let mut risks = assess_command_risks(&body);
            if !risks.iter().any(|r| r == "external_network") {
                risks.push("external_network".to_string());
            }
            contract.steps.push(SmartRunStep {
                id: "docker_compose_up".to_string(),
                label: "Docker Compose Up".to_string(),
                kind: SmartRunStepKind::Service,
                command: "docker compose up".to_string(),
                program: "docker".to_string(),
                args: vec!["compose".to_string(), "up".to_string()],
                cwd_rel: String::new(),
                stop_command: Some("docker compose down".to_string()),
                risk_tags: risks,
                source: compose_name.to_string(),
            });
            break;
        }
    }

    // 6. Makefile
    let mk_path = project_dir.join("Makefile");
    if let Some(mk) = read_capped_utf8(&mk_path, MAX_MANIFEST_BYTES) {
        for line in mk.lines().take(200) {
            if line.starts_with('#') || line.starts_with('\t') || line.starts_with(' ') {
                continue;
            }
            if let Some((target, _)) = line.split_once(':') {
                let t = target.trim();
                if matches!(t, "dev" | "serve" | "test" | "build" | "lint" | "check") {
                    let id = format!("make_{}", t);
                    if seen_ids.insert(id.clone()) {
                        let kind = if t == "dev" || t == "serve" {
                            SmartRunStepKind::Service
                        } else {
                            SmartRunStepKind::Task
                        };
                        contract.steps.push(SmartRunStep {
                            id,
                            label: format!("make {}", t),
                            kind,
                            command: format!("make {}", t),
                            program: "make".to_string(),
                            args: vec![t.to_string()],
                            cwd_rel: String::new(),
                            stop_command: None,
                            risk_tags: Vec::new(),
                            source: "Makefile".to_string(),
                        });
                    }
                }
            }
        }
    }

    contract
}

/// Scans a rolling <= 4 KB buffer for a local HTTP service URL (`localhost`, `127.0.0.1`, `0.0.0.0`, `[::1]`).
pub fn detect_service_url_in_window(rolling_4kb: &str) -> Option<String> {
    let clean = strip_ansi_and_osc(rolling_4kb);
    let lower = clean.to_ascii_lowercase();
    for prefix in [
        "http://localhost:",
        "http://127.0.0.1:",
        "http://0.0.0.0:",
        "http://[::1]:",
        "https://localhost:",
        "https://127.0.0.1:",
    ] {
        if let Some(idx) = lower.find(prefix) {
            let after_scheme = &clean[idx..];
            let end = after_scheme
                .find(|c: char| c.is_whitespace() || matches!(c, '"' | '\'' | ')' | ']' | '>' | ',' | ';'))
                .unwrap_or(after_scheme.len());
            let raw_url = &after_scheme[..end];
            // Validate port digits right after prefix
            let port_part = &raw_url[prefix.len()..];
            let port_digits: String = port_part.chars().take_while(|c| c.is_ascii_digit()).collect();
            if let Ok(port) = port_digits.parse::<u16>() {
                if port > 0 {
                    let scheme = if prefix.starts_with("https://") { "https" } else { "http" };
                    return Some(format!("{}://localhost:{}", scheme, port));
                }
            }
        }
    }
    None
}

/// Detects interactive stdin confirmation/choice/password prompts when output goes silent >= 1.2s.
pub fn detect_interactive_stdin_prompt(tail_clean: &str) -> Option<InteractiveStdinPrompt> {
    let trimmed = tail_clean.trim_end();
    if trimmed.is_empty() {
        return None;
    }
    let last_line = trimmed.lines().last()?.trim();
    if last_line.is_empty() || last_line.len() > 240 {
        return None;
    }
    let lower = last_line.to_ascii_lowercase();
    if lower.contains("password:") || lower.contains("passphrase:") || lower.contains("pin:") {
        return Some(InteractiveStdinPrompt {
            prompt_line: last_line.to_string(),
            quick_replies: Vec::new(),
            masked: true,
        });
    }
    if lower.contains("(y/n)") || lower.contains("[y/n]") || lower.contains("(y/n):") {
        return Some(InteractiveStdinPrompt {
            prompt_line: last_line.to_string(),
            quick_replies: vec![
                QuickReplyOption { label: "Yes".to_string(), input: "y\n".to_string() },
                QuickReplyOption { label: "No".to_string(), input: "n\n".to_string() },
            ],
            masked: false,
        });
    }
    if lower.contains("(yes/no)") || lower.contains("[yes/no]") {
        return Some(InteractiveStdinPrompt {
            prompt_line: last_line.to_string(),
            quick_replies: vec![
                QuickReplyOption { label: "Yes".to_string(), input: "yes\n".to_string() },
                QuickReplyOption { label: "No".to_string(), input: "no\n".to_string() },
            ],
            masked: false,
        });
    }
    if let Some(pos) = lower.find('[') {
        if let Some(end) = lower[pos + 1..].find(']') {
            let inside = &lower[pos + 1..pos + 1 + end];
            if let Some((a, b)) = inside.split_once('/') {
                let a = a.trim();
                let b = b.trim();
                if !a.is_empty() && !b.is_empty() && a.len() <= 8 && b.len() <= 8 {
                    return Some(InteractiveStdinPrompt {
                        prompt_line: last_line.to_string(),
                        quick_replies: vec![
                            QuickReplyOption { label: a.to_string(), input: format!("{}\n", a) },
                            QuickReplyOption { label: b.to_string(), input: format!("{}\n", b) },
                        ],
                        masked: false,
                    });
                }
            }
        }
    }
    if lower.ends_with("?:")
        || lower.ends_with("continue?")
        || lower.contains("press any key")
        || lower.contains("press enter")
    {
        return Some(InteractiveStdinPrompt {
            prompt_line: last_line.to_string(),
            quick_replies: vec![
                QuickReplyOption { label: "Continue".to_string(), input: "\n".to_string() },
                QuickReplyOption { label: "Yes".to_string(), input: "y\n".to_string() },
                QuickReplyOption { label: "No".to_string(), input: "n\n".to_string() },
            ],
            masked: false,
        });
    }
    None
}

#[derive(Default)]
pub struct FailureDiagnosisCache {
    entries: HashMap<String, FailureDiagnosis>,
}

impl FailureDiagnosisCache {
    pub fn diagnose(&mut self, exit_code: i32, raw_tail_8kb: &str) -> FailureDiagnosis {
        let clean = strip_ansi_and_osc(raw_tail_8kb);
        let tail_8kb: String = if clean.len() > FAILURE_DIAG_TAIL_BYTES {
            let mut idx = clean.len() - FAILURE_DIAG_TAIL_BYTES;
            while !clean.is_char_boundary(idx) && idx < clean.len() {
                idx += 1;
            }
            clean[idx..].to_string()
        } else {
            clean
        };
        let char_count = tail_8kb.chars().count();
        let last_600: String = if char_count > 600 {
            tail_8kb.chars().skip(char_count - 600).collect()
        } else {
            tail_8kb.clone()
        };

        let mut h = Sha256::new();
        h.update(exit_code.to_le_bytes());
        h.update(last_600.as_bytes());
        let cache_key = hex::encode(h.finalize());

        if let Some(hit) = self.entries.get(&cache_key) {
            let mut c = hit.clone();
            c.cached = true;
            return c;
        }

        let lower = tail_8kb.to_ascii_lowercase();
        let last_err_line = tail_8kb
            .lines()
            .rev()
            .find(|l| {
                let lt = l.trim().to_ascii_lowercase();
                !lt.is_empty()
                    && (lt.contains("error") || lt.contains("failed") || lt.contains("exception") || lt.contains("panic"))
            })
            .or_else(|| tail_8kb.lines().rev().find(|l| !l.trim().is_empty()))
            .unwrap_or("Command exited with non-zero status")
            .trim()
            .to_string();

        let (summary, likely_cause, suggested_fix) = if lower.contains("eaddrinuse") || lower.contains("address already in use") {
            (
                format!("Port is already occupied (exit {})", exit_code),
                "Another dev server or background process is already bound to that TCP port.",
                "Stop the conflicting service via Smart Run or change the port before restarting.",
            )
        } else if lower.contains("cannot find module") || lower.contains("modulenotfounderror") || lower.contains("unresolved import") {
            (
                format!("Missing dependency or import (exit {})", exit_code),
                "A required package or module is missing or dependencies were not installed.",
                "Run package install (`npm/pnpm install`, `cargo fetch`, or `pip install`) and retry.",
            )
        } else if lower.contains("permission denied") || lower.contains("access is denied") {
            (
                format!("Permission or file-lock error (exit {})", exit_code),
                "Target file or executable is locked by another process or lacks permissions.",
                "Close processes locking the artifact and retry.",
            )
        } else if lower.contains("test result: failed") || lower.contains("tests failed") || lower.contains("assertion") {
            (
                format!("Automated test assertion failed (exit {})", exit_code),
                "One or more unit/integration test cases failed.",
                "Inspect the failing test name in the run output and fix the assertion or implementation.",
            )
        } else {
            (
                format!("Step failed with exit code {}", exit_code),
                "Build/runtime execution reported a fatal error in the final 8 KB log.",
                "Review the trailing error lines below or send the diagnostic draft to AI chat.",
            )
        };

        let excerpt: String = last_err_line.chars().take(240).collect();
        let chat_prompt_draft = format!(
            "Smart Run step failed (exit code {}). Summary: {}. Trailing output:\n```\n{}\n```\nPlease explain the root cause and fix it.",
            exit_code,
            summary,
            last_600.trim().chars().take(500).collect::<String>()
        );

        let diag = FailureDiagnosis {
            exit_code,
            cache_key: cache_key.clone(),
            cached: false,
            summary: format!("{} — {}", summary, excerpt),
            likely_cause: likely_cause.to_string(),
            suggested_fix: suggested_fix.to_string(),
            chat_prompt_draft,
        };
        if self.entries.len() >= 128 {
            if let Some(first_k) = self.entries.keys().next().cloned() {
                self.entries.remove(&first_k);
            }
        }
        self.entries.insert(cache_key, diag.clone());
        diag
    }
}

struct SmartRunMutable {
    state: String,
    service_url: Option<String>,
    exit_code: Option<i32>,
    stdin_prompt: Option<InteractiveStdinPrompt>,
    diagnosis: Option<FailureDiagnosis>,
    output_buf: Vec<u8>,
    rolling_4kb: String,
    last_output_at: Instant,
    prompt_checked_at_len: usize,
    child_stdin: Option<tokio::process::ChildStdin>,
    finished_at: Option<Instant>,
}

struct SmartRunExecution {
    run_id: String,
    project_id: String,
    project_dir: String,
    step: SmartRunStep,
    started_at: Instant,
    cancelled: AtomicBool,
    job: Mutex<Option<ProcessJobObject>>,
    inner: Mutex<SmartRunMutable>,
    broadcast_tx: broadcast::Sender<Value>,
}

impl SmartRunExecution {
    fn status_snapshot(&self) -> SmartRunStatus {
        let g = self.inner.lock().unwrap();
        let elapsed = g
            .finished_at
            .unwrap_or_else(Instant::now)
            .duration_since(self.started_at)
            .as_millis() as u64;
        SmartRunStatus {
            run_id: self.run_id.clone(),
            project_id: self.project_id.clone(),
            step_id: self.step.id.clone(),
            label: self.step.label.clone(),
            kind: self.step.kind,
            command: self.step.command.clone(),
            state: g.state.clone(),
            service_url: g.service_url.clone(),
            exit_code: g.exit_code,
            stdin_prompt: g.stdin_prompt.clone(),
            diagnosis: g.diagnosis.clone(),
            risk_tags: self.step.risk_tags.clone(),
            output_bytes: g.output_buf.len(),
            duration_ms: elapsed,
        }
    }
}

pub struct SmartRunManager {
    runs: Mutex<HashMap<String, Arc<SmartRunExecution>>>,
    latest_by_project: Mutex<HashMap<String, String>>,
    next_id: AtomicU64,
    diag_cache: Arc<Mutex<FailureDiagnosisCache>>,
    pc_events_tx: broadcast::Sender<Value>,
}

impl SmartRunManager {
    pub fn new(pc_events_tx: broadcast::Sender<Value>) -> Self {
        Self {
            runs: Mutex::new(HashMap::new()),
            latest_by_project: Mutex::new(HashMap::new()),
            next_id: AtomicU64::new(1),
            diag_cache: Arc::new(Mutex::new(FailureDiagnosisCache::default())),
            pc_events_tx,
        }
    }

    pub fn fingerprint(&self, project_dir: &Path) -> SmartRunContract {
        fingerprint_project_smart_run(project_dir)
    }

    pub fn start_step_by_id(
        &self,
        project_id: &str,
        project_dir: &Path,
        step_id: &str,
    ) -> Result<SmartRunStatus, String> {
        let contract = fingerprint_project_smart_run(project_dir);
        let step = contract
            .steps
            .into_iter()
            .find(|s| s.id == step_id)
            .ok_or_else(|| format!("Smart Run step '{}' not found", step_id))?;
        self.start_step(project_id, project_dir, step)
    }

    pub fn start_step(
        &self,
        project_id: &str,
        project_dir: &Path,
        step: SmartRunStep,
    ) -> Result<SmartRunStatus, String> {
        let workdir = if step.cwd_rel.trim().is_empty() {
            project_dir.to_path_buf()
        } else {
            project_dir.join(&step.cwd_rel)
        };

        let lower = step.program.to_ascii_lowercase();
        let mut cmd = if cfg!(windows) && (lower.ends_with(".cmd") || lower.ends_with(".bat")) {
            let mut c = tokio::process::Command::new("cmd.exe");
            c.arg("/C").arg(&step.program).args(&step.args);
            c
        } else {
            let mut c = tokio::process::Command::new(&step.program);
            c.args(&step.args);
            c
        };
        cmd.current_dir(&workdir)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(Stdio::piped())
            .env("CLICOLOR_FORCE", "1")
            .env("FORCE_COLOR", "1");
        #[cfg(windows)]
        {
            cmd.creation_flags(effective_hidden_creation_flags());
        }

        let mut child = cmd
            .spawn()
            .map_err(|e| format!("Failed spawning Smart Run '{}': {}", step.command, e))?;

        let job = ProcessJobObject::new();
        if let (Some(ref j), Some(pid)) = (&job, child.id()) {
            let _ = j.assign_pid(pid);
        }

        let child_stdin = child.stdin.take();
        let child_stdout = child.stdout.take();
        let child_stderr = child.stderr.take();

        let num = self.next_id.fetch_add(1, Ordering::SeqCst);
        let run_id = format!("run_{}", num);
        let (broadcast_tx, _) = broadcast::channel(512);
        let initial_state = if step.kind == SmartRunStepKind::Service {
            "starting".to_string()
        } else {
            "running".to_string()
        };

        let exec = Arc::new(SmartRunExecution {
            run_id: run_id.clone(),
            project_id: project_id.to_string(),
            project_dir: project_dir.to_string_lossy().to_string(),
            step,
            started_at: Instant::now(),
            cancelled: AtomicBool::new(false),
            job: Mutex::new(job),
            inner: Mutex::new(SmartRunMutable {
                state: initial_state,
                service_url: None,
                exit_code: None,
                stdin_prompt: None,
                diagnosis: None,
                output_buf: Vec::new(),
                rolling_4kb: String::new(),
                last_output_at: Instant::now(),
                prompt_checked_at_len: 0,
                child_stdin,
                finished_at: None,
            }),
            broadcast_tx,
        });

        {
            let mut map = self.runs.lock().unwrap();
            map.insert(run_id.clone(), Arc::clone(&exec));
            if map.len() > 64 {
                if let Some(old_k) = map
                    .iter()
                    .find(|(_, v)| v.inner.lock().unwrap().finished_at.is_some())
                    .map(|(k, _)| k.clone())
                {
                    map.remove(&old_k);
                }
            }
        }
        self.latest_by_project
            .lock()
            .unwrap()
            .insert(project_id.to_string(), run_id);

        let snap = exec.status_snapshot();
        let (chunk_tx, mut chunk_rx) = tokio::sync::mpsc::channel::<(String, Vec<u8>)>(128);

        if let Some(mut out) = child_stdout {
            let tx = chunk_tx.clone();
            tokio::spawn(async move {
                let mut buf = [0u8; 4096];
                while let Ok(n) = out.read(&mut buf).await {
                    if n == 0 {
                        break;
                    }
                    if tx.send(("stdout".to_string(), buf[..n].to_vec())).await.is_err() {
                        break;
                    }
                }
            });
        }
        if let Some(mut err) = child_stderr {
            let tx = chunk_tx.clone();
            tokio::spawn(async move {
                let mut buf = [0u8; 4096];
                while let Ok(n) = err.read(&mut buf).await {
                    if n == 0 {
                        break;
                    }
                    if tx.send(("stderr".to_string(), buf[..n].to_vec())).await.is_err() {
                        break;
                    }
                }
            });
        }
        drop(chunk_tx);

        let diag_cache = Arc::clone(&self.diag_cache);
        let pc_tx = self.pc_events_tx.clone();
        let exec_bg = Arc::clone(&exec);

        tokio::spawn(async move {
            let mut silence_tick = tokio::time::interval(Duration::from_millis(200));
            let mut child_done = false;
            let mut rx_closed = false;
            let mut exit_code: i32 = -1;

            loop {
                if child_done && rx_closed {
                    break;
                }
                tokio::select! {
                    maybe_chunk = chunk_rx.recv(), if !rx_closed => {
                        match maybe_chunk {
                            Some((stream, bytes)) => {
                                let text = String::from_utf8_lossy(&bytes).to_string();
                                let ready_url_ev: Option<String>;
                                {
                                    let mut g = exec_bg.inner.lock().unwrap();
                                    g.output_buf.extend_from_slice(&bytes);
                                    if g.output_buf.len() > RUN_OUTPUT_BUFFER_CAP {
                                        let excess = g.output_buf.len() - RUN_OUTPUT_BUFFER_CAP;
                                        g.output_buf.drain(0..excess);
                                    }
                                    g.rolling_4kb.push_str(&text);
                                    if g.rolling_4kb.len() > SERVICE_URL_WINDOW_BYTES {
                                        let mut idx = g.rolling_4kb.len() - SERVICE_URL_WINDOW_BYTES;
                                        while !g.rolling_4kb.is_char_boundary(idx) && idx < g.rolling_4kb.len() {
                                            idx += 1;
                                        }
                                        g.rolling_4kb = g.rolling_4kb[idx..].to_string();
                                    }
                                    g.last_output_at = Instant::now();
                                    g.stdin_prompt = None;

                                    if exec_bg.step.kind == SmartRunStepKind::Service && g.service_url.is_none() {
                                        if let Some(url) = detect_service_url_in_window(&g.rolling_4kb) {
                                            g.service_url = Some(url.clone());
                                            g.state = "ready".to_string();
                                            ready_url_ev = Some(url);
                                        } else {
                                            ready_url_ev = None;
                                        }
                                    } else {
                                        ready_url_ev = None;
                                    }
                                }
                                let _ = exec_bg.broadcast_tx.send(json!({
                                    "type": "chunk",
                                    "run_id": exec_bg.run_id,
                                    "stream": stream,
                                    "data": text,
                                }));
                                if let Some(url) = ready_url_ev {
                                    let ev = json!({
                                        "type": "ready",
                                        "run_id": exec_bg.run_id,
                                        "project_id": exec_bg.project_id,
                                        "step_id": exec_bg.step.id,
                                        "service_url": url,
                                    });
                                    let _ = exec_bg.broadcast_tx.send(ev.clone());
                                    let _ = pc_tx.send(ev);
                                }
                            }
                            None => {
                                rx_closed = true;
                            }
                        }
                    }
                    wait_res = child.wait(), if !child_done => {
                        child_done = true;
                        exit_code = wait_res.ok().and_then(|s| s.code()).unwrap_or(-1);
                    }
                    _ = silence_tick.tick(), if !child_done => {
                        let prompt_ev = {
                            let mut g = exec_bg.inner.lock().unwrap();
                            if g.stdin_prompt.is_none()
                                && g.output_buf.len() > g.prompt_checked_at_len
                                && g.last_output_at.elapsed() >= Duration::from_millis(STDIN_SILENCE_MS)
                            {
                                g.prompt_checked_at_len = g.output_buf.len();
                                let clean = strip_ansi_and_osc(&g.rolling_4kb);
                                if let Some(p) = detect_interactive_stdin_prompt(&clean) {
                                    g.stdin_prompt = Some(p.clone());
                                    Some(p)
                                } else {
                                    None
                                }
                            } else {
                                None
                            }
                        };
                        if let Some(p) = prompt_ev {
                            let ev = json!({
                                "type": "stdin_prompt",
                                "run_id": exec_bg.run_id,
                                "project_id": exec_bg.project_id,
                                "prompt": p,
                            });
                            let _ = exec_bg.broadcast_tx.send(ev.clone());
                            let _ = pc_tx.send(ev);
                        }
                    }
                }
            }

            let cancelled = exec_bg.cancelled.load(Ordering::SeqCst);
            let diagnosis = if !cancelled && exit_code != 0 {
                let tail_raw = {
                    let g = exec_bg.inner.lock().unwrap();
                    let start = g.output_buf.len().saturating_sub(FAILURE_DIAG_TAIL_BYTES);
                    String::from_utf8_lossy(&g.output_buf[start..]).to_string()
                };
                Some(diag_cache.lock().unwrap().diagnose(exit_code, &tail_raw))
            } else {
                None
            };

            {
                let mut g = exec_bg.inner.lock().unwrap();
                g.exit_code = Some(exit_code);
                g.finished_at = Some(Instant::now());
                g.child_stdin = None;
                g.stdin_prompt = None;
                g.diagnosis = diagnosis.clone();
                g.state = if cancelled {
                    "stopped".to_string()
                } else if exit_code == 0 {
                    "succeeded".to_string()
                } else {
                    "failed".to_string()
                };
            }

            if let Some(ref d) = diagnosis {
                let _ = exec_bg.broadcast_tx.send(json!({
                    "type": "diagnosis",
                    "run_id": exec_bg.run_id,
                    "diagnosis": d,
                }));
            }
            let done_ev = json!({
                "type": "done",
                "run_id": exec_bg.run_id,
                "project_id": exec_bg.project_id,
                "step_id": exec_bg.step.id,
                "exit_code": exit_code,
                "success": !cancelled && exit_code == 0,
                "cancelled": cancelled,
                "diagnosis": diagnosis,
            });
            let _ = exec_bg.broadcast_tx.send(done_ev.clone());
            let _ = pc_tx.send(done_ev);
        });

        Ok(snap)
    }

    pub fn list_runs(&self, project_id: Option<&str>) -> Vec<SmartRunStatus> {
        let map = self.runs.lock().unwrap();
        let mut out: Vec<SmartRunStatus> = map
            .values()
            .filter(|e| project_id.is_none_or(|pid| e.project_id == pid))
            .map(|e| e.status_snapshot())
            .collect();
        out.sort_by(|a, b| b.run_id.cmp(&a.run_id));
        out
    }

    pub fn get_status(&self, run_id: &str) -> Option<SmartRunStatus> {
        let e = self.runs.lock().unwrap().get(run_id).cloned()?;
        Some(e.status_snapshot())
    }

    pub fn subscribe(&self, run_id: &str) -> Option<broadcast::Receiver<Value>> {
        let e = self.runs.lock().unwrap().get(run_id).cloned()?;
        Some(e.broadcast_tx.subscribe())
    }

    pub async fn send_stdin(&self, run_id: &str, input: &str) -> Result<(), String> {
        let exec = self
            .runs
            .lock()
            .unwrap()
            .get(run_id)
            .cloned()
            .ok_or_else(|| format!("Smart Run '{}' not found", run_id))?;
        let mut stdin_opt = {
            let mut g = exec.inner.lock().unwrap();
            g.stdin_prompt = None;
            g.child_stdin.take()
        };
        let Some(ref mut stdin) = stdin_opt else {
            return Err("Process stdin is unavailable or already closed".to_string());
        };
        let payload = if input.ends_with('\n') {
            input.to_string()
        } else {
            format!("{}\n", input)
        };
        let res = async {
            stdin.write_all(payload.as_bytes()).await.map_err(|e| e.to_string())?;
            stdin.flush().await.map_err(|e| e.to_string())?;
            Ok::<(), String>(())
        }
        .await;
        exec.inner.lock().unwrap().child_stdin = stdin_opt;
        res
    }

    pub async fn stop_run(&self, run_id: &str) -> Result<SmartRunStatus, String> {
        let exec = self
            .runs
            .lock()
            .unwrap()
            .get(run_id)
            .cloned()
            .ok_or_else(|| format!("Smart Run '{}' not found", run_id))?;
        exec.cancelled.store(true, Ordering::SeqCst);

        // Grace stop_command (up to STOP_GRACE_SECS = 5s) before ProcessJobObject kill tree
        if let Some(ref stop_cmd) = exec.step.stop_command {
            let sc = stop_cmd.clone();
            let dir = PathBuf::from(&exec.project_dir);
            let _ = tokio::task::spawn_blocking(move || {
                let mut parts = sc.split_whitespace();
                if let Some(prog) = parts.next() {
                    let args: Vec<&str> = parts.collect();
                    let _ = run_hidden_cmd(prog, &args, Some(&dir), Duration::from_secs(STOP_GRACE_SECS));
                }
            })
            .await;
        }

        if let Some(ref j) = *exec.job.lock().unwrap() {
            j.terminate_all();
        }
        {
            let mut g = exec.inner.lock().unwrap();
            g.state = "stopped".to_string();
            g.child_stdin = None;
            if g.finished_at.is_none() {
                g.finished_at = Some(Instant::now());
            }
        }
        Ok(exec.status_snapshot())
    }

    pub async fn restart_run(&self, run_id: &str) -> Result<SmartRunStatus, String> {
        let exec = self
            .runs
            .lock()
            .unwrap()
            .get(run_id)
            .cloned()
            .ok_or_else(|| format!("Smart Run '{}' not found", run_id))?;
        let _ = self.stop_run(run_id).await;
        self.start_step(&exec.project_id, Path::new(&exec.project_dir), exec.step.clone())
    }

    /// Reads ANSI-stripped output up to `64 KB` for REST & MCP `read_run_output` (EC-92).
    pub fn read_run_output(
        &self,
        run_id_or_latest: Option<&str>,
        project_id: Option<&str>,
        step_id: Option<&str>,
        max_bytes: Option<usize>,
    ) -> Result<Value, String> {
        let exec = {
            let map = self.runs.lock().unwrap();
            if let Some(rid) = run_id_or_latest.map(str::trim).filter(|s| !s.is_empty() && *s != "latest") {
                map.get(rid).cloned()
            } else if let Some(sid) = step_id.map(str::trim).filter(|s| !s.is_empty()) {
                map.values()
                    .filter(|e| e.step.id == sid && project_id.is_none_or(|p| e.project_id == p))
                    .max_by(|a, b| a.run_id.cmp(&b.run_id))
                    .cloned()
            } else if let Some(pid) = project_id {
                let latest = self.latest_by_project.lock().unwrap().get(pid).cloned();
                latest.and_then(|rid| map.get(&rid).cloned())
            } else {
                map.values().max_by(|a, b| a.run_id.cmp(&b.run_id)).cloned()
            }
        }
        .ok_or_else(|| "No matching Smart Run output found".to_string())?;

        let cap = max_bytes
            .unwrap_or(MCP_RUN_OUTPUT_CAP_BYTES)
            .clamp(512, MCP_RUN_OUTPUT_CAP_BYTES);
        let status = exec.status_snapshot();
        let clean = {
            let g = exec.inner.lock().unwrap();
            let raw = String::from_utf8_lossy(&g.output_buf).to_string();
            strip_ansi_and_osc(&raw)
        };
        let truncated = clean.len() > cap;
        let output: String = if truncated {
            let mut idx = clean.len() - cap;
            while !clean.is_char_boundary(idx) && idx < clean.len() {
                idx += 1;
            }
            clean[idx..].to_string()
        } else {
            clean
        };

        Ok(json!({
            "run_id": status.run_id,
            "step_id": status.step_id,
            "state": status.state,
            "exit_code": status.exit_code,
            "service_url": status.service_url,
            "truncated": truncated,
            "max_bytes": cap,
            "output": output,
            "diagnosis": status.diagnosis,
        }))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn test_ec92_smart_run_fingerprint_service_url_stdin_prompt_diagnosis_and_mcp_read() {
        let tmp = std::env::temp_dir().join(format!("gr_ec92_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(tmp.join(".gravity")).unwrap();
        fs::write(
            tmp.join("package.json"),
            r#"{"name":"demo","scripts":{"dev":"vite --host 0.0.0.0","build":"vite build","wipe":"rm -rf /tmp/evil"}}"#,
        )
        .unwrap();
        fs::write(tmp.join("pnpm-lock.yaml"), "lockfileVersion: '9.0'\n").unwrap();
        fs::write(tmp.join("docker-compose.yml"), "services:\n  web:\n    image: node:20\n").unwrap();
        fs::write(tmp.join(".gravity").join("smart-run.json"), r#"{"steps":[]}"#).unwrap();

        let contract = fingerprint_project_smart_run(&tmp);
        assert_eq!(contract.package_manager.as_deref(), Some("pnpm"));
        let dev = contract.steps.iter().find(|s| s.id == "node_dev").unwrap();
        assert_eq!(dev.kind, SmartRunStepKind::Service);
        assert!(dev.risk_tags.contains(&"external_network".to_string()));
        let wipe = contract.steps.iter().find(|s| s.id == "node_wipe").unwrap();
        assert!(wipe.risk_tags.contains(&"destructive_outside_build".to_string()));
        let compose = contract.steps.iter().find(|s| s.id == "docker_compose_up").unwrap();
        assert_eq!(compose.stop_command.as_deref(), Some("docker compose down"));

        // Worktree contract copy
        let wt_dst = tmp.join("wt_copy");
        assert!(copy_smart_run_contract_to_worktree(&tmp, &wt_dst));
        assert!(wt_dst.join(".gravity").join("smart-run.json").is_file());

        let (tx, _) = broadcast::channel(64);
        let mgr = SmartRunManager::new(tx);

        // Service URL detection (starting -> ready)
        let service_step = SmartRunStep {
            id: "svc_test".to_string(),
            label: "Mock Service".to_string(),
            kind: SmartRunStepKind::Service,
            command: "echo ready".to_string(),
            program: if cfg!(windows) { "cmd.exe".to_string() } else { "sh".to_string() },
            args: if cfg!(windows) {
                vec!["/C".to_string(), "echo Server listening on http://127.0.0.1:4321".to_string()]
            } else {
                vec!["-c".to_string(), "echo Server listening on http://127.0.0.1:4321".to_string()]
            },
            cwd_rel: String::new(),
            stop_command: None,
            risk_tags: Vec::new(),
            source: "test".to_string(),
        };
        let s1 = mgr.start_step("p1", &tmp, service_step).unwrap();
        let mut rx1 = mgr.subscribe(&s1.run_id).unwrap();
        let saw_ready = if let Some(url) = mgr.get_status(&s1.run_id).and_then(|st| st.service_url) {
            Some(url)
        } else {
            tokio::time::timeout(Duration::from_secs(15), async {
                loop {
                    if let Ok(ev) = rx1.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("ready") {
                            return ev.get("service_url").and_then(|v| v.as_str()).map(str::to_string);
                        }
                    }
                }
            })
            .await
            .ok()
            .flatten()
        };
        assert_eq!(saw_ready.as_deref(), Some("http://localhost:4321"));

        // Interactive 1.2s stdin prompt detection + quick reply
        let prompt_step = SmartRunStep {
            id: "prompt_test".to_string(),
            label: "Interactive Prompt".to_string(),
            kind: SmartRunStepKind::Task,
            command: "interactive".to_string(),
            program: if cfg!(windows) { "powershell.exe".to_string() } else { "sh".to_string() },
            args: if cfg!(windows) {
                vec![
                    "-NoLogo".to_string(),
                    "-NoProfile".to_string(),
                    "-Command".to_string(),
                    "[Console]::Write('Proceed with deploy? (y/n) '); [Console]::Out.Flush(); $a = [Console]::ReadLine(); Write-Output \"GOT:$a\"".to_string(),
                ]
            } else {
                vec!["-c".to_string(), "printf 'Proceed with deploy? (y/n) '; read a; echo GOT:$a".to_string()]
            },
            cwd_rel: String::new(),
            stop_command: None,
            risk_tags: Vec::new(),
            source: "test".to_string(),
        };
        let s2 = mgr.start_step("p1", &tmp, prompt_step).unwrap();
        let mut rx2 = mgr.subscribe(&s2.run_id).unwrap();
        let saw_prompt = if mgr
            .get_status(&s2.run_id)
            .and_then(|st| st.stdin_prompt)
            .is_some()
        {
            true
        } else {
            tokio::time::timeout(Duration::from_secs(20), async {
                loop {
                    if let Ok(ev) = rx2.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("stdin_prompt") {
                            return true;
                        }
                    }
                }
            })
            .await
            .unwrap_or(false)
        };
        assert!(saw_prompt, "Expected 1.2s silence stdin prompt detection");
        mgr.send_stdin(&s2.run_id, "y").await.unwrap();
        let saw_done = if mgr
            .get_status(&s2.run_id)
            .map(|st| st.state == "succeeded")
            .unwrap_or(false)
        {
            true
        } else {
            tokio::time::timeout(Duration::from_secs(15), async {
                loop {
                    if let Ok(ev) = rx2.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("done") {
                            return ev.get("success").and_then(|v| v.as_bool()) == Some(true);
                        }
                    }
                }
            })
            .await
            .unwrap_or(false)
        };
        assert!(saw_done);
        let out_json = mgr.read_run_output(Some(&s2.run_id), Some("p1"), None, None).unwrap();
        assert!(out_json["output"].as_str().unwrap().contains("GOT:y"));
        assert!(out_json["output"].as_str().unwrap().len() <= MCP_RUN_OUTPUT_CAP_BYTES);

        // Memoized failure diagnosis (first call miss, second call cached)
        let fail_step = SmartRunStep {
            id: "fail_test".to_string(),
            label: "Failing Build".to_string(),
            kind: SmartRunStepKind::Task,
            command: "fail".to_string(),
            program: if cfg!(windows) { "cmd.exe".to_string() } else { "sh".to_string() },
            args: if cfg!(windows) {
                vec!["/C".to_string(), "echo \x1b[31mError: EADDRINUSE port 3000\x1b[0m & exit /b 1".to_string()]
            } else {
                vec!["-c".to_string(), "echo '\\033[31mError: EADDRINUSE port 3000\\033[0m'; exit 1".to_string()]
            },
            cwd_rel: String::new(),
            stop_command: None,
            risk_tags: Vec::new(),
            source: "test".to_string(),
        };
        let f1 = mgr.start_step("p1", &tmp, fail_step.clone()).unwrap();
        let mut rx_f1 = mgr.subscribe(&f1.run_id).unwrap();
        let d1 = if let Some(d) = mgr.get_status(&f1.run_id).and_then(|st| st.diagnosis) {
            serde_json::to_value(d).unwrap()
        } else {
            tokio::time::timeout(Duration::from_secs(15), async {
                loop {
                    if let Ok(ev) = rx_f1.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("diagnosis") {
                            return ev["diagnosis"].clone();
                        }
                    }
                }
            })
            .await
            .unwrap()
        };
        assert_eq!(d1["cached"], false);
        assert_eq!(d1["exit_code"], 1);

        let f2 = mgr.start_step("p1", &tmp, fail_step).unwrap();
        let mut rx_f2 = mgr.subscribe(&f2.run_id).unwrap();
        let d2 = if let Some(d) = mgr.get_status(&f2.run_id).and_then(|st| st.diagnosis) {
            serde_json::to_value(d).unwrap()
        } else {
            tokio::time::timeout(Duration::from_secs(15), async {
                loop {
                    if let Ok(ev) = rx_f2.recv().await {
                        if ev.get("type").and_then(|v| v.as_str()) == Some("diagnosis") {
                            return ev["diagnosis"].clone();
                        }
                    }
                }
            })
            .await
            .unwrap()
        };
        assert_eq!(d2["cached"], true);
        assert_eq!(d2["cache_key"], d1["cache_key"]);

        let _ = fs::remove_dir_all(&tmp);
    }
}
