use std::collections::HashMap;

use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use velox_domain::error::DomainError;

pub const TM_TYPE_FLIGHT_DOMESTIC: &str = "1";
pub const TM_RESIDENT_FLAG: &str = "1";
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

#[derive(Debug, Clone, Serialize)]
pub struct FlightSearchRequest {
    #[serde(rename = "tripType")]
    pub trip_type: String,
    pub resident: String,
    #[serde(rename = "departPort")]
    pub depart_port: String,
    #[serde(rename = "arrivalPort")]
    pub arrival_port: String,
    #[serde(rename = "departDate")]
    pub depart_date: String,
    #[serde(rename = "arrivalDate", skip_serializing_if = "Option::is_none")]
    pub arrival_date: Option<String>,
    pub adult: String,
    pub child: String,
    pub infant: String,
    #[serde(rename = "typeFlight")]
    pub type_flight: String,
    pub key: String,
    pub captcha_api: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSearchEnvelope {
    pub data: RawFlightSearchData,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSearchData {
    #[serde(rename = "isCaptcha", default, deserialize_with = "de_flex_bool")]
    pub is_captcha: bool,
    #[serde(rename = "needConfirm", default, deserialize_with = "de_flex_bool")]
    pub need_confirm: bool,
    #[serde(rename = "searchKey", default)]
    pub search_key: String,
    #[serde(default)]
    pub result: Option<RawFlightSearchResultBody>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSearchResultBody {
    #[serde(default)]
    pub depart: Option<RawFlightSearchLeg>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSearchLeg {
    #[serde(rename = "selectedDate", default)]
    pub selected_date: Vec<RawTicketItem>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawTicketItem {
    #[serde(rename = "searchId", deserialize_with = "de_i64")]
    pub search_id: i64,
    #[serde(rename = "connectedFlight", default)]
    pub connected_flight: Vec<RawFlightSegment>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSegment {
    #[serde(rename = "depDate1_formatted", default)]
    pub dep_date_formatted: String,
    #[serde(rename = "arrivDate_formatted", default)]
    pub arriv_date_formatted: String,
    #[serde(rename = "depTime_formatted", default)]
    pub dep_time_formatted: String,
    #[serde(rename = "arrivTime_formatted", default)]
    pub arriv_time_formatted: String,
    #[serde(rename = "flightDepartPort_formatted", default)]
    pub flight_depart_port: Option<RawAirport>,
    #[serde(rename = "flightArrPort_formatted", default)]
    pub flight_arr_port: Option<RawAirport>,
    #[serde(rename = "duration_formatted", default)]
    pub duration_formatted: String,
    #[serde(rename = "flighSegDetails", default)]
    pub flight_seg_details: Option<RawFlightSegDetails>,
    #[serde(default, deserialize_with = "de_opt_i64")]
    pub seat: Option<i64>,
    #[serde(rename = "BookingClassList", default)]
    pub booking_class_list: Vec<RawBookingClass>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawFlightSegDetails {
    #[serde(rename = "flightNumber", default)]
    pub flight_number: Option<String>,
    #[serde(rename = "flightCode", default)]
    pub flight_code: Option<String>,
    #[serde(default, deserialize_with = "de_opt_i64")]
    pub distance: Option<i64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawBookingClass {
    #[serde(rename = "bookingClassId", deserialize_with = "de_i64")]
    pub booking_class_id: i64,
    #[serde(default)]
    pub cabin: String,
    #[serde(default, deserialize_with = "de_opt_i64")]
    pub seat: Option<i64>,
    #[serde(rename = "pricingInfo", default)]
    pub pricing_info: Option<RawPricingInfo>,
    #[serde(rename = "fareBaggageAllowance", default)]
    pub fare_baggage_allowance: Option<RawBaggageAllowance>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawPricingInfo {
    #[serde(rename = "totalAmount", default)]
    pub total_amount: Option<RawTotalAmount>,
    #[serde(rename = "ADLT", default)]
    pub adlt: Option<RawPaxFareAdlt>,
    #[serde(rename = "CHLD", default)]
    pub chld: Option<RawPaxFareChld>,
    #[serde(rename = "INFT", default)]
    pub inft: Option<RawPaxFareInft>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawTotalAmount {
    #[serde(default)]
    pub currency: Option<RawCurrency>,
    #[serde(default, deserialize_with = "de_opt_f64")]
    pub value: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawCurrency {
    #[serde(default)]
    pub code: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawPaxFareAdlt {
    #[serde(
        rename = "adultTotFareAmtVal",
        default,
        deserialize_with = "de_opt_f64"
    )]
    pub val: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawPaxFareChld {
    #[serde(
        rename = "childTotFareAmtVal",
        default,
        deserialize_with = "de_opt_f64"
    )]
    pub val: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawPaxFareInft {
    #[serde(
        rename = "infantTotFareAmtVal",
        default,
        deserialize_with = "de_opt_f64"
    )]
    pub val: Option<f64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawBaggageAllowance {
    #[serde(rename = "maxAllowedWeight", default)]
    pub max_allowed_weight: Option<RawAllowedWeight>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct RawAllowedWeight {
    #[serde(default, deserialize_with = "de_opt_f64")]
    pub weight: Option<f64>,
    #[serde(rename = "unitOfMeasureCode", default)]
    pub unit_of_measure_code: String,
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

fn de_i64<'de, D>(d: D) -> Result<i64, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let v = Value::deserialize(d)?;
    match v {
        Value::Number(n) => n
            .as_i64()
            .or_else(|| n.as_f64().map(|f| f as i64))
            .ok_or_else(|| serde::de::Error::custom("invalid int")),
        Value::String(s) => s.trim().parse::<i64>().map_err(serde::de::Error::custom),
        _ => Err(serde::de::Error::custom("expected int")),
    }
}

fn de_opt_i64<'de, D>(d: D) -> Result<Option<i64>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let v = Option::<Value>::deserialize(d)?;
    Ok(v.and_then(|val| match val {
        Value::Number(n) => n.as_i64().or_else(|| n.as_f64().map(|f| f as i64)),
        Value::String(s) => s.trim().parse::<i64>().ok(),
        _ => None,
    }))
}

fn de_opt_f64<'de, D>(d: D) -> Result<Option<f64>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let v = Option::<Value>::deserialize(d)?;
    Ok(v.and_then(|val| match val {
        Value::Number(n) => n.as_f64(),
        Value::String(s) => s.trim().parse::<f64>().ok(),
        _ => None,
    }))
}

fn de_flex_bool<'de, D>(d: D) -> Result<bool, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let v = Option::<Value>::deserialize(d)?;
    Ok(match v {
        Some(Value::Bool(b)) => b,
        Some(Value::Number(n)) => n.as_i64().unwrap_or(0) != 0,
        Some(Value::String(s)) => matches!(s.trim().to_lowercase().as_str(), "true" | "1" | "yes"),
        _ => false,
    })
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn captcha_decodes_data_uri_prefix() {
        let png = [0x89_u8, 0x50, 0x4E, 0x47];
        let b64 = BASE64.encode(png);
        let c = RawCaptcha {
            key: "k1".into(),
            img: format!("data:image/png;base64,{b64}"),
        };
        assert_eq!(c.decode_png().unwrap(), png);
    }
}
