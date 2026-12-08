use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus};
use velox_domain::model::ticket::{BookingHold, PaymentOutcome, PaymentSessionInfo};
use velox_domain::model::transport::Locale;
use velox_domain::ports::{CheckoutHostBridge, PaymentGateway, TaskEventSink, TaskRepository};

use crate::payment_reconcile::{classify_session, PaymentReconcile};
use crate::registry::ProviderRegistry;
use crate::sniper_logs::{log_payment_still_pending, log_payment_unconfirmed};

const MAX_OTP_ATTEMPTS: usize = 2;
/// Short in-band retries before we hand control back to the customer.
const REDIRECT_SETTLE_ATTEMPTS: usize = 2;
const REDIRECT_SETTLE_DELAY: std::time::Duration = std::time::Duration::from_millis(500);

/// Orchestrates card charge + 3DS OTP, and — critically — **never reports a sale
/// the bank has not confirmed**. Any `Redirected` outcome is settled by asking
/// the bank for `orderStatus`; if the bank stays silent the task remains
/// `Paying` and the customer gets the bank page (`AcsFallbackPending`).
pub async fn finalize_hold_payment(
    registry: &Arc<ProviderRegistry>,
    repo: &Arc<dyn TaskRepository>,
    task_id: i64,
    cfg: &SniperTaskConfig,
    hold: BookingHold,
    host: &Arc<dyn CheckoutHostBridge>,
    sink: &Arc<dyn TaskEventSink>,
) -> Result<TaskOutcome, DomainError> {
    let card_profile_id = match &cfg.payment_policy {
        PaymentPolicy::ReserveOnly { .. } | PaymentPolicy::NotifyOnly => {
            return Ok(TaskOutcome::BookingLocked { hold });
        }
        PaymentPolicy::AutoPay {
            card_profile_id, ..
        } => card_profile_id.clone(),
    };

    let gateway = registry.gateway(hold.bank)?;
    let md_order = hold.md_order.clone();

    // Idempotent pre-check: reconcile with bank RBS before transitioning to Paying / charging.
    if let Some(ref order) = md_order {
        match gateway.get_session_info(order, cfg.locale).await {
            Ok(session) => {
                if session.is_paid {
                    repo.mark_completed(task_id).await?;
                    sink.on_status_changed(task_id, TaskStatus::Completed);
                    return Ok(TaskOutcome::Completed { hold });
                }
                if session.remaining_secs == Some(0) {
                    return Err(DomainError::PaymentExpired);
                }
            }
            Err(DomainError::OrderAlreadyPaid) => {
                repo.mark_completed(task_id).await?;
                sink.on_status_changed(task_id, TaskStatus::Completed);
                return Ok(TaskOutcome::Completed { hold });
            }
            Err(DomainError::PaymentExpired) => {
                return Err(DomainError::PaymentExpired);
            }
            Err(err) => {
                let msg = format!("payment session pre-check failed (proceeding to charge): {err}");
                let _ = repo.append_log(task_id, LogLevel::Warn, &msg).await;
                sink.on_log(task_id, LogLevel::Warn, &msg);
            }
        }
    }

    if !repo.mark_paying(task_id).await? {
        return Err(DomainError::InvalidForm(format!(
            "task {task_id} is not in BookingLocked state for payment"
        )));
    }
    sink.on_status_changed(task_id, TaskStatus::Paying);

    let card = host.load_card(&card_profile_id).await?;
    let mut outcome = gateway
        .submit_card_payment(&hold, &card, cfg.locale)
        .await?;

    for attempt in 0..=MAX_OTP_ATTEMPTS {
        match outcome {
            PaymentOutcome::Completed => {
                repo.mark_completed(task_id).await?;
                sink.on_status_changed(task_id, TaskStatus::Completed);
                return Ok(TaskOutcome::Completed { hold });
            }
            PaymentOutcome::Redirected { target_url } => {
                return settle_redirect(
                    &gateway,
                    repo,
                    task_id,
                    cfg,
                    &hold,
                    md_order.as_deref(),
                    &target_url,
                    sink,
                )
                .await;
            }
            PaymentOutcome::AcsFallbackRequired { action_url } => {
                return settle_redirect(
                    &gateway,
                    repo,
                    task_id,
                    cfg,
                    &hold,
                    md_order.as_deref(),
                    &action_url,
                    sink,
                )
                .await;
            }
            PaymentOutcome::AcsOtpRequired { challenge } => {
                if attempt == MAX_OTP_ATTEMPTS {
                    return Err(DomainError::WrongOtp);
                }
                if let Some(ref bank_err) = challenge.error_message {
                    let msg = format!(
                        "3DS OTP retry ({}/{}): {bank_err}",
                        attempt + 1,
                        MAX_OTP_ATTEMPTS
                    );
                    let _ = repo.append_log(task_id, LogLevel::Warn, &msg).await;
                    sink.on_log(task_id, LogLevel::Warn, &msg);
                }
                let otp = host
                    .await_bank_otp(
                        task_id,
                        challenge.bank,
                        challenge.masked_phone.as_deref(),
                        120,
                    )
                    .await?;
                outcome = gateway
                    .submit_acs_otp(
                        &challenge.action_url,
                        &challenge.hidden_fields,
                        &challenge.otp_field_name,
                        &otp,
                    )
                    .await?;
            }
        }
    }

    Err(DomainError::WrongOtp)
}

/// The bank sent us somewhere and did not confirm the sale. Ask the bank
/// (`orderStatus`) a couple of times; only a real confirmation completes.
#[allow(clippy::too_many_arguments)]
async fn settle_redirect(
    gateway: &Arc<dyn PaymentGateway>,
    repo: &Arc<dyn TaskRepository>,
    task_id: i64,
    cfg: &SniperTaskConfig,
    hold: &BookingHold,
    md_order: Option<&str>,
    target_url: &str,
    sink: &Arc<dyn TaskEventSink>,
) -> Result<TaskOutcome, DomainError> {
    let mut verdict = PaymentReconcile::Pending {
        remaining_secs: None,
        resume_url: None,
    };
    if let Some(order) = md_order.filter(|o| !o.trim().is_empty()) {
        for attempt in 0..REDIRECT_SETTLE_ATTEMPTS {
            if attempt > 0 {
                tokio::time::sleep(REDIRECT_SETTLE_DELAY).await;
            }
            match gateway.get_session_info(order, cfg.locale).await {
                Ok(info) => {
                    verdict = classify_session(&info);
                    if verdict.is_paid() {
                        repo.mark_completed(task_id).await?;
                        sink.on_status_changed(task_id, TaskStatus::Completed);
                        return Ok(TaskOutcome::Completed {
                            hold: hold.clone(),
                        });
                    }
                }
                Err(DomainError::OrderAlreadyPaid) => {
                    repo.mark_completed(task_id).await?;
                    sink.on_status_changed(task_id, TaskStatus::Completed);
                    return Ok(TaskOutcome::Completed {
                        hold: hold.clone(),
                    });
                }
                Err(DomainError::PaymentExpired) => {
                    verdict = PaymentReconcile::Expired;
                    break;
                }
                // Network hiccup: do not turn it into a fake success or a fake failure.
                Err(_) => continue,
            }
        }
    }

    if verdict.is_dead() {
        return Err(DomainError::PaymentExpired);
    }

    let msg = log_payment_unconfirmed(cfg.locale, &hold.summary.service_number);
    let _ = repo.append_log(task_id, LogLevel::Warn, &msg).await;
    sink.on_log(task_id, LogLevel::Warn, &msg);
    let still = log_payment_still_pending(cfg.locale);
    let _ = repo.append_log(task_id, LogLevel::Warn, still).await;

    let url = match verdict.resume_url() {
        Some(u) => u.to_string(),
        None if !target_url.trim().is_empty() => target_url.trim().to_string(),
        None => hold.checkout_url.clone(),
    };
    sink.on_acs_fallback(task_id, hold.bank, &url);
    Ok(TaskOutcome::AcsFallbackPending {
        bank: hold.bank,
        action_url: url,
    })
}

/// Read-only helper used by the FFI/UI to display a truthful status.
pub fn describe_session(info: &PaymentSessionInfo) -> PaymentReconcile {
    classify_session(info)
}

/// Locale-aware one-liner for logs/UI when a session is pending.
pub fn pending_hint(locale: Locale) -> &'static str {
    log_payment_still_pending(locale)
}
