use std::sync::{Arc, RwLock};
use std::time::Instant;

use rand::Rng;
use reqwest::header::{ACCEPT, AUTHORIZATION, CONTENT_TYPE, USER_AGENT};
use reqwest::Method;
use serde::de::DeserializeOwned;
use serde::Serialize;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_infra_http::{parse_retry_after_header, HttpSessionPool, RateGovernor, RequestPriority};

use crate::error_mapper::map_railway_server_code;
use crate::mobile_models::{MobileApiEnvelope, MobileTokenPair};

pub const DEFAULT_RAILWAY_MOBILE_BASE_URL: &str = "https://api.railway.gov.tm/v2";
const APK_USER_AGENT: &str = "Turkmenistan Railways: 2.1.3";
const DEVICE_NAME: &str = "Android";
const DEVICE_PLATFORM: &str = "android";

pub type TokenPersistHook = Arc<dyn Fn(Option<&str>) + Send + Sync>;

/// Low-level REST JSON transport for `api.railway.gov.tm/v2/`.
pub struct RailwayMobileClient {
    base_url: Option<String>,
    pool: Arc<HttpSessionPool>,
    governor: RateGovernor,
    device_id: RwLock<String>,
    tokens: RwLock<Option<MobileTokenPair>>,
    pub(crate) refresh_lock: AsyncMutex<()>,
    on_tokens_changed: RwLock<Option<TokenPersistHook>>,
}

impl RailwayMobileClient {
    pub fn new(base_url: Option<&str>, pool: Arc<HttpSessionPool>) -> Self {
        let resolved = base_url.map(|u| u.trim_end_matches('/').to_string());
        Self {
            base_url: resolved,
            pool,
            governor: RateGovernor::new(),
            device_id: RwLock::new(random_hex_id(16)),
            tokens: RwLock::new(None),
            refresh_lock: AsyncMutex::new(()),
            on_tokens_changed: RwLock::new(None),
        }
    }

    pub fn is_configured(&self) -> bool {
        self.base_url.as_ref().is_some_and(|u| !u.is_empty())
    }

    pub fn cooldown_remaining_sec(&self) -> u64 {
        self.governor.cooldown_remaining_sec()
    }

    pub fn set_token_persist_hook(&self, hook: Option<TokenPersistHook>) {
        if let Ok(mut guard) = self.on_tokens_changed.write() {
            *guard = hook;
        }
    }

    pub fn has_tokens(&self) -> bool {
        self.is_configured()
            && self
                .tokens
                .read()
                .ok()
                .and_then(|g| g.as_ref().map(|t| !t.access_token.is_empty()))
                .unwrap_or(false)
    }

    pub fn export_tokens_json(&self) -> Result<Option<String>, DomainError> {
        let guard = self
            .tokens
            .read()
            .map_err(|_| DomainError::Internal("mobile tokens lock poisoned".into()))?;
        match guard.as_ref() {
            Some(pair) if !pair.access_token.is_empty() => serde_json::to_string(pair)
                .map(Some)
                .map_err(|e| DomainError::Internal(format!("serialize mobile tokens: {e}"))),
            _ => Ok(None),
        }
    }

    pub fn import_tokens_json(&self, raw: &str) -> Result<(), DomainError> {
        let pair: MobileTokenPair = serde_json::from_str(raw)
            .map_err(|e| DomainError::InvalidForm(format!("invalid mobile tokens json: {e}")))?;
        if !pair.device_id.trim().is_empty() {
            if let Ok(mut d) = self.device_id.write() {
                *d = pair.device_id.clone();
            }
        }
        self.store_tokens(Some(pair), false);
        Ok(())
    }

    pub fn clear_tokens(&self) {
        self.store_tokens(None, true);
    }

    pub(crate) fn store_tokens(&self, pair: Option<MobileTokenPair>, notify: bool) {
        let serialized = pair.as_ref().and_then(|p| serde_json::to_string(p).ok());
        if let Ok(mut guard) = self.tokens.write() {
            *guard = pair;
        }
        if notify {
            if let Ok(hook_guard) = self.on_tokens_changed.read() {
                if let Some(ref hook) = *hook_guard {
                    hook(serialized.as_deref());
                }
            }
        }
    }

    pub(crate) fn current_device_id(&self) -> String {
        self.device_id
            .read()
            .map(|g| g.clone())
            .unwrap_or_else(|_| "0000000000000000".to_string())
    }

    pub(crate) fn current_tokens(&self) -> Option<MobileTokenPair> {
        self.tokens.read().ok().and_then(|g| g.clone())
    }

    fn locale_header(locale: Locale) -> &'static str {
        match locale {
            Locale::Tk => "tk",
            Locale::Ru => "ru",
            Locale::En => "en",
        }
    }

    pub(crate) async fn send_json<B: Serialize + ?Sized, R: DeserializeOwned>(
        &self,
        method: Method,
        path: &str,
        body: Option<&B>,
        locale: Locale,
        priority: RequestPriority,
        requires_auth: bool,
    ) -> Result<R, DomainError> {
        let access_token = if requires_auth {
            let tok = self
                .current_tokens()
                .map(|t| t.access_token)
                .filter(|s| !s.is_empty())
                .ok_or(DomainError::SessionExpired)?;
            Some(tok)
        } else {
            None
        };

        let first = self
            .send_raw_json(
                method.clone(),
                path,
                body,
                locale,
                priority,
                access_token.as_deref(),
            )
            .await;

        match first {
            Err(DomainError::SessionExpired) if requires_auth => {
                let failed = access_token.unwrap_or_default();
                let refreshed = self.refresh_if_needed(&failed, locale).await?;
                self.send_raw_json(
                    method,
                    path,
                    body,
                    locale,
                    priority,
                    Some(&refreshed.access_token),
                )
                .await
            }
            other => other,
        }
    }

    pub(crate) async fn send_raw_json<B: Serialize + ?Sized, R: DeserializeOwned>(
        &self,
        method: Method,
        path: &str,
        body: Option<&B>,
        locale: Locale,
        priority: RequestPriority,
        bearer_token: Option<&str>,
    ) -> Result<R, DomainError> {
        let base = self.base_url.as_deref().ok_or_else(|| {
            DomainError::Protocol("railway mobile API base URL is disabled".to_string())
        })?;
        self.governor.acquire(priority).await?;
        let url = format!("{base}{path}");
        let mut req = self
            .pool
            .http()
            .request(method, &url)
            .header(ACCEPT, "application/json")
            .header(CONTENT_TYPE, "application/json")
            .header("Accept-Language", Self::locale_header(locale))
            .header("deviceName", DEVICE_NAME)
            .header("deviceId", self.current_device_id())
            .header("devicePlatform", DEVICE_PLATFORM)
            .header(USER_AGENT, APK_USER_AGENT);

        if let Some(tok) = bearer_token {
            req = req.header(AUTHORIZATION, format!("Bearer {tok}"));
        }
        if let Some(payload) = body {
            req = req.json(payload);
        }

        let req_started = Instant::now();
        let resp = req
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("Mobile API {path} failed: {e}")))?;
        self.pool
            .update_clock_offset_with_rtt(resp.headers(), req_started.elapsed());
        let retry_hdr = parse_retry_after_header(resp.headers());
        let status = resp.status();
        let text = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("Mobile API {path} read failed: {e}")))?;

        if status.as_u16() == 429 {
            let wait_s = self
                .governor
                .record_rate_limited_for(priority, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }

        if let Ok(env) = serde_json::from_str::<MobileApiEnvelope<R>>(&text) {
            if env.success {
                if let Some(data) = env.data {
                    self.governor.record_success_for(priority).await;
                    return Ok(data);
                }
            }
            if let Some(err) = env.error {
                let wait = err.retry_after.or(retry_hdr);
                let mapped = map_railway_server_code(&err.id, wait);
                if matches!(mapped, DomainError::RateLimited { .. }) {
                    let wait_s = self.governor.record_rate_limited_for(priority, wait).await;
                    return Err(DomainError::RateLimited {
                        retry_after_sec: Some(wait_s),
                    });
                }
                return Err(mapped);
            }
        }

        if status.as_u16() == 401 {
            return Err(DomainError::SessionExpired);
        }
        if status.as_u16() == 403 {
            let trimmed = text.trim_start();
            if trimmed.starts_with('{') || trimmed.starts_with('[') {
                return Err(DomainError::SessionExpired);
            }
            let wait_s = self
                .governor
                .record_rate_limited_for(priority, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        if !status.is_success() {
            return Err(DomainError::Protocol(format!(
                "Mobile API {path} HTTP {}: {}",
                status.as_u16(),
                text.chars().take(180).collect::<String>()
            )));
        }
        serde_json::from_str::<R>(&text)
            .map_err(|e| DomainError::Protocol(format!("Mobile API {path} decode failed: {e}")))
    }
}

fn random_hex_id(bytes_len: usize) -> String {
    let mut rng = rand::thread_rng();
    let mut out = String::with_capacity(bytes_len * 2);
    for _ in 0..bytes_len {
        let b: u8 = rng.gen();
        out.push_str(&format!("{b:02x}"));
    }
    out
}
