use serde::{Deserialize, Serialize};
use velox_domain::model::passenger::{Gender, IdentityType};

use crate::models::{BookingRecord, Journey, Pricing, SavedPassenger};

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct MobileTokenPair {
    pub access_token: String,
    pub refresh_token: String,
    #[serde(default)]
    pub device_id: String,
}

#[derive(Debug, Deserialize)]
pub struct MobileApiEnvelope<T> {
    pub success: bool,
    pub data: Option<T>,
    pub error: Option<MobileApiError>,
}

#[derive(Debug, Deserialize)]
pub struct MobileApiError {
    #[serde(default)]
    pub id: String,
    #[serde(default)]
    pub message: String,
    #[serde(default)]
    pub detail: Option<String>,
    #[serde(rename = "retryAfter", default)]
    pub retry_after: Option<u64>,
}

#[derive(Debug, Deserialize)]
pub struct MobileTokenData {
    pub token: MobileAuthToken,
}

#[derive(Debug, Deserialize)]
pub struct MobileAuthToken {
    pub access_token: String,
    pub refresh_token: String,
}

#[derive(Debug, Deserialize)]
pub struct MobileTripsData {
    #[serde(default)]
    pub trips: Vec<MobileTripSummary>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct MobileTripSummary {
    pub id: u64,
    #[serde(default)]
    pub wagon_types: Vec<MobileWagonType>,
    #[serde(default)]
    pub journeys: Vec<Journey>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct MobileWagonType {
    pub wagon_type_id: u64,
    #[serde(default)]
    pub wagon_type_title: String,
    #[serde(default)]
    pub has_seats: bool,
    #[serde(default)]
    pub price: f64,
}

#[derive(Debug, Deserialize)]
pub struct MobileTripDetailData {
    pub trip: MobileTripDetail,
}

#[derive(Debug, Deserialize)]
pub struct MobileTripDetail {
    #[serde(alias = "trip_id")]
    pub id: u64,
    #[serde(default)]
    pub journeys: Vec<Journey>,
}

#[derive(Debug, Deserialize)]
pub struct MobilePriceFormationData {
    #[serde(default)]
    pub price_formation: Option<Pricing>,
    #[serde(default)]
    pub pricing: Option<Pricing>,
}

#[derive(Debug, Deserialize)]
pub struct MobileBookingsData {
    #[serde(default)]
    pub bookings: Vec<BookingRecord>,
}

#[derive(Debug, Deserialize)]
pub struct MobileSavedPassengersData {
    #[serde(default)]
    pub passengers: Vec<MobileSavedPassenger>,
}

#[derive(Debug, Deserialize)]
pub struct MobileSavedPassenger {
    pub id: u64,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub surname: String,
    #[serde(default, alias = "birthday")]
    pub dob: String,
    #[serde(default)]
    pub gender: Option<Gender>,
    #[serde(default)]
    pub identity_type: String,
    #[serde(default)]
    pub identity_number: String,
}

impl From<MobileSavedPassenger> for SavedPassenger {
    fn from(p: MobileSavedPassenger) -> Self {
        let identity_type = match p.identity_type.trim() {
            "military_id" | "military_card" => IdentityType::MilitaryCard,
            "birth_certificate" => IdentityType::BirthCertificate,
            _ => IdentityType::Passport,
        };
        let (identity_prefix, identity_number) = split_identity_number(&p.identity_number);
        Self {
            id: p.id,
            name: p.name,
            surname: p.surname,
            dob: p.dob,
            gender: p.gender.unwrap_or(Gender::Male),
            identity_type,
            identity_prefix,
            identity_number,
        }
    }
}

fn split_identity_number(raw: &str) -> (String, String) {
    let trimmed = raw.trim();
    if let Some((prefix, num)) = trimmed.split_once(' ') {
        if !prefix.is_empty() && !num.is_empty() {
            return (prefix.trim().to_string(), num.trim().to_string());
        }
    }
    (String::new(), trimmed.to_string())
}
