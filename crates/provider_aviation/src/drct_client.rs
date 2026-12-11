use std::sync::Arc;

use reqwest::header::{HeaderMap, HeaderValue, ACCEPT, ACCEPT_LANGUAGE, CONTENT_TYPE};
use serde_json::Value;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::config::AviationConfig;
use crate::drct_models::{
    unwrap_drct_list, DrctAirport, DrctCalendarEntry, DrctOffer, DrctOrderRequest,
    DrctOrderResponse, DrctPriceInfo,
};

enum DrctGetError {
    NotFound(String),
    Domain(DomainError),
}

impl From<DrctGetError> for DomainError {
    fn from(e: DrctGetError) -> Self {
        match e {
            DrctGetError::NotFound(p) => Self::Protocol(format!("DRCT endpoint not found: {p}")),
            DrctGetError::Domain(d) => d,
        }
    }
}

/// Client for `https://turkmenistanairlines.com/` (Nuxt 3 + DRCT NDC JSON API).
pub struct DrctClient {
    config: AviationConfig,
    pool: Arc<HttpSessionPool>,
}

impl DrctClient {
    pub fn new(config: AviationConfig, pool: Arc<HttpSessionPool>) -> Self {
        Self { config, pool }
    }

    fn url(&self, path: &str) -> String {
        let base = self.config.com_base_url.trim_end_matches('/');
        let rel = path.trim_start_matches('/');
        format!("{base}/{rel}")
    }

    fn headers(&self, locale: Locale, is_json_post: bool) -> HeaderMap {
        let mut h = HeaderMap::new();
        h.insert(ACCEPT, HeaderValue::from_static("application/json"));
        h.insert(ACCEPT_LANGUAGE, HeaderValue::from_static(locale.as_code()));
        if is_json_post {
            h.insert(CONTENT_TYPE, HeaderValue::from_static("application/json"));
        }
        if let Some(csrf) = self
            .config
            .com_csrf_token
            .as_deref()
            .filter(|s| !s.trim().is_empty())
        {
            if let Ok(v) = HeaderValue::from_str(csrf.trim()) {
                h.insert("X-Csrf-Token", v);
            }
        }
        if let Some(recaptcha) = self
            .config
            .com_recaptcha_token
            .as_deref()
            .filter(|s| !s.trim().is_empty())
        {
            if let Ok(v) = HeaderValue::from_str(recaptcha.trim()) {
                h.insert("X-Recaptcha-Token", v);
            }
        }
        h
    }

    async fn get_json_value(&self, path: &str, locale: Locale) -> Result<Value, DrctGetError> {
        self.pool
            .governor()
            .acquire_polling()
            .await
            .map_err(DrctGetError::Domain)?;
        let resp = self
            .pool
            .http()
            .get(self.url(path))
            .headers(self.headers(locale, false))
            .send()
            .await
            .map_err(|e| {
                DrctGetError::Domain(DomainError::Protocol(format!("DRCT GET {path}: {e}")))
            })?;

        let status = resp.status();
        let text = resp.text().await.map_err(|e| {
            DrctGetError::Domain(DomainError::Protocol(format!("DRCT read {path}: {e}")))
        })?;

        if status.as_u16() == 429 {
            return Err(DrctGetError::Domain(DomainError::RateLimited {
                retry_after_sec: Some(30),
            }));
        }
        if status.as_u16() == 404 {
            return Err(DrctGetError::NotFound(path.to_string()));
        }
        if !status.is_success() {
            return Err(DrctGetError::Domain(DomainError::Protocol(format!(
                "DRCT HTTP {}: {}",
                status.as_u16(),
                text.chars().take(200).collect::<String>()
            ))));
        }
        serde_json::from_str(&text).map_err(|e| {
            DrctGetError::Domain(DomainError::Protocol(format!(
                "DRCT JSON decode ({path}): {e}"
            )))
        })
    }

    pub async fn fetch_airports(&self, locale: Locale) -> Result<Vec<DrctAirport>, DomainError> {
        let val = match self.get_json_value("api/airports", locale).await {
            Ok(v) => v,
            Err(DrctGetError::NotFound(_)) => {
                self.get_json_value("api/get-airports", locale).await?
            }
            Err(e) => return Err(e.into()),
        };
        let list = unwrap_drct_list(val);
        Ok(list
            .into_iter()
            .filter_map(|v| serde_json::from_value(v).ok())
            .collect())
    }

    pub async fn fetch_calendar(
        &self,
        from: &str,
        to: &str,
        locale: Locale,
    ) -> Result<Vec<DrctCalendarEntry>, DomainError> {
        let path = format!(
            "api/search/calendar?from={}&to={}",
            from.trim().to_uppercase(),
            to.trim().to_uppercase()
        );
        let val = self.get_json_value(&path, locale).await?;
        let list = unwrap_drct_list(val);
        Ok(list
            .into_iter()
            .filter_map(|v| serde_json::from_value(v).ok())
            .collect())
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn search_offers(
        &self,
        from: &str,
        to: &str,
        date_iso: &str,
        adults: usize,
        children: usize,
        infants: usize,
        locale: Locale,
    ) -> Result<Vec<DrctOffer>, DomainError> {
        let primary = format!(
            "api/search?from={}&to={}&date={}&adt={}&chd={}&inf={}",
            from.trim().to_uppercase(),
            to.trim().to_uppercase(),
            date_iso.trim(),
            adults.max(1),
            children,
            infants
        );
        let val = match self.get_json_value(&primary, locale).await {
            Ok(v) => v,
            Err(DrctGetError::NotFound(_)) => {
                let alt = format!(
                    "api/get-flights?from={}&to={}&date={}&adt={}&chd={}&inf={}",
                    from.trim().to_uppercase(),
                    to.trim().to_uppercase(),
                    date_iso.trim(),
                    adults.max(1),
                    children,
                    infants
                );
                self.get_json_value(&alt, locale).await?
            }
            Err(e) => return Err(e.into()),
        };
        let list = unwrap_drct_list(val);
        Ok(list
            .into_iter()
            .filter_map(|v| serde_json::from_value(v).ok())
            .collect())
    }

    pub async fn price_offer(
        &self,
        offer_id: &str,
        locale: Locale,
    ) -> Result<DrctPriceInfo, DomainError> {
        let path = format!("api/price?id={}", offer_id.trim());
        let val = self.get_json_value(&path, locale).await?;
        let target = val
            .get("payload")
            .or_else(|| val.get("data"))
            .unwrap_or(&val);
        serde_json::from_value(target.clone())
            .map_err(|e| DomainError::Protocol(format!("DRCT price decode: {e}")))
    }

    pub async fn create_order(
        &self,
        req: &DrctOrderRequest,
        locale: Locale,
    ) -> Result<DrctOrderResponse, DomainError> {
        self.pool.governor().acquire(RequestPriority::High).await?;
        let body = serde_json::to_value(req)
            .map_err(|e| DomainError::Protocol(format!("DRCT order serialize: {e}")))?;

        // Only the one documented route is attempted: `api/create-order` was a
        // guess, and guessing a booking path on a payment-bearing POST is not
        // acceptable (#149). If the route 404s, that is an honest protocol error.
        for path in ["api/order"] {
            let resp = self
                .pool
                .http()
                .post(self.url(path))
                .headers(self.headers(locale, true))
                .json(&body)
                .send()
                .await
                .map_err(|e| DomainError::Protocol(format!("DRCT POST {path}: {e}")))?;

            let status = resp.status();
            let text = resp
                .text()
                .await
                .map_err(|e| DomainError::Protocol(format!("DRCT read {path}: {e}")))?;

            if status.as_u16() == 404 && path == "api/order" {
                continue;
            }
            if status.as_u16() == 429 {
                return Err(DomainError::RateLimited {
                    retry_after_sec: Some(30),
                });
            }
            if !status.is_success() {
                return Err(DomainError::Protocol(format!(
                    "DRCT order HTTP {}: {}",
                    status.as_u16(),
                    text.chars().take(200).collect::<String>()
                )));
            }

            let val: Value = serde_json::from_str(&text)
                .map_err(|e| DomainError::Protocol(format!("DRCT order decode: {e}")))?;
            let inner = val
                .get("payload")
                .or_else(|| val.get("data"))
                .unwrap_or(&val);
            return serde_json::from_value(inner.clone())
                .map_err(|e| DomainError::Protocol(format!("DRCT order shape: {e}")));
        }

        Err(DomainError::Protocol(
            "DRCT order endpoint not found".into(),
        ))
    }
}
