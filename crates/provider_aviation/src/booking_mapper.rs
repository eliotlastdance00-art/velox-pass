use std::collections::BTreeMap;

use chrono::{Datelike, NaiveDate};
use serde_json::{json, Value};
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCabinOption};
use velox_domain::model::passenger::{ContactInfo, Gender, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;

use crate::models::{RawBank, RawBookingClass, TM_TRIP_ONE_WAY};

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

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;
    use crate::models::RawFlightSearchEnvelope;
    use velox_domain::model::passenger::IdentityType;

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
}
