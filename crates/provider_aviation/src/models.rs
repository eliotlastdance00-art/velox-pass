use std::collections::HashMap;

use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use velox_domain::error::DomainError;

pub use crate::flight_models::*;
use crate::flight_models::{de_opt_f64, de_opt_i64};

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

#[derive(Debug, Clone, Deserialize)]
pub struct ApiTokenEnvelope {
    #[serde(default)]
    pub token: Option<String>,
    #[serde(default)]
    pub data: Option<ApiTokenInner>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ApiTokenInner {
    #[serde(default)]
    pub token: Option<String>,
}

impl ApiTokenEnvelope {
    pub fn into_token(self) -> Option<String> {
        self.token.filter(|t| !t.trim().is_empty()).or_else(|| {
            self.data
                .and_then(|d| d.token)
                .filter(|t| !t.trim().is_empty())
        })
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct CustomerLoginRequest<'a> {
    pub phone: &'a str,
    pub password: &'a str,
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
        let b64 = match self.img.find("base64,") {
            Some(pos) => &self.img[pos + 7..],
            None if self.img.len() > 22 && self.img.starts_with("data:") => &self.img[22..],
            None => self.img.as_str(),
        };
        BASE64
            .decode(b64.trim())
            .map_err(|e| DomainError::Protocol(format!("invalid captcha base64: {e}")))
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
    pub result: RawAvailableDatesResult,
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
