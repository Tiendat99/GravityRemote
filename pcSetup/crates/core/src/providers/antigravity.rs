use crate::acp::{self, AcpConversationSummary};
use crate::agy::{self, ModelInfo, UsageResponse};
use crate::providers::{ProviderCapabilities, ProviderDriver, ProviderId};

pub struct AntigravityDriver;

impl AntigravityDriver {
    pub fn capabilities_static() -> ProviderCapabilities {
        ProviderCapabilities {
            streaming_thoughts: true,
            interactive_approval: true,
            interactive_choice: true,
            multimodal_images: true,
            live_model_switch: true,
            live_mode_switch: true,
            reasoning_effort: false,
            local_history_zero_spawn: true,
            inline_diff: true,
        }
    }
}

impl ProviderDriver for AntigravityDriver {
    fn id(&self) -> ProviderId {
        ProviderId::Antigravity
    }

    fn capabilities(&self) -> ProviderCapabilities {
        Self::capabilities_static()
    }

    fn list_models(&self, executable: &str) -> Result<Vec<ModelInfo>, String> {
        agy::fetch_models(executable)
    }

    fn fetch_usage(&self, executable: &str) -> Result<UsageResponse, String> {
        agy::fetch_usage(executable)
    }

    fn list_local_conversations(&self) -> Vec<AcpConversationSummary> {
        acp::list_local_acp_conversations()
    }
}
