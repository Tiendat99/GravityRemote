pub mod acp;
pub mod agy;
pub mod config;
pub mod conpty;
pub mod diagnostics;
pub mod dpapi;
pub mod error_scrub;
pub mod i18n;
pub mod network;
pub mod providers;
pub mod startup;
pub mod system_check;
pub mod updater;
pub mod win;

use serde::{Deserialize, Serialize};

pub const APP_VERSION: &str = env!("CARGO_PKG_VERSION");
pub const GITHUB_OWNER: &str = "Tiendat99";
pub const GITHUB_REPO: &str = "GravityRemote";
pub const GITHUB_RELEASES_LATEST_URL: &str =
    "https://api.github.com/repos/Tiendat99/GravityRemote/releases/latest";
pub const GITHUB_RELEASES_PAGE_URL: &str =
    "https://github.com/Tiendat99/GravityRemote/releases";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum CheckStatus {
    Pass,
    Warn,
    Fail,
    Skip,
}

impl CheckStatus {
    pub fn as_str(self) -> &'static str {
        match self {
            CheckStatus::Pass => "PASS",
            CheckStatus::Warn => "WARN",
            CheckStatus::Fail => "FAIL",
            CheckStatus::Skip => "SKIP",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CheckItem {
    pub id: String,
    pub name: String,
    pub status: CheckStatus,
    pub detail: String,
    pub duration_ms: u128,
}
