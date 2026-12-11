use std::sync::Arc;

use tokio_util::sync::CancellationToken;
use velox_domain::model::transport::{AvailabilityQuery, Locale, LocationId, RouteQuery};
use velox_domain::ports::{
    AuthProvider, CheckoutHostBridge, TaskEventSink, TaskRepository, TransportProvider,
};
use velox_provider_aviation::AirportCatalog;

use crate::callbacks::{
    CheckoutHostAdapter, FfiCheckoutHost, FfiTaskEventListener, ListenerBridge,
};
use crate::dto_common::{
    FfiAirport, FfiBankKind, FfiBurstStatus, FfiCaptchaKind, FfiCaptchaSample, FfiLaneHealth,
    FfiLicenseState, FfiLocale, FfiScheduleEntry, FfiSearchQuota, FfiTransportMode,
};
use crate::dto_offers::FfiTripOffer;
use crate::dto_payment::{
    FfiAcsHiddenField, FfiBookingHold, FfiCardCredentials, FfiHoldLeaseReport, FfiPaymentOutcome,
    FfiPaymentReconcile, FfiPaymentSessionInfo, FfiRecoveryReport, FfiTicketPass,
};
use crate::dto_tasks::{FfiSniperTask, FfiSniperTaskConfig, FfiTaskOutcome};
use crate::engine::{VeloxEngine, KV_AIR_CUSTOMER_TOKEN, KV_RAIL_COOKIES, KV_RAIL_MOBILE_TOKENS};
use crate::error::FfiError;

#[uniffi::export(async_runtime = "tokio")]
impl VeloxEngine {
    pub async fn check_license_remote(&self, timeout_ms: u64) -> Result<FfiLicenseState, FfiError> {
        self.license.refresh_remote(timeout_ms).await
    }

    pub async fn check_session_alive(
        &self,
        mode: FfiTransportMode,
        locale: FfiLocale,
    ) -> Result<bool, FfiError> {
        let loc: Locale = locale.into();
        let provider = self
            .registry
            .provider(mode.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        provider
            .check_session_alive(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn check_booking_session_alive(
        &self,
        mode: FfiTransportMode,
        locale: FfiLocale,
    ) -> Result<bool, FfiError> {
        let loc: Locale = locale.into();
        let provider = self
            .registry
            .provider(mode.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        provider
            .check_booking_session_alive(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    /// Read-only: how many searches the airline says the customer has left.
    /// `None` = the server did not report a quota (never treated as zero).
    pub async fn fetch_air_search_quota(
        &self,
        locale: FfiLocale,
    ) -> Result<Option<FfiSearchQuota>, FfiError> {
        let loc: Locale = locale.into();
        self.aviation
            .fetch_search_quota(loc)
            .await
            .map(|q| {
                q.map(|q| {
                    let most_constrained = q.most_constrained();
                    FfiSearchQuota {
                        internal: q.internal,
                        external: q.external,
                        most_constrained,
                    }
                })
            })
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn request_otp(
        &self,
        mode: FfiTransportMode,
        phone_digits: String,
        locale: FfiLocale,
    ) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        let res = match mode {
            FfiTransportMode::Rail => self.railway.request_otp(&phone_digits, loc).await,
            FfiTransportMode::Air => self.aviation.request_otp(&phone_digits, loc).await,
        };
        res.map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn verify_login(
        &self,
        mode: FfiTransportMode,
        phone_digits: String,
        secret_or_otp: String,
        locale: FfiLocale,
    ) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        match mode {
            FfiTransportMode::Rail => {
                self.railway
                    .verify_otp(&phone_digits, &secret_or_otp, loc)
                    .await
                    .map_err(|e| FfiError::from_domain(e, loc))?;
            }
            FfiTransportMode::Air => {
                self.aviation
                    .verify_otp(&phone_digits, &secret_or_otp, loc)
                    .await
                    .map_err(|e| FfiError::from_domain(e, loc))?;
            }
        }
        Ok(())
    }

    pub async fn import_and_verify_air_token(
        &self,
        token: String,
        locale: FfiLocale,
    ) -> Result<bool, FfiError> {
        let trimmed = token.trim().to_string();
        if trimmed.is_empty() {
            return Ok(false);
        }
        let loc: Locale = locale.into();
        self.aviation.set_customer_token(Some(trimmed));
        self.aviation
            .check_booking_session_alive(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn fetch_air_captcha_sample(
        &self,
        kind: FfiCaptchaKind,
        locale: FfiLocale,
    ) -> Result<FfiCaptchaSample, FfiError> {
        let loc: Locale = locale.into();
        let cap = self
            .aviation
            .client()
            .fetch_captcha_sample(kind.into(), loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(FfiCaptchaSample {
            key: cap.key,
            kind,
            raw_shape: cap.raw_shape,
            img_prefix: cap.img_prefix,
            image_bytes: cap.image_bytes,
        })
    }

    pub async fn logout(&self, mode: FfiTransportMode, locale: FfiLocale) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        match mode {
            FfiTransportMode::Rail => {
                self.railway
                    .logout(loc)
                    .await
                    .map_err(|e| FfiError::from_domain(e, loc))?;
                let _ = self.storage.delete_kv(KV_RAIL_COOKIES);
                let _ = self.storage.delete_kv(KV_RAIL_MOBILE_TOKENS);
            }
            FfiTransportMode::Air => {
                self.aviation
                    .logout(loc)
                    .await
                    .map_err(|e| FfiError::from_domain(e, loc))?;
                let _ = self.storage.delete_kv(KV_AIR_CUSTOMER_TOKEN);
            }
        }
        Ok(())
    }

    pub async fn refresh_airports(&self, locale: FfiLocale) -> Result<Vec<FfiAirport>, FfiError> {
        let loc: Locale = locale.into();
        let raw = self
            .aviation
            .client()
            .fetch_internal_ports(None, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        let merged = AirportCatalog::global().merge_remote(&raw, loc);
        Ok(merged.iter().map(FfiAirport::from).collect())
    }

    pub async fn search_schedules(
        &self,
        mode: FfiTransportMode,
        origin: String,
        destination: String,
        departure_date: String,
        return_date: Option<String>,
        locale: FfiLocale,
    ) -> Result<Vec<FfiScheduleEntry>, FfiError> {
        let loc: Locale = locale.into();
        let query = RouteQuery {
            mode: mode.into(),
            origin: LocationId::new(origin),
            destination: LocationId::new(destination),
            departure_date,
            return_date,
        };
        let list = self
            .search
            .search_schedules(&query, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(list.into_iter().map(Into::into).collect())
    }

    #[allow(clippy::too_many_arguments)]
    pub async fn search_availability(
        &self,
        mode: FfiTransportMode,
        origin: String,
        destination: String,
        travel_date: String,
        return_date: Option<String>,
        adult_count: u8,
        child_count: u8,
        infant_count: u8,
        locale: FfiLocale,
    ) -> Result<Vec<FfiTripOffer>, FfiError> {
        let loc: Locale = locale.into();
        let query = AvailabilityQuery {
            mode: mode.into(),
            origin: LocationId::new(origin),
            destination: LocationId::new(destination),
            travel_date,
            return_date,
            adult_count,
            child_count,
            infant_count,
        };
        let offers = self
            .search
            .search_availability(&query, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(offers.into_iter().map(Into::into).collect())
    }

    pub async fn create_task(
        &self,
        name: String,
        config: FfiSniperTaskConfig,
    ) -> Result<FfiSniperTask, FfiError> {
        let loc: Locale = config.locale.into();
        let domain_cfg: velox_domain::model::task::SniperTaskConfig = config.into();
        domain_cfg
            .validate()
            .map_err(|e| FfiError::from_domain(e, loc))?;
        let task = self
            .storage
            .create_task(&name, &domain_cfg)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(task.into())
    }

    pub async fn get_task(&self, task_id: i64) -> Result<Option<FfiSniperTask>, FfiError> {
        let task = self.storage.get_task(task_id).await?;
        Ok(task.map(Into::into))
    }

    pub async fn list_tasks(&self) -> Result<Vec<FfiSniperTask>, FfiError> {
        let tasks = self.storage.list_tasks().await?;
        Ok(tasks.into_iter().map(Into::into).collect())
    }

    pub async fn cancel_task(&self, task_id: i64) -> Result<(), FfiError> {
        self.signal_cancel_task(task_id);
        self.storage
            .mark_cancelled(task_id)
            .await
            .map_err(Into::into)
    }

    pub async fn run_task(
        &self,
        task_id: i64,
        host: Box<dyn FfiCheckoutHost>,
        listener: Box<dyn FfiTaskEventListener>,
    ) -> Result<FfiTaskOutcome, FfiError> {
        self.license.ensure_licensed()?;
        let task_locale = self
            .storage
            .get_task(task_id)
            .await
            .ok()
            .flatten()
            .map(|t| t.config.locale)
            .unwrap_or(Locale::En);
        let token = CancellationToken::new();
        {
            self.active_cancels.lock().insert(task_id, token.clone());
        }
        let host_adapter: Arc<dyn CheckoutHostBridge> =
            Arc::new(CheckoutHostAdapter::new(Arc::from(host)));
        let sink: Arc<dyn TaskEventSink> = Arc::new(ListenerBridge::new(Arc::from(listener)));

        let result = self
            .runner
            .run_task(task_id, host_adapter, sink, token)
            .await;
        self.active_cancels.lock().remove(&task_id);
        result
            .map(Into::into)
            .map_err(|e| FfiError::from_domain(e, task_locale))
    }

    pub async fn resume_locked_payment(
        &self,
        task_id: i64,
        host: Box<dyn FfiCheckoutHost>,
        listener: Box<dyn FfiTaskEventListener>,
    ) -> Result<FfiTaskOutcome, FfiError> {
        self.license.ensure_licensed()?;
        let task_locale = self
            .storage
            .get_task(task_id)
            .await
            .ok()
            .flatten()
            .map(|t| t.config.locale)
            .unwrap_or(Locale::En);
        let host_adapter: Arc<dyn CheckoutHostBridge> =
            Arc::new(CheckoutHostAdapter::new(Arc::from(host)));
        let sink: Arc<dyn TaskEventSink> = Arc::new(ListenerBridge::new(Arc::from(listener)));

        self.runner
            .resume_locked_payment(task_id, host_adapter, sink)
            .await
            .map(Into::into)
            .map_err(|e| FfiError::from_domain(e, task_locale))
    }

    pub async fn list_tickets(
        &self,
        mode: FfiTransportMode,
        locale: FfiLocale,
    ) -> Result<Vec<FfiTicketPass>, FfiError> {
        let loc: Locale = locale.into();
        let provider = self
            .registry
            .provider(mode.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        let tickets = provider
            .list_tickets(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(tickets.into_iter().map(Into::into).collect())
    }

    pub async fn cancel_booking_hold(
        &self,
        mode: FfiTransportMode,
        hold: FfiBookingHold,
        locale: FfiLocale,
    ) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        let provider = self
            .registry
            .provider(mode.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        provider
            .cancel_booking(&hold.into(), loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn submit_card_payment(
        &self,
        hold: FfiBookingHold,
        card: FfiCardCredentials,
        locale: FfiLocale,
    ) -> Result<FfiPaymentOutcome, FfiError> {
        let loc: Locale = locale.into();
        let gw = self
            .registry
            .gateway(hold.bank.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        let out = gw
            .submit_card_payment(&hold.into(), &card.into(), loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(out.into())
    }

    pub async fn submit_acs_otp(
        &self,
        bank: FfiBankKind,
        action_url: String,
        hidden_fields: Vec<FfiAcsHiddenField>,
        otp_field_name: String,
        otp_code: String,
    ) -> Result<FfiPaymentOutcome, FfiError> {
        let gw = self.registry.gateway(bank.into())?;
        let pairs: Vec<(String, String)> = hidden_fields
            .into_iter()
            .map(|f| (f.name, f.value))
            .collect();
        let out = gw
            .submit_acs_otp(&action_url, &pairs, &otp_field_name, &otp_code)
            .await?;
        Ok(out.into())
    }

    /// Reconcile a possibly-paid order against the bank and update task state.
    ///
    /// This is the only entry point that may move a task to `Completed` from the
    /// UI side; `is_paid` is true solely when the bank reports `orderStatus == 2`.
    pub async fn reconcile_task_payment(
        &self,
        task_id: i64,
        bank: FfiBankKind,
        md_order: String,
        locale: FfiLocale,
    ) -> Result<FfiPaymentReconcile, FfiError> {
        let loc: Locale = locale.into();
        let repo: Arc<dyn TaskRepository> = self.storage.clone();
        let verdict = velox_application::payment_reconcile::reconcile_task_payment(
            &self.registry,
            &repo,
            task_id,
            bank.into(),
            &md_order,
            loc,
        )
        .await
        .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(verdict.into())
    }

    /// One payment-recovery sweep over tasks stuck in `Paying`.
    ///
    /// **Never charges.** It asks the bank for the truth about orders the app
    /// already created and records it, so a payment the bank accepted while the
    /// phone was asleep is not silently lost. Safe to call on every service
    /// start and on a timer; the governor limits the pace.
    pub async fn sweep_unconfirmed_payments(
        &self,
        locale: FfiLocale,
    ) -> Result<FfiRecoveryReport, FfiError> {
        let loc: Locale = locale.into();
        let repo: Arc<dyn TaskRepository> = self.storage.clone();
        let report = velox_application::payment_recovery::sweep_unconfirmed_payments(
            &self.registry,
            &repo,
            loc,
        )
        .await
        .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(report.into())
    }

    /// Release holds whose lease is over, so a cancelled task never blocks a seat.
    ///
    /// **Never books and never charges.** Tasks in `Paying` are skipped on
    /// purpose: a payment may still land there and releasing the seat would risk
    /// losing a paid ticket.
    pub async fn sweep_expired_holds(
        &self,
        now_unix: i64,
        locale: FfiLocale,
    ) -> Result<FfiHoldLeaseReport, FfiError> {
        let loc: Locale = locale.into();
        let repo: Arc<dyn TaskRepository> = self.storage.clone();
        let report = velox_application::hold_lease::sweep_expired_holds(
            &self.registry,
            &repo,
            now_unix,
            loc,
        )
        .await
        .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(report.into())
    }

    /// Read-only traffic health per governor lane (rail + air, high + normal).
    ///
    /// Purely diagnostic: no scheduling decision is taken from these numbers.
    /// They exist so a pacing change can be measured before it is tuned.
    pub fn provider_health(&self) -> Vec<FfiLaneHealth> {
        use velox_infra_http::rate_governor::RequestPriority;

        let mut out = Vec::with_capacity(4);
        for (label, pool) in [("rail", &self.rail_pool), ("air", &self.air_pool)] {
            let gov = pool.governor();
            for (lane, priority) in [
                ("high", RequestPriority::High),
                ("normal", RequestPriority::Normal),
            ] {
                let h = gov.health(priority);
                out.push(FfiLaneHealth {
                    lane: format!("{label}/{lane}"),
                    requests: h.requests,
                    successes: h.successes,
                    rate_limited: h.rate_limited,
                    median_latency_ms: h.median_latency_ms,
                    cooldown_sec_left: h.cooldown_sec_left,
                });
            }
        }
        out
    }

    /// Burst-lane state for the railway polling governor (roadmap B1).
    ///
    /// The lane is off by default and nothing arms it yet: this exposes the state
    /// so the future "arm around a release window" step can be observed safely.
    pub fn burst_status(&self) -> FfiBurstStatus {
        let status = self.rail_pool.governor().burst_status();
        FfiBurstStatus {
            enabled: status.enabled,
            armed: status.armed,
            used: status.used,
            cap: status.cap,
            window_sec_left: status.window_sec_left,
            disarmed_reason: status
                .disarmed_reason
                .map(|r| format!("{r:?}").to_lowercase()),
        }
    }

    /// Turns the flag on/off. Turning it off disarms an open window; there is no
    /// path from here that changes checkout (`High`) pacing.
    pub fn set_burst_lane_enabled(&self, enabled: bool) {
        self.rail_pool.governor().set_burst_enabled(enabled);
    }

    /// Read-only peek at the bank session without mutating task state.
    pub async fn get_payment_session_info(
        &self,
        bank: FfiBankKind,
        md_order: String,
        locale: FfiLocale,
    ) -> Result<FfiPaymentSessionInfo, FfiError> {
        let loc: Locale = locale.into();
        let gw = self
            .registry
            .gateway(bank.into())
            .map_err(|e| FfiError::from_domain(e, loc))?;
        let info = gw
            .get_session_info(&md_order, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(info.into())
    }
}
