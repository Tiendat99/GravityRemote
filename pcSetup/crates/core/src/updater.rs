use std::cmp::Ordering;
use std::fs::{self, File};
use std::io::Read;
use std::path::{Component, Path, PathBuf};
use std::time::Duration;

use base64::Engine;
use ed25519_dalek::{Signature, Verifier, VerifyingKey};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use zip::ZipArchive;

use crate::config::{load_or_default_config, updates_data_dir};
use crate::i18n::Lang;
use crate::win::{rename_retrying, run_hidden_powershell};
use crate::{APP_VERSION, GITHUB_RELEASES_LATEST_URL, GITHUB_RELEASES_PAGE_URL};

/// Compile-time pinned Ed25519 release signing public key (64 hex chars / 32 bytes).
/// Provision via `GRAVITY_RELEASE_PUBKEY_HEX` in release builds once the signing key is enrolled.
pub const RELEASE_SIGNING_PUBKEY_HEX: Option<&str> = option_env!("GRAVITY_RELEASE_PUBKEY_HEX");

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PreId {
    Num(u64),
    Alpha(String),
}

impl Ord for PreId {
    fn cmp(&self, other: &Self) -> Ordering {
        match (self, other) {
            (PreId::Num(a), PreId::Num(b)) => a.cmp(b),
            (PreId::Num(_), PreId::Alpha(_)) => Ordering::Less,
            (PreId::Alpha(_), PreId::Num(_)) => Ordering::Greater,
            (PreId::Alpha(a), PreId::Alpha(b)) => a.cmp(b),
        }
    }
}

impl PartialOrd for PreId {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct SemVer {
    pub major: u64,
    pub minor: u64,
    pub patch: u64,
    pub pre: Vec<PreId>,
}

impl SemVer {
    pub fn parse(raw: &str) -> Result<Self, String> {
        let trimmed = raw
            .trim()
            .trim_start_matches('v')
            .trim_start_matches('V');
        if trimmed.is_empty() {
            return Err("Empty version string".to_string());
        }
        let without_build = trimmed.split('+').next().unwrap_or(trimmed);
        let (core, pre_part) = match without_build.split_once('-') {
            Some((c, p)) => {
                if p.trim().is_empty() {
                    return Err(format!("Invalid prerelease in '{}'", raw));
                }
                (c, Some(p))
            }
            None => (without_build, None),
        };

        let mut parts = core.split('.');
        let major = parts
            .next()
            .and_then(|s| s.parse::<u64>().ok())
            .ok_or_else(|| format!("Invalid major version in '{}'", raw))?;
        let minor = match parts.next() {
            Some(s) => s
                .parse::<u64>()
                .map_err(|_| format!("Invalid minor version in '{}'", raw))?,
            None => 0,
        };
        let patch = match parts.next() {
            Some(s) => s
                .parse::<u64>()
                .map_err(|_| format!("Invalid patch version in '{}'", raw))?,
            None => 0,
        };
        // Tolerate optional 4th Windows file version segment (e.g. 1.0.0.0)
        if let Some(fourth) = parts.next() {
            if fourth.parse::<u64>().is_err() || parts.next().is_some() {
                return Err(format!("Too many version segments in '{}'", raw));
            }
        }

        let mut pre = Vec::new();
        if let Some(p) = pre_part {
            for seg in p.split('.') {
                if seg.is_empty() {
                    return Err(format!("Empty prerelease identifier in '{}'", raw));
                }
                if let Ok(n) = seg.parse::<u64>() {
                    pre.push(PreId::Num(n));
                } else {
                    pre.push(PreId::Alpha(seg.to_string()));
                }
            }
        }

        Ok(Self {
            major,
            minor,
            patch,
            pre,
        })
    }
}

impl Ord for SemVer {
    fn cmp(&self, other: &Self) -> Ordering {
        (self.major, self.minor, self.patch)
            .cmp(&(other.major, other.minor, other.patch))
            .then_with(|| match (self.pre.is_empty(), other.pre.is_empty()) {
                (true, true) => Ordering::Equal,
                (true, false) => Ordering::Greater,
                (false, true) => Ordering::Less,
                (false, false) => self.pre.cmp(&other.pre),
            })
    }
}

impl PartialOrd for SemVer {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

pub fn normalize_version_str(raw: &str) -> String {
    let trimmed = raw.trim().trim_start_matches('v').trim_start_matches('V');
    trimmed.to_string()
}

pub fn is_newer_version(candidate: &str, current: &str) -> bool {
    match (SemVer::parse(candidate), SemVer::parse(current)) {
        (Ok(cand), Ok(cur)) => cand > cur,
        _ => false,
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitHubAssetDto {
    pub name: String,
    pub browser_download_url: String,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub content_type: Option<String>,
    #[serde(default)]
    pub digest: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GitHubReleaseDto {
    pub tag_name: String,
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub body: Option<String>,
    #[serde(default)]
    pub html_url: Option<String>,
    #[serde(default)]
    pub published_at: Option<String>,
    #[serde(default)]
    pub draft: bool,
    #[serde(default)]
    pub prerelease: bool,
    #[serde(default)]
    pub assets: Vec<GitHubAssetDto>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UpdateCheckResult {
    pub current_version: String,
    pub latest_version: String,
    pub update_available: bool,
    pub release_name: String,
    pub release_notes: String,
    pub release_url: String,
    pub published_at: String,
    pub asset_name: Option<String>,
    pub asset_url: Option<String>,
    pub asset_size: u64,
    pub expected_sha256: Option<String>,
    #[serde(default)]
    pub expected_signature: Option<String>,
    pub message: String,
}

pub fn updates_dir() -> PathBuf {
    updates_data_dir()
}

pub fn cleanup_old_updates(keep_file: Option<&Path>) {
    let dir = updates_dir();
    let Ok(entries) = fs::read_dir(&dir) else {
        return;
    };
    for entry in entries.flatten() {
        let path = entry.path();
        if let Some(keep) = keep_file {
            if path == keep {
                continue;
            }
        }
        if path.is_file() {
            let _ = fs::remove_file(path);
        }
    }
}

pub fn validate_download_url(url: &str, allow_localhost_http: bool) -> Result<(), String> {
    let trimmed = url.trim();
    if trimmed.starts_with("https://") {
        return Ok(());
    }
    if allow_localhost_http
        && (trimmed.starts_with("http://127.0.0.1:") || trimmed.starts_with("http://localhost:"))
    {
        return Ok(());
    }
    Err(format!(
        "URL tải cập nhật không hợp lệ hoặc không dùng HTTPS: {}",
        trimmed
    ))
}

pub fn select_pc_setup_asset(assets: &[GitHubAssetDto]) -> Option<&GitHubAssetDto> {
    let candidates: Vec<&GitHubAssetDto> = assets
        .iter()
        .filter(|a| {
            let low = a.name.to_ascii_lowercase();
            (low.ends_with(".zip") && (low.contains("portable") || low.contains("gravity")))
                || low.ends_with(".exe")
        })
        .collect();
    if candidates.is_empty() {
        return None;
    }

    let score = |name: &str| -> u8 {
        let low = name.to_ascii_lowercase();
        if low.ends_with(".zip") && low.contains("gravity") && low.contains("portable") {
            return 10;
        }
        if low.ends_with(".zip") && low.contains("portable") {
            return 9;
        }
        if low.ends_with(".zip") && low.contains("gravity") {
            return 8;
        }
        if low == "gravity-remote-setup.exe"
            || low == "gravity.remote.setup.exe"
            || low == "gravity remote setup.exe"
        {
            return 4;
        }
        if low.contains("gravity") && low.contains("setup") {
            return 3;
        }
        if low.contains("setup") {
            return 2;
        }
        1
    };

    candidates.into_iter().max_by_key(|a| score(&a.name))
}

pub fn select_checksum_asset<'a>(
    assets: &'a [GitHubAssetDto],
    target_asset_name: &str,
) -> Option<&'a GitHubAssetDto> {
    let specific = format!("{}.sha256", target_asset_name).to_ascii_lowercase();
    assets.iter().find(|a| {
        let low = a.name.to_ascii_lowercase();
        low == "sha256sums.txt"
            || low == "sha256sums"
            || low == "checksums.txt"
            || low == specific
    })
}

pub fn extract_asset_digest_sha256(asset: &GitHubAssetDto) -> Option<String> {
    let raw = asset.digest.as_deref()?.trim();
    let hex_part = raw.strip_prefix("sha256:").unwrap_or(raw).trim();
    if is_valid_sha256_hex(hex_part) {
        Some(hex_part.to_ascii_lowercase())
    } else {
        None
    }
}

pub fn parse_sha256_for_asset(checksum_text: &str, asset_name: &str) -> Option<String> {
    let target_norm = asset_name.trim().to_ascii_lowercase();
    let target_dots = target_norm.replace(' ', ".");
    let target_dashes = target_norm.replace(' ', "-");

    let mut single_hash: Option<String> = None;
    let mut line_count = 0usize;

    for raw_line in checksum_text.lines() {
        let line = raw_line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        line_count += 1;
        let mut parts = line.split_whitespace();
        let Some(hash) = parts.next() else {
            continue;
        };
        if !is_valid_sha256_hex(hash) {
            continue;
        }
        if let Some(rest) = parts.next() {
            let fname = rest
                .trim_start_matches('*')
                .rsplit(['/', '\\'])
                .next()
                .unwrap_or(rest)
                .to_ascii_lowercase();
            let fname_dots = fname.replace(' ', ".");
            let fname_dashes = fname.replace(' ', "-");
            if fname == target_norm
                || fname_dots == target_dots
                || fname_dashes == target_dashes
            {
                return Some(hash.to_ascii_lowercase());
            }
        } else {
            single_hash = Some(hash.to_ascii_lowercase());
        }
    }

    if line_count == 1 {
        return single_hash;
    }
    None
}

fn is_valid_sha256_hex(s: &str) -> bool {
    s.len() == 64 && s.chars().all(|c| c.is_ascii_hexdigit())
}

pub fn sha256_file(path: &Path) -> Result<String, String> {
    let mut file = File::open(path).map_err(|e| format!("Không đọc được file {}: {}", path.display(), e))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; 65_536];
    loop {
        let n = file
            .read(&mut buf)
            .map_err(|e| format!("Lỗi đọc file khi tính SHA-256: {}", e))?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}

pub fn select_signature_asset<'a>(
    assets: &'a [GitHubAssetDto],
    target_asset_name: &str,
) -> Option<&'a GitHubAssetDto> {
    let specific_sig = format!("{}.sig", target_asset_name).to_ascii_lowercase();
    let specific_ed = format!("{}.ed25519", target_asset_name).to_ascii_lowercase();
    assets.iter().find(|a| {
        let low = a.name.to_ascii_lowercase();
        low == specific_sig || low == specific_ed
    })
}

/// Decodes a 64-byte Ed25519 signature from either 128-char hex or base64 (standard/URL-safe).
pub fn decode_ed25519_signature(raw: &str) -> Result<Signature, String> {
    let trimmed = raw.trim();
    if trimmed.is_empty() {
        return Err("Empty Ed25519 signature".to_string());
    }
    let bytes = if trimmed.len() == 128 && trimmed.chars().all(|c| c.is_ascii_hexdigit()) {
        hex::decode(trimmed).map_err(|e| format!("Invalid hex signature: {}", e))?
    } else {
        base64::engine::general_purpose::STANDARD
            .decode(trimmed)
            .or_else(|_| base64::engine::general_purpose::STANDARD_NO_PAD.decode(trimmed))
            .or_else(|_| base64::engine::general_purpose::URL_SAFE_NO_PAD.decode(trimmed))
            .map_err(|e| format!("Invalid base64 signature: {}", e))?
    };
    let arr: [u8; 64] = bytes
        .try_into()
        .map_err(|_| "Ed25519 signature must be exactly 64 bytes".to_string())?;
    Ok(Signature::from_bytes(&arr))
}

/// Verifies an Ed25519 signature over `payload` using a 32-byte hex public key.
pub fn verify_ed25519_signature(
    payload: &[u8],
    sig_encoded: &str,
    pubkey_hex: &str,
) -> Result<(), String> {
    let pk_bytes = hex::decode(pubkey_hex.trim())
        .map_err(|e| format!("Invalid Ed25519 public key hex: {}", e))?;
    let pk_arr: [u8; 32] = pk_bytes
        .try_into()
        .map_err(|_| "Ed25519 public key must be 32 bytes".to_string())?;
    let vk = VerifyingKey::from_bytes(&pk_arr)
        .map_err(|e| format!("Invalid Ed25519 public key: {}", e))?;
    let sig = decode_ed25519_signature(sig_encoded)?;
    vk.verify(payload, &sig)
        .map_err(|_| "Ed25519 signature verification failed".to_string())
}

/// Verifies an Ed25519 signature for a downloaded file against its lowercase SHA-256 hex digest.
pub fn verify_file_ed25519_signature(
    path: &Path,
    sig_encoded: &str,
    pubkey_hex: &str,
) -> Result<(), String> {
    let sha_hex = sha256_file(path)?;
    verify_ed25519_signature(sha_hex.as_bytes(), sig_encoded, pubkey_hex)
}

pub fn verify_downloaded_setup_exe(
    path: &Path,
    expected_sha256: Option<&str>,
    min_size_bytes: u64,
) -> Result<(), String> {
    verify_downloaded_setup_exe_with_sig(
        path,
        expected_sha256,
        None,
        RELEASE_SIGNING_PUBKEY_HEX,
        min_size_bytes,
        false,
    )
}

pub fn verify_downloaded_portable_zip_with_sig(
    path: &Path,
    expected_sha256: Option<&str>,
    expected_signature: Option<&str>,
    pubkey_hex: Option<&str>,
    min_size_bytes: u64,
    require_signature: bool,
) -> Result<(), String> {
    let meta = fs::metadata(path)
        .map_err(|e| format!("Không kiểm tra được file ZIP tải về: {}", e))?;
    if meta.len() < min_size_bytes {
        let _ = fs::remove_file(path);
        return Err(format!(
            "Gói Portable ZIP tải về quá nhỏ ({} bytes < {} bytes).",
            meta.len(),
            min_size_bytes
        ));
    }

    let mut header = [0u8; 4];
    let mut f = File::open(path).map_err(|e| format!("Không mở được file ZIP tải về: {}", e))?;
    f.read_exact(&mut header)
        .map_err(|e| format!("Không đọc được header ZIP: {}", e))?;
    drop(f);

    if &header != b"PK\x03\x04" {
        let _ = fs::remove_file(path);
        return Err("Tệp tải về không phải định dạng ZIP hợp lệ (thiếu magic PK\\x03\\x04).".to_string());
    }

    verify_sha_and_sig_common(
        path,
        expected_sha256,
        expected_signature,
        pubkey_hex,
        require_signature,
    )
}

fn verify_sha_and_sig_common(
    path: &Path,
    expected_sha256: Option<&str>,
    expected_signature: Option<&str>,
    pubkey_hex: Option<&str>,
    require_signature: bool,
) -> Result<(), String> {
    let actual_sha = if expected_sha256.is_some() || expected_signature.is_some() || require_signature {
        Some(sha256_file(path)?)
    } else {
        None
    };

    if let Some(expected) = expected_sha256 {
        let actual = actual_sha.as_deref().unwrap_or("");
        let exp_low = expected.trim().to_ascii_lowercase();
        let eq = actual.len() == exp_low.len()
            && bool::from(actual.as_bytes().ct_eq(exp_low.as_bytes()));
        if !eq {
            let _ = fs::remove_file(path);
            return Err(format!(
                "Sai mã kiểm tra SHA-256! Kỳ vọng {}, thực tế {}. Đã xóa file tải về để đảm bảo an toàn.",
                expected, actual
            ));
        }
    }

    if let Some(pk) = pubkey_hex.map(str::trim).filter(|s| !s.is_empty()) {
        match expected_signature.map(str::trim).filter(|s| !s.is_empty()) {
            Some(sig) => {
                let actual = actual_sha.as_deref().unwrap_or("");
                if let Err(e) = verify_ed25519_signature(actual.as_bytes(), sig, pk) {
                    let _ = fs::remove_file(path);
                    return Err(format!(
                        "Xác minh chữ ký Ed25519 thất bại ({}). Đã xóa file tải về để đảm bảo an toàn.",
                        e
                    ));
                }
            }
            None if require_signature => {
                let _ = fs::remove_file(path);
                return Err("Thiếu chữ ký Ed25519 bắt buộc cho bản cập nhật.".to_string());
            }
            None => {}
        }
    } else if require_signature {
        let _ = fs::remove_file(path);
        return Err("Thiếu khóa công khai Ed25519 để xác minh bản cập nhật.".to_string());
    }

    Ok(())
}

/// Safely extracts a Portable ZIP into `stage_dir` with strict Zip-Slip, drive-prefix, and symlink guards (`EC-105`),
/// returning the path to the verified Windows PE (`MZ`) executable (`GravityRemote.exe` or setup exe).
pub fn extract_portable_zip_safe(zip_path: &Path, stage_dir: &Path) -> Result<PathBuf, String> {
    if stage_dir.exists() {
        let _ = fs::remove_dir_all(stage_dir);
    }
    fs::create_dir_all(stage_dir)
        .map_err(|e| format!("Không tạo được thư mục staging giải nén: {}", e))?;

    let file = File::open(zip_path)
        .map_err(|e| format!("Không mở được gói ZIP {}: {}", zip_path.display(), e))?;
    let mut archive = ZipArchive::new(file)
        .map_err(|e| format!("Gói ZIP bị lỗi hoặc không hợp lệ: {}", e))?;

    let mut found_exe: Option<PathBuf> = None;

    for i in 0..archive.len() {
        let mut entry = archive
            .by_index(i)
            .map_err(|e| format!("Lỗi đọc mục ZIP #{}: {}", i, e))?;
        let raw_name = entry.name().to_string();

        if raw_name.contains('\0')
            || raw_name.contains("..")
            || raw_name.starts_with('/')
            || raw_name.starts_with('\\')
            || raw_name.contains(':')
        {
            let _ = fs::remove_dir_all(stage_dir);
            return Err(format!("Phát hiện đường dẫn ZIP nguy hiểm (Zip-Slip): '{}'", raw_name));
        }

        if let Some(mode) = entry.unix_mode() {
            if (mode & 0o170000) == 0o120000 {
                let _ = fs::remove_dir_all(stage_dir);
                return Err(format!("Chặn symlink không an toàn trong gói ZIP: '{}'", raw_name));
            }
        }

        let Some(enclosed) = entry.enclosed_name() else {
            let _ = fs::remove_dir_all(stage_dir);
            return Err(format!("Đường dẫn ZIP không hợp lệ: '{}'", raw_name));
        };
        if enclosed
            .components()
            .any(|c| matches!(c, Component::ParentDir | Component::RootDir | Component::Prefix(_)))
        {
            let _ = fs::remove_dir_all(stage_dir);
            return Err(format!("Đường dẫn ZIP vượt ra ngoài thư mục đích: '{}'", raw_name));
        }

        let out_path = stage_dir.join(enclosed);
        if entry.is_dir() {
            fs::create_dir_all(&out_path)
                .map_err(|e| format!("Không tạo được thư mục con {}: {}", out_path.display(), e))?;
        } else {
            if let Some(parent) = out_path.parent() {
                fs::create_dir_all(parent)
                    .map_err(|e| format!("Không tạo được thư mục cha {}: {}", parent.display(), e))?;
            }
            let mut out_file = File::create(&out_path)
                .map_err(|e| format!("Không tạo được file giải nén {}: {}", out_path.display(), e))?;
            std::io::copy(&mut entry, &mut out_file)
                .map_err(|e| format!("Lỗi giải nén {}: {}", out_path.display(), e))?;

            let fname_low = out_path
                .file_name()
                .and_then(|n| n.to_str())
                .unwrap_or("")
                .to_ascii_lowercase();
            if fname_low == "gravityremote.exe"
                || (found_exe.is_none() && fname_low.ends_with(".exe") && fname_low.contains("gravity"))
            {
                found_exe = Some(out_path);
            }
        }
    }

    let exe = found_exe.ok_or_else(|| {
        let _ = fs::remove_dir_all(stage_dir);
        "Không tìm thấy GravityRemote.exe trong gói Portable ZIP.".to_string()
    })?;

    let mut hdr = [0u8; 2];
    let mut f = File::open(&exe).map_err(|e| format!("Không mở được executable giải nén: {}", e))?;
    f.read_exact(&mut hdr)
        .map_err(|e| format!("Không đọc được header executable: {}", e))?;
    if &hdr != b"MZ" {
        let _ = fs::remove_dir_all(stage_dir);
        return Err("File GravityRemote.exe trong ZIP thiếu MZ PE header hợp lệ.".to_string());
    }

    Ok(exe)
}

#[derive(Debug, Clone)]
pub struct StagedUpdateArtifact {
    pub exe_path: PathBuf,
    pub is_portable_zip: bool,
    pub stage_dir: Option<PathBuf>,
}

pub fn download_and_stage_pc_update(
    info: &UpdateCheckResult,
    allow_localhost_http: bool,
    min_size_bytes: u64,
) -> Result<StagedUpdateArtifact, String> {
    let url = info
        .asset_url
        .as_deref()
        .ok_or_else(|| "Bản phát hành không có gói Portable ZIP hoặc tệp Windows.".to_string())?;
    validate_download_url(url, allow_localhost_http)?;

    let dir = updates_dir();
    fs::create_dir_all(&dir).map_err(|e| format!("Không tạo được thư mục updates: {}", e))?;

    let safe_ver: String = info
        .latest_version
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_' { c } else { '_' })
        .collect();
    let is_zip = info
        .asset_name
        .as_deref()
        .unwrap_or(url)
        .to_ascii_lowercase()
        .contains(".zip");

    if is_zip {
        let zip_path = dir.join(format!("GravityRemote-PC-{}-win64-portable.zip", safe_ver));
        let part_path = dir.join(format!("GravityRemote-PC-{}-win64-portable.zip.part", safe_ver));
        let stage_dir = dir.join(format!("stage-{}", safe_ver));
        let _ = fs::remove_file(&part_path);
        let _ = fs::remove_file(&zip_path);

        download_url_to_file(url, &part_path, &info.current_version, Duration::from_secs(180))
            .map_err(|e| {
                let _ = fs::remove_file(&part_path);
                format!("Lỗi tải bản cập nhật ZIP: {}", e)
            })?;

        verify_downloaded_portable_zip_with_sig(
            &part_path,
            info.expected_sha256.as_deref(),
            info.expected_signature.as_deref(),
            RELEASE_SIGNING_PUBKEY_HEX,
            min_size_bytes,
            false,
        )?;

        rename_retrying(&part_path, &zip_path).map_err(|e| {
            let _ = fs::remove_file(&part_path);
            format!("Không lưu được gói ZIP cập nhật: {}", e)
        })?;

        let exe_path = extract_portable_zip_safe(&zip_path, &stage_dir)?;
        cleanup_old_updates(Some(&zip_path));
        Ok(StagedUpdateArtifact {
            exe_path,
            is_portable_zip: true,
            stage_dir: Some(stage_dir),
        })
    } else {
        let exe_path = download_pc_update_installer(info, allow_localhost_http, min_size_bytes)?;
        Ok(StagedUpdateArtifact {
            exe_path,
            is_portable_zip: false,
            stage_dir: None,
        })
    }
}

pub fn verify_downloaded_setup_exe_with_sig(
    path: &Path,
    expected_sha256: Option<&str>,
    expected_signature: Option<&str>,
    pubkey_hex: Option<&str>,
    min_size_bytes: u64,
    require_signature: bool,
) -> Result<(), String> {
    let meta = fs::metadata(path)
        .map_err(|e| format!("Không kiểm tra được file tải về: {}", e))?;
    if meta.len() < min_size_bytes {
        let _ = fs::remove_file(path);
        return Err(format!(
            "File cài đặt tải về quá nhỏ ({} bytes < {} bytes).",
            meta.len(),
            min_size_bytes
        ));
    }

    let mut header = [0u8; 2];
    let mut f = File::open(path).map_err(|e| format!("Không mở được file tải về: {}", e))?;
    f.read_exact(&mut header)
        .map_err(|e| format!("Không đọc được header file: {}", e))?;
    drop(f);

    if &header != b"MZ" {
        let _ = fs::remove_file(path);
        return Err("File tải về không phải tệp thực thi Windows PE hợp lệ (thiếu MZ header).".to_string());
    }

    verify_sha_and_sig_common(
        path,
        expected_sha256,
        expected_signature,
        pubkey_hex,
        require_signature,
    )
}

pub fn check_for_pc_update() -> Result<UpdateCheckResult, String> {
    let lang = Lang::from_code(&load_or_default_config().language);
    check_for_pc_update_with_lang(GITHUB_RELEASES_LATEST_URL, APP_VERSION, false, lang)
}

pub fn check_for_pc_update_with_url(
    latest_release_url: &str,
    current_version: &str,
    allow_localhost_http: bool,
) -> Result<UpdateCheckResult, String> {
    check_for_pc_update_with_lang(latest_release_url, current_version, allow_localhost_http, Lang::Vi)
}

pub fn check_for_pc_update_with_lang(
    latest_release_url: &str,
    current_version: &str,
    allow_localhost_http: bool,
    lang: Lang,
) -> Result<UpdateCheckResult, String> {
    validate_download_url(latest_release_url, allow_localhost_http)?;

    let json_text = match fetch_url_text(latest_release_url, current_version, Duration::from_secs(15)) {
        Ok(body) => body,
        Err(HttpFetchError::Status(404, _)) => {
            return Ok(UpdateCheckResult {
                current_version: normalize_version_str(current_version),
                latest_version: normalize_version_str(current_version),
                update_available: false,
                release_name: String::new(),
                release_notes: String::new(),
                release_url: GITHUB_RELEASES_PAGE_URL.to_string(),
                published_at: String::new(),
                asset_name: None,
                asset_url: None,
                asset_size: 0,
                expected_sha256: None,
                expected_signature: None,
                message: lang
                    .tr(
                        "Chưa có bản phát hành nào trên GitHub.",
                        "No releases have been published on GitHub yet.",
                    )
                    .to_string(),
            });
        }
        Err(HttpFetchError::Status(code, msg)) if code == 403 || code == 429 => {
            return Err(match lang {
                Lang::Vi => format!(
                    "GitHub API tạm giới hạn tốc độ truy vấn (HTTP {}). Vui lòng thử lại sau. ({})",
                    code, msg
                ),
                Lang::En => format!(
                    "GitHub API rate limit reached (HTTP {}). Please try again shortly. ({})",
                    code, msg
                ),
            });
        }
        Err(HttpFetchError::Status(code, msg)) => {
            return Err(format!("GitHub API HTTP {}: {}", code, msg));
        }
        Err(HttpFetchError::Transport(e)) => {
            return Err(match lang {
                Lang::Vi => format!("Không thể kết nối GitHub để kiểm tra cập nhật: {}", e),
                Lang::En => format!("Could not connect to GitHub to check for updates: {}", e),
            });
        }
    };

    let release: GitHubReleaseDto = serde_json::from_str(&json_text)
        .map_err(|e| format!("Invalid GitHub release payload: {}", e))?;

    let mut result = evaluate_release_with_lang(&release, current_version, allow_localhost_http, lang)?;

    if result.update_available {
        if let Some(target_name) = result.asset_name.clone() {
            if result.expected_sha256.is_none() {
                if let Some(cs_asset) = select_checksum_asset(&release.assets, &target_name) {
                    if validate_download_url(&cs_asset.browser_download_url, allow_localhost_http)
                        .is_ok()
                    {
                        if let Ok(cs_text) = fetch_url_text(
                            &cs_asset.browser_download_url,
                            current_version,
                            Duration::from_secs(15),
                        ) {
                            result.expected_sha256 = parse_sha256_for_asset(&cs_text, &target_name);
                        }
                    }
                }
            }
            if let Some(sig_asset) = select_signature_asset(&release.assets, &target_name) {
                if validate_download_url(&sig_asset.browser_download_url, allow_localhost_http)
                    .is_ok()
                {
                    if let Ok(sig_text) = fetch_url_text(
                        &sig_asset.browser_download_url,
                        current_version,
                        Duration::from_secs(15),
                    ) {
                        let trimmed = sig_text.trim();
                        if !trimmed.is_empty() {
                            result.expected_signature = Some(trimmed.to_string());
                        }
                    }
                }
            }
        }
    }

    Ok(result)
}

pub fn evaluate_release(
    release: &GitHubReleaseDto,
    current_version: &str,
    allow_localhost_http: bool,
) -> Result<UpdateCheckResult, String> {
    evaluate_release_with_lang(release, current_version, allow_localhost_http, Lang::Vi)
}

pub fn evaluate_release_with_lang(
    release: &GitHubReleaseDto,
    current_version: &str,
    allow_localhost_http: bool,
    lang: Lang,
) -> Result<UpdateCheckResult, String> {
    let cur_norm = normalize_version_str(current_version);
    let latest_norm = normalize_version_str(&release.tag_name);
    let newer = !release.draft && is_newer_version(&latest_norm, &cur_norm);

    let asset = select_pc_setup_asset(&release.assets);
    let valid_asset = asset.filter(|a| {
        validate_download_url(&a.browser_download_url, allow_localhost_http).is_ok()
    });

    let expected_sha = valid_asset.and_then(extract_asset_digest_sha256);
    let release_url = release
        .html_url
        .clone()
        .filter(|u| !u.trim().is_empty())
        .unwrap_or_else(|| GITHUB_RELEASES_PAGE_URL.to_string());

    let message = if newer {
        if valid_asset.is_some() {
            match lang {
                Lang::Vi => format!("Đã có phiên bản mới v{} (hiện tại v{}).", latest_norm, cur_norm),
                Lang::En => format!("New version v{} available (current v{}).", latest_norm, cur_norm),
            }
        } else {
            match lang {
                Lang::Vi => format!("Có bản phát hành mới v{}, nhưng chưa đính kèm tệp cài đặt Windows (.exe).", latest_norm),
                Lang::En => format!("New release v{} found, but no Windows .exe installer is attached.", latest_norm),
            }
        }
    } else {
        match lang {
            Lang::Vi => format!("Bạn đang sử dụng phiên bản mới nhất (v{}).", cur_norm),
            Lang::En => format!("You are using the latest version (v{}).", cur_norm),
        }
    };

    Ok(UpdateCheckResult {
        current_version: cur_norm,
        latest_version: latest_norm,
        update_available: newer,
        release_name: release
            .name
            .clone()
            .filter(|s| !s.trim().is_empty())
            .unwrap_or_else(|| release.tag_name.clone()),
        release_notes: release.body.clone().unwrap_or_default(),
        release_url,
        published_at: release.published_at.clone().unwrap_or_default(),
        asset_name: valid_asset.map(|a| a.name.clone()),
        asset_url: valid_asset.map(|a| a.browser_download_url.clone()),
        asset_size: valid_asset.map(|a| a.size).unwrap_or(0),
        expected_sha256: expected_sha,
        expected_signature: None,
        message,
    })
}

pub fn download_pc_update_installer(
    info: &UpdateCheckResult,
    allow_localhost_http: bool,
    min_size_bytes: u64,
) -> Result<PathBuf, String> {
    let url = info
        .asset_url
        .as_deref()
        .ok_or_else(|| "Bản phát hành không có tệp cài đặt Windows (.exe).".to_string())?;
    validate_download_url(url, allow_localhost_http)?;

    let dir = updates_dir();
    fs::create_dir_all(&dir).map_err(|e| format!("Không tạo được thư mục updates: {}", e))?;

    let safe_ver: String = info
        .latest_version
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '.' || c == '-' || c == '_' { c } else { '_' })
        .collect();
    let final_path = dir.join(format!("GravityRemoteSetup-{}.exe", safe_ver));
    let part_path = dir.join(format!("GravityRemoteSetup-{}.exe.part", safe_ver));

    let _ = fs::remove_file(&part_path);
    let _ = fs::remove_file(&final_path);

    download_url_to_file(url, &part_path, &info.current_version, Duration::from_secs(180))
        .map_err(|e| {
            let _ = fs::remove_file(&part_path);
            format!("Lỗi tải bản cập nhật: {}", e)
        })?;

    verify_downloaded_setup_exe_with_sig(
        &part_path,
        info.expected_sha256.as_deref(),
        info.expected_signature.as_deref(),
        RELEASE_SIGNING_PUBKEY_HEX,
        min_size_bytes,
        false,
    )?;

    rename_retrying(&part_path, &final_path).map_err(|e| {
        let _ = fs::remove_file(&part_path);
        format!("Không lưu được file cập nhật: {}", e)
    })?;

    cleanup_old_updates(Some(&final_path));
    Ok(final_path)
}

#[derive(Debug)]
enum HttpFetchError {
    Status(u16, String),
    Transport(String),
}

fn fetch_url_text(
    url: &str,
    user_agent_ver: &str,
    timeout: Duration,
) -> Result<String, HttpFetchError> {
    let url_esc = url.replace('\'', "''");
    let ua = format!("GravityRemote-Setup/{}", normalize_version_str(user_agent_ver));
    let ua_esc = ua.replace('\'', "''");
    let timeout_ms = timeout.as_millis().max(2000) as u64;

    let ps = format!(
        "$ErrorActionPreference = 'Stop'; \
         try {{ [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 -bor 3072 }} catch {{ [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 }}; \
         $req = [System.Net.HttpWebRequest]::Create('{url}'); \
         $req.Method = 'GET'; \
         $req.UserAgent = '{ua}'; \
         $req.Accept = 'application/vnd.github+json'; \
         $req.Headers.Add('X-GitHub-Api-Version', '2022-11-28'); \
         $req.Timeout = {ms}; \
         $req.ReadWriteTimeout = {ms}; \
         $req.AllowAutoRedirect = $true; \
         try {{ \
           $resp = [System.Net.HttpWebResponse]$req.GetResponse(); \
           $sr = New-Object System.IO.StreamReader($resp.GetResponseStream(), [System.Text.Encoding]::UTF8); \
           $body = $sr.ReadToEnd(); \
           $sr.Dispose(); \
           $resp.Dispose(); \
           Write-Output ('HTTP_STATUS:200'); \
           Write-Output $body \
         }} catch [System.Net.WebException] {{ \
           $wresp = $_.Exception.Response; \
           if ($wresp -ne $null) {{ \
             $code = [int]$wresp.StatusCode; \
             $sr = New-Object System.IO.StreamReader($wresp.GetResponseStream(), [System.Text.Encoding]::UTF8); \
             $errBody = $sr.ReadToEnd(); \
             $sr.Dispose(); \
             $wresp.Dispose(); \
             Write-Output ('HTTP_STATUS:' + $code); \
             Write-Output $errBody \
           }} else {{ \
             Write-Output ('HTTP_ERR:' + $_.Exception.Message); \
             exit 2 \
           }} \
         }}",
        url = url_esc,
        ua = ua_esc,
        ms = timeout_ms
    );

    let res = run_hidden_powershell(&ps, timeout + Duration::from_secs(5))
        .map_err(HttpFetchError::Transport)?;

    let stdout = res.stdout.trim();
    if let Some(first_line_end) = stdout.find('\n') {
        let first = stdout[..first_line_end].trim();
        let rest = stdout[first_line_end + 1..].to_string();
        if let Some(code_str) = first.strip_prefix("HTTP_STATUS:") {
            let code: u16 = code_str.trim().parse().unwrap_or(500);
            if (200..300).contains(&code) {
                return Ok(rest);
            }
            return Err(HttpFetchError::Status(code, rest));
        }
    } else if let Some(code_str) = stdout.strip_prefix("HTTP_STATUS:") {
        let code: u16 = code_str.trim().parse().unwrap_or(500);
        if (200..300).contains(&code) {
            return Ok(String::new());
        }
        return Err(HttpFetchError::Status(code, String::new()));
    }

    if let Some(err_msg) = stdout.strip_prefix("HTTP_ERR:") {
        return Err(HttpFetchError::Transport(err_msg.trim().to_string()));
    }
    Err(HttpFetchError::Transport(if !res.first_line().is_empty() {
        res.first_line()
    } else {
        "Unknown HTTP error".to_string()
    }))
}

fn download_url_to_file(
    url: &str,
    dest_path: &Path,
    user_agent_ver: &str,
    timeout: Duration,
) -> Result<(), String> {
    let url_esc = url.replace('\'', "''");
    let dst_esc = dest_path.to_string_lossy().replace('\'', "''");
    let ua = format!("GravityRemote-Setup/{}", normalize_version_str(user_agent_ver));
    let ua_esc = ua.replace('\'', "''");
    let timeout_ms = timeout.as_millis().max(5000) as u64;

    let ps = format!(
        "$ErrorActionPreference = 'Stop'; \
         try {{ [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 -bor 3072 }} catch {{ [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12 }}; \
         $req = [System.Net.HttpWebRequest]::Create('{url}'); \
         $req.Method = 'GET'; \
         $req.UserAgent = '{ua}'; \
         $req.Accept = 'application/octet-stream'; \
         $req.Timeout = {ms}; \
         $req.ReadWriteTimeout = {ms}; \
         $req.AllowAutoRedirect = $true; \
         $resp = [System.Net.HttpWebResponse]$req.GetResponse(); \
         $inStream = $resp.GetResponseStream(); \
         $outStream = [System.IO.File]::Create('{dst}'); \
         try {{ \
           $buf = New-Object byte[] 65536; \
           while (($read = $inStream.Read($buf, 0, $buf.Length)) -gt 0) {{ \
             $outStream.Write($buf, 0, $read) \
           }} \
         }} finally {{ \
           $outStream.Dispose(); \
           $inStream.Dispose(); \
           $resp.Dispose() \
         }}",
        url = url_esc,
        ua = ua_esc,
        dst = dst_esc,
        ms = timeout_ms
    );

    let res = run_hidden_powershell(&ps, timeout + Duration::from_secs(5))?;
    if res.success() && dest_path.is_file() {
        Ok(())
    } else {
        Err(format!("Tải xuống thất bại: {}", res.first_line()))
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use tokio::io::{AsyncReadExt, AsyncWriteExt};
    use tokio::net::TcpListener;

    #[test]
    fn test_semver_ordering_and_prerelease() {
        assert!(is_newer_version("v1.0.1", "1.0.0"));
        assert!(is_newer_version("1.1.0", "1.0.9"));
        assert!(is_newer_version("2.0.0", "1.99.99"));
        assert!(!is_newer_version("1.0.0", "1.0.0"));
        assert!(!is_newer_version("1.0.0", "v1.0.1"));
        assert!(is_newer_version("1.0.1", "1.0.1-rc.1"));
        assert!(!is_newer_version("1.0.1-beta.1", "1.0.1"));
        assert!(is_newer_version("1.0.1-beta.10", "1.0.1-beta.2"));
    }

    #[test]
    fn test_asset_selection_and_sha256_parsing() {
        let assets = vec![
            GitHubAssetDto {
                name: "GravityRemote.apk".to_string(),
                browser_download_url: "https://github.com/Tiendat99/GravityRemote/releases/download/v1.0.1/GravityRemote.apk".to_string(),
                size: 12_000_000,
                content_type: None,
                digest: None,
            },
            GitHubAssetDto {
                name: "Gravity-Remote-Setup.exe".to_string(),
                browser_download_url: "https://github.com/Tiendat99/GravityRemote/releases/download/v1.0.1/Gravity-Remote-Setup.exe".to_string(),
                size: 8_500_000,
                content_type: None,
                digest: Some("sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef".to_string()),
            },
            GitHubAssetDto {
                name: "SHA256SUMS.txt".to_string(),
                browser_download_url: "https://github.com/Tiendat99/GravityRemote/releases/download/v1.0.1/SHA256SUMS.txt".to_string(),
                size: 200,
                content_type: None,
                digest: None,
            },
        ];

        let exe = select_pc_setup_asset(&assets).unwrap();
        assert_eq!(exe.name, "Gravity-Remote-Setup.exe");
        assert_eq!(
            extract_asset_digest_sha256(exe).as_deref(),
            Some("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef")
        );

        let sums = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  GravityRemote.apk\n\
                    bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb *Gravity.Remote.Setup.exe\n";
        assert_eq!(
            parse_sha256_for_asset(sums, "Gravity Remote Setup.exe").as_deref(),
            Some("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb")
        );
    }

    #[test]
    fn test_validate_download_url_blocks_remote_http() {
        assert!(validate_download_url("https://github.com/Tiendat99/GravityRemote/releases/latest", false).is_ok());
        assert!(validate_download_url("http://example.com/setup.exe", true).is_err());
        assert!(validate_download_url("http://127.0.0.1:8080/setup.exe", false).is_err());
        assert!(validate_download_url("http://127.0.0.1:8080/setup.exe", true).is_ok());
    }

    #[tokio::test]
    async fn test_end_to_end_local_release_check_download_and_sha256_verify() {
        let mut fake_exe = b"MZ\x90\x00".to_vec();
        fake_exe.extend_from_slice(&vec![0xAB; 2048]);
        let mut hasher = Sha256::new();
        hasher.update(&fake_exe);
        let expected_hex = hex::encode(hasher.finalize());

        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        let base = format!("http://127.0.0.1:{}", port);

        let release_json = serde_json::json!({
            "tag_name": "v2.0.0",
            "name": "Gravity Remote v2.0.0",
            "body": "Bug fixes and auto-updater",
            "html_url": "https://github.com/Tiendat99/GravityRemote/releases/tag/v2.0.0",
            "published_at": "2026-12-01T00:00:00Z",
            "draft": false,
            "prerelease": false,
            "assets": [
                {
                    "name": "Gravity-Remote-Setup.exe",
                    "browser_download_url": format!("{}/download/Gravity-Remote-Setup.exe", base),
                    "size": fake_exe.len()
                },
                {
                    "name": "SHA256SUMS.txt",
                    "browser_download_url": format!("{}/download/SHA256SUMS.txt", base),
                    "size": 100
                }
            ]
        })
        .to_string();

        let sums_body = format!("{}  Gravity-Remote-Setup.exe\n", expected_hex);
        let exe_bytes = fake_exe.clone();

        let server = tokio::spawn(async move {
            for _ in 0..3 {
                let Ok((mut stream, _)) = listener.accept().await else {
                    break;
                };
                let mut req_buf = [0u8; 2048];
                let n = stream.read(&mut req_buf).await.unwrap_or(0);
                let req_str = String::from_utf8_lossy(&req_buf[..n]);
                let path = req_str
                    .lines()
                    .next()
                    .and_then(|l| l.split_whitespace().nth(1))
                    .unwrap_or("/");

                if path == "/latest" {
                    let resp = format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        release_json.len(),
                        release_json
                    );
                    let _ = stream.write_all(resp.as_bytes()).await;
                } else if path == "/download/SHA256SUMS.txt" {
                    let resp = format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{}",
                        sums_body.len(),
                        sums_body
                    );
                    let _ = stream.write_all(resp.as_bytes()).await;
                } else if path == "/download/Gravity-Remote-Setup.exe" {
                    let hdr = format!(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                        exe_bytes.len()
                    );
                    let _ = stream.write_all(hdr.as_bytes()).await;
                    let _ = stream.write_all(&exe_bytes).await;
                }
            }
        });

        let api_url = format!("{}/latest", base);
        let check = tokio::task::spawn_blocking(move || {
            check_for_pc_update_with_url(&api_url, "1.0.0", true)
        })
        .await
        .unwrap()
        .unwrap();

        assert!(check.update_available);
        assert_eq!(check.latest_version, "2.0.0");
        assert_eq!(check.expected_sha256.as_deref(), Some(expected_hex.as_str()));

        let downloaded = tokio::task::spawn_blocking(move || {
            download_pc_update_installer(&check, true, 1024)
        })
        .await
        .unwrap()
        .unwrap();
        assert!(downloaded.is_file());
        let _ = fs::remove_file(&downloaded);
        server.abort();

        // Also verify tamper rejection deletes the file
        let bad_path = std::env::temp_dir().join(format!("gr_bad_exe_{}.exe", std::process::id()));
        {
            let mut f = File::create(&bad_path).unwrap();
            f.write_all(&fake_exe).unwrap();
        }
        let wrong_sha = "0".repeat(64);
        assert!(verify_downloaded_setup_exe(&bad_path, Some(&wrong_sha), 100).is_err());
        assert!(!bad_path.exists());
    }

    #[test]
    fn test_ed25519_update_signature_verify_and_tamper_reject() {
        use ed25519_dalek::{Signer, SigningKey};

        let sk = SigningKey::from_bytes(&[7u8; 32]);
        let pk_hex = hex::encode(sk.verifying_key().to_bytes());

        let mut exe_bytes = b"MZ\x90\x00".to_vec();
        exe_bytes.extend_from_slice(&vec![0x55; 1024]);
        let exe_path = std::env::temp_dir().join(format!(
            "gr_ed25519_ok_{}_{}.exe",
            std::process::id(),
            rand::random::<u32>()
        ));
        fs::write(&exe_path, &exe_bytes).unwrap();

        let sha_hex = sha256_file(&exe_path).unwrap();
        let sig = sk.sign(sha_hex.as_bytes());
        let sig_b64 = base64::engine::general_purpose::STANDARD.encode(sig.to_bytes());
        let sig_hex = hex::encode(sig.to_bytes());

        assert!(verify_downloaded_setup_exe_with_sig(
            &exe_path,
            Some(&sha_hex),
            Some(&sig_b64),
            Some(&pk_hex),
            128,
            true,
        )
        .is_ok());
        assert!(verify_downloaded_setup_exe_with_sig(
            &exe_path,
            Some(&sha_hex),
            Some(&sig_hex),
            Some(&pk_hex),
            128,
            true,
        )
        .is_ok());

        // Missing required signature must fail closed & remove file
        assert!(verify_downloaded_setup_exe_with_sig(
            &exe_path,
            Some(&sha_hex),
            None,
            Some(&pk_hex),
            128,
            true,
        )
        .is_err());
        assert!(!exe_path.exists());

        // Wrong key / tampered signature must fail closed & remove file
        fs::write(&exe_path, &exe_bytes).unwrap();
        let other_pk_hex = hex::encode(SigningKey::from_bytes(&[9u8; 32]).verifying_key().to_bytes());
        assert!(verify_downloaded_setup_exe_with_sig(
            &exe_path,
            Some(&sha_hex),
            Some(&sig_b64),
            Some(&other_pk_hex),
            128,
            true,
        )
        .is_err());
        assert!(!exe_path.exists());
    }

    #[test]
    fn test_portable_zip_selection_and_zip_slip_guard() {
        use zip::write::SimpleFileOptions;

        let assets = vec![
            GitHubAssetDto {
                name: "Gravity-Remote-Setup.exe".to_string(),
                browser_download_url: "https://github.com/Tiendat99/GravityRemote/releases/download/v2.5.0/Gravity-Remote-Setup.exe".to_string(),
                size: 18_000_000,
                content_type: None,
                digest: None,
            },
            GitHubAssetDto {
                name: "GravityRemote-PC-v2.5.0-win64-portable.zip".to_string(),
                browser_download_url: "https://github.com/Tiendat99/GravityRemote/releases/download/v2.5.0/GravityRemote-PC-v2.5.0-win64-portable.zip".to_string(),
                size: 9_000_000,
                content_type: None,
                digest: None,
            },
        ];
        let picked = select_pc_setup_asset(&assets).unwrap();
        assert_eq!(picked.name, "GravityRemote-PC-v2.5.0-win64-portable.zip");

        let dir = std::env::temp_dir().join(format!(
            "gr_zip_test_{}_{}",
            std::process::id(),
            rand::random::<u32>()
        ));
        fs::create_dir_all(&dir).unwrap();

        // 1. Zip-Slip attack archive must be rejected cleanly
        let evil_zip = dir.join("evil.zip");
        {
            let f = File::create(&evil_zip).unwrap();
            let mut zw = zip::ZipWriter::new(f);
            zw.start_file("../../evil.exe", SimpleFileOptions::default())
                .unwrap();
            zw.write_all(b"MZevil").unwrap();
            zw.finish().unwrap();
        }
        let stage_evil = dir.join("stage_evil");
        assert!(extract_portable_zip_safe(&evil_zip, &stage_evil).is_err());

        // 2. Valid portable ZIP extracts cleanly and verifies MZ header
        let good_zip = dir.join("good.zip");
        {
            let f = File::create(&good_zip).unwrap();
            let mut zw = zip::ZipWriter::new(f);
            zw.start_file(
                "GravityRemote-PC-v2.5.0-win64-portable/GravityRemote.exe",
                SimpleFileOptions::default(),
            )
            .unwrap();
            zw.write_all(b"MZ\x90\x00portable").unwrap();
            zw.start_file(
                "GravityRemote-PC-v2.5.0-win64-portable/README-PORTABLE.txt",
                SimpleFileOptions::default(),
            )
            .unwrap();
            zw.write_all(b"Portable guide").unwrap();
            zw.finish().unwrap();
        }
        assert!(verify_downloaded_portable_zip_with_sig(&good_zip, None, None, None, 16, false).is_ok());
        let stage_good = dir.join("stage_good");
        let extracted_exe = extract_portable_zip_safe(&good_zip, &stage_good).unwrap();
        assert!(extracted_exe.is_file());
        assert_eq!(
            extracted_exe.file_name().and_then(|n| n.to_str()),
            Some("GravityRemote.exe")
        );

        let _ = fs::remove_dir_all(&dir);
    }
}
