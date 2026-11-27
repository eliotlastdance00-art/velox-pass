use std::collections::{BTreeMap, HashMap};

use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use chrono::{Datelike, NaiveDate};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCabinOption};
use velox_domain::model::passenger::{ContactInfo, Gender, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;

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
        self.token
            .filter(|t| !t.trim().is_empty())
            .or_else(|| {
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

pub fn default_bank_code(bank: BankKind) -> &'static str {
    match bank {
        BankKind::AltynAsyr => "halkbank",
        BankKind::SenagatBank => "senagat",
    }
}

pub fn resolve_payment_type_code(bank: BankKind, banks: &[RawBank]) -> String {
    let target = match bank {
        BankKind::AltynAsyr => &["halkbank", "altyn", "millikart"][..],
        BankKind::SenagatBank => &["senagat"][..],
    };
    if let Some(found) = banks.iter().find(|b| {
        b.available
            && target.iter().any(|kw| {
                b.code.to_lowercase().contains(kw) || b.title_.to_lowercase().contains(kw)
            })
    }) {
        return found.code.clone();
    }
    default_bank_code(bank).to_string()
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
    /// Build deterministic `multipart/form-data` payload matching `FormData.fromMap` in `AvailableDatesRepository`.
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

#[derive(Debug, Clone)]
pub struct SplitPassengers<'a> {
    pub adults: Vec<&'a PassengerInput>,
    pub children: Vec<&'a PassengerInput>,
    pub infants: Vec<&'a PassengerInput>,
}

impl<'a> SplitPassengers<'a> {
    pub fn seated_count(&self) -> usize {
        self.adults.len() + self.children.len()
    }
}

/// Split passengers into `.tm` domestic tariff buckets:
/// - `< 5` years: `infant` (free, no separate seat)
/// - `5..12` years (or `Tariff::Child`): `child`
/// - `>= 12` years: `adult`
pub fn split_passenger_tariffs<'a>(
    passengers: &'a [PassengerInput],
    today: NaiveDate,
) -> Result<SplitPassengers<'a>, DomainError> {
    let mut adults = Vec::new();
    let mut children = Vec::new();
    let mut infants = Vec::new();

    for p in passengers {
        let dob = NaiveDate::parse_from_str(p.dob.trim(), "%Y-%m-%d")
            .map_err(|_| DomainError::InvalidForm(format!("invalid dob: {}", p.dob)))?;
        if dob > today {
            return Err(DomainError::InvalidForm(
                "dob cannot be in the future".into(),
            ));
        }
        let mut age = today.year() - dob.year();
        if (today.month(), today.day()) < (dob.month(), dob.day()) {
            age -= 1;
        }
        if age < 5 {
            infants.push(p);
        } else if age < 12 || p.tariff == Tariff::Child {
            children.push(p);
        } else {
            adults.push(p);
        }
    }

    Ok(SplitPassengers {
        adults,
        children,
        infants,
    })
}

/// Build the exact `CreateBooking` JSON payload matching `SummaryRepository._createBookingRequest`
/// & `_passengersToMap` (flat 1-based `{adult|child|infant}*` keys and `MM/dd/yyyy` dates).
#[allow(clippy::too_many_arguments)]
pub fn build_create_booking_json(
    search_key: &str,
    captcha_key: &str,
    captcha_api: &str,
    search_id: i64,
    booking_class_id: i64,
    payment_type: &str,
    split: &SplitPassengers<'_>,
    contact: &ContactInfo,
    citizen_country_id: i64,
    today: NaiveDate,
) -> Result<Value, DomainError> {
    let mut map = BTreeMap::<String, Value>::new();
    map.insert("searchKey".into(), json!(search_key));
    map.insert("key".into(), json!(captcha_key));
    map.insert("captcha_api".into(), json!(captcha_api));
    map.insert("tripType".into(), json!(TM_TRIP_ONE_WAY));
    map.insert("resident".into(), json!(1));
    map.insert("searchId".into(), json!(search_id));
    map.insert("bookingClassId".into(), json!(booking_class_id));
    map.insert("paymentType".into(), json!(payment_type));

    let lead = split
        .adults
        .first()
        .or_else(|| split.children.first())
        .or_else(|| split.infants.first());
    let contact_name = lead.map(|p| p.name.trim()).unwrap_or("");
    let contact_surname = lead.map(|p| p.surname.trim()).unwrap_or("");
    let subscriber = if contact.phone_digits.starts_with("+993") {
        contact.phone_digits.clone()
    } else {
        format!("+993{}", contact.phone_digits.trim())
    };
    map.insert("contactName".into(), json!(contact_name));
    map.insert("contactSurname".into(), json!(contact_surname));
    map.insert("contactEmail".into(), json!(contact.email.trim()));
    map.insert("subscriberNumber".into(), json!(subscriber));

    let default_exp = today
        .with_year(today.year() + 10)
        .unwrap_or(today)
        .format("%m/%d/%Y")
        .to_string();

    for (prefix, list) in [
        ("adult", &split.adults),
        ("child", &split.children),
        ("infant", &split.infants),
    ] {
        for (idx, p) in list.iter().enumerate() {
            let one_based = idx + 1;
            let gender = match p.gender {
                Gender::Male => "male",
                Gender::Female => "female",
            };
            let dob_wire = iso_to_mm_dd_yyyy(&p.dob)?;
            let exp_wire = match p.passport_expiry.as_deref() {
                Some(raw) if !raw.trim().is_empty() => iso_to_mm_dd_yyyy(raw)?,
                _ => default_exp.clone(),
            };
            let citizen = p
                .nationality
                .as_deref()
                .and_then(|s| s.trim().parse::<i64>().ok())
                .unwrap_or(citizen_country_id);
            let docser = format!("{}{}", p.identity_prefix.trim(), p.identity_number.trim());

            map.insert(format!("{prefix}gender{one_based}"), json!(gender));
            map.insert(format!("{prefix}name{one_based}"), json!(p.name.trim()));
            map.insert(
                format!("{prefix}surname{one_based}"),
                json!(p.surname.trim()),
            );
            map.insert(format!("{prefix}dob{one_based}"), json!(dob_wire));
            map.insert(format!("{prefix}citizenid{one_based}"), json!(citizen));
            map.insert(format!("{prefix}docser{one_based}"), json!(docser));
            map.insert(format!("{prefix}expdt{one_based}"), json!(exp_wire));
        }
    }

    Ok(Value::Object(map.into_iter().collect()))
}

pub fn iso_to_mm_dd_yyyy(iso: &str) -> Result<String, DomainError> {
    let d = NaiveDate::parse_from_str(iso.trim(), "%Y-%m-%d")
        .map_err(|_| DomainError::InvalidForm(format!("expected YYYY-MM-DD date, got '{iso}'")))?;
    Ok(d.format("%m/%d/%Y").to_string())
}

pub fn wire_date_to_iso(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    for fmt in ["%d/%m/%Y", "%d.%m.%Y", "%Y-%m-%d", "%m/%d/%Y"] {
        if let Ok(d) = NaiveDate::parse_from_str(trimmed, fmt) {
            return Some(d.format("%Y-%m-%d").to_string());
        }
    }
    None
}

pub fn tmt_f64_to_dirham(val: f64) -> u64 {
    if !val.is_finite() || val <= 0.0 {
        return 0;
    }
    (val * 100.0).round() as u64
}

pub fn classify_cabin(raw: &str) -> AirCabinClass {
    let lower = raw.trim().to_lowercase();
    if lower.contains("business")
        || lower.contains("biznes")
        || lower.contains("бизнес")
        || lower == "c"
        || lower == "j"
    {
        AirCabinClass::Business
    } else if lower.contains("comfort")
        || lower.contains("komfort")
        || lower.contains("комфорт")
        || lower == "w"
    {
        AirCabinClass::Comfort
    } else {
        AirCabinClass::Economy
    }
}

pub fn to_cabin_option(bc: &RawBookingClass) -> AirCabinOption {
    let price_tmt = bc
        .pricing_info
        .as_ref()
        .and_then(|p| p.total_amount.as_ref())
        .and_then(|t| t.value)
        .or_else(|| {
            bc.pricing_info
                .as_ref()
                .and_then(|p| p.adlt.as_ref())
                .and_then(|a| a.val)
        })
        .unwrap_or(0.0);
    let baggage_kg = bc
        .fare_baggage_allowance
        .as_ref()
        .and_then(|b| b.max_allowed_weight.as_ref())
        .and_then(|w| w.weight)
        .map(|w| w.round().max(0.0) as u16)
        .unwrap_or(0);
    AirCabinOption {
        fare_id: bc.booking_class_id.to_string(),
        cabin: classify_cabin(&bc.cabin),
        price_dirham: tmt_f64_to_dirham(price_tmt),
        seats_left: bc.seat.unwrap_or(0).max(0) as usize,
        baggage_kg,
        refundable: true,
    }
}

/// Pure safe RFC 1321 MD5 digest hex formatter (matches `ApiUserAgentInterceptor._getUserAgent`).
pub fn md5_hex(input: &[u8]) -> String {
    const K: [u32; 64] = [
        0xd76aa478, 0xe8c7b756, 0x242070db, 0xc1bdceee, 0xf57c0faf, 0x4787c62a, 0xa8304613,
        0xfd469501, 0x698098d8, 0x8b44f7af, 0xffff5bb1, 0x895cd7be, 0x6b901122, 0xfd987193,
        0xa679438e, 0x49b40821, 0xf61e2562, 0xc040b340, 0x265e5a51, 0xe9b6c7aa, 0xd62f105d,
        0x02441453, 0xd8a1e681, 0xe7d3fbc8, 0x21e1cde6, 0xc33707d6, 0xf4d50d87, 0x455a14ed,
        0xa9e3e905, 0xfcefa3f8, 0x676f02d9, 0x8d2a4c8a, 0xfffa3942, 0x8771f681, 0x6d9d6122,
        0xfde5380c, 0xa4beea44, 0x4bdecfa9, 0xf6bb4b60, 0xbebfbc70, 0x289b7ec6, 0xeaa127fa,
        0xd4ef3085, 0x04881d05, 0xd9d4d039, 0xe6db99e5, 0x1fa27cf8, 0xc4ac5665, 0xf4292244,
        0x432aff97, 0xab9423a7, 0xfc93a039, 0x655b59c3, 0x8f0ccc92, 0xffeff47d, 0x85845dd1,
        0x6fa87e4f, 0xfe2ce6e0, 0xa3014314, 0x4e0811a1, 0xf7537e82, 0xbd3af235, 0x2ad7d2bb,
        0xeb86d391,
    ];
    const S: [u32; 64] = [
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 5, 9, 14, 20, 5, 9, 14, 20, 5,
        9, 14, 20, 5, 9, 14, 20, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 6, 10,
        15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    ];

    let bit_len = (input.len() as u64).wrapping_mul(8);
    let mut msg = input.to_vec();
    msg.push(0x80);
    while (msg.len() % 64) != 56 {
        msg.push(0);
    }
    msg.extend_from_slice(&bit_len.to_le_bytes());

    let (mut a0, mut b0, mut c0, mut d0) =
        (0x67452301_u32, 0xefcdab89_u32, 0x98badcfe_u32, 0x10325476_u32);

    for chunk in msg.chunks_exact(64) {
        let mut m = [0_u32; 16];
        for (idx, word) in m.iter_mut().enumerate() {
            let off = idx * 4;
            *word = u32::from_le_bytes([
                chunk[off],
                chunk[off + 1],
                chunk[off + 2],
                chunk[off + 3],
            ]);
        }
        let (mut a, mut b, mut c, mut d) = (a0, b0, c0, d0);
        for i in 0..64 {
            let (f, g) = match i {
                0..=15 => ((b & c) | ((!b) & d), i),
                16..=31 => ((d & b) | ((!d) & c), (5 * i + 1) % 16),
                32..=47 => (b ^ c ^ d, (3 * i + 5) % 16),
                _ => (c ^ (b | (!d)), (7 * i) % 16),
            };
            let temp = d;
            d = c;
            c = b;
            let sum = a.wrapping_add(f).wrapping_add(K[i]).wrapping_add(m[g]);
            b = b.wrapping_add(sum.rotate_left(S[i]));
            a = temp;
        }
        a0 = a0.wrapping_add(a);
        b0 = b0.wrapping_add(b);
        c0 = c0.wrapping_add(c);
        d0 = d0.wrapping_add(d);
    }

    let mut digest = [0_u8; 16];
    digest[0..4].copy_from_slice(&a0.to_le_bytes());
    digest[4..8].copy_from_slice(&b0.to_le_bytes());
    digest[8..12].copy_from_slice(&c0.to_le_bytes());
    digest[12..16].copy_from_slice(&d0.to_le_bytes());
    digest.iter().map(|b| format!("{b:02x}")).collect()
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
    use velox_domain::model::passenger::IdentityType;

    #[test]
    fn md5_matches_rfc1321_vector() {
        assert_eq!(md5_hex(b"abc"), "900150983cd24fb0d6963f7d28e17f72");
    }

    #[test]
    fn parses_flight_search_and_builds_flat_booking_payload() {
        let raw = r#"{
          "data": {
            "isCaptcha": false,
            "needConfirm": false,
            "searchKey": "SK-999",
            "result": {
              "depart": {
                "selectedDate": [{
                  "searchId": 42,
                  "connectedFlight": [{
                    "depDate1_formatted": "05/12/2026",
                    "arrivDate_formatted": "05/12/2026",
                    "depTime_formatted": "06:20",
                    "arrivTime_formatted": "07:20",
                    "flightDepartPort_formatted": {"portcode":"ASB","portname":"Aşgabat","cityname":"Aşgabat","countryname":"TM"},
                    "flightArrPort_formatted": {"portcode":"KRW","portname":"Türkmenbaşy","cityname":"Türkmenbaşy","countryname":"TM"},
                    "duration_formatted": "01:00",
                    "flighSegDetails": {"flightNumber": "T5-241", "distance": 520},
                    "seat": 8,
                    "BookingClassList": [{
                      "bookingClassId": 777,
                      "cabin": "Economy",
                      "seat": 8,
                      "pricingInfo": {
                        "totalAmount": {"currency":{"code":"TMT"},"value": 250.50},
                        "ADLT": {"adultTotFareAmtVal": 250.50},
                        "CHLD": {"childTotFareAmtVal": 125.25}
                      },
                      "fareBaggageAllowance": {
                        "maxAllowedWeight": {"weight": 20, "unitOfMeasureCode": "KG"}
                      }
                    }]
                  }]
                }]
              }
            }
          }
        }"#;
        let parsed: RawFlightSearchEnvelope = serde_json::from_str(raw).unwrap();
        assert!(!parsed.data.is_captcha);
        assert_eq!(parsed.data.search_key, "SK-999");
        let seg = &parsed.data.result.unwrap().depart.unwrap().selected_date[0].connected_flight[0];
        let opt = to_cabin_option(&seg.booking_class_list[0]);
        assert_eq!(opt.price_dirham, 25_050);
        assert_eq!(opt.baggage_kg, 20);
        assert_eq!(opt.cabin, AirCabinClass::Economy);

        let today = NaiveDate::from_ymd_opt(2026, 11, 23).unwrap();
        let pax = vec![
            PassengerInput {
                name: "ALI".into(),
                surname: "WELIYEW".into(),
                dob: "1994-05-10".into(),
                gender: Gender::Male,
                tariff: Tariff::Adult,
                identity_type: IdentityType::Passport,
                identity_prefix: "I-AS".into(),
                identity_number: "123456".into(),
                nationality: None,
                passport_expiry: None,
            },
            PassengerInput {
                name: "AYNA".into(),
                surname: "WELIYEWA".into(),
                dob: "2024-01-15".into(),
                gender: Gender::Female,
                tariff: Tariff::Child,
                identity_type: IdentityType::BirthCertificate,
                identity_prefix: "I-AS".into(),
                identity_number: "654321".into(),
                nationality: None,
                passport_expiry: None,
            },
        ];
        let split = split_passenger_tariffs(&pax, today).unwrap();
        assert_eq!(split.adults.len(), 1);
        assert_eq!(split.infants.len(), 1);
        assert_eq!(split.seated_count(), 1);

        let payload = build_create_booking_json(
            "SK-999",
            "CK-1",
            "4821",
            42,
            777,
            "halkbank",
            &split,
            &ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            1,
            today,
        )
        .unwrap();
        assert_eq!(payload["adultname1"], "ALI");
        assert_eq!(payload["adultdob1"], "05/10/1994");
        assert_eq!(payload["adultdocser1"], "I-AS123456");
        assert_eq!(payload["infantname1"], "AYNA");
        assert_eq!(payload["infantdob1"], "01/15/2024");
        assert_eq!(payload["paymentType"], "halkbank");
        assert_eq!(payload["resident"], 1);
    }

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
