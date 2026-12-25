use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use gravity_remote_core::win::{effective_hidden_creation_flags, run_hidden_cmd};

static GIT_DIRTY_CACHE: OnceLock<Mutex<HashMap<String, (Instant, bool)>>> = OnceLock::new();

fn git_dirty_cache() -> &'static Mutex<HashMap<String, (Instant, bool)>> {
    GIT_DIRTY_CACHE.get_or_init(|| Mutex::new(HashMap::new()))
}

pub fn invalidate_git_status_cache(project_dir: &Path) {
    let key = project_dir.to_string_lossy().to_ascii_lowercase();
    if let Ok(mut guard) = git_dirty_cache().lock() {
        guard.remove(&key);
    }
}

/// Resolves the actual `.git` directory (handling both standard `.git/` and worktree `.git` file).
pub fn resolve_git_dir(project_dir: &Path) -> Option<PathBuf> {
    let dot_git = project_dir.join(".git");
    if dot_git.is_dir() {
        return Some(dot_git);
    }
    if dot_git.is_file() {
        let raw = fs::read_to_string(&dot_git).ok()?;
        let line = raw.lines().next()?.trim();
        let target = line.strip_prefix("gitdir:")?.trim();
        let path = PathBuf::from(target);
        if path.is_absolute() {
            return Some(path);
        }
        return Some(project_dir.join(path));
    }
    None
}

/// Reads the current git branch directly from `.git/HEAD` (< 0.1ms, zero `git.exe` subprocesses).
pub fn read_git_branch_fast(project_dir: &Path) -> Option<String> {
    let git_dir = resolve_git_dir(project_dir)?;
    let head = fs::read_to_string(git_dir.join("HEAD")).ok()?;
    let trimmed = head.trim();
    if let Some(rest) = trimmed.strip_prefix("ref:") {
        let r = rest.trim();
        let branch = r.strip_prefix("refs/heads/").unwrap_or(r);
        if !branch.is_empty() {
            return Some(branch.to_string());
        }
    }
    if trimmed.len() >= 7 && trimmed.chars().all(|c| c.is_ascii_hexdigit()) {
        return Some(trimmed.chars().take(8).collect());
    }
    None
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiffFile {
    pub status: String,
    pub path: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectDiff {
    pub branch: String,
    pub files: Vec<DiffFile>,
    pub diff_text: String,
    #[serde(default)]
    pub truncated: bool,
}

pub fn get_git_status_cached(project_dir: &Path, allow_spawn: bool) -> (Option<String>, bool) {
    let branch = read_git_branch_fast(project_dir);
    if branch.is_none() {
        return (None, false);
    }
    let key = project_dir.to_string_lossy().to_ascii_lowercase();
    if let Ok(guard) = git_dirty_cache().lock() {
        if let Some((at, dirty)) = guard.get(&key) {
            if at.elapsed() < Duration::from_secs(60) || !allow_spawn {
                return (branch, *dirty);
            }
        }
    }
    if !allow_spawn {
        return (branch, false);
    }
    let dirty = run_hidden_cmd(
        "git.exe",
        &["status", "--short"],
        Some(project_dir),
        Duration::from_secs(5),
    )
    .ok()
    .filter(|r| r.success())
    .map(|r| !r.stdout.trim().is_empty())
    .unwrap_or(false);
    if let Ok(mut guard) = git_dirty_cache().lock() {
        guard.insert(key, (Instant::now(), dirty));
    }
    (branch, dirty)
}

pub fn get_git_status_summary(project_dir: &Path) -> (Option<String>, bool) {
    get_git_status_cached(project_dir, true)
}

pub fn get_project_diff(project_dir: &Path) -> ProjectDiff {
    get_project_diff_scoped(project_dir, None, 250_000)
}

pub fn get_project_diff_scoped(
    project_dir: &Path,
    file_filter: Option<&str>,
    max_bytes: usize,
) -> ProjectDiff {
    let branch = read_git_branch_fast(project_dir).unwrap_or_else(|| "not-a-git-repo".to_string());

    let mut files = Vec::new();
    if let Ok(st) = run_hidden_cmd(
        "git.exe",
        &["status", "--short"],
        Some(project_dir),
        Duration::from_secs(8),
    ) {
        if st.success() {
            for line in st.stdout.lines() {
                if let (Some(st_slice), Some(path_slice)) = (line.get(..2), line.get(3..)) {
                    let status = st_slice.trim().to_string();
                    let path = path_slice.trim().trim_matches('"').to_string();
                    if !path.is_empty() {
                        files.push(DiffFile { status, path });
                    }
                }
            }
        }
    }

    if let Ok(mut guard) = git_dirty_cache().lock() {
        let key = project_dir.to_string_lossy().to_ascii_lowercase();
        guard.insert(key, (Instant::now(), !files.is_empty()));
    }

    let safe_filter = file_filter
        .map(|s| s.trim())
        .filter(|s| !s.is_empty() && !s.contains(".."));

    let mut raw_diff = if let Some(rel) = safe_filter {
        let is_untracked = files
            .iter()
            .any(|f| f.path == rel && f.status.contains('?'));
        if is_untracked {
            build_untracked_preview(project_dir, rel)
        } else {
            run_git_diff_args(project_dir, &["diff", "HEAD", "--", rel])
                .or_else(|| run_git_diff_args(project_dir, &["diff", "--", rel]))
                .unwrap_or_default()
        }
    } else {
        let mut combined = run_git_diff_args(project_dir, &["diff", "HEAD"])
            .or_else(|| run_git_diff_args(project_dir, &["diff"]))
            .unwrap_or_default();
        for f in &files {
            if f.status.contains('?') && combined.len() < max_bytes {
                let prev = build_untracked_preview(project_dir, &f.path);
                if !prev.is_empty() {
                    if !combined.is_empty() && !combined.ends_with('\n') {
                        combined.push('\n');
                    }
                    combined.push_str(&prev);
                }
            }
        }
        combined
    };

    let limit = max_bytes.max(4096);
    let mut truncated = false;
    if raw_diff.len() > limit {
        let mut cut = limit;
        while !raw_diff.is_char_boundary(cut) && cut > 0 {
            cut -= 1;
        }
        raw_diff.truncate(cut);
        raw_diff.push_str("\n\n... [Diff đã được cắt bớt do vượt ngưỡng dung lượng; hãy chọn từng file để xem đầy đủ] ...");
        truncated = true;
    }

    ProjectDiff {
        branch,
        files,
        diff_text: raw_diff,
        truncated,
    }
}

fn run_git_diff_args(project_dir: &Path, args: &[&str]) -> Option<String> {
    run_hidden_cmd("git.exe", args, Some(project_dir), Duration::from_secs(10))
        .ok()
        .filter(|r| r.success())
        .map(|r| r.stdout)
        .filter(|s| !s.trim().is_empty())
}

fn build_untracked_preview(project_dir: &Path, rel_path: &str) -> String {
    let target = project_dir.join(rel_path.replace('/', std::path::MAIN_SEPARATOR_STR));
    let Ok(bytes) = fs::read(&target) else {
        return String::new();
    };
    if bytes.iter().take(1024).any(|&b| b == 0) {
        return format!("diff --git a/{0} b/{0}\nnew file (binary, {1} bytes)\n", rel_path, bytes.len());
    }
    let text = String::from_utf8_lossy(&bytes);
    let mut out = format!("diff --git a/{0} b/{0}\nnew file mode 100644\n--- /dev/null\n+++ b/{0}\n@@ -0,0 +1 @@\n", rel_path);
    for (idx, line) in text.lines().take(200).enumerate() {
        if idx == 199 {
            out.push_str("... [preview truncated at 200 lines]\n");
            break;
        }
        out.push('+');
        out.push_str(line);
        out.push('\n');
    }
    out
}

pub fn git_stage(project_dir: &Path, paths: &[String]) -> Result<String, String> {
    let mut args: Vec<&str> = vec!["add"];
    let clean: Vec<&str> = paths
        .iter()
        .map(|s| s.trim())
        .filter(|s| !s.is_empty() && !s.contains(".."))
        .collect();
    if clean.is_empty() {
        args.push("-A");
    } else {
        args.push("--");
        args.extend(clean);
    }
    let res = run_hidden_cmd("git.exe", &args, Some(project_dir), Duration::from_secs(15))?;
    invalidate_git_status_cache(project_dir);
    if res.success() {
        Ok("Staged changes".to_string())
    } else {
        Err(format!("git add failed: {}", res.first_line()))
    }
}

pub fn git_commit(project_dir: &Path, message: &str) -> Result<String, String> {
    let msg = message.trim();
    if msg.is_empty() {
        return Err("Commit message is required".to_string());
    }
    let res = run_hidden_cmd(
        "git.exe",
        &["commit", "-m", msg],
        Some(project_dir),
        Duration::from_secs(20),
    )?;
    invalidate_git_status_cache(project_dir);
    if res.success() {
        Ok(res.stdout.trim().to_string())
    } else {
        Err(format!("git commit failed: {}", res.first_line()))
    }
}

pub fn git_pull(project_dir: &Path) -> Result<String, String> {
    let res = run_hidden_cmd(
        "git.exe",
        &["pull", "--ff-only"],
        Some(project_dir),
        Duration::from_secs(30),
    )?;
    invalidate_git_status_cache(project_dir);
    if res.success() {
        Ok(res.stdout.trim().to_string())
    } else {
        Err(format!("git pull failed: {}", res.first_line()))
    }
}

pub fn git_push(project_dir: &Path) -> Result<String, String> {
    let res = run_hidden_cmd("git.exe", &["push"], Some(project_dir), Duration::from_secs(30))?;
    invalidate_git_status_cache(project_dir);
    if res.success() {
        Ok(if res.stdout.trim().is_empty() {
            res.stderr.trim().to_string()
        } else {
            res.stdout.trim().to_string()
        })
    } else {
        Err(format!("git push failed: {}", res.first_line()))
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitBranchesInfo {
    pub current: String,
    pub branches: Vec<String>,
}

pub fn git_list_branches(project_dir: &Path) -> Result<GitBranchesInfo, String> {
    let current = read_git_branch_fast(project_dir).unwrap_or_default();
    let res = run_hidden_cmd(
        "git.exe",
        &["branch", "--format=%(refname:short)"],
        Some(project_dir),
        Duration::from_secs(10),
    )?;
    if !res.success() {
        return Err(format!("git branch failed: {}", res.first_line()));
    }
    let branches: Vec<String> = res
        .stdout
        .lines()
        .map(|l| l.trim().to_string())
        .filter(|l| !l.is_empty())
        .collect();
    Ok(GitBranchesInfo { current, branches })
}

pub fn git_checkout_branch(project_dir: &Path, branch: &str) -> Result<String, String> {
    let clean = branch.trim();
    if clean.is_empty()
        || clean.starts_with('-')
        || clean.contains("..")
        || clean.contains(' ')
        || clean.contains('\0')
    {
        return Err("Invalid branch name".to_string());
    }
    let res = run_hidden_cmd(
        "git.exe",
        &["checkout", clean],
        Some(project_dir),
        Duration::from_secs(15),
    )?;
    invalidate_git_status_cache(project_dir);
    if res.success() {
        Ok(format!("Switched to branch '{}'", clean))
    } else {
        Err(format!("git checkout failed: {}", res.first_line()))
    }
}

/// Generates a concise conventional commit message suggestion from current working tree changes.
pub fn suggest_commit_message(project_dir: &Path) -> String {
    let diff = get_project_diff_scoped(project_dir, None, 16_000);
    if diff.files.is_empty() {
        return "chore: update workspace".to_string();
    }
    let mut has_docs = false;
    let mut has_tests = false;
    let mut has_android = false;
    let mut has_pc = false;
    let mut new_count = 0usize;
    let mut mod_count = 0usize;

    for f in &diff.files {
        let lower = f.path.to_ascii_lowercase();
        if lower.ends_with(".md") || lower.contains("readme") || lower.contains("changelog") {
            has_docs = true;
        }
        if lower.contains("test") {
            has_tests = true;
        }
        if lower.starts_with("mobilesetup/") || lower.ends_with(".kt") {
            has_android = true;
        }
        if lower.starts_with("pcsetup/") || lower.ends_with(".rs") {
            has_pc = true;
        }
        if f.status.contains('?') || f.status.contains('A') {
            new_count += 1;
        } else {
            mod_count += 1;
        }
    }

    let prefix = if has_tests && diff.files.len() <= 3 {
        "test"
    } else if has_docs && !has_android && !has_pc {
        "docs"
    } else if new_count > mod_count {
        "feat"
    } else {
        "fix"
    };

    let scope = match (has_pc, has_android) {
        (true, true) => "(sync)",
        (true, false) => "(pc)",
        (false, true) => "(android)",
        _ => "",
    };

    if diff.files.len() == 1 {
        let fname = Path::new(&diff.files[0].path)
            .file_name()
            .and_then(|n| n.to_str())
            .unwrap_or(&diff.files[0].path);
        format!("{}{}: update {}", prefix, scope, fname)
    } else {
        let names: Vec<String> = diff
            .files
            .iter()
            .take(3)
            .filter_map(|f| {
                Path::new(&f.path)
                    .file_name()
                    .and_then(|n| n.to_str())
                    .map(|s| s.to_string())
            })
            .collect();
        let extra = diff.files.len().saturating_sub(names.len());
        if extra > 0 {
            format!("{}{}: update {} (+{} files)", prefix, scope, names.join(", "), extra)
        } else {
            format!("{}{}: update {}", prefix, scope, names.join(", "))
        }
    }
}

pub const MIN_WORKTREE_FREE_BYTES: u64 = 500 * 1024 * 1024;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorktreeCreateResult {
    pub worktree_path: String,
    pub branch: String,
    pub repo_root: String,
    pub carried_changes: bool,
    #[serde(default)]
    pub seeded_files: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorktreeFacts {
    pub worktree_path: String,
    pub branch: String,
    pub repo_root: String,
    pub uncommitted_files: usize,
    pub untracked_files: usize,
    pub branch_only_commits: usize,
    pub active_sessions: usize,
    pub age_days: u64,
    pub stale_warning_gt_7d: bool,
    pub exists: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorktreeMergeResult {
    pub dry_run: bool,
    pub has_conflicts: bool,
    #[serde(default)]
    pub conflict_files: Vec<String>,
    pub commits_to_merge: usize,
    #[serde(default)]
    pub commit_subjects: Vec<String>,
    pub merged: bool,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WorktreeRemoveResult {
    pub removed: bool,
    pub worktree_path: String,
    pub branch: String,
    pub pruned: bool,
    pub branch_deleted: bool,
    pub message: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IncludeRule {
    pub negated: bool,
    pub anchored: bool,
    pub dir_only: bool,
    pub pattern: String,
}

pub fn available_disk_space_bytes(path: &Path) -> Result<u64, String> {
    let mut probe = path.to_path_buf();
    while !probe.exists() {
        if let Some(parent) = probe.parent() {
            probe = parent.to_path_buf();
        } else {
            break;
        }
    }
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;

        let wide: Vec<u16> = probe
            .as_os_str()
            .encode_wide()
            .chain(std::iter::once(0))
            .collect();
        let mut free_avail: u64 = 0;
        let mut total_bytes: u64 = 0;
        let mut total_free: u64 = 0;
        let ok = unsafe {
            GetDiskFreeSpaceExW(
                wide.as_ptr(),
                &mut free_avail,
                &mut total_bytes,
                &mut total_free,
            )
        };
        if ok == 0 {
            return Err(format!(
                "Cannot inspect disk free space for '{}'",
                probe.display()
            ));
        }
        Ok(free_avail)
    }
    #[cfg(not(windows))]
    {
        let _ = probe;
        Ok(u64::MAX)
    }
}

pub fn ensure_min_disk_space(path: &Path, min_bytes: u64) -> Result<u64, String> {
    let avail = available_disk_space_bytes(path)?;
    if avail < min_bytes {
        let avail_mb = avail / (1024 * 1024);
        let need_mb = min_bytes / (1024 * 1024);
        return Err(format!(
            "Insufficient disk space ({} MB free, requires at least {} MB)",
            avail_mb, need_mb
        ));
    }
    Ok(avail)
}

pub fn parse_worktree_include_rules(content: &str) -> Vec<IncludeRule> {
    let mut rules = Vec::new();
    for raw_line in content.lines() {
        let mut line = raw_line.trim_end_matches('\r').trim().to_string();
        if line.is_empty() {
            continue;
        }
        if line.starts_with('#') {
            continue;
        }
        if let Some(rest) = line.strip_prefix("\\#") {
            line = format!("#{}", rest);
        }
        let negated = if let Some(rest) = line.strip_prefix('!') {
            line = rest.trim().to_string();
            true
        } else {
            false
        };
        if let Some(rest) = line.strip_prefix("\\!") {
            line = format!("!{}", rest);
        }
        if line.is_empty() {
            continue;
        }
        let dir_only = line.ends_with('/');
        if dir_only {
            line = line.trim_end_matches('/').to_string();
        }
        let anchored = line.starts_with('/');
        if anchored {
            line = line.trim_start_matches('/').to_string();
        }
        line = line.replace('\\', "/");
        if line.is_empty() {
            continue;
        }
        rules.push(IncludeRule {
            negated,
            anchored,
            dir_only,
            pattern: line,
        });
    }
    rules
}

fn glob_match_segment(pat: &[char], txt: &[char]) -> bool {
    let mut dp = vec![vec![false; txt.len() + 1]; pat.len() + 1];
    dp[0][0] = true;
    for i in 1..=pat.len() {
        if pat[i - 1] == '*' {
            dp[i][0] = dp[i - 1][0];
        }
    }
    for i in 1..=pat.len() {
        for j in 1..=txt.len() {
            if pat[i - 1] == '*' {
                dp[i][j] = dp[i - 1][j] || dp[i][j - 1];
            } else if pat[i - 1] == '?' || pat[i - 1].eq_ignore_ascii_case(&txt[j - 1]) {
                dp[i][j] = dp[i - 1][j - 1];
            }
        }
    }
    dp[pat.len()][txt.len()]
}

fn match_path_segments(pat_segs: &[&str], path_segs: &[&str]) -> bool {
    if pat_segs.is_empty() {
        return path_segs.is_empty();
    }
    if pat_segs[0] == "**" {
        if pat_segs.len() == 1 {
            return true;
        }
        for skip in 0..=path_segs.len() {
            if match_path_segments(&pat_segs[1..], &path_segs[skip..]) {
                return true;
            }
        }
        return false;
    }
    if path_segs.is_empty() {
        return false;
    }
    let pc: Vec<char> = pat_segs[0].chars().collect();
    let tc: Vec<char> = path_segs[0].chars().collect();
    glob_match_segment(&pc, &tc) && match_path_segments(&pat_segs[1..], &path_segs[1..])
}

fn rule_matches(rule: &IncludeRule, rel_posix: &str) -> bool {
    let clean_path = rel_posix.trim_start_matches('/');
    if clean_path.is_empty() {
        return false;
    }
    let path_segs: Vec<&str> = clean_path.split('/').filter(|s| !s.is_empty()).collect();
    let pat_segs: Vec<&str> = rule.pattern.split('/').filter(|s| !s.is_empty()).collect();
    if path_segs.is_empty() || pat_segs.is_empty() {
        return false;
    }

    if rule.dir_only {
        // Directory rule matches any file inside the matching directory prefix
        if rule.anchored || pat_segs.len() > 1 {
            if path_segs.len() > pat_segs.len()
                && match_path_segments(&pat_segs, &path_segs[..pat_segs.len()])
            {
                return true;
            }
        } else {
            for idx in 0..path_segs.len().saturating_sub(1) {
                if match_path_segments(&pat_segs, &path_segs[idx..idx + 1]) {
                    return true;
                }
            }
        }
        return false;
    }

    if rule.anchored || pat_segs.len() > 1 {
        if match_path_segments(&pat_segs, &path_segs) {
            return true;
        }
        // If unanchored pattern has leading `**/` or multi-segment, also match any suffix when not anchored
        if !rule.anchored && path_segs.len() >= pat_segs.len() {
            for start in 1..path_segs.len() {
                if match_path_segments(&pat_segs, &path_segs[start..]) {
                    return true;
                }
            }
        }
        false
    } else {
        // Single unanchored filename glob: match basename or any containing parent segment
        let file_name = path_segs[path_segs.len() - 1];
        if match_path_segments(&pat_segs, &[file_name]) {
            return true;
        }
        for idx in 0..path_segs.len().saturating_sub(1) {
            if match_path_segments(&pat_segs, &path_segs[idx..idx + 1]) {
                return true;
            }
        }
        false
    }
}

pub fn matches_worktree_include(rel_posix_path: &str, rules: &[IncludeRule]) -> bool {
    let mut included = false;
    for rule in rules {
        if rule_matches(rule, rel_posix_path) {
            included = !rule.negated;
        }
    }
    included
}

pub fn seed_worktree_includes(repo_root: &Path, worktree_path: &Path) -> Result<Vec<String>, String> {
    let include_file = repo_root.join(".worktreeinclude");
    if !include_file.is_file() {
        return Ok(Vec::new());
    }
    let raw_rules = fs::read_to_string(&include_file)
        .map_err(|e| format!("Failed reading .worktreeinclude: {}", e))?;
    let rules = parse_worktree_include_rules(&raw_rules);
    if rules.is_empty() {
        return Ok(Vec::new());
    }

    let ls = run_hidden_cmd(
        "git.exe",
        &["ls-files", "--others", "--ignored", "--exclude-standard", "-z"],
        Some(repo_root),
        Duration::from_secs(10),
    )?;
    if !ls.success() {
        return Err(format!("git ls-files failed: {}", ls.first_line()));
    }

    let mut seeded = Vec::new();
    for raw_entry in ls.stdout.split('\0') {
        let rel = raw_entry.trim().replace('\\', "/");
        if rel.is_empty()
            || rel.starts_with('/')
            || rel.contains("..")
            || Path::new(&rel).is_absolute()
        {
            continue;
        }
        if !matches_worktree_include(&rel, &rules) {
            continue;
        }
        let src = repo_root.join(rel.replace('/', std::path::MAIN_SEPARATOR_STR));
        if !src.is_file() {
            continue;
        }
        let dst = worktree_path.join(rel.replace('/', std::path::MAIN_SEPARATOR_STR));
        if let Some(parent) = dst.parent() {
            fs::create_dir_all(parent)
                .map_err(|e| format!("Failed creating parent dir '{}': {}", parent.display(), e))?;
        }
        fs::copy(&src, &dst).map_err(|e| {
            format!(
                "Failed seeding '{}' to worktree: {}",
                rel, e
            )
        })?;
        seeded.push(rel);
    }
    Ok(seeded)
}

fn sanitize_worktree_segment(raw: &str, fallback: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect();
    if cleaned.trim_matches('_').is_empty() {
        fallback.to_string()
    } else {
        cleaned
    }
}

fn normalize_provider_slug(raw: &str) -> String {
    match raw.trim().to_ascii_lowercase().as_str() {
        "claude_code" | "claude" => "claude".to_string(),
        "codex" | "openai" => "codex".to_string(),
        "antigravity" | "agy" => "agy".to_string(),
        other => sanitize_worktree_segment(other, "agy").to_ascii_lowercase(),
    }
}

fn validate_branch_name(branch: &str) -> Result<String, String> {
    let clean = branch.trim();
    if clean.is_empty()
        || clean.starts_with('-')
        || clean.contains("..")
        || clean.contains(' ')
        || clean.contains('\0')
    {
        return Err("Invalid branch name".to_string());
    }
    Ok(clean.to_string())
}

fn find_stash_ref_by_tag(repo_root: &Path, tag: &str) -> Option<String> {
    let list = run_hidden_cmd(
        "git.exe",
        &["stash", "list", "--format=%gd:%s"],
        Some(repo_root),
        Duration::from_secs(8),
    )
    .ok()?;
    if !list.success() {
        return None;
    }
    for line in list.stdout.lines() {
        if let Some((gd, msg)) = line.split_once(':') {
            if msg.trim().ends_with(tag) {
                return Some(gd.trim().to_string());
            }
        }
    }
    None
}

fn give_back_stash(repo_root: &Path, stash_ref: &str) -> Result<(), String> {
    let pop_idx = run_hidden_cmd(
        "git.exe",
        &["stash", "pop", "--index", stash_ref],
        Some(repo_root),
        Duration::from_secs(15),
    )?;
    if pop_idx.success() {
        return Ok(());
    }
    let pop_plain = run_hidden_cmd(
        "git.exe",
        &["stash", "pop", stash_ref],
        Some(repo_root),
        Duration::from_secs(15),
    )?;
    if pop_plain.success() {
        Ok(())
    } else {
        Err(format!(
            "Failed rolling back stash '{}': {}",
            stash_ref,
            pop_plain.first_line()
        ))
    }
}

pub fn create_worktree(
    repo_root: &Path,
    project_id: &str,
    session_id: &str,
    provider_slug: &str,
    carry_changes: bool,
) -> Result<WorktreeCreateResult, String> {
    let base = gravity_remote_core::config::worktrees_dir();
    create_worktree_in_base(
        repo_root,
        &base,
        project_id,
        session_id,
        provider_slug,
        carry_changes,
    )
}

pub fn create_worktree_in_base(
    repo_root: &Path,
    worktrees_base: &Path,
    project_id: &str,
    session_id: &str,
    provider_slug: &str,
    carry_changes: bool,
) -> Result<WorktreeCreateResult, String> {
    let top = run_hidden_cmd(
        "git.exe",
        &["rev-parse", "--show-toplevel"],
        Some(repo_root),
        Duration::from_secs(8),
    )?;
    if !top.success() {
        return Err("Project is not a valid Git repository".to_string());
    }
    let canon_repo = PathBuf::from(top.stdout.trim());

    let has_head = run_hidden_cmd(
        "git.exe",
        &["rev-parse", "--verify", "HEAD"],
        Some(&canon_repo),
        Duration::from_secs(8),
    )?;
    if !has_head.success() {
        return Err("Repository has no initial commit yet (create a first commit before using worktrees)".to_string());
    }

    fs::create_dir_all(worktrees_base)
        .map_err(|e| format!("Failed creating worktrees root: {}", e))?;
    ensure_min_disk_space(worktrees_base, MIN_WORKTREE_FREE_BYTES)?;

    let safe_proj = sanitize_worktree_segment(project_id, "proj");
    let safe_sess = sanitize_worktree_segment(session_id, "sess");
    let prov = normalize_provider_slug(provider_slug);

    let alnum: String = safe_sess
        .chars()
        .filter(|c| c.is_ascii_alphanumeric())
        .collect();
    let short_id = if alnum.len() >= 8 {
        alnum[alnum.len() - 8..].to_ascii_lowercase()
    } else {
        let mut bytes = [0u8; 4];
        rand::RngCore::fill_bytes(&mut rand::thread_rng(), &mut bytes);
        hex::encode(bytes)
    };
    let branch = format!("gr/{}/{}", prov, short_id);

    let wt_path = worktrees_base.join(&safe_proj).join(&safe_sess);
    if wt_path.exists() {
        let _ = fs::remove_dir_all(&wt_path);
    }
    if let Some(parent) = wt_path.parent() {
        fs::create_dir_all(parent)
            .map_err(|e| format!("Failed creating project worktree folder: {}", e))?;
    }

    let mut stash_ref: Option<String> = None;
    if carry_changes {
        let st = run_hidden_cmd(
            "git.exe",
            &["status", "--porcelain"],
            Some(&canon_repo),
            Duration::from_secs(8),
        )?;
        if st.success() && !st.stdout.trim().is_empty() {
            let mut uuid_bytes = [0u8; 16];
            rand::RngCore::fill_bytes(&mut rand::thread_rng(), &mut uuid_bytes);
            let tag = format!("gravity-move-{}", hex::encode(uuid_bytes));
            let pushed = run_hidden_cmd(
                "git.exe",
                &["stash", "push", "--include-untracked", "-m", &tag],
                Some(&canon_repo),
                Duration::from_secs(20),
            )?;
            if !pushed.success() {
                return Err(format!("git stash push failed: {}", pushed.first_line()));
            }
            stash_ref = find_stash_ref_by_tag(&canon_repo, &tag);
            if stash_ref.is_none() {
                return Err("Created move stash but could not locate its stash reference".to_string());
            }
        }
    }

    let wt_str = wt_path.to_string_lossy().to_string();
    let add_res = run_hidden_cmd(
        "git.exe",
        &["worktree", "add", "-b", &branch, &wt_str],
        Some(&canon_repo),
        Duration::from_secs(25),
    );
    match add_res {
        Ok(ref r) if r.success() => {}
        Ok(r) => {
            if let Some(ref sref) = stash_ref {
                let _ = give_back_stash(&canon_repo, sref);
            }
            return Err(format!("git worktree add failed: {}", r.first_line()));
        }
        Err(e) => {
            if let Some(ref sref) = stash_ref {
                let _ = give_back_stash(&canon_repo, sref);
            }
            return Err(e);
        }
    }

    let seeded_files = match seed_worktree_includes(&canon_repo, &wt_path) {
        Ok(list) => list,
        Err(e) => {
            let _ = remove_worktree(&canon_repo, &wt_path, Some(&branch));
            if let Some(ref sref) = stash_ref {
                let _ = give_back_stash(&canon_repo, sref);
            }
            return Err(e);
        }
    };
    let _ = crate::smart_run::copy_smart_run_contract_to_worktree(&canon_repo, &wt_path);

    let mut carried_changes = false;
    if let Some(ref sref) = stash_ref {
        match apply_carry_stash_into_worktree(&canon_repo, &wt_path, &branch, sref) {
            Ok(()) => {
                carried_changes = true;
            }
            Err(e) => return Err(e),
        }
    }

    invalidate_git_status_cache(&canon_repo);
    invalidate_git_status_cache(&wt_path);
    Ok(WorktreeCreateResult {
        worktree_path: wt_str,
        branch,
        repo_root: canon_repo.to_string_lossy().to_string(),
        carried_changes,
        seeded_files,
    })
}

fn apply_carry_stash_into_worktree(
    repo_root: &Path,
    wt_path: &Path,
    branch: &str,
    stash_ref: &str,
) -> Result<(), String> {
    let apply_res = run_hidden_cmd(
        "git.exe",
        &["stash", "apply", "--index", stash_ref],
        Some(wt_path),
        Duration::from_secs(20),
    );
    let ok = matches!(apply_res, Ok(ref r) if r.success());
    if !ok {
        let err_detail = apply_res
            .map(|r| r.first_line())
            .unwrap_or_else(|e| e);
        let _ = remove_worktree(repo_root, wt_path, Some(branch));
        let rollback_res = give_back_stash(repo_root, stash_ref);
        return match rollback_res {
            Ok(()) => Err(format!(
                "carryChanges rolled back cleanly because applying stash to new worktree failed: {}",
                err_detail
            )),
            Err(rb_err) => Err(format!(
                "carryChanges failed ({}) and rollback also failed ({})",
                err_detail, rb_err
            )),
        };
    }

    let drop_res = run_hidden_cmd(
        "git.exe",
        &["stash", "drop", stash_ref],
        Some(repo_root),
        Duration::from_secs(10),
    )?;
    if !drop_res.success() {
        return Err(format!(
            "Applied changes to worktree but failed dropping temporary stash {}: {}",
            stash_ref,
            drop_res.first_line()
        ));
    }
    Ok(())
}

pub fn inspect_worktree_facts(
    repo_root: &Path,
    worktree_path: &Path,
    branch: &str,
    created_at_rfc3339: Option<&str>,
    active_sessions: usize,
) -> WorktreeFacts {
    let exists = worktree_path.is_dir();
    let mut uncommitted_files = 0usize;
    let mut untracked_files = 0usize;
    let mut branch_only_commits = 0usize;

    if exists {
        if let Ok(st) = run_hidden_cmd(
            "git.exe",
            &["status", "--porcelain"],
            Some(worktree_path),
            Duration::from_secs(8),
        ) {
            if st.success() {
                for line in st.stdout.lines() {
                    if line.trim().is_empty() {
                        continue;
                    }
                    if line.starts_with("?? ") {
                        untracked_files += 1;
                    } else {
                        uncommitted_files += 1;
                    }
                }
            }
        }

        let excl_arg = format!("--exclude={}", branch.trim());
        let rev = run_hidden_cmd(
            "git.exe",
            &["rev-list", "--count", "HEAD", "--not", "--branches", &excl_arg],
            Some(worktree_path),
            Duration::from_secs(8),
        );
        if let Ok(r) = rev {
            if r.success() {
                branch_only_commits = r.stdout.trim().parse::<usize>().unwrap_or(0);
            }
        }
        if branch_only_commits == 0 {
            if let Some(main_br) = read_git_branch_fast(repo_root) {
                if main_br != branch.trim() {
                    let range = format!("{}..HEAD", main_br);
                    if let Ok(r) = run_hidden_cmd(
                        "git.exe",
                        &["rev-list", "--count", &range],
                        Some(worktree_path),
                        Duration::from_secs(8),
                    ) {
                        if r.success() {
                            branch_only_commits = r.stdout.trim().parse::<usize>().unwrap_or(0);
                        }
                    }
                }
            }
        }
    }

    let age_days = compute_age_days(created_at_rfc3339, worktree_path);
    WorktreeFacts {
        worktree_path: worktree_path.to_string_lossy().to_string(),
        branch: branch.to_string(),
        repo_root: repo_root.to_string_lossy().to_string(),
        uncommitted_files,
        untracked_files,
        branch_only_commits,
        active_sessions,
        age_days,
        stale_warning_gt_7d: age_days >= 7,
        exists,
    }
}

fn compute_age_days(created_at_rfc3339: Option<&str>, fallback_dir: &Path) -> u64 {
    if let Some(raw) = created_at_rfc3339.map(str::trim).filter(|s| !s.is_empty()) {
        if let Ok(dt) = chrono::DateTime::parse_from_rfc3339(raw) {
            let secs = chrono::Utc::now()
                .signed_duration_since(dt.with_timezone(&chrono::Utc))
                .num_seconds();
            if secs > 0 {
                return (secs as u64) / 86_400;
            }
            return 0;
        }
    }
    if let Ok(meta) = fs::metadata(fallback_dir) {
        if let Ok(created) = meta.created().or_else(|_| meta.modified()) {
            if let Ok(el) = created.elapsed() {
                return el.as_secs() / 86_400;
            }
        }
    }
    0
}

pub fn merge_worktree(
    repo_root: &Path,
    branch: &str,
    dry_run: bool,
) -> Result<WorktreeMergeResult, String> {
    let clean_branch = validate_branch_name(branch)?;
    let range = format!("HEAD..{}", clean_branch);
    let commits_to_merge = run_hidden_cmd(
        "git.exe",
        &["rev-list", "--count", &range],
        Some(repo_root),
        Duration::from_secs(10),
    )
    .ok()
    .filter(|r| r.success())
    .and_then(|r| r.stdout.trim().parse::<usize>().ok())
    .unwrap_or(0);

    let commit_subjects = run_hidden_cmd(
        "git.exe",
        &["log", "--format=%s", "-n", "20", &range],
        Some(repo_root),
        Duration::from_secs(10),
    )
    .ok()
    .filter(|r| r.success())
    .map(|r| {
        r.stdout
            .lines()
            .map(|l| l.trim().to_string())
            .filter(|l| !l.is_empty())
            .collect::<Vec<String>>()
    })
    .unwrap_or_default();

    // Mandatory `git merge-tree --write-tree --name-only` dry-run first
    let mt = run_hidden_cmd(
        "git.exe",
        &["merge-tree", "--write-tree", "--name-only", "HEAD", &clean_branch],
        Some(repo_root),
        Duration::from_secs(20),
    )?;
    let has_conflicts = !mt.success();
    let mut conflict_files = Vec::new();
    if has_conflicts {
        for line in mt.stdout.lines().skip(1) {
            let trimmed = line.trim();
            if trimmed.is_empty() {
                break;
            }
            if !conflict_files.iter().any(|f| f == trimmed) {
                conflict_files.push(trimmed.to_string());
            }
        }
        if conflict_files.is_empty() {
            for line in mt.stdout.lines().chain(mt.stderr.lines()) {
                if let Some(idx) = line.rfind(" in ") {
                    let path_part = line[idx + 4..].trim();
                    if !path_part.is_empty() && !conflict_files.iter().any(|f| f == path_part) {
                        conflict_files.push(path_part.to_string());
                    }
                }
            }
        }
    }

    if dry_run {
        let message = if has_conflicts {
            format!(
                "Merge dry-run detected conflicts in {} file(s)",
                conflict_files.len()
            )
        } else {
            format!(
                "Merge dry-run clean: {} commit(s) ready to merge",
                commits_to_merge
            )
        };
        return Ok(WorktreeMergeResult {
            dry_run: true,
            has_conflicts,
            conflict_files,
            commits_to_merge,
            commit_subjects,
            merged: false,
            message,
        });
    }

    if has_conflicts {
        return Ok(WorktreeMergeResult {
            dry_run: false,
            has_conflicts: true,
            conflict_files,
            commits_to_merge,
            commit_subjects,
            merged: false,
            message: "Merge blocked: conflicts detected during git merge-tree dry-run".to_string(),
        });
    }

    let merge_res = run_hidden_cmd(
        "git.exe",
        &["merge", "--no-ff", "--no-edit", &clean_branch],
        Some(repo_root),
        Duration::from_secs(25),
    )?;
    if !merge_res.success() {
        let _ = run_hidden_cmd(
            "git.exe",
            &["merge", "--abort"],
            Some(repo_root),
            Duration::from_secs(10),
        );
        return Err(format!("git merge failed: {}", merge_res.first_line()));
    }
    invalidate_git_status_cache(repo_root);

    Ok(WorktreeMergeResult {
        dry_run: false,
        has_conflicts: false,
        conflict_files: Vec::new(),
        commits_to_merge,
        commit_subjects,
        merged: true,
        message: format!("Merged '{}' ({} commit(s))", clean_branch, commits_to_merge),
    })
}

pub fn remove_worktree(
    repo_root: &Path,
    worktree_path: &Path,
    branch: Option<&str>,
) -> Result<WorktreeRemoveResult, String> {
    let wt_str = worktree_path.to_string_lossy().to_string();
    let rm_res = run_hidden_cmd(
        "git.exe",
        &["worktree", "remove", "--force", &wt_str],
        Some(repo_root),
        Duration::from_secs(15),
    );
    let mut removed = rm_res.as_ref().map(|r| r.success()).unwrap_or(false);
    if worktree_path.exists() {
        if fs::remove_dir_all(worktree_path).is_ok() {
            removed = true;
        }
    } else {
        removed = true;
    }

    let prune_res = run_hidden_cmd(
        "git.exe",
        &["worktree", "prune"],
        Some(repo_root),
        Duration::from_secs(10),
    );
    let pruned = prune_res.map(|r| r.success()).unwrap_or(false);

    let mut branch_deleted = false;
    let br_name = branch.unwrap_or("").trim().to_string();
    if br_name.starts_with("gr/") {
        if let Ok(del) = run_hidden_cmd(
            "git.exe",
            &["branch", "-D", &br_name],
            Some(repo_root),
            Duration::from_secs(10),
        ) {
            branch_deleted = del.success();
        }
    }

    invalidate_git_status_cache(repo_root);
    invalidate_git_status_cache(worktree_path);

    Ok(WorktreeRemoveResult {
        removed,
        worktree_path: wt_str,
        branch: br_name,
        pruned,
        branch_deleted,
        message: if removed {
            "Worktree removed and pruned".to_string()
        } else {
            "Worktree could not be fully removed".to_string()
        },
    })
}

// ---------------------------------------------------------------------------
// Sprint 23 (EC-91): Diff Hunks, Scratch GIT_INDEX_FILE Partial Commit, Push Diagnosis
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DiffHunk {
    pub hunk_id: String,
    pub file: String,
    pub header: String,
    pub old_start: usize,
    pub old_count: usize,
    pub new_start: usize,
    pub new_count: usize,
    pub lines: Vec<String>,
    pub patch_text: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PartialCommitResult {
    pub commit_oid: String,
    pub committed_hunks: usize,
    pub warnings: Vec<String>,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PushDiagnosis {
    pub kind: String,
    pub summary: String,
    pub recommended_action: String,
    pub actions: Vec<String>,
    pub raw_error: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PushRecoverResult {
    pub ok: bool,
    pub action: String,
    pub output: String,
    #[serde(default)]
    pub diagnosis: Option<PushDiagnosis>,
}

struct ScratchIndexGuard {
    path: PathBuf,
}

impl Drop for ScratchIndexGuard {
    fn drop(&mut self) {
        let _ = fs::remove_file(&self.path);
    }
}

fn parse_hunk_range_token(token: &str) -> (usize, usize) {
    let clean = token.trim_start_matches(['-', '+']);
    if let Some((a, b)) = clean.split_once(',') {
        (a.parse().unwrap_or(1), b.parse().unwrap_or(1))
    } else {
        (clean.parse().unwrap_or(1), 1)
    }
}

pub fn parse_unified_diff_hunks(diff_text: &str) -> Vec<DiffHunk> {
    let mut hunks = Vec::new();
    let mut cur_file = String::new();
    let mut cur_file_header: Vec<String> = Vec::new();
    let mut cur_hunk_header: Option<String> = None;
    let mut cur_lines: Vec<String> = Vec::new();
    let mut idx = 0usize;

    let flush_hunk = |hunks: &mut Vec<DiffHunk>,
                      idx: &mut usize,
                      file: &str,
                      file_hdr: &[String],
                      hunk_hdr: &mut Option<String>,
                      lines: &mut Vec<String>| {
        if let Some(hdr) = hunk_hdr.take() {
            let parts: Vec<&str> = hdr.split_whitespace().collect();
            let (old_start, old_count) = parts.get(1).map(|t| parse_hunk_range_token(t)).unwrap_or((1, 0));
            let (new_start, new_count) = parts.get(2).map(|t| parse_hunk_range_token(t)).unwrap_or((1, 0));
            let mut patch = String::new();
            for fh in file_hdr {
                patch.push_str(fh);
                patch.push('\n');
            }
            patch.push_str(&hdr);
            patch.push('\n');
            for l in lines.iter() {
                patch.push_str(l);
                patch.push('\n');
            }
            let hunk_id = format!("hunk_{}_{}", *idx, old_start);
            *idx += 1;
            hunks.push(DiffHunk {
                hunk_id,
                file: file.to_string(),
                header: hdr,
                old_start,
                old_count,
                new_start,
                new_count,
                lines: std::mem::take(lines),
                patch_text: patch,
            });
        }
    };

    for raw_line in diff_text.lines() {
        let line = raw_line.trim_end_matches('\r');
        if line.starts_with("diff --git ") {
            flush_hunk(&mut hunks, &mut idx, &cur_file, &cur_file_header, &mut cur_hunk_header, &mut cur_lines);
            cur_file_header.clear();
            cur_file_header.push(line.to_string());
            if let Some((_, b_part)) = line.rsplit_once(" b/") {
                cur_file = b_part.to_string();
            }
        } else if line.starts_with("index ")
            || line.starts_with("--- ")
            || line.starts_with("+++ ")
            || line.starts_with("new file mode")
            || line.starts_with("deleted file mode")
        {
            if cur_hunk_header.is_none() {
                cur_file_header.push(line.to_string());
                if let Some(p) = line.strip_prefix("+++ b/") {
                    cur_file = p.to_string();
                }
            } else {
                cur_lines.push(line.to_string());
            }
        } else if line.starts_with("@@ ") {
            flush_hunk(&mut hunks, &mut idx, &cur_file, &cur_file_header, &mut cur_hunk_header, &mut cur_lines);
            cur_hunk_header = Some(line.to_string());
        } else if cur_hunk_header.is_some() {
            cur_lines.push(line.to_string());
        }
    }
    flush_hunk(&mut hunks, &mut idx, &cur_file, &cur_file_header, &mut cur_hunk_header, &mut cur_lines);
    hunks
}

pub fn list_working_tree_hunks(repo_root: &Path) -> Result<Vec<DiffHunk>, String> {
    let has_head = run_hidden_cmd(
        "git.exe",
        &["rev-parse", "--verify", "HEAD"],
        Some(repo_root),
        Duration::from_secs(10),
    )
    .map(|o| o.success())
    .unwrap_or(false);
    let args = if has_head {
        vec!["diff", "--no-color", "-U3", "HEAD"]
    } else {
        vec!["diff", "--no-color", "-U3"]
    };
    let out = run_hidden_cmd("git.exe", &args, Some(repo_root), Duration::from_secs(15))?;
    if !out.success() {
        return Err(format!("git diff failed: {}", out.first_line()));
    }
    Ok(parse_unified_diff_hunks(&out.stdout))
}

fn extract_identifiers(s: &str) -> std::collections::HashSet<String> {
    s.split(|c: char| !c.is_ascii_alphanumeric() && c != '_')
        .filter(|tok| tok.len() >= 3 && tok.chars().next().is_some_and(|c| c.is_ascii_alphabetic() || c == '_'))
        .map(str::to_string)
        .collect()
}

pub fn detect_partial_commit_build_break(all_hunks: &[DiffHunk], selected_ids: &[String]) -> Vec<String> {
    let selected_set: std::collections::HashSet<&str> = selected_ids.iter().map(String::as_str).collect();
    let mut warnings = Vec::new();
    let mut by_file: HashMap<&str, (Vec<&DiffHunk>, Vec<&DiffHunk>)> = HashMap::new();
    for h in all_hunks {
        let entry = by_file.entry(h.file.as_str()).or_default();
        if selected_set.contains(h.hunk_id.as_str()) {
            entry.0.push(h);
        } else {
            entry.1.push(h);
        }
    }

    for (file, (sel, unsel)) in by_file {
        if sel.is_empty() || unsel.is_empty() {
            continue;
        }
        let mut added_in_unsel = std::collections::HashSet::new();
        for u in &unsel {
            for l in &u.lines {
                if let Some(code) = l.strip_prefix('+') {
                    added_in_unsel.extend(extract_identifiers(code));
                }
            }
        }
        let mut referenced_in_sel = Vec::new();
        for s in &sel {
            for l in &s.lines {
                if let Some(code) = l.strip_prefix('+') {
                    for ident in extract_identifiers(code) {
                        if added_in_unsel.contains(&ident)
                            && !matches!(ident.as_str(), "fn" | "let" | "pub" | "val" | "var" | "const" | "return" | "use" | "import")
                            && !referenced_in_sel.contains(&ident)
                        {
                            referenced_in_sel.push(ident);
                        }
                    }
                }
            }
        }
        if !referenced_in_sel.is_empty() {
            warnings.push(format!(
                "Partial commit risk in '{}': selected hunk uses identifier(s) [{}] added in unselected hunk(s).",
                file,
                referenced_in_sel.into_iter().take(4).collect::<Vec<_>>().join(", ")
            ));
        }
    }
    warnings
}

fn run_git_with_scratch_index(
    repo_root: &Path,
    scratch_index: &Path,
    args: &[&str],
    stdin_bytes: Option<&[u8]>,
) -> Result<std::process::Output, String> {
    use std::io::Write;
    use std::process::{Command, Stdio};
    let mut cmd = Command::new("git.exe");
    cmd.args(args)
        .current_dir(repo_root)
        .env("GIT_INDEX_FILE", scratch_index)
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());
    if stdin_bytes.is_some() {
        cmd.stdin(Stdio::piped());
    } else {
        cmd.stdin(Stdio::null());
    }
    #[cfg(windows)]
    {
        use std::os::windows::process::CommandExt;
        cmd.creation_flags(effective_hidden_creation_flags());
    }
    let mut child = cmd.spawn().map_err(|e| format!("Failed spawning git.exe: {}", e))?;
    if let Some(input) = stdin_bytes {
        if let Some(mut sin) = child.stdin.take() {
            sin.write_all(input)
                .map_err(|e| format!("Failed writing patch to git apply: {}", e))?;
        }
    }
    child
        .wait_with_output()
        .map_err(|e| format!("Failed waiting on git.exe: {}", e))
}

/// Performs an atomic partial-hunk commit using an isolated `GIT_INDEX_FILE` scratch path
/// (never modifying the repo's real `.git/index`).
pub fn partial_hunk_commit(
    repo_root: &Path,
    selected_hunk_ids: &[String],
    message: &str,
) -> Result<PartialCommitResult, String> {
    let msg = message.trim();
    if msg.is_empty() {
        return Err("Commit message is required".to_string());
    }
    if selected_hunk_ids.is_empty() {
        return Err("Select at least one hunk to commit".to_string());
    }
    let all_hunks = list_working_tree_hunks(repo_root)?;
    let selected_set: std::collections::HashSet<&str> =
        selected_hunk_ids.iter().map(String::as_str).collect();
    let chosen: Vec<&DiffHunk> = all_hunks
        .iter()
        .filter(|h| selected_set.contains(h.hunk_id.as_str()))
        .collect();
    if chosen.is_empty() {
        return Err("No matching diff hunks found for commit".to_string());
    }

    let warnings = detect_partial_commit_build_break(&all_hunks, selected_hunk_ids);

    // IMPORTANT: Scratch index file MUST NOT exist on disk before `git read-tree HEAD`.
    let nanos = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_nanos())
        .unwrap_or(0);
    let scratch_path = std::env::temp_dir().join(format!(
        "gr_scratch_idx_{}_{}",
        std::process::id(),
        nanos
    ));
    let _ = fs::remove_file(&scratch_path);
    let _guard = ScratchIndexGuard {
        path: scratch_path.clone(),
    };

    let head_check = run_hidden_cmd(
        "git.exe",
        &["rev-parse", "--verify", "HEAD"],
        Some(repo_root),
        Duration::from_secs(10),
    )?;
    let has_head = head_check.success();
    let head_oid = head_check.stdout.trim().to_string();

    if has_head {
        let rt = run_git_with_scratch_index(repo_root, &scratch_path, &["read-tree", "HEAD"], None)?;
        if !rt.status.success() {
            return Err(format!(
                "git read-tree HEAD failed: {}",
                String::from_utf8_lossy(&rt.stderr).trim()
            ));
        }
    }

    // Group chosen hunks by file so each file header precedes all its hunks
    let mut combined_patch = String::new();
    let mut by_file: HashMap<&str, Vec<&DiffHunk>> = HashMap::new();
    for h in &chosen {
        by_file.entry(h.file.as_str()).or_default().push(h);
    }
    for (_, list) in by_file {
        if let Some(first) = list.first() {
            if let Some((hdr_part, _)) = first.patch_text.split_once("\n@@ ") {
                combined_patch.push_str(hdr_part);
                combined_patch.push('\n');
            }
            for h in list {
                combined_patch.push_str(&h.header);
                combined_patch.push('\n');
                for l in &h.lines {
                    combined_patch.push_str(l);
                    combined_patch.push('\n');
                }
            }
        }
    }

    let app = run_git_with_scratch_index(
        repo_root,
        &scratch_path,
        &["apply", "--cached", "--unidiff-zero", "-"],
        Some(combined_patch.as_bytes()),
    )?;
    if !app.status.success() {
        return Err(format!(
            "git apply --cached on scratch index failed: {}",
            String::from_utf8_lossy(&app.stderr).trim()
        ));
    }

    let wt = run_git_with_scratch_index(repo_root, &scratch_path, &["write-tree"], None)?;
    if !wt.status.success() {
        return Err(format!(
            "git write-tree failed: {}",
            String::from_utf8_lossy(&wt.stderr).trim()
        ));
    }
    let tree_oid = String::from_utf8_lossy(&wt.stdout).trim().to_string();

    let mut commit_args = vec!["commit-tree", tree_oid.as_str()];
    if has_head {
        commit_args.push("-p");
        commit_args.push(head_oid.as_str());
    }
    commit_args.push("-m");
    commit_args.push(msg);

    let ct = run_git_with_scratch_index(repo_root, &scratch_path, &commit_args, None)?;
    if !ct.status.success() {
        return Err(format!(
            "git commit-tree failed: {}",
            String::from_utf8_lossy(&ct.stderr).trim()
        ));
    }
    let commit_oid = String::from_utf8_lossy(&ct.stdout).trim().to_string();

    let upd = run_git_with_scratch_index(
        repo_root,
        &scratch_path,
        &["update-ref", "HEAD", commit_oid.as_str()],
        None,
    )?;
    if !upd.status.success() {
        return Err(format!(
            "git update-ref HEAD failed: {}",
            String::from_utf8_lossy(&upd.stderr).trim()
        ));
    }
    invalidate_git_status_cache(repo_root);

    Ok(PartialCommitResult {
        commit_oid: commit_oid.clone(),
        committed_hunks: chosen.len(),
        warnings,
        message: format!("Committed {} hunk(s) -> {}", chosen.len(), commit_oid.chars().take(8).collect::<String>()),
    })
}

pub fn diagnose_git_push_error(stderr: &str) -> PushDiagnosis {
    let lower = stderr.to_ascii_lowercase();
    let (kind, summary, rec, actions) = if lower.contains("non-fast-forward")
        || lower.contains("fetch first")
        || lower.contains("rejected") && lower.contains("behind")
    {
        (
            "behind",
            "Remote branch has newer commits ahead of your local branch.",
            "pull_and_push",
            vec!["pull_and_push".into()],
        )
    } else if lower.contains("host key verification failed")
        || lower.contains("the authenticity of host")
    {
        (
            "host_key_unknown",
            "SSH host key is not trusted in known_hosts on this PC.",
            "trust_host_key",
            vec!["trust_host_key".into(), "switch_https".into()],
        )
    } else if lower.contains("permission denied (publickey)") || lower.contains("could not read from remote repository") && lower.contains("ssh") {
        (
            "ssh_key_refused",
            "SSH key authentication failed; switching remote URL to HTTPS or fixing ssh-agent is recommended.",
            "switch_https",
            vec!["switch_https".into()],
        )
    } else if lower.contains("authentication failed")
        || lower.contains("invalid username or password")
        || lower.contains("could not read username")
    {
        (
            "https_auth",
            "HTTPS credentials missing or expired on the PC git credential helper.",
            "open_draft_pr",
            vec!["open_draft_pr".into()],
        )
    } else if lower.contains("no configured push destination")
        || lower.contains("no upstream branch")
        || lower.contains("has no upstream")
    {
        (
            "no_remote",
            "Current branch has no upstream tracking remote configured.",
            "pull_and_push",
            vec!["pull_and_push".into(), "open_draft_pr".into()],
        )
    } else if lower.contains("not currently on a branch") || lower.contains("detached") {
        (
            "detached",
            "Repository is in detached HEAD state; create or checkout a branch first.",
            "none",
            vec!["open_draft_pr".into()],
        )
    } else if lower.contains("hook declined") || lower.contains("pre-push") || lower.contains("protected branch") {
        (
            "hook_rejected",
            "Remote hook or branch protection rejected direct push; open a draft PR on a feature branch instead.",
            "open_draft_pr",
            vec!["open_draft_pr".into()],
        )
    } else {
        (
            "unknown",
            "Git push failed. Review stderr output or pull latest changes.",
            "pull_and_push",
            vec!["pull_and_push".into()],
        )
    };
    PushDiagnosis {
        kind: kind.to_string(),
        summary: summary.to_string(),
        recommended_action: rec.to_string(),
        actions,
        raw_error: stderr.trim().to_string(),
    }
}

pub fn recover_git_push(
    repo_root: &Path,
    action: &str,
    remote: Option<&str>,
) -> Result<PushRecoverResult, String> {
    let remote_name = remote.map(str::trim).filter(|s| !s.is_empty()).unwrap_or("origin");
    match action {
        "pull_and_push" => {
            let pull = run_hidden_cmd(
                "git.exe",
                &["pull", "--rebase", "--autostash"],
                Some(repo_root),
                Duration::from_secs(30),
            )?;
            if !pull.success() {
                return Ok(PushRecoverResult {
                    ok: false,
                    action: action.to_string(),
                    output: format!("git pull --rebase failed: {}", pull.first_line()),
                    diagnosis: Some(diagnose_git_push_error(&pull.stderr)),
                });
            }
            let branch = read_git_branch_fast(repo_root).unwrap_or_default();
            let push_args = if branch.is_empty() || branch == "HEAD" {
                vec!["push"]
            } else {
                vec!["push", "-u", remote_name, branch.as_str()]
            };
            let push = run_hidden_cmd("git.exe", &push_args, Some(repo_root), Duration::from_secs(30))?;
            invalidate_git_status_cache(repo_root);
            if push.success() {
                Ok(PushRecoverResult {
                    ok: true,
                    action: action.to_string(),
                    output: format!("{}\n{}", pull.stdout.trim(), push.stderr.trim()).trim().to_string(),
                    diagnosis: None,
                })
            } else {
                let err_txt = format!("{} {}", push.stdout, push.stderr);
                Ok(PushRecoverResult {
                    ok: false,
                    action: action.to_string(),
                    output: err_txt.trim().to_string(),
                    diagnosis: Some(diagnose_git_push_error(&err_txt)),
                })
            }
        }
        "switch_https" => {
            let get_url = run_hidden_cmd(
                "git.exe",
                &["remote", "get-url", remote_name],
                Some(repo_root),
                Duration::from_secs(10),
            )?;
            let cur_url = get_url.stdout.trim();
            if !cur_url.starts_with("git@") {
                return Err(format!("Remote '{}' URL '{}' is not an SSH git@ URL", remote_name, cur_url));
            }
            let after_at = &cur_url[4..];
            let Some((host, path)) = after_at.split_once(':') else {
                return Err(format!("Cannot convert SSH URL '{}'", cur_url));
            };
            let https_url = format!("https://{}/{}", host, path);
            let set = run_hidden_cmd(
                "git.exe",
                &["remote", "set-url", remote_name, &https_url],
                Some(repo_root),
                Duration::from_secs(10),
            )?;
            if !set.success() {
                return Err(format!("Failed updating remote URL: {}", set.first_line()));
            }
            Ok(PushRecoverResult {
                ok: true,
                action: action.to_string(),
                output: format!("Switched '{}' to {}", remote_name, https_url),
                diagnosis: None,
            })
        }
        "trust_host_key" => {
            Ok(PushRecoverResult {
                ok: true,
                action: action.to_string(),
                output: "Run `ssh-keyscan github.com >> ~/.ssh/known_hosts` on host PC or retry via HTTPS.".to_string(),
                diagnosis: None,
            })
        }
        "open_draft_pr" => {
            let branch = read_git_branch_fast(repo_root).unwrap_or_else(|| "HEAD".to_string());
            let gh_res = run_hidden_cmd(
                "gh.exe",
                &["pr", "create", "--draft", "--fill"],
                Some(repo_root),
                Duration::from_secs(20),
            );
            match gh_res {
                Ok(out) if out.success() => Ok(PushRecoverResult {
                    ok: true,
                    action: action.to_string(),
                    output: out.stdout.trim().to_string(),
                    diagnosis: None,
                }),
                _ => Ok(PushRecoverResult {
                    ok: false,
                    action: action.to_string(),
                    output: format!(
                        "gh CLI unavailable or unauthenticated; push branch '{}' and create draft PR manually.",
                        branch
                    ),
                    diagnosis: None,
                }),
            }
        }
        other => Err(format!("Unsupported push recovery action '{}'", other)),
    }
}


#[cfg(test)]
mod tests {
    use super::*;

    fn init_temp_git_repo(tag: &str) -> (PathBuf, PathBuf) {
        let root = std::env::temp_dir().join(format!(
            "gr_wt_test_{}_{}_{}",
            tag,
            std::process::id(),
            chrono::Utc::now().timestamp_nanos_opt().unwrap_or(0)
        ));
        let repo = root.join("repo");
        let wt_base = root.join("worktrees");
        let _ = fs::remove_dir_all(&root);
        fs::create_dir_all(&repo).unwrap();

        let cmds: &[&[&str]] = &[
            &["init"],
            &["config", "user.name", "Test User"],
            &["config", "user.email", "test@example.com"],
            &["config", "commit.gpgsign", "false"],
            &["config", "core.autocrlf", "false"],
        ];
        for args in cmds {
            let r = run_hidden_cmd("git.exe", args, Some(&repo), Duration::from_secs(25)).unwrap();
            assert!(
                r.success(),
                "git {:?} failed (code={}, timed_out={}): stdout='{}' stderr='{}'",
                args,
                r.code,
                r.timed_out,
                r.stdout.trim(),
                r.stderr.trim()
            );
        }
        fs::write(repo.join("README.md"), "base line 1\nbase line 2\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "-A"], Some(&repo), Duration::from_secs(25))
            .unwrap()
            .success());
        assert!(run_hidden_cmd(
            "git.exe",
            &["commit", "-m", "chore: initial"],
            Some(&repo),
            Duration::from_secs(25)
        )
        .unwrap()
        .success());
        (root, wt_base)
    }

    #[test]
    fn test_read_git_branch_fast_reads_head_without_git_process() {
        let tmp = std::env::temp_dir().join(format!("gr_git_head_test_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(tmp.join(".git")).unwrap();
        fs::write(tmp.join(".git").join("HEAD"), "ref: refs/heads/feature/phase5\n").unwrap();
        assert_eq!(
            read_git_branch_fast(&tmp).as_deref(),
            Some("feature/phase5")
        );
        fs::write(
            tmp.join(".git").join("HEAD"),
            "93a9fcb1234567890abcdef1234567890abcdef1\n",
        )
        .unwrap();
        assert_eq!(read_git_branch_fast(&tmp).as_deref(), Some("93a9fcb1"));
        let _ = fs::remove_dir_all(&tmp);
    }

    #[test]
    fn test_ec78_worktree_parallel_isolation_and_worktreeinclude_seeding() {
        let (root, wt_base) = init_temp_git_repo("parallel_seed");
        let repo = root.join("repo");

        fs::write(repo.join(".gitignore"), ".env*\ncerts/\n").unwrap();
        fs::write(
            repo.join(".worktreeinclude"),
            ".env.local\ncerts/**/*.pem\n!certs/ignored.pem\n",
        )
        .unwrap();
        fs::write(repo.join(".env.local"), "API_KEY=secret_dev\n").unwrap();
        fs::create_dir_all(repo.join("certs").join("dev")).unwrap();
        fs::write(repo.join("certs").join("dev").join("local.pem"), "CERT").unwrap();
        fs::write(repo.join("certs").join("ignored.pem"), "SKIP").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", ".gitignore", ".worktreeinclude"], Some(&repo), Duration::from_secs(25))
            .unwrap()
            .success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "chore: add gitignore and worktreeinclude"], Some(&repo), Duration::from_secs(25))
            .unwrap()
            .success());

        let wt1 = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_aaaa1111", "antigravity", false).unwrap();
        let wt2 = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_bbbb2222", "claude_code", false).unwrap();

        assert!(wt1.branch.starts_with("gr/agy/"));
        assert!(wt2.branch.starts_with("gr/claude/"));
        assert_ne!(wt1.worktree_path, wt2.worktree_path);

        assert!(Path::new(&wt1.worktree_path).join(".env.local").is_file());
        assert!(Path::new(&wt1.worktree_path).join("certs/dev/local.pem").is_file());
        assert!(!Path::new(&wt1.worktree_path).join("certs/ignored.pem").exists());

        // Parallel independent edits never collide
        fs::write(Path::new(&wt1.worktree_path).join("a.txt"), "from agy").unwrap();
        fs::write(Path::new(&wt2.worktree_path).join("b.txt"), "from claude").unwrap();
        assert!(!Path::new(&wt1.worktree_path).join("b.txt").exists());
        assert!(!Path::new(&wt2.worktree_path).join("a.txt").exists());

        let _ = remove_worktree(&repo, Path::new(&wt1.worktree_path), Some(&wt1.branch));
        let _ = remove_worktree(&repo, Path::new(&wt2.worktree_path), Some(&wt2.branch));
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn test_ec78_carry_changes_success_and_rollback_on_apply_failure() {
        let (root, wt_base) = init_temp_git_repo("carry");
        let repo = root.join("repo");

        // 1. Success path: dirty tracked + untracked file carried cleanly & stash dropped
        fs::write(repo.join("README.md"), "dirty edit\n").unwrap();
        fs::write(repo.join("scratch_untracked.txt"), "new file\n").unwrap();
        let wt = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_carry001", "codex", true).unwrap();
        assert!(wt.carried_changes);
        assert_eq!(
            fs::read_to_string(Path::new(&wt.worktree_path).join("README.md"))
                .unwrap()
                .replace("\r\n", "\n"),
            "dirty edit\n"
        );
        assert!(Path::new(&wt.worktree_path).join("scratch_untracked.txt").is_file());
        let main_st = run_hidden_cmd("git.exe", &["status", "--porcelain"], Some(&repo), Duration::from_secs(25)).unwrap();
        assert!(main_st.stdout.trim().is_empty(), "main repo should be clean after carry: {}", main_st.stdout);
        let stash_list = run_hidden_cmd("git.exe", &["stash", "list"], Some(&repo), Duration::from_secs(25)).unwrap();
        assert!(stash_list.stdout.trim().is_empty(), "temp stash must be dropped on success");

        // 2. Rollback path (`giveBack`): simulate apply failure when target worktree already creates colliding untracked file via `.worktreeinclude`
        fs::write(repo.join(".gitignore"), "shared_secret.txt\n").unwrap();
        fs::write(repo.join(".worktreeinclude"), "shared_secret.txt\n").unwrap();
        fs::write(repo.join("shared_secret.txt"), "from_include\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", ".gitignore", ".worktreeinclude"], Some(&repo), Duration::from_secs(25)).unwrap().success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "chore: include setup"], Some(&repo), Duration::from_secs(25)).unwrap().success());

        // Now modify tracked README AND stage/write an untracked file colliding with seeded `.worktreeinclude` path
        fs::write(repo.join("README.md"), "rollback_me\n").unwrap();
        let _ = remove_worktree(&repo, Path::new(&wt.worktree_path), Some(&wt.branch));

        // Manually verify rollback helper directly: create worktree, create colliding untracked file in wt, stash main change, apply -> must rollback cleanly
        let wt_rb = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_rb000001", "agy", false).unwrap();
        fs::write(Path::new(&wt_rb.worktree_path).join("collide.txt"), "existing in wt\n").unwrap();
        fs::write(repo.join("collide.txt"), "untracked in main\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["stash", "push", "--include-untracked", "-m", "gravity-move-testrb"], Some(&repo), Duration::from_secs(25)).unwrap().success());
        let sref = find_stash_ref_by_tag(&repo, "gravity-move-testrb").unwrap();
        let res = apply_carry_stash_into_worktree(&repo, Path::new(&wt_rb.worktree_path), &wt_rb.branch, &sref);
        assert!(res.is_err());
        assert!(res.unwrap_err().contains("rolled back cleanly"));
        assert!(!Path::new(&wt_rb.worktree_path).exists(), "failed worktree must be cleaned up on rollback");
        assert!(repo.join("collide.txt").is_file(), "main repo untracked file must be restored on rollback");
        assert_eq!(
            fs::read_to_string(repo.join("README.md"))
                .unwrap()
                .replace("\r\n", "\n"),
            "rollback_me\n"
        );

        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn test_ec78_merge_tree_dry_run_conflict_and_clean_merge_and_remove() {
        let (root, wt_base) = init_temp_git_repo("merge");
        let repo = root.join("repo");

        // Conflict branch
        let wt_conf = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_conf0001", "agy", false).unwrap();
        fs::write(Path::new(&wt_conf.worktree_path).join("README.md"), "branch version\nline 2\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "README.md"], Some(Path::new(&wt_conf.worktree_path)), Duration::from_secs(25)).unwrap().success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "feat: branch edit"], Some(Path::new(&wt_conf.worktree_path)), Duration::from_secs(25)).unwrap().success());

        // Main diverges on same file
        fs::write(repo.join("README.md"), "main version\nline 2\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "README.md"], Some(&repo), Duration::from_secs(25)).unwrap().success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "feat: main edit"], Some(&repo), Duration::from_secs(25)).unwrap().success());

        let dry = merge_worktree(&repo, &wt_conf.branch, true).unwrap();
        assert!(dry.dry_run);
        assert!(dry.has_conflicts);
        assert!(dry.conflict_files.iter().any(|f| f == "README.md"), "conflicts: {:?}", dry.conflict_files);
        assert!(!dry.merged);
        assert_eq!(
            fs::read_to_string(repo.join("README.md"))
                .unwrap()
                .replace("\r\n", "\n"),
            "main version\nline 2\n"
        );

        // Force-less merge attempt must be blocked
        let blocked = merge_worktree(&repo, &wt_conf.branch, false).unwrap();
        assert!(blocked.has_conflicts);
        assert!(!blocked.merged);

        // Clean branch merge + facts + removal
        let wt_clean = create_worktree_in_base(&repo, &wt_base, "proj1", "sess_clean001", "claude", false).unwrap();
        fs::write(Path::new(&wt_clean.worktree_path).join("feature.rs"), "pub fn ok() {}\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "feature.rs"], Some(Path::new(&wt_clean.worktree_path)), Duration::from_secs(25)).unwrap().success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "feat: add feature.rs"], Some(Path::new(&wt_clean.worktree_path)), Duration::from_secs(25)).unwrap().success());
        fs::write(Path::new(&wt_clean.worktree_path).join("wip.txt"), "wip").unwrap();

        let ten_days_ago = (chrono::Utc::now() - chrono::Duration::days(10)).to_rfc3339();
        let facts = inspect_worktree_facts(
            &repo,
            Path::new(&wt_clean.worktree_path),
            &wt_clean.branch,
            Some(&ten_days_ago),
            1,
        );
        assert_eq!(facts.untracked_files, 1);
        assert_eq!(facts.branch_only_commits, 1);
        assert_eq!(facts.active_sessions, 1);
        assert!(facts.stale_warning_gt_7d);

        let dry_ok = merge_worktree(&repo, &wt_clean.branch, true).unwrap();
        assert!(!dry_ok.has_conflicts);
        assert_eq!(dry_ok.commits_to_merge, 1);

        let merged = merge_worktree(&repo, &wt_clean.branch, false).unwrap();
        assert!(merged.merged);
        assert!(repo.join("feature.rs").is_file());

        let rm = remove_worktree(&repo, Path::new(&wt_clean.worktree_path), Some(&wt_clean.branch)).unwrap();
        assert!(rm.removed);
        assert!(rm.branch_deleted);
        assert!(!Path::new(&wt_clean.worktree_path).exists());

        let _ = remove_worktree(&repo, Path::new(&wt_conf.worktree_path), Some(&wt_conf.branch));
        let _ = fs::remove_dir_all(&root);
    }

    #[test]
    fn test_ec91_scratch_index_partial_hunk_commit_build_break_and_push_diagnosis() {
        let (root, _wt) = init_temp_git_repo("ec91_partial");
        let repo = root.join("repo");

        // Record real .git/index bytes before any partial commit
        let git_index_path = repo.join(".git").join("index");
        let index_before = fs::read(&git_index_path).unwrap();

        // Write a Rust file with 2 distant sections so `git diff -U3` creates 2 distinct hunks
        let mut lines = Vec::new();
        lines.push("fn existing_top() -> i32 { 1 }".to_string());
        for i in 0..30 {
            lines.push(format!("fn pad_{}() {{}}", i));
        }
        lines.push("fn existing_bottom() -> i32 { 2 }".to_string());
        fs::write(repo.join("lib_demo.rs"), lines.join("\n") + "\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "lib_demo.rs"], Some(&repo), Duration::from_secs(20)).unwrap().success());
        assert!(run_hidden_cmd("git.exe", &["commit", "-m", "init lib_demo"], Some(&repo), Duration::from_secs(20)).unwrap().success());
        let index_after_baseline = fs::read(&git_index_path).unwrap();
        let _ = index_before;

        // Also stage an unrelated change in `.git/index` to prove scratch GIT_INDEX_FILE never touches it!
        fs::write(repo.join("unrelated.txt"), "staged_in_real_index\n").unwrap();
        assert!(run_hidden_cmd("git.exe", &["add", "unrelated.txt"], Some(&repo), Duration::from_secs(20)).unwrap().success());
        let real_index_snapshot = fs::read(&git_index_path).unwrap();

        // Modify both distant regions so Hunk 1 references `helper_added()` declared in Hunk 2
        lines[0] = "fn existing_top() -> i32 { helper_added() }".to_string();
        lines[31] = "fn helper_added() -> i32 { 42 }".to_string();
        fs::write(repo.join("lib_demo.rs"), lines.join("\n") + "\n").unwrap();

        let hunks = list_working_tree_hunks(&repo).unwrap();
        let lib_hunks: Vec<_> = hunks.iter().filter(|h| h.file == "lib_demo.rs").cloned().collect();
        assert_eq!(lib_hunks.len(), 2, "Expected 2 separate diff hunks in lib_demo.rs, got {:?}", lib_hunks.len());

        // Select ONLY hunk 0 of lib_demo.rs -> build-break detector must warn because `helper_added` is in unselected hunk 1
        let selected_ids = vec![lib_hunks[0].hunk_id.clone()];
        let warnings = detect_partial_commit_build_break(&lib_hunks, &selected_ids);
        assert!(!warnings.is_empty(), "Expected build-break warning for split symbol `helper_added`");

        // Commit ONLY hunk 0 using scratch GIT_INDEX_FILE (real .git/index must remain 100% untouched!)
        let committed = partial_hunk_commit(&repo, &selected_ids, "feat: top call only").unwrap();
        assert_eq!(committed.committed_hunks, 1);
        assert!(!committed.commit_oid.is_empty());
        assert_eq!(
            fs::read(&git_index_path).unwrap(),
            real_index_snapshot,
            "Real .git/index must never be modified by scratch GIT_INDEX_FILE partial commit"
        );
        assert_ne!(index_after_baseline, real_index_snapshot);

        // Structured Push Diagnosis across all 7 error kinds
        assert_eq!(diagnose_git_push_error("! [rejected] main -> main (non-fast-forward)").kind, "behind");
        assert_eq!(diagnose_git_push_error("git@github.com: Permission denied (publickey).").kind, "ssh_key_refused");
        assert_eq!(diagnose_git_push_error("remote: Invalid username or password. Authentication failed").kind, "https_auth");
        assert_eq!(diagnose_git_push_error("Host key verification failed.").kind, "host_key_unknown");
        assert_eq!(diagnose_git_push_error("fatal: No configured push destination.").kind, "no_remote");
        assert_eq!(diagnose_git_push_error("fatal: You are not currently on a branch.").kind, "detached");
        assert_eq!(diagnose_git_push_error("remote: error: hook declined to update refs/heads/main").kind, "hook_rejected");

        let _ = fs::remove_dir_all(&root);
    }
}
