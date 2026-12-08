use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, SniperTask, TaskStatus};
use velox_domain::model::transport::Locale;
use velox_domain::ports::TaskRepository;

use crate::registry::ProviderRegistry;

/// Same bound as the payment sweep: waking the phone must not become a burst.
pub const MAX_HOLDS_PER_SWEEP: usize = 5;

/// What one lease sweep released.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct HoldLeaseReport {
    /// Tasks holding a lease that is already over.
    pub expired: usize,
    /// Holds actually released at the provider.
    pub released: usize,
    /// Tasks skipped because their payment may still be in flight.
    pub skipped_paying: usize,
    /// Governor asked us to slow down.
    pub rate_limited: bool,
}

/// Holds whose lease is over and that can be safely withdrawn.
///
/// A `Paying` task is **never** a candidate: that is the one state where money
/// may already be moving, and releasing its seat could lose a paid ticket.
/// `Completed` tasks keep their hold because the ticket lives there.
pub fn expired_hold_candidates(tasks: &[SniperTask], now_unix: i64) -> Vec<&SniperTask> {
    let mut out: Vec<&SniperTask> = tasks
        .iter()
        .filter(|t| {
            matches!(
                t.status,
                TaskStatus::Pending | TaskStatus::Running | TaskStatus::BookingLocked
            )
        })
        .filter(|t| {
            t.booking_hold
                .as_ref()
                .and_then(|h| h.expires_at_unix)
                .is_some_and(|expires| expires <= now_unix)
        })
        .collect();
    out.sort_by_key(|t| {
        (
            t.booking_hold
                .as_ref()
                .and_then(|h| h.expires_at_unix)
                .unwrap_or(i64::MAX),
            t.id,
        )
    });
    out
}

/// Release inventory that nobody is going to pay for.
///
/// Only calls `cancel_booking`; it never books, never charges and never touches a
/// task whose payment is still being settled.
pub async fn sweep_expired_holds(
    registry: &Arc<ProviderRegistry>,
    repo: &Arc<dyn TaskRepository>,
    now_unix: i64,
    locale: Locale,
) -> Result<HoldLeaseReport, DomainError> {
    let tasks = repo.list_tasks().await?;
    let mut report = HoldLeaseReport::default();

    for task in expired_hold_candidates(&tasks, now_unix)
        .into_iter()
        .take(MAX_HOLDS_PER_SWEEP)
    {
        let Some(hold) = task.booking_hold.as_ref() else {
            continue;
        };
        // Belt and braces: the filter above already excludes these, and this
        // guard keeps the invariant even if the filter changes later.
        if matches!(task.status, TaskStatus::Paying | TaskStatus::Completed) {
            report.skipped_paying += 1;
            continue;
        }
        let provider = registry.provider(hold.summary.mode)?;
        report.expired += 1;

        match provider.cancel_booking(hold, locale).await {
            Ok(()) => {
                report.released += 1;
                let msg = log_lease_released(locale, &hold.summary.service_number);
                repo.append_log(task.id, LogLevel::Info, &msg).await?;
                // Clearing the hold makes the sweep idempotent: the next pass has
                // nothing to release for this task.
                repo.mark_failed(task.id, &msg).await?;
            }
            // Already gone at the provider: treat as released, still clear it.
            Err(DomainError::InventoryTaken) | Err(DomainError::InventoryMismatch) => {
                report.released += 1;
                let msg = log_lease_released(locale, &hold.summary.service_number);
                repo.mark_failed(task.id, &msg).await?;
            }
            Err(DomainError::RateLimited { .. }) => {
                report.rate_limited = true;
                break;
            }
            // Network problem: the lease stays, the next sweep tries again.
            Err(_) => {}
        }
    }

    Ok(report)
}

fn log_lease_released(locale: Locale, service: &str) -> String {
    match locale {
        Locale::Tk => format!("{service}: möhleti geçen ýer goýberildi (töleg alynmady)"),
        Locale::Ru => format!("{service}: просроченное место освобождено (оплата не проводилась)"),
        Locale::En => format!("{service}: expired hold released (nothing was charged)"),
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;
    use velox_domain::model::money::Currency;
    use velox_domain::model::offer::{BookingCriteria, RailCriteria};
    use velox_domain::model::passenger::ContactInfo;
    use velox_domain::model::task::{PaymentPolicy, SniperTaskConfig, TriggerMode};
    use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary};
    use velox_domain::model::transport::{LocationId, TransportMode};

    fn cfg() -> SniperTaskConfig {
        SniperTaskConfig {
            mode: TransportMode::Rail,
            origin: LocationId::new("1"),
            destination: LocationId::new("2"),
            travel_dates: vec!["2026-12-01".into()],
            return_date: None,
            passengers: vec![],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            criteria: BookingCriteria::Rail(RailCriteria::default()),
            departure_time_min: None,
            departure_time_max: None,
            max_total_dirham: None,
            trigger: TriggerMode::Immediate {
                poll_interval_sec: 5,
            },
            payment_policy: PaymentPolicy::ReserveOnly {
                bank: BankKind::AltynAsyr,
            },
            locale: Locale::Tk,
            dry_run: false,
        }
    }

    fn task(id: i64, status: TaskStatus, expires_at_unix: Option<i64>) -> SniperTask {
        SniperTask {
            id,
            name: format!("task-{id}"),
            status,
            config: cfg(),
            booking_hold: expires_at_unix.map(|exp| BookingHold {
                hold_id: format!("h-{id}"),
                checkout_url: "https://railway.gov.tm/pay".into(),
                bank: BankKind::AltynAsyr,
                md_order: Some(format!("md-{id}")),
                total_dirham: 4_000,
                currency: Currency::Tmt,
                display_amount_minor: None,
                expires_at_unix: Some(exp),
                summary: HoldSummary {
                    mode: TransportMode::Rail,
                    service_number: "606".into(),
                    origin: "ASB".into(),
                    destination: "MYP".into(),
                    departure_at: "2026-12-01 08:00".into(),
                    arrival_at: "2026-12-01 18:00".into(),
                    unit_label: "Wagon 4".into(),
                    total_dirham: 4_000,
                    currency: Currency::Tmt,
                    display_amount_minor: None,
                    pnr_or_booking_code: None,
                },
            }),
            last_error: None,
            created_at_ts: 0,
            updated_at_ts: 0,
        }
    }

    #[test]
    fn only_overdue_unpaid_holds_are_candidates() {
        let now = 1_000;
        let tasks = vec![
            task(1, TaskStatus::BookingLocked, Some(900)), // overdue -> yes
            task(2, TaskStatus::BookingLocked, Some(1_500)), // still alive
            task(3, TaskStatus::BookingLocked, None),      // no lease
            task(4, TaskStatus::Completed, Some(900)),     // paid ticket
            task(5, TaskStatus::Pending, Some(1_000)),     // exactly now -> yes
        ];
        let picked: Vec<i64> = expired_hold_candidates(&tasks, now)
            .iter()
            .map(|t| t.id)
            .collect();
        assert_eq!(picked, vec![1, 5]);
    }

    #[test]
    fn a_paying_hold_is_never_released() {
        let now = 2_000;
        let tasks = vec![task(7, TaskStatus::Paying, Some(10))];
        assert!(expired_hold_candidates(&tasks, now).is_empty());
    }
}
