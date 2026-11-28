use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTask, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::transport::LocationId;
use velox_infra_sqlite::TaskLogEntry;

use crate::dto_common::{FfiBankKind, FfiLocale, FfiTransportMode};
use crate::dto_passenger::{FfiBookingCriteria, FfiContactInfo, FfiPassengerInput};
use crate::dto_payment::{FfiBookingHold, FfiHoldSummary};

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiTriggerMode {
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

impl From<FfiTriggerMode> for TriggerMode {
    fn from(v: FfiTriggerMode) -> Self {
        match v {
            FfiTriggerMode::Immediate { poll_interval_sec } => {
                Self::Immediate { poll_interval_sec }
            }
            FfiTriggerMode::ScheduledAt {
                run_at_rfc3339,
                poll_interval_sec,
            } => Self::ScheduledAt {
                run_at_rfc3339,
                poll_interval_sec,
            },
            FfiTriggerMode::MidnightRelease { window_sec } => Self::MidnightRelease { window_sec },
        }
    }
}

impl From<TriggerMode> for FfiTriggerMode {
    fn from(v: TriggerMode) -> Self {
        match v {
            TriggerMode::Immediate { poll_interval_sec } => Self::Immediate { poll_interval_sec },
            TriggerMode::ScheduledAt {
                run_at_rfc3339,
                poll_interval_sec,
            } => Self::ScheduledAt {
                run_at_rfc3339,
                poll_interval_sec,
            },
            TriggerMode::MidnightRelease { window_sec } => Self::MidnightRelease { window_sec },
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiPaymentPolicy {
    NotifyOnly,
    ReserveOnly {
        bank: FfiBankKind,
    },
    AutoPay {
        card_profile_id: String,
        bank: FfiBankKind,
    },
}

impl From<FfiPaymentPolicy> for PaymentPolicy {
    fn from(v: FfiPaymentPolicy) -> Self {
        match v {
            FfiPaymentPolicy::NotifyOnly => Self::NotifyOnly,
            FfiPaymentPolicy::ReserveOnly { bank } => Self::ReserveOnly { bank: bank.into() },
            FfiPaymentPolicy::AutoPay {
                card_profile_id,
                bank,
            } => Self::AutoPay {
                card_profile_id,
                bank: bank.into(),
            },
        }
    }
}

impl From<PaymentPolicy> for FfiPaymentPolicy {
    fn from(v: PaymentPolicy) -> Self {
        match v {
            PaymentPolicy::NotifyOnly => Self::NotifyOnly,
            PaymentPolicy::ReserveOnly { bank } => Self::ReserveOnly { bank: bank.into() },
            PaymentPolicy::AutoPay {
                card_profile_id,
                bank,
            } => Self::AutoPay {
                card_profile_id,
                bank: bank.into(),
            },
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiTaskStatus {
    Pending,
    Running,
    BookingLocked,
    Paying,
    Completed,
    Failed,
    Cancelled,
}

impl From<TaskStatus> for FfiTaskStatus {
    fn from(v: TaskStatus) -> Self {
        match v {
            TaskStatus::Pending => Self::Pending,
            TaskStatus::Running => Self::Running,
            TaskStatus::BookingLocked => Self::BookingLocked,
            TaskStatus::Paying => Self::Paying,
            TaskStatus::Completed => Self::Completed,
            TaskStatus::Failed => Self::Failed,
            TaskStatus::Cancelled => Self::Cancelled,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLogLevel {
    Info,
    Warn,
    Error,
}

impl From<LogLevel> for FfiLogLevel {
    fn from(v: LogLevel) -> Self {
        match v {
            LogLevel::Info => Self::Info,
            LogLevel::Warn => Self::Warn,
            LogLevel::Error => Self::Error,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSniperTaskConfig {
    pub mode: FfiTransportMode,
    pub origin: String,
    pub destination: String,
    pub travel_dates: Vec<String>,
    pub return_date: Option<String>,
    pub passengers: Vec<FfiPassengerInput>,
    pub contact: FfiContactInfo,
    pub criteria: FfiBookingCriteria,
    pub departure_time_min: Option<String>,
    pub departure_time_max: Option<String>,
    pub max_total_dirham: Option<u64>,
    pub trigger: FfiTriggerMode,
    pub payment_policy: FfiPaymentPolicy,
    pub locale: FfiLocale,
    pub dry_run: bool,
}

impl From<FfiSniperTaskConfig> for SniperTaskConfig {
    fn from(c: FfiSniperTaskConfig) -> Self {
        let mut criteria: velox_domain::model::offer::BookingCriteria = c.criteria.into();
        if let velox_domain::model::offer::BookingCriteria::Rail(ref mut rc) = criteria {
            if rc.departure_time_min.is_none() {
                rc.departure_time_min = c.departure_time_min.clone();
            }
            if rc.departure_time_max.is_none() {
                rc.departure_time_max = c.departure_time_max.clone();
            }
        }
        Self {
            mode: c.mode.into(),
            origin: LocationId::new(c.origin),
            destination: LocationId::new(c.destination),
            travel_dates: c.travel_dates,
            return_date: c.return_date,
            passengers: c.passengers.into_iter().map(Into::into).collect(),
            contact: c.contact.into(),
            criteria,
            departure_time_min: c.departure_time_min,
            departure_time_max: c.departure_time_max,
            max_total_dirham: c.max_total_dirham,
            trigger: c.trigger.into(),
            payment_policy: c.payment_policy.into(),
            locale: c.locale.into(),
            dry_run: c.dry_run,
        }
    }
}

impl From<SniperTaskConfig> for FfiSniperTaskConfig {
    fn from(c: SniperTaskConfig) -> Self {
        Self {
            mode: c.mode.into(),
            origin: c.origin.0,
            destination: c.destination.0,
            travel_dates: c.travel_dates,
            return_date: c.return_date,
            passengers: c.passengers.into_iter().map(Into::into).collect(),
            contact: c.contact.into(),
            criteria: c.criteria.into(),
            departure_time_min: c.departure_time_min,
            departure_time_max: c.departure_time_max,
            max_total_dirham: c.max_total_dirham,
            trigger: c.trigger.into(),
            payment_policy: c.payment_policy.into(),
            locale: c.locale.into(),
            dry_run: c.dry_run,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSniperTask {
    pub id: i64,
    pub name: String,
    pub status: FfiTaskStatus,
    pub config: FfiSniperTaskConfig,
    pub booking_hold: Option<FfiBookingHold>,
    pub last_error: Option<String>,
    pub created_at_ts: i64,
    pub updated_at_ts: i64,
}

impl From<SniperTask> for FfiSniperTask {
    fn from(t: SniperTask) -> Self {
        Self {
            id: t.id,
            name: t.name,
            status: t.status.into(),
            config: t.config.into(),
            booking_hold: t.booking_hold.map(Into::into),
            last_error: t.last_error,
            created_at_ts: t.created_at_ts,
            updated_at_ts: t.updated_at_ts,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTaskLogEntry {
    pub id: i64,
    pub task_id: i64,
    pub ts: i64,
    pub level: FfiLogLevel,
    pub message: String,
}

impl From<TaskLogEntry> for FfiTaskLogEntry {
    fn from(l: TaskLogEntry) -> Self {
        Self {
            id: l.id,
            task_id: l.task_id,
            ts: l.ts,
            level: l.level.into(),
            message: l.message,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiTaskOutcome {
    DryRunMatched {
        offer_id: String,
        estimated_dirham: u64,
    },
    AlertMatched {
        summary: FfiHoldSummary,
    },
    BookingLocked {
        hold: FfiBookingHold,
    },
    Completed {
        hold: FfiBookingHold,
    },
    AcsFallbackPending {
        bank: FfiBankKind,
        action_url: String,
    },
    Cancelled,
}

impl From<TaskOutcome> for FfiTaskOutcome {
    fn from(o: TaskOutcome) -> Self {
        match o {
            TaskOutcome::DryRunMatched {
                offer_id,
                estimated_dirham,
            } => Self::DryRunMatched {
                offer_id,
                estimated_dirham,
            },
            TaskOutcome::AlertMatched { summary } => Self::AlertMatched {
                summary: summary.into(),
            },
            TaskOutcome::BookingLocked { hold } => Self::BookingLocked { hold: hold.into() },
            TaskOutcome::Completed { hold } => Self::Completed { hold: hold.into() },
            TaskOutcome::AcsFallbackPending { bank, action_url } => Self::AcsFallbackPending {
                bank: bank.into(),
                action_url,
            },
            TaskOutcome::Cancelled => Self::Cancelled,
        }
    }
}
