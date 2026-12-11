use async_trait::async_trait;
use chrono::NaiveDate;

use crate::error::DomainError;
use crate::model::offer::{BookingCriteria, TripOffer};
use crate::model::passenger::{ContactInfo, PassengerInput};
use crate::model::task::{LogLevel, SniperTask, SniperTaskConfig, TaskStatus};
use crate::model::ticket::{
    BankKind, BookingHold, CardCredentials, PaymentOutcome, PaymentSessionInfo, TicketPass,
};
use crate::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, SearchQuota, TransportMode,
};

/// Transport adapter port implemented separately by `provider_railway` and `provider_aviation`.
#[async_trait]
pub trait TransportProvider: Send + Sync {
    fn mode(&self) -> TransportMode;

    /// Lightweight keep-alive & session validation without mutating booking state.
    async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError>;

    /// Validate whether a customer-authenticated session required to commit bookings is active.
    /// Defaults to `check_session_alive`; providers supporting guest search override this.
    async fn check_booking_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        self.check_session_alive(locale).await
    }

    /// Remaining search allowance for the logged-in customer.
    /// Defaults to "not reported" so a provider without a quota never blocks a search.
    async fn fetch_search_quota(
        &self,
        _locale: Locale,
    ) -> Result<Option<SearchQuota>, DomainError> {
        Ok(None)
    }

    /// Fetch schedule / 5-day radar entries.
    async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError>;

    /// Fetch candidate trips or flights matching the availability query.
    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError>;

    /// Probe an offer with provider-specific criteria (e.g. seat/compartment availability or fare check)
    /// and estimate total price in dirham before committing a booking hold.
    async fn evaluate_offer(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        locale: Locale,
    ) -> Result<Option<u64>, DomainError>;

    /// Create a temporary booking hold (seat lock or PNR hold) ready for checkout.
    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<BookingHold, DomainError>;

    /// Release an unpaid temporary booking hold (best-effort cancellation).
    async fn cancel_booking(&self, hold: &BookingHold, locale: Locale) -> Result<(), DomainError>;

    /// Fetch confirmed tickets / boarding passes for the logged-in account.
    async fn list_tickets(&self, locale: Locale) -> Result<Vec<TicketPass>, DomainError>;
}

/// Authentication port implemented per provider/platform.
#[async_trait]
pub trait AuthProvider: Send + Sync {
    async fn request_otp(&self, phone_digits: &str, locale: Locale) -> Result<(), DomainError>;
    async fn verify_otp(
        &self,
        phone_digits: &str,
        otp: &str,
        locale: Locale,
    ) -> Result<String, DomainError>;
    async fn logout(&self, locale: Locale) -> Result<(), DomainError>;
}

/// Payment gateway port implemented by `AltynAsyrGateway` and `SenagatGateway`.
#[async_trait]
pub trait PaymentGateway: Send + Sync {
    fn bank(&self) -> BankKind;

    async fn submit_card_payment(
        &self,
        hold: &BookingHold,
        card: &CardCredentials,
        locale: Locale,
    ) -> Result<PaymentOutcome, DomainError>;

    async fn submit_acs_otp(
        &self,
        action_url: &str,
        hidden_fields: &[(String, String)],
        otp_field_name: &str,
        otp_code: &str,
    ) -> Result<PaymentOutcome, DomainError>;

    async fn get_session_info(
        &self,
        md_order: &str,
        locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError>;
}

/// Persistence port for sniper tasks and structured audit logs.
#[async_trait]
pub trait TaskRepository: Send + Sync {
    async fn create_task(
        &self,
        name: &str,
        config: &SniperTaskConfig,
    ) -> Result<SniperTask, DomainError>;
    async fn get_task(&self, task_id: i64) -> Result<Option<SniperTask>, DomainError>;
    async fn list_tasks(&self) -> Result<Vec<SniperTask>, DomainError>;
    async fn claim_for_execution(&self, task_id: i64) -> Result<bool, DomainError>;
    async fn mark_booking_locked(
        &self,
        task_id: i64,
        hold: &BookingHold,
    ) -> Result<(), DomainError>;
    async fn mark_paying(&self, task_id: i64) -> Result<bool, DomainError>;
    async fn mark_completed(&self, task_id: i64) -> Result<(), DomainError>;
    async fn mark_failed(&self, task_id: i64, reason: &str) -> Result<(), DomainError>;
    async fn mark_cancelled(&self, task_id: i64) -> Result<(), DomainError>;
    async fn append_log(
        &self,
        task_id: i64,
        level: LogLevel,
        message: &str,
    ) -> Result<(), DomainError>;
}

/// Deterministic clock abstraction for zero-sleep unit testing.
#[async_trait]
pub trait Clock: Send + Sync {
    fn now_unix_ms(&self) -> i64;
    fn now_ashgabat_date(&self) -> NaiveDate;
    async fn sleep_ms(&self, ms: u64);
}

/// Host bridge for retrieving saved bank cards and bank 3DS SMS OTPs.
#[async_trait]
pub trait CheckoutHostBridge: Send + Sync {
    async fn load_card(&self, card_profile_id: &str) -> Result<CardCredentials, DomainError>;
    async fn await_bank_otp(
        &self,
        task_id: i64,
        bank: BankKind,
        masked_phone: Option<&str>,
        timeout_sec: u64,
    ) -> Result<String, DomainError>;
    async fn attempt_auto_relogin(&self, task_id: i64, locale: Locale)
        -> Result<bool, DomainError>;
}

/// Image captcha challenge produced by providers (e.g. Aviation `.tm`).
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CaptchaChallenge {
    pub key: String,
    pub image_png_bytes: Vec<u8>,
    pub kind: CaptchaKind,
    pub attempt: u8,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum CaptchaKind {
    Search,
    Booking,
}

impl CaptchaKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Search => "search",
            Self::Booking => "booking",
        }
    }
}

/// Interactive or automated solver port for provider image captchas.
#[async_trait]
pub trait CaptchaPrompt: Send + Sync {
    async fn solve_captcha(
        &self,
        challenge: &CaptchaChallenge,
        locale: Locale,
    ) -> Result<String, DomainError>;
}

/// Default non-interactive solver that fails fast with `DomainError::CaptchaRequired`.
pub struct RejectCaptchaPrompt;

#[async_trait]
impl CaptchaPrompt for RejectCaptchaPrompt {
    async fn solve_captcha(
        &self,
        challenge: &CaptchaChallenge,
        _locale: Locale,
    ) -> Result<String, DomainError> {
        Err(DomainError::CaptchaRequired {
            kind: challenge.kind.as_str().to_string(),
        })
    }
}

/// Observer sink for live UI/service updates.
pub trait TaskEventSink: Send + Sync {
    fn on_log(&self, task_id: i64, level: LogLevel, message: &str);
    fn on_status_changed(&self, task_id: i64, status: TaskStatus);
    fn on_booking_locked(&self, task_id: i64, hold: &BookingHold);
    fn on_acs_fallback(&self, task_id: i64, bank: BankKind, action_url: &str);
}

pub struct NoopEventSink;

impl TaskEventSink for NoopEventSink {
    fn on_log(&self, _task_id: i64, _level: LogLevel, _message: &str) {}
    fn on_status_changed(&self, _task_id: i64, _status: TaskStatus) {}
    fn on_booking_locked(&self, _task_id: i64, _hold: &BookingHold) {}
    fn on_acs_fallback(&self, _task_id: i64, _bank: BankKind, _action_url: &str) {}
}
