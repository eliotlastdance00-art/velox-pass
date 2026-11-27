use std::sync::{Arc, LazyLock};
use std::time::Duration;

use async_trait::async_trait;
use regex::Regex;
use reqwest::header::CONTENT_TYPE;
use serde::de::DeserializeOwned;
use serde::Deserialize;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::ticket::{
    BankKind, BookingHold, CardCredentials, PaymentOutcome, PaymentSessionInfo,
};
use velox_domain::model::transport::Locale;
use velox_domain::policy::validation::{is_valid_otp_range, is_valid_pan};
use velox_domain::ports::PaymentGateway;
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::error_classifier::classify_bank_payment_error;
use crate::three_ds::{
    acs_proxy_base, parse_acs_html, paygw_proxy_base, rewrite_acs_proxy_url, AcsParsedPage,
};

static MAESTRO_BIN_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"^(50|5[6-8]|6[0-9])").ok());

#[derive(Debug, Clone, Deserialize)]
struct PaymentSessionStatus {
    #[serde(default)]
    amount: Option<String>,
    #[serde(rename = "remainingSecs", default)]
    remaining_secs: Option<i64>,
    #[serde(rename = "orderStatus", default)]
    order_status: Option<i64>,
    #[serde(rename = "feeEnabled", default)]
    fee_enabled: Option<bool>,
    #[serde(rename = "errorCode", default)]
    error_code: Option<serde_json::Value>,
    #[serde(default)]
    error: Option<String>,
    #[serde(default)]
    redirect: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct ProcessFormResponse {
    #[serde(rename = "errorCode", default)]
    error_code: Option<serde_json::Value>,
    #[serde(default)]
    error: Option<String>,
    #[serde(default)]
    info: Option<String>,
    #[serde(default)]
    redirect: Option<String>,
    #[serde(rename = "acsUrl", default)]
    acs_url: Option<String>,
    #[serde(rename = "cReq", default)]
    c_req: Option<String>,
    #[serde(rename = "paReq", default)]
    pa_req: Option<String>,
    #[serde(rename = "termUrl", default)]
    term_url: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
struct ThreeDs2UrlsResponse {
    #[serde(default)]
    completed: Option<serde_json::Value>,
    #[serde(rename = "is3Ds2Eligible", default)]
    is_3ds2_eligible: Option<serde_json::Value>,
    #[serde(rename = "threeDSMethodURLServer", default)]
    three_ds_method_url_server: Option<String>,
    #[serde(rename = "threeDSMethodURL", default)]
    three_ds_method_url: Option<String>,
    #[serde(rename = "threeDSMethodDataPacked", default)]
    three_ds_method_data_packed: Option<String>,
}

fn json_value_as_code(v: Option<&serde_json::Value>) -> Option<String> {
    let val = v?;
    match val {
        serde_json::Value::String(s) => {
            let trimmed = s.trim();
            if trimmed.is_empty() || trimmed == "0" {
                None
            } else {
                Some(trimmed.to_string())
            }
        }
        serde_json::Value::Number(n) => {
            let s = n.to_string();
            if s == "0" {
                None
            } else {
                Some(s)
            }
        }
        _ => None,
    }
}

/// Payment gateway adapter supporting Turkmen RBS banks (`AltynAsyr` and `SenagatBank`).
pub struct TurkmenBankGateway {
    bank: BankKind,
    proxy_origin: String,
    pool: Arc<HttpSessionPool>,
}

impl TurkmenBankGateway {
    pub fn new(
        bank: BankKind,
        proxy_origin: impl Into<String>,
        pool: Arc<HttpSessionPool>,
    ) -> Self {
        Self {
            bank,
            proxy_origin: proxy_origin.into().trim_end_matches('/').to_string(),
            pool,
        }
    }

    async fn post_paygw_form<T: DeserializeOwned>(
        &self,
        endpoint: &str,
        params: &[(&str, &str)],
    ) -> Result<T, DomainError> {
        self.pool.governor().acquire(RequestPriority::High).await?;
        let url = format!(
            "{}{}/{}",
            self.proxy_origin,
            paygw_proxy_base(self.bank),
            endpoint
        );
        let resp = self
            .pool
            .http()
            .post(&url)
            .header(
                CONTENT_TYPE,
                "application/x-www-form-urlencoded; charset=UTF-8",
            )
            .form(params)
            .send()
            .await
            .map_err(|e| DomainError::PaymentError(format!("paygw {endpoint} failed: {e}")))?;

        let status = resp.status();
        let body = resp
            .text()
            .await
            .map_err(|e| DomainError::PaymentError(format!("paygw {endpoint} read failed: {e}")))?;

        if !status.is_success() {
            return Err(DomainError::PaymentError(format!(
                "paygw {endpoint} HTTP {}: {}",
                status.as_u16(),
                body.chars().take(160).collect::<String>()
            )));
        }

        serde_json::from_str::<T>(&body).map_err(|e| {
            DomainError::PaymentError(format!(
                "paygw {endpoint} JSON parse failed ({e}): {}",
                body.chars().take(160).collect::<String>()
            ))
        })
    }

    async fn fetch_session_status(
        &self,
        md_order: &str,
        locale: Locale,
    ) -> Result<PaymentSessionStatus, DomainError> {
        let status: PaymentSessionStatus = self
            .post_paygw_form(
                "getSessionStatus.do",
                &[
                    ("MDORDER", md_order),
                    ("language", locale.paygw_language()),
                    ("informRbsOnLoad", "true"),
                ],
            )
            .await?;
        let err_code = json_value_as_code(status.error_code.as_ref());
        if let Some(err) = &status.error {
            if !err.trim().is_empty() {
                return Err(classify_bank_payment_error(err_code.as_deref(), err));
            }
        }
        if let Some(code) = err_code {
            return Err(classify_bank_payment_error(Some(&code), ""));
        }
        Ok(status)
    }

    async fn run_threeds2_if_needed(&self, md_order: &str) {
        if self.bank != BankKind::AltynAsyr {
            return;
        }
        for _ in 0..4 {
            let Ok(res) = self
                .post_paygw_form::<ThreeDs2UrlsResponse>(
                    "threeds2/getUrls.do",
                    &[("mdOrder", md_order)],
                )
                .await
            else {
                return;
            };
            let completed = res
                .completed
                .as_ref()
                .is_none_or(|v| v == &serde_json::Value::Bool(true) || v.as_str() == Some("true"));
            if !completed {
                tokio::time::sleep(Duration::from_millis(150)).await;
                continue;
            }
            let eligible = res
                .is_3ds2_eligible
                .as_ref()
                .is_some_and(|v| v == &serde_json::Value::Bool(true) || v.as_str() == Some("true"));
            if eligible {
                let server_fut = async {
                    if let Some(ref server_url) = res.three_ds_method_url_server {
                        let _ = tokio::time::timeout(
                            Duration::from_millis(2500),
                            self.pool.http().post(server_url).send(),
                        )
                        .await;
                    }
                };
                let method_fut = async {
                    if let Some(ref method_url) = res.three_ds_method_url {
                        if method_url != "null" {
                            let packed = res.three_ds_method_data_packed.as_deref().unwrap_or("");
                            let _ = tokio::time::timeout(
                                Duration::from_millis(2500),
                                self.pool
                                    .http()
                                    .post(method_url)
                                    .form(&[("threeDSMethodData", packed)])
                                    .send(),
                            )
                            .await;
                        }
                    }
                };
                tokio::join!(server_fut, method_fut);
            }
            return;
        }
    }
}

#[async_trait]
impl PaymentGateway for TurkmenBankGateway {
    fn bank(&self) -> BankKind {
        self.bank
    }

    async fn submit_card_payment(
        &self,
        hold: &BookingHold,
        card: &CardCredentials,
        locale: Locale,
    ) -> Result<PaymentOutcome, DomainError> {
        let md_order = hold
            .md_order
            .as_deref()
            .filter(|s| !s.is_empty())
            .ok_or_else(|| DomainError::PaymentError("missing mdOrder on booking hold".into()))?;
        let pan: String = card.pan.chars().filter(|c| c.is_ascii_digit()).collect();
        if !is_valid_pan(&pan) {
            return Err(DomainError::InvalidCard);
        }

        let session = self.fetch_session_status(md_order, locale).await?;
        if session.order_status == Some(2) {
            return Ok(PaymentOutcome::Redirected {
                target_url: session.redirect.unwrap_or_default(),
            });
        }
        if let Some(redirect) = session.redirect {
            return Ok(PaymentOutcome::Redirected {
                target_url: redirect,
            });
        }
        if session.remaining_secs == Some(0) {
            return Err(DomainError::PaymentExpired);
        }

        let is_maestro = MAESTRO_BIN_RE.as_ref().is_some_and(|re| re.is_match(&pan));
        let maestro_fut = async {
            if self.bank == BankKind::AltynAsyr && is_maestro {
                let _: serde_json::Value = self
                    .post_paygw_form("isMaestroCard.do", &[("pan", &pan)])
                    .await
                    .unwrap_or(serde_json::Value::Null);
            }
        };
        let fee_fut = async {
            if session.fee_enabled.unwrap_or(false) {
                let _: serde_json::Value = self
                    .post_paygw_form("getFee.do", &[("mdOrder", md_order), ("pan", &pan)])
                    .await
                    .unwrap_or(serde_json::Value::Null);
            }
        };
        let threeds_fut = self.run_threeds2_if_needed(md_order);
        tokio::join!(maestro_fut, fee_fut, threeds_fut);

        let raw_y = card.expiry_year.trim();
        let year = if raw_y.len() == 2 {
            format!("20{raw_y}")
        } else {
            raw_y.to_string()
        };
        let month = format!("{:0>2}", card.expiry_month.trim());
        let expiry = format!("{year}{month}");
        let holder = card.cardholder.trim().to_uppercase();
        let lang = locale.paygw_language();
        let json_params = match self.bank {
            BankKind::AltynAsyr => "{}",
            BankKind::SenagatBank => r#"{"disableEmail":"true","disablePhone":"true"}"#,
        };

        let mut form_params = vec![
            ("MDORDER", md_order),
            ("$EXPIRY", expiry.as_str()),
            ("$PAN", pan.as_str()),
            ("MM", month.as_str()),
            ("YYYY", year.as_str()),
            ("TEXT", holder.as_str()),
            ("$CVC", card.cvc.trim()),
            ("language", lang),
            ("email", ""),
            ("bindingNotNeeded", "true"),
            ("jsonParams", json_params),
        ];
        if self.bank == BankKind::SenagatBank {
            form_params.push(("phone", ""));
            form_params.push(("postalCode", ""));
            form_params.push(("streetAddress", ""));
        }

        let res: ProcessFormResponse = self.post_paygw_form("processform.do", &form_params).await?;

        let res_code = json_value_as_code(res.error_code.as_ref());
        if let Some(err) = res.error {
            if !err.trim().is_empty() {
                return Err(classify_bank_payment_error(res_code.as_deref(), &err));
            }
        }
        if let Some(code) = res_code {
            return Err(classify_bank_payment_error(
                Some(&code),
                res.info.as_deref().unwrap_or(""),
            ));
        }
        if let Some(redirect) = res.redirect {
            return Ok(PaymentOutcome::Redirected {
                target_url: redirect,
            });
        }

        let Some(acs_url) = res.acs_url else {
            if let Some(info_msg) = res.info.as_deref().filter(|s| !s.trim().is_empty()) {
                return Err(classify_bank_payment_error(None, info_msg));
            }
            return Err(DomainError::PaymentError(
                "bank returned neither redirect nor acsUrl".into(),
            ));
        };

        let acs_origin = Url::parse(&acs_url)
            .ok()
            .map(|u| format!("{}://{}", u.scheme(), u.host_str().unwrap_or("")));

        let Some(proxy_rel) = rewrite_acs_proxy_url(self.bank, &acs_url, acs_origin.as_deref())
        else {
            return Ok(PaymentOutcome::AcsFallbackRequired {
                action_url: acs_url,
            });
        };

        let mut acs_init_params: Vec<(&str, &str)> = Vec::new();
        let c_req_val = res.c_req.clone();
        let pa_req_val = res.pa_req.clone().unwrap_or_default();
        let term_url_val = res.term_url.clone().unwrap_or_default();
        if let Some(ref creq) = c_req_val {
            acs_init_params.push(("CReq", creq.as_str()));
        } else {
            acs_init_params.push(("MD", md_order));
            acs_init_params.push(("PaReq", pa_req_val.as_str()));
            acs_init_params.push(("TermUrl", term_url_val.as_str()));
        }

        let full_proxy_url = format!("{}{}", self.proxy_origin, proxy_rel);
        let html = self
            .pool
            .http()
            .post(&full_proxy_url)
            .form(&acs_init_params)
            .send()
            .await
            .map_err(|e| DomainError::PaymentError(format!("ACS init failed: {e}")))?
            .text()
            .await
            .map_err(|e| DomainError::PaymentError(format!("ACS read failed: {e}")))?;

        match parse_acs_html(self.bank, &proxy_rel, acs_origin.as_deref(), &html) {
            AcsParsedPage::OtpChallenge { challenge } => {
                Ok(PaymentOutcome::AcsOtpRequired { challenge })
            }
            AcsParsedPage::AutoSubmit(auto_form) => {
                let next_url = format!("{}{}", self.proxy_origin, auto_form.action);
                let html2 = self
                    .pool
                    .http()
                    .post(&next_url)
                    .form(&auto_form.inputs)
                    .send()
                    .await
                    .map_err(|e| DomainError::PaymentError(format!("ACS step-2 failed: {e}")))?
                    .text()
                    .await
                    .map_err(|e| {
                        DomainError::PaymentError(format!("ACS step-2 read failed: {e}"))
                    })?;
                match parse_acs_html(self.bank, &auto_form.action, acs_origin.as_deref(), &html2) {
                    AcsParsedPage::OtpChallenge { challenge } => {
                        Ok(PaymentOutcome::AcsOtpRequired { challenge })
                    }
                    _ => Ok(PaymentOutcome::AcsFallbackRequired {
                        action_url: acs_url,
                    }),
                }
            }
            AcsParsedPage::Completed { html_or_redirect } => Ok(PaymentOutcome::Redirected {
                target_url: html_or_redirect,
            }),
        }
    }

    async fn submit_acs_otp(
        &self,
        action_url: &str,
        hidden_fields: &[(String, String)],
        otp_field_name: &str,
        otp_code: &str,
    ) -> Result<PaymentOutcome, DomainError> {
        let trimmed_otp = otp_code.trim();
        if !is_valid_otp_range(trimmed_otp, 4, 8) {
            return Err(DomainError::WrongOtp);
        }

        let mut body: Vec<(String, String)> = hidden_fields.to_vec();
        body.push((otp_field_name.to_string(), trimmed_otp.to_string()));

        let url = if action_url.starts_with("http") {
            action_url.to_string()
        } else {
            format!("{}{}", self.proxy_origin, action_url)
        };

        let resp = self
            .pool
            .http()
            .post(&url)
            .form(&body)
            .send()
            .await
            .map_err(|e| DomainError::PaymentError(format!("ACS OTP submit failed: {e}")))?;

        let final_url = resp.url().to_string();
        let html = resp
            .text()
            .await
            .map_err(|e| DomainError::PaymentError(format!("ACS OTP read failed: {e}")))?;

        let acs_prefix = acs_proxy_base(self.bank);
        let left_acs_gateway = !final_url.contains(acs_prefix)
            && !final_url.to_lowercase().contains("acs")
            && !final_url.to_lowercase().contains("3ds");
        if left_acs_gateway && !html.to_lowercase().contains("<form") {
            return Ok(PaymentOutcome::Completed);
        }

        match parse_acs_html(self.bank, action_url, None, &html) {
            AcsParsedPage::OtpChallenge { challenge } => {
                if let Some(ref err_msg) = challenge.error_message {
                    let lower = err_msg.to_lowercase();
                    if lower.contains("попыт")
                        || lower.contains("превыш")
                        || lower.contains("attempts")
                        || lower.contains("blocked")
                        || lower.contains("блокир")
                    {
                        return Err(DomainError::OtpAttemptsExceeded);
                    }
                }
                Ok(PaymentOutcome::AcsOtpRequired { challenge })
            }
            AcsParsedPage::AutoSubmit(auto_form) => {
                // Follow 1-hop post-OTP callback form (e.g. CRes/PaRes back to RBS finish.do).
                let next_url = if auto_form.action.starts_with("http") {
                    auto_form.action.clone()
                } else {
                    format!("{}{}", self.proxy_origin, auto_form.action)
                };
                let resp2 = self
                    .pool
                    .http()
                    .post(&next_url)
                    .form(&auto_form.inputs)
                    .send()
                    .await
                    .map_err(|e| {
                        DomainError::PaymentError(format!("ACS callback submit failed: {e}"))
                    })?;
                let callback_url = resp2.url().to_string();
                let callback_body = resp2.text().await.unwrap_or_default();
                if matches!(
                    parse_acs_html(self.bank, &auto_form.action, None, &callback_body),
                    AcsParsedPage::Completed { .. }
                ) {
                    Ok(PaymentOutcome::Completed)
                } else {
                    Ok(PaymentOutcome::AcsFallbackRequired {
                        action_url: callback_url,
                    })
                }
            }
            AcsParsedPage::Completed { html_or_redirect } => Ok(PaymentOutcome::Redirected {
                target_url: html_or_redirect,
            }),
        }
    }

    async fn get_session_info(
        &self,
        md_order: &str,
        locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError> {
        let status = self.fetch_session_status(md_order, locale).await?;
        let amount_dirham = status
            .amount
            .as_deref()
            .and_then(|s| s.replace(' ', "").parse::<f64>().ok())
            .map(|v| (v * 100.0).round() as u64);
        Ok(PaymentSessionInfo {
            remaining_secs: status.remaining_secs,
            is_paid: status.order_status == Some(2) || status.redirect.is_some(),
            amount_dirham,
        })
    }
}
