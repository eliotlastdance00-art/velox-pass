use serde::{Deserialize, Serialize};
use serde_json::Value;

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
    #[serde(rename = "return", alias = "arrival", alias = "inbound", default)]
    pub return_leg: Option<RawFlightSearchLeg>,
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
    pub flight_depart_port: Option<crate::models::RawAirport>,
    #[serde(rename = "flightArrPort_formatted", default)]
    pub flight_arr_port: Option<crate::models::RawAirport>,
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

pub(crate) fn de_i64<'de, D>(d: D) -> Result<i64, D::Error>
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

pub(crate) fn de_opt_i64<'de, D>(d: D) -> Result<Option<i64>, D::Error>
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

pub(crate) fn de_opt_f64<'de, D>(d: D) -> Result<Option<f64>, D::Error>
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

pub(crate) fn de_flex_bool<'de, D>(d: D) -> Result<bool, D::Error>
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
