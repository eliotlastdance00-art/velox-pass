use serde::Deserialize;
use velox_domain::error::DomainError;

#[derive(Debug, Deserialize)]
struct ErrorEnvelope {
    #[serde(default)]
    message: Option<String>,
    #[serde(default)]
    error: Option<String>,
    #[serde(default)]
    errors: Option<serde_json::Value>,
    #[serde(default)]
    data: Option<serde_json::Value>,
}

fn extract_validation_errors(errors: &serde_json::Value) -> Option<String> {
    let obj = errors.as_object()?;
    let mut parts = Vec::new();
    for val in obj.values() {
        if let Some(arr) = val.as_array() {
            for item in arr {
                if let Some(s) = item.as_str().map(str::trim).filter(|s| !s.is_empty()) {
                    parts.push(s.to_string());
                }
            }
        } else if let Some(s) = val.as_str().map(str::trim).filter(|s| !s.is_empty()) {
            parts.push(s.to_string());
        }
    }
    if parts.is_empty() {
        None
    } else {
        Some(parts.join("; "))
    }
}

/// Extract the best human-readable error message from a `.tm` JSON error body.
pub fn extract_server_message(body: &str) -> String {
    if let Ok(env) = serde_json::from_str::<ErrorEnvelope>(body) {
        if let Some(detail) = env.errors.as_ref().and_then(extract_validation_errors) {
            return detail;
        }
        if let Some(msg) = env.message.filter(|s| !s.trim().is_empty()) {
            return msg;
        }
        if let Some(err) = env.error.filter(|s| !s.trim().is_empty()) {
            return err;
        }
        if let Some(data) = env.data {
            if let Some(s) = data.as_str() {
                if !s.trim().is_empty() {
                    return s.to_string();
                }
            }
            if let Some(msg) = data.get("message").and_then(|v| v.as_str()) {
                if !msg.trim().is_empty() {
                    return msg.to_string();
                }
            }
            return data.to_string();
        }
    }
    body.chars().take(240).collect()
}

/// True when the body carries the gateway's `token_type` marker.
///
/// The live `.tm` gateway answers a stale *client* token with
/// `{"message":"Unauthorized","token_type":"client"}` (401) and
/// `{"message":"Forbidden","token_type":"client"}` (403) — that is an expired
/// session, not a CAPTCHA failure (see #147).
fn body_has_token_type(body: &str) -> bool {
    serde_json::from_str::<serde_json::Value>(body)
        .ok()
        .and_then(|v| {
            ["token_type", "tokenType"]
                .iter()
                .find_map(|k| v.get(*k).and_then(|t| t.as_str()).map(str::to_owned))
        })
        .is_some_and(|t| !t.trim().is_empty())
}

/// Map `turkmenistanairlines.tm` HTTP status & response body to `DomainError`,
/// matching `ApiClient._throwApiException` from `tm.turkmenistanairlines.app`.
pub fn map_tm_http_error(status: u16, body: &str, retry_after_sec: Option<u64>) -> DomainError {
    map_tm_http_error_for_path("", status, body, retry_after_sec)
}

/// Path-aware `.tm` HTTP error mapper: customer auth endpoints (`customers/auth/*`)
/// and customer session endpoints (`customers/*`) return `401` for bad credentials
/// or expired customer sessions rather than image CAPTCHA failures.
pub fn map_tm_http_error_for_path(
    path: &str,
    status: u16,
    body: &str,
    retry_after_sec: Option<u64>,
) -> DomainError {
    let msg = extract_server_message(body);
    let lower = msg.to_lowercase();
    let norm_path = path.trim_start_matches('/');

    if status == 429 || status == 450 || lower.contains("limit exceeded") {
        return DomainError::RateLimited {
            retry_after_sec: Some(retry_after_sec.unwrap_or(45)),
        };
    }

    if norm_path == "api/v1/auth/login" || norm_path == "api/v1/refresh_api_token" {
        return match status {
            401 | 403 => {
                DomainError::Protocol(format!("TM API gateway auth rejected ({status}): {msg}"))
            }
            400 | 404 | 422 => DomainError::InvalidForm(msg),
            500..=599 => DomainError::Protocol(format!("TM server error ({status}): {msg}")),
            _ => DomainError::Protocol(format!("TM HTTP {status}: {msg}")),
        };
    }

    if norm_path.contains("customers/auth/") {
        if lower.contains("captcha") {
            return DomainError::InvalidCaptcha;
        }
        if lower.contains("api key") || lower.contains("api_token") {
            return DomainError::Protocol(format!("TM API key rejected: {msg}"));
        }
        if lower.contains("not found")
            || lower.contains("no user")
            || lower.contains("unregistered")
            || lower.contains("does not exist")
            || lower.contains("tapylmady")
            || lower.contains("не найден")
        {
            return DomainError::UserNotFound;
        }
        let is_phone_validation = status == 422
            && (lower.contains("phone") || lower.contains("telefon") || lower.contains("телефон"))
            && !lower.contains("password")
            && !lower.contains("parol")
            && !lower.contains("парол");
        if is_phone_validation {
            return DomainError::InvalidForm(msg);
        }
        if matches!(status, 400 | 401 | 404 | 422) {
            return DomainError::InvalidCredentials;
        }
        if status == 403 {
            return DomainError::Protocol(format!("TM customer login forbidden (403): {msg}"));
        }
    }

    if norm_path.starts_with("api/v1/customers/") && status == 401 && !lower.contains("captcha") {
        return DomainError::SessionExpired;
    }

    // A gateway *token* rejection is a dead session, never a CAPTCHA answer
    // (#147). Checked before the captcha rule because that rule swallows 401.
    // `captcha` in the body wins: a captcha endpoint may well talk about tokens.
    let token_worded = !lower.contains("captcha")
        && (lower.contains("unauthorized")
            || lower.contains("unauthenticated")
            || lower.contains("unauthorised")
            || lower.contains("token"));
    if matches!(status, 401 | 403) && (body_has_token_type(body) || token_worded) {
        return DomainError::SessionExpired;
    }
    if norm_path.starts_with("api/v1/customers/") && matches!(status, 401 | 403) {
        return DomainError::SessionExpired;
    }

    if lower.contains("captcha") || status == 401 || status == 402 {
        return DomainError::InvalidCaptcha;
    }

    if status == 330
        || lower.contains("you must login")
        || lower.contains("must login")
        || status == 403
        || lower.contains("unauthorised")
        || lower.contains("unauthorized")
        || lower.contains("api key is not ok")
    {
        return DomainError::SessionExpired;
    }

    if lower.contains("sold out")
        || lower.contains("no seat")
        || lower.contains("not enough seat")
        || lower.contains("seat is not available")
    {
        return DomainError::InventoryTaken;
    }

    match status {
        400 | 404 | 422 => DomainError::InvalidForm(msg),
        500..=599 => DomainError::Protocol(format!("TM server error ({status}): {msg}")),
        _ => DomainError::Protocol(format!("TM HTTP {status}: {msg}")),
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;

    #[test]
    fn maps_tm_status_codes_faithfully() {
        assert_eq!(
            map_tm_http_error(401, r#"{"message":"Wrong captcha"}"#, None),
            DomainError::InvalidCaptcha
        );
        assert_eq!(
            map_tm_http_error(402, "bad captcha", None),
            DomainError::InvalidCaptcha
        );
        assert_eq!(
            map_tm_http_error(403, r#"{"message":"Unauthorised"}"#, None),
            DomainError::SessionExpired
        );
        assert_eq!(
            map_tm_http_error(429, "Ticket search limit exceeded per minute", Some(60)),
            DomainError::RateLimited {
                retry_after_sec: Some(60)
            }
        );
        assert_eq!(
            map_tm_http_error(450, r#"{"data":"Too many requests"}"#, None),
            DomainError::RateLimited {
                retry_after_sec: Some(45)
            }
        );
        assert!(matches!(
            map_tm_http_error(422, r#"{"message":"Invalid departDate"}"#, None),
            DomainError::InvalidForm(_)
        ));
    }

    /// Regression for #147: `401 {"message":"Unauthorized","token_type":"client"}`
    /// used to become `InvalidCaptcha`, so the token was never refreshed and the
    /// search loop kept re-submitting captchas.
    #[test]
    fn a_token_error_is_not_a_captcha_error() {
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetInternalAvailability",
                401,
                r#"{"message":"Unauthorized","token_type":"client"}"#,
                None,
            ),
            DomainError::SessionExpired
        );
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetInternalAvailability",
                403,
                r#"{"message":"Forbidden","token_type":"client"}"#,
                None,
            ),
            DomainError::SessionExpired
        );
        // Wording without `token_type` must be enough too.
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetAirAvailability",
                401,
                r#"{"message":"Unauthenticated."}"#,
                None,
            ),
            DomainError::SessionExpired
        );
        // A real captcha answer stays a captcha error.
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetAirAvailability",
                402,
                r#"{"message":"Wrong captcha"}"#,
                None,
            ),
            DomainError::InvalidCaptcha
        );
    }

    /// A captcha word on a non-token status must keep the old mapping.
    #[test]
    fn a_token_marker_on_another_status_keeps_the_old_mapping() {
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetAirAvailability",
                422,
                r#"{"message":"captcha expired"}"#,
                None,
            ),
            DomainError::InvalidCaptcha
        );
    }

    #[test]
    fn customer_login_401_does_not_map_to_invalid_captcha() {
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/customers/auth/login",
                401,
                r#"{"message":"Unauthorized"}"#,
                None,
            ),
            DomainError::InvalidCredentials
        );
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/customers/auth/login",
                401,
                r#"{"message":"User not found"}"#,
                None,
            ),
            DomainError::UserNotFound
        );
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/customers/info",
                401,
                r#"{"message":"Unauthenticated"}"#,
                None,
            ),
            DomainError::SessionExpired
        );
        assert_eq!(
            map_tm_http_error_for_path("api/v1/GetAirAvailability", 401, "", None),
            DomainError::InvalidCaptcha
        );
        assert!(matches!(
            map_tm_http_error_for_path("api/v1/auth/login", 401, r#"{"message":"bad"}"#, None),
            DomainError::Protocol(_)
        ));
        assert!(matches!(
            map_tm_http_error_for_path(
                "api/v1/customers/auth/login",
                422,
                r#"{"errors":{"phone":["The phone format is invalid."]}}"#,
                None,
            ),
            DomainError::InvalidForm(_)
        ));
        assert!(matches!(
            map_tm_http_error_for_path(
                "api/v1/customers/auth/login",
                403,
                r#"{"message":"Forbidden"}"#,
                None,
            ),
            DomainError::Protocol(_)
        ));
        assert_eq!(
            map_tm_http_error_for_path(
                "api/v1/GetAirAvailability",
                330,
                r#"{"data":null,"message":"You must login","success":false}"#,
                None,
            ),
            DomainError::SessionExpired
        );
    }
}
