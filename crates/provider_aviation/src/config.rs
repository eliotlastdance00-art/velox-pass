use velox_domain::model::money::CurrencyRates;

use crate::crypto::md5_hex;

pub const DEFAULT_TM_BASE_URL: &str = "https://turkmenistanairlines.tm";
pub const DEFAULT_COM_BASE_URL: &str = "https://turkmenistanairlines.com";
pub const DEFAULT_TR_BASE_URL: &str = "https://turkmenistanairlinestr.com";

const DEFAULT_API_LOGIN: &str = "android";
const DEFAULT_API_SECRET: &str = "HayG](bk3%6,rEdA";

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
            api_login: DEFAULT_API_LOGIN.to_string(),
            api_secret: DEFAULT_API_SECRET.to_string(),
            android_os: "14".to_string(),
            device_model: "Samsung/SM-S918B".to_string(),
            app_version: "v2.2.17".to_string(),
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
