use std::path::PathBuf;
use std::process::Stdio;
use std::sync::atomic::Ordering;
use std::sync::Arc;
use std::time::Duration;

use serde_json::{json, Value};
use tokio::io::{AsyncBufReadExt, BufReader};
use tokio::process::Command;
use tokio::sync::{mpsc, oneshot};

use gravity_remote_core::acp::AcpIncoming;
use gravity_remote_core::agy::AGY_QUIET_ENVS;
use gravity_remote_core::config::attachments_dir;
use gravity_remote_core::providers::claude::{
    translate_claude_stream_value, ClaudeImageInput, ClaudeIncoming, ClaudeParsedItem,
    ClaudeProcess,
};
use gravity_remote_core::providers::codex::{
    build_codex_exec_args, build_codex_turn_start_params, codex_auto_approves_file_changes,
    codex_supports_app_server, map_decision_to_codex_response, translate_codex_exec_value,
    translate_codex_notification, CodexAppServerProcess,
};
use gravity_remote_core::providers::ProviderEvent;
use gravity_remote_core::win::ProcessJobObject;
#[cfg(windows)]
use gravity_remote_core::win::HIDDEN_BG_CREATION_FLAGS;

use super::acp_codec::{extension_for_mime, save_session_media_base64};
use super::{PendingApproval, PromptImageAttachment, SessionCommand, SessionInner};
use crate::danger::{
    assess_approval, evaluate_project_mcp_trust, filter_options_for_assessment, McpTrustState,
};

/// Emits a normalized `ProviderEvent` into `SessionInner` using the standard Gravity Remote WS schema.
pub(super) fn emit_provider_event(inner: &SessionInner, ev: ProviderEvent) {
    match ev {
        ProviderEvent::SessionReady { provider_session_id } => {
            *inner.acp_session_id.lock().unwrap() = Some(provider_session_id);
            inner.persist_meta();
        }
        ProviderEvent::TextDelta { text } => {
            inner.emit(json!({ "type": "text_delta", "text": text }));
        }
        ProviderEvent::ThoughtDelta { text } => {
            inner.emit(json!({ "type": "thought_delta", "text": text }));
        }
        ProviderEvent::ToolCall {
            call_id,
            name,
            args,
            status,
            kind,
            locations,
            diff,
            output_preview,
        } => {
            let mut ev_json = json!({
                "type": "tool_call",
                "call_id": call_id,
                "name": name,
                "args": args,
                "status": status,
            });
            if let Some(k) = kind {
                ev_json["kind"] = json!(k);
            }
            if let Some(locs) = locations {
                ev_json["locations"] = locs;
            }
            if let Some(d) = diff {
                ev_json["diff"] = d;
            }
            if let Some(out) = output_preview {
                ev_json["output_preview"] = json!(out);
            }
            inner.emit(ev_json);
        }
        ProviderEvent::MediaBlock {
            media_id,
            url,
            mime_type,
            alt,
            role,
        } => {
            inner.emit(json!({
                "type": "media_block",
                "media_id": media_id,
                "url": url,
                "mime_type": mime_type,
                "alt": alt,
                "role": role,
            }));
        }
        ProviderEvent::ResourceCard {
            uri,
            name,
            mime_type,
            preview_text,
        } => {
            inner.emit(json!({
                "type": "resource_card",
                "uri": uri,
                "name": name,
                "mime_type": mime_type,
                "preview_text": preview_text,
            }));
        }
        ProviderEvent::PlanUpdated { steps } => {
            inner.emit(json!({ "type": "plan_updated", "steps": steps }));
        }
        ProviderEvent::ChoicePrompt { call_id, questions } => {
            inner.emit(json!({
                "type": "choice_prompt",
                "call_id": call_id,
                "questions": questions,
            }));
        }
        ProviderEvent::ApprovalRequired {
            request_id,
            title,
            detail,
            options,
        } => {
            inner.emit(json!({
                "type": "approval_required",
                "request_id": request_id,
                "title": title,
                "detail": detail,
                "options": options,
            }));
        }
        ProviderEvent::ContextUsage { used, size } => {
            *inner.context_used.lock().unwrap() = Some(used);
            *inner.context_size.lock().unwrap() = Some(size);
            inner.emit(json!({
                "type": "context_usage",
                "used": used,
                "size": size,
            }));
        }
        ProviderEvent::TurnComplete { finish_reason } => {
            inner.emit(json!({
                "type": "turn_complete",
                "finish_reason": finish_reason,
            }));
        }
        ProviderEvent::Error { message } => {
            inner.emit(json!({ "type": "error", "message": message }));
        }
        ProviderEvent::Exited { .. } => {}
    }
}

fn persist_user_attachments(
    inner: &SessionInner,
    text: &str,
    images: &[PromptImageAttachment],
    client_msg_id: Option<String>,
) -> Vec<String> {
    let mut attachment_refs = Vec::new();
    let mut local_paths = Vec::new();
    for (idx, img) in images.iter().enumerate() {
        let fname = img
            .filename
            .clone()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| format!("image_{}.{}", idx + 1, extension_for_mime(&img.mime_type)));
        if let Some((media_id, url)) =
            save_session_media_base64(&inner.id, &img.mime_type, &img.base64_data)
        {
            let local_file = attachments_dir(&inner.id).join(&media_id);
            local_paths.push(local_file.to_string_lossy().to_string());
            attachment_refs.push(json!({
                "media_id": media_id,
                "url": url,
                "mime_type": img.mime_type,
                "filename": fname,
            }));
        }
    }
    let mut user_ev = json!({
        "type": "user_message",
        "text": text,
        "has_images": !images.is_empty(),
    });
    if !attachment_refs.is_empty() {
        user_ev["attachments"] = Value::Array(attachment_refs);
    }
    if let Some(cid) = client_msg_id {
        user_ev["client_msg_id"] = json!(cid);
    }
    inner.emit(user_ev);

    {
        let mut t = inner.title.lock().unwrap();
        if t.is_empty() || *t == "Cuộc trò chuyện mới" || *t == "New chat" {
            let preview: String = text
                .lines()
                .next()
                .unwrap_or("")
                .trim()
                .chars()
                .take(60)
                .collect();
            if !preview.is_empty() {
                *t = preview;
            }
        }
    }
    inner.persist_meta();
    local_paths
}

/// Live bidirectional session loop for **Claude Code** (`claude -p --input-format stream-json ...`).
pub(super) async fn run_claude_session_loop(
    inner: Arc<SessionInner>,
    claude_exe: String,
    cwd: PathBuf,
    approval_timeout_secs: u64,
    resume_session_id: Option<String>,
    mut cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    let model = inner.model.lock().unwrap().clone();
    let mode = inner.mode.lock().unwrap().clone();
    let model_opt = if model.trim().is_empty() {
        None
    } else {
        Some(model.as_str())
    };

    let (mut proc, mut claude_rx) = match ClaudeProcess::spawn(
        &claude_exe,
        &cwd,
        model_opt,
        &mode,
        resume_session_id.as_deref(),
    ) {
        Ok(pair) => pair,
        Err(e) => {
            inner.emit(json!({
                "type": "error",
                "message": format!("Không thể khởi chạy Claude Code ({}): {}", claude_exe, e),
            }));
            inner.live_loop_running.store(false, Ordering::SeqCst);
            inner.set_status("closed");
            return;
        }
    };

    inner.set_status("idle");
    let mut saw_partial = false;
    let mut closed_explicitly = false;
    let mut cancel_deadline: Option<tokio::time::Instant> = None;

    loop {
        let cancel_sleep = async {
            if let Some(dl) = cancel_deadline {
                tokio::time::sleep_until(dl).await;
            } else {
                std::future::pending::<()>().await;
            }
        };

        tokio::select! {
            _ = cancel_sleep => {
                // EC-50: 3s interrupt timeout fallback -> terminate and return to idle/dormant
                inner.emit(json!({ "type": "turn_complete", "finish_reason": "cancelled" }));
                break;
            }
            maybe_cmd = cmd_rx.recv() => {
                match maybe_cmd {
                    Some(SessionCommand::Prompt { text, images, client_msg_id }) => {
                        persist_user_attachments(&inner, &text, &images, client_msg_id);
                        let claude_imgs: Vec<ClaudeImageInput> = images
                            .iter()
                            .map(|img| ClaudeImageInput {
                                mime_type: img.mime_type.clone(),
                                base64_data: img.base64_data.clone(),
                            })
                            .collect();
                        saw_partial = false;
                        inner.set_status("running");
                        if let Err(e) = proc.send_user_message(&text, &claude_imgs).await {
                            inner.emit(json!({ "type": "error", "message": e }));
                            inner.set_status("idle");
                        }
                    }
                    Some(SessionCommand::SetConfig { model, mode, reply }) => {
                        let mut err_msg: Option<String> = None;
                        if let Some(m) = model.filter(|s| !s.trim().is_empty()) {
                            *inner.model.lock().unwrap() = m.clone();
                            if let Err(e) = proc.send_set_model(&m).await {
                                err_msg = Some(e);
                            }
                        }
                        if let Some(md) = mode.filter(|s| !s.trim().is_empty()) {
                            *inner.mode.lock().unwrap() = md.clone();
                            if let Err(e) = proc.send_set_permission_mode(&md).await {
                                if err_msg.is_none() {
                                    err_msg = Some(e);
                                }
                            }
                        }
                        let m_now = inner.model.lock().unwrap().clone();
                        let md_now = inner.mode.lock().unwrap().clone();
                        inner.emit(json!({
                            "type": "session_config_updated",
                            "model": m_now,
                            "mode": md_now,
                        }));
                        inner.persist_meta();
                        let _ = reply.send(match err_msg {
                            Some(e) => Err(e),
                            None => Ok(()),
                        });
                    }
                    Some(SessionCommand::Cancel) => {
                        inner.set_status("cancelling");
                        let _ = proc.send_interrupt().await;
                        cancel_deadline = Some(tokio::time::Instant::now() + Duration::from_secs(3));
                    }
                    Some(SessionCommand::Sleep) => break,
                    Some(SessionCommand::Close) | None => {
                        closed_explicitly = true;
                        break;
                    }
                }
            }
            maybe_msg = claude_rx.recv() => {
                match maybe_msg {
                    Some(ClaudeIncoming::Line(val)) => {
                        for parsed in translate_claude_stream_value(&val, &mut saw_partial) {
                            match parsed {
                                ClaudeParsedItem::Event(ev) => {
                                    let is_done = matches!(ev, ProviderEvent::TurnComplete { .. });
                                    emit_provider_event(&inner, ev);
                                    if is_done {
                                        cancel_deadline = None;
                                        inner.set_status("idle");
                                    }
                                }
                                ClaudeParsedItem::ControlApproval {
                                    request_id,
                                    tool_name,
                                    input,
                                    is_ask_user_question,
                                } => {
                                    if is_ask_user_question {
                                        if let Some(qs) = input.get("questions") {
                                            inner.emit(json!({
                                                "type": "choice_prompt",
                                                "call_id": request_id,
                                                "questions": qs,
                                            }));
                                        }
                                    }
                                    let detail = serde_json::to_string_pretty(&input).unwrap_or_default();
                                    let mcp_unapproved = matches!(
                                        evaluate_project_mcp_trust(
                                            &gravity_remote_core::config::load_or_default_config(),
                                            std::path::Path::new(&inner.cwd),
                                        ),
                                        McpTrustState::Unapproved { .. }
                                    );
                                    let title_str = format!("Claude Code · {}", tool_name);
                                    let assess = assess_approval(
                                        &tool_name,
                                        &title_str,
                                        &detail,
                                        &inner.cwd,
                                        mcp_unapproved,
                                    );
                                    let raw_options = json!([
                                        {"optionId": "allow_once", "name": "Cho phép lần này", "kind": "allow_once"},
                                        {"optionId": "allow_always", "name": "Luôn cho phép", "kind": "allow_always"},
                                        {"optionId": "deny", "name": "Từ chối", "kind": "reject_once"}
                                    ]);
                                    let options = filter_options_for_assessment(raw_options, &assess);
                                    let snap = inner.emit(json!({
                                        "type": "approval_required",
                                        "request_id": request_id,
                                        "title": title_str,
                                        "detail": detail,
                                        "options": options,
                                        "timeout_seconds": approval_timeout_secs,
                                        "is_dangerous": assess.is_dangerous,
                                        "danger_kinds": assess.kinds,
                                        "requires_step_up": assess.requires_step_up,
                                        "clamp_to_allow_once": assess.clamp_to_allow_once,
                                        "command_prefix": assess.command_prefix,
                                        "danger_reason": assess.reason,
                                    }));
                                    let (tx, mut rx) = oneshot::channel::<String>();
                                    *inner.pending_approval.lock().unwrap() = Some(PendingApproval {
                                        request_id: request_id.clone(),
                                        event_snapshot: snap,
                                        assessment: assess,
                                        tx,
                                    });
                                    let deadline = tokio::time::Instant::now()
                                        + Duration::from_secs(approval_timeout_secs);
                                    let decision: String;
                                    let mut abort_session = false;
                                    loop {
                                        tokio::select! {
                                            res = &mut rx => {
                                                decision = res.unwrap_or_else(|_| "deny".to_string());
                                                break;
                                            }
                                            _ = tokio::time::sleep_until(deadline) => {
                                                decision = "deny".to_string();
                                                break;
                                            }
                                            cmd = cmd_rx.recv() => {
                                                match cmd {
                                                    Some(SessionCommand::Cancel) => {
                                                        decision = "deny".to_string();
                                                        let _ = proc.send_interrupt().await;
                                                        break;
                                                    }
                                                    Some(SessionCommand::Sleep) => {
                                                        decision = "deny".to_string();
                                                        abort_session = true;
                                                        break;
                                                    }
                                                    Some(SessionCommand::Close) | None => {
                                                        decision = "deny".to_string();
                                                        closed_explicitly = true;
                                                        abort_session = true;
                                                        break;
                                                    }
                                                    _ => {}
                                                }
                                            }
                                        }
                                    }
                                    *inner.pending_approval.lock().unwrap() = None;
                                    inner.emit(json!({
                                        "type": "approval_resolved",
                                        "request_id": request_id,
                                        "decision": decision,
                                    }));
                                    let allow = decision.starts_with("allow");
                                    let _ = proc
                                        .send_control_response(
                                            &request_id,
                                            allow,
                                            if allow { Some(input) } else { None },
                                            if allow { None } else { Some("Denied by user") },
                                        )
                                        .await;
                                    if abort_session {
                                        break;
                                    }
                                }
                                ClaudeParsedItem::ControlAck { ok, error, .. } => {
                                    if !ok {
                                        if let Some(err) = error {
                                            inner.emit(json!({ "type": "error", "message": err }));
                                        }
                                    }
                                }
                            }
                        }
                    }
                    other => {
                        let code = match other {
                            Some(ClaudeIncoming::Exited(c)) => c,
                            _ => None,
                        };
                        let tail = proc.stderr_tail(10);
                        if !tail.is_empty() && !closed_explicitly {
                            inner.emit(json!({
                                "type": "error",
                                "message": format!("Claude Code exited ({:?}): {}", code, tail),
                            }));
                        }
                        break;
                    }
                }
            }
        }
    }

    proc.terminate().await;
    inner.live_loop_running.store(false, Ordering::SeqCst);
    if closed_explicitly {
        inner.set_status("closed");
    } else {
        inner.set_status("dormant");
    }
}

/// Live session loop for **OpenAI Codex**: uses `codex app-server` (JSON-RPC 2.0) when supported,
/// and falls back cleanly to `codex exec --json` for older CLI versions (EC-55).
pub(super) async fn run_codex_session_loop(
    inner: Arc<SessionInner>,
    codex_exe: String,
    cwd: PathBuf,
    approval_timeout_secs: u64,
    allow_danger_full_access: bool,
    resume_session_id: Option<String>,
    cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    let probe_exe = codex_exe.clone();
    let has_app_server = tokio::task::spawn_blocking(move || codex_supports_app_server(&probe_exe))
        .await
        .unwrap_or(false);

    if has_app_server {
        run_codex_app_server_loop(
            inner,
            codex_exe,
            cwd,
            approval_timeout_secs,
            allow_danger_full_access,
            resume_session_id,
            cmd_rx,
        )
        .await;
    } else {
        run_codex_exec_fallback_loop(
            inner,
            codex_exe,
            cwd,
            allow_danger_full_access,
            resume_session_id,
            cmd_rx,
        )
        .await;
    }
}

async fn run_codex_app_server_loop(
    inner: Arc<SessionInner>,
    codex_exe: String,
    cwd: PathBuf,
    approval_timeout_secs: u64,
    allow_danger_full_access: bool,
    resume_session_id: Option<String>,
    mut cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    let (mut proc, mut rx) = match CodexAppServerProcess::spawn(&codex_exe, &cwd) {
        Ok(pair) => pair,
        Err(e) => {
            inner.emit(json!({
                "type": "error",
                "message": format!("Không thể khởi chạy Codex app-server ({}): {}", codex_exe, e),
            }));
            inner.live_loop_running.store(false, Ordering::SeqCst);
            inner.set_status("closed");
            return;
        }
    };

    // JSON-RPC handshake: initialize -> initialized -> thread/start (or thread/resume)
    let init_id = match proc
        .send_request(
            "initialize",
            json!({
                "clientInfo": {
                    "name": "gravity-remote",
                    "version": gravity_remote_core::APP_VERSION,
                }
            }),
        )
        .await
    {
        Ok(id) => id,
        Err(e) => {
            inner.emit(json!({ "type": "error", "message": e }));
            proc.terminate().await;
            inner.live_loop_running.store(false, Ordering::SeqCst);
            inner.set_status("closed");
            return;
        }
    };

    let mut thread_id: Option<String> = resume_session_id.clone();
    let mut thread_req_id: Option<u64> = None;
    let mut active_turn_id: Option<String> = None;
    let mut active_turn_req_id: Option<u64> = None;
    let mut closed_explicitly = false;
    let mut cancel_deadline: Option<tokio::time::Instant> = None;

    // Wait briefly for initialize response and start/resume thread
    let init_deadline = tokio::time::Instant::now() + Duration::from_secs(10);
    while tokio::time::Instant::now() < init_deadline {
        match tokio::time::timeout(Duration::from_secs(5), rx.recv()).await {
            Ok(Some(AcpIncoming::Response { id, error, .. })) if id.as_u64() == Some(init_id) => {
                if let Some(err) = error {
                    inner.emit(json!({
                        "type": "error",
                        "message": format!("Codex initialize failed: {}", err),
                    }));
                    proc.terminate().await;
                    inner.live_loop_running.store(false, Ordering::SeqCst);
                    inner.set_status("closed");
                    return;
                }
                let _ = proc.send_notification("initialized", json!({})).await;
                let req = if let Some(ref tid) = resume_session_id {
                    proc.send_request("thread/resume", json!({ "threadId": tid }))
                        .await
                } else {
                    proc.send_request(
                        "thread/start",
                        json!({ "cwd": cwd.to_string_lossy().to_string() }),
                    )
                    .await
                };
                if let Ok(rid) = req {
                    thread_req_id = Some(rid);
                }
                break;
            }
            Ok(Some(AcpIncoming::Exited(code))) => {
                let tail = proc.stderr_tail(10);
                inner.emit(json!({
                    "type": "error",
                    "message": format!("Codex exited during handshake ({:?}): {}", code, tail),
                }));
                proc.terminate().await;
                inner.live_loop_running.store(false, Ordering::SeqCst);
                inner.set_status("closed");
                return;
            }
            Ok(None) => {
                let tail = proc.stderr_tail(10);
                inner.emit(json!({
                    "type": "error",
                    "message": format!("Codex stdout closed during handshake: {}", tail),
                }));
                proc.terminate().await;
                inner.live_loop_running.store(false, Ordering::SeqCst);
                inner.set_status("closed");
                return;
            }
            _ => continue,
        }
    }

    inner.set_status("idle");

    loop {
        let cancel_sleep = async {
            if let Some(dl) = cancel_deadline {
                tokio::time::sleep_until(dl).await;
            } else {
                std::future::pending::<()>().await;
            }
        };

        tokio::select! {
            _ = cancel_sleep => {
                inner.emit(json!({ "type": "turn_complete", "finish_reason": "cancelled" }));
                break;
            }
            maybe_cmd = cmd_rx.recv() => {
                match maybe_cmd {
                    Some(SessionCommand::Prompt { text, images, client_msg_id }) => {
                        let local_imgs = persist_user_attachments(&inner, &text, &images, client_msg_id);
                        let tid = thread_id.clone().unwrap_or_else(|| inner.id.clone());
                        let model = inner.model.lock().unwrap().clone();
                        let mode = inner.mode.lock().unwrap().clone();
                        let effort = inner.reasoning_effort.lock().unwrap().clone();
                        let params = build_codex_turn_start_params(
                            &tid,
                            &text,
                            &local_imgs,
                            if model.is_empty() { None } else { Some(model.as_str()) },
                            effort.as_deref(),
                            &mode,
                            allow_danger_full_access,
                        );
                        inner.set_status("running");
                        match proc.send_request("turn/start", params).await {
                            Ok(rid) => active_turn_req_id = Some(rid),
                            Err(e) => {
                                inner.emit(json!({ "type": "error", "message": e }));
                                inner.set_status("idle");
                            }
                        }
                    }
                    Some(SessionCommand::SetConfig { model, mode, reply }) => {
                        if let Some(m) = model.filter(|s| !s.trim().is_empty()) {
                            *inner.model.lock().unwrap() = m;
                        }
                        if let Some(md) = mode.filter(|s| !s.trim().is_empty()) {
                            *inner.mode.lock().unwrap() = md;
                        }
                        let m_now = inner.model.lock().unwrap().clone();
                        let md_now = inner.mode.lock().unwrap().clone();
                        inner.emit(json!({
                            "type": "session_config_updated",
                            "model": m_now,
                            "mode": md_now,
                        }));
                        inner.persist_meta();
                        let _ = reply.send(Ok(()));
                    }
                    Some(SessionCommand::Cancel) => {
                        inner.set_status("cancelling");
                        if let (Some(ref tid), Some(ref turn_id)) = (&thread_id, &active_turn_id) {
                            let _ = proc
                                .send_request(
                                    "turn/interrupt",
                                    json!({ "threadId": tid, "turnId": turn_id }),
                                )
                                .await;
                        }
                        cancel_deadline = Some(tokio::time::Instant::now() + Duration::from_secs(3));
                    }
                    Some(SessionCommand::Sleep) => break,
                    Some(SessionCommand::Close) | None => {
                        closed_explicitly = true;
                        break;
                    }
                }
            }
            maybe_msg = rx.recv() => {
                match maybe_msg {
                    Some(AcpIncoming::Response { id, result, error }) => {
                        if id.as_u64() == thread_req_id {
                            if let Some(tid) = result
                                .as_ref()
                                .and_then(|r| r.get("thread").and_then(|t| t.get("id")).or_else(|| r.get("threadId")))
                                .and_then(|v| v.as_str())
                            {
                                thread_id = Some(tid.to_string());
                                *inner.acp_session_id.lock().unwrap() = Some(tid.to_string());
                                inner.persist_meta();
                            }
                        } else if id.as_u64() == active_turn_req_id {
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": format!("Codex turn error: {}", err) }));
                                inner.set_status("idle");
                            } else if let Some(tid) = result
                                .as_ref()
                                .and_then(|r| r.get("turn").and_then(|t| t.get("id")).or_else(|| r.get("turnId")))
                                .and_then(|v| v.as_str())
                            {
                                active_turn_id = Some(tid.to_string());
                            }
                        }
                    }
                    Some(AcpIncoming::Notification { method, params }) => {
                        for ev in translate_codex_notification(&method, &params) {
                            let is_done = matches!(ev, ProviderEvent::TurnComplete { .. });
                            emit_provider_event(&inner, ev);
                            if is_done {
                                active_turn_id = None;
                                cancel_deadline = None;
                                inner.set_status("idle");
                            }
                        }
                    }
                    Some(AcpIncoming::ServerRequest { id, method, params }) => {
                        let is_file = method.contains("fileChange");
                        let is_cmd = method.contains("commandExecution");
                        if is_file || is_cmd {
                            let cur_mode = inner.mode.lock().unwrap().clone();
                            if is_file && codex_auto_approves_file_changes(&cur_mode) {
                                let _ = proc.send_response(id, json!({ "decision": "accept" })).await;
                                continue;
                            }
                            let req_id = format!("codex_{}", id);
                            let title = if is_cmd {
                                "Codex · Shell Command".to_string()
                            } else {
                                "Codex · File Change".to_string()
                            };
                            let detail = serde_json::to_string_pretty(&params).unwrap_or_default();
                            let tool_name = if is_cmd { "Bash" } else { "fileChange" };
                            let assess =
                                assess_approval(tool_name, &title, &detail, &inner.cwd, false);
                            let raw_options = json!([
                                {"optionId": "allow_once", "name": "Cho phép lần này", "kind": "allow_once"},
                                {"optionId": "allow_always", "name": "Cho phép cả phiên", "kind": "allow_always"},
                                {"optionId": "deny", "name": "Từ chối", "kind": "reject_once"}
                            ]);
                            let options = filter_options_for_assessment(raw_options, &assess);
                            let snap = inner.emit(json!({
                                "type": "approval_required",
                                "request_id": req_id,
                                "title": title,
                                "detail": detail,
                                "options": options,
                                "timeout_seconds": approval_timeout_secs,
                                "is_dangerous": assess.is_dangerous,
                                "danger_kinds": assess.kinds,
                                "requires_step_up": assess.requires_step_up,
                                "clamp_to_allow_once": assess.clamp_to_allow_once,
                                "command_prefix": assess.command_prefix,
                                "danger_reason": assess.reason,
                            }));
                            let (tx, mut arx) = oneshot::channel::<String>();
                            *inner.pending_approval.lock().unwrap() = Some(PendingApproval {
                                request_id: req_id.clone(),
                                event_snapshot: snap,
                                assessment: assess,
                                tx,
                            });
                            let deadline = tokio::time::Instant::now()
                                + Duration::from_secs(approval_timeout_secs);
                            let decision: String;
                            let mut abort_session = false;
                            loop {
                                tokio::select! {
                                    res = &mut arx => {
                                        decision = res.unwrap_or_else(|_| "deny".to_string());
                                        break;
                                    }
                                    _ = tokio::time::sleep_until(deadline) => {
                                        decision = "deny".to_string();
                                        break;
                                    }
                                    cmd = cmd_rx.recv() => {
                                        match cmd {
                                            Some(SessionCommand::Cancel) => {
                                                decision = "deny".to_string();
                                                break;
                                            }
                                            Some(SessionCommand::Sleep) => {
                                                decision = "deny".to_string();
                                                abort_session = true;
                                                break;
                                            }
                                            Some(SessionCommand::Close) | None => {
                                                decision = "deny".to_string();
                                                closed_explicitly = true;
                                                abort_session = true;
                                                break;
                                            }
                                            _ => {}
                                        }
                                    }
                                }
                            }
                            *inner.pending_approval.lock().unwrap() = None;
                            inner.emit(json!({
                                "type": "approval_resolved",
                                "request_id": req_id,
                                "decision": decision,
                            }));
                            let _ = proc
                                .send_response(id, map_decision_to_codex_response(&decision))
                                .await;
                            if abort_session {
                                break;
                            }
                        }
                    }
                    other => {
                        let code = match other {
                            Some(AcpIncoming::Exited(c)) => c,
                            _ => None,
                        };
                        let tail = proc.stderr_tail(10);
                        if !tail.is_empty() && !closed_explicitly {
                            inner.emit(json!({
                                "type": "error",
                                "message": format!("Codex exited ({:?}): {}", code, tail),
                            }));
                        }
                        break;
                    }
                }
            }
        }
    }

    proc.terminate().await;
    inner.live_loop_running.store(false, Ordering::SeqCst);
    if closed_explicitly {
        inner.set_status("closed");
    } else {
        inner.set_status("dormant");
    }
}

/// Graceful fallback for older Codex CLI builds that lack `codex app-server` (`codex exec --json` — EC-55).
async fn run_codex_exec_fallback_loop(
    inner: Arc<SessionInner>,
    codex_exe: String,
    cwd: PathBuf,
    allow_danger_full_access: bool,
    mut resume_thread_id: Option<String>,
    mut cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    inner.set_status("idle");
    let mut closed_explicitly = false;

    while let Some(cmd) = cmd_rx.recv().await {
        match cmd {
            SessionCommand::Prompt {
                text,
                images,
                client_msg_id,
            } => {
                let local_imgs = persist_user_attachments(&inner, &text, &images, client_msg_id);
                let model = inner.model.lock().unwrap().clone();
                let mode = inner.mode.lock().unwrap().clone();
                let args = build_codex_exec_args(
                    &text,
                    &local_imgs,
                    if model.is_empty() { None } else { Some(model.as_str()) },
                    &mode,
                    allow_danger_full_access,
                    resume_thread_id.as_deref(),
                );
                let lower = codex_exe.to_ascii_lowercase();
                let mut command = if lower.ends_with(".cmd") || lower.ends_with(".bat") {
                    let mut c = Command::new("cmd.exe");
                    c.arg("/C").arg(&codex_exe).args(&args);
                    c
                } else {
                    let mut c = Command::new(&codex_exe);
                    c.args(&args);
                    c
                };
                command
                    .current_dir(&cwd)
                    .stdin(Stdio::null())
                    .stdout(Stdio::piped())
                    .stderr(Stdio::piped());
                for (k, v) in AGY_QUIET_ENVS {
                    command.env(k, v);
                }
                #[cfg(windows)]
                {
                    command.creation_flags(HIDDEN_BG_CREATION_FLAGS);
                }

                inner.set_status("running");
                let mut child = match command.spawn() {
                    Ok(c) => c,
                    Err(e) => {
                        inner.emit(json!({
                            "type": "error",
                            "message": format!("Không thể chạy Codex exec ({}): {}", codex_exe, e),
                        }));
                        inner.set_status("idle");
                        continue;
                    }
                };
                let job = ProcessJobObject::new();
                if let (Some(ref j), Some(pid)) = (&job, child.id()) {
                    let _ = j.assign_pid(pid);
                }
                let mut saw_turn_complete = false;
                if let Some(stdout) = child.stdout.take() {
                    let mut lines = BufReader::new(stdout).lines();
                    loop {
                        tokio::select! {
                            next_line = lines.next_line() => {
                                match next_line {
                                    Ok(Some(line)) => {
                                        if let Ok(val) = serde_json::from_str::<Value>(line.trim()) {
                                            for ev in translate_codex_exec_value(&val) {
                                                if let ProviderEvent::SessionReady { ref provider_session_id } = ev {
                                                    resume_thread_id = Some(provider_session_id.clone());
                                                }
                                                if matches!(ev, ProviderEvent::TurnComplete { .. }) {
                                                    saw_turn_complete = true;
                                                }
                                                emit_provider_event(&inner, ev);
                                            }
                                        }
                                    }
                                    _ => break,
                                }
                            }
                            ctrl = cmd_rx.recv() => {
                                match ctrl {
                                    Some(SessionCommand::Cancel) => {
                                        if let Some(ref j) = job { j.terminate_all(); }
                                        let _ = child.kill().await;
                                        inner.emit(json!({ "type": "turn_complete", "finish_reason": "cancelled" }));
                                        saw_turn_complete = true;
                                        break;
                                    }
                                    Some(SessionCommand::Sleep) => {
                                        if let Some(ref j) = job { j.terminate_all(); }
                                        let _ = child.kill().await;
                                        inner.live_loop_running.store(false, Ordering::SeqCst);
                                        inner.set_status("dormant");
                                        return;
                                    }
                                    Some(SessionCommand::Close) | None => {
                                        if let Some(ref j) = job { j.terminate_all(); }
                                        let _ = child.kill().await;
                                        inner.live_loop_running.store(false, Ordering::SeqCst);
                                        inner.set_status("closed");
                                        return;
                                    }
                                    _ => {}
                                }
                            }
                        }
                    }
                }
                let _ = child.wait().await;
                if !saw_turn_complete {
                    inner.emit(json!({ "type": "turn_complete", "finish_reason": "stop" }));
                }
                inner.set_status("idle");
            }
            SessionCommand::SetConfig { model, mode, reply } => {
                if let Some(m) = model.filter(|s| !s.trim().is_empty()) {
                    *inner.model.lock().unwrap() = m;
                }
                if let Some(md) = mode.filter(|s| !s.trim().is_empty()) {
                    *inner.mode.lock().unwrap() = md;
                }
                let m_now = inner.model.lock().unwrap().clone();
                let md_now = inner.mode.lock().unwrap().clone();
                inner.emit(json!({
                    "type": "session_config_updated",
                    "model": m_now,
                    "mode": md_now,
                }));
                inner.persist_meta();
                let _ = reply.send(Ok(()));
            }
            SessionCommand::Cancel => {
                inner.set_status("idle");
            }
            SessionCommand::Sleep => break,
            SessionCommand::Close => {
                closed_explicitly = true;
                break;
            }
        }
    }

    inner.live_loop_running.store(false, Ordering::SeqCst);
    if closed_explicitly {
        inner.set_status("closed");
    } else {
        inner.set_status("dormant");
    }
}

#[cfg(test)]
mod tests {
    use std::sync::{Arc, RwLock};
    use std::time::Duration;

    use gravity_remote_core::config::{BridgeConfig, ProjectInfo};
    use gravity_remote_core::providers::claude::discover_claude_capabilities;
    use gravity_remote_core::providers::codex::discover_codex_capabilities;
    use gravity_remote_core::providers::ProviderId;

    use crate::session_manager::SessionManager;

    fn make_proj(dir: &std::path::Path) -> ProjectInfo {
        ProjectInfo {
            id: "proj_s14".to_string(),
            name: "Sprint14".to_string(),
            path: dir.to_string_lossy().to_string(),
            is_git: false,
            source: "custom".to_string(),
            is_managed: true,
            pinned: false,
            default_model: None,
            default_mode: None,
            default_provider: None,
        }
    }

    #[tokio::test]
    async fn test_ec44_ec45_claude_error_handling_and_provider_capabilities_isolation() {
        let tmp = std::env::temp_dir().join(format!("gr_s14_caps_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(tmp.join(".claude").join("commands")).unwrap();
        std::fs::create_dir_all(tmp.join(".agents").join("skills").join("rust-lint")).unwrap();
        std::fs::write(tmp.join("CLAUDE.md"), "# Claude Rules").unwrap();
        std::fs::write(tmp.join(".claude").join("commands").join("deploy.md"), "Deploy").unwrap();
        std::fs::write(
            tmp.join(".mcp.json"),
            r#"{"mcpServers":{"claude_local_mcp":{"command":"node"}}}"#,
        )
        .unwrap();
        std::fs::write(tmp.join("AGENTS.md"), "# Codex Rules").unwrap();
        std::fs::write(
            tmp.join(".agents").join("skills").join("rust-lint").join("SKILL.md"),
            "name: rust-lint",
        )
        .unwrap();

        // EC-45: Provider-specific capabilities stay strictly isolated
        let (_cs, cm, c_rules, c_cmds) = discover_claude_capabilities(Some(&tmp));
        assert!(c_rules);
        assert!(cm.iter().any(|m| m == "claude_local_mcp"));
        assert!(c_cmds.iter().any(|c| c["name"] == "/deploy"));

        let (xs, _xm, x_rules, _x_cmds) = discover_codex_capabilities(Some(&tmp));
        assert!(x_rules);
        assert!(xs.iter().any(|s| s == "rust-lint"));

        // EC-44: Nonexistent Claude executable emits clear error & closes without hanging
        let mut cfg = BridgeConfig::default();
        cfg.providers.claude_code.executable = Some("nonexistent-claude-bin-xyz.exe".to_string());
        let mgr = SessionManager::new_with_persistence(Arc::new(RwLock::new(cfg)), false);
        let summary = mgr
            .create_session_with_provider(
                make_proj(&tmp),
                Some(ProviderId::ClaudeCode),
                Some("sonnet".to_string()),
                Some("default".to_string()),
                None,
            )
            .unwrap();
        assert_eq!(summary.provider, ProviderId::ClaudeCode);
        tokio::time::sleep(Duration::from_millis(250)).await;
        let hist = mgr.get_session_history(&summary.id).unwrap_or_default();
        assert!(
            hist.iter().any(|e| e["type"] == "error"),
            "Expected error event on missing Claude binary, got: {:?}",
            hist
        );

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[tokio::test]
    async fn test_ec46_ec47_ec55_mock_codex_exec_fallback_end_to_end() {
        let tmp = std::env::temp_dir().join(format!("gr_s14_codex_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();

        // Mock codex.cmd: rejects `app-server --help` (triggers EC-55 fallback to `codex exec --json`)
        let mock_codex = tmp.join("codex.cmd");
        let script = concat!(
            "@echo off\r\n",
            "if \"%1\"==\"app-server\" exit /b 1\r\n",
            "echo {\"type\":\"thread.started\",\"thread_id\":\"th_mock_77\"}\r\n",
            "echo {\"type\":\"item.completed\",\"item\":{\"id\":\"m1\",\"type\":\"agent_message\",\"text\":\"Hello from Codex fallback\"}}\r\n",
            "echo {\"type\":\"turn.completed\",\"usage\":{\"input_tokens\":100,\"output_tokens\":25}}\r\n"
        );
        std::fs::write(&mock_codex, script).unwrap();

        let mut cfg = BridgeConfig::default();
        cfg.providers.codex.executable = Some(mock_codex.to_string_lossy().to_string());
        let mgr = SessionManager::new_with_persistence(Arc::new(RwLock::new(cfg)), false);

        let summary = mgr
            .create_session_with_provider(
                make_proj(&tmp),
                Some(ProviderId::Codex),
                Some("gpt-5.3-codex".to_string()),
                Some("default".to_string()),
                Some("medium".to_string()),
            )
            .unwrap();
        assert_eq!(summary.provider, ProviderId::Codex);
        assert_eq!(summary.reasoning_effort.as_deref(), Some("medium"));

        let (_replay, mut rx) = mgr.subscribe(&summary.id, 0).unwrap();
        mgr.send_prompt(&summary.id, "Say hello".to_string())
            .await
            .unwrap();

        let mut saw_text = false;
        let mut saw_done = false;
        let deadline = tokio::time::Instant::now() + Duration::from_secs(8);
        while tokio::time::Instant::now() < deadline && !(saw_text && saw_done) {
            if let Ok(Ok(ev)) = tokio::time::timeout(Duration::from_secs(2), rx.recv()).await {
                if ev["type"] == "text_delta"
                    && ev["text"]
                        .as_str()
                        .unwrap_or("")
                        .contains("Hello from Codex fallback")
                {
                    saw_text = true;
                }
                if ev["type"] == "turn_complete" {
                    saw_done = true;
                }
            }
        }
        assert!(saw_text, "Expected text_delta from mock Codex exec fallback");
        assert!(saw_done, "Expected turn_complete from mock Codex exec fallback");
        assert!(mgr.close_session(&summary.id).await);

        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[tokio::test]
    async fn test_ec47_ec49_mock_claude_stream_json_and_approval_roundtrip() {
        let tmp = std::env::temp_dir().join(format!("gr_s14_claude_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();

        let mock_py = tmp.join("mock_claude.py");
        let py_src = r#"
import sys, json
print(json.dumps({"type": "system", "subtype": "init", "session_id": "cld_mock_99"}), flush=True)
for line in sys.stdin:
    line = line.strip()
    if not line:
        continue
    msg = json.loads(line)
    if msg.get("type") == "user":
        print(json.dumps({"type": "stream_event", "event": {"type": "content_block_delta", "delta": {"type": "text_delta", "text": "Running check..."}}}), flush=True)
        print(json.dumps({"type": "control_request", "request_id": "req_claude_1", "request": {"subtype": "can_use_tool", "tool_name": "Bash", "input": {"command": "cargo check"}}}), flush=True)
    elif msg.get("type") == "control_response":
        resp = msg.get("response", {}).get("response", {})
        behavior = resp.get("behavior", "deny")
        print(json.dumps({"type": "stream_event", "event": {"type": "content_block_delta", "delta": {"type": "text_delta", "text": " decision=" + behavior}}}), flush=True)
        print(json.dumps({"type": "result", "subtype": "success", "is_error": False, "usage": {"input_tokens": 50, "output_tokens": 10}}), flush=True)
        break
"#;
        std::fs::write(&mock_py, py_src).unwrap();

        let mock_cmd = tmp.join("claude.cmd");
        let cmd_src = format!("@echo off\r\npython -u \"{}\"\r\n", mock_py.display());
        std::fs::write(&mock_cmd, cmd_src).unwrap();

        let mut cfg = BridgeConfig::default();
        cfg.providers.claude_code.executable = Some(mock_cmd.to_string_lossy().to_string());
        let mgr = SessionManager::new_with_persistence(Arc::new(RwLock::new(cfg)), false);

        let summary = mgr
            .create_session_with_provider(
                make_proj(&tmp),
                Some(ProviderId::ClaudeCode),
                Some("sonnet".to_string()),
                Some("default".to_string()),
                None,
            )
            .unwrap();
        let (_replay, mut rx) = mgr.subscribe(&summary.id, 0).unwrap();

        mgr.send_prompt(&summary.id, "Check build".to_string())
            .await
            .unwrap();

        let mut resolved_approval = false;
        let mut saw_allow_echo = false;
        let mut saw_done = false;
        let deadline = tokio::time::Instant::now() + Duration::from_secs(10);
        while tokio::time::Instant::now() < deadline && !saw_done {
            if let Ok(Ok(ev)) = tokio::time::timeout(Duration::from_secs(2), rx.recv()).await {
                if ev["type"] == "approval_required" && !resolved_approval {
                    let req_id = ev["request_id"].as_str().unwrap_or("").to_string();
                    assert_eq!(req_id, "req_claude_1");
                    mgr.resolve_approval(&summary.id, &req_id, "allow_once")
                        .unwrap();
                    resolved_approval = true;
                } else if ev["type"] == "text_delta"
                    && ev["text"].as_str().unwrap_or("").contains("decision=allow")
                {
                    saw_allow_echo = true;
                } else if ev["type"] == "turn_complete" {
                    saw_done = true;
                }
            }
        }
        assert!(resolved_approval, "Expected approval_required from mock Claude");
        assert!(saw_allow_echo, "Expected mock Claude to receive allow control_response");
        assert!(saw_done, "Expected turn_complete from mock Claude");
        assert!(mgr.close_session(&summary.id).await);

        let _ = std::fs::remove_dir_all(&tmp);
    }
}
