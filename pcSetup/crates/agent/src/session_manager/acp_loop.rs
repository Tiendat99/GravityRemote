use std::collections::{HashMap, VecDeque};
use std::path::PathBuf;
use std::sync::atomic::Ordering;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde_json::{json, Value};
use tokio::sync::{mpsc, oneshot};

use gravity_remote_core::acp::{
    is_false_success_verification_required, AcpIncoming, AcpProcess,
};

use super::acp_codec::{
    collect_history_update, extension_for_mime, map_decision_to_acp_outcome,
    save_session_media_base64, translate_session_update, HistoryAccumulator,
};
use super::{PendingApproval, PromptImageAttachment, SessionCommand, SessionInner};
use crate::danger::{assess_approval, filter_options_for_assessment};

const AGY_STALL_TIMEOUT: Duration = Duration::from_secs(30);
const AGY_STALL_CANCEL_WAIT: Duration = Duration::from_secs(10);

#[derive(Clone)]
struct PendingPrompt {
    text: String,
    images: Vec<PromptImageAttachment>,
    client_msg_id: Option<String>,
}

struct PendingConfigBatch {
    remaining: usize,
    first_err: Option<String>,
    reply: Option<oneshot::Sender<Result<(), String>>>,
}

async fn dispatch_prompt_to_acp(
    inner: &SessionInner,
    proc: &mut AcpProcess,
    acp_sid: &str,
    prompt: PendingPrompt,
) -> Result<u64, String> {
    {
        let mut title_guard = inner.title.lock().unwrap();
        if title_guard.is_empty() || *title_guard == "Cuộc trò chuyện mới" {
            let clean = prompt.text.lines().next().unwrap_or("").trim();
            if !clean.is_empty() {
                let preview: String = clean.chars().take(64).collect();
                *title_guard = preview;
            }
        }
    }
    inner.touch_updated();
    inner.persist_meta();

    let mut saved_attachments: Vec<Value> = Vec::new();
    for (idx, img) in prompt.images.iter().enumerate() {
        let filename = img
            .filename
            .clone()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| format!("image_{}.{}", idx + 1, extension_for_mime(&img.mime_type)));
        if let Some((media_id, url)) =
            save_session_media_base64(&inner.id, &img.base64_data, &img.mime_type)
        {
            saved_attachments.push(json!({
                "media_id": media_id,
                "url": url,
                "mime_type": img.mime_type,
                "filename": filename,
            }));
        }
    }

    inner.emit(json!({
        "type": "user_message",
        "text": prompt.text,
        "has_images": !prompt.images.is_empty(),
        "attachments": saved_attachments,
        "client_msg_id": prompt.client_msg_id,
    }));

    let mut content_blocks: Vec<Value> = Vec::new();
    for img in &prompt.images {
        content_blocks.push(json!({
            "type": "image",
            "data": img.base64_data,
            "mimeType": img.mime_type,
        }));
    }
    if !prompt.text.is_empty() {
        content_blocks.push(json!({
            "type": "text",
            "text": prompt.text,
        }));
    }

    inner.set_status("running");
    proc.send_request(
        "session/prompt",
        json!({
            "sessionId": acp_sid,
            "prompt": content_blocks,
        }),
    )
    .await
}

pub(super) async fn run_acp_session_loop(
    inner: Arc<SessionInner>,
    agy_exe: String,
    app_data_dir: String,
    cwd: PathBuf,
    approval_timeout_secs: u64,
    resume_acp_session_id: Option<String>,
    mut cmd_rx: mpsc::Receiver<SessionCommand>,
) {
    let initial_mode = inner.mode.lock().unwrap().clone();
    let mut extra: Vec<&str> = Vec::new();
    if !app_data_dir.is_empty() {
        extra.push("--app-data-dir");
        extra.push(&app_data_dir);
    }
    if initial_mode == "auto" {
        extra.push("--dangerously-skip-permissions");
    }

    let (mut proc, mut acp_rx) = match AcpProcess::spawn(&agy_exe, &cwd, &extra) {
        Ok(pair) => pair,
        Err(err) => {
            inner.emit(json!({ "type": "error", "message": err }));
            inner.live_loop_running.store(false, Ordering::SeqCst);
            inner.set_status("dormant");
            return;
        }
    };

    let init_req = proc
        .send_request(
            "initialize",
            json!({
                "protocolVersion": 1,
                "clientCapabilities": {
                    "fs": { "readTextFile": true, "writeTextFile": true }
                },
                "clientInfo": {
                    "name": "gravity-remote-agent",
                    "version": env!("CARGO_PKG_VERSION")
                }
            }),
        )
        .await;
    if let Err(e) = init_req {
        inner.emit(json!({ "type": "error", "message": e }));
        proc.terminate().await;
        inner.live_loop_running.store(false, Ordering::SeqCst);
        inner.set_status("dormant");
        return;
    }

    let mut acp_session_id: Option<String> = None;
    let mut new_or_load_req_id: Option<u64> = None;
    let mut active_prompt_req_id: Option<u64> = None;
    let mut active_prompt_payload: Option<PendingPrompt> = None;
    let mut active_prompt_first_token = false;
    let mut active_prompt_stall_retried = false;
    let mut active_prompt_corpse_adopted = false;
    let mut active_prompt_chars: usize = 0;
    let mut last_update_at = tokio::time::Instant::now();
    let mut turn_text_acc = String::new();
    let mut pending_prompt_queue: VecDeque<PendingPrompt> = VecDeque::new();
    let mut pending_config_reqs: HashMap<u64, Arc<Mutex<PendingConfigBatch>>> = HashMap::new();
    let mut replaying_history = false;
    let mut history_acc = HistoryAccumulator::default();
    let mut req_seq: u64 = 1;
    let mut closed_explicitly = false;

    loop {
        let stall_deadline = if active_prompt_req_id.is_some() && !active_prompt_stall_retried {
            Some(last_update_at + AGY_STALL_TIMEOUT)
        } else {
            None
        };
        let coalesce_deadline = inner
            .next_coalesce_deadline()
            .map(tokio::time::Instant::from_std);

        let stall_sleep = async {
            if let Some(dl) = stall_deadline {
                tokio::time::sleep_until(dl).await;
            } else {
                std::future::pending::<()>().await;
            }
        };
        let coalesce_sleep = async {
            if let Some(dl) = coalesce_deadline {
                tokio::time::sleep_until(dl).await;
            } else {
                std::future::pending::<()>().await;
            }
        };

        tokio::select! {
            _ = coalesce_sleep => {
                inner.flush_due_deltas();
            }
            _ = stall_sleep => {
                // EC-80: 30s silent stall -> session/cancel (wait up to 10s), then resend once
                if let (Some(ref sid), Some(orig_prompt)) = (&acp_session_id, active_prompt_payload.clone()) {
                    active_prompt_stall_retried = true;
                    let _ = proc.send_notification("session/cancel", json!({ "sessionId": sid })).await;
                    let cancel_wait_until = tokio::time::Instant::now() + AGY_STALL_CANCEL_WAIT;
                    while tokio::time::Instant::now() < cancel_wait_until {
                        match tokio::time::timeout(Duration::from_millis(250), acp_rx.recv()).await {
                            Ok(Some(AcpIncoming::Response { id, .. })) if id.as_u64() == active_prompt_req_id => break,
                            Ok(Some(AcpIncoming::Notification { method, params })) if method == "session/update" => {
                                translate_session_update(&inner, &params);
                            }
                            Ok(Some(AcpIncoming::Exited(_))) | Ok(None) => break,
                            _ => {}
                        }
                    }
                    active_prompt_chars = 0;
                    turn_text_acc.clear();
                    last_update_at = tokio::time::Instant::now();
                    match dispatch_prompt_to_acp(&inner, &mut proc, sid, orig_prompt).await {
                        Ok(pid) => active_prompt_req_id = Some(pid),
                        Err(e) => {
                            active_prompt_req_id = None;
                            active_prompt_payload = None;
                            inner.emit(json!({ "type": "error", "message": e }));
                            inner.set_status("idle");
                        }
                    }
                }
            }
            Some(cmd) = cmd_rx.recv() => {
                match cmd {
                    SessionCommand::Prompt { text, images, client_msg_id } => {
                        let prompt = PendingPrompt { text, images, client_msg_id };
                        if let Some(ref sid) = acp_session_id {
                            if active_prompt_req_id.is_none() {
                                active_prompt_payload = Some(prompt.clone());
                                active_prompt_first_token = false;
                                active_prompt_stall_retried = false;
                                active_prompt_corpse_adopted = false;
                                active_prompt_chars = 0;
                                turn_text_acc.clear();
                                last_update_at = tokio::time::Instant::now();
                                match dispatch_prompt_to_acp(&inner, &mut proc, sid, prompt).await {
                                    Ok(pid) => active_prompt_req_id = Some(pid),
                                    Err(e) => {
                                        active_prompt_payload = None;
                                        inner.emit(json!({ "type": "error", "message": e }));
                                        inner.set_status("idle");
                                    }
                                }
                            } else {
                                pending_prompt_queue.push_back(prompt);
                            }
                        } else {
                            pending_prompt_queue.push_back(prompt);
                        }
                    }
                    SessionCommand::SetConfig { model, mode, reply } => {
                        let desired_model = model.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
                        let desired_mode = mode.map(|s| s.trim().to_string()).filter(|s| !s.is_empty());

                        if let Some(ref m) = desired_model {
                            *inner.model.lock().unwrap() = m.clone();
                        }
                        if let Some(ref md) = desired_mode {
                            *inner.mode.lock().unwrap() = md.clone();
                        }
                        inner.persist_meta();

                        if let Some(ref sid) = acp_session_id {
                            let mut sent_rids: Vec<u64> = Vec::new();
                            let mut err_msg: Option<String> = None;
                            if let Some(ref m) = desired_model {
                                match proc.send_request("session/set_model", json!({
                                    "sessionId": sid,
                                    "modelId": m,
                                })).await {
                                    Ok(rid) => sent_rids.push(rid),
                                    Err(e) => err_msg = Some(e),
                                }
                            }
                            if err_msg.is_none() {
                                if let Some(ref md) = desired_mode {
                                    match proc.send_request("session/set_mode", json!({
                                        "sessionId": sid,
                                        "modeId": md,
                                    })).await {
                                        Ok(rid) => sent_rids.push(rid),
                                        Err(e) => err_msg = Some(e),
                                    }
                                }
                            }
                            if let Some(e) = err_msg {
                                let _ = reply.send(Err(e));
                            } else if !sent_rids.is_empty() {
                                let batch = Arc::new(Mutex::new(PendingConfigBatch {
                                    remaining: sent_rids.len(),
                                    first_err: None,
                                    reply: Some(reply),
                                }));
                                for rid in sent_rids {
                                    pending_config_reqs.insert(rid, Arc::clone(&batch));
                                }
                            } else {
                                let _ = reply.send(Ok(()));
                            }
                        } else {
                            let _ = reply.send(Ok(()));
                        }
                    }
                    SessionCommand::Cancel => {
                        if let Some(ref sid) = acp_session_id {
                            let _ = proc.send_notification("session/cancel", json!({ "sessionId": sid })).await;
                        }
                        if active_prompt_req_id.is_some() {
                            inner.set_status("cancelling");
                        } else {
                            inner.set_status("idle");
                        }
                    }
                    SessionCommand::Sleep => {
                        proc.terminate().await;
                        break;
                    }
                    SessionCommand::Close => {
                        closed_explicitly = true;
                        proc.terminate().await;
                        break;
                    }
                }
            }
            Some(incoming) = acp_rx.recv() => {
                match incoming {
                    AcpIncoming::Response { id, result, error } => {
                        let id_num = id.as_u64();
                        if id_num == Some(1) {
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": format!("ACP initialize error: {}", err) }));
                                break;
                            }
                            if let Some(ref target_sid) = resume_acp_session_id {
                                replaying_history = true;
                                if let Ok(lid) = proc.send_request("session/load", json!({
                                    "sessionId": target_sid,
                                    "cwd": cwd.to_string_lossy(),
                                    "mcpServers": []
                                })).await {
                                    new_or_load_req_id = Some(lid);
                                }
                            } else if let Ok(nid) = proc.send_request("session/new", json!({
                                "cwd": cwd.to_string_lossy(),
                                "mcpServers": []
                            })).await {
                                new_or_load_req_id = Some(nid);
                            }
                        } else if id_num.is_some() && id_num == new_or_load_req_id {
                            new_or_load_req_id = None;
                            if let Some(err) = error {
                                if replaying_history {
                                    inner.mark_resume_unavailable(format!("ACP session/load unavailable: {}", err));
                                    inner.set_status("idle");
                                } else {
                                    inner.emit(json!({ "type": "error", "message": format!("ACP session error: {}", err) }));
                                }
                                break;
                            }
                            let sid = result
                                .as_ref()
                                .and_then(|r| r.get("sessionId"))
                                .and_then(|s| s.as_str())
                                .map(|s| s.to_string())
                                .or_else(|| resume_acp_session_id.clone())
                                .unwrap_or_else(|| "default".to_string());
                            acp_session_id = Some(sid.clone());
                            *inner.acp_session_id.lock().unwrap() = Some(sid.clone());

                            if replaying_history {
                                replaying_history = false;
                                let events = std::mem::take(&mut history_acc.events);
                                inner.replace_history_from_acp(events);
                            }

                            let desired_model = inner.model.lock().unwrap().clone();
                            let current_model = result
                                .as_ref()
                                .and_then(|r| r.get("models"))
                                .and_then(|m| m.get("currentModelId"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("");
                            if !desired_model.is_empty() && desired_model != current_model {
                                let _ = proc.send_request("session/set_model", json!({
                                    "sessionId": sid,
                                    "modelId": desired_model,
                                })).await;
                            }

                            let desired_mode = inner.mode.lock().unwrap().clone();
                            let current_mode = result
                                .as_ref()
                                .and_then(|r| r.get("modes"))
                                .and_then(|m| m.get("currentModeId"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("default");
                            if !desired_mode.is_empty() && desired_mode != current_mode {
                                let _ = proc.send_request("session/set_mode", json!({
                                    "sessionId": sid,
                                    "modeId": desired_mode,
                                })).await;
                            }

                            inner.persist_meta();

                            if let Some(next_prompt) = pending_prompt_queue.pop_front() {
                                active_prompt_payload = Some(next_prompt.clone());
                                active_prompt_first_token = false;
                                active_prompt_stall_retried = false;
                                active_prompt_corpse_adopted = false;
                                active_prompt_chars = 0;
                                turn_text_acc.clear();
                                last_update_at = tokio::time::Instant::now();
                                match dispatch_prompt_to_acp(&inner, &mut proc, &sid, next_prompt).await {
                                    Ok(pid) => active_prompt_req_id = Some(pid),
                                    Err(e) => {
                                        active_prompt_payload = None;
                                        inner.emit(json!({ "type": "error", "message": e }));
                                        inner.set_status("idle");
                                    }
                                }
                            } else {
                                inner.set_status("idle");
                            }
                        } else if id_num.is_some() && id_num == active_prompt_req_id {
                            active_prompt_req_id = None;
                            active_prompt_payload = None;
                            if let Some(err) = error {
                                inner.emit(json!({ "type": "error", "message": err.to_string() }));
                            }
                            if is_false_success_verification_required(&turn_text_acc) {
                                inner.emit(json!({
                                    "type": "error",
                                    "code": "auth_verification",
                                    "keep_signed_in": true,
                                    "message": "Antigravity requires verification (check desktop/browser). Signed-in state preserved.",
                                }));
                            }
                            if active_prompt_chars > 0 && inner.context_used.lock().unwrap().is_none() {
                                let est = (active_prompt_chars / 4).max(1) as u64;
                                *inner.context_used.lock().unwrap() = Some(est);
                                inner.emit(json!({
                                    "type": "context_usage",
                                    "used": est,
                                    "size": 200_000,
                                    "synthetic": true,
                                }));
                            }
                            let stop_reason = result
                                .as_ref()
                                .and_then(|r| r.get("stopReason"))
                                .and_then(|s| s.as_str())
                                .unwrap_or("stop");
                            inner.emit(json!({ "type": "turn_complete", "finish_reason": stop_reason }));

                            if let Some(next_prompt) = pending_prompt_queue.pop_front() {
                                if let Some(ref sid) = acp_session_id {
                                    active_prompt_payload = Some(next_prompt.clone());
                                    active_prompt_first_token = false;
                                    active_prompt_stall_retried = false;
                                    active_prompt_corpse_adopted = false;
                                    active_prompt_chars = 0;
                                    turn_text_acc.clear();
                                    last_update_at = tokio::time::Instant::now();
                                    match dispatch_prompt_to_acp(&inner, &mut proc, sid, next_prompt).await {
                                        Ok(pid) => active_prompt_req_id = Some(pid),
                                        Err(e) => {
                                            active_prompt_payload = None;
                                            inner.emit(json!({ "type": "error", "message": e }));
                                            inner.set_status("idle");
                                        }
                                    }
                                } else {
                                    inner.set_status("idle");
                                }
                            } else {
                                inner.set_status("idle");
                            }
                        } else if let Some(rid) = id_num {
                            if let Some(batch) = pending_config_reqs.remove(&rid) {
                                let mut guard = batch.lock().unwrap();
                                guard.remaining = guard.remaining.saturating_sub(1);
                                if let Some(err) = error {
                                    if guard.first_err.is_none() {
                                        guard.first_err = Some(err.to_string());
                                    }
                                }
                                if guard.remaining == 0 {
                                    if let Some(tx) = guard.reply.take() {
                                        if let Some(err_msg) = guard.first_err.take() {
                                            let _ = tx.send(Err(err_msg));
                                        } else {
                                            let model_now = inner.model.lock().unwrap().clone();
                                            let mode_now = inner.mode.lock().unwrap().clone();
                                            inner.emit(json!({
                                                "type": "session_config_updated",
                                                "model": model_now,
                                                "mode": mode_now,
                                            }));
                                            inner.set_status(if active_prompt_req_id.is_some() { "running" } else { "idle" });
                                            let _ = tx.send(Ok(()));
                                        }
                                    }
                                }
                            }
                        }
                    }
                    AcpIncoming::Notification { method, params } => {
                        if method == "gravity/frame_oversized" {
                            let msg = params
                                .get("message")
                                .and_then(|v| v.as_str())
                                .unwrap_or("Oversized NDJSON frame dropped");
                            inner.emit(json!({ "type": "error", "message": msg }));
                        } else if method == "session/update" {
                            last_update_at = tokio::time::Instant::now();
                            if replaying_history {
                                collect_history_update(&mut history_acc, &inner, &params);
                            } else {
                                active_prompt_first_token = true;
                                if let Some(chunk) = params
                                    .get("update")
                                    .and_then(|u| u.get("content"))
                                    .and_then(|c| c.get("text"))
                                    .and_then(|v| v.as_str())
                                {
                                    active_prompt_chars = active_prompt_chars.saturating_add(chunk.len());
                                    if params
                                        .get("update")
                                        .and_then(|u| u.get("sessionUpdate"))
                                        .and_then(|v| v.as_str())
                                        == Some("agent_message_chunk")
                                    {
                                        turn_text_acc.push_str(chunk);
                                    }
                                }
                                translate_session_update(&inner, &params);
                            }
                        }
                    }
                    AcpIncoming::ServerRequest { id, method, params } => {
                        if method == "session/request_permission" {
                            let req_id = format!("req_{}", req_seq);
                            req_seq += 1;
                            let title = params
                                .get("toolCall")
                                .and_then(|tc| tc.get("title"))
                                .and_then(|t| t.as_str())
                                .unwrap_or("Permission Required")
                                .to_string();
                            let detail = serde_json::to_string_pretty(&params).unwrap_or_default();
                            let tool_name = params
                                .get("toolCall")
                                .and_then(|tc| tc.get("kind").or_else(|| tc.get("title")))
                                .and_then(|t| t.as_str())
                                .unwrap_or(&title);
                            let assess =
                                assess_approval(tool_name, &title, &detail, &inner.cwd, false);
                            let raw_options =
                                params.get("options").cloned().unwrap_or_else(|| json!([]));
                            let options = filter_options_for_assessment(raw_options, &assess);

                            let (tx, mut rx) = oneshot::channel::<String>();
                            let snap = inner.emit(json!({
                                "type": "approval_required",
                                "request_id": req_id,
                                "title": title,
                                "detail": detail,
                                "options": options.clone(),
                                "timeout_seconds": approval_timeout_secs,
                                "is_dangerous": assess.is_dangerous,
                                "danger_kinds": assess.kinds,
                                "requires_step_up": assess.requires_step_up,
                                "clamp_to_allow_once": assess.clamp_to_allow_once,
                                "command_prefix": assess.command_prefix,
                                "danger_reason": assess.reason,
                            }));
                            *inner.pending_approval.lock().unwrap() = Some(PendingApproval {
                                request_id: req_id.clone(),
                                event_snapshot: snap,
                                assessment: assess,
                                tx,
                            });

                            let eff_timeout = inner.effective_approval_timeout_secs(approval_timeout_secs);
                            let mut decision = "deny".to_string();
                            if eff_timeout > 0 {
                                let deadline = tokio::time::Instant::now() + Duration::from_secs(eff_timeout);
                                loop {
                                    tokio::select! {
                                        res = &mut rx => {
                                            if let Ok(d) = res {
                                                decision = d;
                                            }
                                            break;
                                        }
                                        _ = tokio::time::sleep_until(deadline) => {
                                            inner.trip_unattended_latch_on_timeout();
                                            decision = "deny".to_string();
                                            break;
                                        }
                                        Some(cmd) = cmd_rx.recv() => {
                                            match cmd {
                                                SessionCommand::Prompt { text, images, client_msg_id } => {
                                                    pending_prompt_queue.push_back(PendingPrompt { text, images, client_msg_id });
                                                }
                                                SessionCommand::SetConfig { reply, .. } => {
                                                    let _ = reply.send(Err("Cannot change config while waiting for approval".to_string()));
                                                }
                                                SessionCommand::Cancel => {
                                                    if let Some(ref sid) = acp_session_id {
                                                        let _ = proc.send_notification("session/cancel", json!({ "sessionId": sid })).await;
                                                    }
                                                    inner.set_status("cancelling");
                                                    decision = "deny".to_string();
                                                    break;
                                                }
                                                SessionCommand::Sleep => {
                                                    decision = "deny".to_string();
                                                    break;
                                                }
                                                SessionCommand::Close => {
                                                    closed_explicitly = true;
                                                    decision = "deny".to_string();
                                                    break;
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            *inner.pending_approval.lock().unwrap() = None;

                            let outcome = map_decision_to_acp_outcome(&decision, &options);
                            let _ = proc.send_permission_response(id, outcome).await;
                            inner.emit(json!({
                                "type": "approval_resolved",
                                "request_id": req_id,
                                "decision": decision,
                            }));
                            if closed_explicitly {
                                proc.terminate().await;
                                break;
                            }
                        }
                    }
                    AcpIncoming::Exited(code) => {
                        // EC-82/EC-84: corpse-adopt re-drive if warm/reused CLI dies before emitting first token
                        if !closed_explicitly
                            && active_prompt_req_id.is_some()
                            && !active_prompt_first_token
                            && !active_prompt_corpse_adopted
                        {
                            if let Some(orig_prompt) = active_prompt_payload.clone() {
                                active_prompt_corpse_adopted = true;
                                proc.terminate().await;
                                if let Ok((new_proc, new_rx)) = AcpProcess::spawn(&agy_exe, &cwd, &extra) {
                                    proc = new_proc;
                                    acp_rx = new_rx;
                                    pending_prompt_queue.push_front(orig_prompt);
                                    active_prompt_req_id = None;
                                    acp_session_id = None;
                                    let _ = proc.send_request(
                                        "initialize",
                                        json!({
                                            "protocolVersion": 1,
                                            "clientCapabilities": { "fs": { "readTextFile": true, "writeTextFile": true } },
                                            "clientInfo": { "name": "gravity-remote-agent", "version": env!("CARGO_PKG_VERSION") }
                                        }),
                                    ).await;
                                    continue;
                                }
                            }
                        }
                        let tail = proc.stderr_tail(12);
                        let msg = if tail.is_empty() {
                            format!("agy acp process exited ({:?})", code)
                        } else {
                            format!("agy acp exited: {}", tail)
                        };
                        inner.emit(json!({ "type": "error", "message": msg }));
                        break;
                    }
                }
            }
        }
    }

    for (_, batch) in pending_config_reqs.drain() {
        if let Ok(mut guard) = batch.lock() {
            if let Some(tx) = guard.reply.take() {
                let _ = tx.send(Err("ACP session ended".to_string()));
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
