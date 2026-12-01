use serde::Deserialize;
use velox_domain::error::DomainError;

#[derive(Debug, Deserialize)]
struct ErrorEnvelope {
    #[serde(default)]
    message: Option<String>,
    #[serde(default)]
    error: Option<String>,
    #[serde(default)]
    data: Option<serde_json::Value>,
}

/// Extract the best human-readable error message from a `.tm` JSON error body.
pub fn extract_server_message(body: &str) -> String {
    if let Ok(env) = serde_json::from_str::<ErrorEnvelope>(body) {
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

    if norm_path.contains("customers/auth/") {
        if lower.contains("captcha") {
            return DomainError::InvalidCaptcha;
        }
        if lower.contains("api key") || lower.contains("api_token") {
            return DomainError::SessionExpired;
        }
        if lower.contains("not found")
            || lower.contains("no user")
            || lower.contains("unregistered")
            || lower.contains("tapylmady")
            || lower.contains("не найден")
        {
            return DomainError::UserNotFound;
        }
        if matches!(status, 400 | 401 | 404 | 422) {
            return DomainError::InvalidCredentials;
        }
        if status == 403 {
            return DomainError::SessionExpired;
        }
    }

    if norm_path.starts_with("api/v1/customers/") && status == 401 && !lower.contains("captcha") {
        return DomainError::SessionExpired;
    }

    if lower.contains("captcha") || status == 401 || status == 402 {
        return DomainError::InvalidCaptcha;
    }

    if status == 403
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
    }
}
