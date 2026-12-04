use serde::{Deserialize, Serialize};
use thiserror::Error;

/// Unified, provider-agnostic domain error taxonomy.
///
/// Both Railway and Aviation adapters translate protocol/HTML/API errors into these
/// structured variants so the application layer and UI handle retries, relogin,
/// rate-limits, and payment errors uniformly.
#[derive(Debug, Error, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum DomainError {
    #[error("Invalid Turkmen phone number")]
    BadPhone,

    #[error("Invalid operator code (must start with 61–65 or 71)")]
    BadOperatorCode,

    #[error("Invalid or expired OTP code")]
    WrongOtp,

    #[error("Image captcha required ({kind})")]
    CaptchaRequired { kind: String },

    #[error("Invalid image captcha solution")]
    InvalidCaptcha,

    #[error("Rate limited (retry after {retry_after_sec:?}s)")]
    RateLimited { retry_after_sec: Option<u64> },

    #[error("Session expired; login required")]
    SessionExpired,

    #[error("Account or user not found")]
    UserNotFound,

    #[error("Invalid credentials or account not registered")]
    InvalidCredentials,

    #[error("Selected inventory (seat or fare) was just taken")]
    InventoryTaken,

    #[error("Selected inventory count does not match passenger count")]
    InventoryMismatch,

    #[error("Midnight release window expired with no matching availability")]
    MidnightWindowExpired,

    #[error("Trip or flight has already departed")]
    TripDeparted,

    #[error("Invalid form or passenger data: {0}")]
    InvalidForm(String),

    #[error("Total price ({actual_dirham} tenne) exceeds configured max ({max_dirham} tenne)")]
    PriceLimitExceeded { actual_dirham: u64, max_dirham: u64 },

    #[error("Insufficient funds on card")]
    InsufficientFunds,

    #[error("Bank card has expired")]
    CardExpired,

    #[error("Invalid card number, expiry, or CVC")]
    InvalidCard,

    #[error("Card payment declined by issuing bank")]
    CardDeclined,

    #[error("Payment hold expired or order cancelled")]
    PaymentExpired,

    #[error("Order has already been paid")]
    OrderAlreadyPaid,

    #[error("Too many wrong 3DS OTP attempts")]
    OtpAttemptsExceeded,

    #[error("Payment gateway error: {0}")]
    PaymentError(String),

    #[error("Transport provider not registered: {0}")]
    ProviderNotRegistered(String),

    #[error("Operation cancelled")]
    Cancelled,

    #[error("Network or protocol error: {0}")]
    Protocol(String),

    #[error("Internal engine error: {0}")]
    Internal(String),
}

impl DomainError {
    pub fn is_retryable(&self) -> bool {
        matches!(
            self,
            Self::RateLimited { .. }
                | Self::Protocol(_)
                | Self::InventoryTaken
                | Self::InvalidCaptcha
        )
    }

    pub fn is_session_expired(&self) -> bool {
        matches!(self, Self::SessionExpired)
    }
}

#[cfg(test)]
mod tests {
    use super::DomainError;

    #[test]
    fn retryable_errors_include_transient_and_captcha_failures() {
        let rate_limited = DomainError::RateLimited {
            retry_after_sec: Some(30),
        };
        assert!(rate_limited.is_retryable());
        assert!(DomainError::Protocol("timeout".into()).is_retryable());
        assert!(DomainError::InventoryTaken.is_retryable());
        assert!(DomainError::InvalidCaptcha.is_retryable());

        assert!(!DomainError::SessionExpired.is_retryable());
        assert!(!DomainError::WrongOtp.is_retryable());
        assert!(!DomainError::BadPhone.is_retryable());
    }
}
