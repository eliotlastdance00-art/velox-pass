use std::collections::HashMap;

use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use velox_domain::error::DomainError;

pub use crate::flight_models::*;
use crate::flight_models::{de_flex_bool, de_opt_f64, de_opt_i64};

pub const TM_TYPE_FLIGHT_DOMESTIC: &str = "1";
pub const TM_TYPE_FLIGHT_EXTERNAL: &str = "2";
pub const TM_RESIDENT_FLAG: &str = "1";
pub const TM_NON_RESIDENT_FLAG: &str = "0";
pub const TM_TRIP_ONE_WAY: &str = "ow";
pub const TM_TRIP_ROUND_TRIP: &str = "rt";

#[derive(Debug, Clone, Serialize)]
pub struct ApiAuthLoginRequest<'a> {
    pub login: &'a str,
    pub password: &'a str,
}

#[derive(Debug, Clone, Serialize)]
pub struct CustomerLoginRequest<'a> {
    pub phone: &'a str,
    pub password: &'a str,
    #[serde(skip_serializing_if = "str::is_empty")]
    pub key: &'a str,
    #[serde(skip_serializing_if = "str::is_empty")]
    pub captcha_api: &'a str,
}

/// Extract an auth/customer bearer token from any `.tm` JSON login/refresh shape,
/// detecting HTTP-200 captcha challenges (`isCaptcha: true`) and error payloads.
pub fn extract_auth_token_from_value(v: &Value) -> Result<Option<String>, DomainError> {
    let is_captcha = v.get("isCaptcha").and_then(Value::as_bool) == Some(true)
        || v.get("data")
            .and_then(|d| d.get("isCaptcha"))
            .and_then(Value::as_bool)
            == Some(true);
    if is_captcha {
        return Err(DomainError::InvalidCaptcha);
    }

    let candidates = [
        v.get("token").and_then(Value::as_str),
        v.get("access_token").and_then(Value::as_str),
        v.get("customer_token").and_then(Value::as_str),
        v.get("jwt").and_then(Value::as_str),
        v.get("data").and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("token"))
            .and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("access_token"))
            .and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("customer_token"))
            .and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("jwt"))
            .and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("user"))
            .and_then(|u| u.get("token"))
            .and_then(Value::as_str),
        v.get("data")
            .and_then(|d| d.get("customer"))
            .and_then(|c| c.get("token"))
            .and_then(Value::as_str),
        v.get("user")
            .and_then(|u| u.get("token"))
            .and_then(Value::as_str),
        v.get("customer")
            .and_then(|c| c.get("token"))
            .and_then(Value::as_str),
        v.get("result")
            .and_then(|r| r.get("token"))
            .and_then(Value::as_str),
        v.get("result")
            .and_then(|r| r.get("access_token"))
            .and_then(Value::as_str),
    ];

    for raw in candidates.into_iter().flatten() {
        let trimmed = raw.trim();
        if !trimmed.is_empty() {
            return Ok(Some(trimmed.to_string()));
        }
    }
    Ok(None)
}

/// Produce a token-free, PII-free summary of top-level keys and non-secret status fields
/// from a `.tm` JSON payload for on-device diagnostics.
pub fn summarize_json_shape(v: &Value) -> String {
    let Some(obj) = v.as_object() else {
        return format!("non-object({})", json_kind(v));
    };
    let keys: Vec<&str> = obj.keys().map(String::as_str).take(8).collect();
    let msg = obj
        .get("message")
        .or_else(|| obj.get("msg"))
        .or_else(|| obj.get("error"))
        .and_then(Value::as_str)
        .map(|s| s.chars().take(60).collect::<String>());
    match msg {
        Some(m) if !m.is_empty() => format!("keys:[{}] msg:{m}", keys.join(",")),
        _ => format!("keys:[{}]", keys.join(",")),
    }
}

fn json_kind(v: &Value) -> &'static str {
    match v {
        Value::Null => "null",
        Value::Bool(_) => "bool",
        Value::Number(_) => "num",
        Value::String(_) => "str",
        Value::Array(_) => "arr",
        Value::Object(_) => "obj",
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn extracts_auth_tokens_across_tm_response_shapes() {
        assert_eq!(
            extract_auth_token_from_value(&json!({"token": "t1"})),
            Ok(Some("t1".into()))
        );
        assert_eq!(
            extract_auth_token_from_value(&json!({"access_token": "t2"})),
            Ok(Some("t2".into()))
        );
        assert_eq!(
            extract_auth_token_from_value(&json!({"data": {"access_token": "t3"}})),
            Ok(Some("t3".into()))
        );
        assert_eq!(
            extract_auth_token_from_value(&json!({"data": "t4"})),
            Ok(Some("t4".into()))
        );
        assert_eq!(
            extract_auth_token_from_value(&json!({"isCaptcha": true})),
            Err(DomainError::InvalidCaptcha)
        );
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAirport {
    #[serde(default)]
    pub portcode: String,
    #[serde(default)]
    pub portname: String,
    #[serde(default)]
    pub cityname: String,
    #[serde(default)]
    pub countryname: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawCaptcha {
    #[serde(default)]
    pub key: String,
    #[serde(default)]
    pub img: String,
}

impl RawCaptcha {
    /// Strip `data:image/png;base64,` (22 chars) or generic `data:*;base64,` prefix and decode PNG bytes.
    pub fn decode_png(&self) -> Result<Vec<u8>, DomainError> {
        decode_captcha_img_bytes(&self.img)
    }
}

#[derive(Debug, Clone)]
pub struct RawCaptchaCapture {
    pub key: String,
    pub raw_shape: String,
    pub img_prefix: String,
    pub image_bytes: Vec<u8>,
}

impl RawCaptchaCapture {
    /// Parse a `.tm` `/api/v1/captcha/*` JSON response across top-level or `data`-wrapped shapes
    /// while preserving original JSON shape and data-URI prefix telemetry.
    pub fn from_json_value(val: &Value) -> Result<Self, DomainError> {
        let raw_shape = summarize_json_shape(val);
        let scope = val.get("data").filter(|d| d.is_object()).unwrap_or(val);
        let key = scope
            .get("key")
            .or_else(|| val.get("key"))
            .and_then(Value::as_str)
            .unwrap_or_default()
            .trim()
            .to_string();
        let img = scope
            .get("img")
            .or_else(|| scope.get("image"))
            .or_else(|| val.get("img"))
            .or_else(|| val.get("image"))
            .and_then(Value::as_str)
            .unwrap_or_default()
            .trim();
        let img_prefix = match img.find("base64,") {
            Some(pos) => img[..pos + 7].to_string(),
            None => img.chars().take(48).collect(),
        };
        let image_bytes = decode_captcha_img_bytes(img)?;
        Ok(Self {
            key,
            raw_shape,
            img_prefix,
            image_bytes,
        })
    }
}

fn decode_captcha_img_bytes(img: &str) -> Result<Vec<u8>, DomainError> {
    let trimmed = img.trim();
    if trimmed.starts_with("<svg") || trimmed.starts_with("<?xml") {
        return Ok(trimmed.as_bytes().to_vec());
    }
    let b64 = match trimmed.find("base64,") {
        Some(pos) => &trimmed[pos + 7..],
        None if trimmed.len() > 22 && trimmed.starts_with("data:") => &trimmed[22..],
        None => trimmed,
    };
    BASE64
        .decode(b64.trim())
        .map_err(|e| DomainError::Protocol(format!("invalid captcha base64: {e}")))
}

/// Per-customer search quota reported by `GET api/v1/customers/info`.
///
/// The live body is `"personSearch": {"internal": [9, 9, 9, 5],
/// "external": [9, 9, 9, 3]}`. What each of the four numbers means is **not
/// verified yet** (#151), so they are kept verbatim and never guessed at.
/// Only non-personal fields are deserialized: password/token/phone/email are
/// deliberately absent so they cannot be retained in memory.
#[derive(Debug, Clone, Default, Deserialize)]
pub struct RawSearchQuota {
    #[serde(default)]
    pub internal: Vec<i64>,
    #[serde(default)]
    pub external: Vec<i64>,
}

impl RawSearchQuota {
    /// Smallest reported number — a conservative "searches left" signal.
    /// `None` when the server said nothing.
    pub fn most_constrained(&self) -> Option<i64> {
        self.internal
            .iter()
            .chain(self.external.iter())
            .copied()
            .min()
    }

    pub fn is_empty(&self) -> bool {
        self.internal.is_empty() && self.external.is_empty()
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawCountry {
    pub id: i64,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub code: String,
    #[serde(default)]
    pub dial_code: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawBank {
    #[serde(default)]
    pub code: String,
    #[serde(default)]
    pub image: String,
    #[serde(default)]
    pub available: bool,
    #[serde(default)]
    pub title_: String,
}

#[derive(Debug, Clone)]
pub struct AvailableDatesForm {
    pub depart_port: String,
    pub arrival_port: String,
    pub depart_month_mm_dd_yyyy: String,
    pub resident: String,
    pub trip_type: String,
    pub adult: String,
    pub child: String,
    pub infant: String,
    pub type_flight: String,
    pub key: String,
    pub captcha_api: String,
}

impl AvailableDatesForm {
    /// Build deterministic `multipart/form-data` payload matching `FormData.fromMap`.
    pub fn to_multipart_body(&self, boundary: &str) -> Vec<u8> {
        let fields = [
            ("departPort", self.depart_port.as_str()),
            ("arrivalPort", self.arrival_port.as_str()),
            ("departMonthDate", self.depart_month_mm_dd_yyyy.as_str()),
            ("resident", self.resident.as_str()),
            ("tripType", self.trip_type.as_str()),
            ("adult", self.adult.as_str()),
            ("typeFlight", self.type_flight.as_str()),
            ("child", self.child.as_str()),
            ("infant", self.infant.as_str()),
            ("key", self.key.as_str()),
            ("captcha_api", self.captcha_api.as_str()),
        ];
        let mut out = Vec::new();
        for (k, v) in fields {
            out.extend_from_slice(
                format!(
                    "--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n"
                )
                .as_bytes(),
            );
        }
        out.extend_from_slice(format!("--{boundary}--\r\n").as_bytes());
        out
    }
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAvailableDatesEnvelope {
    pub data: RawAvailableDatesData,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAvailableDatesData {
    #[serde(rename = "isCaptcha", default, deserialize_with = "de_flex_bool")]
    pub is_captcha: bool,
    #[serde(default)]
    pub result: Option<RawAvailableDatesResult>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAvailableDatesResult {
    pub depart: RawAvailableDatesDepart,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAvailableDatesDepart {
    #[serde(rename = "availabledDate", default)]
    pub available_dates: HashMap<String, RawAvailableDate>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAvailableDate {
    #[serde(default, deserialize_with = "de_opt_f64")]
    pub price: Option<f64>,
    #[serde(default, deserialize_with = "de_opt_i64")]
    pub seat: Option<i64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawSummaryEnvelope {
    pub data: RawSummaryResult,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawSummaryResult {
    #[serde(default)]
    pub message: String,
    #[serde(rename = "checkoutUrl", default)]
    pub checkout_url: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawOperationHistoryTicket {
    #[serde(rename = "PNRNumber", default)]
    pub pnr_number: String,
    #[serde(rename = "bookingCode", default)]
    pub booking_code: String,
    #[serde(default)]
    pub trip: String,
    #[serde(default)]
    pub departure_airport: String,
    #[serde(default)]
    pub departure_date: String,
    #[serde(default)]
    pub departure_time: String,
    #[serde(default)]
    pub departure_ticket_type: String,
    #[serde(default)]
    pub arrival_airport: String,
    #[serde(default)]
    pub arrival_date: String,
    #[serde(default)]
    pub arrival_time: String,
    #[serde(default)]
    pub booking_total: Value,
    #[serde(default)]
    pub currency: String,
    #[serde(default)]
    pub payment_status: String,
    #[serde(default)]
    pub booking_status: String,
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod quota_tests {
    use super::RawSearchQuota;

    /// The exact `personSearch` node the live server sent on 2026-12-10 (#151).
    #[test]
    fn parses_the_live_person_search_shape() {
        let node: serde_json::Value =
            serde_json::from_str(r#"{"internal":[9,9,9,5],"external":[9,9,9,3]}"#)
                .expect("fixture is valid json");
        let q: RawSearchQuota = serde_json::from_value(node).expect("shape is accepted");
        assert_eq!(q.internal, vec![9, 9, 9, 5]);
        assert_eq!(q.external, vec![9, 9, 9, 3]);
        assert_eq!(q.most_constrained(), Some(3));
        assert!(!q.is_empty());
    }

    /// A missing or renamed field must degrade to "not reported", never to a panic.
    #[test]
    fn a_renamed_field_yields_not_reported() {
        let node: serde_json::Value = serde_json::from_str(r#"{"searchQuota":5}"#).unwrap();
        let q: RawSearchQuota = serde_json::from_value(node).unwrap();
        assert!(q.is_empty());
        assert_eq!(q.most_constrained(), None);
    }
}
