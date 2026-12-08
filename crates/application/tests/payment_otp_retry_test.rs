#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;

use async_trait::async_trait;
use tokio::sync::Mutex;
use velox_application::payment_coordinator::finalize_hold_payment;
use velox_application::registry::ProviderRegistry;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BerthPreference, BookingCriteria, RailCriteria};
use velox_domain::model::passenger::ContactInfo;
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTask, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::ticket::{
    AcsChallenge, BankKind, BookingHold, CardCredentials, HoldSummary, PaymentOutcome,
    PaymentSessionInfo,
};
use velox_domain::model::transport::{Locale, LocationId, TransportMode};
use velox_domain::ports::{CheckoutHostBridge, PaymentGateway, TaskEventSink, TaskRepository};

struct MockGateway {
    otp_calls: AtomicUsize,
}

#[async_trait]
impl PaymentGateway for MockGateway {
    fn bank(&self) -> BankKind {
        BankKind::AltynAsyr
    }

    async fn get_session_info(
        &self,
        _md_order: &str,
        _locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError> {
        Ok(PaymentSessionInfo {
            is_paid: false,
            remaining_secs: Some(120),
            redirect_url: None,
            amount_dirham: Some(4395),
        })
    }

    async fn submit_card_payment(
        &self,
        _hold: &BookingHold,
        _card: &CardCredentials,
        _locale: Locale,
    ) -> Result<PaymentOutcome, DomainError> {
        Ok(PaymentOutcome::AcsOtpRequired {
            challenge: AcsChallenge {
                bank: BankKind::AltynAsyr,
                action_url: "https://acs.example/verify".into(),
                hidden_fields: Vec::new(),
                otp_field_name: "otp".into(),
                masked_phone: Some("+99363***56".into()),
                error_message: None,
            },
        })
    }

    async fn submit_acs_otp(
        &self,
        _action_url: &str,
        _hidden_fields: &[(String, String)],
        _otp_field_name: &str,
        otp: &str,
    ) -> Result<PaymentOutcome, DomainError> {
        self.otp_calls.fetch_add(1, Ordering::SeqCst);
        if otp == "654321" {
            Ok(PaymentOutcome::Completed)
        } else {
            Ok(PaymentOutcome::AcsOtpRequired {
                challenge: AcsChallenge {
                    bank: BankKind::AltynAsyr,
                    action_url: "https://acs.example/verify".into(),
                    hidden_fields: Vec::new(),
                    otp_field_name: "otp".into(),
                    masked_phone: Some("+99363***56".into()),
                    error_message: Some("Wrong OTP".into()),
                },
            })
        }
    }
}

struct MockRepo {
    status: Mutex<TaskStatus>,
}

#[async_trait]
impl TaskRepository for MockRepo {
    async fn create_task(
        &self,
        _name: &str,
        _config: &SniperTaskConfig,
    ) -> Result<SniperTask, DomainError> {
        unreachable!()
    }
    async fn get_task(&self, _id: i64) -> Result<Option<SniperTask>, DomainError> {
        unreachable!()
    }
    async fn list_tasks(&self) -> Result<Vec<SniperTask>, DomainError> {
        Ok(vec![])
    }
    async fn claim_for_execution(&self, _id: i64) -> Result<bool, DomainError> {
        Ok(true)
    }
    async fn mark_booking_locked(&self, _id: i64, _hold: &BookingHold) -> Result<(), DomainError> {
        Ok(())
    }
    async fn mark_paying(&self, _id: i64) -> Result<bool, DomainError> {
        let mut s = self.status.lock().await;
        if *s == TaskStatus::BookingLocked {
            *s = TaskStatus::Paying;
            Ok(true)
        } else {
            Ok(false)
        }
    }
    async fn mark_completed(&self, _id: i64) -> Result<(), DomainError> {
        *self.status.lock().await = TaskStatus::Completed;
        Ok(())
    }
    async fn mark_failed(&self, _id: i64, _err: &str) -> Result<(), DomainError> {
        *self.status.lock().await = TaskStatus::Failed;
        Ok(())
    }
    async fn mark_cancelled(&self, _id: i64) -> Result<(), DomainError> {
        *self.status.lock().await = TaskStatus::Cancelled;
        Ok(())
    }
    async fn append_log(&self, _id: i64, _lvl: LogLevel, _msg: &str) -> Result<(), DomainError> {
        Ok(())
    }
}

struct MockHost {
    otp_idx: AtomicUsize,
}

#[async_trait]
impl CheckoutHostBridge for MockHost {
    async fn load_card(&self, _card_profile_id: &str) -> Result<CardCredentials, DomainError> {
        Ok(CardCredentials {
            bank: BankKind::AltynAsyr,
            cardholder: "MAKSAT BERDIYEV".into(),
            pan: "9934111122223333".into(),
            expiry_month: "12".into(),
            expiry_year: "28".into(),
            cvc: "123".into(),
        })
    }
    async fn await_bank_otp(
        &self,
        _task_id: i64,
        _bank: BankKind,
        _masked_phone: Option<&str>,
        _timeout_sec: u64,
    ) -> Result<String, DomainError> {
        let idx = self.otp_idx.fetch_add(1, Ordering::SeqCst);
        Ok(if idx == 0 {
            "000000".into()
        } else {
            "654321".into()
        })
    }
    async fn attempt_auto_relogin(
        &self,
        _task_id: i64,
        _locale: Locale,
    ) -> Result<bool, DomainError> {
        Ok(false)
    }
}

struct NoopSink;
impl TaskEventSink for NoopSink {
    fn on_status_changed(&self, _task_id: i64, _status: TaskStatus) {}
    fn on_log(&self, _task_id: i64, _level: LogLevel, _message: &str) {}
    fn on_booking_locked(&self, _task_id: i64, _hold: &BookingHold) {}
    fn on_acs_fallback(&self, _task_id: i64, _bank: BankKind, _action_url: &str) {}
}

#[tokio::test]
async fn second_otp_attempt_succeeds_after_first_wrong_otp() {
    let gw = Arc::new(MockGateway {
        otp_calls: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_gateway(gw.clone()));
    let repo: Arc<dyn TaskRepository> = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::BookingLocked),
    });
    let host: Arc<dyn CheckoutHostBridge> = Arc::new(MockHost {
        otp_idx: AtomicUsize::new(0),
    });
    let sink: Arc<dyn TaskEventSink> = Arc::new(NoopSink);

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![],
        contact: ContactInfo {
            phone_digits: "63123456".into(),
            email: "a@b.tm".into(),
        },
        criteria: BookingCriteria::Rail(RailCriteria {
            allowed_train_numbers: vec![],
            wagon_type_priority: vec![3],
            allowed_wagon_numbers: vec![],
            berth_preference: BerthPreference::Any,
            require_same_compartment: false,
            prefer_middle_compartments: false,
            preferred_bank: Some(BankKind::AltynAsyr),
            departure_time_min: None,
            departure_time_max: None,
            extras_minimal: true,
            split_compartment_fallback: true,
        }),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 10,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let hold = BookingHold {
        hold_id: "h1".into(),
        checkout_url: "https://mpi.gov.tm/pay?mdOrder=abc".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("abc".into()),
        total_dirham: 4395,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: None,
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-01T17:50:00+05:00".into(),
            arrival_at: "2026-12-02T08:02:00+05:00".into(),
            unit_label: "Wagon 4".into(),
            total_dirham: 4395,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    };

    let outcome = finalize_hold_payment(&registry, &repo, 1, &cfg, hold, &host, &sink)
        .await
        .unwrap();
    assert!(matches!(outcome, TaskOutcome::Completed { .. }));
    assert_eq!(gw.otp_calls.load(Ordering::SeqCst), 2);
}

#[tokio::test]
async fn precheck_order_already_paid_completes_idempotently_without_charging() {
    struct PaidGateway {
        card_submits: AtomicUsize,
    }

    #[async_trait]
    impl PaymentGateway for PaidGateway {
        fn bank(&self) -> BankKind {
            BankKind::AltynAsyr
        }
        async fn get_session_info(
            &self,
            _md_order: &str,
            _locale: Locale,
        ) -> Result<PaymentSessionInfo, DomainError> {
            Err(DomainError::OrderAlreadyPaid)
        }
        async fn submit_card_payment(
            &self,
            _hold: &BookingHold,
            _card: &CardCredentials,
            _locale: Locale,
        ) -> Result<PaymentOutcome, DomainError> {
            self.card_submits.fetch_add(1, Ordering::SeqCst);
            Ok(PaymentOutcome::Completed)
        }
        async fn submit_acs_otp(
            &self,
            _action_url: &str,
            _hidden_fields: &[(String, String)],
            _otp_field_name: &str,
            _otp: &str,
        ) -> Result<PaymentOutcome, DomainError> {
            unreachable!()
        }
    }

    let gw = Arc::new(PaidGateway {
        card_submits: AtomicUsize::new(0),
    });
    let registry = Arc::new(ProviderRegistry::new().register_gateway(gw.clone()));
    let repo: Arc<dyn TaskRepository> = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::BookingLocked),
    });
    let host: Arc<dyn CheckoutHostBridge> = Arc::new(MockHost {
        otp_idx: AtomicUsize::new(0),
    });
    let sink: Arc<dyn TaskEventSink> = Arc::new(NoopSink);

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![],
        contact: ContactInfo {
            phone_digits: "63123456".into(),
            email: "a@b.tm".into(),
        },
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 10,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };
    let hold = BookingHold {
        hold_id: "h-paid".into(),
        checkout_url: "https://mpi.gov.tm/pay?mdOrder=paid-1".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("paid-1".into()),
        total_dirham: 4395,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: None,
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-01T17:50:00+05:00".into(),
            arrival_at: "2026-12-02T08:02:00+05:00".into(),
            unit_label: "Wagon 4".into(),
            total_dirham: 4395,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    };

    let outcome = finalize_hold_payment(&registry, &repo, 1, &cfg, hold, &host, &sink)
        .await
        .unwrap();
    assert!(matches!(outcome, TaskOutcome::Completed { .. }));
    assert_eq!(gw.card_submits.load(Ordering::SeqCst), 0);
}

#[tokio::test]
async fn transient_session_precheck_error_logs_warning_and_continues_to_payment() {
    struct PrecheckErrGateway;
    #[async_trait]
    impl PaymentGateway for PrecheckErrGateway {
        fn bank(&self) -> BankKind {
            BankKind::AltynAsyr
        }
        async fn get_session_info(
            &self,
            _md_order: &str,
            _locale: Locale,
        ) -> Result<PaymentSessionInfo, DomainError> {
            Err(DomainError::Protocol("temporary bank timeout".into()))
        }
        async fn submit_card_payment(
            &self,
            _hold: &BookingHold,
            _card: &CardCredentials,
            _locale: Locale,
        ) -> Result<PaymentOutcome, DomainError> {
            Ok(PaymentOutcome::Completed)
        }
        async fn submit_acs_otp(
            &self,
            _action_url: &str,
            _hidden_fields: &[(String, String)],
            _otp_field_name: &str,
            _otp: &str,
        ) -> Result<PaymentOutcome, DomainError> {
            unreachable!()
        }
    }

    struct RecordingSink {
        logs: Mutex<Vec<(LogLevel, String)>>,
    }
    impl TaskEventSink for RecordingSink {
        fn on_status_changed(&self, _task_id: i64, _status: TaskStatus) {}
        fn on_log(&self, _task_id: i64, level: LogLevel, message: &str) {
            if let Ok(mut g) = self.logs.try_lock() {
                g.push((level, message.to_string()));
            }
        }
        fn on_booking_locked(&self, _task_id: i64, _hold: &BookingHold) {}
        fn on_acs_fallback(&self, _task_id: i64, _bank: BankKind, _action_url: &str) {}
    }

    let registry = Arc::new(ProviderRegistry::new().register_gateway(Arc::new(PrecheckErrGateway)));
    let repo: Arc<dyn TaskRepository> = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::BookingLocked),
    });
    let host: Arc<dyn CheckoutHostBridge> = Arc::new(MockHost {
        otp_idx: AtomicUsize::new(0),
    });
    let sink_impl = Arc::new(RecordingSink {
        logs: Mutex::new(Vec::new()),
    });
    let sink: Arc<dyn TaskEventSink> = sink_impl.clone();

    let cfg = SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![],
        contact: ContactInfo {
            phone_digits: "63123456".into(),
            email: "a@b.tm".into(),
        },
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 10,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };
    let hold = BookingHold {
        hold_id: "h-warn".into(),
        checkout_url: "https://mpi.gov.tm/pay?mdOrder=warn-1".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("warn-1".into()),
        total_dirham: 4395,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: None,
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-01T17:50:00+05:00".into(),
            arrival_at: "2026-12-02T08:02:00+05:00".into(),
            unit_label: "Wagon 4".into(),
            total_dirham: 4395,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    };

    let outcome = finalize_hold_payment(&registry, &repo, 1, &cfg, hold, &host, &sink)
        .await
        .unwrap();
    assert!(matches!(outcome, TaskOutcome::Completed { .. }));

    let logs = sink_impl.logs.lock().await;
    assert!(
        logs.iter()
            .any(|(lvl, msg)| *lvl == LogLevel::Warn && msg.contains("temporary bank timeout")),
        "expected warning log, got {logs:?}"
    );
}

// ---------------------------------------------------------------------------
// Payment truth layer: a bank redirect must never be reported as a sold ticket.
// See docs/CODE_REVIEW_2026-12-08.md §3.1 and application/payment_reconcile.rs.
// ---------------------------------------------------------------------------

struct RedirectOnlyGateway {
    session_paid: bool,
}

#[async_trait]
impl PaymentGateway for RedirectOnlyGateway {
    fn bank(&self) -> BankKind {
        BankKind::AltynAsyr
    }

    async fn get_session_info(
        &self,
        _md_order: &str,
        _locale: Locale,
    ) -> Result<PaymentSessionInfo, DomainError> {
        Ok(PaymentSessionInfo {
            remaining_secs: Some(90),
            is_paid: self.session_paid,
            redirect_url: None,
            amount_dirham: Some(4395),
        })
    }

    async fn submit_card_payment(
        &self,
        _hold: &BookingHold,
        _card: &CardCredentials,
        _locale: Locale,
    ) -> Result<PaymentOutcome, DomainError> {
        Ok(PaymentOutcome::AcsFallbackRequired {
            action_url: "https://acs.example/3ds".into(),
        })
    }

    async fn submit_acs_otp(
        &self,
        _action_url: &str,
        _hidden_fields: &[(String, String)],
        _otp_field_name: &str,
        _otp: &str,
    ) -> Result<PaymentOutcome, DomainError> {
        unreachable!()
    }
}

fn autopay_cfg() -> SniperTaskConfig {
    SniperTaskConfig {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![],
        contact: ContactInfo {
            phone_digits: "63123456".into(),
            email: "a@b.tm".into(),
        },
        criteria: BookingCriteria::Rail(RailCriteria::default()),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: None,
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 10,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    }
}

fn sample_hold() -> BookingHold {
    BookingHold {
        hold_id: "h-truth".into(),
        checkout_url: "https://mpi.gov.tm/pay?mdOrder=truth-1".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("truth-1".into()),
        total_dirham: 4395,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: None,
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-01T17:50:00+05:00".into(),
            arrival_at: "2026-12-02T08:02:00+05:00".into(),
            unit_label: "Wagon 4".into(),
            total_dirham: 4395,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    }
}

#[tokio::test]
async fn acs_fallback_never_marks_task_completed() {
    let registry = Arc::new(ProviderRegistry::new().register_gateway(Arc::new(
        RedirectOnlyGateway {
            session_paid: false,
        },
    )));
    let repo_impl = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::BookingLocked),
    });
    let repo: Arc<dyn TaskRepository> = repo_impl.clone();
    let host: Arc<dyn CheckoutHostBridge> = Arc::new(MockHost {
        otp_idx: AtomicUsize::new(0),
    });
    let sink: Arc<dyn TaskEventSink> = Arc::new(NoopSink);

    let outcome = finalize_hold_payment(
        &registry,
        &repo,
        1,
        &autopay_cfg(),
        sample_hold(),
        &host,
        &sink,
    )
    .await
    .unwrap();
    assert!(
        matches!(outcome, TaskOutcome::AcsFallbackPending { .. }),
        "customer action must not be a Completed outcome"
    );

    assert_eq!(*repo_impl.status.lock().await, TaskStatus::Paying);
}

#[tokio::test]
async fn redirect_outcome_is_pending_and_keeps_action_url() {
    struct RedirectGateway;
    #[async_trait]
    impl PaymentGateway for RedirectGateway {
        fn bank(&self) -> BankKind {
            BankKind::AltynAsyr
        }
        async fn get_session_info(
            &self,
            _md_order: &str,
            _locale: Locale,
        ) -> Result<PaymentSessionInfo, DomainError> {
            Ok(PaymentSessionInfo {
                remaining_secs: Some(90),
                is_paid: false,
                redirect_url: None,
                amount_dirham: Some(4395),
            })
        }
        async fn submit_card_payment(
            &self,
            _hold: &BookingHold,
            _card: &CardCredentials,
            _locale: Locale,
        ) -> Result<PaymentOutcome, DomainError> {
            Ok(PaymentOutcome::Redirected {
                target_url: "https://mpi.gov.tm/merchants/pay?mdOrder=truth-1".into(),
            })
        }
        async fn submit_acs_otp(
            &self,
            _action_url: &str,
            _hidden_fields: &[(String, String)],
            _otp_field_name: &str,
            _otp: &str,
        ) -> Result<PaymentOutcome, DomainError> {
            unreachable!()
        }
    }

    let registry = Arc::new(ProviderRegistry::new().register_gateway(Arc::new(RedirectGateway)));
    let repo: Arc<dyn TaskRepository> = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::BookingLocked),
    });
    let host: Arc<dyn CheckoutHostBridge> = Arc::new(MockHost {
        otp_idx: AtomicUsize::new(0),
    });
    let sink: Arc<dyn TaskEventSink> = Arc::new(NoopSink);

    let outcome = finalize_hold_payment(
        &registry,
        &repo,
        1,
        &autopay_cfg(),
        sample_hold(),
        &host,
        &sink,
    )
    .await
    .unwrap();
    match outcome {
        TaskOutcome::AcsFallbackPending { action_url, .. } => {
            assert!(action_url.contains("mpi.gov.tm"), "got {action_url}");
        }
        other => panic!("expected AcsFallbackPending, got {other:?}"),
    }
}

#[tokio::test]
async fn reconcile_marks_completed_only_when_bank_confirms() {
    use velox_application::payment_reconcile::reconcile_task_payment;

    let registry = Arc::new(
        ProviderRegistry::new()
            .register_gateway(Arc::new(RedirectOnlyGateway { session_paid: true })),
    );
    let repo_impl = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::Paying),
    });
    let repo: Arc<dyn TaskRepository> = repo_impl.clone();

    let verdict = reconcile_task_payment(
        &registry,
        &repo,
        1,
        BankKind::AltynAsyr,
        "truth-1",
        Locale::Tk,
    )
    .await
    .unwrap();
    assert!(verdict.is_paid());
    assert_eq!(*repo_impl.status.lock().await, TaskStatus::Completed);
}

#[tokio::test]
async fn reconcile_leaves_task_paying_when_bank_is_silent() {
    use velox_application::payment_reconcile::reconcile_task_payment;

    let registry = Arc::new(ProviderRegistry::new().register_gateway(Arc::new(
        RedirectOnlyGateway {
            session_paid: false,
        },
    )));
    let repo_impl = Arc::new(MockRepo {
        status: Mutex::new(TaskStatus::Paying),
    });
    let repo: Arc<dyn TaskRepository> = repo_impl.clone();

    let verdict = reconcile_task_payment(
        &registry,
        &repo,
        1,
        BankKind::AltynAsyr,
        "truth-1",
        Locale::Tk,
    )
    .await
    .unwrap();
    assert!(!verdict.is_paid());
    assert_eq!(*repo_impl.status.lock().await, TaskStatus::Paying);
}
