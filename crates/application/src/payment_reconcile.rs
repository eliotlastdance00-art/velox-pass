use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, TaskStatus};
use velox_domain::model::ticket::PaymentSessionInfo;
use velox_domain::ports::{PaymentGateway, TaskRepository};

use crate::registry::ProviderRegistry;

/// Hard cap on how long a `Paying` task may stay unconfirmed before the UI
/// should stop pretending the purchase is live. Bank RBS `remainingSecs`
/// normally expires well before this.
pub const RECONCILE_STALE_AFTER_SECS: i64 = 900;

/// Transport-agnostic payment reconciliation.
///
/// This is the **single source of truth** for "did the customer actually pay?".
/// Everything else (URL heuristics in the WebView, `Redirected` outcomes, the
/// user tapping "Done") is only a *hint* that a reconcile should run now.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum PaymentReconcile {
    /// Bank says no order at all (wrong/expired `mdOrder`) — nothing to pay.
    NotPayable,
    /// Session alive, money not taken yet.
    Pending {
        remaining_secs: Option<i64>,
        resume_url: Option<String>,
    },
    /// `orderStatus == 2` — verified sale.
    Paid,
    /// Hold window ran out and the bank never confirmed.
    Expired,
}

impl PaymentReconcile {
    pub fn is_paid(&self) -> bool {
        matches!(self, Self::Paid)
    }

    /// `Paying` state that we can no longer resolve (hold gone, window over).
    pub fn is_dead(&self) -> bool {
        matches!(self, Self::Expired | Self::NotPayable)
    }

    /// Where the customer must go to finish the payment, if anywhere.
    pub fn resume_url(&self) -> Option<&str> {
        match self {
            Self::Pending { resume_url, .. } => resume_url.as_deref(),
            _ => None,
        }
    }
}

/// Pure decision table — no I/O, unit-testable in microseconds.
pub fn classify_session(info: &PaymentSessionInfo) -> PaymentReconcile {
    if info.is_paid {
        return PaymentReconcile::Paid;
    }
    if info.remaining_secs == Some(0) {
        return PaymentReconcile::Expired;
    }
    PaymentReconcile::Pending {
        remaining_secs: info.remaining_secs,
        resume_url: info
            .redirect_url
            .as_deref()
            .map(str::trim)
            .filter(|u| !u.is_empty())
            .map(ToOwned::to_owned),
    }
}

/// Query the bank for one `mdOrder` and translate it into [`PaymentReconcile`].
pub async fn reconcile_payment(
    gateway: &Arc<dyn PaymentGateway>,
    md_order: &str,
    locale: velox_domain::model::transport::Locale,
) -> Result<PaymentReconcile, DomainError> {
    if md_order.trim().is_empty() {
        return Ok(PaymentReconcile::NotPayable);
    }
    match gateway.get_session_info(md_order, locale).await {
        Ok(info) => Ok(classify_session(&info)),
        Err(DomainError::OrderAlreadyPaid) => Ok(PaymentReconcile::Paid),
        Err(DomainError::PaymentExpired) => Ok(PaymentReconcile::Expired),
        Err(e @ DomainError::RateLimited { .. }) => Err(e),
        // "not found" style errors mean the hold is gone: not recoverable.
        Err(DomainError::InvalidForm(_))
        | Err(DomainError::PaymentError(_))
        | Err(DomainError::InvalidCard)
        | Err(DomainError::UserNotFound) => Ok(PaymentReconcile::NotPayable),
        Err(e) => Err(e),
    }
}

/// Apply a reconcile verdict to task storage. Idempotent.
///
/// * `Paid`      → `Completed` (only place in the codebase that may do this
///                 outside a verified gateway `Completed`).
/// * `Expired`   → `Failed` with an explicit "not charged" reason.
/// * `Pending`   → stays `Paying`; the caller shows the resume URL.
pub async fn apply_reconcile_result(
    repo: &Arc<dyn TaskRepository>,
    task_id: i64,
    verdict: &PaymentReconcile,
    locale: velox_domain::model::transport::Locale,
) -> Result<(), DomainError> {
    match verdict {
        PaymentReconcile::Paid => {
            repo.mark_completed(task_id).await?;
            repo.append_log(
                task_id,
                LogLevel::Info,
                &crate::sniper_logs::log_payment_confirmed(locale, "order"),
            )
            .await?;
        }
        PaymentReconcile::Expired | PaymentReconcile::NotPayable => {
            repo.mark_failed(task_id, "payment not confirmed (hold expired, no money charged)")
                .await?;
        }
        PaymentReconcile::Pending { remaining_secs, .. } => {
            let msg = match remaining_secs {
                Some(sec) => format!("payment pending, {sec}s left"),
                None => "payment pending".to_string(),
            };
            repo.append_log(task_id, LogLevel::Warn, &msg).await?;
        }
    }
    Ok(())
}

/// Convenience used by the FFI facade: reconcile one task end-to-end and return
/// the verdict plus the `TaskStatus` the caller should broadcast.
pub async fn reconcile_task_payment(
    registry: &Arc<ProviderRegistry>,
    repo: &Arc<dyn TaskRepository>,
    task_id: i64,
    bank: velox_domain::model::ticket::BankKind,
    md_order: &str,
    locale: velox_domain::model::transport::Locale,
) -> Result<PaymentReconcile, DomainError> {
    let gateway = registry.gateway(bank)?;
    let verdict = reconcile_payment(&gateway, md_order, locale).await?;
    apply_reconcile_result(repo, task_id, &verdict, locale).await?;
    Ok(verdict)
}

/// Status the UI should show for a reconcile verdict.
pub fn status_for(verdict: &PaymentReconcile) -> TaskStatus {
    match verdict {
        PaymentReconcile::Paid => TaskStatus::Completed,
        PaymentReconcile::Expired | PaymentReconcile::NotPayable => TaskStatus::Failed,
        PaymentReconcile::Pending { .. } => TaskStatus::Paying,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use velox_domain::model::ticket::PaymentSessionInfo;

    fn info(paid: bool, remaining: Option<i64>, redirect: Option<&str>) -> PaymentSessionInfo {
        PaymentSessionInfo {
            remaining_secs: remaining,
            is_paid: paid,
            redirect_url: redirect.map(ToOwned::to_owned),
            amount_dirham: Some(4395),
        }
    }

    #[test]
    fn paid_order_is_paid() {
        assert_eq!(
            classify_session(&info(true, Some(120), None)),
            PaymentReconcile::Paid
        );
    }

    #[test]
    fn redirect_without_confirmation_is_only_pending() {
        let verdict = classify_session(&info(false, Some(120), Some("https://acs.example/x")));
        assert!(!verdict.is_paid());
        assert_eq!(verdict.resume_url(), Some("https://acs.example/x"));
        assert!(matches!(verdict, PaymentReconcile::Pending { .. }));
    }

    #[test]
    fn zero_remaining_seconds_expires() {
        assert_eq!(
            classify_session(&info(false, Some(0), None)),
            PaymentReconcile::Expired
        );
    }

    #[test]
    fn blank_redirect_is_ignored() {
        let verdict = classify_session(&info(false, Some(60), Some("   ")));
        assert_eq!(verdict.resume_url(), None);
    }

    #[test]
    fn status_mapping_never_completes_an_unconfirmed_payment() {
        assert_eq!(status_for(&PaymentReconcile::Paid), TaskStatus::Completed);
        let pending = PaymentReconcile::Pending {
            remaining_secs: Some(30),
            resume_url: None,
        };
        assert_eq!(status_for(&pending), TaskStatus::Paying);
        assert_eq!(status_for(&PaymentReconcile::Expired), TaskStatus::Failed);
    }
}
