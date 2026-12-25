pub mod antigravity;
pub mod claude;
pub mod codex;
pub mod custom;
pub mod registry;

use std::fmt;
use std::path::PathBuf;

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::acp::AcpConversationSummary;
use crate::agy::{ModelInfo, UsageResponse};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ProviderId {
    #[default]
    Antigravity,
    ClaudeCode,
    Codex,
}

impl ProviderId {
    pub const ALL: [ProviderId; 3] = [
        ProviderId::Antigravity,
        ProviderId::ClaudeCode,
        ProviderId::Codex,
    ];

    pub fn as_str(self) -> &'static str {
        match self {
            ProviderId::Antigravity => "antigravity",
            ProviderId::ClaudeCode => "claude_code",
            ProviderId::Codex => "codex",
        }
    }

    pub fn display_name(self) -> &'static str {
        match self {
            ProviderId::Antigravity => "Antigravity",
            ProviderId::ClaudeCode => "Claude Code",
            ProviderId::Codex => "OpenAI Codex",
        }
    }

    pub fn min_supported_version(self) -> &'static str {
        match self {
            ProviderId::Antigravity => "1.0.0",
            ProviderId::ClaudeCode => "1.0.0",
            ProviderId::Codex => "0.1.0",
        }
    }

    pub fn from_str_loose(raw: &str) -> Option<Self> {
        match raw.trim().to_ascii_lowercase().as_str() {
            "antigravity" | "agy" => Some(ProviderId::Antigravity),
            "claude_code" | "claude-code" | "claude" | "cld" => Some(ProviderId::ClaudeCode),
            "codex" | "openai_codex" | "openai-codex" | "cdx" => Some(ProviderId::Codex),
            _ => None,
        }
    }
}

impl fmt::Display for ProviderId {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(self.as_str())
    }
}

pub fn default_provider() -> ProviderId {
    ProviderId::Antigravity
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ProviderAuthState {
    Authenticated,
    Unauthenticated,
    #[default]
    Unknown,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ProviderAuthKind {
    OAuth,
    ApiKey,
    LocalSession,
    #[default]
    None,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
pub struct ProviderCapabilities {
    #[serde(default)]
    pub streaming_thoughts: bool,
    #[serde(default)]
    pub interactive_approval: bool,
    #[serde(default)]
    pub interactive_choice: bool,
    #[serde(default)]
    pub multimodal_images: bool,
    #[serde(default)]
    pub live_model_switch: bool,
    #[serde(default)]
    pub live_mode_switch: bool,
    #[serde(default)]
    pub reasoning_effort: bool,
    #[serde(default)]
    pub local_history_zero_spawn: bool,
    #[serde(default)]
    pub inline_diff: bool,
    #[serde(default)]
    pub modes: Vec<String>,
    #[serde(default)]
    pub efforts: Vec<String>,
    #[serde(default)]
    pub steer_lands: bool,
    #[serde(default)]
    pub steer_withdrawable: bool,
    #[serde(default)]
    pub asides: bool,
    #[serde(default)]
    pub rewind: bool,
    #[serde(default)]
    pub fork: bool,
    #[serde(default)]
    pub carry_to: bool,
    #[serde(default)]
    pub limits: bool,
    #[serde(default)]
    pub schedules: bool,
    #[serde(default)]
    pub idle_compact: bool,
    #[serde(default)]
    pub in_app_mcp: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProviderStatus {
    pub id: ProviderId,
    pub display_name: String,
    pub enabled: bool,
    pub installed: bool,
    #[serde(default)]
    pub executable: Option<String>,
    #[serde(default)]
    pub version: Option<String>,
    #[serde(default)]
    pub min_supported_version: String,
    #[serde(default)]
    pub version_ok: bool,
    #[serde(default)]
    pub auth_state: ProviderAuthState,
    #[serde(default)]
    pub auth_kind: ProviderAuthKind,
    #[serde(default)]
    pub auth_detail: String,
    #[serde(default)]
    pub capabilities: ProviderCapabilities,
    #[serde(default)]
    pub last_checked_at: String,
    #[serde(default)]
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ProviderConfigEntry {
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default)]
    pub executable: Option<String>,
    #[serde(default)]
    pub default_model: Option<String>,
    #[serde(default)]
    pub default_mode: Option<String>,
    #[serde(default)]
    pub default_effort: Option<String>,
    #[serde(default)]
    pub allow_danger_full_access: bool,
}

fn default_true() -> bool {
    true
}

impl Default for ProviderConfigEntry {
    fn default() -> Self {
        Self {
            enabled: true,
            executable: None,
            default_model: None,
            default_mode: None,
            default_effort: None,
            allow_danger_full_access: false,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq, Default)]
pub struct ProvidersConfig {
    #[serde(default)]
    pub antigravity: ProviderConfigEntry,
    #[serde(default)]
    pub claude_code: ProviderConfigEntry,
    #[serde(default)]
    pub codex: ProviderConfigEntry,
}

impl ProvidersConfig {
    pub fn get(&self, id: ProviderId) -> &ProviderConfigEntry {
        match id {
            ProviderId::Antigravity => &self.antigravity,
            ProviderId::ClaudeCode => &self.claude_code,
            ProviderId::Codex => &self.codex,
        }
    }

    pub fn get_mut(&mut self, id: ProviderId) -> &mut ProviderConfigEntry {
        match id {
            ProviderId::Antigravity => &mut self.antigravity,
            ProviderId::ClaudeCode => &mut self.claude_code,
            ProviderId::Codex => &mut self.codex,
        }
    }
}

/// Normalized runtime event emitted by any `ProviderDriver` (Antigravity, Claude Code, Codex).
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum ProviderEvent {
    SessionReady {
        provider_session_id: String,
    },
    TextDelta {
        text: String,
    },
    ThoughtDelta {
        text: String,
    },
    ToolCall {
        call_id: String,
        name: String,
        args: Value,
        status: String,
        kind: Option<String>,
        locations: Option<Value>,
        diff: Option<Value>,
        output_preview: Option<String>,
    },
    MediaBlock {
        media_id: String,
        url: String,
        mime_type: String,
        alt: String,
        role: String,
    },
    ResourceCard {
        uri: String,
        name: String,
        mime_type: String,
        preview_text: String,
    },
    PlanUpdated {
        steps: Value,
    },
    ChoicePrompt {
        call_id: String,
        questions: Value,
    },
    ApprovalRequired {
        request_id: String,
        title: String,
        detail: String,
        options: Value,
    },
    ContextUsage {
        used: u64,
        size: u64,
    },
    RateLimitsUpdated {
        provider: ProviderId,
        buckets: Value,
    },
    TurnComplete {
        finish_reason: String,
    },
    Error {
        message: String,
    },
    Exited {
        code: Option<i32>,
    },
}

#[derive(Debug, Clone)]
pub struct ProviderSessionConfig {
    pub provider: ProviderId,
    pub executable: String,
    pub cwd: PathBuf,
    pub model: String,
    pub mode: String,
    pub reasoning_effort: Option<String>,
    pub resume_session_id: Option<String>,
    pub app_data_dir: Option<String>,
}

/// Common synchronous/metadata contract implemented by each CLI provider driver.
/// Live bidirectional streaming session loops are wired into `SessionManager` per driver.
pub trait ProviderDriver: Send + Sync {
    fn id(&self) -> ProviderId;
    fn capabilities(&self) -> ProviderCapabilities;
    fn list_models(&self, executable: &str) -> Result<Vec<ModelInfo>, String>;
    fn fetch_usage(&self, executable: &str) -> Result<UsageResponse, String>;
    fn list_local_conversations(&self) -> Vec<AcpConversationSummary>;
}
