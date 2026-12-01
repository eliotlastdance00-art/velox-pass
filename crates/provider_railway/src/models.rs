use serde::{Deserialize, Serialize};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::Locale;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Station {
    pub id: u64,
    pub title: String,
    pub title_tm: String,
    pub title_ru: String,
    pub title_en: String,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

impl Station {
    pub fn localized_title(&self, locale: Locale) -> &str {
        match locale {
            Locale::Tk => &self.title_tm,
            Locale::Ru => &self.title_ru,
            Locale::En => &self.title_en,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct SeatCoord {
    pub label: String,
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct WagonLayout {
    pub width: f64,
    pub height: f64,
    pub seats: Vec<SeatCoord>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct Seat {
    pub id: u64,
    pub label: String,
    pub level: String,
    pub available: bool,
}

impl Seat {
    pub fn tier(&self) -> u8 {
        self.level.trim().parse::<u8>().unwrap_or(99)
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct TrainWagon {
    pub id: u64,
    pub number: u32,
    pub wagon_type_title: String,
    pub wagon_type_id: u64,
    pub layout_map: String,
    pub seats: Vec<Seat>,
}

impl TrainWagon {
    pub fn layout_code(&self) -> Option<&str> {
        self.layout_map
            .rsplit('/')
            .next()
            .and_then(|file| file.strip_suffix(".svg"))
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Journey {
    pub id: u64,
    pub source: String,
    pub destination: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub travel_time: u32,
    pub train_run_number: String,
    pub service_type_id: u64,
    pub service_type_title: String,
    pub distance: u32,
    #[serde(default)]
    pub train_wagons: Vec<TrainWagon>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Trip {
    pub trip_id: u64,
    pub journeys: Vec<Journey>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct PriceLine {
    pub id: u64,
    pub title: String,
    pub adult_amount: f64,
    pub child_amount: f64,
    pub total: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct OptionalExtraOption {
    pub id: u64,
    pub string_value: String,
    pub title: String,
    pub amount: f64,
    pub total: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct OptionalExtra {
    pub id: u64,
    pub title: String,
    pub amount: f64,
    pub total: f64,
    pub key: String,
    #[serde(rename = "type")]
    pub kind: String,
    pub string_default_value: String,
    #[serde(default)]
    pub options: Vec<OptionalExtraOption>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct Pricing {
    pub wagon_type_id: u64,
    pub wagon_type_name: String,
    pub adult: u32,
    pub child: u32,
    #[serde(default)]
    pub required: Vec<PriceLine>,
    #[serde(default)]
    pub optional: Vec<OptionalExtra>,
    pub grand_total: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct SeatRef {
    pub id: u64,
    pub train_wagon_id: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct JourneySelection {
    pub id: u64,
    pub trip_id: u64,
    pub seats: Vec<SeatRef>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct BookingExtras {
    pub bedding_type: String,
    pub has_media_wifi: bool,
    pub has_hygienic_supplies: bool,
}

impl BookingExtras {
    pub fn minimal(wagon_type_id: u64) -> Self {
        Self {
            bedding_type: "bedding".to_string(),
            has_media_wifi: false,
            has_hygienic_supplies: wagon_type_id == 5,
        }
    }

    pub fn standard(wagon_type_id: u64) -> Self {
        Self {
            bedding_type: "bedding".to_string(),
            has_media_wifi: true,
            has_hygienic_supplies: wagon_type_id >= 4,
        }
    }
}

pub fn railway_api_client_for_bank(bank: BankKind) -> &'static str {
    match bank {
        BankKind::AltynAsyr => "web",
        BankKind::SenagatBank => "senagat-web",
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct RailwayPassengerWire {
    pub name: String,
    pub surname: String,
    pub dob: String,
    pub gender: Gender,
    pub tariff: velox_domain::model::passenger::Tariff,
    pub identity_type: IdentityType,
    pub identity_prefix: String,
    pub identity_number: String,
}

impl From<&PassengerInput> for RailwayPassengerWire {
    fn from(p: &PassengerInput) -> Self {
        Self {
            name: p.name.clone(),
            surname: p.surname.clone(),
            dob: p.dob.clone(),
            gender: p.gender,
            tariff: p.tariff,
            identity_type: p.identity_type,
            identity_prefix: p.identity_prefix.clone(),
            identity_number: p.identity_number.clone(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct RailwayContactWire {
    pub phone_digits: String,
    pub email: String,
}

impl From<&ContactInfo> for RailwayContactWire {
    fn from(c: &ContactInfo) -> Self {
        Self {
            phone_digits: c.phone_digits.clone(),
            email: c.email.clone(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CreateBookingRequest {
    pub passengers: Vec<RailwayPassengerWire>,
    pub contact: RailwayContactWire,
    pub outbound_journeys: Vec<JourneySelection>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub inbound_journeys: Option<Vec<JourneySelection>>,
    pub wagon_type_id: u64,
    pub api_client: String,
    pub outbound_extras: BookingExtras,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub inbound_extras: Option<BookingExtras>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct CheckoutLeg {
    pub key: String,
    pub trip: Trip,
    #[serde(default)]
    pub pricing: Option<Pricing>,
    #[serde(rename = "wagonTypeId", default)]
    pub wagon_type_id: Option<u64>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct SavedPassenger {
    pub id: u64,
    pub name: String,
    pub surname: String,
    pub dob: String,
    pub gender: Gender,
    pub identity_type: IdentityType,
    #[serde(default)]
    pub identity_prefix: String,
    pub identity_number: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct CheckoutPageData {
    pub legs: Vec<CheckoutLeg>,
    #[serde(default)]
    pub saved_passengers: Vec<SavedPassenger>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct TripOption {
    pub trip_id: u64,
    pub wagon_type_id: u64,
    pub adult: u32,
    pub child: u32,
    pub source_id: u64,
    pub destination_id: u64,
    pub date: String,
    pub inbound_date: Option<String>,
    pub checkout_path: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct PnrRecord {
    pub id: u64,
    pub source: String,
    pub destination: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub train_run_number: String,
    pub wagon_type_title: String,
    pub wagon_number: serde_json::Value,
    pub seat_label: String,
    pub status: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct TicketPassenger {
    pub name: Option<String>,
    pub surname: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct TicketRecord {
    pub passenger: TicketPassenger,
    #[serde(default)]
    pub pnrs: Vec<PnrRecord>,
    #[serde(default)]
    pub qr_code: Option<String>,
    #[serde(default)]
    pub pdf_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct BookingPaymentRecord {
    pub payment_type: String,
    pub payment_date: String,
    #[serde(default)]
    pub details: Option<String>,
    #[serde(default)]
    pub amount: Option<f64>,
}

#[derive(Debug, Deserialize)]
pub(crate) struct RawCreateBookingData {
    #[serde(rename = "formUrl")]
    pub(crate) form_url: String,
    #[serde(rename = "customPage", default)]
    pub(crate) _custom_page: bool,
}

#[derive(Debug, Default, Deserialize)]
pub struct RequestOtpResult {
    #[serde(rename = "hasUser", default)]
    pub has_user: bool,
    #[serde(rename = "isVerified", default)]
    pub is_verified: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
pub struct BookingRecord {
    pub booking_number: String,
    pub total_price: f64,
    #[serde(default)]
    pub tickets: Vec<TicketRecord>,
    #[serde(default)]
    pub payments: Vec<BookingPaymentRecord>,
}
