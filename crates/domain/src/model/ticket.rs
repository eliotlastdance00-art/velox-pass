use serde::{Deserialize, Serialize};

use super::money::Currency;
use super::transport::TransportMode;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum BankKind {
    AltynAsyr,
    SenagatBank,
}

impl BankKind {
    pub fn display_name(self) -> &'static str {
        match self {
            Self::AltynAsyr => "Altyn Asyr",
            Self::SenagatBank => "Senagat Bank",
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CardCredentials {
    pub bank: BankKind,
    pub pan: String,
    pub expiry_month: String,
    pub expiry_year: String,
    pub cardholder: String,
    pub cvc: String,
}

/// Summary of a locked reservation or confirmed trip across Rail & Air.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct HoldSummary {
    pub mode: TransportMode,
    /// Train number or flight number (`"606"`, `"T5-101"`).
    pub service_number: String,
    pub origin: String,
    pub destination: String,
    pub departure_at: String,
    pub arrival_at: String,
    /// Rail: `"Wagon 4 · Seats 12, 14"`; Air: `"Economy · PNR AB12CD"`.
    pub unit_label: String,
    pub total_dirham: u64,
    #[serde(default)]
    pub currency: Currency,
    #[serde(default)]
    pub display_amount_minor: Option<u64>,
    pub pnr_or_booking_code: Option<String>,
}

/// Temporary inventory lock (e.g. 3-min Rail seat lock or Air PNR hold) awaiting payment.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BookingHold {
    pub hold_id: String,
    pub checkout_url: String,
    pub bank: BankKind,
    pub md_order: Option<String>,
    pub total_dirham: u64,
    #[serde(default)]
    pub currency: Currency,
    #[serde(default)]
    pub display_amount_minor: Option<u64>,
    pub expires_at_unix: Option<i64>,
    pub summary: HoldSummary,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PaymentSessionInfo {
    pub remaining_secs: Option<i64>,
    pub is_paid: bool,
    pub amount_dirham: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AcsChallenge {
    pub bank: BankKind,
    pub action_url: String,
    pub masked_phone: Option<String>,
    pub hidden_fields: Vec<(String, String)>,
    pub otp_field_name: String,
    #[serde(default)]
    pub error_message: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum PaymentOutcome {
    Completed,
    Redirected { target_url: String },
    AcsOtpRequired { challenge: AcsChallenge },
    AcsFallbackRequired { action_url: String },
}

/// Confirmed digital ticket or boarding pass across Rail and Air.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TicketPass {
    pub ticket_id: String,
    pub booking_reference: String,
    pub mode: TransportMode,
    pub service_number: String,
    pub origin: String,
    pub destination: String,
    pub departure_at: String,
    pub arrival_at: String,
    pub passenger_name: String,
    pub unit_assignment: String,
    pub total_dirham: u64,
    #[serde(default)]
    pub currency: Currency,
    #[serde(default)]
    pub display_amount_minor: Option<u64>,
    pub qr_payload: String,
    pub status_label: String,
    #[serde(default)]
    pub pdf_url: Option<String>,
}
