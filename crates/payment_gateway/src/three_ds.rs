use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;

use regex::Regex;
use scraper::{Html, Selector};
use url::Url;
use velox_domain::model::ticket::{AcsChallenge, BankKind};

static MASKED_PHONE_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"\d{2,}[\d*]*\*{1,}[\d*]*\d{2,}").ok());
static OTP_NAME_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"(?i)(pwd|password|otp|code)").ok());
static IGNORE_INPUT_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"(?i)(cancel|dummy)").ok());
static IGNORE_SUBMIT_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"(?i)(cancel|dummy|resend|send)").ok());

pub fn acs_proxy_base(bank: BankKind) -> &'static str {
    match bank {
        BankKind::AltynAsyr => "/paygw/altyn-acs",
        BankKind::SenagatBank => "/paygw/senagat-acs",
    }
}

pub fn paygw_proxy_base(bank: BankKind) -> &'static str {
    match bank {
        BankKind::AltynAsyr => "/paygw/altyn",
        BankKind::SenagatBank => "/paygw/senagat",
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AcsAutoSubmitForm {
    pub action: String,
    pub inputs: HashMap<String, String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum AcsParsedPage {
    OtpChallenge {
        challenge: AcsChallenge,
    },
    AutoSubmit(AcsAutoSubmitForm),
    /// The challenge HTML contains **no** form (`authForm`) and no ACS submit
    /// action, so there is no way to drive it programmatically. This is NOT a
    /// completed payment: the customer still has to finish on the bank page.
    /// Renamed from `Completed` because the old name caused the application
    /// layer to mark such tasks as bought tickets (see docs/CODE_REVIEW §3.1).
    NoActionablePage {
        html: String,
    },
}

/// Rewrite bank `acsUrl` (or form `action`) through the payment proxy (`/paygw/{bank}-acs`).
pub fn rewrite_acs_proxy_url(
    bank: BankKind,
    target_url: &str,
    acs_origin: Option<&str>,
) -> Option<String> {
    let parsed = match Url::parse(target_url) {
        Ok(u) => u,
        Err(_) => {
            let base = acs_origin?;
            Url::parse(base).ok()?.join(target_url).ok()?
        }
    };
    let mut out = format!("{}{}", acs_proxy_base(bank), parsed.path());
    if let Some(q) = parsed.query() {
        out.push('?');
        out.push_str(q);
    }
    Some(out)
}

fn matches_regex(re_opt: &Option<Regex>, input: &str) -> bool {
    re_opt.as_ref().is_some_and(|re| re.is_match(input))
}

/// Resolve an ACS `<form action="...">` either through the Railway proxy or directly.
pub fn resolve_acs_form_action(
    bank: BankKind,
    raw_action: Option<&str>,
    fallback_url: &str,
    acs_origin: Option<&str>,
    is_proxied: bool,
) -> String {
    if is_proxied {
        return raw_action
            .and_then(|a| rewrite_acs_proxy_url(bank, a, acs_origin))
            .unwrap_or_else(|| fallback_url.to_string());
    }
    let Some(action) = raw_action.map(str::trim).filter(|a| !a.is_empty()) else {
        return fallback_url.to_string();
    };
    if action.starts_with("http://") || action.starts_with("https://") {
        return action.to_string();
    }
    let base = acs_origin.unwrap_or(fallback_url);
    Url::parse(base)
        .ok()
        .and_then(|u| u.join(action).ok())
        .map_or_else(|| fallback_url.to_string(), |u| u.to_string())
}

pub fn parse_acs_html(
    bank: BankKind,
    proxy_url_used: &str,
    acs_origin: Option<&str>,
    html_str: &str,
) -> AcsParsedPage {
    parse_acs_html_with_mode(bank, proxy_url_used, acs_origin, html_str, true)
}

pub fn parse_acs_html_with_mode(
    bank: BankKind,
    url_used: &str,
    acs_origin: Option<&str>,
    html_str: &str,
    is_proxied: bool,
) -> AcsParsedPage {
    let doc = Html::parse_document(html_str);
    let (Ok(form_sel), Ok(input_sel)) = (Selector::parse("form"), Selector::parse("input")) else {
        return AcsParsedPage::NoActionablePage {
            html: html_str.to_string(),
        };
    };

    let all_forms: Vec<_> = doc.select(&form_sel).collect();
    let auth_form = all_forms
        .iter()
        .find(|f| f.value().id() == Some("authForm"))
        .or_else(|| {
            all_forms
                .iter()
                .find(|f| f.value().id() != Some("cancelForm"))
        });

    let Some(form) = auth_form else {
        return AcsParsedPage::NoActionablePage {
            html: html_str.to_string(),
        };
    };

    let resolved_action = resolve_acs_form_action(
        bank,
        form.value().attr("action"),
        url_used,
        acs_origin,
        is_proxied,
    );

    let mut otp_fields = HashSet::new();
    let preferred_ids = ["passwordEdit", "pwdInputMasked", "pwdInputVisible"];

    for input in form.select(&input_sel) {
        let id = input.value().id().unwrap_or("");
        let name = input.value().attr("name").unwrap_or("");
        if !name.is_empty() && preferred_ids.contains(&id) {
            otp_fields.insert(name.to_string());
        }
    }

    if otp_fields.is_empty() {
        for input in form.select(&input_sel) {
            let ty = input.value().attr("type").unwrap_or("text").to_lowercase();
            let id = input.value().id().unwrap_or("");
            let name = input.value().attr("name").unwrap_or("");
            if !name.is_empty()
                && matches!(ty.as_str(), "password" | "text" | "tel")
                && (matches_regex(&OTP_NAME_RE, id) || matches_regex(&OTP_NAME_RE, name))
            {
                otp_fields.insert(name.to_string());
            }
        }
    }

    if otp_fields.is_empty() {
        let mut inputs = HashMap::new();
        for input in form.select(&input_sel) {
            let name = input.value().attr("name").unwrap_or("");
            if !name.is_empty() && !matches_regex(&IGNORE_INPUT_RE, name) {
                inputs.insert(
                    name.to_string(),
                    input.value().attr("value").unwrap_or("").to_string(),
                );
            }
        }
        return AcsParsedPage::AutoSubmit(AcsAutoSubmitForm {
            action: resolved_action,
            inputs,
        });
    }

    let mut hidden_fields: Vec<(String, String)> = Vec::new();
    let mut submit_name = "submitButton".to_string();
    let mut submit_value = String::new();

    let preferred_submits = ["submitButton", "submitPasswordButton", "confirmButton"];
    let mut found_submit = false;

    for input in form.select(&input_sel) {
        let ty = input.value().attr("type").unwrap_or("").to_lowercase();
        let id = input.value().id().unwrap_or("");
        let name = input.value().attr("name").unwrap_or("");
        let val = input.value().attr("value").unwrap_or("");

        if ty == "hidden" && !name.is_empty() {
            hidden_fields.push((name.to_string(), val.to_string()));
        }

        if preferred_submits.contains(&id) {
            submit_name = if name.is_empty() {
                "submitButton".to_string()
            } else {
                name.to_string()
            };
            submit_value = val.to_string();
            found_submit = true;
        } else if !found_submit
            && ty == "submit"
            && !name.is_empty()
            && !matches_regex(&IGNORE_SUBMIT_RE, name)
        {
            submit_name = name.to_string();
            submit_value = val.to_string();
        }
    }

    // Include submit button field inside hidden_fields so `submit_acs_otp` stays stateless.
    hidden_fields.push((submit_name, submit_value));

    let body_text = doc.root_element().text().collect::<Vec<_>>().join(" ");
    let collapsed = body_text.split_whitespace().collect::<Vec<_>>().join(" ");
    let masked_phone = MASKED_PHONE_RE
        .as_ref()
        .and_then(|re| re.find(&collapsed))
        .map(|m| m.as_str().to_string());

    let otp_field_name = otp_fields
        .into_iter()
        .next()
        .unwrap_or_else(|| "password".to_string());

    AcsParsedPage::OtpChallenge {
        challenge: AcsChallenge {
            bank,
            action_url: resolved_action,
            masked_phone,
            hidden_fields,
            otp_field_name,
            error_message: extract_acs_error(&doc),
        },
    }
}

fn extract_acs_error(doc: &Html) -> Option<String> {
    for id in ["codeError", "errorContainer"] {
        let sel = Selector::parse(&format!("#{id}")).ok()?;
        if let Some(el) = doc.select(&sel).next() {
            let style = el.value().attr("style").unwrap_or("");
            if style
                .replace(' ', "")
                .to_lowercase()
                .contains("display:none")
            {
                continue;
            }
            let text = el.text().collect::<Vec<_>>().join(" ");
            let trimmed = text.split_whitespace().collect::<Vec<_>>().join(" ");
            if !trimmed.is_empty() && trimmed.to_lowercase() != "null" {
                return Some(trimmed);
            }
        }
    }
    None
}

#[cfg(test)]
#[allow(clippy::panic)]
mod tests {
    use super::*;

    #[test]
    fn parses_acs_otp_form_and_masked_phone() {
        let html = r#"
        <html><body>
          <p>SMS kod +99363****89 belgä iberildi</p>
          <form id="authForm" action="https://acs.bank.tm/acs/verify">
            <input type="hidden" name="creq" value="abc123" />
            <input type="password" id="passwordEdit" name="password" />
            <input type="submit" id="submitButton" name="submitBtn" value="OK" />
          </form>
        </body></html>
        "#;

        match parse_acs_html(BankKind::AltynAsyr, "/paygw/altyn-acs/init", None, html) {
            AcsParsedPage::OtpChallenge { challenge } => {
                assert_eq!(challenge.action_url, "/paygw/altyn-acs/acs/verify");
                assert_eq!(challenge.otp_field_name, "password");
                assert_eq!(challenge.masked_phone.as_deref(), Some("99363****89"));
                assert!(challenge
                    .hidden_fields
                    .contains(&("creq".to_string(), "abc123".to_string())));
                assert!(challenge.error_message.is_none());
            }
            other => panic!("expected OtpChallenge, got {other:?}"),
        }
    }
}
