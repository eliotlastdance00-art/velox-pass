use velox_domain::model::money::CurrencyRates;

use crate::crypto::md5_hex;

pub const DEFAULT_TM_BASE_URL: &str = "https://turkmenistanairlines.tm";
pub const DEFAULT_COM_BASE_URL: &str = "https://turkmenistanairlines.com";
pub const DEFAULT_TR_BASE_URL: &str = "https://turkmenistanairlinestr.com";

/// Airline APK client identity. These are **not** user secrets: they are the
/// shared `ApiKeyHelper.android` values baked into every copy of
/// `turkmenistanairlines.tm`'s own Android app, so hiding them in a build
/// variable would add fragility without adding security (an APK cannot keep
/// a secret). What matters is that they live in exactly one place and can be
/// rotated in one line. See `docs/PAYMENT_TRUTH_DESIGN.md` §4.
pub const DEFAULT_API_LOGIN: &str = "android";
pub const DEFAULT_API_SECRET: &str = "HayG](bk3%6,rEdA";

/// Bump whenever the upstream APK key/version pair is refreshed. Surfaced in
/// diagnostics so a stale client is obvious ("api-key v1/v2.2.17").
pub const AIRLINE_CLIENT_API_KEY_VERSION: u32 = 1;
pub const AIRLINE_CLIENT_APP_VERSION: &str = "v2.2.17";

/// Optional runtime override so a rotated airline key never needs a code change
/// (and so power users / CI can point at a captured key without rebuilding).
fn env_or(default: &str, key: &str) -> String {
    std::env::var(key)
        .ok()
        .map(|v| v.trim().to_string())
        .filter(|v| !v.is_empty())
        .unwrap_or_else(|| default.to_string())
}

#[derive(Debug, Clone)]
pub struct AviationConfig {
    pub base_url: String,
    pub com_base_url: String,
    pub tr_base_url: String,
    pub api_login: String,
    pub api_secret: String,
    pub android_os: String,
    pub device_model: String,
    pub app_version: String,
    pub device_id: String,
    pub currency_rates: CurrencyRates,
    pub enable_com_fallback: bool,
    pub enable_tr_fallback: bool,
    pub com_csrf_token: Option<String>,
    pub com_recaptcha_token: Option<String>,
}

impl Default for AviationConfig {
    fn default() -> Self {
        Self {
            base_url: DEFAULT_TM_BASE_URL.to_string(),
            com_base_url: DEFAULT_COM_BASE_URL.to_string(),
            tr_base_url: DEFAULT_TR_BASE_URL.to_string(),
            api_login: env_or(DEFAULT_API_LOGIN, "VELOX_AIR_API_LOGIN"),
            api_secret: env_or(DEFAULT_API_SECRET, "VELOX_AIR_API_SECRET"),
            android_os: "14".to_string(),
            device_model: "Samsung/SM-S918B".to_string(),
            app_version: env_or(AIRLINE_CLIENT_APP_VERSION, "VELOX_AIR_APP_VERSION"),
            device_id: "velox-pass-android".to_string(),
            currency_rates: CurrencyRates::default(),
            enable_com_fallback: true,
            enable_tr_fallback: true,
            com_csrf_token: None,
            com_recaptcha_token: None,
        }
    }
}

impl AviationConfig {
    pub fn user_agent(&self) -> String {
        let digest = md5_hex(self.device_id.as_bytes());
        format!(
            "Android/{};{};{};{}",
            self.android_os, self.device_model, self.app_version, digest
        )
    }
}
