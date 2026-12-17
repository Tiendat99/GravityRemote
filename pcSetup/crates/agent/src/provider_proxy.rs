use std::fs;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use axum::body::Body;
use axum::extract::State;
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::routing::post;
use axum::{Json, Router};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use subtle::ConstantTimeEq;

use gravity_remote_core::config::app_data_dir;
use gravity_remote_core::dpapi::{
    read_protected_file, write_protected_file, ENTROPY_PROVIDER_PROXY,
};
use gravity_remote_core::win::atomic_write_bytes;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProviderProxyConfig {
    #[serde(default)]
    pub enabled: bool,
    #[serde(default = "default_upstream_url")]
    pub upstream_url: String,
    #[serde(default)]
    pub model_override: Option<String>,
    #[serde(default)]
    pub allow_insecure_http_remote: bool,
}

fn default_upstream_url() -> String {
    "http://127.0.0.1:11434/v1".to_string()
}

impl Default for ProviderProxyConfig {
    fn default() -> Self {
        Self {
            enabled: false,
            upstream_url: default_upstream_url(),
            model_override: None,
            allow_insecure_http_remote: false,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct ProviderProxyPublicStatus {
    pub enabled: bool,
    pub listening_url: Option<String>,
    pub upstream_url: String,
    pub model_override: Option<String>,
    pub allow_insecure_http_remote: bool,
    pub has_api_key: bool,
    pub masked_api_key: Option<String>,
}

/// HTTPS-only security guard for external upstream endpoints (`EC-98`).
/// Loopback (`127.0.0.1`, `localhost`, `[::1]`) may use `http://` for local Ollama / LM Studio.
pub fn validate_upstream_url(url: &str, allow_insecure_http_remote: bool) -> Result<String, String> {
    let trimmed = url.trim().trim_end_matches('/');
    if trimmed.is_empty() {
        return Err("Upstream URL cannot be empty".to_string());
    }
    if let Some(host) = trimmed.strip_prefix("https://") {
        if host.is_empty() || host.starts_with('/') {
            return Err("Invalid HTTPS upstream host".to_string());
        }
        return Ok(trimmed.to_string());
    }
    if let Some(rest) = trimmed.strip_prefix("http://") {
        let authority = rest.split('/').next().unwrap_or("");
        let host = if authority.starts_with('[') {
            authority
                .split(']')
                .next()
                .map(|s| format!("{}]", s))
                .unwrap_or_default()
        } else {
            authority.split(':').next().unwrap_or("").to_string()
        }
        .to_ascii_lowercase();
        let is_loopback = matches!(host.as_str(), "127.0.0.1" | "localhost" | "[::1]");
        if !is_loopback && !allow_insecure_http_remote {
            return Err(format!(
                "Security block: external upstream '{}' must use https:// (insecure http:// blocked by default)",
                trimmed
            ));
        }
        return Ok(trimmed.to_string());
    }
    Err("Upstream URL must start with https:// or loopback http://".to_string())
}

pub fn redact_secrets(text: &str, configured_key: Option<&str>) -> String {
    let mut out = text.to_string();
    if let Some(k) = configured_key.map(str::trim).filter(|s| !s.is_empty()) {
        out = out.replace(k, "[REDACTED_KEY]");
    }
    // Redact common header/token patterns
    for prefix in ["Bearer ", "x-api-key: ", "sk-"] {
        while let Some(idx) = out.find(prefix) {
            let after = idx + prefix.len();
            let end = out[after..]
                .find(|c: char| c.is_whitespace() || matches!(c, '"' | '\'' | ',' | ';'))
                .map(|off| after + off)
                .unwrap_or(out.len());
            if out[after..end].contains("[REDACTED") {
                break;
            }
            out.replace_range(after..end, "[REDACTED]");
        }
    }
    out
}

pub fn mask_api_key(key: &str) -> String {
    let chars: Vec<char> = key.trim().chars().collect();
    if chars.len() <= 6 {
        "***".to_string()
    } else {
        let head: String = chars[..3].iter().collect();
        let tail: String = chars[chars.len() - 4..].iter().collect();
        format!("{}***{}", head, tail)
    }
}

/// Converts an Anthropic `/v1/messages` request payload into an OpenAI `/v1/chat/completions` JSON payload.
pub fn anthropic_request_to_openai(req: &Value, model_override: Option<&str>) -> Value {
    let raw_model = req
        .get("model")
        .and_then(|v| v.as_str())
        .unwrap_or("gpt-4o");
    let chosen_model = model_override
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .unwrap_or(raw_model);

    let mut messages = Vec::new();
    if let Some(sys) = req.get("system") {
        let sys_text = if let Some(s) = sys.as_str() {
            s.to_string()
        } else if let Some(arr) = sys.as_array() {
            arr.iter()
                .filter_map(|b| b.get("text").and_then(|t| t.as_str()))
                .collect::<Vec<_>>()
                .join("\n")
        } else {
            String::new()
        };
        if !sys_text.trim().is_empty() {
            messages.push(json!({ "role": "system", "content": sys_text }));
        }
    }

    if let Some(arr) = req.get("messages").and_then(|v| v.as_array()) {
        for m in arr {
            let role = m.get("role").and_then(|v| v.as_str()).unwrap_or("user");
            match m.get("content") {
                Some(Value::String(s)) => {
                    messages.push(json!({ "role": role, "content": s }));
                }
                Some(Value::Array(blocks)) => {
                    let mut text_parts = Vec::new();
                    let mut tool_calls = Vec::new();
                    for b in blocks {
                        let btype = b.get("type").and_then(|v| v.as_str()).unwrap_or("");
                        match btype {
                            "text" => {
                                if let Some(t) = b.get("text").and_then(|v| v.as_str()) {
                                    text_parts.push(t.to_string());
                                }
                            }
                            "tool_use" => {
                                let id = b.get("id").and_then(|v| v.as_str()).unwrap_or("call_1");
                                let name = b.get("name").and_then(|v| v.as_str()).unwrap_or("tool");
                                let input = b.get("input").cloned().unwrap_or_else(|| json!({}));
                                tool_calls.push(json!({
                                    "id": id,
                                    "type": "function",
                                    "function": {
                                        "name": name,
                                        "arguments": input.to_string(),
                                    }
                                }));
                            }
                            "tool_result" => {
                                let call_id = b
                                    .get("tool_use_id")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("call_1");
                                let content_str = match b.get("content") {
                                    Some(Value::String(s)) => s.clone(),
                                    Some(other) => other.to_string(),
                                    None => String::new(),
                                };
                                messages.push(json!({
                                    "role": "tool",
                                    "tool_call_id": call_id,
                                    "content": content_str,
                                }));
                            }
                            _ => {}
                        }
                    }
                    if !text_parts.is_empty() || !tool_calls.is_empty() {
                        let mut obj = json!({
                            "role": role,
                            "content": if text_parts.is_empty() { Value::Null } else { json!(text_parts.join("\n")) }
                        });
                        if !tool_calls.is_empty() {
                            obj["tool_calls"] = Value::Array(tool_calls);
                        }
                        messages.push(obj);
                    }
                }
                _ => {}
            }
        }
    }

    let mut out = json!({
        "model": chosen_model,
        "messages": messages,
        "stream": req.get("stream").and_then(|v| v.as_bool()).unwrap_or(false),
    });
    if let Some(mt) = req.get("max_tokens").and_then(|v| v.as_u64()) {
        out["max_tokens"] = json!(mt);
    }
    if let Some(tools) = req.get("tools").and_then(|v| v.as_array()) {
        let mapped: Vec<Value> = tools
            .iter()
            .filter_map(|t| {
                let name = t.get("name").and_then(|v| v.as_str())?;
                Some(json!({
                    "type": "function",
                    "function": {
                        "name": name,
                        "description": t.get("description").and_then(|v| v.as_str()).unwrap_or(""),
                        "parameters": t.get("input_schema").cloned().unwrap_or_else(|| json!({"type": "object"})),
                    }
                }))
            })
            .collect();
        if !mapped.is_empty() {
            out["tools"] = Value::Array(mapped);
        }
    }
    out
}

pub fn openai_response_to_anthropic(resp: &Value, model: &str) -> Value {
    let choice = resp.get("choices").and_then(|c| c.as_array()).and_then(|a| a.first());
    let msg = choice.and_then(|c| c.get("message"));
    let mut blocks = Vec::new();
    if let Some(txt) = msg.and_then(|m| m.get("content")).and_then(|v| v.as_str()) {
        if !txt.is_empty() {
            blocks.push(json!({ "type": "text", "text": txt }));
        }
    }
    let mut has_tools = false;
    if let Some(tcs) = msg.and_then(|m| m.get("tool_calls")).and_then(|v| v.as_array()) {
        for tc in tcs {
            has_tools = true;
            let id = tc.get("id").and_then(|v| v.as_str()).unwrap_or("toolu_1");
            let fn_obj = tc.get("function");
            let name = fn_obj.and_then(|f| f.get("name")).and_then(|v| v.as_str()).unwrap_or("tool");
            let args_raw = fn_obj.and_then(|f| f.get("arguments")).and_then(|v| v.as_str()).unwrap_or("{}");
            let input: Value = serde_json::from_str(args_raw).unwrap_or_else(|_| json!({}));
            blocks.push(json!({ "type": "tool_use", "id": id, "name": name, "input": input }));
        }
    }
    let stop_reason = if has_tools { "tool_use" } else { "end_turn" };
    json!({
        "id": resp.get("id").and_then(|v| v.as_str()).unwrap_or("msg_proxy"),
        "type": "message",
        "role": "assistant",
        "model": model,
        "content": blocks,
        "stop_reason": stop_reason,
        "usage": {
            "input_tokens": resp.get("usage").and_then(|u| u.get("prompt_tokens")).and_then(|v| v.as_u64()).unwrap_or(0),
            "output_tokens": resp.get("usage").and_then(|u| u.get("completion_tokens")).and_then(|v| v.as_u64()).unwrap_or(0),
        }
    })
}

/// Stateful SSE translator converting OpenAI ChatCompletion stream events into Anthropic Messages SSE events.
#[derive(Debug, Default)]
pub struct OpenAiToAnthropicSseTranslator {
    started: bool,
    model: String,
    active_block_idx: Option<usize>,
    next_block_idx: usize,
    active_kind: String, // "text" | "tool_use"
    saw_tool_calls: bool,
    finished: bool,
}

impl OpenAiToAnthropicSseTranslator {
    pub fn new(model: &str) -> Self {
        Self {
            model: model.to_string(),
            ..Default::default()
        }
    }

    fn format_sse(event: &str, payload: &Value) -> String {
        format!("event: {}\ndata: {}\n\n", event, payload)
    }

    fn ensure_started(&mut self, out: &mut Vec<String>) {
        if !self.started {
            self.started = true;
            out.push(Self::format_sse(
                "message_start",
                &json!({
                    "type": "message_start",
                    "message": {
                        "id": "msg_gravity_proxy",
                        "type": "message",
                        "role": "assistant",
                        "model": self.model,
                        "content": [],
                        "usage": { "input_tokens": 0, "output_tokens": 0 }
                    }
                }),
            ));
        }
    }

    fn close_active_block(&mut self, out: &mut Vec<String>) {
        if let Some(idx) = self.active_block_idx.take() {
            out.push(Self::format_sse(
                "content_block_stop",
                &json!({ "type": "content_block_stop", "index": idx }),
            ));
        }
    }

    pub fn push_openai_sse_line(&mut self, line: &str) -> Vec<String> {
        let mut out = Vec::new();
        let trimmed = line.trim();
        let Some(data_str) = trimmed.strip_prefix("data:").map(str::trim) else {
            return out;
        };
        if data_str == "[DONE]" {
            return self.finish();
        }
        let Ok(chunk) = serde_json::from_str::<Value>(data_str) else {
            return out;
        };
        self.ensure_started(&mut out);

        let Some(choice) = chunk.get("choices").and_then(|c| c.as_array()).and_then(|a| a.first()) else {
            return out;
        };
        let delta = choice.get("delta").unwrap_or(&Value::Null);

        if let Some(txt) = delta.get("content").and_then(|v| v.as_str()) {
            if !txt.is_empty() {
                if self.active_kind != "text" || self.active_block_idx.is_none() {
                    self.close_active_block(&mut out);
                    let idx = self.next_block_idx;
                    self.next_block_idx += 1;
                    self.active_block_idx = Some(idx);
                    self.active_kind = "text".to_string();
                    out.push(Self::format_sse(
                        "content_block_start",
                        &json!({ "type": "content_block_start", "index": idx, "content_block": { "type": "text", "text": "" } }),
                    ));
                }
                let idx = self.active_block_idx.unwrap();
                out.push(Self::format_sse(
                    "content_block_delta",
                    &json!({ "type": "content_block_delta", "index": idx, "delta": { "type": "text_delta", "text": txt } }),
                ));
            }
        }

        if let Some(tcs) = delta.get("tool_calls").and_then(|v| v.as_array()) {
            for tc in tcs {
                self.saw_tool_calls = true;
                let has_new_id = tc.get("id").and_then(|v| v.as_str()).is_some();
                let fn_obj = tc.get("function");
                let name = fn_obj.and_then(|f| f.get("name")).and_then(|v| v.as_str());
                if has_new_id || name.is_some() && self.active_kind != "tool_use" {
                    self.close_active_block(&mut out);
                    let idx = self.next_block_idx;
                    self.next_block_idx += 1;
                    self.active_block_idx = Some(idx);
                    self.active_kind = "tool_use".to_string();
                    out.push(Self::format_sse(
                        "content_block_start",
                        &json!({
                            "type": "content_block_start",
                            "index": idx,
                            "content_block": {
                                "type": "tool_use",
                                "id": tc.get("id").and_then(|v| v.as_str()).unwrap_or("toolu_1"),
                                "name": name.unwrap_or("tool"),
                                "input": {}
                            }
                        }),
                    ));
                }
                if let Some(arg_frag) = fn_obj.and_then(|f| f.get("arguments")).and_then(|v| v.as_str()) {
                    if !arg_frag.is_empty() {
                        if let Some(idx) = self.active_block_idx {
                            out.push(Self::format_sse(
                                "content_block_delta",
                                &json!({
                                    "type": "content_block_delta",
                                    "index": idx,
                                    "delta": { "type": "input_json_delta", "partial_json": arg_frag }
                                }),
                            ));
                        }
                    }
                }
            }
        }

        if let Some(reason) = choice.get("finish_reason").and_then(|v| v.as_str()) {
            if !reason.is_empty() {
                out.extend(self.finish());
            }
        }
        out
    }

    pub fn finish(&mut self) -> Vec<String> {
        let mut out = Vec::new();
        if self.finished {
            return out;
        }
        self.finished = true;
        self.ensure_started(&mut out);
        self.close_active_block(&mut out);
        let stop_reason = if self.saw_tool_calls { "tool_use" } else { "end_turn" };
        out.push(Self::format_sse(
            "message_delta",
            &json!({ "type": "message_delta", "delta": { "stop_reason": stop_reason, "stop_sequence": null }, "usage": { "output_tokens": 0 } }),
        ));
        out.push(Self::format_sse("message_stop", &json!({ "type": "message_stop" })));
        out
    }
}

#[derive(Clone)]
struct ProxyServerState {
    session_token: String,
    inner: Arc<Mutex<ProxyInner>>,
    http: reqwest::Client,
}

struct ProxyInner {
    cfg: ProviderProxyConfig,
    api_key: Option<String>,
    listening_url: Option<String>,
}

pub struct ProviderProxyService {
    persist: bool,
    cfg_path: PathBuf,
    dpapi_path: PathBuf,
    state: Arc<ProxyServerState>,
    task: Mutex<Option<tokio::task::JoinHandle<()>>>,
}

impl ProviderProxyService {
    pub fn new(persist: bool) -> Self {
        let dir = app_data_dir();
        Self::new_in_dir(persist, &dir)
    }

    pub fn new_in_dir(persist: bool, dir: &Path) -> Self {
        let cfg_path = dir.join("provider_proxy.json");
        let dpapi_path = dir.join("provider_proxy.dpapi");
        let mut cfg = ProviderProxyConfig::default();
        let mut api_key = None;
        if persist {
            if let Ok(raw) = fs::read_to_string(&cfg_path) {
                if let Ok(c) = serde_json::from_str::<ProviderProxyConfig>(&raw) {
                    cfg = c;
                }
            }
            if dpapi_path.is_file() {
                if let Ok(plain) = read_protected_file(&dpapi_path, Some(ENTROPY_PROVIDER_PROXY)) {
                    if let Ok(v) = serde_json::from_slice::<Value>(&plain) {
                        api_key = v
                            .get("api_key")
                            .and_then(|s| s.as_str())
                            .map(str::to_string);
                    }
                }
            }
        }
        let mut raw = [0u8; 32];
        rand::RngCore::fill_bytes(&mut rand::rngs::OsRng, &mut raw);
        let session_token = hex::encode(raw);
        #[allow(deprecated)]
        let _ = rustls::crypto::ring::default_provider().install_default();
        let http = reqwest::Client::builder()
            .timeout(std::time::Duration::from_secs(90))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());

        Self {
            persist,
            cfg_path,
            dpapi_path,
            state: Arc::new(ProxyServerState {
                session_token,
                inner: Arc::new(Mutex::new(ProxyInner {
                    cfg,
                    api_key,
                    listening_url: None,
                })),
                http,
            }),
            task: Mutex::new(None),
        }
    }

    pub fn session_token(&self) -> &str {
        &self.state.session_token
    }

    pub fn status(&self) -> ProviderProxyPublicStatus {
        let g = self.state.inner.lock().unwrap();
        ProviderProxyPublicStatus {
            enabled: g.cfg.enabled,
            listening_url: g.listening_url.clone(),
            upstream_url: g.cfg.upstream_url.clone(),
            model_override: g.cfg.model_override.clone(),
            allow_insecure_http_remote: g.cfg.allow_insecure_http_remote,
            has_api_key: g.api_key.as_ref().is_some_and(|k| !k.is_empty()),
            masked_api_key: g.api_key.as_deref().map(mask_api_key),
        }
    }

    pub async fn configure(
        &self,
        enabled: bool,
        upstream_url: &str,
        model_override: Option<String>,
        api_key: Option<String>,
        allow_insecure_http_remote: bool,
    ) -> Result<ProviderProxyPublicStatus, String> {
        let clean_url = validate_upstream_url(upstream_url, allow_insecure_http_remote)?;
        let new_cfg = ProviderProxyConfig {
            enabled,
            upstream_url: clean_url,
            model_override: model_override.map(|s| s.trim().to_string()).filter(|s| !s.is_empty()),
            allow_insecure_http_remote,
        };

        let key_to_persist = {
            let mut g = self.state.inner.lock().unwrap();
            g.cfg = new_cfg.clone();
            if let Some(k) = api_key {
                let kt = k.trim().to_string();
                g.api_key = if kt.is_empty() { None } else { Some(kt) };
            }
            g.api_key.clone()
        };

        if self.persist {
            if let Ok(bytes) = serde_json::to_vec_pretty(&new_cfg) {
                let _ = atomic_write_bytes(&self.cfg_path, &bytes);
            }
            if let Some(ref k) = key_to_persist {
                let payload = json!({ "api_key": k }).to_string();
                let _ = write_protected_file(
                    &self.dpapi_path,
                    payload.as_bytes(),
                    Some(ENTROPY_PROVIDER_PROXY),
                );
            }
        }

        if enabled {
            self.ensure_started().await?;
        } else {
            self.stop();
        }
        Ok(self.status())
    }

    pub async fn ensure_started(&self) -> Result<String, String> {
        if let Some(url) = self.state.inner.lock().unwrap().listening_url.clone() {
            return Ok(url);
        }
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0")
            .await
            .map_err(|e| format!("Failed binding provider proxy: {}", e))?;
        let addr: SocketAddr = listener.local_addr().map_err(|e| e.to_string())?;
        let url = format!("http://127.0.0.1:{}", addr.port());
        self.state.inner.lock().unwrap().listening_url = Some(url.clone());

        let router = Router::new()
            .route("/v1/messages", post(handle_anthropic_messages))
            .with_state(Arc::clone(&self.state));
        let handle = tokio::spawn(async move {
            let _ = axum::serve(listener, router).await;
        });
        *self.task.lock().unwrap() = Some(handle);
        Ok(url)
    }

    pub fn stop(&self) {
        if let Some(h) = self.task.lock().unwrap().take() {
            h.abort();
        }
        self.state.inner.lock().unwrap().listening_url = None;
    }

    pub fn claude_env_overrides(&self) -> Vec<(String, String)> {
        let g = self.state.inner.lock().unwrap();
        if !g.cfg.enabled {
            return Vec::new();
        }
        if let Some(ref url) = g.listening_url {
            vec![
                ("ANTHROPIC_BASE_URL".to_string(), url.clone()),
                ("ANTHROPIC_API_KEY".to_string(), self.state.session_token.clone()),
            ]
        } else {
            Vec::new()
        }
    }
}

impl Drop for ProviderProxyService {
    fn drop(&mut self) {
        self.stop();
    }
}

fn verify_proxy_auth(headers: &HeaderMap, expected: &str) -> bool {
    let candidate = headers
        .get("x-api-key")
        .and_then(|v| v.to_str().ok())
        .or_else(|| {
            headers
                .get(header::AUTHORIZATION)
                .and_then(|v| v.to_str().ok())
                .and_then(|s| s.strip_prefix("Bearer ").or_else(|| s.strip_prefix("bearer ")))
        })
        .unwrap_or("")
        .trim();
    candidate.len() == expected.len()
        && candidate.as_bytes().ct_eq(expected.as_bytes()).into()
}

async fn handle_anthropic_messages(
    State(state): State<Arc<ProxyServerState>>,
    headers: HeaderMap,
    Json(req): Json<Value>,
) -> Result<Response, (StatusCode, Json<Value>)> {
    if !verify_proxy_auth(&headers, &state.session_token) {
        return Err((
            StatusCode::UNAUTHORIZED,
            Json(json!({ "error": "Invalid loopback proxy token" })),
        ));
    }

    let (upstream_url, model_override, api_key) = {
        let g = state.inner.lock().unwrap();
        (
            g.cfg.upstream_url.clone(),
            g.cfg.model_override.clone(),
            g.api_key.clone(),
        )
    };
    let is_stream = req.get("stream").and_then(|v| v.as_bool()).unwrap_or(false);
    let openai_req = anthropic_request_to_openai(&req, model_override.as_deref());
    let chosen_model = openai_req
        .get("model")
        .and_then(|v| v.as_str())
        .unwrap_or("proxy-model")
        .to_string();

    let endpoint = format!("{}/chat/completions", upstream_url.trim_end_matches('/'));
    let mut builder = state
        .http
        .post(&endpoint)
        .header("Content-Type", "application/json")
        .body(openai_req.to_string());
    if let Some(ref k) = api_key {
        builder = builder.header("Authorization", format!("Bearer {}", k));
    }

    let mut resp = builder.send().await.map_err(|e| {
        let clean_err = redact_secrets(&e.to_string(), api_key.as_deref());
        (
            StatusCode::BAD_GATEWAY,
            Json(json!({ "error": format!("Upstream error: {}", clean_err) })),
        )
    })?;

    if !resp.status().is_success() {
        let st = resp.status();
        let body = resp.text().await.unwrap_or_default();
        let clean = redact_secrets(&body, api_key.as_deref());
        return Err((
            StatusCode::BAD_GATEWAY,
            Json(json!({ "error": format!("Upstream HTTP {}: {}", st.as_u16(), clean) })),
        ));
    }

    if !is_stream {
        let raw_txt = resp.text().await.unwrap_or_default();
        let parsed: Value = serde_json::from_str(&raw_txt).unwrap_or_else(|_| json!({}));
        return Ok(Json(openai_response_to_anthropic(&parsed, &chosen_model)).into_response());
    }

    // Stream SSE chunks incrementally via reqwest resp.chunk().await
    let (tx, rx) = tokio::sync::mpsc::channel::<Result<String, std::io::Error>>(32);
    tokio::spawn(async move {
        let mut translator = OpenAiToAnthropicSseTranslator::new(&chosen_model);
        let mut line_buf = String::new();
        while let Ok(Some(chunk)) = resp.chunk().await {
            line_buf.push_str(&String::from_utf8_lossy(&chunk));
            while let Some(pos) = line_buf.find('\n') {
                let line = line_buf[..pos].to_string();
                line_buf.drain(..=pos);
                for ev in translator.push_openai_sse_line(&line) {
                    if tx.send(Ok(ev)).await.is_err() {
                        return;
                    }
                }
            }
        }
        for ev in translator.finish() {
            let _ = tx.send(Ok(ev)).await;
        }
    });

    let body_stream = futures_util::stream::unfold(rx, |mut r| async move {
        r.recv().await.map(|item| (item, r))
    });
    let mut res = Response::new(Body::from_stream(body_stream));
    res.headers_mut().insert(
        header::CONTENT_TYPE,
        "text/event-stream; charset=utf-8".parse().unwrap(),
    );
    Ok(res)
}

#[cfg(test)]
mod tests {
    use super::*;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};

    #[tokio::test]
    async fn test_ec98_local_provider_proxy_https_guard_dpapi_redaction_and_sse_tool_translation() {
        // 1. HTTPS-only upstream validation
        assert!(validate_upstream_url("http://remote-llm.example.com/v1", false).is_err());
        assert!(validate_upstream_url("https://api.openai.com/v1", false).is_ok());
        assert!(validate_upstream_url("http://127.0.0.1:11434/v1", false).is_ok());

        // 2. 100% secret redaction
        let redacted = redact_secrets(
            "Failed connecting Authorization: Bearer sk-secret999 with x-api-key: abc123xyz",
            Some("secret_pw"),
        );
        assert!(!redacted.contains("sk-secret999"));
        assert!(!redacted.contains("abc123xyz"));
        assert!(redacted.contains("[REDACTED]"));

        // 3. Spin up mock OpenAI SSE server emitting both text delta & tool_use chunks
        let mock_router = Router::new().route(
            "/v1/chat/completions",
            post(|| async move {
                let sse = concat!(
                    "data: {\"choices\":[{\"delta\":{\"content\":\"Checking file \"}}]}\n\n",
                    "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"id\":\"call_42\",\"type\":\"function\",\"function\":{\"name\":\"read_file\",\"arguments\":\"{\\\"path\\\":\\\"a.rs\\\"}\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\n",
                    "data: [DONE]\n\n"
                );
                ([(header::CONTENT_TYPE, "text/event-stream")], sse).into_response()
            }),
        );
        let mock_listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let mock_port = mock_listener.local_addr().unwrap().port();
        tokio::spawn(async move {
            let _ = axum::serve(mock_listener, mock_router).await;
        });

        let tmp = std::env::temp_dir().join(format!("gr_ec98_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();

        let svc = ProviderProxyService::new_in_dir(true, &tmp);
        let st = svc
            .configure(
                true,
                &format!("http://127.0.0.1:{}/v1", mock_port),
                Some("qwen2.5-coder".to_string()),
                Some("sk-test-local-secret-value".to_string()),
                false,
            )
            .await
            .unwrap();
        assert!(st.enabled);
        assert!(st.has_api_key);
        assert_ne!(st.masked_api_key.as_deref(), Some("sk-test-local-secret-value"));
        if cfg!(windows) {
            assert!(tmp.join("provider_proxy.dpapi").is_file());
        }

        let listen_url = st.listening_url.unwrap();
        let port: u16 = listen_url.rsplit(':').next().unwrap().parse().unwrap();

        // Hit /v1/messages with streaming=true and valid Bearer lease -> verify Anthropic SSE
        let body = json!({
            "model": "claude-sonnet-4-5",
            "stream": true,
            "messages": [{ "role": "user", "content": "Read a.rs" }],
            "tools": [{ "name": "read_file", "input_schema": { "type": "object" } }]
        })
        .to_string();

        let mut stream = tokio::net::TcpStream::connect(format!("127.0.0.1:{}", port))
            .await
            .unwrap();
        let http_req = format!(
            "POST /v1/messages HTTP/1.1\r\nHost: 127.0.0.1:{}\r\nConnection: close\r\nAuthorization: Bearer {}\r\nContent-Type: application/json\r\nContent-Length: {}\r\n\r\n{}",
            port, svc.session_token(), body.len(), body
        );
        stream.write_all(http_req.as_bytes()).await.unwrap();
        let mut resp_bytes = Vec::new();
        stream.read_to_end(&mut resp_bytes).await.unwrap();
        let resp_str = String::from_utf8_lossy(&resp_bytes);

        assert!(resp_str.contains("event: message_start"));
        assert!(resp_str.contains("\"type\":\"text_delta\""));
        assert!(resp_str.contains("Checking file "));
        assert!(resp_str.contains("\"type\":\"tool_use\""));
        assert!(resp_str.contains("\"name\":\"read_file\""));
        assert!(resp_str.contains("\"type\":\"input_json_delta\""));
        assert!(resp_str.contains("event: message_stop"));

        svc.stop();
        let _ = fs::remove_dir_all(&tmp);
    }
}
