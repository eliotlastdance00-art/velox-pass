use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::task::{SniperTask, TaskStatus};
use velox_domain::model::transport::Locale;
use velox_domain::ports::TaskRepository;

use crate::payment_reconcile::{reconcile_task_payment, PaymentReconcile};
use crate::registry::ProviderRegistry;

/// Upper bound per sweep so a phone waking up does not hammer the bank with a
/// hundred status calls. Oldest tasks are settled first; the rest waits for the
/// next tick.
pub const MAX_TASKS_PER_SWEEP: usize = 5;

/// What one sweep did. Deliberately boring: it is only a report for logs/UI.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct RecoveryReport {
    /// Tasks whose status was `Paying` and that carried a bank order id.
    pub candidates: usize,
    /// Tasks actually asked the bank about.
    pub checked: usize,
    /// Bank confirmed the money: task moved to `Completed`.
    pub paid: usize,
    /// Bank still unsure: task stays `Paying`, customer can finish it.
    pub still_pending: usize,
    /// Hold window is over and no money was taken: task moved to `Failed`.
    pub expired: usize,
    /// Governor asked us to slow down; the sweep stopped early.
    pub rate_limited: bool,
}

impl RecoveryReport {
    /// Nothing to tell the user (no money moved, nothing changed).
    pub fn is_quiet(&self) -> bool {
        self.paid == 0 && self.expired == 0
    }
}

/// Find the tasks worth asking the bank about.
///
/// A `Paying` task without an `md_order` cannot be reconciled — it is not a
/// candidate, and it is left exactly as it is (never silently failed).
pub fn payment_candidates(tasks: &[SniperTask]) -> Vec<&SniperTask> {
    let mut out: Vec<&SniperTask> = tasks
        .iter()
        .filter(|t| t.status == TaskStatus::Paying)
        .filter(|t| {
            t.booking_hold
                .as_ref()
                .and_then(|h| h.md_order.as_deref())
                .is_some_and(|o| !o.trim().is_empty())
        })
        .collect();
    // Oldest first: the task that has been waiting longest is the one most
    // likely to have money already gone.
    out.sort_by_key(|t| (t.updated_at_ts, t.id));
    out
}

/// One pass of the payment-recovery sweep.
///
/// **Read-only against money**: it calls `get_session_info` via
/// [`reconcile_task_payment`] and writes the verdict. It never charges, never
/// re-locks a hold, and never releases inventory.
pub async fn sweep_unconfirmed_payments(
    registry: &Arc<ProviderRegistry>,
    repo: &Arc<dyn TaskRepository>,
    locale: Locale,
) -> Result<RecoveryReport, DomainError> {
    let tasks = repo.list_tasks().await?;
    let candidates = payment_candidates(&tasks);
    let mut report = RecoveryReport {
        candidates: candidates.len(),
        ..RecoveryReport::default()
    };

    for task in candidates.into_iter().take(MAX_TASKS_PER_SWEEP) {
        let Some(hold) = task.booking_hold.as_ref() else {
            continue;
        };
        let Some(md_order) = hold.md_order.as_deref() else {
            continue;
        };
        report.checked += 1;

        match reconcile_task_payment(registry, repo, task.id, hold.bank, md_order, locale).await {
            Ok(PaymentReconcile::Paid) => report.paid += 1,
            Ok(PaymentReconcile::Pending { .. }) => report.still_pending += 1,
            Ok(PaymentReconcile::Expired) | Ok(PaymentReconcile::NotPayable) => {
                report.expired += 1;
            }
            // Never fight the governor: the next tick will continue where this
            // one stopped, oldest task first.
            Err(DomainError::RateLimited { .. }) => {
                report.rate_limited = true;
                break;
            }
            // A network hiccup says nothing about the payment. Leave the task
            // `Paying` and try again later; do not invent a failure.
            Err(_) => {}
        }
    }

    Ok(report)
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;
    use velox_domain::model::money::Currency;
    use velox_domain::model::offer::{BookingCriteria, RailCriteria};
    use velox_domain::model::passenger::{
        ContactInfo, Gender, IdentityType, PassengerInput, Tariff,
    };
    use velox_domain::model::task::{PaymentPolicy, SniperTaskConfig, TriggerMode};
    use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary};
    use velox_domain::model::transport::{LocationId, TransportMode};

    fn sample_cfg() -> SniperTaskConfig {
        SniperTaskConfig {
            mode: TransportMode::Rail,
            origin: LocationId::new("1"),
            destination: LocationId::new("2"),
            travel_dates: vec!["2026-12-01".into()],
            return_date: None,
            passengers: vec![PassengerInput {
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
            }],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            criteria: BookingCriteria::Rail(RailCriteria::default()),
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
        }
    }

    fn task(id: i64, status: TaskStatus, md_order: Option<&str>, updated_at_ts: i64) -> SniperTask {
        SniperTask {
            id,
            name: format!("task-{id}"),
            status,
            config: sample_cfg(),
            booking_hold: md_order.map(|order| BookingHold {
                hold_id: format!("h-{id}"),
                checkout_url: "https://railway.gov.tm/pay".into(),
                bank: BankKind::AltynAsyr,
                md_order: Some(order.to_string()),
                total_dirham: 4_000,
                currency: Currency::Tmt,
                display_amount_minor: None,
                expires_at_unix: None,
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
            updated_at_ts,
        }
    }

    #[test]
    fn only_paying_tasks_with_an_order_are_candidates() {
        let tasks = vec![
            task(1, TaskStatus::Paying, Some("md-1"), 10),
            task(2, TaskStatus::Paying, None, 5),
            task(3, TaskStatus::Completed, Some("md-3"), 1),
            task(4, TaskStatus::Paying, Some("   "), 2),
            task(5, TaskStatus::Paying, Some("md-5"), 3),
        ];
        let picked: Vec<i64> = payment_candidates(&tasks).iter().map(|t| t.id).collect();
        // Oldest `updated_at_ts` first, blank/absent orders ignored.
        assert_eq!(picked, vec![5, 1]);
    }

    #[test]
    fn quiet_report_means_nothing_to_tell_the_user() {
        let report = RecoveryReport {
            candidates: 3,
            checked: 3,
            still_pending: 3,
            ..RecoveryReport::default()
        };
        assert!(report.is_quiet());
        assert!(!RecoveryReport {
            paid: 1,
            ..RecoveryReport::default()
        }
        .is_quiet());
    }
}
