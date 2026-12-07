use std::sync::Arc;

use async_trait::async_trait;
use parking_lot::RwLock;
use velox_domain::error::DomainError;
use velox_domain::model::ticket::{BankKind, CardCredentials};
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CaptchaChallenge, CaptchaPrompt, CheckoutHostBridge, TaskEventSink};
use velox_infra_http::{NativeHttpBridge, NativeHttpRequest, NativeHttpResponse};

use crate::dto_common::{
    FfiBankKind, FfiCaptchaChallenge, FfiHttpHeader, FfiLocale, FfiNativeHttpRequest,
    FfiNativeHttpResponse,
};
use crate::dto_payment::{FfiBookingHold, FfiCardCredentials};
use crate::dto_tasks::{FfiLogLevel, FfiTaskStatus};
use crate::error::FfiError;

#[uniffi::export(callback_interface)]
pub trait FfiTaskEventListener: Send + Sync {
    fn on_log(&self, task_id: i64, level: FfiLogLevel, message: String);
    fn on_status_changed(&self, task_id: i64, status: FfiTaskStatus);
    fn on_booking_locked(&self, task_id: i64, hold: FfiBookingHold);
    fn on_acs_fallback(&self, task_id: i64, bank: FfiBankKind, action_url: String);
}

#[uniffi::export(callback_interface)]
pub trait FfiCheckoutHost: Send + Sync {
    fn load_card(&self, card_profile_id: String) -> Result<FfiCardCredentials, FfiError>;
    fn await_bank_otp(
        &self,
        task_id: i64,
        bank: FfiBankKind,
        masked_phone: Option<String>,
        timeout_sec: u64,
    ) -> Result<String, FfiError>;
    fn attempt_auto_relogin(&self, task_id: i64, locale: FfiLocale) -> Result<bool, FfiError>;
}

#[uniffi::export(callback_interface)]
pub trait FfiCaptchaSolver: Send + Sync {
    fn solve_captcha(
        &self,
        challenge: FfiCaptchaChallenge,
        locale: FfiLocale,
    ) -> Result<String, FfiError>;
}

#[uniffi::export(callback_interface)]
pub trait FfiNativeHttpTransport: Send + Sync {
    fn execute(&self, request: FfiNativeHttpRequest) -> Result<FfiNativeHttpResponse, FfiError>;
}

pub struct ListenerBridge {
    inner: Arc<dyn FfiTaskEventListener>,
}

impl ListenerBridge {
    pub fn new(inner: Arc<dyn FfiTaskEventListener>) -> Self {
        Self { inner }
    }
}

impl TaskEventSink for ListenerBridge {
    fn on_log(&self, task_id: i64, level: velox_domain::model::task::LogLevel, message: &str) {
        self.inner
            .on_log(task_id, level.into(), message.to_string());
    }

    fn on_status_changed(&self, task_id: i64, status: velox_domain::model::task::TaskStatus) {
        self.inner.on_status_changed(task_id, status.into());
    }

    fn on_booking_locked(&self, task_id: i64, hold: &velox_domain::model::ticket::BookingHold) {
        self.inner.on_booking_locked(task_id, hold.clone().into());
    }

    fn on_acs_fallback(&self, task_id: i64, bank: BankKind, action_url: &str) {
        self.inner
            .on_acs_fallback(task_id, bank.into(), action_url.to_string());
    }
}

pub struct CheckoutHostAdapter {
    inner: Arc<dyn FfiCheckoutHost>,
}

impl CheckoutHostAdapter {
    pub fn new(inner: Arc<dyn FfiCheckoutHost>) -> Self {
        Self { inner }
    }
}

fn ffi_err_to_domain(err: FfiError) -> DomainError {
    match err {
        FfiError::BadPhone { .. } => DomainError::BadPhone,
        FfiError::BadOperatorCode { .. } => DomainError::BadOperatorCode,
        FfiError::WrongOtp { .. } => DomainError::WrongOtp,
        FfiError::CaptchaRequired { kind, .. } => DomainError::CaptchaRequired { kind },
        FfiError::InvalidCaptcha { .. } => DomainError::InvalidCaptcha,
        FfiError::RateLimited {
            retry_after_sec, ..
        } => DomainError::RateLimited { retry_after_sec },
        FfiError::SessionExpired { .. } => DomainError::SessionExpired,
        FfiError::UserNotFound { .. } => DomainError::UserNotFound,
        FfiError::InvalidCredentials { .. } => DomainError::InvalidCredentials,
        FfiError::InventoryTaken { .. } => DomainError::InventoryTaken,
        FfiError::InventoryMismatch { .. } => DomainError::InventoryMismatch,
        FfiError::MidnightWindowExpired { .. } => DomainError::MidnightWindowExpired,
        FfiError::TripDeparted { .. } => DomainError::TripDeparted,
        FfiError::InvalidForm { detail } => DomainError::InvalidForm(detail),
        FfiError::PriceLimitExceeded {
            actual_dirham,
            max_dirham,
            ..
        } => DomainError::PriceLimitExceeded {
            actual_dirham,
            max_dirham,
        },
        FfiError::InsufficientFunds { .. } => DomainError::InsufficientFunds,
        FfiError::CardExpired { .. } => DomainError::CardExpired,
        FfiError::InvalidCard { .. } => DomainError::InvalidCard,
        FfiError::CardDeclined { .. } => DomainError::CardDeclined,
        FfiError::PaymentExpired { .. } => DomainError::PaymentExpired,
        FfiError::OrderAlreadyPaid { .. } => DomainError::OrderAlreadyPaid,
        FfiError::OtpAttemptsExceeded { .. } => DomainError::OtpAttemptsExceeded,
        FfiError::PaymentError { detail } => DomainError::PaymentError(detail),
        FfiError::ProviderNotRegistered { detail } => DomainError::ProviderNotRegistered(detail),
        FfiError::Cancelled { .. } => DomainError::Cancelled,
        FfiError::Protocol { detail } => DomainError::Protocol(detail),
        FfiError::Internal { detail } => DomainError::Internal(detail),
    }
}

#[async_trait]
impl CheckoutHostBridge for CheckoutHostAdapter {
    async fn load_card(&self, card_profile_id: &str) -> Result<CardCredentials, DomainError> {
        let host = Arc::clone(&self.inner);
        let profile = card_profile_id.to_string();
        tokio::task::spawn_blocking(move || host.load_card(profile))
            .await
            .map_err(|e| DomainError::Internal(format!("load_card join failed: {e}")))?
            .map(Into::into)
            .map_err(ffi_err_to_domain)
    }

    async fn await_bank_otp(
        &self,
        task_id: i64,
        bank: BankKind,
        masked_phone: Option<&str>,
        timeout_sec: u64,
    ) -> Result<String, DomainError> {
        let host = Arc::clone(&self.inner);
        let masked = masked_phone.map(ToString::to_string);
        tokio::task::spawn_blocking(move || {
            host.await_bank_otp(task_id, bank.into(), masked, timeout_sec)
        })
        .await
        .map_err(|e| DomainError::Internal(format!("await_bank_otp join failed: {e}")))?
        .map_err(ffi_err_to_domain)
    }

    async fn attempt_auto_relogin(
        &self,
        task_id: i64,
        locale: Locale,
    ) -> Result<bool, DomainError> {
        let host = Arc::clone(&self.inner);
        tokio::task::spawn_blocking(move || host.attempt_auto_relogin(task_id, locale.into()))
            .await
            .map_err(|e| DomainError::Internal(format!("attempt_auto_relogin join failed: {e}")))?
            .map_err(ffi_err_to_domain)
    }
}

#[derive(Default)]
pub struct DynamicCaptchaPrompt {
    solver: RwLock<Option<Arc<dyn FfiCaptchaSolver>>>,
}

impl DynamicCaptchaPrompt {
    pub fn set_solver(&self, solver: Option<Arc<dyn FfiCaptchaSolver>>) {
        *self.solver.write() = solver;
    }
}

#[async_trait]
impl CaptchaPrompt for DynamicCaptchaPrompt {
    async fn solve_captcha(
        &self,
        challenge: &CaptchaChallenge,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let solver = self
            .solver
            .read()
            .clone()
            .ok_or_else(|| DomainError::CaptchaRequired {
                kind: challenge.kind.as_str().to_string(),
            })?;
        let dto = FfiCaptchaChallenge::from(challenge);
        tokio::task::spawn_blocking(move || solver.solve_captcha(dto, locale.into()))
            .await
            .map_err(|e| DomainError::Internal(format!("captcha solver join failed: {e}")))?
            .map_err(ffi_err_to_domain)
    }
}

pub struct NativeHttpAdapter {
    inner: Arc<dyn FfiNativeHttpTransport>,
}

impl NativeHttpAdapter {
    pub fn new(inner: Arc<dyn FfiNativeHttpTransport>) -> Self {
        Self { inner }
    }
}

#[async_trait]
impl NativeHttpBridge for NativeHttpAdapter {
    async fn execute(&self, req: NativeHttpRequest) -> Result<NativeHttpResponse, String> {
        let transport = Arc::clone(&self.inner);
        let ffi_req = FfiNativeHttpRequest {
            method: req.method,
            url: req.url,
            headers: req
                .headers
                .into_iter()
                .map(|(name, value)| FfiHttpHeader { name, value })
                .collect(),
            body: req.body,
            timeout_ms: req.timeout_ms,
        };
        let resp = tokio::task::spawn_blocking(move || transport.execute(ffi_req))
            .await
            .map_err(|e| format!("native http join failed: {e}"))?
            .map_err(|e| e.to_string())?;
        Ok(NativeHttpResponse {
            status: resp.status,
            headers: resp
                .headers
                .into_iter()
                .map(|h| (h.name, h.value))
                .collect(),
            body: resp.body,
        })
    }
}
