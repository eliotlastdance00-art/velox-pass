#![allow(clippy::unwrap_used)]

use velox_domain::model::offer::{BookingCriteria, RailCriteria};
use velox_domain::model::passenger::ContactInfo;
use velox_domain::model::task::{PaymentPolicy, SniperTaskConfig, TaskStatus, TriggerMode};
use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary};
use velox_domain::model::transport::{Locale, LocationId, TransportMode};
use velox_domain::ports::TaskRepository;
use velox_infra_sqlite::SqliteTaskRepository;

fn sample_cfg(mode: TransportMode) -> SniperTaskConfig {
    SniperTaskConfig {
        mode,
        origin: LocationId::new("1"),
        destination: LocationId::new("2"),
        travel_dates: vec!["2026-12-10".into()],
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
        payment_policy: PaymentPolicy::ReserveOnly {
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    }
}

#[tokio::test]
async fn atomic_task_lifecycle_and_kv_work() {
    let repo = SqliteTaskRepository::open_in_memory().unwrap();
    assert_eq!(repo.schema_version().unwrap(), 2);

    let task = repo
        .create_task("Rail #606", &sample_cfg(TransportMode::Rail))
        .await
        .unwrap();
    assert!(repo.claim_for_execution(task.id).await.unwrap());
    assert!(!repo.claim_for_execution(task.id).await.unwrap());

    repo.recover_stale_tasks().unwrap();
    assert_eq!(
        repo.get_task(task.id).await.unwrap().unwrap().status,
        TaskStatus::Pending
    );
    assert!(repo.claim_for_execution(task.id).await.unwrap());

    let hold = BookingHold {
        hold_id: "h-1".into(),
        checkout_url: "https://railway.gov.tm/pay".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("md-1".into()),
        total_dirham: 4500,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: Some(1_900_000_000),
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-10 18:40".into(),
            arrival_at: "06:15".into(),
            unit_label: "Wagon 4".into(),
            total_dirham: 4500,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    };
    repo.mark_booking_locked(task.id, &hold).await.unwrap();
    assert!(!repo.claim_for_execution(task.id).await.unwrap());
    assert!(repo.mark_paying(task.id).await.unwrap());
    repo.mark_completed(task.id).await.unwrap();
    assert_eq!(
        repo.get_task(task.id).await.unwrap().unwrap().status,
        TaskStatus::Completed
    );

    repo.set_kv("k1", "v1").unwrap();
    assert_eq!(repo.get_kv("k1").unwrap().as_deref(), Some("v1"));
    repo.delete_kv("k1").unwrap();
    assert_eq!(repo.get_kv("k1").unwrap(), None);
}

#[tokio::test]
async fn paying_crash_recovers_to_booking_locked_and_logs_are_pruned_to_500() {
    use velox_domain::model::task::LogLevel;

    let repo = SqliteTaskRepository::open_in_memory().unwrap();
    let task = repo
        .create_task("Crash Recovery", &sample_cfg(TransportMode::Rail))
        .await
        .unwrap();
    assert!(repo.claim_for_execution(task.id).await.unwrap());
    let hold = BookingHold {
        hold_id: "h-crash".into(),
        checkout_url: "https://railway.gov.tm/pay".into(),
        bank: BankKind::AltynAsyr,
        md_order: Some("md-crash".into()),
        total_dirham: 5000,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: Some(1_900_000_900),
        summary: HoldSummary {
            mode: TransportMode::Rail,
            service_number: "606".into(),
            origin: "Aşgabat".into(),
            destination: "Türkmenbaşy".into(),
            departure_at: "2026-12-10 18:40".into(),
            arrival_at: "06:15".into(),
            unit_label: "Wagon 2".into(),
            total_dirham: 5000,
            currency: Default::default(),
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    };
    repo.mark_booking_locked(task.id, &hold).await.unwrap();
    assert!(repo.mark_paying(task.id).await.unwrap());

    // Simulate process crash while Paying -> recovery rolls back to BookingLocked with hold intact
    repo.recover_stale_tasks().unwrap();
    let recovered = repo.get_task(task.id).await.unwrap().unwrap();
    assert_eq!(recovered.status, TaskStatus::BookingLocked);
    assert!(recovered.booking_hold.is_some());

    // Log pruning keeps the newest 500 entries per task
    for i in 0..520 {
        repo.append_log(task.id, LogLevel::Info, &format!("msg-{i}"))
            .await
            .unwrap();
    }
    let logs = repo.get_logs(task.id, 600).unwrap();
    assert_eq!(logs.len(), 500);
    assert_eq!(logs[0].message, "msg-519");
    assert_eq!(logs[499].message, "msg-20");
}

/// A double tap on "create task" must never queue two purchases.
#[tokio::test]
async fn identical_task_submitted_twice_returns_the_first_one() {
    let repo = SqliteTaskRepository::open_in_memory().unwrap();
    let cfg = sample_cfg(TransportMode::Rail);

    let first = repo.create_task("Rail #606", &cfg).await.unwrap();
    let second = repo.create_task("Rail #606 (again)", &cfg).await.unwrap();

    assert_eq!(
        second.id, first.id,
        "duplicate must reuse the existing task"
    );
    assert_eq!(repo.list_tasks().await.unwrap().len(), 1);
}

/// A different purchase is a different task, even if it looks similar.
#[tokio::test]
async fn a_different_date_or_budget_is_a_new_task() {
    let repo = SqliteTaskRepository::open_in_memory().unwrap();

    let base = sample_cfg(TransportMode::Rail);
    let mut other_date = base.clone();
    other_date.travel_dates = vec!["2026-12-11".into()];
    let mut other_budget = base.clone();
    other_budget.max_total_dirham = Some(9_000);

    let a = repo.create_task("a", &base).await.unwrap();
    let b = repo.create_task("b", &other_date).await.unwrap();
    let c = repo.create_task("c", &other_budget).await.unwrap();

    assert_ne!(a.id, b.id);
    assert_ne!(a.id, c.id);
    assert_eq!(repo.list_tasks().await.unwrap().len(), 3);
}

/// Only *unstarted* tasks are deduplicated: once a task is running it is a real
/// purchase attempt and a second request deserves its own row.
#[tokio::test]
async fn a_running_task_is_not_reused_for_a_new_submission() {
    let repo = SqliteTaskRepository::open_in_memory().unwrap();
    let cfg = sample_cfg(TransportMode::Rail);

    let first = repo.create_task("first", &cfg).await.unwrap();
    assert!(repo.claim_for_execution(first.id).await.unwrap());

    let second = repo.create_task("second", &cfg).await.unwrap();
    assert_ne!(second.id, first.id);
    assert_eq!(repo.list_tasks().await.unwrap().len(), 2);
}
