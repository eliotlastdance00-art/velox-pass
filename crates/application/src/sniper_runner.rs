use std::collections::HashMap;
use std::sync::Arc;

use tokio_util::sync::CancellationToken;
use velox_domain::error::DomainError;
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::transport::TransportMode;
use velox_domain::policy::trigger::{
    adaptive_poll_interval_ms, compute_midnight_release_ms, compute_trigger_wait_ms,
    AIR_RELEASE_ADVANCE_DAYS, MIDNIGHT_FAST_INTERVAL_MS, RAIL_RELEASE_ADVANCE_DAYS,
};
use velox_domain::ports::{
    CheckoutHostBridge, Clock, TaskEventSink, TaskRepository, TransportProvider,
};

use crate::auth_coordinator::{AuthCoordinator, SessionEnsureResult};
use crate::payment_coordinator::finalize_hold_payment;
use crate::registry::ProviderRegistry;
use crate::sniper_logs::{
    log_armed, log_burst_armed, log_prewarmed, log_rate_limited, log_reauthed,
    log_transient_backoff,
};

pub(crate) const NON_MATCHING_COOLDOWN_MS: i64 = 60_000;
pub(crate) const EVAL_BATCH_CONCURRENCY: usize = 3;

/// Transport-agnostic ticket sniper & auto-checkout orchestrator.
pub struct SniperRunner {
    pub(crate) registry: Arc<ProviderRegistry>,
    pub(crate) repo: Arc<dyn TaskRepository>,
    pub(crate) clock: Arc<dyn Clock>,
    pub(crate) auth: Arc<AuthCoordinator>,
}

impl SniperRunner {
    pub fn new(
        registry: Arc<ProviderRegistry>,
        repo: Arc<dyn TaskRepository>,
        clock: Arc<dyn Clock>,
        auth: Arc<AuthCoordinator>,
    ) -> Self {
        Self {
            registry,
            repo,
            clock,
            auth,
        }
    }

    pub async fn run_task(
        &self,
        task_id: i64,
        host: Arc<dyn CheckoutHostBridge>,
        sink: Arc<dyn TaskEventSink>,
        cancel: CancellationToken,
    ) -> Result<TaskOutcome, DomainError> {
        let task = self
            .repo
            .get_task(task_id)
            .await?
            .ok_or_else(|| DomainError::InvalidForm(format!("task {task_id} not found")))?;

        if !self.repo.claim_for_execution(task_id).await? {
            return Err(DomainError::InvalidForm(format!(
                "task {task_id} is not claimable (status {:?})",
                task.status
            )));
        }
        sink.on_status_changed(task_id, TaskStatus::Running);

        let result = self
            .execute_claimed_task(task_id, &task.config, &host, &sink, &cancel)
            .await;
        self.record_terminal_error(task_id, &result, &sink).await;
        result
    }

    /// Reconcile and resume payment for a crash-recovered `BookingLocked` task
    /// without creating a duplicate booking or double charge.
    pub async fn resume_locked_payment(
        &self,
        task_id: i64,
        host: Arc<dyn CheckoutHostBridge>,
        sink: Arc<dyn TaskEventSink>,
    ) -> Result<TaskOutcome, DomainError> {
        let task = self
            .repo
            .get_task(task_id)
            .await?
            .ok_or_else(|| DomainError::InvalidForm(format!("task {task_id} not found")))?;
        if task.status != TaskStatus::BookingLocked {
            return Err(DomainError::InvalidForm(format!(
                "task {task_id} cannot resume payment from status {:?}",
                task.status
            )));
        }
        let hold = task
            .booking_hold
            .ok_or_else(|| DomainError::InvalidForm("BookingLocked task missing hold".into()))?;
        let result = finalize_hold_payment(
            &self.registry,
            &self.repo,
            task_id,
            &task.config,
            hold,
            &host,
            &sink,
        )
        .await;
        self.record_terminal_error(task_id, &result, &sink).await;
        result
    }

    async fn record_terminal_error(
        &self,
        task_id: i64,
        result: &Result<TaskOutcome, DomainError>,
        sink: &Arc<dyn TaskEventSink>,
    ) {
        if let Err(ref err) = result {
            match err {
                DomainError::Cancelled => {
                    let _ = self.repo.mark_cancelled(task_id).await;
                    sink.on_status_changed(task_id, TaskStatus::Cancelled);
                }
                _ => {
                    let msg = err.to_string();
                    let _ = self.repo.mark_failed(task_id, &msg).await;
                    let _ = self.repo.append_log(task_id, LogLevel::Error, &msg).await;
                    sink.on_log(task_id, LogLevel::Error, &msg);
                    sink.on_status_changed(task_id, TaskStatus::Failed);
                }
            }
        }
    }

    async fn execute_claimed_task(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<TaskOutcome, DomainError> {
        let provider = self.registry.provider(cfg.mode)?;
        let advance_days = match cfg.mode {
            TransportMode::Rail => RAIL_RELEASE_ADVANCE_DAYS,
            TransportMode::Air => AIR_RELEASE_ADVANCE_DAYS,
        };
        let release_ms = match cfg.trigger {
            TriggerMode::MidnightRelease { .. } => {
                compute_midnight_release_ms(&cfg.travel_dates, advance_days)
            }
            _ => None,
        };

        self.wait_for_trigger_window(task_id, cfg, advance_days, sink, cancel)
            .await?;
        self.prewarm_session(task_id, cfg, &provider, host, sink)
            .await?;
        self.wait_for_midnight_fire(task_id, cfg, release_ms, sink, cancel)
            .await?;

        let mut non_matching_cache: HashMap<String, i64> = HashMap::new();
        let mut burst_disabled = false;
        let mut consecutive_errors: u32 = 0;

        loop {
            if cancel.is_cancelled() {
                return Err(DomainError::Cancelled);
            }
            self.check_midnight_deadline(cfg, release_ms)?;
            let poll_started_ms = self.clock.now_unix_ms();

            let (candidates, rate_limit_wait_sec) = self
                .collect_matching_offers(task_id, cfg, &provider, host, sink, cancel)
                .await?;

            if rate_limit_wait_sec.is_some() {
                burst_disabled = true;
            }

            let now_ms = self.clock.now_unix_ms();
            non_matching_cache.retain(|_, exp| *exp > now_ms);

            let extra_backoff_ms = match self
                .process_candidates(
                    task_id,
                    cfg,
                    &provider,
                    candidates,
                    &mut non_matching_cache,
                    now_ms,
                    host,
                    sink,
                    cancel,
                )
                .await
            {
                Ok(Some(outcome)) => return Ok(outcome),
                Ok(None) => {
                    consecutive_errors = 0;
                    None
                }
                Err(DomainError::RateLimited { retry_after_sec }) => {
                    burst_disabled = true;
                    let wait_s = retry_after_sec.unwrap_or(30).max(15);
                    let msg = log_rate_limited(cfg.locale, wait_s);
                    self.emit_log(task_id, LogLevel::Warn, &msg, sink).await;
                    Some(wait_s.saturating_mul(1000))
                }
                Err(e) if e.is_retryable() => {
                    burst_disabled = true;
                    consecutive_errors = consecutive_errors.saturating_add(1);
                    let wait_s = u64::from(consecutive_errors.min(6)) * 5;
                    let msg = log_transient_backoff(cfg.locale, wait_s, &e.to_string());
                    self.emit_log(task_id, LogLevel::Warn, &msg, sink).await;
                    Some(wait_s.saturating_mul(1000))
                }
                Err(e) => return Err(e),
            };

            let sleep_ms = self.compute_next_poll_sleep_ms(
                cfg,
                release_ms,
                burst_disabled,
                rate_limit_wait_sec,
                extra_backoff_ms,
                poll_started_ms,
            );
            self.cancellable_sleep(sleep_ms, cancel).await?;
        }
    }

    fn compute_next_poll_sleep_ms(
        &self,
        cfg: &SniperTaskConfig,
        release_ms: Option<i64>,
        burst_disabled: bool,
        rate_limit_wait_sec: Option<u64>,
        extra_backoff_ms: Option<u64>,
        poll_started_ms: i64,
    ) -> u64 {
        let now_ms = self.clock.now_unix_ms();
        let mut base_ms = adaptive_poll_interval_ms(&cfg.trigger, release_ms, now_ms);
        if matches!(cfg.trigger, TriggerMode::MidnightRelease { .. }) && burst_disabled {
            base_ms = base_ms.max(MIDNIGHT_FAST_INTERVAL_MS);
        } else if !matches!(cfg.trigger, TriggerMode::MidnightRelease { .. }) {
            // +/- 20% jitter on standard polling cadence (minimum 500ms).
            let step = (now_ms.unsigned_abs() % 41) as i64 - 20;
            let jittered = ((base_ms as i64) * (100 + step)) / 100;
            base_ms = (jittered.max(500)) as u64;
        }
        if rate_limit_wait_sec.is_none() && extra_backoff_ms.is_none() {
            let elapsed_ms = (now_ms - poll_started_ms).max(0) as u64;
            base_ms = base_ms.saturating_sub(elapsed_ms).max(50);
        }
        if let Some(sec) = rate_limit_wait_sec {
            base_ms = base_ms.max(sec.saturating_mul(1000));
        }
        if let Some(extra) = extra_backoff_ms {
            base_ms = base_ms.max(extra);
        }
        base_ms
    }

    async fn wait_for_trigger_window(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        advance_days: i64,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<(), DomainError> {
        if let Some(wait_ms) = compute_trigger_wait_ms(
            &cfg.trigger,
            &cfg.travel_dates,
            self.clock.now_unix_ms(),
            advance_days,
        ) {
            let msg = log_armed(cfg.locale, wait_ms / 1000);
            self.emit_log(task_id, LogLevel::Info, &msg, sink).await;
            self.cancellable_sleep(wait_ms, cancel).await?;
        }
        Ok(())
    }

    async fn wait_for_midnight_fire(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        release_ms: Option<i64>,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<(), DomainError> {
        let Some(rel) = release_ms else {
            return Ok(());
        };
        let fire_at = rel - 300;
        let now_ms = self.clock.now_unix_ms();
        if fire_at > now_ms {
            let wait_ms = (fire_at - now_ms) as u64;
            let msg = log_burst_armed(cfg.locale, wait_ms);
            self.emit_log(task_id, LogLevel::Info, &msg, sink).await;
            self.cancellable_sleep(wait_ms, cancel).await?;
        }
        Ok(())
    }

    fn check_midnight_deadline(
        &self,
        cfg: &SniperTaskConfig,
        release_ms: Option<i64>,
    ) -> Result<(), DomainError> {
        if let (TriggerMode::MidnightRelease { window_sec }, Some(rel)) = (&cfg.trigger, release_ms)
        {
            let deadline = rel + (*window_sec as i64) * 1000;
            if self.clock.now_unix_ms() > deadline {
                return Err(DomainError::MidnightWindowExpired);
            }
        }
        Ok(())
    }

    async fn prewarm_session(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
    ) -> Result<(), DomainError> {
        let booking_scope = cfg.mode == TransportMode::Air
            && !cfg.dry_run
            && !matches!(cfg.payment_policy, PaymentPolicy::NotifyOnly);
        let ensured = if booking_scope {
            self.auth
                .ensure_booking_authenticated_detailed(task_id, cfg.locale, provider, host)
                .await?
        } else {
            self.auth
                .ensure_authenticated_detailed(task_id, cfg.locale, provider, host)
                .await?
        };
        match ensured {
            SessionEnsureResult::AlreadyAlive => {
                self.emit_log(task_id, LogLevel::Info, log_prewarmed(cfg.locale), sink)
                    .await;
                Ok(())
            }
            SessionEnsureResult::Refreshed => {
                self.emit_log(task_id, LogLevel::Info, log_reauthed(cfg.locale), sink)
                    .await;
                Ok(())
            }
            SessionEnsureResult::Failed => Err(DomainError::SessionExpired),
        }
    }

    pub(crate) async fn emit_log(
        &self,
        task_id: i64,
        level: LogLevel,
        message: &str,
        sink: &Arc<dyn TaskEventSink>,
    ) {
        let _ = self.repo.append_log(task_id, level, message).await;
        sink.on_log(task_id, level, message);
    }

    async fn cancellable_sleep(
        &self,
        ms: u64,
        cancel: &CancellationToken,
    ) -> Result<(), DomainError> {
        tokio::select! {
            _ = cancel.cancelled() => Err(DomainError::Cancelled),
            _ = self.clock.sleep_ms(ms) => Ok(()),
        }
    }
}
