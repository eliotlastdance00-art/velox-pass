use std::collections::HashMap;
use std::sync::Arc;

use tokio_util::sync::CancellationToken;
use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode};
use velox_domain::model::transport::TransportMode;
use velox_domain::policy::trigger::{
    adaptive_poll_interval_ms, compute_midnight_release_ms, compute_trigger_wait_ms,
    AIR_RELEASE_ADVANCE_DAYS, RAIL_RELEASE_ADVANCE_DAYS,
};
use velox_domain::ports::{
    CheckoutHostBridge, Clock, TaskEventSink, TaskRepository, TransportProvider,
};

use crate::auth_coordinator::AuthCoordinator;
use crate::payment_coordinator::finalize_hold_payment;
use crate::registry::ProviderRegistry;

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

        let mut non_matching_cache: HashMap<String, i64> = HashMap::new();

        loop {
            if cancel.is_cancelled() {
                return Err(DomainError::Cancelled);
            }
            self.check_midnight_deadline(cfg, release_ms)?;

            let (candidates, rate_limit_wait_sec) = self
                .collect_matching_offers(task_id, cfg, &provider, host, sink, cancel)
                .await?;

            let now_ms = self.clock.now_unix_ms();
            non_matching_cache.retain(|_, exp| *exp > now_ms);

            if let Some(outcome) = self
                .process_candidates(
                    task_id,
                    cfg,
                    &provider,
                    candidates,
                    &mut non_matching_cache,
                    now_ms,
                    host,
                    sink,
                )
                .await?
            {
                return Ok(outcome);
            }

            let base_sleep_ms =
                adaptive_poll_interval_ms(&cfg.trigger, release_ms, self.clock.now_unix_ms());
            let sleep_ms = match rate_limit_wait_sec {
                Some(sec) => base_sleep_ms.max(sec.saturating_mul(1000)),
                None => base_sleep_ms,
            };
            self.cancellable_sleep(sleep_ms, cancel).await?;
        }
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
            self.emit_log(
                task_id,
                LogLevel::Info,
                &format!("Armed; waiting {}s before pre-warm/poll", wait_ms / 1000),
                sink,
            )
            .await;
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
                return Err(DomainError::Protocol(
                    "Midnight release window expired with no matching availability".into(),
                ));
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
        let alive = provider
            .check_session_alive(cfg.locale)
            .await
            .unwrap_or(false);
        if alive {
            self.emit_log(
                task_id,
                LogLevel::Info,
                "Session & connection pre-warmed",
                sink,
            )
            .await;
            return Ok(());
        }
        if self
            .auth
            .ensure_authenticated(task_id, cfg.locale, provider, host)
            .await?
        {
            self.emit_log(
                task_id,
                LogLevel::Info,
                "Session refreshed automatically before sniper burst",
                sink,
            )
            .await;
            return Ok(());
        }
        Err(DomainError::SessionExpired)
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
