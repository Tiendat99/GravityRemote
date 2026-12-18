//! Windows DPAPI (`CryptProtectData` / `CryptUnprotectData`) fail-closed secret storage
//! for PC identity keys, paired device tokens, and remote allowlist.

use std::fs;
use std::path::{Path, PathBuf};

use ed25519_dalek::{SigningKey, VerifyingKey};
use rand::rngs::OsRng;
use rand::RngCore;

use crate::win::atomic_write_bytes;

/// Versioned magic prefix written before DPAPI ciphertext so callers can distinguish
/// DPAPI-protected blobs from legacy plaintext files and fail closed on corruption.
const DPAPI_ENVELOPE_MAGIC: &[u8; 6] = b"GRDP1\0";

/// Domain separation entropy for DPAPI-stored PC identity keys.
pub const ENTROPY_PC_IDENTITY: &[u8] = b"GravityRemote::PcIdentity::v1";
/// Domain separation entropy for DPAPI-stored device tokens / allowlist.
pub const ENTROPY_TOKEN_STORE: &[u8] = b"GravityRemote::TokenStore::v1";
/// Domain separation entropy for DPAPI-stored Zero-Payload Push subscriptions.
pub const ENTROPY_PUSH_STORE: &[u8] = b"GravityRemote::PushStore::v1";
/// Domain separation entropy for DPAPI-stored Local Provider Proxy upstream API keys.
pub const ENTROPY_PROVIDER_PROXY: &[u8] = b"GravityRemote::ProviderProxy::v1";

/// Protects `plaintext` with Windows DPAPI scoped to the current Windows user (`CurrentUser`).
#[cfg(windows)]
pub fn protect(plaintext: &[u8], entropy: Option<&[u8]>) -> Result<Vec<u8>, String> {
    use std::ptr;
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptProtectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    if plaintext.len() > u32::MAX as usize {
        return Err("DPAPI plaintext exceeds u32::MAX".to_string());
    }

    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: plaintext.len() as u32,
        pbData: plaintext.as_ptr() as *mut u8,
    };
    let entropy_blob = entropy.map(|e| CRYPT_INTEGER_BLOB {
        cbData: e.len() as u32,
        pbData: e.as_ptr() as *mut u8,
    });
    let entropy_ptr = entropy_blob
        .as_ref()
        .map(|b| b as *const CRYPT_INTEGER_BLOB)
        .unwrap_or(ptr::null());

    let mut out_blob = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: ptr::null_mut(),
    };

    let ok = unsafe {
        CryptProtectData(
            &in_blob,
            ptr::null(),
            entropy_ptr,
            ptr::null_mut(),
            ptr::null_mut(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
    };
    if ok == 0 || out_blob.pbData.is_null() {
        return Err("Windows DPAPI CryptProtectData failed".to_string());
    }

    let protected = unsafe {
        let slice = std::slice::from_raw_parts(out_blob.pbData, out_blob.cbData as usize);
        let copy = slice.to_vec();
        let _ = LocalFree(out_blob.pbData as _);
        copy
    };
    Ok(protected)
}

/// Unprotects DPAPI ciphertext created by the current Windows user.
#[cfg(windows)]
pub fn unprotect(ciphertext: &[u8], entropy: Option<&[u8]>) -> Result<Vec<u8>, String> {
    use std::ptr;
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CryptUnprotectData, CRYPTPROTECT_UI_FORBIDDEN, CRYPT_INTEGER_BLOB,
    };

    if ciphertext.is_empty() || ciphertext.len() > u32::MAX as usize {
        return Err("Invalid DPAPI ciphertext size".to_string());
    }

    let in_blob = CRYPT_INTEGER_BLOB {
        cbData: ciphertext.len() as u32,
        pbData: ciphertext.as_ptr() as *mut u8,
    };
    let entropy_blob = entropy.map(|e| CRYPT_INTEGER_BLOB {
        cbData: e.len() as u32,
        pbData: e.as_ptr() as *mut u8,
    });
    let entropy_ptr = entropy_blob
        .as_ref()
        .map(|b| b as *const CRYPT_INTEGER_BLOB)
        .unwrap_or(ptr::null());

    let mut out_blob = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: ptr::null_mut(),
    };

    let ok = unsafe {
        CryptUnprotectData(
            &in_blob,
            ptr::null_mut(),
            entropy_ptr,
            ptr::null_mut(),
            ptr::null_mut(),
            CRYPTPROTECT_UI_FORBIDDEN,
            &mut out_blob,
        )
    };
    if ok == 0 || out_blob.pbData.is_null() {
        return Err("Windows DPAPI CryptUnprotectData failed".to_string());
    }

    let plain = unsafe {
        let slice = std::slice::from_raw_parts(out_blob.pbData, out_blob.cbData as usize);
        let copy = slice.to_vec();
        let _ = LocalFree(out_blob.pbData as _);
        copy
    };
    Ok(plain)
}

#[cfg(not(windows))]
pub fn protect(_plaintext: &[u8], _entropy: Option<&[u8]>) -> Result<Vec<u8>, String> {
    Err("Windows DPAPI is unavailable on non-Windows hosts".to_string())
}

#[cfg(not(windows))]
pub fn unprotect(_ciphertext: &[u8], _entropy: Option<&[u8]>) -> Result<Vec<u8>, String> {
    Err("Windows DPAPI is unavailable on non-Windows hosts".to_string())
}

/// Encrypts `plaintext` with DPAPI and writes it atomically (with AV lock retry) using the `GRDP1\0` envelope.
pub fn write_protected_file(
    path: &Path,
    plaintext: &[u8],
    entropy: Option<&[u8]>,
) -> Result<(), String> {
    let ct = protect(plaintext, entropy)?;
    let mut envelope = Vec::with_capacity(DPAPI_ENVELOPE_MAGIC.len() + ct.len());
    envelope.extend_from_slice(DPAPI_ENVELOPE_MAGIC);
    envelope.extend_from_slice(&ct);
    atomic_write_bytes(path, &envelope)
}

/// Reads and decrypts a `GRDP1\0`-enveloped DPAPI file. Fails closed on missing header or bad ciphertext.
pub fn read_protected_file(path: &Path, entropy: Option<&[u8]>) -> Result<Vec<u8>, String> {
    let raw = fs::read(path).map_err(|e| format!("Failed reading protected file: {}", e))?;
    if !raw.starts_with(DPAPI_ENVELOPE_MAGIC) {
        return Err("Protected file missing valid GRDP1 envelope header".to_string());
    }
    unprotect(&raw[DPAPI_ENVELOPE_MAGIC.len()..], entropy)
}

/// Checks whether a byte slice carries the DPAPI envelope magic header.
pub fn has_dpapi_envelope(bytes: &[u8]) -> bool {
    bytes.starts_with(DPAPI_ENVELOPE_MAGIC)
}

/// Persistent Ed25519 PC identity keypair stored via Windows DPAPI (`pc_identity.dpapi`).
#[derive(Clone)]
pub struct PcIdentity {
    seed: [u8; 32],
    public_key: [u8; 32],
}

impl PcIdentity {
    pub fn from_seed(seed: [u8; 32]) -> Self {
        let signing = SigningKey::from_bytes(&seed);
        let verifying: VerifyingKey = signing.verifying_key();
        Self {
            seed,
            public_key: verifying.to_bytes(),
        }
    }

    pub fn generate_ephemeral() -> Self {
        let mut seed = [0u8; 32];
        OsRng.fill_bytes(&mut seed);
        Self::from_seed(seed)
    }

    pub fn seed_bytes(&self) -> &[u8; 32] {
        &self.seed
    }

    pub fn public_key_bytes(&self) -> &[u8; 32] {
        &self.public_key
    }

    /// Lowercase RFC 4648 base32 (no padding) encoding of the 32-byte Ed25519 public key (`pc_node_id`).
    pub fn node_id_base32(&self) -> String {
        encode_base32_lower_nopad(&self.public_key)
    }

    /// 12-hex fingerprint suitable for zero-payload push notifications.
    pub fn fingerprint_12(&self) -> String {
        hex::encode(&self.public_key[..6])
    }
}

/// Moves an unreadable `.dpapi` file (e.g. copied from another PC/Windows user)
/// into `data/logs/dpapi_migrated_<ts>/` so configuration and chat history survive cleanly (`EC-104`).
pub fn archive_unreadable_dpapi_file(path: &Path) -> Result<PathBuf, String> {
    if !path.exists() {
        return Err("DPAPI file does not exist".to_string());
    }
    let ts = chrono::Utc::now().format("%Y%m%dT%H%M%SZ").to_string();
    let archive_dir = crate::config::logs_dir().join(format!("dpapi_migrated_{}", ts));
    fs::create_dir_all(&archive_dir)
        .map_err(|e| format!("Failed creating DPAPI archive dir: {}", e))?;
    let fname = path
        .file_name()
        .map(|n| n.to_string_lossy().to_string())
        .unwrap_or_else(|| "unknown.dpapi".to_string());
    let dest = archive_dir.join(fname);
    if fs::rename(path, &dest).is_err() {
        fs::copy(path, &dest)
            .map_err(|e| format!("Failed archiving unreadable DPAPI file: {}", e))?;
        let _ = fs::remove_file(path);
    }
    Ok(dest)
}

/// Portable PC identity loader: preserves `read_protected_file` fail-closed semantics while
/// recovering gracefully when the Portable folder is moved to another PC/Windows user (`EC-104`).
pub fn load_or_create_pc_identity_portable(path: &Path) -> Result<(PcIdentity, bool), String> {
    if path.is_file() {
        match read_protected_file(path, Some(ENTROPY_PC_IDENTITY)) {
            Ok(plain) if plain.len() == 32 => {
                let mut seed = [0u8; 32];
                seed.copy_from_slice(&plain);
                return Ok((PcIdentity::from_seed(seed), false));
            }
            _ => {
                let _ = archive_unreadable_dpapi_file(path);
                let id = PcIdentity::generate_ephemeral();
                write_protected_file(path, id.seed_bytes(), Some(ENTROPY_PC_IDENTITY))?;
                return Ok((id, true));
            }
        }
    }
    let id = PcIdentity::generate_ephemeral();
    write_protected_file(path, id.seed_bytes(), Some(ENTROPY_PC_IDENTITY))?;
    Ok((id, false))
}

/// Loads the PC Ed25519 identity from `path` (DPAPI-protected) or generates and saves a new one.
pub fn load_or_create_pc_identity_at(path: &Path) -> Result<PcIdentity, String> {
    if path.is_file() {
        let plain = read_protected_file(path, Some(ENTROPY_PC_IDENTITY))?;
        if plain.len() != 32 {
            return Err("Corrupted pc_identity.dpapi: expected 32-byte Ed25519 seed".to_string());
        }
        let mut seed = [0u8; 32];
        seed.copy_from_slice(&plain);
        return Ok(PcIdentity::from_seed(seed));
    }

    let id = PcIdentity::generate_ephemeral();
    write_protected_file(path, id.seed_bytes(), Some(ENTROPY_PC_IDENTITY))?;
    Ok(id)
}

/// RFC 4648 lowercase base32 encoder (no padding) for 32-byte Ed25519 public keys.
pub fn encode_base32_lower_nopad(data: &[u8]) -> String {
    const ALPHABET: &[u8; 32] = b"abcdefghijklmnopqrstuvwxyz234567";
    let mut out = String::with_capacity((data.len() * 8).div_ceil(5));
    let mut buffer: u32 = 0;
    let mut bits_left: u32 = 0;

    for &byte in data {
        buffer = (buffer << 8) | (byte as u32);
        bits_left += 8;
        while bits_left >= 5 {
            bits_left -= 5;
            let idx = ((buffer >> bits_left) & 0x1F) as usize;
            out.push(ALPHABET[idx] as char);
        }
    }
    if bits_left > 0 {
        let idx = ((buffer << (5 - bits_left)) & 0x1F) as usize;
        out.push(ALPHABET[idx] as char);
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_dpapi_roundtrip_and_tamper_fail_closed() {
        let secret = b"super-secret-ed25519-seed-material-2026";
        let ct = protect(secret, Some(ENTROPY_PC_IDENTITY)).expect("DPAPI protect");
        assert!(!ct.is_empty());
        // EC-69: Ciphertext must never contain plaintext secret bytes
        assert!(
            !ct.windows(secret.len()).any(|w| w == secret),
            "DPAPI ciphertext leaked plaintext bytes"
        );

        let pt = unprotect(&ct, Some(ENTROPY_PC_IDENTITY)).expect("DPAPI unprotect");
        assert_eq!(pt.as_slice(), secret);

        // Wrong entropy must fail closed
        assert!(unprotect(&ct, Some(ENTROPY_TOKEN_STORE)).is_err());

        // Tampered ciphertext must fail closed
        let mut tampered = ct.clone();
        let mid = tampered.len() / 2;
        tampered[mid] ^= 0xFF;
        assert!(unprotect(&tampered, Some(ENTROPY_PC_IDENTITY)).is_err());
    }

    #[test]
    fn test_dpapi_file_and_pc_identity_persistence() {
        let dir = std::env::temp_dir().join(format!(
            "gr_dpapi_test_{}_{}",
            std::process::id(),
            rand::random::<u32>()
        ));
        let id_path = dir.join("pc_identity.dpapi");
        let first = load_or_create_pc_identity_at(&id_path).expect("create identity");
        assert!(id_path.is_file());
        let raw = fs::read(&id_path).unwrap();
        assert!(has_dpapi_envelope(&raw));
        // Raw file must not contain raw seed bytes
        assert!(!raw.windows(32).any(|w| w == first.seed_bytes()));

        let second = load_or_create_pc_identity_at(&id_path).expect("reload identity");
        assert_eq!(first.public_key_bytes(), second.public_key_bytes());
        assert_eq!(first.node_id_base32(), second.node_id_base32());
        assert_eq!(first.node_id_base32().len(), 52);

        // Plaintext file without envelope must fail closed
        let bad_path = dir.join("bad.dpapi");
        fs::write(&bad_path, b"plaintext_not_dpapi").unwrap();
        assert!(read_protected_file(&bad_path, Some(ENTROPY_TOKEN_STORE)).is_err());

        let _ = fs::remove_dir_all(&dir);
    }
}
