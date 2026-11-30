use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus,
};
use velox_domain::model::ticket::{BookingHold, PaymentOutcome};
use velox_domain::ports::{CheckoutHostBridge, TaskEventSink, TaskRepository};

use crate::registry::ProviderRegistry;

const MAX_OTP_ATTEMPTS: usize = 2;

/// Reconciles payment session status (`get_session_info`) before charging and
/// executes bank checkout + 3DS OTP challenges cleanly.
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

    // Idempotent pre-check: reconcile with bank RBS before transitioning to Paying / charging.
    if let Some(ref md_order) = hold.md_order {
        match gateway.get_session_info(md_order, cfg.locale).await {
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
                let msg =
                    format!("payment session pre-check failed (proceeding to charge): {err}");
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
            PaymentOutcome::Completed | PaymentOutcome::Redirected { .. } => {
                repo.mark_completed(task_id).await?;
                sink.on_status_changed(task_id, TaskStatus::Completed);
                return Ok(TaskOutcome::Completed { hold });
            }
            PaymentOutcome::AcsFallbackRequired { action_url } => {
                sink.on_acs_fallback(task_id, hold.bank, &action_url);
                return Ok(TaskOutcome::AcsFallbackPending {
                    bank: hold.bank,
                    action_url,
                });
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
