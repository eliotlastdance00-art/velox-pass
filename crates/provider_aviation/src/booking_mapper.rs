use std::collections::BTreeMap;

use chrono::{Datelike, NaiveDate};
use serde_json::{json, Value};
use velox_domain::error::DomainError;
use velox_domain::model::money::{Currency, CurrencyRates, Money};
use velox_domain::model::offer::{AirCabinClass, AirCabinOption};
use velox_domain::model::passenger::{ContactInfo, Gender, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;

use crate::models::{RawBank, RawBookingClass, RawCountry, TM_TRIP_ONE_WAY, TM_TRIP_ROUND_TRIP};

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

pub fn resolve_citizen_country_id(
    nationality: Option<&str>,
    countries: &[RawCountry],
    default_tm_id: i64,
) -> i64 {
    let Some(raw) = nationality.map(str::trim).filter(|s| !s.is_empty()) else {
        return default_tm_id;
    };
    if let Ok(id) = raw.parse::<i64>() {
        return id;
    }
    let lower = raw.to_lowercase();
    if let Some(found) = countries.iter().find(|c| {
        (!c.code.is_empty() && c.code.eq_ignore_ascii_case(raw))
            || c.name.to_lowercase() == lower
            || c.name.to_lowercase().contains(&lower)
    }) {
        return found.id;
    }
    default_tm_id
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

/// Split passengers into `.tm` tariff buckets per Turkmenistan Airlines rules:
/// `<5` -> up to 1 lap `infant` per adult (overflow into `child`), `5..12` -> `child`, `>=12` -> `adult`.
pub fn split_passenger_tariffs<'a>(
    passengers: &'a [PassengerInput],
    today: NaiveDate,
) -> Result<SplitPassengers<'a>, DomainError> {
    let mut adults = Vec::new();
    let mut children = Vec::new();
    let mut under_five = Vec::new();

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
            under_five.push(p);
        } else if age < 12 || p.tariff == Tariff::Child {
            children.push(p);
        } else {
            adults.push(p);
        }
    }

    if !under_five.is_empty() && adults.is_empty() {
        return Err(DomainError::InvalidForm(
            "an infant under 5 requires at least one accompanying adult passenger".into(),
        ));
    }

    let max_lap_infants = adults.len();
    let mut infants = Vec::with_capacity(under_five.len().min(max_lap_infants));
    for (idx, p) in under_five.into_iter().enumerate() {
        if idx < max_lap_infants {
            infants.push(p);
        } else {
            children.push(p);
        }
    }

    Ok(SplitPassengers {
        adults,
        children,
        infants,
    })
}

pub struct CreateBookingPayloadParams<'a> {
    pub search_key: &'a str,
    pub captcha_key: &'a str,
    pub captcha_api: &'a str,
    pub search_id: i64,
    pub booking_class_id: i64,
    pub return_leg: Option<(i64, i64)>,
    pub payment_type: &'a str,
    pub resident: bool,
    pub require_passport_expiry: bool,
    pub split: &'a SplitPassengers<'a>,
    pub contact: &'a ContactInfo,
    pub countries: &'a [RawCountry],
    pub default_tm_country_id: i64,
    pub today: NaiveDate,
}

/// Build the exact `CreateBooking` JSON payload (`resident = 1|0`, 1-based flat keys, `MM/dd/yyyy`).
pub fn build_create_booking_json(p: &CreateBookingPayloadParams<'_>) -> Result<Value, DomainError> {
    let mut map = BTreeMap::<String, Value>::new();
    map.insert("searchKey".into(), json!(p.search_key));
    map.insert("key".into(), json!(p.captcha_key));
    map.insert("captcha_api".into(), json!(p.captcha_api));
    if let Some((ret_search_id, ret_bc_id)) = p.return_leg {
        map.insert("tripType".into(), json!(TM_TRIP_ROUND_TRIP));
        map.insert("returnSearchId".into(), json!(ret_search_id));
        map.insert("returnBookingClassId".into(), json!(ret_bc_id));
    } else {
        map.insert("tripType".into(), json!(TM_TRIP_ONE_WAY));
    }
    map.insert("resident".into(), json!(if p.resident { 1 } else { 0 }));
    map.insert("searchId".into(), json!(p.search_id));
    map.insert("bookingClassId".into(), json!(p.booking_class_id));
    map.insert("paymentType".into(), json!(p.payment_type));

    let lead = p
        .split
        .adults
        .first()
        .or_else(|| p.split.children.first())
        .or_else(|| p.split.infants.first());
    let contact_name = lead.map(|x| x.name.trim()).unwrap_or("");
    let contact_surname = lead.map(|x| x.surname.trim()).unwrap_or("");
    let subscriber = if p.contact.phone_digits.starts_with("+") {
        p.contact.phone_digits.trim().to_string()
    } else {
        format!("+993{}", p.contact.phone_digits.trim())
    };
    map.insert("contactName".into(), json!(contact_name));
    map.insert("contactSurname".into(), json!(contact_surname));
    map.insert("contactEmail".into(), json!(p.contact.email.trim()));
    map.insert("subscriberNumber".into(), json!(subscriber));

    let default_exp = p
        .today
        .with_year(p.today.year() + 10)
        .unwrap_or(p.today)
        .format("%m/%d/%Y")
        .to_string();

    for (prefix, list) in [
        ("adult", &p.split.adults),
        ("child", &p.split.children),
        ("infant", &p.split.infants),
    ] {
        for (idx, pax) in list.iter().enumerate() {
            let one_based = idx + 1;
            let gender = match pax.gender {
                Gender::Male => "male",
                Gender::Female => "female",
            };
            let dob_wire = iso_to_mm_dd_yyyy(&pax.dob)?;
            let exp_wire = match pax.passport_expiry.as_deref() {
                Some(raw) if !raw.trim().is_empty() => iso_to_mm_dd_yyyy(raw)?,
                _ if p.require_passport_expiry => {
                    return Err(DomainError::InvalidForm(format!(
                        "international flights require passport expiry for {} {}",
                        pax.name, pax.surname
                    )));
                }
                _ => default_exp.clone(),
            };
            let citizen = resolve_citizen_country_id(
                pax.nationality.as_deref(),
                p.countries,
                p.default_tm_country_id,
            );
            let docser = format!(
                "{}{}",
                pax.identity_prefix.trim(),
                pax.identity_number.trim()
            );

            map.insert(format!("{prefix}gender{one_based}"), json!(gender));
            map.insert(format!("{prefix}name{one_based}"), json!(pax.name.trim()));
            map.insert(
                format!("{prefix}surname{one_based}"),
                json!(pax.surname.trim()),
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

pub fn raw_booking_class_currency(bc: &RawBookingClass) -> Currency {
    bc.pricing_info
        .as_ref()
        .and_then(|p| p.total_amount.as_ref())
        .and_then(|t| t.currency.as_ref())
        .map(|c| Currency::from_code_lossy(&c.code))
        .unwrap_or(Currency::Tmt)
}

pub fn to_cabin_option(bc: &RawBookingClass) -> AirCabinOption {
    to_cabin_option_with_rates(bc, CurrencyRates::default())
}

pub fn to_cabin_option_with_rates(bc: &RawBookingClass, rates: CurrencyRates) -> AirCabinOption {
    let price_val = bc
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
    let currency = raw_booking_class_currency(bc);
    let money = Money::from_major_f64(price_val, currency);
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
        price_dirham: money.to_tmt_dirham(rates),
        display_amount_minor: if currency == Currency::Tmt {
            None
        } else {
            Some(money.minor_units)
        },
        seats_left: bc.seat.unwrap_or(0).max(0) as usize,
        baggage_kg,
        refundable: true,
    }
}
