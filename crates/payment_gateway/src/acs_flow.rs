use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::ticket::{BankKind, PaymentOutcome};
use velox_domain::policy::validation::is_valid_otp_range;
use velox_infra_http::HttpSessionPool;

use crate::session_models::ProcessFormResponse;
use crate::three_ds::{
    acs_proxy_base, parse_acs_html_with_mode, rewrite_acs_proxy_url, AcsParsedPage,
};

pub(crate) async fn run_acs_challenge(
    pool: &HttpSessionPool,
    bank: BankKind,
    proxy_origin: &str,
    md_order: &str,
    acs_url: &str,
    is_proxied: bool,
    res: &ProcessFormResponse,
) -> Result<PaymentOutcome, DomainError> {
    let acs_origin = Url::parse(acs_url).ok().map(|u| {
        let port_suffix = u.port().map_or_else(String::new, |p| format!(":{p}"));
        format!(
            "{}://{}{}",
            u.scheme(),
            u.host_str().unwrap_or(""),
            port_suffix
        )
    });

    let (acs_action_rel, full_acs_url) = if is_proxied {
        let Some(proxy_rel) = rewrite_acs_proxy_url(bank, acs_url, acs_origin.as_deref()) else {
            return Ok(PaymentOutcome::AcsFallbackRequired {
                action_url: acs_url.to_string(),
            });
        };
        let full = format!("{proxy_origin}{proxy_rel}");
        (proxy_rel, full)
    } else {
        (acs_url.to_string(), acs_url.to_string())
    };

    let mut acs_init_params: Vec<(&str, &str)> = Vec::new();
    let pa_req_val = res.pa_req.as_deref().unwrap_or_default();
    let term_url_val = res.term_url.as_deref().unwrap_or_default();
    if let Some(ref creq) = res.c_req {
        acs_init_params.push(("CReq", creq.as_str()));
    } else {
        acs_init_params.push(("MD", md_order));
        acs_init_params.push(("PaReq", pa_req_val));
        acs_init_params.push(("TermUrl", term_url_val));
    }

    let html = pool
        .http()
        .post(&full_acs_url)
        .form(&acs_init_params)
        .send()
        .await
        .map_err(|e| DomainError::PaymentError(format!("ACS init failed: {e}")))?
        .text()
        .await
        .map_err(|e| DomainError::PaymentError(format!("ACS read failed: {e}")))?;

    match parse_acs_html_with_mode(
        bank,
        &acs_action_rel,
        acs_origin.as_deref(),
        &html,
        is_proxied,
    ) {
        AcsParsedPage::OtpChallenge { challenge } => {
            Ok(PaymentOutcome::AcsOtpRequired { challenge })
        }
        AcsParsedPage::AutoSubmit(auto_form) => {
            let next_url = if auto_form.action.starts_with("http") {
                auto_form.action.clone()
            } else {
                format!("{proxy_origin}{}", auto_form.action)
            };
            let html2 = pool
                .http()
                .post(&next_url)
                .form(&auto_form.inputs)
                .send()
                .await
                .map_err(|e| DomainError::PaymentError(format!("ACS step-2 failed: {e}")))?
                .text()
                .await
                .map_err(|e| DomainError::PaymentError(format!("ACS step-2 read failed: {e}")))?;
            match parse_acs_html_with_mode(
                bank,
                &auto_form.action,
                acs_origin.as_deref(),
                &html2,
                is_proxied,
            ) {
                AcsParsedPage::OtpChallenge { challenge } => {
                    Ok(PaymentOutcome::AcsOtpRequired { challenge })
                }
                _ => Ok(PaymentOutcome::AcsFallbackRequired {
                    action_url: acs_url.to_string(),
                }),
            }
        }
        // No form to drive: hand the customer the real bank page instead of
        // inventing a successful payment.
        AcsParsedPage::NoActionablePage { .. } => Ok(PaymentOutcome::AcsFallbackRequired {
            action_url: acs_url.to_string(),
        }),
    }
}

pub(crate) async fn post_acs_otp(
    pool: &HttpSessionPool,
    bank: BankKind,
    proxy_origin: &str,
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
        format!("{proxy_origin}{action_url}")
    };

    let resp = pool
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

    let acs_prefix = acs_proxy_base(bank);
    let left_acs_gateway = !final_url.contains(acs_prefix)
        && !final_url.to_lowercase().contains("acs")
        && !final_url.to_lowercase().contains("3ds");
    if left_acs_gateway && !html.to_lowercase().contains("<form") {
        // We left the ACS gateway and got a plain page. That page may be a
        // receipt, a decline notice, or an expired session — HTML alone cannot
        // tell. Return the URL and let `get_session_info` decide the truth.
        return Ok(PaymentOutcome::Redirected {
            target_url: final_url,
        });
    }

    let is_proxied = !action_url.starts_with("http");
    let acs_origin = Url::parse(action_url).ok().map(|u| {
        let port_suffix = u.port().map_or_else(String::new, |p| format!(":{p}"));
        format!(
            "{}://{}{}",
            u.scheme(),
            u.host_str().unwrap_or(""),
            port_suffix
        )
    });

    match parse_acs_html_with_mode(bank, action_url, acs_origin.as_deref(), &html, is_proxied) {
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
            let next_url = if auto_form.action.starts_with("http") {
                auto_form.action.clone()
            } else {
                format!("{proxy_origin}{}", auto_form.action)
            };
            let resp2 = pool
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
            let cb_proxied = !next_url.starts_with("http");
            // Bank callback pages have many shapes and none of them prove that
            // `orderStatus == 2`. Stay honest: ask the customer only when the
            // bank did not give us an OTP screen, and let the caller reconcile.
            match parse_acs_html_with_mode(
                bank,
                &auto_form.action,
                acs_origin.as_deref(),
                &callback_body,
                cb_proxied,
            ) {
                AcsParsedPage::OtpChallenge { challenge } => {
                    Ok(PaymentOutcome::AcsOtpRequired { challenge })
                }
                _ => Ok(PaymentOutcome::AcsFallbackRequired {
                    action_url: callback_url,
                }),
            }
        }
        AcsParsedPage::NoActionablePage { .. } => Ok(PaymentOutcome::AcsFallbackRequired {
            action_url: action_url.to_string(),
        }),
    }
}
