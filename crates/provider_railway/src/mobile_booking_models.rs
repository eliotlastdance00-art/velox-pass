use std::collections::BTreeMap;

use serde::{Deserialize, Deserializer, Serialize, Serializer};
use serde_json::{Map, Value};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;

use crate::models::{BookingExtras, BookingRecord, JourneySelection, SeatRef};
use velox_domain::policy::validation::normalize_turkmen_phone;

pub fn mobile_api_client_for_bank(bank: BankKind) -> &'static str {
    match bank {
        BankKind::AltynAsyr => "android",
        BankKind::SenagatBank => "senagat-android",
    }
}

pub fn mobile_identity_type(kind: IdentityType) -> &'static str {
    match kind {
        IdentityType::Passport => "passport",
        IdentityType::MilitaryCard => "military_id",
        IdentityType::BirthCertificate => "birth_certificate",
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct MobileBookingContact {
    pub main_contact: String,
    pub mobile: String,
    pub email: String,
}

impl MobileBookingContact {
    pub fn from_contact(contact: &ContactInfo, passengers: &[PassengerInput]) -> Self {
        let mobile = normalize_turkmen_phone(&contact.phone_digits)
            .map(|local8| format!("+993{local8}"))
            .unwrap_or_else(|_| contact.phone_digits.trim().to_string());
        let main_contact = passengers
            .first()
            .map(|p| {
                format!("{} {}", p.name.trim(), p.surname.trim())
                    .trim()
                    .to_string()
            })
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| mobile.clone());
        Self {
            main_contact,
            mobile,
            email: contact.email.trim().to_string(),
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct MobileBookingPassenger {
    pub name: String,
    pub surname: String,
    pub dob: String,
    pub gender: Gender,
    pub tariff: Tariff,
    pub identity_type: &'static str,
    pub identity_number: String,
}

impl From<&PassengerInput> for MobileBookingPassenger {
    fn from(p: &PassengerInput) -> Self {
        let prefix = p.identity_prefix.trim();
        let num = p.identity_number.trim();
        let identity_number = if prefix.is_empty() {
            num.to_string()
        } else {
            format!("{prefix}{num}")
        };
        Self {
            name: p.name.trim().to_string(),
            surname: p.surname.trim().to_string(),
            dob: p.dob.trim().to_string(),
            gender: p.gender,
            tariff: p.tariff,
            identity_type: mobile_identity_type(p.identity_type),
            identity_number,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct MobileJourneySelection {
    pub id: u64,
    pub trip_id: u64,
    pub seats: Vec<SeatRef>,
}

impl From<&JourneySelection> for MobileJourneySelection {
    fn from(j: &JourneySelection) -> Self {
        Self {
            id: j.id,
            trip_id: j.trip_id,
            seats: j.seats.clone(),
        }
    }
}

/// Matches `BookingDirectionSerializer` from `classes6.dex`:
/// emits `"selected_journeys"` plus every key of `extras` flattened at the top level.
#[derive(Debug, Clone)]
pub struct MobileBookingDirection {
    pub selected_journeys: Vec<MobileJourneySelection>,
    pub extras: BTreeMap<String, Value>,
}

impl MobileBookingDirection {
    pub fn from_leg(journeys: &[JourneySelection], extras: &BookingExtras) -> Self {
        let mut map = BTreeMap::new();
        map.insert(
            "bedding_type".to_string(),
            Value::String(extras.bedding_type.clone()),
        );
        map.insert(
            "has_media_wifi".to_string(),
            Value::Bool(extras.has_media_wifi),
        );
        map.insert(
            "has_hygienic_supplies".to_string(),
            Value::Bool(extras.has_hygienic_supplies),
        );
        Self {
            selected_journeys: journeys.iter().map(MobileJourneySelection::from).collect(),
            extras: map,
        }
    }
}

impl Serialize for MobileBookingDirection {
    fn serialize<S: Serializer>(&self, serializer: S) -> Result<S::Ok, S::Error> {
        let mut obj = Map::with_capacity(1 + self.extras.len());
        let journeys_val =
            serde_json::to_value(&self.selected_journeys).map_err(serde::ser::Error::custom)?;
        obj.insert("selected_journeys".to_string(), journeys_val);
        for (k, v) in &self.extras {
            obj.insert(k.clone(), v.clone());
        }
        obj.serialize(serializer)
    }
}

#[derive(Debug, Clone, Serialize)]
pub struct MobileCreateBookingRequest {
    pub api_client: String,
    pub contact: MobileBookingContact,
    pub outbound: MobileBookingDirection,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub inbound: Option<MobileBookingDirection>,
    pub passengers: Vec<MobileBookingPassenger>,
}

#[derive(Debug, Deserialize)]
pub struct MobileCreateBookingData {
    pub booking: MobileBookingCreated,
}

#[derive(Debug, Deserialize)]
pub struct MobileBookingCreated {
    #[serde(default)]
    pub booking_number: String,
    #[serde(default)]
    pub expire_time: Option<String>,
    #[serde(rename = "formUrl", alias = "form_url", default)]
    pub form_url: String,
    #[serde(rename = "orderNumber", alias = "order_number", default)]
    pub order_number: Option<String>,
}

pub fn deserialize_tickets_data<'de, D>(deserializer: D) -> Result<Vec<BookingRecord>, D::Error>
where
    D: Deserializer<'de>,
{
    #[derive(Deserialize)]
    #[serde(untagged)]
    enum Wrapper {
        Bookings { bookings: Vec<BookingRecord> },
        Tickets { tickets: Vec<BookingRecord> },
        List(Vec<BookingRecord>),
    }
    match Wrapper::deserialize(deserializer)? {
        Wrapper::Bookings { bookings } => Ok(bookings),
        Wrapper::Tickets { tickets } => Ok(tickets),
        Wrapper::List(list) => Ok(list),
    }
}

#[derive(Debug, Deserialize)]
pub struct MobileTicketsData(
    #[serde(deserialize_with = "deserialize_tickets_data")] pub Vec<BookingRecord>,
);

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;
    use crate::mobile_models::MobileSavedPassenger;
    use crate::models::SavedPassenger;

    #[test]
    fn serializes_direction_with_flattened_extras_and_snake_case_journeys() {
        let journeys = vec![JourneySelection {
            id: 9021717,
            trip_id: 9021714,
            seats: vec![SeatRef {
                id: 50,
                train_wagon_id: 452634,
            }],
        }];
        let dir = MobileBookingDirection::from_leg(&journeys, &BookingExtras::minimal(3));
        let json = serde_json::to_value(&dir).unwrap();
        assert_eq!(json["bedding_type"], "bedding");
        assert_eq!(json["has_media_wifi"], false);
        assert_eq!(json["has_hygienic_supplies"], false);
        assert_eq!(json["selected_journeys"][0]["trip_id"], 9021714);
        assert_eq!(
            json["selected_journeys"][0]["seats"][0]["train_wagon_id"],
            452634
        );
    }

    #[test]
    fn maps_military_card_to_military_id_in_booking_and_back_in_saved_passengers() {
        let input = PassengerInput {
            name: "Maksat".into(),
            surname: "Berdiyev".into(),
            dob: "1995-03-14".into(),
            gender: Gender::Male,
            tariff: Tariff::Adult,
            identity_type: IdentityType::MilitaryCard,
            identity_prefix: "I-AS".into(),
            identity_number: "123456".into(),
            nationality: None,
            passport_expiry: None,
        };
        let wire = MobileBookingPassenger::from(&input);
        assert_eq!(wire.identity_type, "military_id");
        assert_eq!(wire.identity_number, "I-AS123456");

        let saved_json = r#"{
            "id": 42,
            "name": "Maksat",
            "surname": "Berdiyev",
            "dob": "1995-03-14",
            "gender": "male",
            "identity_type": "military_id",
            "identity_number": "I-AS 123456"
        }"#;
        let saved: MobileSavedPassenger = serde_json::from_str(saved_json).unwrap();
        let converted = SavedPassenger::from(saved);
        assert_eq!(converted.identity_type, IdentityType::MilitaryCard);
        assert_eq!(converted.identity_prefix, "I-AS");
        assert_eq!(converted.identity_number, "123456");
    }
}
