#[allow(clippy::unwrap_used)]
#[tokio::test]
async fn engine_catalogs_validation_and_task_crud_work() {
    use velox_app_ffi::{
        get_airports, get_all_stations, get_wagon_layout, normalize_phone, search_stations,
        FfiBankKind, FfiBerthPreference, FfiBookingCriteria, FfiContactInfo, FfiLocale,
        FfiPaymentPolicy, FfiRailCriteria, FfiSniperTaskConfig, FfiTaskStatus, FfiTransportMode,
        FfiTriggerMode, VeloxEngine,
    };

    assert_eq!(get_all_stations().len(), 142);
    assert_eq!(
        search_stations("asgabat".into(), FfiLocale::Tk)
            .first()
            .map(|s| s.id),
        Some(17)
    );
    assert!(get_wagon_layout("PL60".into()).is_some());
    assert_eq!(get_airports().len(), 7);
    assert_eq!(
        normalize_phone("+993 63 12 34 56".into()).unwrap(),
        "63123456"
    );

    let engine = VeloxEngine::new_in_memory(None, None).unwrap();
    let cfg = FfiSniperTaskConfig {
        mode: FfiTransportMode::Rail,
        origin: "17".into(),
        destination: "6".into(),
        travel_dates: vec!["2026-12-10".into()],
        return_date: None,
        passengers: vec![],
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
}
