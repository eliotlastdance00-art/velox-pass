use std::collections::HashMap;
use std::sync::Arc;

use tokio_util::sync::CancellationToken;
use velox_domain::error::DomainError;
use velox_domain::model::offer::TripOffer;
use velox_domain::model::passenger::Tariff;
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::ticket::{BookingHold, HoldSummary, PaymentOutcome};
use velox_domain::model::transport::{AvailabilityQuery, TransportMode};
use velox_domain::policy::trigger::{
    adaptive_poll_interval_ms, compute_midnight_release_ms, compute_trigger_wait_ms,
    AIR_RELEASE_ADVANCE_DAYS, RAIL_RELEASE_ADVANCE_DAYS,
};
use velox_domain::ports::{
    CheckoutHostBridge, Clock, TaskEventSink, TaskRepository, TransportProvider,
};

use crate::auth_coordinator::AuthCoordinator;
use crate::registry::ProviderRegistry;

const NON_MATCHING_COOLDOWN_MS: i64 = 60_000;
const MAX_OTP_ATTEMPTS: usize = 2;

/// Transport-agnostic ticket sniper & auto-checkout orchestrator.
///
/// Works identically across `TransportMode::Rail` and `TransportMode::Air`.
pub struct SniperRunner {
    registry: Arc<ProviderRegistry>,
    repo: Arc<dyn TaskRepository>,
    clock: Arc<dyn Clock>,
    auth: Arc<AuthCoordinator>,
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
        result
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

    async fn collect_matching_offers(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<(Vec<(String, TripOffer)>, Option<u64>), DomainError> {
        let adult_count = cfg
            .passengers
            .iter()
            .filter(|p| p.tariff == Tariff::Adult)
            .count() as u8;
        let child_count = cfg
            .passengers
            .iter()
            .filter(|p| p.tariff == Tariff::Child)
            .count() as u8;

        let mut candidates: Vec<(String, TripOffer)> = Vec::new();
        let mut max_rate_limit_sec: Option<u64> = None;

        for date in &cfg.travel_dates {
            if cancel.is_cancelled() {
                return Err(DomainError::Cancelled);
            }
            let query = AvailabilityQuery {
                mode: cfg.mode,
                origin: cfg.origin.clone(),
                destination: cfg.destination.clone(),
                travel_date: date.clone(),
                return_date: cfg.return_date.clone(),
                adult_count,
                child_count,
            };
            let offers = match provider.search_availability(&query, cfg.locale).await {
                Ok(v) => v,
                Err(DomainError::SessionExpired) => {
                    if self
                        .auth
                        .ensure_authenticated(task_id, cfg.locale, provider, host)
                        .await?
                    {
                        provider.search_availability(&query, cfg.locale).await?
                    } else {
                        return Err(DomainError::SessionExpired);
                    }
                }
                Err(DomainError::RateLimited { retry_after_sec }) => {
                    let wait_s = retry_after_sec.unwrap_or(45);
                    max_rate_limit_sec =
                        Some(max_rate_limit_sec.map_or(wait_s, |prev| prev.max(wait_s)));
                    self.emit_log(
                        task_id,
                        LogLevel::Warn,
                        &format!("Rate limited; pausing {wait_s}s"),
                        sink,
                    )
                    .await;
                    break;
                }
                Err(e) if e.is_retryable() => {
                    self.emit_log(task_id, LogLevel::Warn, &e.to_string(), sink)
                        .await;
                    Vec::new()
                }
                Err(e) => return Err(e),
            };

            for offer in offers {
                if self.offer_matches_filters(cfg, &offer) {
                    candidates.push((date.clone(), offer));
                }
            }
        }

        Ok((candidates, max_rate_limit_sec))
    }

    #[allow(clippy::too_many_arguments)]
    async fn process_candidates(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        candidates: Vec<(String, TripOffer)>,
        non_matching_cache: &mut HashMap<String, i64>,
        now_ms: i64,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
    ) -> Result<Option<TaskOutcome>, DomainError> {
        for (date, offer) in candidates {
            let cache_key = format!("{date}:{}", offer.offer_id);
            if non_matching_cache.contains_key(&cache_key) {
                continue;
            }

            let estimated = self
                .evaluate_offer_with_relogin(task_id, cfg, provider, &offer, host)
                .await?;
            let Some(est_dirham) = estimated else {
                non_matching_cache.insert(cache_key, now_ms + NON_MATCHING_COOLDOWN_MS);
                continue;
            };

            if let Some(max_dirham) = cfg.max_total_dirham {
                if est_dirham > max_dirham {
                    self.emit_log(
                        task_id,
                        LogLevel::Info,
                        &format!(
                            "Skipped {} ({}): {} > max {}",
                            offer.service_number, date, est_dirham, max_dirham
                        ),
                        sink,
                    )
                    .await;
                    non_matching_cache.insert(cache_key, now_ms + NON_MATCHING_COOLDOWN_MS);
                    continue;
                }
            }

            if cfg.dry_run {
                let _ = self.repo.mark_completed(task_id).await;
                sink.on_status_changed(task_id, TaskStatus::Completed);
                return Ok(Some(TaskOutcome::DryRunMatched {
                    offer_id: offer.offer_id,
                    estimated_dirham: est_dirham,
                }));
            }

            if matches!(cfg.payment_policy, PaymentPolicy::NotifyOnly) {
                let summary = HoldSummary {
                    mode: cfg.mode,
                    service_number: offer.service_number.clone(),
                    origin: offer.origin_label.clone(),
                    destination: offer.destination_label.clone(),
                    departure_at: format!("{} {}", offer.travel_date, offer.departure_time),
                    arrival_at: offer.arrival_time.clone(),
                    unit_label: format!("{} available", offer.available_count),
                    total_dirham: est_dirham,
                    pnr_or_booking_code: None,
                };
                let _ = self.repo.mark_completed(task_id).await;
                sink.on_status_changed(task_id, TaskStatus::Completed);
                return Ok(Some(TaskOutcome::AlertMatched { summary }));
            }

            let hold = match self
                .create_hold_with_relogin(task_id, cfg, provider, &offer, host)
                .await
            {
                Ok(h) => h,
                Err(DomainError::InventoryTaken | DomainError::InventoryMismatch) => {
                    non_matching_cache.insert(cache_key, now_ms + 5_000);
                    continue;
                }
                Err(e) => return Err(e),
            };

            if let Some(max_dirham) = cfg.max_total_dirham {
                if hold.total_dirham > max_dirham {
                    let _ = provider.cancel_booking(&hold, cfg.locale).await;
                    return Err(DomainError::PriceLimitExceeded {
                        actual_dirham: hold.total_dirham,
                        max_dirham,
                    });
                }
            }

            self.repo.mark_booking_locked(task_id, &hold).await?;
            sink.on_status_changed(task_id, TaskStatus::BookingLocked);
            sink.on_booking_locked(task_id, &hold);

            let outcome = self
                .finalize_payment(task_id, cfg, hold, host, sink)
                .await?;
            return Ok(Some(outcome));
        }

        Ok(None)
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

    async fn evaluate_offer_with_relogin(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        offer: &TripOffer,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<Option<u64>, DomainError> {
        match provider
            .evaluate_offer(offer, &cfg.criteria, &cfg.passengers, cfg.locale)
            .await
        {
            Ok(v) => Ok(v),
            Err(DomainError::SessionExpired) => {
                if self
                    .auth
                    .ensure_authenticated(task_id, cfg.locale, provider, host)
                    .await?
                {
                    provider
                        .evaluate_offer(offer, &cfg.criteria, &cfg.passengers, cfg.locale)
                        .await
                } else {
                    Err(DomainError::SessionExpired)
                }
            }
            Err(e) => Err(e),
        }
    }

    async fn create_hold_with_relogin(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        offer: &TripOffer,
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<BookingHold, DomainError> {
        match provider
            .create_booking_hold(
                offer,
                &cfg.criteria,
                &cfg.passengers,
                &cfg.contact,
                cfg.locale,
            )
            .await
        {
            Ok(h) => Ok(h),
            Err(DomainError::SessionExpired) => {
                if self
                    .auth
                    .ensure_authenticated(task_id, cfg.locale, provider, host)
                    .await?
                {
                    provider
                        .create_booking_hold(
                            offer,
                            &cfg.criteria,
                            &cfg.passengers,
                            &cfg.contact,
                            cfg.locale,
                        )
                        .await
                } else {
                    Err(DomainError::SessionExpired)
                }
            }
            Err(e) => Err(e),
        }
    }

    async fn finalize_payment(
        &self,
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

        self.repo.mark_paying(task_id).await?;
        sink.on_status_changed(task_id, TaskStatus::Paying);

        let card = host.load_card(&card_profile_id).await?;
        let gateway = self.registry.gateway(hold.bank)?;
        let mut outcome = gateway
            .submit_card_payment(&hold, &card, cfg.locale)
            .await?;

        for attempt in 0..MAX_OTP_ATTEMPTS {
            match outcome {
                PaymentOutcome::Completed | PaymentOutcome::Redirected { .. } => {
                    self.repo.mark_completed(task_id).await?;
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
                    if let Some(ref bank_err) = challenge.error_message {
                        self.emit_log(
                            task_id,
                            LogLevel::Warn,
                            &format!(
                                "3DS OTP retry ({}/{}): {bank_err}",
                                attempt + 1,
                                MAX_OTP_ATTEMPTS
                            ),
                            sink,
                        )
                        .await;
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

    fn offer_matches_filters(&self, cfg: &SniperTaskConfig, offer: &TripOffer) -> bool {
        if !cfg.criteria.matches_offer(offer) {
            return false;
        }
        if let Some(min_t) = &cfg.departure_time_min {
            if offer.departure_time.as_str() < min_t.as_str() {
                return false;
            }
        }
        if let Some(max_t) = &cfg.departure_time_max {
            if offer.departure_time.as_str() > max_t.as_str() {
                return false;
            }
        }
        true
    }

    async fn emit_log(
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
