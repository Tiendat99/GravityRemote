use std::fs;
use std::net::SocketAddr;
use std::path::Path;

use axum::extract::{ConnectInfo, Path as AxumPath, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use super::{extract_bearer_token, AppState};

#[derive(Deserialize, Default)]
pub(super) struct MediaQuery {
    path: Option<String>,
    token: Option<String>,
}

fn verify_header_or_query_token(
    headers: &HeaderMap,
    query_token: Option<&str>,
    ip: &str,
    state: &AppState,
) -> Result<(), (StatusCode, Json<Value>)> {
    let bearer = extract_bearer_token(headers);
    if !bearer.is_empty() && state.auth.verify_token_with_ip(bearer, Some(ip)) {
        return Ok(());
    }
    if let Some(tok) = query_token.map(str::trim).filter(|s| !s.is_empty()) {
        if state.auth.verify_token_with_ip(tok, Some(ip)) {
            return Ok(());
        }
    }
    Err((
        StatusCode::UNAUTHORIZED,
        Json(json!({ "error": "Unauthorized token" })),
    ))
}

fn image_mime_for_path(path: &Path) -> Option<&'static str> {
    let ext = path.extension()?.to_str()?.to_ascii_lowercase();
    match ext.as_str() {
        "png" => Some("image/png"),
        "jpg" | "jpeg" => Some("image/jpeg"),
        "webp" => Some("image/webp"),
        "gif" => Some("image/gif"),
        _ => None,
    }
}

fn build_image_file_response(path: &Path) -> Response {
    let Some(mime) = image_mime_for_path(path) else {
        return (
            StatusCode::UNSUPPORTED_MEDIA_TYPE,
            Json(json!({ "error": "Unsupported media type" })),
        )
            .into_response();
    };
    let Ok(meta) = fs::metadata(path) else {
        return (StatusCode::NOT_FOUND, Json(json!({ "error": "Media not found" }))).into_response();
    };
    if !meta.is_file() || meta.len() > 10 * 1024 * 1024 {
        return (
            StatusCode::PAYLOAD_TOO_LARGE,
            Json(json!({ "error": "Media exceeds 10MB limit" })),
        )
            .into_response();
    }
    match fs::read(path) {
        Ok(bytes) => (
            [(header::CONTENT_TYPE, mime), (header::CACHE_CONTROL, "private, max-age=3600")],
            bytes,
        )
            .into_response(),
        Err(_) => (StatusCode::NOT_FOUND, Json(json!({ "error": "Failed reading media" })))
            .into_response(),
    }
}

pub(super) async fn api_serve_session_media(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    AxumPath((session_id, media_id)): AxumPath<(String, String)>,
    Query(q): Query<MediaQuery>,
) -> Response {
    let ip = addr.ip().to_string();
    if let Err(err) = verify_header_or_query_token(&headers, q.token.as_deref(), &ip, &state) {
        return err.into_response();
    }
    if media_id.contains("..")
        || media_id.contains('/')
        || media_id.contains('\\')
        || media_id.contains('\0')
    {
        return (StatusCode::FORBIDDEN, Json(json!({ "error": "Invalid media_id" }))).into_response();
    }
    let dir = gravity_remote_core::config::attachments_dir(&session_id);
    let target = dir.join(&media_id);
    build_image_file_response(&target)
}

pub(super) async fn api_serve_local_media(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<MediaQuery>,
) -> Response {
    let ip = addr.ip().to_string();
    if let Err(err) = verify_header_or_query_token(&headers, q.token.as_deref(), &ip, &state) {
        return err.into_response();
    }
    let raw = q.path.unwrap_or_default();
    let norm = gravity_remote_core::acp::normalize_acp_cwd(&raw);
    if norm.is_empty() || norm.contains("..") || norm.contains('\0') {
        return (StatusCode::FORBIDDEN, Json(json!({ "error": "Invalid media path" }))).into_response();
    }
    let candidate = Path::new(&norm);
    let Ok(canon) = fs::canonicalize(candidate).map(|p| gravity_remote_core::win::clean_windows_path(&p)) else {
        return (StatusCode::NOT_FOUND, Json(json!({ "error": "Media file not found" }))).into_response();
    };

    let cfg = state.config_snapshot();
    let mut allowed_bases: Vec<std::path::PathBuf> = cfg
        .allowed_roots
        .iter()
        .map(std::path::PathBuf::from)
        .collect();
    for mp in &cfg.managed_projects {
        allowed_bases.push(std::path::PathBuf::from(&mp.path));
    }
    allowed_bases.push(gravity_remote_core::config::app_data_dir().join("attachments"));
    if let Some(home) = std::env::var_os("USERPROFILE").or_else(|| std::env::var_os("HOME")) {
        let gemini = std::path::PathBuf::from(home).join(".gemini");
        allowed_bases.push(gemini.join("antigravity").join("brain"));
        allowed_bases.push(gemini.join("antigravity-cli").join("brain"));
    }

    let is_allowed = allowed_bases.iter().any(|base| {
        fs::canonicalize(base)
            .map(|b| gravity_remote_core::win::clean_windows_path(&b))
            .map(|b| canon.starts_with(&b))
            .unwrap_or(false)
    });
    if !is_allowed {
        return (
            StatusCode::FORBIDDEN,
            Json(json!({ "error": "Media path is outside allowed roots" })),
        )
            .into_response();
    }
    build_image_file_response(&canon)
}
