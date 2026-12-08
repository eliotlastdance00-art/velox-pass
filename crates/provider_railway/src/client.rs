use std::sync::{Arc, RwLock};
use std::time::Instant;

use reqwest::header::{HeaderMap, HeaderValue, ACCEPT, CONTENT_TYPE, ORIGIN, REFERER};
use serde::de::DeserializeOwned;
use serde::Serialize;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_infra_http::{parse_retry_after_header, HttpSessionPool, RequestPriority};

use crate::action_resolver::{extract_chunk_paths, parse_action_response, ActionRegistry};
use crate::models::{CheckoutPageData, SavedPassenger};
use crate::rsc_parser::{is_login_redirect, parse_checkout_payload};

pub const DEFAULT_RAILWAY_BASE_URL: &str = "https://railway.gov.tm";

fn is_auth_failure_status(status: reqwest::StatusCode) -> bool {
    status.as_u16() == 401 || status.as_u16() == 403
}

fn is_login_page_path(path: &str) -> bool {
    let clean = path.split('?').next().unwrap_or(path).trim_end_matches('/');
    clean == "/login" || clean.ends_with("/login")
}

fn action_priority(action_name: &str) -> RequestPriority {
    match action_name {
        "createBooking" | "requestOtp" | "verifyOtp" => RequestPriority::High,
        _ => RequestPriority::Normal,
    }
}

enum ActionOutcome<R> {
    Done(R),
    RetryNotFound,
}

/// Low-level HTTP / Next.js Server Action transport for `railway.gov.tm`.
pub struct RailwayClient {
    base_url: String,
    pool: Arc<HttpSessionPool>,
    actions: Arc<RwLock<ActionRegistry>>,
}

impl RailwayClient {
    pub fn new(base_url: Option<&str>, pool: Arc<HttpSessionPool>) -> Self {
        Self {
            base_url: base_url
                .unwrap_or(DEFAULT_RAILWAY_BASE_URL)
                .trim_end_matches('/')
                .to_string(),
            pool,
            actions: Arc::new(RwLock::new(ActionRegistry::with_defaults())),
        }
    }

    pub fn pool(&self) -> &Arc<HttpSessionPool> {
        &self.pool
    }

    pub fn locale_prefix(locale: Locale) -> &'static str {
        match locale {
            Locale::Tk => "",
            Locale::Ru => "/ru",
            Locale::En => "/en",
        }
    }

    pub fn localized_url(&self, locale: Locale, path: &str) -> String {
        let clean_path = if path.starts_with('/') {
            path.to_string()
        } else {
            format!("/{path}")
        };
        format!(
            "{}{}{}",
            self.base_url,
            Self::locale_prefix(locale),
            clean_path
        )
    }

    pub async fn get_text(
        &self,
        url: &str,
        priority: RequestPriority,
        rsc_headers: bool,
    ) -> Result<(String, String), DomainError> {
        self.pool.governor().acquire(priority).await?;
        let mut req = self.pool.http().get(url);
        if rsc_headers {
            req = req.header("RSC", "1").header(ACCEPT, "text/x-component");
        }
        let req_started = Instant::now();
        let resp = req
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("GET {url} failed: {e}")))?;
        self.pool
            .update_clock_offset_with_rtt(resp.headers(), req_started.elapsed());
        let retry_hdr = parse_retry_after_header(resp.headers());
        self.pool
            .governor()
            .note_latency(priority, req_started.elapsed());
        let status = resp.status();
        let final_url = resp.url().to_string();
        let body = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("read {url} failed: {e}")))?;

        if status.as_u16() == 429 {
            let wait_s = self
                .pool
                .governor()
                .record_rate_limited_for(priority, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        self.pool.governor().record_success_for(priority).await;
        Ok((final_url, body))
    }

    async fn refresh_actions_from_page(
        &self,
        locale: Locale,
        page_path: &str,
    ) -> Result<usize, DomainError> {
        let url = self.localized_url(locale, page_path);
        let (final_url, html) = self.get_text(&url, RequestPriority::Normal, false).await?;
        if !is_login_page_path(page_path) && is_login_redirect(&final_url, &html) {
            return Err(DomainError::SessionExpired);
        }
        let chunks = extract_chunk_paths(&html);
        let mut updated_total = 0;

        for chunk_path in chunks {
            let chunk_url = format!("{}{}", self.base_url, chunk_path);
            let js = match self
                .get_text(&chunk_url, RequestPriority::Normal, false)
                .await
            {
                Ok((_, body)) => body,
                Err(err @ DomainError::RateLimited { .. }) => return Err(err),
                Err(_) => continue,
            };
            if !js.contains("createServerReference") {
                continue;
            }
            if let Ok(mut reg) = self.actions.write() {
                updated_total += reg.ingest_js_chunk(&js);
            }
        }
        Ok(updated_total)
    }

    fn header_value(raw: &str) -> Result<HeaderValue, DomainError> {
        HeaderValue::from_str(raw).map_err(|e| DomainError::Protocol(e.to_string()))
    }

    fn build_action_headers(
        &self,
        referer_url: &str,
        action_id: &str,
    ) -> Result<HeaderMap, DomainError> {
        let mut headers = HeaderMap::new();
        headers.insert(ACCEPT, HeaderValue::from_static("text/x-component"));
        headers.insert(
            CONTENT_TYPE,
            HeaderValue::from_static("text/plain;charset=UTF-8"),
        );
        headers.insert(ORIGIN, Self::header_value(&self.base_url)?);
        headers.insert(REFERER, Self::header_value(referer_url)?);
        headers.insert("Next-Action", Self::header_value(action_id)?);
        Ok(headers)
    }

    async fn read_action_response<R: DeserializeOwned>(
        &self,
        page_path: &str,
        action_name: &str,
        priority: RequestPriority,
        allow_not_found_retry: bool,
        resp: reqwest::Response,
    ) -> Result<ActionOutcome<R>, DomainError> {
        let on_login_page = is_login_page_path(page_path);
        let retry_hdr = parse_retry_after_header(resp.headers());
        let final_url = resp.url().to_string();
        let redirect_target = resp
            .headers()
            .get("x-nextjs-redirect")
            .and_then(|v| v.to_str().ok())
            .map(str::to_string);
        let status = resp.status();

        if (!on_login_page && is_login_redirect(&final_url, ""))
            || redirect_target
                .as_deref()
                .is_some_and(|target| is_login_redirect(target, ""))
            || is_auth_failure_status(status)
        {
            return Err(DomainError::SessionExpired);
        }

        let not_found = resp
            .headers()
            .get("x-nextjs-action-not-found")
            .and_then(|v| v.to_str().ok())
            == Some("1");
        if not_found {
            return if allow_not_found_retry {
                Ok(ActionOutcome::RetryNotFound)
            } else {
                Err(DomainError::Protocol(format!(
                    "Next.js Server Action not found: {action_name}"
                )))
            };
        }

        let text = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("action read failed: {e}")))?;

        if !on_login_page && is_login_redirect(&final_url, &text) {
            return Err(DomainError::SessionExpired);
        }

        if status.as_u16() == 429 {
            let wait_s = self
                .pool
                .governor()
                .record_rate_limited_for(priority, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        if !status.is_success() {
            return Err(DomainError::Protocol(format!(
                "action {action_name} returned HTTP {status}"
            )));
        }

        match parse_action_response(&text) {
            Ok(parsed) => {
                self.pool.governor().record_success_for(priority).await;
                Ok(ActionOutcome::Done(parsed))
            }
            Err(DomainError::RateLimited { retry_after_sec }) => {
                let wait_s = self
                    .pool
                    .governor()
                    .record_rate_limited_for(priority, retry_after_sec.or(retry_hdr))
                    .await;
                Err(DomainError::RateLimited {
                    retry_after_sec: Some(wait_s),
                })
            }
            Err(other) => {
                self.pool.governor().record_success_for(priority).await;
                Err(other)
            }
        }
    }

    pub async fn call_server_action<P: Serialize + ?Sized, R: DeserializeOwned>(
        &self,
        locale: Locale,
        page_path: &str,
        action_name: &str,
        args: &P,
    ) -> Result<R, DomainError> {
        let payload = serde_json::to_string(args)
            .map_err(|e| DomainError::Protocol(format!("action args serialize failed: {e}")))?;
        let priority = action_priority(action_name);

        for attempt in 0..2 {
            self.pool.governor().acquire(priority).await?;
            let action_id = {
                let reg = self
                    .actions
                    .read()
                    .map_err(|_| DomainError::Protocol("action registry lock poisoned".into()))?;
                reg.get(action_name)?.to_string()
            };

            let url = self.localized_url(locale, page_path);
            let headers = self.build_action_headers(&url, &action_id)?;
            let req_started = Instant::now();
            let resp = self
                .pool
                .http()
                .post(&url)
                .headers(headers)
                .body(payload.clone())
                .send()
                .await
                .map_err(|e| DomainError::Protocol(format!("action POST failed: {e}")))?;

            self.pool
                .update_clock_offset_with_rtt(resp.headers(), req_started.elapsed());

            match self
                .read_action_response(page_path, action_name, priority, attempt == 0, resp)
                .await?
            {
                ActionOutcome::Done(parsed) => return Ok(parsed),
                ActionOutcome::RetryNotFound => {
                    match self.refresh_actions_from_page(locale, page_path).await {
                        Err(err @ DomainError::RateLimited { .. })
                        | Err(err @ DomainError::SessionExpired) => return Err(err),
                        Ok(_) | Err(_) => continue,
                    }
                }
            }
        }

        Err(DomainError::Protocol(format!(
            "Next.js Server Action not found: {action_name}"
        )))
    }

    pub async fn fetch_checkout(
        &self,
        checkout_path: &str,
        locale: Locale,
    ) -> Result<CheckoutPageData, DomainError> {
        let url = self.localized_url(locale, checkout_path);
        let (final_url, body) = self.get_text(&url, RequestPriority::Normal, false).await?;
        parse_checkout_payload(&final_url, &body)
    }

    pub async fn list_saved_passengers(
        &self,
        locale: Locale,
    ) -> Result<Vec<SavedPassenger>, DomainError> {
        let empty: [serde_json::Value; 0] = [];
        self.call_server_action(locale, "/me/passengers", "listPassengersAction", &empty)
            .await
    }

    pub async fn download_ticket_pdf(&self, pdf_url: &str) -> Result<Vec<u8>, DomainError> {
        let base = Url::parse(&self.base_url)
            .map_err(|e| DomainError::Protocol(format!("invalid base url: {e}")))?;
        let target = base
            .join(pdf_url.trim())
            .map_err(|e| DomainError::Protocol(format!("invalid pdf url: {e}")))?;
        if target.scheme() != "https" {
            return Err(DomainError::Protocol(
                "refusing non-HTTPS ticket PDF URL".into(),
            ));
        }
        let allowed_host = base.host_str().unwrap_or("railway.gov.tm");
        let target_host = target.host_str().unwrap_or("");
        if target_host != allowed_host && !target_host.ends_with(&format!(".{allowed_host}")) {
            return Err(DomainError::Protocol("refusing untrusted PDF host".into()));
        }

        self.pool.governor().acquire_polling().await?;
        let req_started = Instant::now();
        let resp = self
            .pool
            .http()
            .get(target.as_str())
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("pdf download failed: {e}")))?;
        self.pool
            .update_clock_offset_with_rtt(resp.headers(), req_started.elapsed());
        let retry_hdr = parse_retry_after_header(resp.headers());

        let final_url = resp.url().to_string();
        if is_login_redirect(&final_url, "") {
            return Err(DomainError::SessionExpired);
        }
        let status = resp.status();
        if status.as_u16() == 429 {
            let wait_s = self
                .pool
                .governor()
                .record_rate_limited_for(RequestPriority::Normal, retry_hdr)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        if !status.is_success() {
            if is_auth_failure_status(status) {
                return Err(DomainError::SessionExpired);
            }
            return Err(DomainError::Protocol(format!(
                "pdf download failed with HTTP {status}"
            )));
        }
        self.pool
            .governor()
            .record_success_for(RequestPriority::Normal)
            .await;

        let bytes = resp
            .bytes()
            .await
            .map_err(|e| DomainError::Protocol(format!("pdf read failed: {e}")))?;
        if bytes.is_empty() || bytes.len() > 20 * 1024 * 1024 {
            return Err(DomainError::Protocol("invalid ticket PDF size".into()));
        }
        Ok(bytes.to_vec())
    }
}
