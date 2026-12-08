use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use reqwest::header::CONTENT_TYPE;
use serde::de::DeserializeOwned;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::ticket::{
    BankKind, BookingHold, CardCredentials, PaymentOutcome, PaymentSessionInfo,
};
use velox_domain::model::transport::Locale;
use velox_domain::policy::validation::is_valid_pan;
use velox_domain::ports::PaymentGateway;
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::acs_flow::{post_acs_otp, run_acs_challenge};
use crate::error_classifier::classify_bank_payment_error;
use crate::session_models::{
    json_value_as_code, trigger_threeds2_methods, PaymentSessionStatus, ProcessFormResponse,
    ThreeDs2UrlsResponse, MAESTRO_BIN_RE,
};
use crate::three_ds::paygw_proxy_base;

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

    fn resolve_rest_base(&self, checkout_url: &str) -> (String, bool) {
        let trimmed = checkout_url.trim();
        if !trimmed.is_empty() && !trimmed.contains("/paygw/") {
            if let Some(direct) = Self::try_direct_rest_base(trimmed) {
                return (direct, false);
            }
        }
        (
            format!("{}{}", self.proxy_origin, paygw_proxy_base(self.bank)),
            true,
        )
    }

    fn try_direct_rest_base(checkout_url: &str) -> Option<String> {
        let parsed = Url::parse(checkout_url).ok()?;
        let scheme = parsed.scheme();
        let host = parsed.host_str()?;
        if !Self::is_trusted_direct_host(scheme, host) {
            return None;
        }
        let origin = parsed.port().map_or_else(
            || format!("{scheme}://{host}"),
            |p| format!("{scheme}://{host}:{p}"),
        );
        let prefix = parsed
            .path()
            .find("/payment/rest")
            .map_or("", |idx| parsed.path()[..idx].trim_end_matches('/'));
        Some(format!("{origin}{prefix}/payment/rest"))
    }

    fn is_trusted_direct_host(scheme: &str, host: &str) -> bool {
        let lower = host.to_ascii_lowercase();
        let is_loopback = lower == "127.0.0.1" || lower == "localhost" || lower == "[::1]";
        if is_loopback {
            return scheme == "http" || scheme == "https";
        }
        if scheme != "https" {
            return false;
        }
        lower == "mpi.gov.tm"
            || lower.ends_with(".mpi.gov.tm")
            || lower == "railway.gov.tm"
            || lower == "turkmenistanairlines.tm"
            || lower.ends_with(".tm")
                && (lower.contains("bank")
                    || lower.contains("altyn")
                    || lower.contains("senagat")
                    || lower.contains("mpi"))
    }

    fn extract_order_id(checkout_url: &str) -> Option<String> {
        Url::parse(checkout_url).ok().and_then(|u| {
            u.query_pairs()
                .find(|(k, _)| {
                    k.eq_ignore_ascii_case("mdorder") || k.eq_ignore_ascii_case("orderid")
                })
                .map(|(_, v)| v.trim().to_string())
                .filter(|v| !v.is_empty())
        })
    }

    async fn post_paygw_form_at<T: DeserializeOwned>(
        &self,
        rest_base: &str,
        endpoint: &str,
        params: &[(&str, &str)],
    ) -> Result<T, DomainError> {
        self.pool.governor().acquire(RequestPriority::High).await?;
        let url = format!("{}/{}", rest_base.trim_end_matches('/'), endpoint);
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

    async fn fetch_session_status_at(
        &self,
        rest_base: &str,
        md_order: &str,
        locale: Locale,
    ) -> Result<PaymentSessionStatus, DomainError> {
        let status: PaymentSessionStatus = self
            .post_paygw_form_at(
                rest_base,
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

    async fn run_threeds2_if_needed_at(&self, rest_base: &str, md_order: &str) {
        if self.bank != BankKind::SenagatBank {
            return;
        }
        for _ in 0..4 {
            let Ok(res) = self
                .post_paygw_form_at::<ThreeDs2UrlsResponse>(
                    rest_base,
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
                trigger_threeds2_methods(&self.pool, &res).await;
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
        let extracted_order = hold
            .md_order
            .as_deref()
            .filter(|s| !s.is_empty())
            .map(ToOwned::to_owned)
            .or_else(|| Self::extract_order_id(&hold.checkout_url))
            .ok_or_else(|| DomainError::PaymentError("missing mdOrder on booking hold".into()))?;
        let md_order = extracted_order.as_str();
        let pan: String = card.pan.chars().filter(|c| c.is_ascii_digit()).collect();
        if !is_valid_pan(&pan) {
            return Err(DomainError::InvalidCard);
        }

        let (rest_base, is_proxied) = self.resolve_rest_base(&hold.checkout_url);
        let session = self
            .fetch_session_status_at(&rest_base, md_order, locale)
            .await?;
        // Already paid (e.g. crash-recovered task): idempotent, no second charge.
        if session.order_status == Some(2) {
            return Ok(PaymentOutcome::Completed);
        }
        // An intermediate redirect before any charge request means the customer
        // still has to finish on the bank page; it is not a payment.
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
                    .post_paygw_form_at(&rest_base, "isMaestroCard.do", &[("pan", &pan)])
                    .await
                    .unwrap_or(serde_json::Value::Null);
            }
        };
        let fee_fut = async {
            if session.fee_enabled.unwrap_or(false) {
                let _: serde_json::Value = self
                    .post_paygw_form_at(
                        &rest_base,
                        "getFee.do",
                        &[("mdOrder", md_order), ("pan", &pan)],
                    )
                    .await
                    .unwrap_or(serde_json::Value::Null);
            }
        };
        let threeds_fut = self.run_threeds2_if_needed_at(&rest_base, md_order);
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

        let res: ProcessFormResponse = self
            .post_paygw_form_at(&rest_base, "processform.do", &form_params)
            .await?;

        let res_code = json_value_as_code(res.error_code.as_ref());
        if let Some(ref err) = res.error {
            if !err.trim().is_empty() {
                return Err(classify_bank_payment_error(res_code.as_deref(), err));
            }
        }
        if let Some(code) = res_code {
            return Err(classify_bank_payment_error(
                Some(&code),
                res.info.as_deref().unwrap_or(""),
            ));
        }
        if let Some(ref redirect) = res.redirect {
            return Ok(PaymentOutcome::Redirected {
                target_url: redirect.clone(),
            });
        }

        let Some(ref acs_url) = res.acs_url else {
            if let Some(info_msg) = res.info.as_deref().filter(|s| !s.trim().is_empty()) {
                return Err(classify_bank_payment_error(None, info_msg));
            }
            return Err(DomainError::PaymentError(
                "bank returned neither redirect nor acsUrl".into(),
            ));
        };

        run_acs_challenge(
            &self.pool,
            self.bank,
            &self.proxy_origin,
            md_order,
            acs_url,
            is_proxied,
            &res,
        )
        .await
    }

    async fn submit_acs_otp(
        &self,
        action_url: &str,
        hidden_fields: &[(String, String)],
        otp_field_name: &str,
        otp_code: &str,
    ) -> Result<PaymentOutcome, DomainError> {
        post_acs_otp(
            &self.pool,
            self.bank,
            &self.proxy_origin,
            action_url,
            hidden_fields,
            otp_field_name,
            otp_code,
        )
        .await
    }

    async fn get_session_info(
        &self,
        md_order: &str,
        locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError> {
        let rest_base = format!("{}{}", self.proxy_origin, paygw_proxy_base(self.bank));
        let status = self
            .fetch_session_status_at(&rest_base, md_order, locale)
            .await?;
        let amount_dirham = status
            .amount
            .as_deref()
            .and_then(|s| s.replace(' ', "").parse::<f64>().ok())
            .map(|v| (v * 100.0).round() as u64);
        // `orderStatus == 2` is the bank's own confirmation. A `redirect` field
        // only means "open this next" (ACS/receipt) and must NEVER be treated as
        // proof of payment — that would mark an abandoned 3DS as a sold ticket.
        let is_paid = status.order_status == Some(2);
        Ok(PaymentSessionInfo {
            remaining_secs: status.remaining_secs,
            is_paid,
            redirect_url: if is_paid {
                None
            } else {
                status.redirect.filter(|u| !u.trim().is_empty())
            },
            amount_dirham,
        })
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn resolves_mpi_and_paygw_rest_bases_and_order_ids() {
        let pool = Arc::new(HttpSessionPool::new().unwrap());
        let gw = TurkmenBankGateway::new(BankKind::AltynAsyr, "https://railway.gov.tm", pool);

        let (mpi_base, mpi_proxied) =
            gw.resolve_rest_base("https://mpi.gov.tm/payment/merchants/tm/pay.html?mdOrder=abc-1");
        assert_eq!(mpi_base, "https://mpi.gov.tm/payment/rest");
        assert!(!mpi_proxied);

        let (local_base, local_proxied) =
            gw.resolve_rest_base("http://127.0.0.1:18443/payment/merchants/pay?orderId=ord-9");
        assert_eq!(local_base, "http://127.0.0.1:18443/payment/rest");
        assert!(!local_proxied);

        let (proxy_base, is_proxied) =
            gw.resolve_rest_base("https://railway.gov.tm/paygw/altyn/payment/pay.html");
        assert_eq!(proxy_base, "https://railway.gov.tm/paygw/altyn");
        assert!(is_proxied);

        assert_eq!(
            TurkmenBankGateway::extract_order_id("https://mpi.gov.tm/pay?orderId=ORD-42"),
            Some("ORD-42".into())
        );
        assert_eq!(
            TurkmenBankGateway::extract_order_id("https://mpi.gov.tm/pay?MDORDER=MD-77"),
            Some("MD-77".into())
        );

        let (untrusted_base, untrusted_proxied) =
            gw.resolve_rest_base("https://evil.example/payment/pay.html?mdOrder=x");
        assert_eq!(untrusted_base, "https://railway.gov.tm/paygw/altyn");
        assert!(untrusted_proxied);
    }
}
