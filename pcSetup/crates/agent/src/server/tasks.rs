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

#[derive(Deserialize, Default)]
pub(super) struct SmartRunStartReq {
    #[serde(default)]
    step_id: Option<String>,
    #[serde(default)]
    step: Option<crate::smart_run::SmartRunStep>,
}

pub(super) async fn api_smart_run_contract(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let contract = state.smart_run.fingerprint(Path::new(&proj.path));
    Ok(Json(serde_json::to_value(contract).unwrap_or_else(|_| json!({}))))
}

pub(super) async fn api_smart_run_start(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    Json(req): Json<SmartRunStartReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let proj_dir = Path::new(&proj.path);
    let status = if let Some(step) = req.step {
        state.smart_run.start_step(&proj.id, proj_dir, step)
    } else if let Some(sid) = req.step_id {
        state.smart_run.start_step_by_id(&proj.id, proj_dir, &sid)
    } else {
        Err("Provide step_id or step".to_string())
    }
    .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "run": status })))
}

pub(super) async fn api_smart_run_runs(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let runs = state.smart_run.list_runs(Some(&id));
    Ok(Json(json!({ "runs": runs })))
}

#[derive(Deserialize)]
pub(super) struct SmartRunStdinReq {
    input: String,
}

pub(super) async fn api_smart_run_stdin(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(run_id): AxumPath<String>,
    Json(req): Json<SmartRunStdinReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    state
        .smart_run
        .send_stdin(&run_id, &req.input)
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "ok": true, "run_id": run_id })))
}

pub(super) async fn api_smart_run_stop(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(run_id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let status = state
        .smart_run
        .stop_run(&run_id)
        .await
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "run": status })))
}

pub(super) async fn api_smart_run_restart(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(run_id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let status = state
        .smart_run
        .restart_run(&run_id)
        .await
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "run": status })))
}

#[derive(Deserialize, Default)]
pub(super) struct SmartRunOutputQuery {
    max_bytes: Option<usize>,
}

pub(super) async fn api_smart_run_output(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(run_id): AxumPath<String>,
    Query(q): Query<SmartRunOutputQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let val = state
        .smart_run
        .read_run_output(Some(&run_id), None, None, q.max_bytes)
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(val))
}

#[derive(Deserialize, Default)]
pub(super) struct TerminalOpenReq {
    #[serde(default)]
    title: Option<String>,
    #[serde(default)]
    cols: Option<i16>,
    #[serde(default)]
    rows: Option<i16>,
}

pub(super) async fn api_project_terminals(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(json!({ "terminals": state.terminals.list_terminals(Some(&id)) })))
}

pub(super) async fn api_open_project_terminal(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(id): AxumPath<String>,
    body: Option<Json<TerminalOpenReq>>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let cfg = state.config_snapshot();
    let proj = map_project_lookup(resolve_project_with_config(&cfg, &id))?;
    let req = body.map(|b| b.0).unwrap_or_default();
    let term = state
        .terminals
        .open_terminal(
            &proj.id,
            &proj.path,
            req.title.as_deref(),
            req.cols.unwrap_or(120),
            req.rows.unwrap_or(32),
        )
        .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    Ok(Json(json!({ "terminal": term })))
}

#[derive(Deserialize, Default)]
pub(super) struct TerminalBufferQuery {
    since: Option<u64>,
    strip_ansi: Option<bool>,
}

pub(super) async fn api_terminal_buffer(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(tid): AxumPath<String>,
    Query(q): Query<TerminalBufferQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let (latest_seq, output, summary) = state
        .terminals
        .read_buffer(&tid, q.since.unwrap_or(0), q.strip_ansi.unwrap_or(true))
        .map_err(|e| (StatusCode::NOT_FOUND, Json(json!({ "error": e }))))?;
    Ok(Json(json!({
        "latest_seq": latest_seq,
        "output": output,
        "terminal": summary,
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct TerminalInputReq {
    data: Option<String>,
    command: Option<String>,
    ack_chars: Option<usize>,
    ack_seq: Option<u64>,
    cols: Option<i16>,
    rows: Option<i16>,
}

pub(super) async fn api_terminal_input(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(tid): AxumPath<String>,
    Json(req): Json<TerminalInputReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    if let (Some(c), Some(r)) = (req.cols, req.rows) {
        let _ = state.terminals.resize_terminal(&tid, c, r);
    }
    if req.ack_chars.is_some() || req.ack_seq.is_some() {
        let _ = state
            .terminals
            .ack_output(&tid, req.ack_chars.unwrap_or(0), req.ack_seq);
    }
    if let Some(cmd) = req.command {
        state
            .terminals
            .run_command(&tid, &cmd, true, None)
            .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    } else if let Some(data) = req.data {
        state
            .terminals
            .send_input(&tid, &data, true, None)
            .map_err(|e| (StatusCode::BAD_REQUEST, Json(json!({ "error": e }))))?;
    }
    Ok(Json(json!({
        "ok": true,
        "terminal": state.terminals.get_summary(&tid),
    })))
}

pub(super) async fn api_close_terminal(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath(tid): AxumPath<String>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    let closed = state.terminals.close_terminal(&tid);
    Ok(Json(json!({ "closed": closed, "id": tid })))
}

pub(super) async fn ws_smart_run_stream(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(run_id): AxumPath<String>,
    Query(q): Query<TaskStreamQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    if q.token.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden" })),
        )
            .into_response();
    }
    let already_authed = if let Some(ticket) = q.ticket.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        if !state.auth.consume_ws_ticket(ticket) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid or expired WebSocket ticket" })),
            )
                .into_response();
        }
        true
    } else {
        false
    };

    ws.on_upgrade(move |mut socket| async move {
        if !already_authed {
            let auth_res = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
            let Some((token, _)) = parse_ws_auth_frame(auth_res) else {
                let _ = socket.close().await;
                return;
            };
            if !state.auth.verify_token_with_ip(&token, Some(&ip))
                && !state.auth.consume_ws_ticket(&token)
            {
                let _ = socket.close().await;
                return;
            }
        }
        let Some(mut rx) = state.smart_run.subscribe(&run_id) else {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": "Smart Run not found" }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        };
        if let Some(status) = state.smart_run.get_status(&run_id) {
            let _ = socket
                .send(Message::Text(json!({ "type": "snapshot", "run": status }).to_string().into()))
                .await;
        }
        if let Ok(out) = state.smart_run.read_run_output(Some(&run_id), None, None, Some(32_768)) {
            let txt = out.get("output").and_then(|v| v.as_str()).unwrap_or("");
            if !txt.is_empty() {
                let _ = socket
                    .send(Message::Text(json!({ "type": "chunk", "run_id": run_id, "stream": "stdout", "data": txt }).to_string().into()))
                    .await;
            }
        }
        let (mut sender, mut receiver) = socket.split();
        loop {
            tokio::select! {
                ev = rx.recv() => {
                    match ev {
                        Ok(val) => {
                            if sender.send(Message::Text(val.to_string().into())).await.is_err() {
                                break;
                            }
                        }
                        Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(_) => break,
                    }
                }
                msg = receiver.next() => {
                    match msg {
                        Some(Ok(Message::Text(t))) => {
                            if let Ok(v) = serde_json::from_str::<Value>(&t) {
                                match v.get("type").and_then(|k| k.as_str()).unwrap_or("") {
                                    "stdin" => {
                                        let data = v.get("data").and_then(|k| k.as_str()).unwrap_or("");
                                        let _ = state.smart_run.send_stdin(&run_id, data).await;
                                    }
                                    "stop" | "cancel" => {
                                        let _ = state.smart_run.stop_run(&run_id).await;
                                    }
                                    "ping" => {
                                        let _ = sender.send(Message::Text(json!({ "type": "pong" }).to_string().into())).await;
                                    }
                                    _ => {}
                                }
                            }
                        }
                        Some(Ok(Message::Close(_))) | None | Some(Err(_)) => break,
                        _ => {}
                    }
                }
            }
        }
        let _ = sender.close().await;
    })
}

pub(super) async fn ws_terminal_stream(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    AxumPath(tid): AxumPath<String>,
    Query(q): Query<TaskStreamQuery>,
    ws: WebSocketUpgrade,
) -> Response {
    let ip = addr.ip().to_string();
    if q.token.as_deref().map(str::trim).filter(|s| !s.is_empty()).is_some() {
        return (
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Long-lived ?token= in WebSocket URL is forbidden" })),
        )
            .into_response();
    }
    let already_authed = if let Some(ticket) = q.ticket.as_deref().map(str::trim).filter(|s| !s.is_empty()) {
        if !state.auth.consume_ws_ticket(ticket) {
            return (
                StatusCode::UNAUTHORIZED,
                Json(json!({ "error": "Invalid or expired WebSocket ticket" })),
            )
                .into_response();
        }
        true
    } else {
        false
    };

    ws.on_upgrade(move |mut socket| async move {
        if !already_authed {
            let auth_res = tokio::time::timeout(Duration::from_secs(6), socket.next()).await;
            let Some((token, _)) = parse_ws_auth_frame(auth_res) else {
                let _ = socket.close().await;
                return;
            };
            if !state.auth.verify_token_with_ip(&token, Some(&ip))
                && !state.auth.consume_ws_ticket(&token)
            {
                let _ = socket.close().await;
                return;
            }
        }
        let Some(mut rx) = state.terminals.subscribe(&tid) else {
            let _ = socket
                .send(Message::Text(json!({ "type": "error", "message": "Terminal not found" }).to_string().into()))
                .await;
            let _ = socket.close().await;
            return;
        };
        if let Ok((seq, text, summary)) = state.terminals.read_buffer(&tid, 0, true) {
            let _ = socket
                .send(Message::Text(
                    json!({
                        "type": "snapshot",
                        "terminal": summary,
                        "latest_seq": seq,
                        "output": text,
                    })
                    .to_string()
                    .into(),
                ))
                .await;
        }
        let (mut sender, mut receiver) = socket.split();
        loop {
            tokio::select! {
                ev = rx.recv() => {
                    match ev {
                        Ok(val) => {
                            if sender.send(Message::Text(val.to_string().into())).await.is_err() {
                                break;
                            }
                        }
                        Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                        Err(_) => break,
                    }
                }
                msg = receiver.next() => {
                    match msg {
                        Some(Ok(Message::Text(t))) => {
                            if let Ok(v) = serde_json::from_str::<Value>(&t) {
                                match v.get("type").and_then(|k| k.as_str()).unwrap_or("") {
                                    "input" => {
                                        let data = v.get("data").and_then(|k| k.as_str()).unwrap_or("");
                                        let _ = state.terminals.send_input(&tid, data, true, None);
                                    }
                                    "command" => {
                                        let cmd = v.get("command").and_then(|k| k.as_str()).unwrap_or("");
                                        let _ = state.terminals.run_command(&tid, cmd, true, None);
                                    }
                                    "ack" => {
                                        let chars = v.get("chars").and_then(|k| k.as_u64()).unwrap_or(0) as usize;
                                        let seq = v.get("seq").and_then(|k| k.as_u64());
                                        let _ = state.terminals.ack_output(&tid, chars, seq);
                                    }
                                    "resize" => {
                                        let cols = v.get("cols").and_then(|k| k.as_i64()).unwrap_or(120) as i16;
                                        let rows = v.get("rows").and_then(|k| k.as_i64()).unwrap_or(32) as i16;
                                        let _ = state.terminals.resize_terminal(&tid, cols, rows);
                                    }
                                    "ping" => {
                                        let _ = sender.send(Message::Text(json!({ "type": "pong" }).to_string().into())).await;
                                    }
                                    _ => {}
                                }
                            }
                        }
                        Some(Ok(Message::Close(_))) | None | Some(Err(_)) => break,
                        _ => {}
                    }
                }
            }
        }
        let _ = sender.close().await;
    })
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
