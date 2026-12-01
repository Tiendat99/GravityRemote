use std::fs;
use std::path::Path;
use std::time::Duration;

use serde::{Deserialize, Serialize};

use gravity_remote_core::win::run_hidden_cmd;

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

pub fn get_git_status_summary(project_dir: &Path) -> (Option<String>, bool) {
    let branch_res = run_hidden_cmd(
        "git.exe",
        &["rev-parse", "--abbrev-ref", "HEAD"],
        Some(project_dir),
        Duration::from_secs(5),
    );
    let branch = branch_res
        .ok()
        .filter(|r| r.success())
        .map(|r| r.stdout.trim().to_string())
        .filter(|s| !s.is_empty());

    if branch.is_none() {
        return (None, false);
    }

    let status_res = run_hidden_cmd(
        "git.exe",
        &["status", "--short"],
        Some(project_dir),
        Duration::from_secs(5),
    );
    let dirty = status_res
        .ok()
        .filter(|r| r.success())
        .map(|r| !r.stdout.trim().is_empty())
        .unwrap_or(false);

    (branch, dirty)
}

pub fn get_project_diff(project_dir: &Path) -> ProjectDiff {
    get_project_diff_scoped(project_dir, None, 250_000)
}

pub fn get_project_diff_scoped(
    project_dir: &Path,
    file_filter: Option<&str>,
    max_bytes: usize,
) -> ProjectDiff {
    let (branch_opt, _) = get_git_status_summary(project_dir);
    let branch = branch_opt.unwrap_or_else(|| "not-a-git-repo".to_string());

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
    if res.success() {
        Ok(res.stdout.trim().to_string())
    } else {
        Err(format!("git pull failed: {}", res.first_line()))
    }
}

pub fn git_push(project_dir: &Path) -> Result<String, String> {
    let res = run_hidden_cmd("git.exe", &["push"], Some(project_dir), Duration::from_secs(30))?;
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
