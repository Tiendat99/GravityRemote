use std::collections::HashMap;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Mutex, OnceLock};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use gravity_remote_core::win::run_hidden_cmd;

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

#[cfg(test)]
mod tests {
    use super::*;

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
}
