use std::collections::HashMap;

use serde_json::Value;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CaptchaChallenge, CaptchaKind};
use velox_infra_http::RequestPriority;

use crate::error_mapper::map_tm_http_error_for_path;
use crate::models::{
    extract_auth_token_from_value, summarize_json_shape, AvailableDatesForm, CustomerLoginRequest,
    FlightSearchRequest, RawAirport, RawAvailableDate, RawAvailableDatesEnvelope, RawBank,
    RawCaptchaCapture, RawCountry, RawFlightSearchData, RawFlightSearchEnvelope,
    RawOperationHistoryTicket, RawSearchQuota, RawSummaryEnvelope, RawSummaryResult,
};
use crate::tm_client::{CustomerAuth, RequestPayload, TmClient};

const MAX_CAPTCHA_ATTEMPTS: usize = 2;

#[derive(Debug, serde::Deserialize)]
struct DataEnvelope<T> {
    data: T,
}

impl TmClient {
    pub async fn login_customer(
        &self,
        phone_with_prefix: &str,
        password: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let mut captcha_key = String::new();
        let mut captcha_api = String::new();

        for attempt in 0..=MAX_CAPTCHA_ATTEMPTS {
            let req = CustomerLoginRequest {
                phone: phone_with_prefix,
                password,
                key: &captcha_key,
                captcha_api: &captcha_api,
            };
            let res = self
                .post_json_raw_optional_api(
                    "api/v1/customers/auth/login",
                    &req,
                    locale,
                    RequestPriority::High,
                )
                .await;

            match res {
                Ok(text) => {
                    let val: Value = serde_json::from_str(&text).map_err(|e| {
                        DomainError::Protocol(format!("customer login decode error: {e}"))
                    })?;
                    match extract_auth_token_from_value(&val) {
                        Ok(Some(tok)) => {
                            self.set_customer_token(Some(tok.clone()));
                            return Ok(tok);
                        }
                        Ok(None) => {
                            let shape = summarize_json_shape(&val);
                            self.record_diagnostic(format!("customers/auth/login->200({shape})"));
                            let is_explicit_fail = val.get("success").and_then(Value::as_bool)
                                == Some(false)
                                || val.get("status").and_then(Value::as_bool) == Some(false);
                            if is_explicit_fail {
                                return Err(map_tm_http_error_for_path(
                                    "api/v1/customers/auth/login",
                                    401,
                                    &text,
                                    None,
                                ));
                            }
                            return Err(DomainError::Protocol(
                                "customer login response missing token".into(),
                            ));
                        }
                        Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                            let (key, answer) = self
                                .solve_captcha_prompt_with_budget(
                                    CaptchaKind::Search,
                                    locale,
                                    attempt,
                                    true,
                                )
                                .await?;
                            captcha_key = key;
                            captcha_api = answer;
                        }
                        Err(e) => return Err(e),
                    }
                }
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt_with_budget(
                            CaptchaKind::Search,
                            locale,
                            attempt,
                            true,
                        )
                        .await?;
                    captcha_key = key;
                    captcha_api = answer;
                }
                Err(e) => return Err(e),
            }
        }
        Err(DomainError::InvalidCaptcha)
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
                CustomerAuth::Required,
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

    /// Reads the per-customer search quota from `GET api/v1/customers/info`
    /// (`personSearch`). Returns `None` when there is no customer token or the
    /// body does not carry the field, so a shape change can never break login
    /// (#151).
    pub async fn fetch_search_quota(
        &self,
        locale: Locale,
    ) -> Result<Option<RawSearchQuota>, DomainError> {
        if self.customer_token().is_none() {
            return Ok(None);
        }
        let text = match self
            .send_raw(
                reqwest::Method::GET,
                "api/v1/customers/info",
                locale,
                RequestPriority::Normal,
                CustomerAuth::Required,
                RequestPayload::Empty,
            )
            .await
        {
            Ok(t) => t,
            Err(DomainError::SessionExpired) => {
                self.set_customer_token(None);
                return Ok(None);
            }
            Err(e) => return Err(e),
        };
        let Ok(val) = serde_json::from_str::<serde_json::Value>(&text) else {
            return Ok(None);
        };
        let node = val
            .get("data")
            .and_then(|d| d.get("personSearch"))
            .or_else(|| val.get("personSearch"));
        let Some(node) = node else {
            return Ok(None);
        };
        let quota: RawSearchQuota = serde_json::from_value(node.clone()).unwrap_or_default();
        Ok(if quota.is_empty() { None } else { Some(quota) })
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
            .get_json(
                &path,
                locale,
                RequestPriority::Normal,
                CustomerAuth::Optional,
            )
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_external_ports(
        &self,
        from_port: Option<&str>,
        locale: Locale,
    ) -> Result<Vec<RawAirport>, DomainError> {
        let path = match from_port.filter(|s| !s.trim().is_empty()) {
            Some(from) => format!(
                "api/v1/GetExternalPorts?from={}",
                from.trim().to_uppercase()
            ),
            None => "api/v1/GetExternalPorts".to_string(),
        };
        let env: DataEnvelope<Vec<RawAirport>> = self
            .get_json(
                &path,
                locale,
                RequestPriority::Normal,
                CustomerAuth::Optional,
            )
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_countries(&self, locale: Locale) -> Result<Vec<RawCountry>, DomainError> {
        let env: DataEnvelope<Vec<RawCountry>> = self
            .get_json(
                "api/v1/getCountries",
                locale,
                RequestPriority::Normal,
                CustomerAuth::Optional,
            )
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_banks(&self, locale: Locale) -> Result<Vec<RawBank>, DomainError> {
        let env: DataEnvelope<Vec<RawBank>> = self
            .get_json(
                "api/v1/GetBanks",
                locale,
                RequestPriority::Normal,
                CustomerAuth::Optional,
            )
            .await?;
        Ok(env.data)
    }

    pub async fn fetch_captcha_sample(
        &self,
        kind: CaptchaKind,
        locale: Locale,
    ) -> Result<RawCaptchaCapture, DomainError> {
        let path = match kind {
            CaptchaKind::Search => "api/v1/captcha/finding",
            CaptchaKind::Booking => "api/v1/captcha/booking",
        };
        let val: Value = self
            .get_json(
                path,
                locale,
                RequestPriority::Normal,
                CustomerAuth::Optional,
            )
            .await?;
        RawCaptchaCapture::from_json_value(&val)
    }

    pub async fn fetch_captcha(
        &self,
        kind: CaptchaKind,
        locale: Locale,
        attempt: u8,
    ) -> Result<CaptchaChallenge, DomainError> {
        let path = match kind {
            CaptchaKind::Search => "api/v1/captcha/finding",
            CaptchaKind::Booking => "api/v1/captcha/booking",
        };
        let val: Value = self
            .get_json(path, locale, RequestPriority::High, CustomerAuth::Optional)
            .await?;
        let cap = RawCaptchaCapture::from_json_value(&val)?;
        Ok(CaptchaChallenge {
            key: cap.key,
            image_png_bytes: cap.image_bytes,
            kind,
            attempt,
        })
    }

    async fn solve_captcha_prompt(
        &self,
        kind: CaptchaKind,
        locale: Locale,
        attempt: usize,
    ) -> Result<(String, String), DomainError> {
        self.solve_captcha_prompt_with_budget(kind, locale, attempt, false)
            .await
    }

    async fn solve_captcha_prompt_with_budget(
        &self,
        kind: CaptchaKind,
        locale: Locale,
        attempt: usize,
        account_sensitive: bool,
    ) -> Result<(String, String), DomainError> {
        let max_refreshes = local_captcha_refresh_limit(kind, attempt, account_sensitive);
        for refresh in 0..=max_refreshes {
            let effective_attempt = effective_attempt_for_refresh(attempt, refresh, max_refreshes);
            let challenge = self.fetch_captcha(kind, locale, effective_attempt).await?;
            match self.captcha_prompt.solve_captcha(&challenge, locale).await {
                Ok(answer) => {
                    let clean = answer.trim();
                    if !clean.is_empty() {
                        return Ok((challenge.key, clean.to_string()));
                    }
                    if refresh >= max_refreshes {
                        return Err(DomainError::InvalidCaptcha);
                    }
                }
                Err(DomainError::InvalidCaptcha) if refresh < max_refreshes => continue,
                Err(e) => return Err(e),
            }
        }
        Err(DomainError::InvalidCaptcha)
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
                    CustomerAuth::Optional,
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
                    if env.data.is_captcha {
                        if attempt >= MAX_CAPTCHA_ATTEMPTS {
                            return Err(DomainError::InvalidCaptcha);
                        }
                        let (key, answer) = self
                            .solve_captcha_prompt(CaptchaKind::Search, locale, attempt)
                            .await?;
                        form.key = key;
                        form.captcha_api = answer;
                        continue;
                    }
                    let dates = env
                        .data
                        .result
                        .map(|r| r.depart.available_dates)
                        .unwrap_or_default();
                    return Ok(dates);
                }
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Search, locale, attempt)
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
                    CustomerAuth::Optional,
                )
                .await
            {
                Ok(v) => v,
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Search, locale, attempt)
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
                    .solve_captcha_prompt(CaptchaKind::Search, locale, attempt)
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
                    CustomerAuth::Required,
                )
                .await
            {
                Ok(env) => return Ok(env.data),
                Err(DomainError::InvalidCaptcha) if attempt < MAX_CAPTCHA_ATTEMPTS => {
                    let (key, answer) = self
                        .solve_captcha_prompt(CaptchaKind::Booking, locale, attempt)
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
        let body = serde_json::json!({ "page": page, "limit": limit });
        let env: DataEnvelope<Vec<RawOperationHistoryTicket>> = self
            .post_json(
                "api/v1/customers/booking/list",
                &body,
                locale,
                RequestPriority::Normal,
                CustomerAuth::Required,
            )
            .await?;
        Ok(env.data)
    }
}

pub(crate) fn local_captcha_refresh_limit(
    kind: CaptchaKind,
    attempt: usize,
    account_sensitive: bool,
) -> usize {
    if attempt >= MAX_CAPTCHA_ATTEMPTS {
        return 0;
    }
    match (kind, account_sensitive) {
        (CaptchaKind::Booking, _) => 7,
        (CaptchaKind::Search, true) => 6,
        (CaptchaKind::Search, false) => 5,
    }
}

pub(crate) fn effective_attempt_for_refresh(
    attempt: usize,
    refresh: usize,
    max_refreshes: usize,
) -> u8 {
    if refresh == 0 {
        return attempt.min(usize::from(u8::MAX)) as u8;
    }
    if refresh < max_refreshes || max_refreshes < 2 {
        return 1;
    }
    2
}

#[cfg(test)]
mod tests {
    use super::{effective_attempt_for_refresh, local_captcha_refresh_limit};
    use velox_domain::ports::CaptchaKind;

    fn effective_captcha_attempt(attempt: usize, refresh: usize) -> u8 {
        effective_attempt_for_refresh(attempt, refresh, 1)
    }

    #[test]
    fn first_refresh_retries_auto_solver_before_manual_escalation() {
        assert_eq!(effective_captcha_attempt(0, 0), 0);
        assert_eq!(effective_captcha_attempt(0, 1), 1);
        assert_eq!(effective_captcha_attempt(1, 0), 1);
        assert_eq!(effective_captcha_attempt(1, 1), 1);
        assert_eq!(effective_captcha_attempt(2, 0), 2);
    }

    #[test]
    fn local_refresh_keeps_intermediate_fetches_below_manual_threshold() {
        let booking_limit = local_captcha_refresh_limit(CaptchaKind::Booking, 0, false);
        assert_eq!(booking_limit, 7);
        assert_eq!(effective_attempt_for_refresh(0, 0, booking_limit), 0);
        for refresh in 1..booking_limit {
            assert_eq!(effective_attempt_for_refresh(0, refresh, booking_limit), 1);
        }
        assert_eq!(
            effective_attempt_for_refresh(0, booking_limit, booking_limit),
            2
        );
    }

    #[test]
    fn account_sensitive_login_gets_stricter_local_refresh_budget_than_search() {
        let search_limit = local_captcha_refresh_limit(CaptchaKind::Search, 0, false);
        let login_limit = local_captcha_refresh_limit(CaptchaKind::Search, 0, true);
        let booking_limit = local_captcha_refresh_limit(CaptchaKind::Booking, 0, false);
        assert!(login_limit > search_limit);
        assert!(booking_limit >= login_limit);
        assert_eq!(
            local_captcha_refresh_limit(CaptchaKind::Booking, 2, false),
            0
        );
    }
}
