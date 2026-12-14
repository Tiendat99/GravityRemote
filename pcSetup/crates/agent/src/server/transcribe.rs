use std::env;
use std::fs;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::time::Duration;

use axum::body::Bytes;
use axum::extract::{ConnectInfo, Query, State};
use axum::http::{header, HeaderMap, StatusCode};
use axum::Json;
use base64::Engine as _;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::config::app_data_dir;
use gravity_remote_core::win::run_hidden_cmd;

use super::{verify_bearer_header, AppState};

pub const MAX_TRANSCRIBE_BYTES: usize = 5 * 1024 * 1024;

#[derive(Debug, Clone)]
pub struct LocalWhisperBin {
    pub executable: String,
    pub engine: String,
    pub model_path: Option<PathBuf>,
}

#[derive(Deserialize, Default)]
pub(super) struct TranscribeQuery {
    lang: Option<String>,
    format: Option<String>,
}

#[derive(Deserialize, Default)]
struct JsonTranscribePayload {
    audio_base64: String,
    #[serde(default)]
    mime_type: Option<String>,
    #[serde(default)]
    language: Option<String>,
}

fn find_in_path(candidates: &[&str]) -> Option<String> {
    let path_var = env::var_os("PATH")?;
    for dir in env::split_paths(&path_var) {
        for name in candidates {
            let p = dir.join(name);
            if p.is_file() {
                return Some(p.to_string_lossy().to_string());
            }
        }
    }
    None
}

fn find_whisper_model(bin_dir: Option<&Path>) -> Option<PathBuf> {
    if let Ok(raw) = env::var("GRAVITY_WHISPER_MODEL") {
        let p = PathBuf::from(raw.trim());
        if p.is_file() {
            return Some(p);
        }
    }
    let mut dirs = vec![app_data_dir().join("whisper")];
    if let Some(b) = bin_dir {
        dirs.push(b.to_path_buf());
    }
    for dir in dirs {
        let Ok(entries) = fs::read_dir(&dir) else {
            continue;
        };
        for entry in entries.flatten() {
            let p = entry.path();
            if p.is_file()
                && p.extension()
                    .and_then(|e| e.to_str())
                    .map(|e| e.eq_ignore_ascii_case("bin") || e.eq_ignore_ascii_case("gguf"))
                    .unwrap_or(false)
            {
                return Some(p);
            }
        }
    }
    None
}

pub fn find_local_whisper() -> Option<LocalWhisperBin> {
    if let Ok(custom) = env::var("GRAVITY_WHISPER_BIN") {
        let p = PathBuf::from(custom.trim());
        if p.is_file() {
            let engine = if custom.to_ascii_lowercase().contains("faster-whisper") {
                "faster-whisper"
            } else {
                "whisper.cpp"
            };
            return Some(LocalWhisperBin {
                model_path: find_whisper_model(p.parent()),
                executable: p.to_string_lossy().to_string(),
                engine: engine.to_string(),
            });
        }
    }

    let local_dir = app_data_dir().join("whisper");
    for name in ["whisper-cli.exe", "whisper.exe", "faster-whisper.exe"] {
        let p = local_dir.join(name);
        if p.is_file() {
            let engine = if name.contains("faster") {
                "faster-whisper"
            } else {
                "whisper.cpp"
            };
            return Some(LocalWhisperBin {
                model_path: find_whisper_model(Some(&local_dir)),
                executable: p.to_string_lossy().to_string(),
                engine: engine.to_string(),
            });
        }
    }

    if let Some(found) = find_in_path(&[
        "whisper-cli.exe",
        "whisper.exe",
        "whisper-cli",
        "faster-whisper.exe",
        "faster-whisper",
    ]) {
        let engine = if found.to_ascii_lowercase().contains("faster-whisper") {
            "faster-whisper"
        } else {
            "whisper.cpp"
        };
        return Some(LocalWhisperBin {
            model_path: find_whisper_model(Path::new(&found).parent()),
            executable: found,
            engine: engine.to_string(),
        });
    }

    None
}

fn extension_for_mime_or_format(mime: Option<&str>, fmt: Option<&str>) -> &'static str {
    let hint = fmt
        .or(mime)
        .unwrap_or("wav")
        .to_ascii_lowercase();
    if hint.contains("webm") {
        "webm"
    } else if hint.contains("ogg") || hint.contains("opus") {
        "ogg"
    } else if hint.contains("mp4") || hint.contains("m4a") {
        "m4a"
    } else if hint.contains("mp3") || hint.contains("mpeg") {
        "mp3"
    } else {
        "wav"
    }
}

pub(super) async fn api_transcribe(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<TranscribeQuery>,
    body: Bytes,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    if body.is_empty() {
        return Err((
            StatusCode::BAD_REQUEST,
            Json(json!({ "error": "Audio payload is empty" })),
        ));
    }

    let content_type = headers
        .get(header::CONTENT_TYPE)
        .and_then(|v| v.to_str().ok())
        .unwrap_or("")
        .to_ascii_lowercase();

    let (audio_bytes, language, ext) = if content_type.contains("application/json")
        || body.first().copied() == Some(b'{')
    {
        let parsed: JsonTranscribePayload = serde_json::from_slice(&body).map_err(|e| {
            (
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": format!("Invalid JSON transcribe payload: {}", e) })),
            )
        })?;
        let raw_b64 = parsed.audio_base64.trim();
        let decoded = base64::engine::general_purpose::STANDARD
            .decode(raw_b64)
            .or_else(|_| base64::engine::general_purpose::URL_SAFE_NO_PAD.decode(raw_b64))
            .map_err(|e| {
                (
                    StatusCode::BAD_REQUEST,
                    Json(json!({ "error": format!("Invalid base64 audio: {}", e) })),
                )
            })?;
        if decoded.is_empty() {
            return Err((
                StatusCode::BAD_REQUEST,
                Json(json!({ "error": "Decoded audio payload is empty" })),
            ));
        }
        if decoded.len() > MAX_TRANSCRIBE_BYTES {
            return Err((
                StatusCode::PAYLOAD_TOO_LARGE,
                Json(json!({
                    "error": "Audio payload exceeds 5 MB limit",
                    "max_bytes": MAX_TRANSCRIBE_BYTES,
                })),
            ));
        }
        let lang = parsed
            .language
            .or_else(|| q.lang.clone())
            .unwrap_or_else(|| "auto".to_string());
        let ext = extension_for_mime_or_format(parsed.mime_type.as_deref(), q.format.as_deref());
        (decoded, lang, ext)
    } else {
        if body.len() > MAX_TRANSCRIBE_BYTES {
            return Err((
                StatusCode::PAYLOAD_TOO_LARGE,
                Json(json!({
                    "error": "Audio payload exceeds 5 MB limit",
                    "max_bytes": MAX_TRANSCRIBE_BYTES,
                })),
            ));
        }
        let lang = q.lang.unwrap_or_else(|| "auto".to_string());
        let ext = extension_for_mime_or_format(Some(&content_type), q.format.as_deref());
        (body.to_vec(), lang, ext)
    };

    let Some(whisper) = find_local_whisper() else {
        return Err((
            StatusCode::NOT_IMPLEMENTED,
            Json(json!({
                "error": "Local Whisper binary is not installed on PC (optional feature)",
                "available": false,
            })),
        ));
    };

    let safe_lang: String = language
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '_')
        .take(16)
        .collect();
    let eff_lang = if safe_lang.is_empty() {
        "auto".to_string()
    } else {
        safe_lang
    };

    let tmp_path = env::temp_dir().join(format!(
        "gr_whisper_{}_{}.{}",
        std::process::id(),
        chrono::Utc::now().timestamp_nanos_opt().unwrap_or(0),
        ext
    ));
    if let Err(e) = fs::write(&tmp_path, &audio_bytes) {
        return Err((
            StatusCode::INTERNAL_SERVER_ERROR,
            Json(json!({ "error": format!("Failed buffering audio: {}", e) })),
        ));
    }

    let tmp_clone = tmp_path.clone();
    let exe = whisper.executable.clone();
    let engine = whisper.engine.clone();
    let model_opt = whisper.model_path.clone();
    let lang_for_cmd = eff_lang.clone();

    let cmd_res = tokio::task::spawn_blocking(move || {
        let f_str = tmp_clone.to_string_lossy().to_string();
        let mut args: Vec<String> = Vec::new();
        if engine == "faster-whisper" {
            args.push(f_str);
            args.push("--language".to_string());
            args.push(lang_for_cmd);
        } else {
            if let Some(ref m) = model_opt {
                args.push("-m".to_string());
                args.push(m.to_string_lossy().to_string());
            }
            args.push("-f".to_string());
            args.push(f_str);
            args.push("-l".to_string());
            args.push(lang_for_cmd);
            args.push("-nt".to_string());
        }
        let arg_refs: Vec<&str> = args.iter().map(|s| s.as_str()).collect();
        let out = run_hidden_cmd(&exe, &arg_refs, None, Duration::from_secs(45));
        let _ = fs::remove_file(&tmp_clone);
        out
    })
    .await
    .map_err(|e| (StatusCode::INTERNAL_SERVER_ERROR, Json(json!({ "error": e.to_string() }))))?
    .map_err(|e| (StatusCode::BAD_GATEWAY, Json(json!({ "error": e }))))?;

    if !cmd_res.success() {
        return Err((
            StatusCode::BAD_GATEWAY,
            Json(json!({
                "error": format!("Local Whisper failed: {}", cmd_res.first_line()),
                "engine": whisper.engine,
            })),
        ));
    }

    Ok(Json(json!({
        "text": cmd_res.stdout.trim(),
        "engine": whisper.engine,
        "language": eff_lang,
    })))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::server::{build_router, AppState};
    use axum::body::Body;
    use axum::http::Request;
    use gravity_remote_core::config::BridgeConfig;
    use tower::ServiceExt;

    #[tokio::test]
    async fn test_ec79_transcribe_auth_size_limit_and_missing_binary() {
        let cfg = BridgeConfig {
            pairing_pin: "654321".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let (token, _) = state.auth.pair_with_pin("127.0.0.1", "654321").unwrap();
        let app = build_router(state);

        let local_addr = SocketAddr::from(([127, 0, 0, 1], 12345));

        // 1. Unauthenticated -> 401
        let unauth_resp = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/transcribe")
                    .header(header::CONTENT_TYPE, "application/octet-stream")
                    .extension(ConnectInfo(local_addr))
                    .body(Body::from(vec![1u8; 64]))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(unauth_resp.status(), StatusCode::UNAUTHORIZED);

        // 2. Empty body -> 400
        let empty_resp = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/transcribe")
                    .header(header::AUTHORIZATION, format!("Bearer {}", token))
                    .header(header::CONTENT_TYPE, "application/octet-stream")
                    .extension(ConnectInfo(local_addr))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(empty_resp.status(), StatusCode::BAD_REQUEST);

        // 3. > 5 MiB audio body -> 413 Payload Too Large
        let too_big = vec![0x42u8; MAX_TRANSCRIBE_BYTES + 128];
        let big_resp = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/api/transcribe")
                    .header(header::AUTHORIZATION, format!("Bearer {}", token))
                    .header(header::CONTENT_TYPE, "audio/wav")
                    .extension(ConnectInfo(local_addr))
                    .body(Body::from(too_big))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(big_resp.status(), StatusCode::PAYLOAD_TOO_LARGE);

        // 4. Small valid audio when Whisper binary is absent -> clean 501 (not crash/500)
        if find_local_whisper().is_none() {
            let valid_small = app
                .oneshot(
                    Request::builder()
                        .method("POST")
                        .uri("/api/transcribe?lang=vi")
                        .header(header::AUTHORIZATION, format!("Bearer {}", token))
                        .header(header::CONTENT_TYPE, "audio/wav")
                        .extension(ConnectInfo(local_addr))
                        .body(Body::from(vec![0u8; 1024]))
                        .unwrap(),
                )
                .await
                .unwrap();
            assert_eq!(valid_small.status(), StatusCode::NOT_IMPLEMENTED);
        }
    }
}
