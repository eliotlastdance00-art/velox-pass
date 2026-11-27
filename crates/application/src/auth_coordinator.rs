use std::sync::Arc;

use tokio::sync::Mutex;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CheckoutHostBridge, TransportProvider};

/// Single-flight session refresh coordinator.
///
/// Ensures multiple concurrent sniper tasks hitting `SessionExpired` at `00:00`
/// share a single relogin flow rather than spamming duplicate OTP/login requests.
pub struct AuthCoordinator {
    lock: Mutex<()>,
}

impl Default for AuthCoordinator {
    fn default() -> Self {
        Self::new()
    }
}

impl AuthCoordinator {
    pub fn new() -> Self {
        Self {
            lock: Mutex::new(()),
        }
    }

    pub async fn ensure_authenticated(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<bool, DomainError> {
        let _guard = self.lock.lock().await;
        if provider.check_session_alive(locale).await.unwrap_or(false) {
            return Ok(true);
        }
        host.attempt_auto_relogin(task_id, locale).await
    }

    /// Ensure a customer-authenticated booking session is active (e.g. Aviation
    /// `X-Customer-Authorization` after guest polling).
    pub async fn ensure_booking_authenticated(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<bool, DomainError> {
        let _guard = self.lock.lock().await;
        if provider
            .check_booking_session_alive(locale)
            .await
            .unwrap_or(false)
        {
            return Ok(true);
        }
        host.attempt_auto_relogin(task_id, locale).await
    }
}
