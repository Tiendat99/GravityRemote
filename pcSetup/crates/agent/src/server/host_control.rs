use std::net::SocketAddr;
use std::time::{Duration, Instant};

use axum::extract::{ConnectInfo, Query, State};
use axum::http::{HeaderMap, StatusCode};
use axum::Json;
use serde::Deserialize;
use serde_json::{json, Value};

use gravity_remote_core::i18n::Lang;
use gravity_remote_core::updater::{self, UpdateCheckResult};
use gravity_remote_core::win::spawn_hidden_detached;

use super::{verify_bearer_header, AppState};

#[derive(Debug, Clone)]
pub struct HostUpdateRuntimeState {
    pub status: String,
    pub target_version: String,
    pub message: String,
    pub last_error: Option<String>,
    pub last_check: Option<UpdateCheckResult>,
    pub checked_at: Option<Instant>,
    pub in_progress: bool,
}

impl Default for HostUpdateRuntimeState {
    fn default() -> Self {
        Self {
            status: "idle".to_string(),
            target_version: String::new(),
            message: String::new(),
            last_error: None,
            last_check: None,
            checked_at: None,
            in_progress: false,
        }
    }
}

#[derive(Deserialize)]
pub(super) struct FocusModeReq {
    enabled: bool,
    #[serde(default)]
    black_overlay: bool,
    #[allow(dead_code)]
    #[serde(default)]
    turn_off_display: bool,
}

#[derive(Deserialize)]
pub(super) struct FocusOverlayReq {
    enabled: bool,
}

fn focus_mode_payload(state: &AppState) -> Value {
    let tel = gravity_remote_core::win::collect_power_telemetry();
    json!({
        "focus_mode": state.sessions.is_focus_mode(),
        "black_overlay_active": state.sessions.is_black_overlay_active(),
        "started_at": state.sessions.focus_started_at(),
        "gaming_mode": state.sessions.is_gaming_mode(),
        "overlay_supported": cfg!(windows),
        "display_off_supported": cfg!(windows),
        "power_telemetry": tel,
        "power_warnings": tel.power_warnings,
    })
}

pub(super) async fn api_get_focus_mode(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    Ok(Json(focus_mode_payload(&state)))
}

pub(super) async fn api_set_focus_mode(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<FocusModeReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    state
        .sessions
        .set_focus_mode(req.enabled, req.enabled && req.black_overlay);
    Ok(Json(focus_mode_payload(&state)))
}

pub(super) async fn api_set_focus_overlay(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<FocusOverlayReq>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    state.sessions.set_black_overlay(req.enabled);
    Ok(Json(focus_mode_payload(&state)))
}

pub(super) async fn api_focus_display_off(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;
    state.sessions.turn_off_host_display();
    Ok(Json(json!({
        "ok": true,
        "focus_mode": state.sessions.is_focus_mode(),
        "black_overlay_active": state.sessions.is_black_overlay_active(),
        "overlay_supported": cfg!(windows),
        "display_off_supported": cfg!(windows),
    })))
}

#[derive(Deserialize, Default)]
pub(super) struct HostUpdateQuery {
    refresh: Option<u8>,
}

pub(super) async fn api_get_host_update(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Query(q): Query<HostUpdateQuery>,
) -> Result<Json<Value>, (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let force_refresh = q.refresh == Some(1);
    let cached_fresh = {
        let g = state.host_update.lock().unwrap();
        if !force_refresh {
            g.checked_at
                .filter(|t| t.elapsed() < Duration::from_secs(300))
                .and_then(|_| g.last_check.clone())
        } else {
            None
        }
    };

    let check_result = if let Some(cached) = cached_fresh {
        Ok(cached)
    } else {
        tokio::task::spawn_blocking(updater::check_for_pc_update)
            .await
            .map_err(|e| {
                (
                    StatusCode::INTERNAL_SERVER_ERROR,
                    Json(json!({ "error": format!("Update check task failed: {}", e) })),
                )
            })?
    };

    let running_sessions = state.sessions.running_sessions_count();

    match check_result {
        Ok(info) => {
            let (rt_status, rt_msg, rt_err) = {
                let mut g = state.host_update.lock().unwrap();
                g.last_check = Some(info.clone());
                g.checked_at = Some(Instant::now());
                if !g.in_progress {
                    g.last_error = None;
                }
                (g.status.clone(), g.message.clone(), g.last_error.clone())
            };
            Ok(Json(json!({
                "current_version": info.current_version,
                "latest_version": info.latest_version,
                "update_available": info.update_available,
                "release_name": info.release_name,
                "release_notes": info.release_notes,
                "release_url": info.release_url,
                "published_at": info.published_at,
                "asset_name": info.asset_name,
                "asset_size": info.asset_size,
                "has_checksum": info.expected_sha256.is_some(),
                "has_signature": info.expected_signature.is_some(),
                "state": rt_status,
                "message": if rt_msg.is_empty() { info.message } else { rt_msg },
                "error": rt_err,
                "running_sessions_count": running_sessions,
            })))
        }
        Err(err) => {
            let mut g = state.host_update.lock().unwrap();
            g.last_error = Some(err.clone());
            Err((
                StatusCode::BAD_GATEWAY,
                Json(json!({
                    "error": err,
                    "current_version": gravity_remote_core::APP_VERSION,
                    "state": g.status,
                    "running_sessions_count": running_sessions,
                })),
            ))
        }
    }
}

#[derive(Deserialize, Default)]
pub(super) struct HostUpdateApplyReq {
    #[serde(default)]
    force: bool,
}

pub(super) async fn api_apply_host_update(
    State(state): State<AppState>,
    ConnectInfo(addr): ConnectInfo<SocketAddr>,
    headers: HeaderMap,
    Json(req): Json<HostUpdateApplyReq>,
) -> Result<(StatusCode, Json<Value>), (StatusCode, Json<Value>)> {
    let ip = addr.ip().to_string();
    verify_bearer_header(&headers, Some(&ip), &state)?;

    let lang = Lang::from_code(&state.config.read().unwrap().language);

    // 1. Single-flight check
    let cached_check = {
        let g = state.host_update.lock().unwrap();
        if g.in_progress {
            return Err((
                StatusCode::CONFLICT,
                Json(json!({
                    "error": lang.tr(
                        "PC Host đang trong quá trình cập nhật. Vui lòng chờ hoàn tất.",
                        "PC Host update is already in progress. Please wait."
                    ),
                    "status": g.status,
                    "target_version": g.target_version,
                    "requires_force": false,
                })),
            ));
        }
        g.checked_at
            .filter(|t| t.elapsed() < Duration::from_secs(300))
            .and_then(|_| g.last_check.clone())
    };

    // 2. Ensure we have an up-to-date release descriptor from GitHub Releases
    let info = match cached_check {
        Some(c) => c,
        None => {
            let fresh = tokio::task::spawn_blocking(updater::check_for_pc_update)
                .await
                .map_err(|e| {
                    (
                        StatusCode::INTERNAL_SERVER_ERROR,
                        Json(json!({ "error": format!("Update check task failed: {}", e) })),
                    )
                })?
                .map_err(|e| (StatusCode::BAD_GATEWAY, Json(json!({ "error": e }))))?;
            let mut g = state.host_update.lock().unwrap();
            g.last_check = Some(fresh.clone());
            g.checked_at = Some(Instant::now());
            fresh
        }
    };

    if !info.update_available {
        return Ok((
            StatusCode::OK,
            Json(json!({
                "status": "up_to_date",
                "target_version": info.current_version,
                "message": info.message,
                "requires_force": false,
                "running_sessions_count": state.sessions.running_sessions_count(),
            })),
        ));
    }

    if info.asset_url.is_none() {
        return Err((
            StatusCode::UNPROCESSABLE_ENTITY,
            Json(json!({
                "error": lang.tr(
                    "Bản phát hành mới trên GitHub chưa có tệp cài đặt Windows (.exe).",
                    "Latest GitHub release does not include a Windows (.exe) installer asset."
                ),
                "status": "error",
            })),
        ));
    }

    // 3. Guard active AI sessions unless client explicitly confirmed `force: true`
    let running_sessions = state.sessions.running_sessions_count();
    if running_sessions > 0 && !req.force {
        return Err((
            StatusCode::CONFLICT,
            Json(json!({
                "error": match lang {
                    Lang::Vi => format!(
                        "PC đang có {} phiên AI đang chạy. Cập nhật sẽ khởi động lại Host Agent.",
                        running_sessions
                    ),
                    Lang::En => format!(
                        "PC has {} active running AI session(s). Updating will restart the Host Agent.",
                        running_sessions
                    ),
                },
                "status": "confirm_required",
                "target_version": info.latest_version,
                "requires_force": true,
                "running_sessions_count": running_sessions,
            })),
        ));
    }

    // 4. Mark update in progress (atomic single-flight lock)
    let target_ver = info.latest_version.clone();
    let dl_msg = match lang {
        Lang::Vi => format!(
            "Đang tải v{} từ GitHub Releases và xác thực SHA-256...",
            target_ver
        ),
        Lang::En => format!(
            "Downloading v{} from GitHub Releases and verifying SHA-256...",
            target_ver
        ),
    };
    {
        let mut g = state.host_update.lock().unwrap();
        if g.in_progress {
            return Err((
                StatusCode::CONFLICT,
                Json(json!({ "error": "Update already in progress", "status": g.status })),
            ));
        }
        g.in_progress = true;
        g.status = "downloading".to_string();
        g.target_version = target_ver.clone();
        g.message = dl_msg.clone();
        g.last_error = None;
    }

    broadcast_update_status(&state, "downloading", &target_ver, &dl_msg, None);

    // 5. Spawn background download -> verify -> headless in-place portable/auto-update -> graceful exit
    let bg_state = state.clone();
    let info_bg = info.clone();
    tokio::spawn(async move {
        let dl_res = tokio::task::spawn_blocking(move || {
            updater::download_and_stage_pc_update(&info_bg, false, 100 * 1024)
        })
        .await;

        let staged = match dl_res {
            Ok(Ok(art)) => art,
            Ok(Err(e)) => {
                set_update_failed(&bg_state, &target_ver, e);
                return;
            }
            Err(e) => {
                set_update_failed(&bg_state, &target_ver, format!("Download task panicked: {}", e));
                return;
            }
        };

        let install_msg = match lang {
            Lang::Vi => format!("Đang cài đặt v{} và khởi động lại PC Agent...", target_ver),
            Lang::En => format!("Installing v{} and restarting PC Agent...", target_ver),
        };
        {
            let mut g = bg_state.host_update.lock().unwrap();
            g.status = "installing".to_string();
            g.message = install_msg.clone();
        }
        broadcast_update_status(&bg_state, "installing", &target_ver, &install_msg, None);

        let pid_str = std::process::id().to_string();
        let target_dir_str = gravity_remote_core::config::portable_root_dir()
            .to_string_lossy()
            .to_string();
        let launch_res = if staged.is_portable_zip {
            spawn_hidden_detached(
                &staged.exe_path.to_string_lossy(),
                &[
                    "--apply-portable-update",
                    "--target-dir",
                    &target_dir_str,
                    "--wait-pid",
                    &pid_str,
                ],
                staged.exe_path.parent(),
            )
        } else {
            spawn_hidden_detached(
                &staged.exe_path.to_string_lossy(),
                &["--auto-update", "--wait-pid", &pid_str],
                staged.exe_path.parent(),
            )
        };
        if let Err(e) = launch_res {
            set_update_failed(&bg_state, &target_ver, e);
            return;
        }

        let restart_msg = match lang {
            Lang::Vi => format!("PC Agent đang khởi động lại lên v{}...", target_ver),
            Lang::En => format!("PC Agent is restarting into v{}...", target_ver),
        };
        {
            let mut g = bg_state.host_update.lock().unwrap();
            g.status = "restarting".to_string();
            g.message = restart_msg.clone();
        }
        broadcast_update_status(&bg_state, "restarting", &target_ver, &restart_msg, None);

        // Give WebSocket frames a moment to flush to connected mobile clients
        tokio::time::sleep(Duration::from_millis(450)).await;
        // Release Focus Mode power lock cleanly before process exit
        bg_state.sessions.set_focus_mode(false, false);
        std::process::exit(0);
    });

    Ok((
        StatusCode::ACCEPTED,
        Json(json!({
            "status": "downloading",
            "target_version": info.latest_version,
            "message": dl_msg,
            "requires_force": false,
            "running_sessions_count": running_sessions,
        })),
    ))
}

fn broadcast_update_status(
    state: &AppState,
    status: &str,
    target_version: &str,
    message: &str,
    error: Option<&str>,
) {
    state.sessions.broadcast_pc_event(json!({
        "type": "host_update_status",
        "status": status,
        "target_version": target_version,
        "message": message,
        "error": error,
    }));
}

fn set_update_failed(state: &AppState, target_ver: &str, err: String) {
    {
        let mut g = state.host_update.lock().unwrap();
        g.in_progress = false;
        g.status = "error".to_string();
        g.message = err.clone();
        g.last_error = Some(err.clone());
    }
    broadcast_update_status(state, "error", target_ver, &err, Some(&err));
}

#[cfg(test)]
mod tests {
    use std::net::SocketAddr;
    use std::time::Instant;

    use serde_json::{json, Value};

    use gravity_remote_core::config::{BridgeConfig, ProjectInfo};
    use gravity_remote_core::providers::ProviderId;
    use gravity_remote_core::updater::UpdateCheckResult;

    use crate::server::{build_router, AppState};

    async fn http_raw(
        method: &str,
        url: &str,
        token: Option<&str>,
        body: Option<Value>,
    ) -> (u16, Value) {
        use tokio::io::{AsyncReadExt, AsyncWriteExt};

        let rest = url.strip_prefix("http://").unwrap();
        let (host_port, path) = rest.split_once('/').unwrap();
        let mut stream = tokio::net::TcpStream::connect(host_port).await.unwrap();
        let body_str = body.map(|b| b.to_string()).unwrap_or_default();
        let mut req = format!(
            "{} /{} HTTP/1.1\r\nHost: {}\r\nConnection: close\r\n",
            method, path, host_port
        );
        if let Some(t) = token {
            req.push_str(&format!("Authorization: Bearer {}\r\n", t));
        }
        if !body_str.is_empty() {
            req.push_str("Content-Type: application/json\r\n");
            req.push_str(&format!("Content-Length: {}\r\n", body_str.len()));
        }
        req.push_str("\r\n");
        req.push_str(&body_str);
        stream.write_all(req.as_bytes()).await.unwrap();
        let mut buf = Vec::new();
        stream.read_to_end(&mut buf).await.unwrap();
        let raw = String::from_utf8_lossy(&buf);
        let (head, json_body) = raw.split_once("\r\n\r\n").unwrap();
        let status: u16 = head
            .lines()
            .next()
            .and_then(|l| l.split_whitespace().nth(1))
            .and_then(|s| s.parse().ok())
            .unwrap_or(0);
        let val = serde_json::from_str(json_body).unwrap_or_else(|_| json!({ "raw": json_body }));
        (status, val)
    }

    #[tokio::test]
    async fn test_focus_mode_http_lifecycle_and_gaming_exclusion() {
        let cfg = BridgeConfig {
            pairing_pin: "246810".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            ..Default::default()
        };
        let state = AppState::new(cfg, false);
        let token = state
            .auth
            .issue_ephemeral_test_token("127.0.0.1", Some("Test"))
            .unwrap()
            .access_token;
        let router = build_router(state);
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let base = format!("http://127.0.0.1:{}", addr.port());

        // Turn Gaming Mode ON first
        let (code, gm) = http_raw(
            "POST",
            &format!("{}/api/gaming-mode", base),
            Some(&token),
            Some(json!({ "enabled": true })),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(gm["gaming_mode"], true);

        // Enable Focus Mode (turn_off_display = false so test doesn't blank screen)
        let (code, fm) = http_raw(
            "POST",
            &format!("{}/api/focus-mode", base),
            Some(&token),
            Some(json!({ "enabled": true, "turn_off_display": false })),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(fm["focus_mode"], true);
        assert_eq!(fm["gaming_mode"], false);
        assert!(fm["started_at"].as_str().is_some());

        // /api/health reflects focus_mode + capabilities
        let (code, health) = http_raw("GET", &format!("{}/api/health", base), None, None).await;
        assert_eq!(code, 200);
        assert_eq!(health["focus_mode"], true);
        assert_eq!(health["gaming_mode"], false);
        let caps = health["capabilities"].as_array().unwrap();
        assert!(caps.iter().any(|c| c.as_str() == Some("focus_mode")));
        assert!(caps.iter().any(|c| c.as_str() == Some("remote_host_update")));

        // Disable Focus Mode
        let (code, fm_off) = http_raw(
            "POST",
            &format!("{}/api/focus-mode", base),
            Some(&token),
            Some(json!({ "enabled": false })),
        )
        .await;
        assert_eq!(code, 200);
        assert_eq!(fm_off["focus_mode"], false);
        assert!(fm_off["started_at"].is_null());

        srv.abort();
    }

    #[tokio::test]
    async fn test_remote_host_update_auth_and_running_session_guard() {
        let tmp = std::env::temp_dir().join(format!("gr_host_upd_{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(&tmp).unwrap();

        let cfg = BridgeConfig {
            pairing_pin: "975310".to_string(),
            agy_executable: "nonexistent-agy-test".to_string(),
            allowed_roots: vec![tmp.to_string_lossy().to_string()],
            ..Default::default()
        };
        let state = AppState::new(cfg, false);

        // Pre-seed a cached update check + a running session so test runs completely offline
        {
            let mut g = state.host_update.lock().unwrap();
            g.last_check = Some(UpdateCheckResult {
                current_version: "1.5.1".to_string(),
                latest_version: "9.9.9".to_string(),
                update_available: true,
                release_name: "v9.9.9".to_string(),
                release_notes: "Test release".to_string(),
                release_url: "https://github.com/Tiendat99/GravityRemote/releases/tag/v9.9.9".to_string(),
                published_at: "2026-12-08T00:00:00Z".to_string(),
                asset_name: Some("GravityRemoteSetup.exe".to_string()),
                asset_url: Some("https://github.com/Tiendat99/GravityRemote/releases/download/v9.9.9/GravityRemoteSetup.exe".to_string()),
                asset_size: 4_500_000,
                expected_sha256: Some("a".repeat(64)),
                expected_signature: None,
                message: "New version v9.9.9 available".to_string(),
            });
            g.checked_at = Some(Instant::now());
        }

        let proj = ProjectInfo {
            id: "p-upd".to_string(),
            name: "UpdRepo".to_string(),
            path: tmp.to_string_lossy().to_string(),
            is_git: false,
            source: "manual".to_string(),
            is_managed: true,
            pinned: false,
            default_model: None,
            default_mode: None,
            default_provider: Some(ProviderId::Antigravity),
        };
        let s = state
            .sessions
            .create_session_with_provider(proj, Some(ProviderId::Antigravity), None, None, None)
            .unwrap();
        // Let the nonexistent-binary background task exit cleanly before forcing synthetic running status
        for _ in 0..40 {
            if state.sessions.live_session_count() == 0 {
                break;
            }
            tokio::time::sleep(std::time::Duration::from_millis(15)).await;
        }
        state.sessions.set_test_status(&s.id, "running");

        let router = build_router(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let srv = tokio::spawn(async move {
            let _ = axum::serve(
                listener,
                router.into_make_service_with_connect_info::<SocketAddr>(),
            )
            .await;
        });

        let base = format!("http://127.0.0.1:{}", addr.port());

        // 1. Unauthenticated request is rejected with 401
        let (code, _) = http_raw("GET", &format!("{}/api/host/update", base), None, None).await;
        assert_eq!(code, 401);

        let token = state
            .auth
            .issue_ephemeral_test_token("127.0.0.1", Some("Test"))
            .unwrap()
            .access_token;

        // 2. Cached GET /api/host/update returns release info & running_sessions_count
        let (code, info) = http_raw("GET", &format!("{}/api/host/update", base), Some(&token), None).await;
        assert_eq!(code, 200);
        assert_eq!(info["update_available"], true);
        assert_eq!(info["latest_version"], "9.9.9");
        assert_eq!(info["has_checksum"], true);
        assert_eq!(info["running_sessions_count"], 1);

        // 3. Apply without force while a session is running -> 409 requires_force
        let (code, apply_resp) = http_raw(
            "POST",
            &format!("{}/api/host/update/apply", base),
            Some(&token),
            Some(json!({ "force": false })),
        )
        .await;
        assert_eq!(code, 409);
        assert_eq!(apply_resp["requires_force"], true);
        assert_eq!(apply_resp["running_sessions_count"], 1);

        // 4. Single-flight lock rejects concurrent apply even with force = true
        state.host_update.lock().unwrap().in_progress = true;
        let (code, locked_resp) = http_raw(
            "POST",
            &format!("{}/api/host/update/apply", base),
            Some(&token),
            Some(json!({ "force": true })),
        )
        .await;
        assert_eq!(code, 409);
        assert_eq!(locked_resp["requires_force"], false);

        srv.abort();
        let _ = std::fs::remove_dir_all(&tmp);
    }
}
