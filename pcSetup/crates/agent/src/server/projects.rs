use std::fs;
use std::net::SocketAddr;
use std::path::Path;
use std::time::Duration;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::{
    add_or_update_managed_project, discover_antigravity_capabilities,
    discover_projects_with_config, edit_managed_project, list_project_tree,
    remove_managed_project, resolve_project_with_config, resolve_safe_project_file_with_config,
    save_config, DiscoveredMcpServer, DiscoveredSkill, ProjectInfo,
};
use gravity_remote_core::providers::claude::discover_claude_capabilities;
use gravity_remote_core::providers::codex::discover_codex_capabilities;
use gravity_remote_core::providers::ProviderId;
use gravity_remote_core::win::run_hidden_cmd;

use crate::danger::{evaluate_project_mcp_trust, McpTrustState};
use crate::git_service;
use super::{verify_bearer_header, AppState};

fn serialize_project_json(
    p: ProjectInfo,
    active_session_count: usize,
    conversation_count: usize,
    allow_git_spawn: bool,
) -> Value {
    let (branch, dirty) = if p.is_git {
        git_service::get_git_status_cached(Path::new(&p.path), allow_git_spawn)
    } else {
        (None, false)
    };
    json!({
        "id": p.id,
        "name": p.name,
        "path": p.path,
        "git_branch": branch,
        "dirty": dirty,
        "source": p.source,
        "is_managed": p.is_managed,
        "pinned": p.pinned,
        "default_model": p.default_model,
        "default_mode": p.default_mode,
        "active_session_count": active_session_count,
        "conversation_count": conversation_count,
    })
}

pub(super) async fn api_projects(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let sessions = state.sessions.list_sessions();
    let conv_counts = state.sessions.cached_conversation_counts();

    let gaming_mode = state.sessions.is_gaming_mode();

    let list = tokio::task::spawn_blocking(move || {
        let projects = discover_projects_with_config(&cfg_snap);
        projects
            .into_iter()
            .map(|p| {
                let active_cnt = sessions
                    .iter()
                    .filter(|s| s.project_id == p.id && s.status != "closed")
                    .count();
                let conv_cnt = conv_counts.get(&p.id).copied().unwrap_or(active_cnt);
                // Avoid spawning 2xN git.exe processes when listing projects; branch comes from .git/HEAD!
                serialize_project_json(p, active_cnt, conv_cnt, false)
            })
            .collect::<Vec<Value>>()
    })
    .await
    .unwrap_or_default();

    Ok(Json(json!({ "projects": list, "gaming_mode": gaming_mode })))
}

#[derive(Deserialize)]
pub(super) struct CreateProjectReq {
    path: String,
    #[serde(default)]
    name: Option<String>,
    #[serde(default)]
    source: Option<String>,
    #[serde(default)]
    default_model: Option<String>,
    #[serde(default)]
    default_mode: Option<String>,
    #[serde(default)]
    pinned: Option<bool>,
    #[serde(default)]
    create_if_missing: bool,
    #[serde(default)]
    init_git: bool,
}

pub(super) async fn api_create_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(body): Json<CreateProjectReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let persist = state.persist_state;
    let source = body
        .source
        .as_deref()
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or("custom")
        .to_string();

    state.sync_config_from_disk_if_changed();
    let proj = {
        let mut cfg = state.config.write().unwrap();
        let added = add_or_update_managed_project(
            &mut cfg,
            &body.path,
            body.name.as_deref(),
            &source,
            body.default_model,
            body.default_mode,
            body.pinned,
            body.create_if_missing,
        )
        .map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        added
    };
    state.mark_config_saved();

    if body.init_git && !proj.is_git {
        let p_path = proj.path.clone();
        let _ = tokio::task::spawn_blocking(move || {
            run_hidden_cmd("git.exe", &["init"], Some(Path::new(&p_path)), Duration::from_secs(10))
        })
        .await;
    }

    state.sessions.notify_projects_updated();
    let proj_json = tokio::task::spawn_blocking(move || {
        let mut updated = proj;
        updated.is_git = Path::new(&updated.path).join(".git").exists();
        serialize_project_json(updated, 0, 0, false)
    })
    .await
    .unwrap_or_else(|_| json!({}));

    Ok(Json(json!({ "project": proj_json })))
}

#[derive(Deserialize, Default)]
pub(super) struct PatchProjectReq {
    name: Option<String>,
    path: Option<String>,
    default_model: Option<String>,
    default_mode: Option<String>,
    pinned: Option<bool>,
}

pub(super) async fn api_patch_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<PatchProjectReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let persist = state.persist_state;
    let model_opt = body.default_model.map(|s| {
        let t = s.trim().to_string();
        if t.is_empty() { None } else { Some(t) }
    });
    let mode_opt = body.default_mode.map(|s| {
        let t = s.trim().to_string();
        if t.is_empty() { None } else { Some(t) }
    });

    state.sync_config_from_disk_if_changed();
    let updated = {
        let mut cfg = state.config.write().unwrap();
        let res = edit_managed_project(
            &mut cfg,
            &id,
            body.name.as_deref(),
            body.path.as_deref(),
            model_opt,
            mode_opt,
            body.pinned,
        )
        .map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else if e.contains("Unknown project") {
                StatusCode::NOT_FOUND
            } else {
                StatusCode::BAD_REQUEST
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        res
    };
    state.mark_config_saved();

    state.sessions.notify_projects_updated();
    let active_cnt = state
        .sessions
        .list_sessions()
        .iter()
        .filter(|s| s.project_id == updated.id && s.status != "closed")
        .count();
    let conv_cnt = state
        .sessions
        .cached_conversation_counts()
        .get(&updated.id)
        .copied()
        .unwrap_or(active_cnt);
    let proj_json = tokio::task::spawn_blocking(move || serialize_project_json(updated, active_cnt, conv_cnt, false))
        .await
        .unwrap_or_else(|_| json!({}));

    Ok(Json(json!({ "project": proj_json })))
}

pub(super) async fn api_delete_project(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let persist = state.persist_state;

    state.sync_config_from_disk_if_changed();
    let removed_id = {
        let mut cfg = state.config.write().unwrap();
        let res = remove_managed_project(&mut cfg, &id).map_err(|e| {
            let code = if e.contains("traversal") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::NOT_FOUND
            };
            (code, Json(json!({ "error": e })))
        })?;
        if persist {
            save_config(&cfg).map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": e })),
                )
            })?;
        }
        res
    };
    state.mark_config_saved();

    state.sessions.notify_projects_updated();
    Ok(Json(json!({ "removed": true, "id": removed_id })))
}

pub(super) async fn api_desktop_projects(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let list = state.sessions.discover_desktop_projects().await;
    Ok(Json(json!({ "desktop_projects": list })))
}

#[derive(Deserialize, Default)]
pub(super) struct DiffQuery {
    file: Option<String>,
    max_bytes: Option<usize>,
}

pub(super) async fn api_project_diff(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<DiffQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let max_bytes = q.max_bytes.unwrap_or(250_000).clamp(4096, 1_000_000);
    let file_filter = q.file;

    let diff = tokio::task::spawn_blocking(move || {
        git_service::get_project_diff_scoped(Path::new(&proj.path), file_filter.as_deref(), max_bytes)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    Ok(Json(serde_json::to_value(diff).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_project_tree(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let files = tokio::task::spawn_blocking(move || list_project_tree(Path::new(&proj.path), 1500))
        .await
        .unwrap_or_default();
    Ok(Json(json!({ "files": files })))
}

#[derive(Deserialize)]
pub(super) struct FileReadQuery {
    path: String,
}

pub(super) async fn api_project_file(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<FileReadQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let (_proj, file_path) = resolve_safe_project_file_with_config(&cfg_snap, &id, &q.path)
        .map_err(|e| {
            let code = if e.contains("forbidden") || e.contains("escapes") || e.contains("outside") {
                StatusCode::FORBIDDEN
            } else {
                StatusCode::NOT_FOUND
            };
            (code, Json(json!({ "error": e })))
        })?;

    let rel = q.path.clone();
    let payload = tokio::task::spawn_blocking(move || -> Result<Value, String> {
        let bytes = fs::read(&file_path).map_err(|e| format!("Failed reading file: {}", e))?;
        let is_binary = bytes.iter().take(1024).any(|&b| b == 0);
        if is_binary {
            return Ok(json!({
                "path": rel,
                "is_binary": true,
                "truncated": false,
                "size_bytes": bytes.len(),
                "content": "[Binary file preview not supported]",
            }));
        }
        let max_len = 250_000usize;
        let truncated = bytes.len() > max_len;
        let slice = if truncated { &bytes[..max_len] } else { &bytes[..] };
        let content = String::from_utf8_lossy(slice).to_string();
        Ok(json!({
            "path": rel,
            "is_binary": false,
            "truncated": truncated,
            "size_bytes": bytes.len(),
            "content": content,
        }))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e }))))?;

    Ok(Json(payload))
}

#[derive(Deserialize, Default)]
pub(super) struct CapabilitiesQuery {
    provider: Option<String>,
}

pub(super) async fn api_project_capabilities(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Query(q): Query<CapabilitiesQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let proj_path = proj.path.clone();
    let provider = q
        .provider
        .as_deref()
        .and_then(ProviderId::from_str_loose)
        .unwrap_or(ProviderId::Antigravity);
    let (skills, mcps, has_agents_md, extra_cmds, quick_commands) =
        tokio::task::spawn_blocking(move || {
            let p = Path::new(&proj_path);
            let (skills, mcps, has_rules, extra_cmds) = match provider {
                ProviderId::Antigravity => {
                    let (s, m, h) = discover_antigravity_capabilities(Some(p));
                    (s, m, h, Vec::new())
                }
                ProviderId::ClaudeCode => {
                    let (s, m, h, c) = discover_claude_capabilities(Some(p));
                    let skills = s
                        .into_iter()
                        .map(|name| DiscoveredSkill {
                            description: format!("Claude Code skill '{}'", name),
                            name,
                            source: "claude_code".to_string(),
                        })
                        .collect();
                    let mcps = m
                        .into_iter()
                        .map(|name| DiscoveredMcpServer { name, enabled: true })
                        .collect();
                    (skills, mcps, h, c)
                }
                ProviderId::Codex => {
                    let (s, m, h, c) = discover_codex_capabilities(Some(p));
                    let skills = s
                        .into_iter()
                        .map(|name| DiscoveredSkill {
                            description: format!("OpenAI Codex skill '{}'", name),
                            name,
                            source: "codex".to_string(),
                        })
                        .collect();
                    let mcps = m
                        .into_iter()
                        .map(|name| DiscoveredMcpServer { name, enabled: true })
                        .collect();
                    (skills, mcps, h, c)
                }
            };
            let mut quick = vec![json!({"label": "Git Status", "prompt": "/status"})];
            if p.join("Cargo.toml").is_file() || p.join("pcSetup").join("Cargo.toml").is_file() {
                quick.push(json!({"label": "Cargo Test", "prompt": "Hãy chạy cargo test cho dự án Rust và báo cáo kết quả."}));
            }
            if p.join("build.gradle.kts").is_file() || p.join("mobileSetup").join("build.gradle.kts").is_file() {
                quick.push(json!({"label": "Gradle Test", "prompt": "Hãy chạy ./gradlew testDebugUnitTest và báo cáo kết quả."}));
            }
            if p.join("package.json").is_file() {
                quick.push(json!({"label": "NPM Test", "prompt": "Hãy chạy npm test và kiểm tra build."}));
            }
            if p.join("pyproject.toml").is_file() || p.join("pytest.ini").is_file() {
                quick.push(json!({"label": "Pytest", "prompt": "Hãy chạy pytest và báo cáo kết quả."}));
            }
            (skills, mcps, has_rules, extra_cmds, quick)
        })
        .await
        .unwrap_or_default();

    let acp_commands = if provider == ProviderId::Antigravity {
        serde_json::to_value(state.sessions.cached_slash_commands()).unwrap_or_else(|_| json!([]))
    } else {
        Value::Array(extra_cmds)
    };
    let mcp_trust = evaluate_project_mcp_trust(&cfg_snap, Path::new(&proj.path));
    let mcp_unapproved = matches!(mcp_trust, McpTrustState::Unapproved { .. });
    Ok(Json(json!({
        "provider": provider.as_str(),
        "skills": skills,
        "mcp_servers": mcps,
        "mcp_trust": mcp_trust,
        "mcp_blocked": mcp_unapproved,
        "has_agents_md": has_agents_md,
        "acp_commands": acp_commands,
        "quick_commands": quick_commands,
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct GitStageReq {
    #[serde(default)]
    paths: Vec<String>,
}

pub(super) async fn api_git_stage(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<GitStageReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_stage(Path::new(&proj.path), &body.paths))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

#[derive(Deserialize)]
pub(super) struct GitCommitReq {
    message: String,
}

pub(super) async fn api_git_commit(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<GitCommitReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_commit(Path::new(&proj.path), &body.message))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

pub(super) async fn api_git_pull(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let msg = tokio::task::spawn_blocking(move || git_service::git_pull(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "message": msg })))
}

pub(super) async fn api_git_push(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let res = tokio::task::spawn_blocking(move || git_service::git_push(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;
    match res {
        Ok(msg) => Ok(Json(json!({ "ok": true, "message": msg }))),
        Err(err) => {
            let diagnosis = git_service::diagnose_git_push_error(&err);
            Err((
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": err, "diagnosis": diagnosis })),
            ))
        }
    }
}

pub(super) async fn api_git_hunks(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let hunks = tokio::task::spawn_blocking(move || git_service::list_working_tree_hunks(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "project_id": id, "hunks": hunks })))
}

#[derive(Deserialize)]
pub(super) struct PartialCommitReq {
    hunk_ids: Vec<String>,
    message: String,
    #[serde(default)]
    ignore_warnings: bool,
}

pub(super) async fn api_git_partial_commit(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<PartialCommitReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let path_str = proj.path.clone();
    let hunk_ids = body.hunk_ids.clone();
    if !body.ignore_warnings {
        let warnings = tokio::task::spawn_blocking({
            let p = path_str.clone();
            let h = hunk_ids.clone();
            move || -> Result<Vec<String>, String> {
                let all = git_service::list_working_tree_hunks(Path::new(&p))?;
                Ok(git_service::detect_partial_commit_build_break(&all, &h))
            }
        })
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
        if !warnings.is_empty() {
            return Err((
                StatusCode::CONFLICT,
                Json(json!({
                    "error": "Partial commit may break build due to unselected symbol dependencies",
                    "code": "PARTIAL_COMMIT_BUILD_BREAK",
                    "warnings": warnings,
                })),
            ));
        }
    }
    let result = tokio::task::spawn_blocking(move || {
        git_service::partial_hunk_commit(Path::new(&path_str), &hunk_ids, &body.message)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(result).unwrap_or_else(|_| json!({}))))
}

#[derive(Deserialize)]
pub(super) struct PushRecoverReq {
    action: String,
    #[serde(default)]
    remote: Option<String>,
}

pub(super) async fn api_git_push_recover(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<PushRecoverReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let res = tokio::task::spawn_blocking(move || {
        git_service::recover_git_push(Path::new(&proj.path), &body.action, body.remote.as_deref())
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(res).unwrap_or_else(|_| json!({}))))
}

#[derive(Deserialize, Default)]
pub(super) struct StartReviewReq {
    #[serde(default)]
    session_id: Option<String>,
    #[serde(default)]
    base_branch: Option<String>,
}

pub(super) async fn api_project_review_start(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(body): Json<StartReviewReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg_snap = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg_snap, &id))?;
    let base_branch = body.base_branch.unwrap_or_else(|| "main".to_string());
    let (branch, hunks) = tokio::task::spawn_blocking({
        let p = proj.path.clone();
        move || {
            let br = git_service::read_git_branch_fast(Path::new(&p)).unwrap_or_else(|| "HEAD".to_string());
            let hs = git_service::list_working_tree_hunks(Path::new(&p)).unwrap_or_default();
            (br, hs)
        }
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;

    let mut findings = Vec::new();
    let files: Vec<String> = hunks
        .iter()
        .map(|h| h.file.clone())
        .collect::<std::collections::BTreeSet<_>>()
        .into_iter()
        .collect();
    if branch == "main" || branch == "master" {
        findings.push(json!({
            "id": "rev_branch_guard",
            "severity": "high",
            "title": format!("Working directly on protected branch '{}'", branch),
            "file": files.first().cloned().unwrap_or_default(),
            "line_start": 1,
            "line_end": 1,
            "description": "Consider isolating edits on a feature branch before committing or pushing.",
            "suggested_fix": "Create or checkout a feature branch via git checkout -b feat/review",
            "is_fixed": false,
        }));
    }
    for (idx, h) in hunks.iter().take(6).enumerate() {
        let added = h.lines.iter().filter(|l| l.starts_with('+')).count();
        if added > 0 {
            findings.push(json!({
                "id": format!("rev_hunk_{}", idx),
                "severity": if added > 40 { "medium" } else { "low" },
                "title": format!("Inspect {} (+{} lines at L{})", h.file, added, h.new_start),
                "file": h.file,
                "line_start": h.new_start,
                "line_end": h.new_start + h.new_count.max(1),
                "description": format!("Diff hunk {} modifies {} line(s) in {}. Verify error handling and tests.", h.header, added, h.file),
                "suggested_fix": format!("Review `{}` around line {} and add focused unit test coverage.", h.file, h.new_start),
                "is_fixed": false,
            }));
        }
    }
    let review_args = json!({
        "summary": format!("Reviewed {} file(s) across {} hunk(s) on branch '{}'", files.len(), hunks.len(), branch),
        "branch": branch,
        "base_branch": base_branch,
        "findings": findings,
    });
    if let Some(ref sid) = body.session_id {
        if let Ok(snap) = state.sessions.record_code_review_report(sid, &review_args) {
            return Ok(Json(json!({ "ok": true, "review": snap })));
        }
    }
    Ok(Json(json!({ "ok": true, "review": review_args })))
}


pub(super) async fn api_git_branches(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let info = tokio::task::spawn_blocking(move || git_service::git_list_branches(Path::new(&proj.path)))
        .await
        .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(serde_json::to_value(info).unwrap_or_else(|_| json!({}))))
}

#[derive(Deserialize)]
pub(super) struct GitCheckoutReq {
    branch: String,
}

pub(super) async fn api_git_checkout(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<GitCheckoutReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let branch = req.branch.clone();
    let out = tokio::task::spawn_blocking(move || {
        git_service::git_checkout_branch(Path::new(&proj.path), &branch)
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    state.sessions.broadcast_pc_event(json!({
        "type": "project_git_updated",
        "project_id": id,
        "branch": req.branch,
    }));
    Ok(Json(json!({ "output": out, "branch": req.branch })))
}

pub(super) async fn api_git_suggest_commit(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let suggestion = tokio::task::spawn_blocking(move || {
        git_service::suggest_commit_message(Path::new(&proj.path))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?;
    Ok(Json(json!({ "message": suggestion })))
}


pub(super) fn map_project_lookup<T>(res: Result<T, String>) -> Result<T, (StatusCode, Json<Value>)> {
    res.map_err(|e| {
        let code = if e.contains("traversal") || e.contains("outside") {
            StatusCode::FORBIDDEN
        } else {
            StatusCode::NOT_FOUND
        };
        (code, Json(json!({ "error": e })))
    })
}
