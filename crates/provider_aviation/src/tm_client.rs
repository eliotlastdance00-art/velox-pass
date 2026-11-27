use std::collections::HashMap;
use std::sync::{Arc, RwLock};

use reqwest::header::{
    HeaderMap, HeaderValue, ACCEPT_LANGUAGE, AUTHORIZATION, CONTENT_TYPE, USER_AGENT,
};
use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::Value;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CaptchaChallenge, CaptchaKind, CaptchaPrompt, RejectCaptchaPrompt};
use velox_infra_http::{parse_retry_after_header, HttpSessionPool, RequestPriority};

use crate::error_mapper::map_tm_http_error;
use crate::models::{
    md5_hex, ApiAuthLoginRequest, ApiTokenEnvelope, AvailableDatesForm, CustomerLoginRequest,
    FlightSearchRequest, RawAirport, RawAvailableDate, RawAvailableDatesEnvelope, RawBank,
    RawCaptcha, RawCountry, RawFlightSearchData, RawFlightSearchEnvelope,
    RawOperationHistoryTicket, RawSummaryEnvelope, RawSummaryResult,
};

pub const DEFAULT_TM_BASE_URL: &str = "https://turkmenistanairlines.tm";
const DEFAULT_API_LOGIN: &str = "android";
const DEFAULT_API_SECRET: &str = "HayG](bk3%6,rEdA";
const MAX_CAPTCHA_ATTEMPTS: usize = 2;

#[derive(Debug, Clone)]
pub struct AviationConfig {
    pub base_url: String,
    pub api_login: String,
    pub api_secret: String,
    pub android_os: String,
    pub device_model: String,
    pub app_version: String,
    pub device_id: String,
}

impl Default for AviationConfig {
    fn default() -> Self {
        Self {
            base_url: DEFAULT_TM_BASE_URL.to_string(),
            api_login: DEFAULT_API_LOGIN.to_string(),
            api_secret: DEFAULT_API_SECRET.to_string(),
            android_os: "14".to_string(),
            device_model: "Samsung/SM-S918B".to_string(),
            app_version: "v2.2.17".to_string(),
            device_id: "velox-pass-android".to_string(),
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

#[derive(Debug, serde::Deserialize)]
struct DataEnvelope<T> {
    data: T,
}

enum RequestPayload<'a> {
    Empty,
    Json(&'a Value),
    Multipart { boundary: String, body: Vec<u8> },
}

/// Low-level HTTP client for `https://turkmenistanairlines.tm/api/v1/*`
/// faithfully matching `ApiAuthInterceptor` and `ApiUserAgentInterceptor`.
pub struct TmClient {
    config: AviationConfig,
    pool: Arc<HttpSessionPool>,
    captcha_prompt: Arc<dyn CaptchaPrompt>,
    api_token: RwLock<Option<String>>,
    customer_token: RwLock<Option<String>>,
    api_auth_lock: AsyncMutex<()>,
}

impl TmClient {
    pub fn new(
        config: AviationConfig,
        pool: Arc<HttpSessionPool>,
        captcha_prompt: Option<Arc<dyn CaptchaPrompt>>,
    ) -> Self {
        Self {
            config,
            pool,
            captcha_prompt: captcha_prompt.unwrap_or_else(|| Arc::new(RejectCaptchaPrompt)),
            api_token: RwLock::new(None),
            customer_token: RwLock::new(None),
            api_auth_lock: AsyncMutex::new(()),
        }
    }

    fn url(&self, path: &str) -> String {
        let base = self.config.base_url.trim_end_matches('/');
        let rel = path.trim_start_matches('/');
        format!("{base}/{rel}")
    }

    pub fn set_customer_token(&self, token: Option<String>) {
        if let Ok(mut guard) = self.customer_token.write() {
            *guard = token;
        }
    }

    pub fn customer_token(&self) -> Option<String> {
        self.customer_token.read().ok().and_then(|g| g.clone())
    }

    pub fn api_token(&self) -> Option<String> {
        self.api_token.read().ok().and_then(|g| g.clone())
    }

    pub fn set_api_token(&self, token: Option<String>) {
        if let Ok(mut guard) = self.api_token.write() {
            *guard = token;
        }
    }

    fn base_headers(
        &self,
        locale: Locale,
        api_token: Option<&str>,
        customer_token: Option<&str>,
        include_json_content_type: bool,
    ) -> Result<HeaderMap, DomainError> {
        let mut headers = HeaderMap::new();
        let ua = HeaderValue::from_str(&self.config.user_agent())
            .map_err(|e| DomainError::Protocol(format!("invalid user-agent header: {e}")))?;
        headers.insert(USER_AGENT, ua);

        let lang = HeaderValue::from_static(locale.as_code());
        headers.insert("X-Language", lang.clone());
        headers.insert(ACCEPT_LANGUAGE, lang);

        if include_json_content_type {
            headers.insert(CONTENT_TYPE, HeaderValue::from_static("application/json"));
        }

        if let Some(tok) = api_token {
            let val = HeaderValue::from_str(&format!("Bearer {tok}"))
                .map_err(|e| DomainError::Protocol(format!("invalid api bearer header: {e}")))?;
            headers.insert(AUTHORIZATION, val);
        }

        if let Some(ctok) = customer_token {
            let val = HeaderValue::from_str(&format!("Bearer {ctok}")).map_err(|e| {
                DomainError::Protocol(format!("invalid customer bearer header: {e}"))
            })?;
            headers.insert("X-Customer-Authorization", val);
        }

        Ok(headers)
    }

    /// Ensure an app-level `api_token` is present via `POST /api/v1/auth/login`
    /// without touching any customer phone credentials.
    pub async fn ensure_api_token(&self, locale: Locale) -> Result<String, DomainError> {
        if let Some(tok) = self.api_token() {
            return Ok(tok);
        }
        let _guard = self.api_auth_lock.lock().await;
        if let Some(tok) = self.api_token() {
            return Ok(tok);
        }
        self.login_api_token_locked(locale).await
    }

    async fn refresh_api_token(&self, locale: Locale) -> Result<String, DomainError> {
        let _guard = self.api_auth_lock.lock().await;
        if let Some(existing) = self.api_token() {
            self.pool.governor().acquire(RequestPriority::High).await?;
            let headers = self.base_headers(locale, Some(&existing), None, true)?;
            if let Ok(resp) = self
                .pool
                .http()
                .post(self.url("api/v1/refresh_api_token"))
                .headers(headers)
                .send()
                .await
            {
                if resp.status().is_success() {
                    if let Ok(text) = resp.text().await {
                        if let Ok(env) = serde_json::from_str::<ApiTokenEnvelope>(&text) {
                            if let Some(tok) = env.into_token() {
                                self.set_api_token(Some(tok.clone()));
                                return Ok(tok);
                            }
                        }
                    }
                }
            }
        }
        self.login_api_token_locked(locale).await
    }

    async fn login_api_token_locked(&self, locale: Locale) -> Result<String, DomainError> {
        self.pool.governor().acquire(RequestPriority::High).await?;
        let headers = self.base_headers(locale, None, None, true)?;
        let body = ApiAuthLoginRequest {
            login: &self.config.api_login,
            password: &self.config.api_secret,
        };
        let resp = self
            .pool
            .http()
            .post(self.url("api/v1/auth/login"))
            .headers(headers)
            .json(&body)
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("api auth login failed: {e}")))?;
        self.pool.update_clock_offset(resp.headers());
        let retry_hdr = parse_retry_after_header(resp.headers());
        let status = resp.status().as_u16();
        let text = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("api auth read failed: {e}")))?;
        if !(200..300).contains(&status) {
            if status == 429 || status == 450 {
                let wait_s = self.pool.governor().record_rate_limited(retry_hdr).await;
                return Err(DomainError::RateLimited {
                    retry_after_sec: Some(wait_s),
                });
            }
            return Err(map_tm_http_error(status, &text, retry_hdr));
        }

        let env: ApiTokenEnvelope = serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("api auth decode failed: {e}")))?;
        let tok = env
            .into_token()
            .ok_or_else(|| DomainError::Protocol("api auth response missing token".into()))?;
        self.set_api_token(Some(tok.clone()));
        Ok(tok)
    }

    async fn send_raw(
        &self,
        method: reqwest::Method,
        path: &str,
        locale: Locale,
        priority: RequestPriority,
        attach_customer: bool,
        payload: RequestPayload<'_>,
    ) -> Result<String, DomainError> {
        let mut api_tok = self.ensure_api_token(locale).await?;
        for attempt in 0..=1 {
            self.pool.governor().acquire(priority).await?;
            let cust_tok = if attach_customer {
                self.customer_token()
            } else {
                None
            };
            let is_multipart = matches!(payload, RequestPayload::Multipart { .. });
            let mut headers =
                self.base_headers(locale, Some(&api_tok), cust_tok.as_deref(), !is_multipart)?;
            let mut req = self.pool.http().request(method.clone(), self.url(path));
            req = match &payload {
                RequestPayload::Empty => req.headers(headers),
                RequestPayload::Json(v) => req.headers(headers).json(v),
                RequestPayload::Multipart { boundary, body } => {
                    let ct =
                        HeaderValue::from_str(&format!("multipart/form-data; boundary={boundary}"))
                            .map_err(|e| {
                                DomainError::Protocol(format!("invalid multipart header: {e}"))
                            })?;
                    headers.insert(CONTENT_TYPE, ct);
                    req.headers(headers).body(body.clone())
                }
            };

            let resp = req
                .send()
                .await
                .map_err(|e| DomainError::Protocol(format!("TM request {path} failed: {e}")))?;
            self.pool.update_clock_offset(resp.headers());
            let retry_hdr = parse_retry_after_header(resp.headers());
            let status = resp.status().as_u16();
            let text = resp
                .text()
                .await
                .map_err(|e| DomainError::Protocol(format!("TM response {path} failed: {e}")))?;

            if (200..300).contains(&status) {
                return Ok(text);
            }

            if status == 429 || status == 450 {
                let wait_s = self.pool.governor().record_rate_limited(retry_hdr).await;
                return Err(DomainError::RateLimited {
                    retry_after_sec: Some(wait_s),
                });
            }

            let mapped = map_tm_http_error(status, &text, retry_hdr);
            if mapped == DomainError::SessionExpired && attempt == 0 {
                // First try refreshing app api_token; if customer token is actually expired on a
                // customer-scoped endpoint, second attempt will propagate SessionExpired cleanly.
                if let Ok(new_tok) = self.refresh_api_token(locale).await {
                    api_tok = new_tok;
                    continue;
                }
            }
            return Err(mapped);
        }
        Err(DomainError::SessionExpired)
    }

    async fn get_json<T: DeserializeOwned>(
        &self,
        path: &str,
        locale: Locale,
        priority: RequestPriority,
        attach_customer: bool,
    ) -> Result<T, DomainError> {
        let text = self
            .send_raw(
                reqwest::Method::GET,
                path,
                locale,
                priority,
                attach_customer,
                RequestPayload::Empty,
            )
            .await?;
        serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("JSON decode error on {path}: {e}")))
    }

    async fn post_json<B: Serialize, T: DeserializeOwned>(
        &self,
        path: &str,
        body: &B,
        locale: Locale,
        priority: RequestPriority,
        attach_customer: bool,
    ) -> Result<T, DomainError> {
        let val = serde_json::to_value(body)
            .map_err(|e| DomainError::Protocol(format!("JSON encode error on {path}: {e}")))?;
        let text = self
            .send_raw(
                reqwest::Method::POST,
                path,
                locale,
                priority,
                attach_customer,
                RequestPayload::Json(&val),
            )
            .await?;
        serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("JSON decode error on {path}: {e}")))
    }

    pub async fn login_customer(
        &self,
        phone_with_prefix: &str,
        password: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let req = CustomerLoginRequest {
            phone: phone_with_prefix,
            password,
        };
        let env: ApiTokenEnvelope = self
            .post_json(
                "api/v1/customers/auth/login",
                &req,
                locale,
                RequestPriority::High,
                false,
            )
            .await?;
        let tok = env.into_token().ok_or(DomainError::SessionExpired)?;
        self.set_customer_token(Some(tok.clone()));
        Ok(tok)
    }

    pub async fn check_customer_info(&self, locale: Locale) -> Result<bool, DomainError> {
        if self.customer_token().is_none() {
            return Ok(false);
        }
        match self
            .send_raw(
                reqwest::Method::GET,
                "api/v1/customers/info",
                locale,
                RequestPriority::High,
                true,
                RequestPayload::Empty,
            )
            .await
        {
            Ok(_) => Ok(true),
            Err(DomainError::SessionExpired) => {
                self.set_customer_token(None);
                Ok(false)
            }
            Err(e) => Err(e),
        }
    }

    pub async fn fetch_internal_ports(
        &self,
        from_port: Option<&str>,
        locale: Locale,
    ) -> Result<Vec<RawAirport>, DomainError> {
        let path = match from_port.filter(|s| !s.trim().is_empty()) {
            Some(from) => format!(
                "api/v1/GetInternalPorts?from={}",
                from.trim().to_uppercase()
            ),
            None => "api/v1/GetInternalPorts".to_string(),
        };
        let env: DataEnvelope<Vec<RawAirport>> = self
            .get_json(&path, locale, RequestPriority::Normal, false)
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_countries(&self, locale: Locale) -> Result<Vec<RawCountry>, DomainError> {
        let env: DataEnvelope<Vec<RawCountry>> = self
            .get_json(
                "api/v1/getCountries",
                locale,
                RequestPriority::Normal,
                false,
            )
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_banks(&self, locale: Locale) -> Result<Vec<RawBank>, DomainError> {
        let env: DataEnvelope<Vec<RawBank>> = self
            .get_json("api/v1/GetBanks", locale, RequestPriority::Normal, false)
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_captcha(
        &self,
        kind: CaptchaKind,
        locale: Locale,
    ) -> Result<CaptchaChallenge, DomainError> {
        let path = match kind {
            CaptchaKind::Search => "api/v1/captcha/finding",
            CaptchaKind::Booking => "api/v1/captcha/booking",
        };
        let raw: RawCaptcha = self
            .get_json(path, locale, RequestPriority::High, false)
            .await?;
        let image_png_bytes = raw.decode_png()?;
        Ok(CaptchaChallenge {
            key: raw.key,
            image_png_bytes,
            kind,
        })
    }

    async fn solve_captcha_prompt(
        &self,
        kind: CaptchaKind,
        locale: Locale,
    ) -> Result<(String, String), DomainError> {
        let challenge = self.fetch_captcha(kind, locale).await?;
        let answer = self
            .captcha_prompt
            .solve_captcha(&challenge, locale)
            .await?;
        Ok((challenge.key, answer.trim().to_string()))
    }

    pub async fn fetch_available_dates(
        &self,
        mut form: AvailableDatesForm,
        locale: Locale,
    ) -> Result<HashMap<String, RawAvailableDate>, DomainError> {
        for attempt in 0..=MAX_CAPTCHA_ATTEMPTS {
            let boundary = "----VeloxPassBoundary7d91f2a";
            let body = form.to_multipart_body(boundary);
            match self
                .send_raw(
                    reqwest::Method::POST,
                    "api/v1/GetAirAvailabilityForMonth",
                    locale,
                    RequestPriority::Normal,
                    false,
                    RequestPayload::Multipart {
                        boundary: boundary.to_string(),
                        body,
                    },
                )
                .await
            {
                Ok(text) => {
                    let env: RawAvailableDatesEnvelope =
                        serde_json::from_str(&text).map_err(|e| {
                            DomainError::Protocol(format!("available dates decode error: {e}"))
                        })?;
                    return Ok(env.data.result.depart.available_dates);
                }
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Search, locale)
                        .await?;
                    form.key = key;
                    form.captcha_api = answer;
                }
                Err(e) => return Err(e),
            }
        }
        Err(DomainError::InvalidCaptcha)
    }

    /// Search domestic flights using **only `api_token`** (no customer phone required)
    /// and solve `CaptchaPrompt` if `isCaptcha` or HTTP `401`/`402` occurs.
    pub async fn search_flights(
        &self,
        mut req: FlightSearchRequest,
        locale: Locale,
    ) -> Result<RawFlightSearchData, DomainError> {
        for attempt in 0..=MAX_CAPTCHA_ATTEMPTS {
            let env: RawFlightSearchEnvelope = match self
                .post_json(
                    "api/v1/GetAirAvailability",
                    &req,
                    locale,
                    RequestPriority::Normal,
                    false,
                )
                .await
            {
                Ok(v) => v,
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Search, locale)
                        .await?;
                    req.key = key;
                    req.captcha_api = answer;
                    continue;
                }
                Err(e) => return Err(e),
            };

            if env.data.is_captcha {
                if attempt >= MAX_CAPTCHA_ATTEMPTS {
                    return Err(DomainError::InvalidCaptcha);
                }
                let (key, answer) = self
                    .solve_captcha_prompt(CaptchaKind::Search, locale)
                    .await?;
                req.key = key;
                req.captcha_api = answer;
                continue;
            }

            return Ok(env.data);
        }
        Err(DomainError::InvalidCaptcha)
    }

    pub async fn create_booking(
        &self,
        mut payload: Value,
        locale: Locale,
    ) -> Result<RawSummaryResult, DomainError> {
        for attempt in 0..=MAX_CAPTCHA_ATTEMPTS {
            match self
                .post_json::<Value, RawSummaryEnvelope>(
                    "api/v1/CreateBooking",
                    &payload,
                    locale,
                    RequestPriority::High,
                    true,
                )
                .await
            {
                Ok(env) => return Ok(env.data),
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Booking, locale)
                        .await?;
                    if let Some(obj) = payload.as_object_mut() {
                        obj.insert("key".into(), Value::String(key));
                        obj.insert("captcha_api".into(), Value::String(answer));
                    }
                }
                Err(e) => return Err(e),
            }
        }
        Err(DomainError::InvalidCaptcha)
    }

    pub async fn fetch_booking_list(
        &self,
        page: u32,
        limit: u32,
        locale: Locale,
    ) -> Result<Vec<RawOperationHistoryTicket>, DomainError> {
        if self.customer_token().is_none() {
            return Err(DomainError::SessionExpired);
        }
        let body = serde_json::json!({ "page": page, "limit": limit });
        let env: DataEnvelope<Vec<RawOperationHistoryTicket>> = self
            .post_json(
                "api/v1/customers/booking/list",
                &body,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(env.data)
    }
}
