use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};

use crate::config::app_data_dir;

/// Protocol spoken by a user-registered custom CLI / BYOK provider (`data/custom_providers.json`).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum CustomProviderProtocol {
    #[default]
    AcpStdio,
    OpenaiProxy,
    AnthropicProxy,
}

/// Experimental schema-only spec loaded from `<data_dir>/custom_providers.json` (EC-130).
/// Validation and listing are active; dynamic runtime prompt execution is planned separately.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CustomProviderSpec {
    pub id: String,
    pub display_name: String,
    #[serde(default)]
    pub protocol: CustomProviderProtocol,
    #[serde(default)]
    pub executable: Option<String>,
    #[serde(default)]
    pub args: Vec<String>,
    #[serde(default)]
    pub base_url: Option<String>,
    #[serde(default)]
    pub default_model: Option<String>,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default)]
    pub notes: String,
}

fn default_true() -> bool {
    true
}

const RESERVED_IDS: &[&str] = &[
    "antigravity",
    "agy",
    "claude_code",
    "claude-code",
    "claude",
    "cld",
    "codex",
    "openai_codex",
    "openai-codex",
    "cdx",
];

pub fn default_custom_providers_path() -> PathBuf {
    app_data_dir().join("custom_providers.json")
}

fn is_allowed_base_url(raw: &str) -> bool {
    let trimmed = raw.trim().to_ascii_lowercase();
    if trimmed.starts_with("https://") {
        let rest = &trimmed["https://".len()..];
        let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
        return !authority.is_empty() && !authority.contains('@');
    }
    if let Some(rest) = trimmed.strip_prefix("http://") {
        let authority = rest.split(['/', '?', '#']).next().unwrap_or("");
        if authority.contains('@') {
            return false;
        }
        return matches!(authority, "127.0.0.1" | "localhost" | "[::1]")
            || authority.starts_with("127.0.0.1:")
            || authority.starts_with("localhost:")
            || authority.starts_with("[::1]:");
    }
    false
}

fn is_valid_custom_id(id: &str) -> bool {
    let t = id.trim().to_ascii_lowercase();
    if t.is_empty() || t.len() > 48 || RESERVED_IDS.contains(&t.as_str()) {
        return false;
    }
    t.bytes()
        .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_' || b == b'-')
}

/// Validates and filters custom provider specs (rejects reserved/invalid IDs, duplicates,
/// and non-HTTPS non-loopback proxy URLs to preserve zero-trust defaults).
pub fn validate_custom_providers(specs: Vec<CustomProviderSpec>) -> Vec<CustomProviderSpec> {
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for mut spec in specs {
        let norm_id = spec.id.trim().to_ascii_lowercase();
        if !is_valid_custom_id(&norm_id) || !seen.insert(norm_id.clone()) {
            continue;
        }
        if spec.display_name.trim().is_empty() {
            spec.display_name = norm_id.clone();
        }
        if let Some(ref url) = spec.base_url {
            if !url.trim().is_empty() && !is_allowed_base_url(url) {
                continue;
            }
        }
        spec.id = norm_id;
        out.push(spec);
    }
    out
}

/// Loads custom provider specs from JSON array (or `{"providers":[...]}`) file.
/// Missing or unreadable files safely return an empty list.
pub fn load_custom_providers_from(path: &Path) -> Vec<CustomProviderSpec> {
    let Ok(raw) = fs::read_to_string(path) else {
        return Vec::new();
    };
    let parsed: Result<Vec<CustomProviderSpec>, _> = serde_json::from_str(&raw).or_else(|_| {
        #[derive(Deserialize)]
        struct Wrapper {
            #[serde(default)]
            providers: Vec<CustomProviderSpec>,
        }
        serde_json::from_str::<Wrapper>(&raw).map(|w| w.providers)
    });
    match parsed {
        Ok(list) => validate_custom_providers(list),
        Err(_) => Vec::new(),
    }
}

pub fn load_custom_providers() -> Vec<CustomProviderSpec> {
    load_custom_providers_from(&default_custom_providers_path())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec130_custom_providers_registry_validation() {
        let tmp = std::env::temp_dir().join(format!("gr_custom_prov_{}", std::process::id()));
        let _ = fs::remove_dir_all(&tmp);
        fs::create_dir_all(&tmp).unwrap();
        let file = tmp.join("custom_providers.json");

        // Missing file returns empty list
        assert!(load_custom_providers_from(&file).is_empty());

        let json = r#"{
            "providers": [
                {
                    "id": "opencode",
                    "display_name": "OpenCode ACP",
                    "protocol": "acp_stdio",
                    "executable": "opencode.exe",
                    "args": ["acp", "--stdio"]
                },
                {
                    "id": "ollama_local",
                    "display_name": "Ollama Local",
                    "protocol": "openai_proxy",
                    "base_url": "http://127.0.0.1:11434/v1",
                    "default_model": "qwen2.5-coder:32b"
                },
                {
                    "id": "claude_code",
                    "display_name": "Reserved Override",
                    "protocol": "acp_stdio"
                },
                {
                    "id": "opencode",
                    "display_name": "Duplicate ID",
                    "protocol": "acp_stdio"
                },
                {
                    "id": "insecure_remote",
                    "display_name": "Insecure HTTP",
                    "protocol": "openai_proxy",
                    "base_url": "http://example.com/v1"
                },
                {
                    "id": "https_byok",
                    "display_name": "HTTPS BYOK",
                    "protocol": "anthropic_proxy",
                    "base_url": "https://api.example.com"
                }
            ]
        }"#;
        fs::write(&file, json).unwrap();

        let loaded = load_custom_providers_from(&file);
        assert_eq!(loaded.len(), 3);
        assert_eq!(loaded[0].id, "opencode");
        assert_eq!(loaded[0].protocol, CustomProviderProtocol::AcpStdio);
        assert_eq!(loaded[1].id, "ollama_local");
        assert_eq!(loaded[2].id, "https_byok");

        let _ = fs::remove_dir_all(&tmp);
    }
}
