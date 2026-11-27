use serde::{Deserialize, Serialize};

use super::offer::BookingCriteria;
use super::passenger::{ContactInfo, PassengerInput};
use super::ticket::{BankKind, BookingHold, HoldSummary};
use super::transport::{Locale, LocationId, TransportMode};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum TriggerMode {
    Immediate {
        poll_interval_sec: u64,
    },
    ScheduledAt {
        run_at_rfc3339: String,
        poll_interval_sec: u64,
    },
    MidnightRelease {
        window_sec: u64,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum PaymentPolicy {
    NotifyOnly,
    ReserveOnly {
        bank: BankKind,
    },
    AutoPay {
        card_profile_id: String,
        bank: BankKind,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TaskStatus {
    Pending,
    Running,
    BookingLocked,
    Paying,
    Completed,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SniperTaskConfig {
    pub mode: TransportMode,
    pub origin: LocationId,
    pub destination: LocationId,
    /// Ordered preference of `YYYY-MM-DD` travel dates (1..=7).
    pub travel_dates: Vec<String>,
    pub return_date: Option<String>,
    pub passengers: Vec<PassengerInput>,
    pub contact: ContactInfo,
    pub criteria: BookingCriteria,
    pub departure_time_min: Option<String>,
    pub departure_time_max: Option<String>,
    pub max_total_dirham: Option<u64>,
    pub trigger: TriggerMode,
    pub payment_policy: PaymentPolicy,
    pub locale: Locale,
    pub dry_run: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SniperTask {
    pub id: i64,
    pub name: String,
    pub status: TaskStatus,
    pub config: SniperTaskConfig,
    pub booking_hold: Option<BookingHold>,
    pub last_error: Option<String>,
    pub created_at_ts: i64,
    pub updated_at_ts: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum TaskOutcome {
    DryRunMatched {
        offer_id: String,
        estimated_dirham: u64,
    },
    AlertMatched {
        summary: HoldSummary,
    },
    BookingLocked {
        hold: BookingHold,
    },
    Completed {
        hold: BookingHold,
    },
    AcsFallbackPending {
        bank: BankKind,
        action_url: String,
    },
    Cancelled,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LogLevel {
    Info,
    Warn,
    Error,
}
