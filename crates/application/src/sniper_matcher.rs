use std::collections::HashMap;
use std::sync::Arc;

use tokio::task::JoinSet;
use tokio_util::sync::CancellationToken;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BookingCriteria, TripOffer};
use velox_domain::model::task::{
    LogLevel, PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::ticket::{BookingHold, HoldSummary};
use velox_domain::model::transport::AvailabilityQuery;
use velox_domain::ports::{CheckoutHostBridge, TaskEventSink, TransportProvider};

use crate::payment_coordinator::finalize_hold_payment;
use crate::sniper_filters::{compute_query_counts, offer_matches_filters};
use crate::sniper_logs::{log_price_skipped, log_rate_limited};
use crate::sniper_runner::{SniperRunner, EVAL_BATCH_CONCURRENCY, NON_MATCHING_COOLDOWN_MS};

impl SniperRunner {
    pub(crate) async fn collect_matching_offers(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<(Vec<(String, TripOffer)>, Option<u64>), DomainError> {
        let (adult_count, child_count, infant_count) =
            compute_query_counts(cfg, self.clock.now_ashgabat_date());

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
                infant_count,
            };
            let offers = match self
                .registry
                .search_availability_coalesced(&query, cfg.locale)
                .await
            {
                Ok(v) => v,
                Err(DomainError::SessionExpired) => {
                    let authed = match self
                        .auth
                        .ensure_authenticated(task_id, cfg.locale, provider, host)
                        .await
                    {
                        Ok(ok) => ok,
                        Err(DomainError::RateLimited { retry_after_sec }) => {
                            let wait_s = retry_after_sec.unwrap_or(45);
                            max_rate_limit_sec =
                                Some(max_rate_limit_sec.map_or(wait_s, |prev| prev.max(wait_s)));
                            self.emit_log(
                                task_id,
                                LogLevel::Warn,
                                &log_rate_limited(cfg.locale, wait_s),
                                sink,
                            )
                            .await;
                            break;
                        }
                        Err(e) if e.is_retryable() => {
                            self.emit_log(task_id, LogLevel::Warn, &e.to_string(), sink)
                                .await;
                            false
                        }
                        Err(e) => return Err(e),
                    };
                    if !authed {
                        return Err(DomainError::SessionExpired);
                    }
                    match self
                        .registry
                        .search_availability_coalesced(&query, cfg.locale)
                        .await
                    {
                        Ok(v) => v,
                        Err(DomainError::RateLimited { retry_after_sec }) => {
                            let wait_s = retry_after_sec.unwrap_or(45);
                            max_rate_limit_sec =
                                Some(max_rate_limit_sec.map_or(wait_s, |prev| prev.max(wait_s)));
                            self.emit_log(
                                task_id,
                                LogLevel::Warn,
                                &log_rate_limited(cfg.locale, wait_s),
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
                    }
                }
                Err(DomainError::RateLimited { retry_after_sec }) => {
                    let wait_s = retry_after_sec.unwrap_or(45);
                    max_rate_limit_sec =
                        Some(max_rate_limit_sec.map_or(wait_s, |prev| prev.max(wait_s)));
                    self.emit_log(
                        task_id,
                        LogLevel::Warn,
                        &log_rate_limited(cfg.locale, wait_s),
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
                if offer_matches_filters(cfg, &offer) {
                    candidates.push((date.clone(), offer));
                }
            }
        }

        Ok((candidates, max_rate_limit_sec))
    }

    async fn evaluate_batch(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        batch: &[(String, TripOffer)],
        host: &Arc<dyn CheckoutHostBridge>,
    ) -> Result<Vec<Option<u64>>, DomainError> {
        if batch.len() <= 1 {
            let mut out = Vec::with_capacity(batch.len());
            for (_, offer) in batch {
                out.push(
                    self.evaluate_offer_with_relogin(task_id, cfg, provider, offer, host)
                        .await?,
                );
            }
            return Ok(out);
        }

        let mut join_set = JoinSet::new();
        for (idx, (_, offer)) in batch.iter().enumerate() {
            let provider = Arc::clone(provider);
            let offer = offer.clone();
            let criteria = cfg.criteria.clone();
            let passengers = cfg.passengers.clone();
            let locale = cfg.locale;
            let auth = Arc::clone(&self.auth);
            let host = Arc::clone(host);
            join_set.spawn(async move {
                let res = match provider
                    .evaluate_offer(&offer, &criteria, &passengers, locale)
                    .await
                {
                    Ok(v) => Ok(v),
                    Err(DomainError::SessionExpired) => {
                        match auth
                            .ensure_authenticated(task_id, locale, &provider, &host)
                            .await
                        {
                            Ok(true) => {
                                provider
                                    .evaluate_offer(&offer, &criteria, &passengers, locale)
                                    .await
                            }
                            Ok(false) => Err(DomainError::SessionExpired),
                            Err(e) => Err(e),
                        }
                    }
                    Err(e) => Err(e),
                };
                (idx, res)
            });
        }

        let mut results = vec![None; batch.len()];
        while let Some(joined) = join_set.join_next().await {
            let (idx, res) = joined
                .map_err(|e| DomainError::Internal(format!("evaluate task panicked: {e}")))?;
            results[idx] = res?;
        }
        Ok(results)
    }

    #[allow(clippy::too_many_arguments)]
    pub(crate) async fn process_candidates(
        &self,
        task_id: i64,
        cfg: &SniperTaskConfig,
        provider: &Arc<dyn TransportProvider>,
        candidates: Vec<(String, TripOffer)>,
        non_matching_cache: &mut HashMap<String, i64>,
        now_ms: i64,
        host: &Arc<dyn CheckoutHostBridge>,
        sink: &Arc<dyn TaskEventSink>,
        cancel: &CancellationToken,
    ) -> Result<Option<TaskOutcome>, DomainError> {
        let is_midnight = matches!(cfg.trigger, TriggerMode::MidnightRelease { .. });
        let mut active: Vec<(String, TripOffer)> = candidates
            .into_iter()
            .filter(|(date, offer)| {
                !non_matching_cache.contains_key(&format!("{date}:{}", offer.offer_id))
            })
            .collect();

        if let BookingCriteria::Rail(ref rc) = cfg.criteria {
            if !rc.wagon_type_priority.is_empty() {
                active.sort_by_key(|(_, offer)| {
                    let wid = offer
                        .offer_id
                        .split(':')
                        .nth(1)
                        .and_then(|s| s.parse::<i64>().ok())
                        .unwrap_or(-1);
                    rc.wagon_type_priority
                        .iter()
                        .position(|&p| p == wid)
                        .unwrap_or(usize::MAX)
                });
            }
        }

        for batch in active.chunks(EVAL_BATCH_CONCURRENCY) {
            let estimates = self
                .evaluate_batch(task_id, cfg, provider, batch, host)
                .await?;
            for ((date, offer), estimated) in batch.iter().cloned().zip(estimates) {
                let cache_key = format!("{date}:{}", offer.offer_id);
                let Some(est_dirham) = estimated else {
                    if !is_midnight {
                        non_matching_cache.insert(cache_key, now_ms + NON_MATCHING_COOLDOWN_MS);
                    }
                    continue;
                };

                if let Some(max_dirham) = cfg.max_total_dirham {
                    if est_dirham > max_dirham {
                        self.emit_log(
                            task_id,
                            LogLevel::Info,
                            &log_price_skipped(
                                cfg.locale,
                                &offer.service_number,
                                &date,
                                est_dirham,
                                max_dirham,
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
                        currency: Default::default(),
                        display_amount_minor: None,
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
                        if !is_midnight {
                            non_matching_cache.insert(cache_key, now_ms + 5_000);
                        }
                        continue;
                    }
                    Err(e) => return Err(e),
                };

                // Final gate before spending money: price, date, window and seat
                // count are re-checked against the *hold* (not the offer guess).
                // A refusal always releases the inventory and is explained to the
                // user, so "smart" never means "silently did nothing".
                if let Err(violation) = crate::sanity_gate::check_hold(&hold, cfg) {
                    let _ = provider.cancel_booking(&hold, cfg.locale).await;
                    let msg = crate::sniper_logs::log_sanity_violation(
                        cfg.locale,
                        &hold.summary.service_number,
                        &violation,
                    );
                    self.emit_log(task_id, LogLevel::Warn, &msg, sink).await;
                    if let crate::sanity_gate::SanityViolation::PriceAboveBudget {
                        actual_dirham,
                        max_dirham,
                    } = violation
                    {
                        return Err(DomainError::PriceLimitExceeded {
                            actual_dirham,
                            max_dirham,
                        });
                    }
                    non_matching_cache.insert(cache_key, now_ms + NON_MATCHING_COOLDOWN_MS);
                    continue;
                }

                self.repo.mark_booking_locked(task_id, &hold).await?;
                sink.on_status_changed(task_id, TaskStatus::BookingLocked);
                sink.on_booking_locked(task_id, &hold);

                // Never take money after an explicit user cancel (Stop can land
                // exactly while the hold/3DS prompt is showing). Release the
                // inventory first so the seat is not blocked.
                if cancel.is_cancelled() {
                    let _ = provider.cancel_booking(&hold, cfg.locale).await;
                    let msg = crate::sniper_logs::log_cancelled_before_charge(cfg.locale);
                    self.emit_log(task_id, LogLevel::Warn, msg, sink).await;
                    return Err(DomainError::Cancelled);
                }

                let outcome = finalize_hold_payment(
                    &self.registry,
                    &self.repo,
                    task_id,
                    cfg,
                    hold,
                    host,
                    sink,
                )
                .await?;
                return Ok(Some(outcome));
            }
        }

        Ok(None)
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
                    .ensure_booking_authenticated(task_id, cfg.locale, provider, host)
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
}
