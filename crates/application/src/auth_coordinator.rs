use std::sync::Arc;

use tokio::sync::Mutex;
use velox_domain::error::DomainError;
use velox_domain::model::transport::{Locale, TransportMode};
use velox_domain::ports::{CheckoutHostBridge, TransportProvider};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum SessionEnsureResult {
    AlreadyAlive,
    Refreshed,
    Failed,
}

/// Per-transport single-flight session refresh coordinator.
///
/// Ensures multiple concurrent sniper tasks on the same transport hitting
/// `SessionExpired` at `00:00` share a single relogin flow, while isolating
/// `Rail` and `Air` locks so slow aviation captcha/relogin never blocks rail.
pub struct AuthCoordinator {
    rail_lock: Mutex<()>,
    air_lock: Mutex<()>,
}

impl Default for AuthCoordinator {
    fn default() -> Self {
        Self::new()
    }
}

impl AuthCoordinator {
    pub fn new() -> Self {
        Self {
            rail_lock: Mutex::new(()),
            air_lock: Mutex::new(()),
        }
    }

    fn lock_for(&self, mode: TransportMode) -> &Mutex<()> {
        match mode {
            TransportMode::Rail => &self.rail_lock,
            TransportMode::Air => &self.air_lock,
        }
    }

    async fn ensure_inner(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
        booking_scope: bool,
    ) -> Result<SessionEnsureResult, DomainError> {
        let _guard = self.lock_for(provider.mode()).lock().await;
        let alive = if booking_scope {
            provider.check_booking_session_alive(locale).await
        } else {
            provider.check_session_alive(locale).await
        }
        .unwrap_or(false);

        if alive {
            return Ok(SessionEnsureResult::AlreadyAlive);
        }
        if host.attempt_auto_relogin(task_id, locale).await? {
            Ok(SessionEnsureResult::Refreshed)
        } else {
            Ok(SessionEnsureResult::Failed)
        }
    }

    pub async fn ensure_authenticated_detailed(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<SessionEnsureResult, DomainError> {
        self.ensure_inner(task_id, locale, provider, host, false)
            .await
    }

    pub async fn ensure_authenticated(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<bool, DomainError> {
        Ok(!matches!(
            self.ensure_inner(task_id, locale, provider, host, false)
                .await?,
            SessionEnsureResult::Failed
        ))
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
        Ok(!matches!(
            self.ensure_inner(task_id, locale, provider, host, true)
                .await?,
            SessionEnsureResult::Failed
        ))
    }

    pub async fn ensure_booking_authenticated_detailed(
        &self,
        task_id: i64,
        locale: Locale,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<SessionEnsureResult, DomainError> {
        self.ensure_inner(task_id, locale, provider, host, true)
            .await
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
    use std::time::Duration;

    use async_trait::async_trait;
    use tokio::sync::Notify;
    use velox_domain::model::offer::{BookingCriteria, TripOffer};
    use velox_domain::model::passenger::{ContactInfo, PassengerInput};
    use velox_domain::model::ticket::{BankKind, BookingHold, CardCredentials, TicketPass};
    use velox_domain::model::transport::{AvailabilityQuery, RouteQuery, ScheduleEntry};

    use super::*;

    struct MockProvider {
        mode: TransportMode,
        alive: AtomicBool,
    }

    #[async_trait]
    impl TransportProvider for MockProvider {
        fn mode(&self) -> TransportMode {
            self.mode
        }

        async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(self.alive.load(Ordering::SeqCst))
        }

        async fn search_schedules(
            &self,
            _query: &RouteQuery,
            _locale: Locale,
        ) -> Result<Vec<ScheduleEntry>, DomainError> {
            Ok(Vec::new())
        }

        async fn search_availability(
            &self,
            _query: &AvailabilityQuery,
            _locale: Locale,
        ) -> Result<Vec<TripOffer>, DomainError> {
            Ok(Vec::new())
        }

        async fn evaluate_offer(
            &self,
            _offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _locale: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(None)
        }

        async fn create_booking_hold(
            &self,
            _offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _contact: &ContactInfo,
            _locale: Locale,
        ) -> Result<BookingHold, DomainError> {
            Err(DomainError::Internal("unused".into()))
        }

        async fn cancel_booking(
            &self,
            _hold: &BookingHold,
            _locale: Locale,
        ) -> Result<(), DomainError> {
            Ok(())
        }

        async fn list_tickets(&self, _locale: Locale) -> Result<Vec<TicketPass>, DomainError> {
            Ok(Vec::new())
        }
    }

    struct BlockingHost {
        started: Notify,
        release: Notify,
        calls: AtomicUsize,
        provider: Arc<MockProvider>,
    }

    #[async_trait]
    impl CheckoutHostBridge for BlockingHost {
        async fn load_card(&self, _card_profile_id: &str) -> Result<CardCredentials, DomainError> {
            Err(DomainError::Internal("unused".into()))
        }

        async fn await_bank_otp(
            &self,
            _task_id: i64,
            _bank: BankKind,
            _masked_phone: Option<&str>,
            _timeout_sec: u64,
        ) -> Result<String, DomainError> {
            Err(DomainError::Internal("unused".into()))
        }

        async fn attempt_auto_relogin(
            &self,
            _task_id: i64,
            _locale: Locale,
        ) -> Result<bool, DomainError> {
            self.calls.fetch_add(1, Ordering::SeqCst);
            self.started.notify_one();
            self.release.notified().await;
            self.provider.alive.store(true, Ordering::SeqCst);
            Ok(true)
        }
    }

    #[tokio::test]
    async fn air_relogin_does_not_block_rail_authentication() {
        let coord = Arc::new(AuthCoordinator::new());

        let air_provider = Arc::new(MockProvider {
            mode: TransportMode::Air,
            alive: AtomicBool::new(false),
        });
        let air_host = Arc::new(BlockingHost {
            started: Notify::new(),
            release: Notify::new(),
            calls: AtomicUsize::new(0),
            provider: Arc::clone(&air_provider),
        });

        let rail_provider = Arc::new(MockProvider {
            mode: TransportMode::Rail,
            alive: AtomicBool::new(false),
        });
        let rail_host = Arc::new(BlockingHost {
            started: Notify::new(),
            release: Notify::new(),
            calls: AtomicUsize::new(0),
            provider: Arc::clone(&rail_provider),
        });

        let coord_air = Arc::clone(&coord);
        let air_p_dyn: Arc<dyn TransportProvider> = air_provider.clone();
        let air_h_dyn: Arc<dyn CheckoutHostBridge> = air_host.clone();
        let air_task = tokio::spawn(async move {
            coord_air
                .ensure_authenticated(1, Locale::Tk, &air_p_dyn, &air_h_dyn)
                .await
        });

        // Wait until Air is holding its lock inside attempt_auto_relogin.
        air_host.started.notified().await;

        // Rail authentication must proceed immediately without waiting on Air.
        rail_host.release.notify_one();
        let rail_p_dyn: Arc<dyn TransportProvider> = rail_provider.clone();
        let rail_h_dyn: Arc<dyn CheckoutHostBridge> = rail_host.clone();
        let rail_res = tokio::time::timeout(
            Duration::from_millis(500),
            coord.ensure_authenticated(2, Locale::Tk, &rail_p_dyn, &rail_h_dyn),
        )
        .await
        .unwrap()
        .unwrap();
        assert!(rail_res);
        assert_eq!(rail_host.calls.load(Ordering::SeqCst), 1);

        air_host.release.notify_one();
        assert!(air_task.await.unwrap().unwrap());
    }

    #[tokio::test]
    async fn concurrent_tasks_for_same_mode_share_single_flight_relogin() {
        let coord = Arc::new(AuthCoordinator::new());
        let rail_provider = Arc::new(MockProvider {
            mode: TransportMode::Rail,
            alive: AtomicBool::new(false),
        });
        let rail_host = Arc::new(BlockingHost {
            started: Notify::new(),
            release: Notify::new(),
            calls: AtomicUsize::new(0),
            provider: Arc::clone(&rail_provider),
        });

        let p1: Arc<dyn TransportProvider> = rail_provider.clone();
        let h1: Arc<dyn CheckoutHostBridge> = rail_host.clone();
        let c1 = Arc::clone(&coord);
        let t1 =
            tokio::spawn(async move { c1.ensure_authenticated(10, Locale::Tk, &p1, &h1).await });

        rail_host.started.notified().await;

        let p2: Arc<dyn TransportProvider> = rail_provider.clone();
        let h2: Arc<dyn CheckoutHostBridge> = rail_host.clone();
        let c2 = Arc::clone(&coord);
        let t2 = tokio::spawn(async move {
            c2.ensure_booking_authenticated(11, Locale::Tk, &p2, &h2)
                .await
        });

        tokio::time::sleep(Duration::from_millis(30)).await;
        assert_eq!(rail_host.calls.load(Ordering::SeqCst), 1);

        rail_host.release.notify_one();
        assert!(t1.await.unwrap().unwrap());
        assert!(t2.await.unwrap().unwrap());
        assert_eq!(rail_host.calls.load(Ordering::SeqCst), 1);
    }

    #[tokio::test]
    async fn ensure_authenticated_detailed_reports_alive_vs_refreshed() {
        let coord = AuthCoordinator::new();
        let provider = Arc::new(MockProvider {
            mode: TransportMode::Rail,
            alive: AtomicBool::new(true),
        });
        let host = Arc::new(BlockingHost {
            started: Notify::new(),
            release: Notify::new(),
            calls: AtomicUsize::new(0),
            provider: Arc::clone(&provider),
        });
        let p_dyn: Arc<dyn TransportProvider> = provider.clone();
        let h_dyn: Arc<dyn CheckoutHostBridge> = host.clone();

        let alive_res = coord
            .ensure_authenticated_detailed(1, Locale::Tk, &p_dyn, &h_dyn)
            .await
            .unwrap();
        assert_eq!(alive_res, SessionEnsureResult::AlreadyAlive);
        assert_eq!(host.calls.load(Ordering::SeqCst), 0);

        provider.alive.store(false, Ordering::SeqCst);
        host.release.notify_one();
        let refreshed_res = coord
            .ensure_authenticated_detailed(1, Locale::Tk, &p_dyn, &h_dyn)
            .await
            .unwrap();
        assert_eq!(refreshed_res, SessionEnsureResult::Refreshed);
        assert_eq!(host.calls.load(Ordering::SeqCst), 1);
    }
}
