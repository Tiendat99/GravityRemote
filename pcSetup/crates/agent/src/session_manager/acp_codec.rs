use std::collections::HashMap;
use std::fs;

use serde_json::{json, Value};

use super::{SessionInner, SlashCommandInfo};

#[derive(Default)]
pub(super) struct HistoryAccumulator {
    pub(super) events: Vec<Value>,
    choice_indices: HashMap<String, usize>,
}

impl HistoryAccumulator {
    pub(super) fn push_text(&mut self, kind: &str, text: &str) {
        if text.is_empty() {
            return;
        }
        if let Some(last) = self.events.last_mut() {
            if last.get("type").and_then(|v| v.as_str()) == Some(kind) {
                if let Some(existing) = last.get("text").and_then(|v| v.as_str()) {
                    let combined = format!("{}{}", existing, text);
                    last.as_object_mut()
                        .unwrap()
                        .insert("text".to_string(), json!(combined));
                    return;
                }
            }
        }
        self.events.push(json!({ "type": kind, "text": text }));
    }

    fn push_event(&mut self, event: Value) {
        self.events.push(event);
    }

    pub(super) fn push_choice_prompt(&mut self, event: Value) {
        let fp = choice_prompt_fingerprint(&event);
        if let Some(&idx) = self.choice_indices.get(&fp) {
            if idx < self.events.len() {
                self.events[idx] = event;
                return;
            }
        }
        let idx = self.events.len();
        self.events.push(event);
        self.choice_indices.insert(fp, idx);
    }

    #[allow(clippy::too_many_arguments)]
    fn push_tool_call_rich(
        &mut self,
        call_id: &str,
        name: &str,
        args: Value,
        status: &str,
        kind: Option<&str>,
        locations: Option<Value>,
        diff: Option<Value>,
        output_preview: Option<String>,
    ) {
        if !call_id.is_empty() {
            if let Some(existing) = self.events.iter_mut().rev().find(|ev| {
                ev.get("type").and_then(|v| v.as_str()) == Some("tool_call")
                    && ev.get("call_id").and_then(|v| v.as_str()) == Some(call_id)
            }) {
                if let Some(obj) = existing.as_object_mut() {
                    if !name.is_empty() && name != "tool" {
                        obj.insert("name".to_string(), json!(name));
                    }
                    if !args.is_null() {
                        obj.insert("args".to_string(), args);
                    }
                    obj.insert("status".to_string(), json!(status));
                    if let Some(k) = kind.filter(|s| !s.is_empty()) {
                        obj.insert("kind".to_string(), json!(k));
                    }
                    if let Some(locs) = locations {
                        obj.insert("locations".to_string(), locs);
                    }
                    if let Some(d) = diff {
                        obj.insert("diff".to_string(), d);
                    }
                    if let Some(out) = output_preview {
                        obj.insert("output_preview".to_string(), json!(out));
                    }
                }
                return;
            }
        }
        let mut ev = json!({
            "type": "tool_call",
            "call_id": call_id,
            "name": name,
            "args": args,
            "status": status,
        });
        if let Some(obj) = ev.as_object_mut() {
            if let Some(k) = kind.filter(|s| !s.is_empty()) {
                obj.insert("kind".to_string(), json!(k));
            }
            if let Some(locs) = locations {
                obj.insert("locations".to_string(), locs);
            }
            if let Some(d) = diff {
                obj.insert("diff".to_string(), d);
            }
            if let Some(out) = output_preview {
                obj.insert("output_preview".to_string(), json!(out));
            }
        }
        self.events.push(ev);
    }

    #[cfg(test)]
    pub(super) fn push_tool_call(&mut self, call_id: &str, name: &str, args: Value, status: &str) {
        self.push_tool_call_rich(call_id, name, args, status, None, None, None, None);
    }
}

pub(super) fn decode_base64_bytes(raw: &str) -> Option<Vec<u8>> {
    let cleaned = raw
        .split_once("base64,")
        .map(|(_, b)| b)
        .unwrap_or(raw);
    let mut out = Vec::with_capacity((cleaned.len() * 3) / 4);
    let mut buf: u32 = 0;
    let mut bits: u8 = 0;
    for b in cleaned.bytes() {
        let val = match b {
            b'A'..=b'Z' => b - b'A',
            b'a'..=b'z' => b - b'a' + 26,
            b'0'..=b'9' => b - b'0' + 52,
            b'+' | b'-' => 62,
            b'/' | b'_' => 63,
            b'=' | b'\r' | b'\n' | b' ' | b'\t' => continue,
            _ => return None,
        };
        buf = (buf << 6) | (val as u32);
        bits += 6;
        if bits >= 8 {
            bits -= 8;
            out.push(((buf >> bits) & 0xFF) as u8);
        }
    }
    Some(out)
}

pub(super) fn extension_for_mime(mime: &str) -> &'static str {
    match mime.to_ascii_lowercase().as_str() {
        "image/png" => "png",
        "image/jpeg" | "image/jpg" => "jpg",
        "image/webp" => "webp",
        "image/gif" => "gif",
        _ => "bin",
    }
}

pub(super) fn save_session_media_base64(
    session_id: &str,
    base64_data: &str,
    mime_type: &str,
) -> Option<(String, String)> {
    let bytes = decode_base64_bytes(base64_data)?;
    if bytes.is_empty() || bytes.len() > 10 * 1024 * 1024 {
        return None;
    }
    let dir = gravity_remote_core::config::attachments_dir(session_id);
    fs::create_dir_all(&dir).ok()?;
    let ext = extension_for_mime(mime_type);
    let media_id = format!(
        "m_{}_{}.{}",
        chrono::Utc::now().timestamp_millis(),
        rand::random::<u32>(),
        ext
    );
    let path = dir.join(&media_id);
    fs::write(&path, &bytes).ok()?;
    let url = format!("/api/sessions/{}/media/{}", session_id, media_id);
    Some((media_id, url))
}

type ToolCallDetailsTuple = (
    String,
    String,
    Value,
    String,
    Option<String>,
    Option<Value>,
    Option<Value>,
    Option<String>,
);

pub(super) fn extract_tool_call_details(update: &Value) -> ToolCallDetailsTuple {
    let call_id = update
        .get("toolCallId")
        .and_then(|v| v.as_str())
        .unwrap_or("")
        .to_string();
    let name = update
        .get("title")
        .or_else(|| update.get("name"))
        .and_then(|v| v.as_str())
        .unwrap_or("tool")
        .to_string();
    let args = update
        .get("rawInput")
        .or_else(|| update.get("args"))
        .cloned()
        .unwrap_or(Value::Null);
    let status = update
        .get("status")
        .and_then(|v| v.as_str())
        .unwrap_or("running")
        .to_string();
    let kind = update
        .get("kind")
        .and_then(|v| v.as_str())
        .map(|s| s.to_string());
    let locations = update
        .get("locations")
        .filter(|v| v.is_array() && !v.as_array().unwrap().is_empty())
        .cloned();

    let mut diff: Option<Value> = None;
    let mut output_preview: Option<String> = None;

    if let Some(content_arr) = update.get("content").and_then(|v| v.as_array()) {
        for item in content_arr {
            let item_type = item.get("type").and_then(|v| v.as_str()).unwrap_or("");
            if item_type == "diff" {
                diff = Some(item.clone());
            } else if output_preview.is_none() {
                if let Some(txt) = item
                    .get("content")
                    .and_then(|c| c.get("text"))
                    .and_then(|t| t.as_str())
                    .or_else(|| item.get("text").and_then(|t| t.as_str()))
                {
                    let trimmed = txt.trim();
                    if !trimmed.is_empty() {
                        let clipped: String = trimmed.chars().take(4000).collect();
                        output_preview = Some(clipped);
                    }
                }
            }
        }
    }
    if output_preview.is_none() {
        if let Some(raw_out) = update.get("rawOutput") {
            let s = match raw_out {
                Value::String(st) => st.clone(),
                Value::Null => String::new(),
                other => serde_json::to_string_pretty(other).unwrap_or_default(),
            };
            let trimmed = s.trim();
            if !trimmed.is_empty() {
                output_preview = Some(trimmed.chars().take(4000).collect());
            }
        }
    }

    (
        call_id,
        name,
        args,
        status,
        kind,
        locations,
        diff,
        output_preview,
    )
}

pub(super) fn choice_prompt_fingerprint(ev: &Value) -> String {
    let call_id = ev
        .get("call_id")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .unwrap_or("");
    if !call_id.is_empty() {
        return format!("id:{}", call_id);
    }
    let mut parts = Vec::new();
    if let Some(qs) = ev.get("questions").and_then(|v| v.as_array()) {
        for q in qs {
            let q_text = q
                .get("question")
                .and_then(|v| v.as_str())
                .map(|s| s.trim().to_ascii_lowercase())
                .unwrap_or_default();
            let opts: Vec<String> = q
                .get("options")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|o| {
                            o.as_str()
                                .map(str::trim)
                                .or_else(|| o.get("label").and_then(|l| l.as_str()).map(str::trim))
                                .filter(|s| !s.is_empty())
                                .map(str::to_ascii_lowercase)
                        })
                        .collect()
                })
                .unwrap_or_default();
            parts.push(format!("{}::{}", q_text, opts.join(",")));
        }
    }
    format!("fp:{}", parts.join("|"))
}

fn sanitize_choice_questions(questions: &[Value]) -> Vec<Value> {
    let mut out = Vec::new();
    for q in questions {
        let Some(obj) = q.as_object() else {
            continue;
        };
        let q_text = obj
            .get("question")
            .and_then(|v| v.as_str())
            .map(str::trim)
            .unwrap_or("");
        if q_text.is_empty() {
            continue;
        }
        let multi = obj
            .get("is_multi_select")
            .or_else(|| obj.get("multiSelect"))
            .and_then(|v| v.as_bool())
            .unwrap_or(false);
        let mut seen_opts = std::collections::HashSet::new();
        let mut clean_opts = Vec::new();
        if let Some(arr) = obj.get("options").and_then(|v| v.as_array()) {
            for opt in arr {
                let formatted = if let Some(s) = opt.as_str() {
                    s.trim().to_string()
                } else if let Some(o) = opt.as_object() {
                    let label = o
                        .get("label")
                        .and_then(|v| v.as_str())
                        .map(str::trim)
                        .unwrap_or("");
                    let desc = o
                        .get("description")
                        .and_then(|v| v.as_str())
                        .map(str::trim)
                        .unwrap_or("");
                    if label.is_empty() {
                        String::new()
                    } else if desc.is_empty() {
                        label.to_string()
                    } else {
                        format!("{} — {}", label, desc)
                    }
                } else {
                    String::new()
                };
                if formatted.is_empty() {
                    continue;
                }
                if seen_opts.insert(formatted.to_ascii_lowercase()) {
                    clean_opts.push(json!(formatted));
                }
            }
        }
        out.push(json!({
            "question": q_text,
            "options": clean_opts,
            "is_multi_select": multi,
        }));
    }
    out
}

pub(super) fn maybe_extract_special_tool_event(
    call_id: &str,
    name: &str,
    args: &Value,
    status: &str,
) -> Option<Value> {
    let lower = name.to_ascii_lowercase();
    if lower.contains("update_steps") || args.get("steps").and_then(|v| v.as_array()).is_some() {
        if let Some(steps) = args.get("steps").and_then(|v| v.as_array()) {
            let mapped: Vec<Value> = steps
                .iter()
                .filter_map(|s| {
                    let title = s.get("title").and_then(|v| v.as_str())?.trim();
                    if title.is_empty() {
                        return None;
                    }
                    let st = s.get("status").and_then(|v| v.as_str()).unwrap_or("pending");
                    Some(json!({ "title": title, "status": st }))
                })
                .collect();
            if !mapped.is_empty() {
                return Some(json!({
                    "type": "plan_updated",
                    "steps": mapped,
                }));
            }
        }
    }
    if (lower.contains("ask_question")
        || lower.contains("askuserquestion")
        || args.get("questions").and_then(|v| v.as_array()).is_some())
        && status != "completed"
        && status != "failed"
    {
        if let Some(questions) = args.get("questions").and_then(|v| v.as_array()) {
            let clean = sanitize_choice_questions(questions);
            if !clean.is_empty() {
                return Some(json!({
                    "type": "choice_prompt",
                    "call_id": call_id,
                    "questions": clean,
                }));
            }
        }
    }
    None
}

pub(super) fn translate_content_value_to_events(
    session_id: &str,
    text_event_type: &str,
    role: &str,
    content: &Value,
) -> Vec<Value> {
    let items: Vec<&Value> = if let Some(arr) = content.as_array() {
        arr.iter().collect()
    } else if content.is_object() {
        vec![content]
    } else {
        Vec::new()
    };

    let mut events = Vec::new();
    for block in items {
        let btype = block.get("type").and_then(|v| v.as_str()).unwrap_or("text");
        match btype {
            "image" => {
                let mime = block
                    .get("mimeType")
                    .or_else(|| block.get("mime_type"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("image/png");
                let alt = block
                    .get("alt")
                    .or_else(|| block.get("name"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Image");
                if let Some(data) = block.get("data").and_then(|v| v.as_str()) {
                    if let Some((media_id, url)) = save_session_media_base64(session_id, data, mime) {
                        events.push(json!({
                            "type": "media_block",
                            "role": role,
                            "media_id": media_id,
                            "url": url,
                            "mime_type": mime,
                            "alt": alt,
                        }));
                    }
                } else if let Some(uri) = block.get("uri").and_then(|v| v.as_str()) {
                    events.push(json!({
                        "type": "media_block",
                        "role": role,
                        "media_id": "",
                        "url": uri,
                        "mime_type": mime,
                        "alt": alt,
                    }));
                }
            }
            "resource_link" | "resource" => {
                let res_obj = block.get("resource").unwrap_or(block);
                let uri = res_obj
                    .get("uri")
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                let name = block
                    .get("name")
                    .or_else(|| res_obj.get("title"))
                    .or_else(|| res_obj.get("uri"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("Resource");
                let mime = res_obj
                    .get("mimeType")
                    .or_else(|| block.get("mimeType"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                let preview = res_obj
                    .get("text")
                    .and_then(|v| v.as_str())
                    .map(|s| s.chars().take(600).collect::<String>())
                    .unwrap_or_default();
                if !uri.is_empty() || !preview.is_empty() {
                    events.push(json!({
                        "type": "resource_card",
                        "role": role,
                        "uri": uri,
                        "name": name,
                        "mime_type": mime,
                        "preview_text": preview,
                    }));
                }
            }
            _ => {
                if let Some(txt) = block.get("text").and_then(|t| t.as_str()) {
                    if !txt.is_empty() {
                        events.push(json!({ "type": text_event_type, "text": txt }));
                    }
                }
            }
        }
    }
    events
}

pub(super) fn collect_history_update(
    acc: &mut HistoryAccumulator,
    inner: &SessionInner,
    params: &Value,
) {
    let update = params.get("update").unwrap_or(params);
    let kind = update
        .get("sessionUpdate")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    match kind {
        "user_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "user_message", "user", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("user_message") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("user_message", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "agent_thought_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "thought_delta", "assistant", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("thought_delta") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("thought_delta", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "agent_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "text_delta", "assistant", content) {
                    if ev.get("type").and_then(|v| v.as_str()) == Some("text_delta") {
                        if let Some(txt) = ev.get("text").and_then(|v| v.as_str()) {
                            acc.push_text("text_delta", txt);
                        }
                    } else {
                        acc.push_event(ev);
                    }
                }
            }
        }
        "tool_call" | "tool_call_update" => {
            let (call_id, name, args, mut status, tool_kind, locations, diff, output_preview) =
                extract_tool_call_details(update);
            if update.get("status").is_none() {
                status = "completed".to_string();
            }
            if let Some(special) = maybe_extract_special_tool_event(&call_id, &name, &args, &status) {
                if special.get("type").and_then(|v| v.as_str()) == Some("choice_prompt") {
                    acc.push_choice_prompt(special);
                } else {
                    acc.push_event(special);
                }
            }
            acc.push_tool_call_rich(
                &call_id,
                &name,
                args,
                &status,
                tool_kind.as_deref(),
                locations,
                diff,
                output_preview,
            );
        }
        _ => translate_meta_only_update(inner, update, kind),
    }
}

pub(super) fn translate_session_update(inner: &SessionInner, params: &Value) {
    let update = params.get("update").unwrap_or(params);
    let kind = update
        .get("sessionUpdate")
        .and_then(|v| v.as_str())
        .unwrap_or("");
    match kind {
        "user_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "user_message", "user", content) {
                    inner.emit(ev);
                }
            }
        }
        "agent_message_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "text_delta", "assistant", content) {
                    inner.emit(ev);
                }
            }
        }
        "agent_thought_chunk" => {
            if let Some(content) = update.get("content") {
                for ev in translate_content_value_to_events(&inner.id, "thought_delta", "assistant", content) {
                    inner.emit(ev);
                }
            }
        }
        "tool_call" | "tool_call_update" => {
            let (call_id, name, args, status, tool_kind, locations, diff, output_preview) =
                extract_tool_call_details(update);
            if let Some(special) = maybe_extract_special_tool_event(&call_id, &name, &args, &status) {
                inner.emit(special);
            }
            let mut ev = json!({
                "type": "tool_call",
                "call_id": call_id,
                "name": name,
                "args": args,
                "status": status,
            });
            if let Some(obj) = ev.as_object_mut() {
                if let Some(k) = tool_kind.filter(|s| !s.is_empty()) {
                    obj.insert("kind".to_string(), json!(k));
                }
                if let Some(locs) = locations {
                    obj.insert("locations".to_string(), locs);
                }
                if let Some(d) = diff {
                    obj.insert("diff".to_string(), d);
                }
                if let Some(out) = output_preview {
                    obj.insert("output_preview".to_string(), json!(out));
                }
            }
            inner.emit(ev);
        }
        _ => translate_meta_only_update(inner, update, kind),
    }
}

pub(super) fn translate_meta_only_update(inner: &SessionInner, update: &Value, kind: &str) {
    match kind {
        "available_commands_update" => {
            if let Some(arr) = update.get("availableCommands").and_then(|v| v.as_array()) {
                let cmds: Vec<SlashCommandInfo> = arr
                    .iter()
                    .filter_map(|c| {
                        let name = c.get("name").and_then(|v| v.as_str())?.trim().to_string();
                        if name.is_empty() {
                            return None;
                        }
                        let desc = c
                            .get("description")
                            .and_then(|v| v.as_str())
                            .unwrap_or("")
                            .trim()
                            .to_string();
                        Some(SlashCommandInfo {
                            name,
                            description: desc,
                        })
                    })
                    .collect();
                *inner.shared_commands.lock().unwrap() = cmds.clone();
                inner.emit_with_options(
                    json!({ "type": "commands_updated", "commands": cmds }),
                    false,
                    false,
                );
            }
        }
        "usage_update" => {
            let used = update.get("used").and_then(|v| v.as_u64());
            let size = update.get("size").and_then(|v| v.as_u64());
            *inner.context_used.lock().unwrap() = used;
            *inner.context_size.lock().unwrap() = size;
            inner.emit_with_options(
                json!({ "type": "context_usage", "used": used, "size": size }),
                false,
                false,
            );
        }
        "current_mode_update" => {
            if let Some(mode_id) = update.get("currentModeId").and_then(|v| v.as_str()) {
                *inner.mode.lock().unwrap() = mode_id.to_string();
                let model = inner.model.lock().unwrap().clone();
                inner.emit_with_options(
                    json!({
                        "type": "session_config_updated",
                        "model": model,
                        "mode": mode_id,
                    }),
                    false,
                    false,
                );
            }
        }
        _ => {}
    }
}

pub(super) fn map_decision_to_acp_outcome(decision: &str, options: &Value) -> Value {
    // 1. Direct optionId match first (supports arbitrary dynamic ACP permission options!)
    if let Some(arr) = options.as_array() {
        for opt in arr {
            if opt.get("optionId").and_then(|v| v.as_str()) == Some(decision) {
                return json!({ "outcome": "selected", "optionId": decision });
            }
        }
    }

    if decision == "deny" || decision == "reject" {
        if let Some(arr) = options.as_array() {
            for opt in arr {
                let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
                if kind.contains("reject") {
                    if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                        return json!({ "outcome": "selected", "optionId": oid });
                    }
                }
            }
        }
        return json!({ "outcome": "cancelled" });
    }

    let wanted_kind = if decision == "allow_always" {
        "allow_always"
    } else {
        "allow_once"
    };
    if let Some(arr) = options.as_array() {
        for opt in arr {
            let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
            if kind == wanted_kind {
                if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                    return json!({ "outcome": "selected", "optionId": oid });
                }
            }
        }
        for opt in arr {
            let kind = opt.get("kind").and_then(|k| k.as_str()).unwrap_or("");
            if kind.starts_with("allow") {
                if let Some(oid) = opt.get("optionId").and_then(|v| v.as_str()) {
                    return json!({ "outcome": "selected", "optionId": oid });
                }
            }
        }
    }
    json!({ "outcome": "selected", "optionId": wanted_kind })
}

pub(super) fn safe_file_stem(id: &str) -> String {
    id.chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_history_accumulator_coalesces_chunks() {
        let mut acc = HistoryAccumulator::default();
        acc.push_text("user_message", "Hello ");
        acc.push_text("user_message", "world");
        acc.push_text("thought_delta", "A");
        acc.push_text("thought_delta", "B");
        acc.push_tool_call("c1", "run_command", json!({"cmd":"ls"}), "running");
        acc.push_tool_call("c1", "", Value::Null, "completed");
        acc.push_text("text_delta", "Done ");
        acc.push_text("text_delta", "now.");

        assert_eq!(acc.events.len(), 4);
        assert_eq!(acc.events[0]["text"], "Hello world");
        assert_eq!(acc.events[1]["text"], "AB");
        assert_eq!(acc.events[2]["status"], "completed");
        assert_eq!(acc.events[3]["text"], "Done now.");
    }

    #[test]
    fn test_map_decision_prefers_exact_option_id() {
        let options = json!([
            { "optionId": "custom_read_only", "name": "Read Only", "kind": "allow_once" },
            { "optionId": "allow_all_ws", "name": "Allow Workspace", "kind": "allow_always" },
            { "optionId": "reject_once", "name": "Reject", "kind": "reject_once" }
        ]);
        let exact = map_decision_to_acp_outcome("custom_read_only", &options);
        assert_eq!(exact["optionId"], "custom_read_only");
        let deny = map_decision_to_acp_outcome("deny", &options);
        assert_eq!(deny["optionId"], "reject_once");
    }

    #[test]
    fn test_rich_content_blocks_and_special_tools() {
        let content = json!([
            { "type": "text", "text": "Look at this:" },
            { "type": "resource_link", "uri": "file:///D:/repo/PLAN.md", "name": "PLAN.md", "mimeType": "text/markdown" }
        ]);
        let evs = translate_content_value_to_events("sess_test", "text_delta", "assistant", &content);
        assert_eq!(evs.len(), 2);
        assert_eq!(evs[0]["type"], "text_delta");
        assert_eq!(evs[1]["type"], "resource_card");
        assert_eq!(evs[1]["name"], "PLAN.md");

        let plan_ev = maybe_extract_special_tool_event(
            "c1",
            "update_steps",
            &json!({"steps": [{"title": "Build", "status": "in_progress"}]}),
            "running",
        )
        .unwrap();
        assert_eq!(plan_ev["type"], "plan_updated");

        let choice_ev = maybe_extract_special_tool_event(
            "c2",
            "ask_question",
            &json!({"questions": [{"question": "Pick one", "options": ["A", "B"]}]}),
            "running",
        )
        .unwrap();
        assert_eq!(choice_ev["type"], "choice_prompt");
    }

    #[test]
    fn test_history_accumulator_dedups_choice_prompt_updates() {
        let mut acc = HistoryAccumulator::default();
        let ev1 = maybe_extract_special_tool_event(
            "call_q1",
            "ask_question",
            &json!({
                "questions": [{
                    "question": "Pick target?",
                    "options": ["Option A", "Option A", {"label": "Option B", "description": "Fast path"}]
                }]
            }),
            "pending",
        )
        .unwrap();
        let ev2 = maybe_extract_special_tool_event(
            "call_q1",
            "ask_question",
            &json!({
                "questions": [{
                    "question": "Pick target?",
                    "options": ["Option A", {"label": "Option B", "description": "Fast path"}]
                }]
            }),
            "in_progress",
        )
        .unwrap();
        acc.push_choice_prompt(ev1);
        acc.push_choice_prompt(ev2);

        assert_eq!(acc.events.len(), 1);
        let opts = acc.events[0]["questions"][0]["options"].as_array().unwrap();
        assert_eq!(opts.len(), 2);
        assert_eq!(opts[0], "Option A");
        assert_eq!(opts[1], "Option B — Fast path");
    }
}
