use std::collections::HashMap;
use std::sync::{Arc, Mutex};

use tokio::sync::watch;
use velox_domain::error::DomainError;
use velox_domain::model::offer::TripOffer;
use velox_domain::model::transport::{AvailabilityQuery, Locale, TransportMode};
use velox_domain::ports::TransportProvider;

type SharedSearchResult = Result<Vec<TripOffer>, DomainError>;
type InflightMap = HashMap<SearchCacheKey, watch::Receiver<Option<SharedSearchResult>>>;

#[derive(Debug, Clone, PartialEq, Eq, Hash)]
struct SearchCacheKey {
    mode: TransportMode,
    origin: String,
    destination: String,
    travel_date: String,
    return_date: Option<String>,
    adult_count: u8,
    child_count: u8,
    infant_count: u8,
    locale: Locale,
}

impl SearchCacheKey {
    fn from_query(query: &AvailabilityQuery, locale: Locale) -> Self {
        Self {
            mode: query.mode,
            origin: query.origin.0.clone(),
            destination: query.destination.0.clone(),
            travel_date: query.travel_date.clone(),
            return_date: query.return_date.clone(),
            adult_count: query.adult_count,
            child_count: query.child_count,
            infant_count: query.infant_count,
            locale,
        }
    }
}

struct InflightCleanupGuard {
    inflight: Arc<Mutex<InflightMap>>,
    key: Option<SearchCacheKey>,
}

impl InflightCleanupGuard {
    fn new(inflight: Arc<Mutex<InflightMap>>, key: SearchCacheKey) -> Self {
        Self {
            inflight,
            key: Some(key),
        }
    }

    fn clear_now(&mut self) {
        if let Some(key) = self.key.take() {
            let mut guard = match self.inflight.lock() {
                Ok(g) => g,
                Err(poisoned) => poisoned.into_inner(),
            };
            guard.remove(&key);
        }
    }
}

impl Drop for InflightCleanupGuard {
    fn drop(&mut self) {
        self.clear_now();
    }
}

/// Coalesces concurrent identical in-flight `search_availability` calls across sniper tasks and UI
/// searches without caching stale results across sequential polls (safe around `00:00:00` bursts).
#[derive(Default, Clone)]
pub struct SearchCoalescer {
    inflight: Arc<Mutex<InflightMap>>,
}

impl SearchCoalescer {
    pub fn new() -> Self {
        Self::default()
    }

    pub async fn search_availability(
        &self,
        provider: &Arc<dyn TransportProvider>,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let key = SearchCacheKey::from_query(query, locale);

        let (mut rx, leader_tx) = {
            let mut guard = match self.inflight.lock() {
                Ok(g) => g,
                Err(poisoned) => poisoned.into_inner(),
            };
            if let Some(existing_rx) = guard.get(&key) {
                (existing_rx.clone(), None)
            } else {
                let (tx, rx) = watch::channel(None);
                guard.insert(key.clone(), rx.clone());
                (rx, Some(tx))
            }
        };

        if let Some(tx) = leader_tx {
            let provider = Arc::clone(provider);
            let query = query.clone();
            let inflight = Arc::clone(&self.inflight);
            tokio::spawn(async move {
                let mut cleanup = InflightCleanupGuard::new(inflight, key);
                let result = provider.search_availability(&query, locale).await;
                cleanup.clear_now();
                let _ = tx.send(Some(result));
            });
        }

        loop {
            if let Some(result) = rx.borrow_and_update().clone() {
                return result;
            }
            if rx.changed().await.is_err() {
                return Err(DomainError::Cancelled);
            }
        }
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use std::sync::atomic::{AtomicUsize, Ordering};
    use std::time::Duration;

    use async_trait::async_trait;
    use tokio::sync::Notify;
    use velox_domain::model::offer::{BookingCriteria, OfferDetails, RailOfferDetails, TripOffer};
    use velox_domain::model::passenger::{ContactInfo, PassengerInput};
    use velox_domain::model::ticket::{BookingHold, TicketPass};
    use velox_domain::model::transport::{LocationId, RouteQuery, ScheduleEntry};

    use super::*;

    struct TestProvider {
        calls: AtomicUsize,
        gate: Option<Arc<Notify>>,
        fail_with: Option<DomainError>,
        dynamic_nonempty_after_first: bool,
    }

    #[async_trait]
    impl TransportProvider for TestProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Rail
        }

        async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(true)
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
            query: &AvailabilityQuery,
            _locale: Locale,
        ) -> Result<Vec<TripOffer>, DomainError> {
            let n = self.calls.fetch_add(1, Ordering::SeqCst);
            if let Some(ref notify) = self.gate {
                notify.notified().await;
            } else {
                tokio::time::sleep(Duration::from_millis(25)).await;
            }
            if let Some(ref err) = self.fail_with {
                return Err(err.clone());
            }
            if self.dynamic_nonempty_after_first && n == 0 {
                return Ok(Vec::new());
            }
            Ok(vec![TripOffer {
                offer_id: format!("offer-{}-{}", query.travel_date, n),
                mode: TransportMode::Rail,
                service_number: "606".into(),
                origin_label: query.origin.0.clone(),
                destination_label: query.destination.0.clone(),
                travel_date: query.travel_date.clone(),
                departure_time: "22:10".into(),
                arrival_time: "08:30".into(),
                min_price_dirham: 5_000,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 4,
                details: OfferDetails::Rail(RailOfferDetails {
                    checkout_path: "/booking/1".into(),
                    wagon_classes: vec!["Kupe".into()],
                }),
            }])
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

    fn sample_query(date: &str) -> AvailabilityQuery {
        AvailabilityQuery {
            mode: TransportMode::Rail,
            origin: LocationId::new("17"),
            destination: LocationId::new("4"),
            travel_date: date.into(),
            return_date: None,
            adult_count: 1,
            child_count: 0,
            infant_count: 0,
        }
    }

    #[tokio::test]
    async fn coalesces_concurrent_identical_queries_into_single_provider_call() {
        let gate = Arc::new(Notify::new());
        let provider = Arc::new(TestProvider {
            calls: AtomicUsize::new(0),
            gate: Some(Arc::clone(&gate)),
            fail_with: None,
            dynamic_nonempty_after_first: false,
        });
        let provider_dyn: Arc<dyn TransportProvider> = provider.clone();
        let coalescer = SearchCoalescer::new();
        let q = sample_query("2026-12-14");

        let f1 = coalescer.search_availability(&provider_dyn, &q, Locale::Tk);
        let f2 = coalescer.search_availability(&provider_dyn, &q, Locale::Tk);
        let f3 = coalescer.search_availability(&provider_dyn, &q, Locale::Tk);

        let release = async {
            tokio::time::sleep(Duration::from_millis(20)).await;
            gate.notify_waiters();
        };

        let (r1, r2, r3, _) = tokio::join!(f1, f2, f3, release);
        assert_eq!(provider.calls.load(Ordering::SeqCst), 1);
        assert_eq!(r1.unwrap()[0].offer_id, "offer-2026-12-14-0");
        assert_eq!(r2.unwrap()[0].offer_id, "offer-2026-12-14-0");
        assert_eq!(r3.unwrap()[0].offer_id, "offer-2026-12-14-0");
    }

    #[tokio::test]
    async fn distinct_queries_execute_independently() {
        let provider = Arc::new(TestProvider {
            calls: AtomicUsize::new(0),
            gate: None,
            fail_with: None,
            dynamic_nonempty_after_first: false,
        });
        let provider_dyn: Arc<dyn TransportProvider> = provider.clone();
        let coalescer = SearchCoalescer::new();

        let q1 = sample_query("2026-12-14");
        let q2 = sample_query("2026-12-15");

        let (r1, r2) = tokio::join!(
            coalescer.search_availability(&provider_dyn, &q1, Locale::Tk),
            coalescer.search_availability(&provider_dyn, &q2, Locale::Tk),
        );
        assert_eq!(provider.calls.load(Ordering::SeqCst), 2);
        assert_eq!(r1.unwrap()[0].travel_date, "2026-12-14");
        assert_eq!(r2.unwrap()[0].travel_date, "2026-12-15");
    }

    #[tokio::test]
    async fn sequential_queries_do_not_serve_stale_results() {
        let provider = Arc::new(TestProvider {
            calls: AtomicUsize::new(0),
            gate: None,
            fail_with: None,
            dynamic_nonempty_after_first: true,
        });
        let provider_dyn: Arc<dyn TransportProvider> = provider.clone();
        let coalescer = SearchCoalescer::new();
        let q = sample_query("2026-12-14");

        let first = coalescer
            .search_availability(&provider_dyn, &q, Locale::Tk)
            .await
            .unwrap();
        assert!(first.is_empty());

        let second = coalescer
            .search_availability(&provider_dyn, &q, Locale::Tk)
            .await
            .unwrap();
        assert_eq!(second.len(), 1);
        assert_eq!(provider.calls.load(Ordering::SeqCst), 2);
    }

    #[tokio::test]
    async fn cancelling_leader_does_not_abort_follower() {
        let gate = Arc::new(Notify::new());
        let provider = Arc::new(TestProvider {
            calls: AtomicUsize::new(0),
            gate: Some(Arc::clone(&gate)),
            fail_with: None,
            dynamic_nonempty_after_first: false,
        });
        let provider_dyn: Arc<dyn TransportProvider> = provider.clone();
        let coalescer = SearchCoalescer::new();
        let q = sample_query("2026-12-14");

        let leader = tokio::spawn({
            let coalescer = coalescer.clone();
            let provider_dyn = Arc::clone(&provider_dyn);
            let q = q.clone();
            async move {
                coalescer
                    .search_availability(&provider_dyn, &q, Locale::Tk)
                    .await
            }
        });
        tokio::time::sleep(Duration::from_millis(10)).await;

        let follower = tokio::spawn({
            let coalescer = coalescer.clone();
            let provider_dyn = Arc::clone(&provider_dyn);
            let q = q.clone();
            async move {
                coalescer
                    .search_availability(&provider_dyn, &q, Locale::Tk)
                    .await
            }
        });
        tokio::time::sleep(Duration::from_millis(10)).await;

        // Abort the leader while the follower is waiting on the shared in-flight request.
        leader.abort();
        gate.notify_waiters();

        let follower_res = follower.await.unwrap().unwrap();
        assert_eq!(follower_res.len(), 1);
        assert_eq!(provider.calls.load(Ordering::SeqCst), 1);
    }

    #[tokio::test]
    async fn errors_propagate_to_all_waiters_and_cleanup_allows_retry() {
        let gate = Arc::new(Notify::new());
        let provider = Arc::new(TestProvider {
            calls: AtomicUsize::new(0),
            gate: Some(Arc::clone(&gate)),
            fail_with: Some(DomainError::RateLimited {
                retry_after_sec: Some(30),
            }),
            dynamic_nonempty_after_first: false,
        });
        let provider_dyn: Arc<dyn TransportProvider> = provider.clone();
        let coalescer = SearchCoalescer::new();
        let q = sample_query("2026-12-14");

        let release = async {
            tokio::time::sleep(Duration::from_millis(20)).await;
            gate.notify_waiters();
        };
        let (r1, r2, _) = tokio::join!(
            coalescer.search_availability(&provider_dyn, &q, Locale::Tk),
            coalescer.search_availability(&provider_dyn, &q, Locale::Tk),
            release,
        );
        assert_eq!(
            r1.unwrap_err(),
            DomainError::RateLimited {
                retry_after_sec: Some(30)
            }
        );
        assert_eq!(
            r2.unwrap_err(),
            DomainError::RateLimited {
                retry_after_sec: Some(30)
            }
        );
        assert_eq!(provider.calls.load(Ordering::SeqCst), 1);

        // Next call runs fresh (not stuck in inflight map).
        let release2 = async {
            tokio::time::sleep(Duration::from_millis(15)).await;
            gate.notify_waiters();
        };
        let (r3, _) = tokio::join!(
            coalescer.search_availability(&provider_dyn, &q, Locale::Tk),
            release2,
        );
        assert!(r3.is_err());
        assert_eq!(provider.calls.load(Ordering::SeqCst), 2);
    }
}
