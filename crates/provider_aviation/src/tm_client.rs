use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, RwLock};

use reqwest::header::{
    HeaderMap, HeaderValue, ACCEPT, ACCEPT_LANGUAGE, AUTHORIZATION, CONTENT_TYPE, USER_AGENT,
};
use serde::de::DeserializeOwned;
use serde::Serialize;
use serde_json::Value;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CaptchaPrompt, RejectCaptchaPrompt};
use velox_infra_http::{parse_retry_after_header, HttpSessionPool, RequestPriority};

use crate::config::AviationConfig;
use crate::error_mapper::map_tm_http_error_for_path;
use crate::models::{extract_auth_token_from_value, summarize_json_shape, ApiAuthLoginRequest};
use crate::tm_http::execute_tm_http;

pub(crate) enum RequestPayload<'a> {
    Empty,
    Json(&'a Value),
    Multipart { boundary: String, body: Vec<u8> },
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub(crate) enum CustomerAuth {
    /// Attach `X-Customer-Authorization` whenever a customer token is available.
    Optional,
    /// Require `X-Customer-Authorization` (fail with `SessionExpired` locally if missing).
    Required,
}

/// Low-level HTTP client for `https://turkmenistanairlines.tm/api/v1/*`
/// faithfully matching `ApiAuthInterceptor` and `ApiUserAgentInterceptor`.
/// A 5xx from `api/v1/refresh_api_token` means the route itself is broken on
/// this gateway (live: `500 Server Error`), so the client stops calling it and
/// re-logins instead (#150). A 401/403 is *not* dead — that means our token was
/// stale, which is exactly what the endpoint exists for.
fn refresh_is_dead(status: u16) -> bool {
    (500..=599).contains(&status)
}

pub struct TmClient {
    pub(crate) config: AviationConfig,
    pub(crate) pool: Arc<HttpSessionPool>,
    pub(crate) captcha_prompt: Arc<dyn CaptchaPrompt>,
    api_token: RwLock<Option<String>>,
    customer_token: RwLock<Option<String>>,
    last_diagnostic: RwLock<Option<String>>,
    api_auth_lock: AsyncMutex<()>,
    prefer_native_http: AtomicBool,
    /// Set once `api/v1/refresh_api_token` has answered 5xx: the endpoint is
    /// known dead on the live gateway, so stop paying a round-trip for it and
    /// re-login instead (#150).
    refresh_unsupported: AtomicBool,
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
            last_diagnostic: RwLock::new(None),
            api_auth_lock: AsyncMutex::new(()),
            prefer_native_http: AtomicBool::new(false),
            refresh_unsupported: AtomicBool::new(false),
        }
    }

    pub fn last_diagnostic(&self) -> Option<String> {
        self.last_diagnostic.read().ok().and_then(|g| g.clone())
    }

    pub(crate) fn record_diagnostic(&self, entry: impl Into<String>) {
        let clean: String = entry
            .into()
            .chars()
            .filter(|c| !c.is_control())
            .take(220)
            .collect();
        if clean.is_empty() {
            return;
        }
        if let Ok(mut guard) = self.last_diagnostic.write() {
            let next = match guard.as_deref() {
                Some(prev) if !prev.is_empty() => {
                    let prev_tail = prev.rsplit(" | ").next().unwrap_or(prev);
                    format!("{prev_tail} | {clean}")
                }
                _ => clean,
            };
            *guard = Some(next);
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
        headers.insert(ACCEPT, HeaderValue::from_static("application/json"));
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
            if self.refresh_unsupported.load(Ordering::Relaxed) {
                // The endpoint is dead on this gateway; re-login instead (#150).
                self.set_api_token(None);
                self.record_diagnostic("refresh_api_token->skipped(dead)");
                return self.login_api_token_locked(locale).await;
            }
            self.pool.governor().acquire(RequestPriority::High).await?;
            let headers = self.base_headers(locale, Some(&existing), None, true)?;
            if let Ok(out) = execute_tm_http(
                &self.pool,
                &self.prefer_native_http,
                reqwest::Method::POST,
                &self.url("api/v1/refresh_api_token"),
                "refresh_api_token",
                headers,
                &RequestPayload::Empty,
                |d| self.record_diagnostic(d),
            )
            .await
            {
                if (200..300).contains(&out.status) {
                    if let Ok(val) = serde_json::from_str::<Value>(&out.body) {
                        if let Ok(Some(tok)) = extract_auth_token_from_value(&val) {
                            self.set_api_token(Some(tok.clone()));
                            self.record_diagnostic("refresh_api_token->200");
                            return Ok(tok);
                        }
                    }
                } else {
                    self.record_diagnostic(format!("refresh_api_token->{}", out.status));
                    // A 5xx means the route itself is broken here; mark it dead so
                    // later refreshes cost nothing (#150).
                    if refresh_is_dead(out.status) {
                        self.refresh_unsupported.store(true, Ordering::Relaxed);
                    }
                }
            }
            self.set_api_token(None);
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
        let body_val = serde_json::to_value(&body)
            .map_err(|e| DomainError::Protocol(format!("api auth encode failed: {e}")))?;
        let out = execute_tm_http(
            &self.pool,
            &self.prefer_native_http,
            reqwest::Method::POST,
            &self.url("api/v1/auth/login"),
            "auth/login",
            headers,
            &RequestPayload::Json(&body_val),
            |d| self.record_diagnostic(d),
        )
        .await?;

        let retry_hdr = parse_retry_after_header(&out.headers);
        let status = out.status;
        let text = out.body;
        if !(200..300).contains(&status) {
            self.record_diagnostic(format!("auth/login->{status}({})", diag_snippet(&text)));
            if status == 429 || status == 450 {
                let wait_s = self
                    .pool
                    .governor()
                    .record_rate_limited_for(RequestPriority::High, retry_hdr)
                    .await;
                return Err(DomainError::RateLimited {
                    retry_after_sec: Some(wait_s),
                });
            }
            return Err(map_tm_http_error_for_path(
                "api/v1/auth/login",
                status,
                &text,
                retry_hdr,
            ));
        }

        self.pool
            .governor()
            .record_success_for(RequestPriority::High)
            .await;

        let val: Value = serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("api auth decode failed: {e}")))?;
        let shape = summarize_json_shape(&val);
        self.record_diagnostic(format!("auth/login->{status}({shape})"));
        let tok = extract_auth_token_from_value(&val)?
            .ok_or_else(|| DomainError::Protocol("api auth response missing token".into()))?;
        self.set_api_token(Some(tok.clone()));
        Ok(tok)
    }

    pub(crate) async fn post_json_raw_optional_api<B: Serialize>(
        &self,
        path: &str,
        body: &B,
        locale: Locale,
        priority: RequestPriority,
    ) -> Result<String, DomainError> {
        let val = serde_json::to_value(body)
            .map_err(|e| DomainError::Protocol(format!("JSON encode error on {path}: {e}")))?;
        let api_tok = self.ensure_api_token(locale).await?;
        let res = self
            .send_with_tokens(
                reqwest::Method::POST,
                path,
                locale,
                priority,
                Some(api_tok.as_str()),
                None,
                RequestPayload::Json(&val),
            )
            .await;
        match res {
            Ok(text) => Ok(text),
            Err(DomainError::SessionExpired) => {
                let refreshed = self.refresh_api_token(locale).await?;
                self.send_with_tokens(
                    reqwest::Method::POST,
                    path,
                    locale,
                    priority,
                    Some(refreshed.as_str()),
                    None,
                    RequestPayload::Json(&val),
                )
                .await
            }
            Err(e) => Err(e),
        }
    }

    #[allow(clippy::too_many_arguments)]
    async fn send_with_tokens(
        &self,
        method: reqwest::Method,
        path: &str,
        locale: Locale,
        priority: RequestPriority,
        api_tok: Option<&str>,
        cust_tok: Option<&str>,
        payload: RequestPayload<'_>,
    ) -> Result<String, DomainError> {
        self.pool.governor().acquire(priority).await?;
        let has_json_body = matches!(payload, RequestPayload::Json(_));
        let headers = self.base_headers(locale, api_tok, cust_tok, has_json_body)?;
        let out = execute_tm_http(
            &self.pool,
            &self.prefer_native_http,
            method,
            &self.url(path),
            path,
            headers,
            &payload,
            |d| self.record_diagnostic(d),
        )
        .await?;

        let retry_hdr = parse_retry_after_header(&out.headers);
        let status = out.status;
        let text = out.body;

        if (200..300).contains(&status) {
            self.pool.governor().record_success_for(priority).await;
            return Ok(text);
        }
        self.record_diagnostic(format!("{path}->{status}({})", diag_snippet(&text)));
        if status == 429 || status == 450 {
            let wait_s = self
                .pool
                .governor()
                .record_rate_limited_for(priority, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        let is_customer_login_330 = status == 330
            || text.to_ascii_lowercase().contains("you must login")
            || text.to_ascii_lowercase().contains("must login");
        let mapped = map_tm_http_error_for_path(path, status, &text, retry_hdr);
        if is_customer_login_330 {
            return Err(DomainError::SessionExpired);
        }
        Err(mapped)
    }

    pub(crate) async fn send_raw(
        &self,
        method: reqwest::Method,
        path: &str,
        locale: Locale,
        priority: RequestPriority,
        cust_auth: CustomerAuth,
        payload: RequestPayload<'_>,
    ) -> Result<String, DomainError> {
        let cust_tok = match cust_auth {
            CustomerAuth::Required => {
                let Some(tok) = self.customer_token() else {
                    return Err(DomainError::SessionExpired);
                };
                Some(tok)
            }
            CustomerAuth::Optional => self.customer_token(),
        };

        let mut api_tok = self.ensure_api_token(locale).await?;
        for attempt in 0..=1 {
            match self
                .send_with_tokens(
                    method.clone(),
                    path,
                    locale,
                    priority,
                    Some(&api_tok),
                    cust_tok.as_deref(),
                    match &payload {
                        RequestPayload::Empty => RequestPayload::Empty,
                        RequestPayload::Json(v) => RequestPayload::Json(v),
                        RequestPayload::Multipart { boundary, body } => RequestPayload::Multipart {
                            boundary: boundary.clone(),
                            body: body.clone(),
                        },
                    },
                )
                .await
            {
                Ok(text) => return Ok(text),
                Err(DomainError::SessionExpired) if attempt == 0 => {
                    let diag_is_330 = self.last_diagnostic().is_some_and(|d| d.contains("->330("));
                    if diag_is_330 {
                        if cust_tok.is_some() {
                            self.set_customer_token(None);
                        }
                        return Err(DomainError::SessionExpired);
                    }
                    if let Ok(new_tok) = self.refresh_api_token(locale).await {
                        api_tok = new_tok;
                        continue;
                    }
                    if cust_auth == CustomerAuth::Required {
                        self.set_customer_token(None);
                    } else {
                        self.set_api_token(None);
                    }
                    return Err(DomainError::SessionExpired);
                }
                Err(mapped) => {
                    if mapped == DomainError::SessionExpired {
                        let is_330 = self.last_diagnostic().is_some_and(|d| d.contains("->330("));
                        if cust_auth == CustomerAuth::Required || is_330 {
                            self.set_customer_token(None);
                        } else {
                            self.set_api_token(None);
                        }
                    }
                    return Err(mapped);
                }
            }
        }
        if cust_auth != CustomerAuth::Required {
            self.set_api_token(None);
        }
        Err(DomainError::SessionExpired)
    }

    pub(crate) async fn get_json<T: DeserializeOwned>(
        &self,
        path: &str,
        locale: Locale,
        priority: RequestPriority,
        cust_auth: CustomerAuth,
    ) -> Result<T, DomainError> {
        let text = self
            .send_raw(
                reqwest::Method::GET,
                path,
                locale,
                priority,
                cust_auth,
                RequestPayload::Empty,
            )
            .await?;
        serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("JSON decode error on {path}: {e}")))
    }

    pub(crate) async fn post_json<B: Serialize, T: DeserializeOwned>(
        &self,
        path: &str,
        body: &B,
        locale: Locale,
        priority: RequestPriority,
        cust_auth: CustomerAuth,
    ) -> Result<T, DomainError> {
        let val = serde_json::to_value(body)
            .map_err(|e| DomainError::Protocol(format!("JSON encode error on {path}: {e}")))?;
        let text = self
            .send_raw(
                reqwest::Method::POST,
                path,
                locale,
                priority,
                cust_auth,
                RequestPayload::Json(&val),
            )
            .await?;
        serde_json::from_str(&text)
            .map_err(|e| DomainError::Protocol(format!("JSON decode error on {path}: {e}")))
    }
}

fn diag_snippet(text: &str) -> String {
    if let Ok(val) = serde_json::from_str::<Value>(text) {
        return summarize_json_shape(&val);
    }
    text.replace(['<', '>'], " ")
        .split_whitespace()
        .collect::<Vec<_>>()
        .join(" ")
        .chars()
        .take(64)
        .collect()
}

#[cfg(test)]
mod refresh_policy_tests {
    use super::refresh_is_dead;

    /// The live gateway answers `500 Server Error` on this route.
    #[test]
    fn a_server_error_marks_the_refresh_route_dead() {
        assert!(refresh_is_dead(500));
        assert!(refresh_is_dead(503));
    }

    /// A rejected token is the route doing its job, so it must stay callable.
    #[test]
    fn a_token_rejection_keeps_the_route_alive() {
        assert!(!refresh_is_dead(401));
        assert!(!refresh_is_dead(403));
        assert!(!refresh_is_dead(200));
        assert!(!refresh_is_dead(429));
    }
}
