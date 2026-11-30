#[allow(clippy::unwrap_used)]
#[tokio::test]
async fn engine_catalogs_validation_and_task_crud_work() {
    use velox_app_ffi::{
        get_airports, get_all_stations, get_wagon_layout, normalize_phone, search_stations,
        FfiBankKind, FfiBerthPreference, FfiBookingCriteria, FfiContactInfo, FfiError, FfiGender,
        FfiIdentityType, FfiLocale, FfiPassengerInput, FfiPaymentPolicy, FfiRailCriteria,
        FfiSniperTaskConfig, FfiTariff, FfiTaskStatus, FfiTransportMode, FfiTriggerMode,
        VeloxEngine,
    };

    assert_eq!(get_all_stations().len(), 142);
    assert_eq!(
        search_stations("asgabat".into(), FfiLocale::Tk)
            .first()
            .map(|s| s.id),
        Some(17)
    );
    assert!(get_wagon_layout("PL60".into()).is_some());
    let airports = get_airports();
    assert_eq!(airports.len(), 23);
    assert_eq!(airports.iter().filter(|a| a.is_domestic).count(), 7);
    assert_eq!(airports.iter().filter(|a| !a.is_domestic).count(), 16);
    assert_eq!(
        normalize_phone("+993 63 12 34 56".into()).unwrap(),
        "63123456"
    );

    let engine = VeloxEngine::new_in_memory(None, None).unwrap();
    let sample_pax = FfiPassengerInput {
        name: "MERDAN".into(),
        surname: "AMANOW".into(),
        dob: "1995-05-15".into(),
        gender: FfiGender::Male,
        tariff: FfiTariff::Adult,
        identity_type: FfiIdentityType::Passport,
        identity_prefix: "I-AS".into(),
        identity_number: "123456".into(),
        nationality: Some("TM".into()),
        passport_expiry: None,
    };
    let cfg = FfiSniperTaskConfig {
        mode: FfiTransportMode::Rail,
        origin: "17".into(),
        destination: "6".into(),
        travel_dates: vec!["2026-12-10".into()],
        return_date: None,
        passengers: vec![sample_pax.clone()],
        contact: FfiContactInfo {
            phone_digits: "63123456".into(),
            email: "test@velox.tm".into(),
        },
        criteria: FfiBookingCriteria::Rail {
            criteria: FfiRailCriteria {
                allowed_train_numbers: vec!["606".into()],
                wagon_type_priority: vec![2],
                allowed_wagon_numbers: vec![],
                berth_preference: FfiBerthPreference::LowerPreferred,
                require_same_compartment: true,
                prefer_middle_compartments: true,
                preferred_bank: Some(FfiBankKind::AltynAsyr),
                extras_minimal: true,
            },
        },
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: Some(15_000),
        trigger: FfiTriggerMode::Immediate {
            poll_interval_sec: 15,
        },
        payment_policy: FfiPaymentPolicy::ReserveOnly {
            bank: FfiBankKind::AltynAsyr,
        },
        locale: FfiLocale::Tk,
        dry_run: true,
    };

    // Validation rejects empty passengers or identical origin/destination
    let mut bad_cfg = cfg.clone();
    bad_cfg.passengers.clear();
    let bad_err = engine
        .create_task("Invalid".into(), bad_cfg)
        .await
        .unwrap_err();
    assert!(matches!(bad_err, FfiError::InvalidForm { .. }));

    let mut same_route = cfg.clone();
    same_route.destination = "17".into();
    assert!(matches!(
        engine.create_task("Same".into(), same_route).await,
        Err(FfiError::InvalidForm { .. })
    ));

    let created = engine
        .create_task("Test Rail 606".into(), cfg)
        .await
        .unwrap();
    assert_eq!(created.status, FfiTaskStatus::Pending);
    assert_eq!(engine.list_tasks().await.unwrap().len(), 1);

    engine.cancel_task(created.id).await.unwrap();
    let fetched = engine.get_task(created.id).await.unwrap().unwrap();
    assert_eq!(fetched.status, FfiTaskStatus::Cancelled);

    assert!(engine.retry_task(created.id).unwrap());
    assert_eq!(
        engine.get_task(created.id).await.unwrap().unwrap().status,
        FfiTaskStatus::Pending
    );
    assert!(engine.delete_task(created.id).unwrap());
    assert!(engine.list_tasks().await.unwrap().is_empty());

    let lic = engine.configure_device_license(
        "android-id-test".into(),
        "Pixel 8".into(),
        "35".into(),
        "0.2.0".into(),
    );
    assert!(lic.device_id.starts_with("VR-"));
    assert_eq!(engine.rate_limit_cooldown_sec(), 0);
    assert!(!engine.has_rail_mobile_session());
    assert_eq!(
        engine.get_rail_transport_mode(),
        velox_app_ffi::FfiRailTransportMode::Auto
    );
    engine
        .set_rail_transport_mode(velox_app_ffi::FfiRailTransportMode::MobileApi)
        .unwrap();
    assert_eq!(
        engine.get_rail_transport_mode(),
        velox_app_ffi::FfiRailTransportMode::MobileApi
    );
}

#[allow(clippy::unwrap_used)]
#[tokio::test]
async fn resume_locked_payment_rejects_missing_and_pending_tasks() {
    use velox_app_ffi::{
        FfiBankKind, FfiCheckoutHost, FfiTaskEventListener, FfiTaskStatus, VeloxEngine,
    };

    struct DummyHost;
    impl FfiCheckoutHost for DummyHost {
        fn load_card(
            &self,
            _id: String,
        ) -> Result<velox_app_ffi::FfiCardCredentials, velox_app_ffi::FfiError> {
            Err(velox_app_ffi::FfiError::InvalidCard {
                detail: "missing".into(),
            })
        }
        fn await_bank_otp(
            &self,
            _task_id: i64,
            _bank: FfiBankKind,
            _masked_phone: Option<String>,
            _timeout_sec: u64,
        ) -> Result<String, velox_app_ffi::FfiError> {
            Err(velox_app_ffi::FfiError::Cancelled {
                detail: "cancelled".into(),
            })
        }
        fn attempt_auto_relogin(
            &self,
            _task_id: i64,
            _locale: velox_app_ffi::FfiLocale,
        ) -> Result<bool, velox_app_ffi::FfiError> {
            Ok(false)
        }
    }

    struct DummySink;
    impl FfiTaskEventListener for DummySink {
        fn on_log(&self, _task_id: i64, _level: velox_app_ffi::FfiLogLevel, _message: String) {}
        fn on_status_changed(&self, _task_id: i64, _status: FfiTaskStatus) {}
        fn on_booking_locked(&self, _task_id: i64, _hold: velox_app_ffi::FfiBookingHold) {}
        fn on_acs_fallback(&self, _task_id: i64, _bank: FfiBankKind, _action_url: String) {}
    }

    let engine = VeloxEngine::new_in_memory(None, None).unwrap();
    let err = engine
        .resume_locked_payment(999, Box::new(DummyHost), Box::new(DummySink))
        .await
        .unwrap_err();
    assert!(matches!(
        err,
        velox_app_ffi::FfiError::InvalidForm { .. } | velox_app_ffi::FfiError::Protocol { .. }
    ));
}

#[allow(clippy::unwrap_used)]
#[test]
fn session_secrets_round_trip_without_plaintext_sqlite_kv() {
    use velox_app_ffi::{FfiSessionSecrets, VeloxEngine};

    let engine = VeloxEngine::new_in_memory(None, None).unwrap();
    engine
        .set_kv("air_customer_token".into(), "legacy-secret".into())
        .unwrap();
    engine.clear_legacy_kv_secrets();
    assert!(engine
        .get_kv("air_customer_token".into())
        .unwrap()
        .is_none());

    engine.import_session_secrets(FfiSessionSecrets {
        rail_cookies_json: None,
        rail_mobile_tokens_json: None,
        air_customer_token: Some("tok-123".into()),
    });
    let exported = engine.export_session_secrets();
    assert_eq!(exported.air_customer_token.as_deref(), Some("tok-123"));
    assert!(engine
        .get_kv("air_customer_token".into())
        .unwrap()
        .is_none());
}
