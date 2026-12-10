use std::net::SocketAddr;
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::{Duration, Instant};

use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::Json;
use futures_util::{SinkExt, StreamExt};
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::resolve_project_with_config;
use gravity_remote_core::win::{run_hidden_cmd, ProcessJobObject, HIDDEN_BG_CREATION_FLAGS};

use super::projects::map_project_lookup;
use super::ws::parse_ws_auth_frame;
use super::{verify_bearer_header, AppState};

fn discover_project_tasks(project_dir: &Path) -> Vec<Value> {
    let mut tasks = Vec::new();
    if project_dir.join("Cargo.toml").is_file() || project_dir.join("pcSetup").join("Cargo.toml").is_file() {
        tasks.push(json!({ "id": "cargo_check", "label": "Cargo Check", "command": "cargo check" }));
        tasks.push(json!({ "id": "cargo_test", "label": "Cargo Test", "command": "cargo test" }));
    }
    if project_dir.join("gradlew.bat").is_file() || project_dir.join("mobileSetup").join("gradlew.bat").is_file() {
        tasks.push(json!({ "id": "gradle_test", "label": "Android Unit Tests", "command": "gradlew testDebugUnitTest" }));
    }
    if project_dir.join("package.json").is_file() {
        tasks.push(json!({ "id": "npm_test", "label": "NPM Test", "command": "npm test" }));
    }
    if project_dir.join("pyproject.toml").is_file() || project_dir.join("pytest.ini").is_file() {
        tasks.push(json!({ "id": "pytest", "label": "Pytest", "command": "pytest" }));
    }
    if project_dir.join(".git").exists() {
        tasks.push(json!({ "id": "git_status", "label": "Git Status", "command": "git status -sb" }));
        tasks.push(json!({ "id": "git_log", "label": "Recent Commits", "command": "git log -n 10 --oneline" }));
    }
    tasks
}

pub(super) async fn api_project_tasks(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let tasks = discover_project_tasks(Path::new(&proj.path));
    Ok(Json(json!({ "tasks": tasks })))
}

#[derive(Deserialize)]
pub(super) struct RunTaskReq {
    task_id: String,
}

fn resolve_project_task_command(
    base_dir: &Path,
    task_id: &str,
) -> Result<(&'static str, Vec<&'static str>, std::path::PathBuf), String> {
    match task_id.trim() {
        "cargo_check" => {
            let wd = if base_dir.join("Cargo.toml").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("pcSetup")
            };
            Ok(("cargo", vec!["check"], wd))
        }
        "cargo_test" => {
            let wd = if base_dir.join("Cargo.toml").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("pcSetup")
            };
            Ok(("cargo", vec!["test"], wd))
        }
        "gradle_test" => {
            let wd = if base_dir.join("gradlew.bat").is_file() {
                base_dir.to_path_buf()
            } else {
                base_dir.join("mobileSetup")
            };
            Ok(("cmd.exe", vec!["/C", "gradlew.bat", "testDebugUnitTest"], wd))
        }
        "npm_test" => Ok(("npm.cmd", vec!["test"], base_dir.to_path_buf())),
        "pytest" => Ok(("pytest", vec![], base_dir.to_path_buf())),
        "git_status" => Ok(("git.exe", vec!["status", "-sb"], base_dir.to_path_buf())),
        "git_log" => Ok(("git.exe", vec!["log", "-n", "10", "--oneline"], base_dir.to_path_buf())),
        other => Err(format!("Unsupported task_id '{}'", other)),
    }
}

pub(super) async fn api_run_project_task(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<RunTaskReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let task_id = req.task_id.trim().to_string();
    let base_dir = std::path::PathBuf::from(&proj.path);

    let result = tokio::task::spawn_blocking(move || -> Result<Value, String> {
        let start = Instant::now();
        let (prog, args, workdir) = resolve_project_task_command(&base_dir, &task_id)?;

        let res = run_hidden_cmd(prog, &args, Some(&workdir), Duration::from_secs(90))?;
        let combined = if res.stderr.trim().is_empty() {
            res.stdout
        } else if res.stdout.trim().is_empty() {
            res.stderr
        } else {
            format!("{}\n{}", res.stdout.trim_end(), res.stderr.trim_end())
        };
        let clipped: String = combined.chars().take(16_000).collect();
        Ok(json!({
            "task_id": task_id,
            "exit_code": res.code,
            "success": !res.timed_out && res.code == 0,
            "timed_out": res.timed_out,
            "duration_ms": start.elapsed().as_millis(),
            "output": clipped,
        }))
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;

    Ok(Json(result))
}

#[derive(Deserialize)]
pub(super) struct TaskStreamQuery {
    token: Option<String>,
    ticket: Option<String>,
    task_id: Option<String>,
}

pub(super) async fn ws_project_task_stream(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(project_id): AxumPath<String>,
    Query(q): Query<TaskStreamQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    if q.token.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden; use POST /api/auth/ws-ticket or first-frame auth" })),
        )
            .into_response();
    }
    let already_authed = if let Some(ticket) = q.ticket.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        if !state.auth.consume_ws_ticket(ticket) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid, expired, or already-used WebSocket ticket" })),
            )
                .into_response();
        }
        true
    } else {
        false
    };

    let initial_task = q.task_id;
    ws.on_upgrade(move |socket| {
        handle_project_task_stream_socket(socket, state, project_id, ip, already_authed, initial_task)
    })
}

async fn handle_project_task_stream_socket(
    mut socket: WebSocket,
    state: AppState,
    project_id: String,
    client_ip: String,
    already_authed: bool,
    initial_task_id: Option<String>,
) {
    use tokio::io::AsyncReadExt;

    if !already_authed {
        let auth_result = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
        let Some((token, _)) = parse_ws_auth_frame(auth_result) else {
            let _ = socket.close().await;
            return;
        };
        if !state.auth.verify_token_with_ip(&token, Some(&client_ip))
            && !state.auth.consume_ws_ticket(&token)
        {
            let _ = socket.close().await;
            return;
        }
    }

    let cfg = state.config_snapshot();
    let proj = match resolve_project_with_config(&cfg, &project_id) {
        Ok(p) => p,
        Err(err) => {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": err }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let task_id = if let Some(tid) = initial_task_id.filter(|s| !s.trim().is_empty()) {
        tid.trim().to_string()
    } else {
        match tokio::time::timeout(Duration::from_secs(10), socket.next()).await {
            Ok(Some(Ok(Message::Text(txt)))) => serde_json::from_str::<Value>(&txt)
                .ok()
                .filter(|v| v.get("type").and_then(|t| t.as_str()) == Some("start"))
                .and_then(|v| v.get("task_id").and_then(|t| t.as_str()).map(|s| s.trim().to_string()))
                .unwrap_or_default(),
            _ => String::new(),
        }
    };

    if task_id.is_empty() {
        let _ = socket
            .send(Message::Text(
                json!({ "type": "error", "message": "Missing task_id" }).to_string().into(),
            ))
            .await;
        let _ = socket.close().await;
        return;
    }

    let base_dir = std::path::PathBuf::from(&proj.path);
    let (prog, args, workdir) = match resolve_project_task_command(&base_dir, &task_id) {
        Ok(resolved) => resolved,
        Err(err) => {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": err }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let lower = prog.to_ascii_lowercase();
    let mut cmd = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
        let mut c = tokio::process::Command::new("cmd.exe");
        c.arg("/C").arg(prog).args(&args);
        c
    } else {
        let mut c = tokio::process::Command::new(prog);
        c.args(&args);
        c
    };
    cmd.current_dir(&workdir)
        .stdin(std::process::Stdio::null())
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .env("CLICOLOR_FORCE", "1")
        .env("FORCE_COLOR", "1")
        .env("CARGO_TERM_COLOR", "always");
    #[cfg(windows)]
    {
        cmd.creation_flags(HIDDEN_BG_CREATION_FLAGS);
    }

    let mut child = match cmd.spawn() {
        Ok(c) => c,
        Err(e) => {
            let _ = socket
                .send(Message::Text(
                    json!({ "type": "error", "message": format!("Failed spawning '{}': {}", prog, e) })
                        .to_string()
                        .into(),
                ))
                .await;
            let _ = socket.close().await;
            return;
        }
    };

    let job = ProcessJobObject::new();
    if let (Some(ref j), Some(pid)) = (&job, child.id()) {
        let _ = j.assign_pid(pid);
    }

    let start_ts = Instant::now();
    let cmd_preview = if args.is_empty() {
        prog.to_string()
    } else {
        format!("{} {}", prog, args.join(" "))
    };
    let _ = socket
        .send(Message::Text(
            json!({
                "type": "started",
                "task_id": task_id,
                "command": cmd_preview,
            })
            .to_string()
            .into(),
        ))
        .await;

    let (tx, mut rx) = tokio::sync::mpsc::channel::<Value>(128);
    if let Some(mut stdout) = child.stdout.take() {
        let tx_out = tx.clone();
        tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            while let Ok(n) = stdout.read(&mut buf).await {
                if n == 0 {
                    break;
                }
                let text = String::from_utf8_lossy(&buf[..n]).to_string();
                if tx_out
                    .send(json!({ "type": "chunk", "stream": "stdout", "data": text }))
                    .await
                    .is_err()
                {
                    break;
                }
            }
        });
    }
    if let Some(mut stderr) = child.stderr.take() {
        let tx_err = tx.clone();
        tokio::spawn(async move {
            let mut buf = [0u8; 2048];
            while let Ok(n) = stderr.read(&mut buf).await {
                if n == 0 {
                    break;
                }
                let text = String::from_utf8_lossy(&buf[..n]).to_string();
                if tx_err
                    .send(json!({ "type": "chunk", "stream": "stderr", "data": text }))
                    .await
                    .is_err()
                {
                    break;
                }
            }
        });
    }
    drop(tx);

    let (mut sender, mut receiver) = socket.split();
    let cancelled = Arc::new(AtomicBool::new(false));
    let mut exit_code: i32 = -1;
    let mut child_done = false;
    let mut rx_closed = false;

    loop {
        if child_done && rx_closed {
            break;
        }
        tokio::select! {
            chunk_opt = rx.recv(), if !rx_closed => {
                match chunk_opt {
                    Some(ev) => {
                        if sender.send(Message::Text(ev.to_string().into())).await.is_err() {
                            cancelled.store(true, Ordering::SeqCst);
                            if let Some(ref j) = job { j.terminate_all(); }
                            let _ = child.kill().await;
                            break;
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
            ws_msg = receiver.next() => {
                match ws_msg {
                    Some(Ok(Message::Text(txt))) => {
                        if let Ok(val) = serde_json::from_str::<Value>(&txt) {
                            let kind = val.get("type").and_then(|v| v.as_str()).unwrap_or("");
                            if kind == "stop" || kind == "cancel" {
                                cancelled.store(true, Ordering::SeqCst);
                                if let Some(ref j) = job { j.terminate_all(); }
                                let _ = child.kill().await;
                            } else if kind == "ping" {
                                let _ = sender.send(Message::Text(json!({ "type": "pong" }).to_string().into())).await;
                            }
                        }
                    }
                    Some(Ok(Message::Close(_))) | None | Some(Err(_)) => {
                        cancelled.store(true, Ordering::SeqCst);
                        if let Some(ref j) = job { j.terminate_all(); }
                        let _ = child.kill().await;
                        break;
                    }
                    _ => {}
                }
            }
        }
    }

    let was_cancelled = cancelled.load(Ordering::SeqCst);
    let _ = sender
        .send(Message::Text(
            json!({
                "type": "done",
                "task_id": task_id,
                "exit_code": exit_code,
                "success": !was_cancelled && exit_code == 0,
                "cancelled": was_cancelled,
                "duration_ms": start_ts.elapsed().as_millis(),
            })
            .to_string()
            .into(),
        ))
        .await;
    let _ = sender.close().await;
}

#[cfg(test)]
mod tests {
    use std::fs;
    use super::*;

    #[test]
    fn test_resolve_project_task_command_whitelists_and_blocks_arbitrary() {
        let tmp = std::env::temp_dir().join("gr_task_resolve_test");
        let _ = fs::create_dir_all(&tmp);
        let (prog, args, wd) = resolve_project_task_command(&tmp, "git_status").unwrap();
        assert_eq!(prog, "git.exe");
        assert_eq!(args, vec!["status", "-sb"]);
        assert_eq!(wd, tmp);

        let err = resolve_project_task_command(&tmp, "rm -rf / && calc").unwrap_err();
        assert!(err.contains("Unsupported task_id"));
        let _ = fs::remove_dir_all(&tmp);
    }
}
