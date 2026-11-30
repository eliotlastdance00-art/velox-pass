#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use std::collections::HashMap;
use std::sync::atomic::{AtomicI64, AtomicUsize, Ordering};
use std::sync::Arc;

use async_trait::async_trait;
use chrono::NaiveDate;
use tokio::sync::Mutex;
use tokio_util::sync::CancellationToken;
use velox_application::auth_coordinator::AuthCoordinator;
use velox_application::registry::ProviderRegistry;
use velox_application::sniper_runner::SniperRunner;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirCriteria, AirOfferDetails, BerthPreference, BookingCriteria,
    OfferDetails, RailCriteria, RailOfferDetails, TripOffer,
};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTask, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::ticket::{
    AcsChallenge, BankKind, BookingHold, CardCredentials, HoldSummary, PaymentOutcome,
    PaymentSessionInfo, TicketPass,
};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, LocationId, RouteQuery, ScheduleEntry, TransportMode,
};
use velox_domain::ports::{
    CheckoutHostBridge, Clock, NoopEventSink, PaymentGateway, TaskRepository, TransportProvider,
};

struct FakeClock {
    now_ms: AtomicI64,
}

impl FakeClock {
    fn new(now_ms: i64) -> Self {
        Self {
            now_ms: AtomicI64::new(now_ms),
        }
    }
}

#[async_trait]
impl Clock for FakeClock {
    fn now_unix_ms(&self) -> i64 {
        self.now_ms.load(Ordering::SeqCst)
    }

    fn now_ashgabat_date(&self) -> NaiveDate {
        NaiveDate::from_ymd_opt(2026, 11, 27).unwrap()
    }

    async fn sleep_ms(&self, ms: u64) {
        self.now_ms.fetch_add(ms as i64, Ordering::SeqCst);
        tokio::task::yield_now().await;
    }
}

struct InMemoryRepo {
    next_id: AtomicI64,
    tasks: Mutex<HashMap<i64, SniperTask>>,
}

impl InMemoryRepo {
    fn new() -> Self {
        Self {
            next_id: AtomicI64::new(1),
            tasks: Mutex::new(HashMap::new()),
        }
    }
}

#[async_trait]
impl TaskRepository for InMemoryRepo {
    async fn create_task(
        &self,
        name: &str,
        config: &SniperTaskConfig,
    ) -> Result<SniperTask, DomainError> {
        let id = self.next_id.fetch_add(1, Ordering::SeqCst);
        let task = SniperTask {
            id,
            name: name.to_string(),
            status: TaskStatus::Pending,
            config: config.clone(),
            booking_hold: None,
            last_error: None,
            created_at_ts: 1_700_000_000,
            updated_at_ts: 1_700_000_000,
        };
        self.tasks.lock().await.insert(id, task.clone());
        Ok(task)
    }

    async fn get_task(&self, task_id: i64) -> Result<Option<SniperTask>, DomainError> {
        Ok(self.tasks.lock().await.get(&task_id).cloned())
    }

    async fn list_tasks(&self) -> Result<Vec<SniperTask>, DomainError> {
        Ok(self.tasks.lock().await.values().cloned().collect())
    }

    async fn claim_for_execution(&self, task_id: i64) -> Result<bool, DomainError> {
        let mut guard = self.tasks.lock().await;
        let Some(t) = guard.get_mut(&task_id) else {
            return Ok(false);
        };
        if t.status != TaskStatus::Pending {
            return Ok(false);
        }
        t.status = TaskStatus::Running;
        Ok(true)
    }

    async fn mark_booking_locked(
        &self,
        task_id: i64,
        hold: &BookingHold,
    ) -> Result<(), DomainError> {
        if let Some(t) = self.tasks.lock().await.get_mut(&task_id) {
            t.status = TaskStatus::BookingLocked;
            t.booking_hold = Some(hold.clone());
        }
        Ok(())
    }

    async fn mark_paying(&self, task_id: i64) -> Result<bool, DomainError> {
        if let Some(t) = self.tasks.lock().await.get_mut(&task_id) {
            t.status = TaskStatus::Paying;
            return Ok(true);
        }
        Ok(false)
    }

    async fn mark_completed(&self, task_id: i64) -> Result<(), DomainError> {
        if let Some(t) = self.tasks.lock().await.get_mut(&task_id) {
            t.status = TaskStatus::Completed;
        }
        Ok(())
    }

    async fn mark_failed(&self, task_id: i64, reason: &str) -> Result<(), DomainError> {
        if let Some(t) = self.tasks.lock().await.get_mut(&task_id) {
            t.status = TaskStatus::Failed;
            t.last_error = Some(reason.to_string());
        }
        Ok(())
    }

    async fn mark_cancelled(&self, task_id: i64) -> Result<(), DomainError> {
        if let Some(t) = self.tasks.lock().await.get_mut(&task_id) {
            t.status = TaskStatus::Cancelled;
        }
        Ok(())
    }

    async fn append_log(
        &self,
        _task_id: i64,
        _level: LogLevel,
        _message: &str,
    ) -> Result<(), DomainError> {
        Ok(())
    }
}

struct FakeProvider {
    mode: TransportMode,
    session_alive: Mutex<bool>,
    offers: Mutex<Vec<TripOffer>>,
    expire_once_on_search: Mutex<bool>,
    expire_once_on_evaluate: Mutex<bool>,
    rate_limit_once_sec: Mutex<Option<u64>>,
    probed_offers: Mutex<Vec<String>>,
}

#[async_trait]
impl TransportProvider for FakeProvider {
    fn mode(&self) -> TransportMode {
        self.mode
    }

    async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
        Ok(*self.session_alive.lock().await)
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
        if let Some(wait_s) = self.rate_limit_once_sec.lock().await.take() {
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        let mut expire = self.expire_once_on_search.lock().await;
        if *expire {
            *expire = false;
            *self.session_alive.lock().await = false;
            return Err(DomainError::SessionExpired);
        }
        Ok(self.offers.lock().await.clone())
    }

    async fn evaluate_offer(
        &self,
        offer: &TripOffer,
        _criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        _locale: Locale,
    ) -> Result<Option<u64>, DomainError> {
        let mut expire_eval = self.expire_once_on_evaluate.lock().await;
        if *expire_eval {
            *expire_eval = false;
            *self.session_alive.lock().await = false;
            return Err(DomainError::SessionExpired);
        }
        self.probed_offers.lock().await.push(offer.offer_id.clone());
        if offer.available_count < passengers.len() {
            return Ok(None);
        }
        Ok(Some(offer.min_price_dirham * (passengers.len() as u64)))
    }

    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        _criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        _contact: &ContactInfo,
        _locale: Locale,
    ) -> Result<BookingHold, DomainError> {
        let total = offer.min_price_dirham * (passengers.len() as u64);
        Ok(BookingHold {
            hold_id: format!("HOLD-{}", offer.offer_id),
            checkout_url: "https://mpi.altynasyr.tm/pay?mdOrder=test-1".into(),
            bank: BankKind::AltynAsyr,
            md_order: Some("test-1".into()),
            total_dirham: total,
            currency: Default::default(),
            display_amount_minor: None,
            expires_at_unix: Some(1_700_000_180),
            summary: HoldSummary {
                mode: self.mode,
                service_number: offer.service_number.clone(),
                origin: offer.origin_label.clone(),
                destination: offer.destination_label.clone(),
                departure_at: format!("{} {}", offer.travel_date, offer.departure_time),
                arrival_at: offer.arrival_time.clone(),
                unit_label: if self.mode == TransportMode::Rail {
                    "Wagon 4 · Seat 12".into()
                } else {
                    "Economy · PNR TK99Z".into()
                },
                total_dirham: total,
                currency: Default::default(),
                display_amount_minor: None,
                pnr_or_booking_code: Some("TK99Z".into()),
            },
        })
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

struct FakeGateway {
    require_3ds_otp: bool,
}

#[async_trait]
impl PaymentGateway for FakeGateway {
    fn bank(&self) -> BankKind {
        BankKind::AltynAsyr
    }

    async fn submit_card_payment(
        &self,
        _hold: &BookingHold,
        _card: &CardCredentials,
        _locale: Locale,
    ) -> Result<PaymentOutcome, DomainError> {
        if self.require_3ds_otp {
            Ok(PaymentOutcome::AcsOtpRequired {
                challenge: AcsChallenge {
                    bank: BankKind::AltynAsyr,
                    action_url: "https://acs.altynasyr.tm/verify".into(),
                    masked_phone: Some("+99363****56".into()),
                    hidden_fields: vec![("cres".into(), "abc".into())],
                    otp_field_name: "otp".into(),
                    error_message: None,
                },
            })
        } else {
            Ok(PaymentOutcome::Completed)
        }
    }

    async fn submit_acs_otp(
        &self,
        _action_url: &str,
        _hidden_fields: &[(String, String)],
        _otp_field_name: &str,
        otp_code: &str,
    ) -> Result<PaymentOutcome, DomainError> {
        if otp_code == "123456" {
            Ok(PaymentOutcome::Completed)
        } else {
            Err(DomainError::WrongOtp)
        }
    }

    async fn get_session_info(
        &self,
        _md_order: &str,
        _locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError> {
        Ok(PaymentSessionInfo {
            remaining_secs: Some(150),
            is_paid: false,
            amount_dirham: Some(4500),
        })
    }
}

struct FakeHost {
    relogin_calls: AtomicUsize,
    provider_to_refresh: Option<Arc<FakeProvider>>,
}

#[async_trait]
impl CheckoutHostBridge for FakeHost {
    async fn load_card(&self, _card_profile_id: &str) -> Result<CardCredentials, DomainError> {
        Ok(CardCredentials {
            bank: BankKind::AltynAsyr,
            pan: "5555555555554444".into(),
            expiry_month: "12".into(),
            expiry_year: "2029".into(),
            cardholder: "ALI WELIYEW".into(),
            cvc: String::new(),
        })
    }

    async fn await_bank_otp(
        &self,
        _task_id: i64,
        _bank: BankKind,
        _masked_phone: Option<&str>,
        _timeout_sec: u64,
    ) -> Result<String, DomainError> {
        Ok("123456".into())
    }

    async fn attempt_auto_relogin(
        &self,
        _task_id: i64,
        _locale: Locale,
    ) -> Result<bool, DomainError> {
        self.relogin_calls.fetch_add(1, Ordering::SeqCst);
        if let Some(p) = &self.provider_to_refresh {
            *p.session_alive.lock().await = true;
        }
        Ok(true)
    }
}

fn sample_passenger() -> PassengerInput {
    PassengerInput {
        name: "ALI".into(),
        surname: "WELIYEW".into(),
        dob: "1994-05-10".into(),
        gender: Gender::Male,
        tariff: Tariff::Adult,
        identity_type: IdentityType::Passport,
        identity_prefix: "I-AS".into(),
        identity_number: "123456".into(),
        nationality: None,
        passport_expiry: None,
    }
}

fn sample_contact() -> ContactInfo {
    ContactInfo {
        phone_digits: "63123456".into(),
        email: "ali@example.tm".into(),
    }
}

#[tokio::test]
async fn rail_autopay_with_3ds_otp_completes_end_to_end() {
    let rail = Arc::new(FakeProvider {
        mode: TransportMode::Rail,
        session_alive: Mutex::new(true),
        offers: Mutex::new(vec![TripOffer {
            offer_id: "rail-606".into(),
            mode: TransportMode::Rail,
            service_number: "606".into(),
            travel_date: "2026-12-01".into(),
            departure_time: "18:40".into(),
            arrival_time: "06:15".into(),
            origin_label: "Aşgabat".into(),
            destination_label: "Türkmenbaşy".into(),
            min_price_dirham: 4500,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
            available_count: 10,
            details: OfferDetails::Rail(RailOfferDetails {
                checkout_path: "/booking/checkout?id=606".into(),
                wagon_classes: vec!["Kupe".into()],
            }),
        }]),
        expire_once_on_search: Mutex::new(false),
        expire_once_on_evaluate: Mutex::new(false),
        rate_limit_once_sec: Mutex::new(None),
        probed_offers: Mutex::new(Vec::new()),
    });

    let registry = Arc::new(
        ProviderRegistry::new()
            .register_provider(rail)
            .register_gateway(Arc::new(FakeGateway {
                require_3ds_otp: true,
            })),
    );
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria {
            allowed_train_numbers: vec!["606".into()],
            berth_preference: BerthPreference::LowerPreferred,
            ..Default::default()
        }),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: Some(10_000),
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 5,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Rail #606", &cfg).await.unwrap();
    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: None,
    });

    let outcome = runner
        .run_task(
            task.id,
            host,
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert!(matches!(outcome, TaskOutcome::Completed { .. }));
    assert_eq!(
        repo.get_task(task.id).await.unwrap().unwrap().status,
        TaskStatus::Completed
    );
}

#[tokio::test]
async fn air_flight_sniper_and_session_auto_relogin_work_identically() {
    let air = Arc::new(FakeProvider {
        mode: TransportMode::Air,
        session_alive: Mutex::new(true),
        offers: Mutex::new(vec![
            TripOffer {
                offer_id: "air-biz-only".into(),
                mode: TransportMode::Air,
                service_number: "T5-202".into(),
                travel_date: "2026-12-05".into(),
                departure_time: "09:00".into(),
                arrival_time: "10:00".into(),
                origin_label: "ASB".into(),
                destination_label: "KRW".into(),
                min_price_dirham: 95_000,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 2,
                details: OfferDetails::Air(AirOfferDetails {
                    flight_id: "f-202".into(),
                    airline_code: "T5".into(),
                    direct_flight: true,
                    cabins: vec![AirCabinOption {
                        fare_id: "BIZ".into(),
                        cabin: AirCabinClass::Business,
                        price_dirham: 95_000,
                        display_amount_minor: None,
                        seats_left: 2,
                        baggage_kg: 32,
                        refundable: true,
                    }],
                }),
            },
            TripOffer {
                offer_id: "air-eco-101".into(),
                mode: TransportMode::Air,
                service_number: "T5-101".into(),
                travel_date: "2026-12-05".into(),
                departure_time: "14:30".into(),
                arrival_time: "15:30".into(),
                origin_label: "ASB".into(),
                destination_label: "KRW".into(),
                min_price_dirham: 25_000,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 5,
                details: OfferDetails::Air(AirOfferDetails {
                    flight_id: "f-101".into(),
                    airline_code: "T5".into(),
                    direct_flight: true,
                    cabins: vec![AirCabinOption {
                        fare_id: "ECO".into(),
                        cabin: AirCabinClass::Economy,
                        price_dirham: 25_000,
                        display_amount_minor: None,
                        seats_left: 5,
                        baggage_kg: 20,
                        refundable: false,
                    }],
                }),
            },
        ]),
        expire_once_on_search: Mutex::new(true),
        expire_once_on_evaluate: Mutex::new(false),
        rate_limit_once_sec: Mutex::new(None),
        probed_offers: Mutex::new(Vec::new()),
    });

    let registry = Arc::new(
        ProviderRegistry::new()
            .register_provider(air.clone())
            .register_gateway(Arc::new(FakeGateway {
                require_3ds_otp: false,
            })),
    );
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Air,
        origin: LocationId::new("ASB"),
        destination: LocationId::new("KRW"),
        travel_dates: vec!["2026-12-05".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Air(AirCriteria {
            allowed_flight_numbers: vec![],
            cabin_priority: vec![AirCabinClass::Economy],
            direct_only: true,
            require_baggage: true,
            refundable_only: false,
            preferred_bank: None,
            resident: None,
        }),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: Some(30_000),
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 5,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::En,
        dry_run: false,
    };

    let task = repo.create_task("Air ASB -> KRW", &cfg).await.unwrap();
    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: Some(air.clone()),
    });

    let outcome = runner
        .run_task(
            task.id,
            host.clone(),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert_eq!(host.relogin_calls.load(Ordering::SeqCst), 1);
    match outcome {
        TaskOutcome::Completed { hold } => {
            assert_eq!(hold.summary.service_number, "T5-101");
            assert_eq!(hold.total_dirham, 25_000);
        }
        other => panic!("expected Completed, got {other:?}"),
    }
    // Business flight T5-202 was filtered out by AirCriteria without probing.
    assert_eq!(
        *air.probed_offers.lock().await,
        vec!["air-eco-101".to_string()]
    );
}

#[tokio::test]
async fn cancelling_task_marks_status_cancelled() {
    let rail = Arc::new(FakeProvider {
        mode: TransportMode::Rail,
        session_alive: Mutex::new(true),
        offers: Mutex::new(Vec::new()),
        expire_once_on_search: Mutex::new(false),
        expire_once_on_evaluate: Mutex::new(false),
        rate_limit_once_sec: Mutex::new(None),
        probed_offers: Mutex::new(Vec::new()),
    });

    let registry = Arc::new(ProviderRegistry::new().register_provider(rail));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::NotifyOnly,
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Cancel Test", &cfg).await.unwrap();
    let cancel = CancellationToken::new();
    cancel.cancel();

    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: None,
    });

    let res = runner
        .run_task(task.id, host, Arc::new(NoopEventSink), cancel)
        .await;
    assert_eq!(res, Err(DomainError::Cancelled));
    assert_eq!(
        repo.get_task(task.id).await.unwrap().unwrap().status,
        TaskStatus::Cancelled
    );
}

#[tokio::test]
async fn evaluate_offer_triggers_relogin_and_rate_limit_sleeps_retry_after() {
    let rail = Arc::new(FakeProvider {
        mode: TransportMode::Rail,
        session_alive: Mutex::new(true),
        offers: Mutex::new(vec![TripOffer {
            offer_id: "rail-606".into(),
            mode: TransportMode::Rail,
            service_number: "606".into(),
            travel_date: "2026-12-01".into(),
            departure_time: "18:40".into(),
            arrival_time: "06:15".into(),
            origin_label: "Aşgabat".into(),
            destination_label: "Türkmenbaşy".into(),
            min_price_dirham: 4500,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
            available_count: 10,
            details: OfferDetails::Rail(RailOfferDetails {
                checkout_path: "/booking/checkout?id=606".into(),
                wagon_classes: vec!["Kupe".into()],
            }),
        }]),
        expire_once_on_search: Mutex::new(false),
        expire_once_on_evaluate: Mutex::new(true),
        rate_limit_once_sec: Mutex::new(Some(30)),
        probed_offers: Mutex::new(Vec::new()),
    });

    let registry = Arc::new(ProviderRegistry::new().register_provider(rail.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    let start_ms = 1_700_000_000_000;
    let clock = Arc::new(FakeClock::new(start_ms));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock.clone(),
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::NotifyOnly,
        locale: Locale::Tk,
        dry_run: true,
    };

    let task = repo
        .create_task("RateLimit + Eval Relogin", &cfg)
        .await
        .unwrap();
    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: Some(rail.clone()),
    });

    let outcome = runner
        .run_task(
            task.id,
            host.clone(),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert!(matches!(outcome, TaskOutcome::DryRunMatched { .. }));
    assert_eq!(host.relogin_calls.load(Ordering::SeqCst), 1);
    assert!(clock.now_unix_ms() >= start_ms + 30_000);
}

#[tokio::test]
async fn rail_empty_departure_time_is_not_dropped_by_time_window() {
    let rail = Arc::new(FakeProvider {
        mode: TransportMode::Rail,
        session_alive: Mutex::new(true),
        offers: Mutex::new(vec![TripOffer {
            offer_id: "rail-606".into(),
            mode: TransportMode::Rail,
            service_number: "606".into(),
            travel_date: "2026-12-01".into(),
            departure_time: String::new(),
            arrival_time: String::new(),
            origin_label: "Aşgabat".into(),
            destination_label: "Türkmenbaşy".into(),
            min_price_dirham: 4500,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
            available_count: 5,
            details: OfferDetails::Rail(RailOfferDetails {
                checkout_path: "/booking/checkout?id=606".into(),
                wagon_classes: vec!["Kupe".into()],
            }),
        }]),
        expire_once_on_search: Mutex::new(false),
        expire_once_on_evaluate: Mutex::new(false),
        rate_limit_once_sec: Mutex::new(None),
        probed_offers: Mutex::new(Vec::new()),
    });

    let registry = Arc::new(
        ProviderRegistry::new()
            .register_provider(rail)
            .register_gateway(Arc::new(FakeGateway {
                require_3ds_otp: false,
            })),
    );
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: Some("17:00".into()),
        departure_time_max: Some("22:00".into()),
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Rail Empty Dep", &cfg).await.unwrap();
    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: None,
    });
    let outcome = runner
        .run_task(
            task.id,
            host,
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();
    assert!(matches!(outcome, TaskOutcome::BookingLocked { .. }));
}

#[tokio::test]
async fn resume_locked_payment_skips_charge_if_get_session_info_reports_paid() {
    struct AlreadyPaidGateway {
        submit_calls: AtomicUsize,
    }
    #[async_trait]
    impl PaymentGateway for AlreadyPaidGateway {
        fn bank(&self) -> BankKind {
            BankKind::AltynAsyr
        }
        async fn submit_card_payment(
            &self,
            _hold: &BookingHold,
            _card: &CardCredentials,
            _locale: Locale,
        ) -> Result<PaymentOutcome, DomainError> {
            self.submit_calls.fetch_add(1, Ordering::SeqCst);
            Ok(PaymentOutcome::Completed)
        }
        async fn submit_acs_otp(
            &self,
            _action_url: &str,
            _hidden_fields: &[(String, String)],
            _otp_field_name: &str,
            _otp_code: &str,
        ) -> Result<PaymentOutcome, DomainError> {
            Ok(PaymentOutcome::Completed)
        }
        async fn get_session_info(
            &self,
            _md_order: &str,
            _locale: Locale,
        ) -> Result<PaymentSessionInfo, DomainError> {
            Ok(PaymentSessionInfo {
                remaining_secs: Some(100),
                is_paid: true,
                amount_dirham: Some(4500),
            })
        }
    }

    let gw = Arc::new(AlreadyPaidGateway {
        submit_calls: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_gateway(gw.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Reconcile Paid", &cfg).await.unwrap();
    repo.claim_for_execution(task.id).await.unwrap();
    repo.mark_booking_locked(
        task.id,
        &BookingHold {
            hold_id: "H1".into(),
            checkout_url: "https://mpi.gov.tm/pay?mdOrder=md-already-paid".into(),
            bank: BankKind::AltynAsyr,
            md_order: Some("md-already-paid".into()),
            total_dirham: 4500,
            currency: Default::default(),
            display_amount_minor: None,
            expires_at_unix: None,
            summary: HoldSummary {
                mode: TransportMode::Rail,
                service_number: "606".into(),
                origin: "Aşgabat".into(),
                destination: "Türkmenbaşy".into(),
                departure_at: "2026-12-01 18:40".into(),
                arrival_at: "08:00".into(),
                unit_label: "Wagon 1".into(),
                total_dirham: 4500,
                currency: Default::default(),
                display_amount_minor: None,
                pnr_or_booking_code: None,
            },
        },
    )
    .await
    .unwrap();

    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: None,
    });
    let outcome = runner
        .resume_locked_payment(task.id, host, Arc::new(NoopEventSink))
        .await
        .unwrap();

    assert!(matches!(outcome, TaskOutcome::Completed { .. }));
    assert_eq!(gw.submit_calls.load(Ordering::SeqCst), 0);
}

#[tokio::test]
async fn air_guest_polling_still_triggers_customer_relogin_on_booking() {
    struct GuestAirProvider {
        booking_authed: Mutex<bool>,
    }
    #[async_trait]
    impl TransportProvider for GuestAirProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Air
        }
        async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(true) // Guest api_token is always alive during polling
        }
        async fn check_booking_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(*self.booking_authed.lock().await)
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
            assert_eq!(query.infant_count, 1);
            assert_eq!(query.adult_count, 1);
            Ok(vec![TripOffer {
                offer_id: "101".into(),
                mode: TransportMode::Air,
                service_number: "T5-101".into(),
                travel_date: "2026-12-05".into(),
                departure_time: "09:00".into(),
                arrival_time: "10:00".into(),
                origin_label: "ASB".into(),
                destination_label: "KRW".into(),
                min_price_dirham: 25_000,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 4,
                details: OfferDetails::Air(AirOfferDetails {
                    flight_id: "101".into(),
                    airline_code: "T5".into(),
                    direct_flight: true,
                    cabins: vec![AirCabinOption {
                        fare_id: "ECO".into(),
                        cabin: AirCabinClass::Economy,
                        price_dirham: 25_000,
                        display_amount_minor: None,
                        seats_left: 4,
                        baggage_kg: 20,
                        refundable: true,
                    }],
                }),
            }])
        }
        async fn evaluate_offer(
            &self,
            offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _locale: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(Some(offer.min_price_dirham))
        }
        async fn create_booking_hold(
            &self,
            offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _contact: &ContactInfo,
            _locale: Locale,
        ) -> Result<BookingHold, DomainError> {
            if !*self.booking_authed.lock().await {
                return Err(DomainError::SessionExpired);
            }
            Ok(BookingHold {
                hold_id: "AIR-1".into(),
                checkout_url: "https://mpi.gov.tm/pay?mdOrder=air-1".into(),
                bank: BankKind::AltynAsyr,
                md_order: Some("air-1".into()),
                total_dirham: offer.min_price_dirham,
                currency: Default::default(),
                display_amount_minor: None,
                expires_at_unix: None,
                summary: HoldSummary {
                    mode: TransportMode::Air,
                    service_number: offer.service_number.clone(),
                    origin: "ASB".into(),
                    destination: "KRW".into(),
                    departure_at: "2026-12-05 09:00".into(),
                    arrival_at: "10:00".into(),
                    unit_label: "Economy".into(),
                    total_dirham: offer.min_price_dirham,
                    currency: Default::default(),
                    display_amount_minor: None,
                    pnr_or_booking_code: None,
                },
            })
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

    struct BookingHost {
        air: Arc<GuestAirProvider>,
        relogins: AtomicUsize,
    }
    #[async_trait]
    impl CheckoutHostBridge for BookingHost {
        async fn load_card(&self, _id: &str) -> Result<CardCredentials, DomainError> {
            unreachable!()
        }
        async fn await_bank_otp(
            &self,
            _id: i64,
            _b: BankKind,
            _p: Option<&str>,
            _t: u64,
        ) -> Result<String, DomainError> {
            unreachable!()
        }
        async fn attempt_auto_relogin(&self, _id: i64, _l: Locale) -> Result<bool, DomainError> {
            self.relogins.fetch_add(1, Ordering::SeqCst);
            *self.air.booking_authed.lock().await = true;
            Ok(true)
        }
    }

    let air = Arc::new(GuestAirProvider {
        booking_authed: Mutex::new(false),
    });
    let registry = Arc::new(ProviderRegistry::new().register_provider(air.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let mut infant = sample_passenger();
    infant.dob = "2024-01-01".into();
    infant.tariff = Tariff::Child;

    let cfg = SniperTaskConfig {
        mode: TransportMode::Air,
        origin: LocationId::new("ASB"),
        destination: LocationId::new("KRW"),
        travel_dates: vec!["2026-12-05".into()],
        return_date: None,
        passengers: vec![sample_passenger(), infant],
        contact: sample_contact(),
        criteria: BookingCriteria::Air(AirCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Air Guest->Auth", &cfg).await.unwrap();
    let host = Arc::new(BookingHost {
        air,
        relogins: AtomicUsize::new(0),
    });
    let outcome = runner
        .run_task(
            task.id,
            host.clone(),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert_eq!(host.relogins.load(Ordering::SeqCst), 1);
    assert!(matches!(outcome, TaskOutcome::BookingLocked { .. }));
}

#[tokio::test]
async fn air_notify_only_stays_in_guest_scope_without_customer_relogin() {
    struct NotifyGuestAirProvider {
        booking_checks: AtomicUsize,
    }
    #[async_trait]
    impl TransportProvider for NotifyGuestAirProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Air
        }
        async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(true)
        }
        async fn check_booking_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            self.booking_checks.fetch_add(1, Ordering::SeqCst);
            Ok(false)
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
            Ok(vec![TripOffer {
                offer_id: "102".into(),
                mode: TransportMode::Air,
                service_number: "T5-102".into(),
                travel_date: "2026-12-05".into(),
                departure_time: "10:00".into(),
                arrival_time: "11:00".into(),
                origin_label: "ASB".into(),
                destination_label: "KRW".into(),
                min_price_dirham: 25_000,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 4,
                details: OfferDetails::Air(AirOfferDetails {
                    flight_id: "102".into(),
                    airline_code: "T5".into(),
                    direct_flight: true,
                    cabins: vec![AirCabinOption {
                        fare_id: "ECO".into(),
                        cabin: AirCabinClass::Economy,
                        price_dirham: 25_000,
                        display_amount_minor: None,
                        seats_left: 4,
                        baggage_kg: 20,
                        refundable: true,
                    }],
                }),
            }])
        }
        async fn evaluate_offer(
            &self,
            offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _locale: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(Some(offer.min_price_dirham))
        }
        async fn create_booking_hold(
            &self,
            _offer: &TripOffer,
            _criteria: &BookingCriteria,
            _passengers: &[PassengerInput],
            _contact: &ContactInfo,
            _locale: Locale,
        ) -> Result<BookingHold, DomainError> {
            unreachable!("NotifyOnly must not call create_booking_hold")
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

    let air = Arc::new(NotifyGuestAirProvider {
        booking_checks: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_provider(air.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Air,
        origin: LocationId::new("ASB"),
        destination: LocationId::new("KRW"),
        travel_dates: vec!["2026-12-05".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Air(AirCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::NotifyOnly,
        locale: Locale::Tk,
        dry_run: false,
    };
    let task = repo.create_task("Air NotifyOnly", &cfg).await.unwrap();
    let host = Arc::new(FakeHost {
        relogin_calls: AtomicUsize::new(0),
        provider_to_refresh: None,
    });
    let outcome = runner
        .run_task(
            task.id,
            host.clone(),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    assert_eq!(air.booking_checks.load(Ordering::SeqCst), 0);
    assert_eq!(host.relogin_calls.load(Ordering::SeqCst), 0);
    assert!(matches!(outcome, TaskOutcome::AlertMatched { .. }));
}

#[tokio::test]
async fn midnight_release_retries_inventory_taken_immediately_and_expires_cleanly() {
    struct MidnightProvider {
        hold_attempts: AtomicUsize,
    }
    #[async_trait]
    impl TransportProvider for MidnightProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Rail
        }
        async fn check_session_alive(&self, _locale: Locale) -> Result<bool, DomainError> {
            Ok(true)
        }
        async fn search_schedules(
            &self,
            _q: &RouteQuery,
            _l: Locale,
        ) -> Result<Vec<ScheduleEntry>, DomainError> {
            Ok(Vec::new())
        }
        async fn search_availability(
            &self,
            _q: &AvailabilityQuery,
            _l: Locale,
        ) -> Result<Vec<TripOffer>, DomainError> {
            Ok(vec![TripOffer {
                offer_id: "606:3".into(),
                mode: TransportMode::Rail,
                service_number: "606".into(),
                travel_date: "2026-12-12".into(),
                departure_time: "17:50".into(),
                arrival_time: "08:02".into(),
                origin_label: "Aşgabat".into(),
                destination_label: "Türkmenbaşy".into(),
                min_price_dirham: 4500,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 5,
                details: OfferDetails::Rail(RailOfferDetails {
                    checkout_path: "/booking/checkout?trip=606".into(),
                    wagon_classes: vec!["Plaskart".into()],
                }),
            }])
        }
        async fn evaluate_offer(
            &self,
            offer: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _l: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(Some(offer.min_price_dirham))
        }
        async fn create_booking_hold(
            &self,
            _o: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _ct: &ContactInfo,
            _l: Locale,
        ) -> Result<BookingHold, DomainError> {
            self.hold_attempts.fetch_add(1, Ordering::SeqCst);
            Err(DomainError::InventoryTaken)
        }
        async fn cancel_booking(&self, _h: &BookingHold, _l: Locale) -> Result<(), DomainError> {
            Ok(())
        }
        async fn list_tickets(&self, _l: Locale) -> Result<Vec<TicketPass>, DomainError> {
            Ok(Vec::new())
        }
    }

    struct IdleHost;
    #[async_trait]
    impl CheckoutHostBridge for IdleHost {
        async fn load_card(&self, _id: &str) -> Result<CardCredentials, DomainError> {
            unreachable!()
        }
        async fn await_bank_otp(
            &self,
            _id: i64,
            _b: BankKind,
            _p: Option<&str>,
            _t: u64,
        ) -> Result<String, DomainError> {
            unreachable!()
        }
        async fn attempt_auto_relogin(&self, _id: i64, _l: Locale) -> Result<bool, DomainError> {
            Ok(false)
        }
    }

    let provider = Arc::new(MidnightProvider {
        hold_attempts: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_provider(provider.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    // 2026-11-28 00:00:00+05:00 = 14 days before 2026-12-12
    let release_utc_ms = chrono::DateTime::parse_from_rfc3339("2026-11-28T00:00:00+05:00")
        .unwrap()
        .timestamp_millis();
    let clock = Arc::new(FakeClock::new(release_utc_ms - 500));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-12".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::MidnightRelease { window_sec: 2 },
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Midnight Test", &cfg).await.unwrap();
    let err = runner
        .run_task(
            task.id,
            Arc::new(IdleHost),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap_err();
    assert_eq!(err, DomainError::MidnightWindowExpired);
    // Within 1000ms window (~250ms polls), InventoryTaken must NOT be suppressed for 5s!
    assert!(
        provider.hold_attempts.load(Ordering::SeqCst) >= 2,
        "expected immediate retry on InventoryTaken during MidnightRelease"
    );
}

#[tokio::test]
async fn rate_limit_during_reauth_backs_off_instead_of_failing_task() {
    use std::sync::atomic::{AtomicUsize, Ordering};

    struct ReloginRateLimitProvider {
        search_calls: AtomicUsize,
    }
    #[async_trait]
    impl TransportProvider for ReloginRateLimitProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Rail
        }
        async fn check_session_alive(&self, _l: Locale) -> Result<bool, DomainError> {
            Ok(true)
        }
        async fn search_schedules(
            &self,
            _q: &RouteQuery,
            _l: Locale,
        ) -> Result<Vec<ScheduleEntry>, DomainError> {
            Ok(Vec::new())
        }
        async fn search_availability(
            &self,
            _q: &AvailabilityQuery,
            _l: Locale,
        ) -> Result<Vec<TripOffer>, DomainError> {
            let n = self.search_calls.fetch_add(1, Ordering::SeqCst);
            if n == 0 {
                Err(DomainError::SessionExpired)
            } else {
                Ok(vec![TripOffer {
                    offer_id: "606".into(),
                    mode: TransportMode::Rail,
                    service_number: "606".into(),
                    travel_date: "2026-12-12".into(),
                    departure_time: "17:50".into(),
                    arrival_time: "08:02".into(),
                    origin_label: "Aşgabat".into(),
                    destination_label: "Türkmenbaşy".into(),
                    min_price_dirham: 4500,
                        display_amount_minor: None,
                currency: Default::default(),
                display_amount_minor: None,
                    available_count: 1,
                    details: OfferDetails::Rail(RailOfferDetails {
                        checkout_path: "/en/orders/checkout/606".into(),
                        wagon_classes: vec!["KUPE".into()],
                    }),
                }])
            }
        }
        async fn evaluate_offer(
            &self,
            _o: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _l: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(Some(4500))
        }
        async fn create_booking_hold(
            &self,
            offer: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _ct: &ContactInfo,
            _l: Locale,
        ) -> Result<BookingHold, DomainError> {
            Ok(BookingHold {
                hold_id: "HOLD-606".into(),
                checkout_url: "https://mpi.altynasyr.tm/pay?mdOrder=test-1".into(),
                bank: BankKind::AltynAsyr,
                md_order: Some("test-1".into()),
                total_dirham: 4500,
                currency: Default::default(),
                display_amount_minor: None,
                expires_at_unix: Some(1_700_000_180),
                summary: HoldSummary {
                    mode: TransportMode::Rail,
                    service_number: offer.service_number.clone(),
                    origin: offer.origin_label.clone(),
                    destination: offer.destination_label.clone(),
                    departure_at: format!("{} {}", offer.travel_date, offer.departure_time),
                    arrival_at: offer.arrival_time.clone(),
                    unit_label: "Wagon 4 · Seat 12".into(),
                    total_dirham: 4500,
                    currency: Default::default(),
                    display_amount_minor: None,
                    pnr_or_booking_code: Some("TK99Z".into()),
                },
            })
        }
        async fn cancel_booking(&self, _h: &BookingHold, _l: Locale) -> Result<(), DomainError> {
            Ok(())
        }
        async fn list_tickets(&self, _l: Locale) -> Result<Vec<TicketPass>, DomainError> {
            Ok(Vec::new())
        }
    }

    struct ReloginRateLimitHost {
        attempts: AtomicUsize,
    }
    #[async_trait]
    impl CheckoutHostBridge for ReloginRateLimitHost {
        async fn load_card(&self, _id: &str) -> Result<CardCredentials, DomainError> {
            unreachable!()
        }
        async fn await_bank_otp(
            &self,
            _id: i64,
            _b: BankKind,
            _p: Option<&str>,
            _t: u64,
        ) -> Result<String, DomainError> {
            unreachable!()
        }
        async fn attempt_auto_relogin(&self, _id: i64, _l: Locale) -> Result<bool, DomainError> {
            let n = self.attempts.fetch_add(1, Ordering::SeqCst);
            if n == 0 {
                Err(DomainError::RateLimited {
                    retry_after_sec: Some(2),
                })
            } else {
                Ok(true)
            }
        }
    }

    let provider = Arc::new(ReloginRateLimitProvider {
        search_calls: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_provider(provider));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-12".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Relogin 429 Backoff", &cfg).await.unwrap();
    let outcome = runner
        .run_task(
            task.id,
            Arc::new(ReloginRateLimitHost {
                attempts: AtomicUsize::new(0),
            }),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();
    assert!(matches!(outcome, TaskOutcome::BookingLocked { .. }));
}

#[tokio::test]
async fn concurrent_sniper_tasks_and_search_service_coalesce_identical_queries() {
    use tokio::sync::Notify;

    struct CoalescingProvider {
        search_calls: AtomicUsize,
        gate: Arc<Notify>,
    }

    #[async_trait]
    impl TransportProvider for CoalescingProvider {
        fn mode(&self) -> TransportMode {
            TransportMode::Rail
        }
        async fn check_session_alive(&self, _l: Locale) -> Result<bool, DomainError> {
            Ok(true)
        }
        async fn search_schedules(
            &self,
            _q: &RouteQuery,
            _l: Locale,
        ) -> Result<Vec<ScheduleEntry>, DomainError> {
            Ok(Vec::new())
        }
        async fn search_availability(
            &self,
            q: &AvailabilityQuery,
            _l: Locale,
        ) -> Result<Vec<TripOffer>, DomainError> {
            self.search_calls.fetch_add(1, Ordering::SeqCst);
            self.gate.notified().await;
            Ok(vec![TripOffer {
                offer_id: "shared-offer".into(),
                mode: TransportMode::Rail,
                service_number: "606".into(),
                origin_label: q.origin.0.clone(),
                destination_label: q.destination.0.clone(),
                travel_date: q.travel_date.clone(),
                departure_time: "22:10".into(),
                arrival_time: "08:30".into(),
                min_price_dirham: 5_000,
                        display_amount_minor: None,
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
            _o: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _l: Locale,
        ) -> Result<Option<u64>, DomainError> {
            Ok(Some(5_000))
        }
        async fn create_booking_hold(
            &self,
            o: &TripOffer,
            _c: &BookingCriteria,
            _p: &[PassengerInput],
            _contact: &ContactInfo,
            _l: Locale,
        ) -> Result<BookingHold, DomainError> {
            Ok(BookingHold {
                hold_id: "HOLD-COAL".into(),
                checkout_url: "https://mpi.altynasyr.tm/pay?mdOrder=c1".into(),
                bank: BankKind::AltynAsyr,
                md_order: Some("c1".into()),
                total_dirham: 5_000,
                currency: Default::default(),
                display_amount_minor: None,
                expires_at_unix: Some(1_700_000_180),
                summary: HoldSummary {
                    mode: TransportMode::Rail,
                    service_number: o.service_number.clone(),
                    origin: o.origin_label.clone(),
                    destination: o.destination_label.clone(),
                    departure_at: "2026-12-14 22:10".into(),
                    arrival_at: "08:30".into(),
                    unit_label: "Wagon 1 · Seat 1".into(),
                    total_dirham: 5_000,
                    currency: Default::default(),
                    display_amount_minor: None,
                    pnr_or_booking_code: None,
                },
            })
        }
        async fn cancel_booking(
            &self,
            _hold: &BookingHold,
            _locale: Locale,
        ) -> Result<(), DomainError> {
            Ok(())
        }
        async fn list_tickets(&self, _l: Locale) -> Result<Vec<TicketPass>, DomainError> {
            Ok(Vec::new())
        }
    }

    let gate = Arc::new(Notify::new());
    let provider = Arc::new(CoalescingProvider {
        search_calls: AtomicUsize::new(0),
        gate: Arc::clone(&gate),
    });
    let registry = Arc::new(ProviderRegistry::new().register_provider(provider.clone()));
    let repo = Arc::new(InMemoryRepo::new());
    let clock = Arc::new(FakeClock::new(1_700_000_000_000));
    let runner = Arc::new(SniperRunner::new(
        Arc::clone(&registry),
        repo.clone(),
        clock,
        Arc::new(AuthCoordinator::new()),
    ));
    let search_svc = velox_application::search_service::SearchService::new(Arc::clone(&registry));

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-14".into()],
        return_date: None,
        passengers: vec![sample_passenger()],
        contact: sample_contact(),
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let t1 = repo.create_task("Coalesce-1", &cfg).await.unwrap();
    let t2 = repo.create_task("Coalesce-2", &cfg).await.unwrap();
    let q = AvailabilityQuery {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_date: "2026-12-14".into(),
        return_date: None,
        adult_count: 1,
        child_count: 0,
        infant_count: 0,
    };

    let h1 = runner.run_task(
        t1.id,
        Arc::new(FakeHost {
            relogin_calls: AtomicUsize::new(0),
            provider_to_refresh: None,
        }),
        Arc::new(NoopEventSink),
        CancellationToken::new(),
    );
    let h2 = runner.run_task(
        t2.id,
        Arc::new(FakeHost {
            relogin_calls: AtomicUsize::new(0),
            provider_to_refresh: None,
        }),
        Arc::new(NoopEventSink),
        CancellationToken::new(),
    );
    let h3 = search_svc.search_availability(&q, Locale::Tk);

    let release = async {
        tokio::time::sleep(std::time::Duration::from_millis(50)).await;
        gate.notify_waiters();
    };

    let (o1, o2, o3, _) = tokio::join!(h1, h2, h3, release);
    assert!(matches!(o1.unwrap(), TaskOutcome::BookingLocked { .. }));
    assert!(matches!(o2.unwrap(), TaskOutcome::BookingLocked { .. }));
    assert_eq!(o3.unwrap().len(), 1);
    assert_eq!(provider.search_calls.load(Ordering::SeqCst), 1);
}
