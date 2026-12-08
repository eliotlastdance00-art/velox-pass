use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::Mutex as StdMutex;
use std::time::Duration;

use chrono::Utc;
use reqwest::header::{HeaderMap, RETRY_AFTER};
use tokio::sync::Mutex as AsyncMutex;
use tokio::time::Instant;
use velox_domain::error::DomainError;

use crate::burst_lane::{BurstAdmission, BurstConfig, BurstDisarm, BurstState, BurstStatus};
use crate::lane_metrics::{LaneHealth, LaneMetrics};

const NORMAL_MIN_GAP_MS: u64 = 1_400;
const HIGH_MIN_GAP_MS: u64 = 600;

#[cfg(test)]
mod tests;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RequestPriority {
    /// Interactive checkout, booking creation, and OTP submission.
    High,
    /// Background polling, live availability checks, schedule & tickets refresh.
    Normal,
}

#[derive(Debug)]
struct LaneState {
    next_slot: Instant,
    cooldown_until: Option<Instant>,
    consecutive_429: u32,
}

impl LaneState {
    fn new(now: Instant) -> Self {
        Self {
            next_slot: now,
            cooldown_until: None,
            consecutive_429: 0,
        }
    }
}

/// Shared traffic governor across all background tasks and UI calls sharing one IP,
/// with isolated cooldown and spacing lanes for `Normal` polling vs `High`-priority checkout.
///
/// It also owns the optional burst lane (roadmap B1). The burst lane is disabled by
/// default: until `set_burst_enabled(true)` is called, `acquire_polling()` behaves
/// exactly like `acquire(Normal)`.
pub struct RateGovernor {
    high: AsyncMutex<LaneState>,
    normal: AsyncMutex<LaneState>,
    high_cooldown_until_epoch_ms: AtomicI64,
    normal_cooldown_until_epoch_ms: AtomicI64,
    high_metrics: LaneMetrics,
    normal_metrics: LaneMetrics,
    burst: StdMutex<BurstState>,
    burst_enabled: AtomicBool,
}

impl Default for RateGovernor {
    fn default() -> Self {
        Self::new()
    }
}

impl RateGovernor {
    pub fn new() -> Self {
        Self::with_burst_config(BurstConfig::default())
    }

    pub fn with_burst_config(burst_config: BurstConfig) -> Self {
        let now = Instant::now();
        Self {
            high: AsyncMutex::new(LaneState::new(now)),
            normal: AsyncMutex::new(LaneState::new(now)),
            high_cooldown_until_epoch_ms: AtomicI64::new(0),
            normal_cooldown_until_epoch_ms: AtomicI64::new(0),
            high_metrics: LaneMetrics::default(),
            normal_metrics: LaneMetrics::default(),
            burst: StdMutex::new(BurstState::new(burst_config)),
            burst_enabled: AtomicBool::new(false),
        }
    }

    fn metrics(&self, priority: RequestPriority) -> &LaneMetrics {
        match priority {
            RequestPriority::High => &self.high_metrics,
            RequestPriority::Normal => &self.normal_metrics,
        }
    }

    /// Record the round-trip of a successful call (diagnostic only).
    pub fn note_latency(&self, priority: RequestPriority, latency: Duration) {
        self.metrics(priority)
            .observe_latency(latency.as_millis().min(u128::from(u64::MAX)) as u64);
    }

    /// A snapshot for the debug sheet / logs. Never affects scheduling.
    pub fn health(&self, priority: RequestPriority) -> LaneHealth {
        let metrics = self.metrics(priority);
        LaneHealth {
            requests: metrics.requests.load(Ordering::Relaxed),
            successes: metrics.successes.load(Ordering::Relaxed),
            rate_limited: metrics.rate_limited.load(Ordering::Relaxed),
            median_latency_ms: metrics.median_latency_ms(),
            cooldown_sec_left: self.cooldown_remaining_sec_for(priority),
        }
    }

    fn lane(&self, priority: RequestPriority) -> (&AsyncMutex<LaneState>, &AtomicI64) {
        match priority {
            RequestPriority::High => (&self.high, &self.high_cooldown_until_epoch_ms),
            RequestPriority::Normal => (&self.normal, &self.normal_cooldown_until_epoch_ms),
        }
    }

    pub fn cooldown_remaining_sec(&self) -> u64 {
        self.cooldown_remaining_sec_for(RequestPriority::High)
            .max(self.cooldown_remaining_sec_for(RequestPriority::Normal))
    }

    pub fn cooldown_remaining_sec_for(&self, priority: RequestPriority) -> u64 {
        let (_, epoch_atom) = self.lane(priority);
        let until = epoch_atom.load(Ordering::Relaxed);
        let now = Utc::now().timestamp_millis();
        if until > now {
            ((until - now + 999) / 1000) as u64
        } else {
            0
        }
    }

    pub async fn acquire(&self, priority: RequestPriority) -> Result<(), DomainError> {
        self.metrics(priority)
            .requests
            .fetch_add(1, Ordering::Relaxed);
        let wait_until = {
            let (lane_mutex, epoch_atom) = self.lane(priority);
            let mut st = lane_mutex.lock().await;
            let now = Instant::now();
            if let Some(until) = st.cooldown_until {
                if until > now {
                    let rem = until.duration_since(now).as_secs().max(1);
                    return Err(DomainError::RateLimited {
                        retry_after_sec: Some(rem),
                    });
                }
                st.cooldown_until = None;
                epoch_atom.store(0, Ordering::Relaxed);
            }

            let slot = st.next_slot.max(now);
            let spacing_ms = match priority {
                RequestPriority::High => HIGH_MIN_GAP_MS,
                RequestPriority::Normal => {
                    let jitter: u64 = rand::random_range(100..=350);
                    NORMAL_MIN_GAP_MS + jitter
                }
            };
            st.next_slot = slot + Duration::from_millis(spacing_ms);
            slot
        };

        let now = Instant::now();
        if wait_until > now {
            tokio::time::sleep_until(wait_until).await;
        }

        let rem = self.cooldown_remaining_sec_for(priority);
        if rem > 0 {
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(rem),
            });
        }
        Ok(())
    }

    /// Acquisition for background polling (roadmap B1).
    ///
    /// With the burst lane off — the default — this is *identical* to
    /// `acquire(Normal)`. With a window armed and the flag on, a capped number of
    /// requests go out at burst spacing, then pacing falls back to `Normal`.
    pub async fn acquire_polling(&self) -> Result<(), DomainError> {
        let Some(wait_until) = self.burst_slot() else {
            return self.acquire(RequestPriority::Normal).await;
        };
        self.metrics(RequestPriority::Normal)
            .requests
            .fetch_add(1, Ordering::Relaxed);
        let now = Instant::now();
        if wait_until > now {
            tokio::time::sleep_until(wait_until).await;
        }
        let rem = self.cooldown_remaining_sec_for(RequestPriority::Normal);
        if rem > 0 {
            self.disarm_burst(BurstDisarm::RateLimited);
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(rem),
            });
        }
        Ok(())
    }

    /// Books a burst slot, or `None` when the caller must use normal pacing.
    fn burst_slot(&self) -> Option<Instant> {
        if !self.burst_enabled.load(Ordering::Relaxed) {
            return None;
        }
        let mut burst = self.burst.lock().ok()?;
        match burst.admit(Instant::now()) {
            BurstAdmission::Allowed(slot) => Some(slot),
            BurstAdmission::Refused(_) | BurstAdmission::NotArmed => None,
        }
    }

    /// Turns the burst lane on or off. Default is off. Turning it off disarms any
    /// open window so nothing fast can survive a config change.
    pub fn set_burst_enabled(&self, enabled: bool) {
        self.burst_enabled.store(enabled, Ordering::Relaxed);
        if !enabled {
            self.disarm_burst(BurstDisarm::Disabled);
        }
    }

    pub fn burst_enabled(&self) -> bool {
        self.burst_enabled.load(Ordering::Relaxed)
    }

    /// Arms a burst window that closes `span` from now. Refused unless the lane is
    /// enabled and `span` is positive; a refused call never leaves a window open.
    pub fn arm_burst_window(&self, span: Duration) -> bool {
        if !self.burst_enabled() {
            return false;
        }
        match self.burst.lock() {
            Ok(mut burst) => burst.arm(span, Instant::now()),
            Err(_) => false,
        }
    }

    /// Closes the window early. Idempotent; the first reason wins.
    pub fn disarm_burst(&self, reason: BurstDisarm) {
        if let Ok(mut burst) = self.burst.lock() {
            burst.disarm(reason);
        }
    }

    /// Read-only burst state for the health board.
    pub fn burst_status(&self) -> BurstStatus {
        let enabled = self.burst_enabled();
        match self.burst.lock() {
            Ok(burst) => burst.status(enabled, Instant::now()),
            Err(_) => BurstStatus {
                enabled,
                ..BurstStatus::default()
            },
        }
    }

    pub async fn record_success(&self) {
        self.record_success_for(RequestPriority::Normal).await;
    }

    pub async fn record_success_for(&self, priority: RequestPriority) {
        let (lane_mutex, epoch_atom) = self.lane(priority);
        let mut st = lane_mutex.lock().await;
        st.consecutive_429 = 0;
        self.metrics(priority)
            .successes
            .fetch_add(1, Ordering::Relaxed);
        if st.cooldown_until.take().is_some() {
            // Only clear an active 429 cooldown; never erase normal request spacing in `next_slot`.
            let now = Instant::now();
            if st.next_slot > now {
                st.next_slot = now;
            }
        }
        epoch_atom.store(0, Ordering::Relaxed);
        if priority == RequestPriority::High {
            // Interactive checkout is succeeding, so there is nothing left to burst for.
            self.disarm_burst(BurstDisarm::Booked);
        }
    }

    pub async fn record_rate_limited(&self, retry_after_header_sec: Option<u64>) -> u64 {
        self.record_rate_limited_for(RequestPriority::Normal, retry_after_header_sec)
            .await
    }

    pub async fn record_rate_limited_for(
        &self,
        priority: RequestPriority,
        retry_after_header_sec: Option<u64>,
    ) -> u64 {
        if priority == RequestPriority::Normal {
            // A 429 on the polling lane ends the burst immediately.
            self.disarm_burst(BurstDisarm::RateLimited);
        }
        let (lane_mutex, epoch_atom) = self.lane(priority);
        let mut st = lane_mutex.lock().await;
        st.consecutive_429 = st.consecutive_429.saturating_add(1);
        self.metrics(priority)
            .rate_limited
            .fetch_add(1, Ordering::Relaxed);
        let base_s = match st.consecutive_429 {
            1 => 45,
            2 => 90,
            3 => 180,
            _ => 300,
        };
        let jitter_s: u64 = rand::random_range(2..=8);
        let wait_s = retry_after_header_sec
            .unwrap_or(base_s)
            .clamp(30, 360)
            .saturating_add(jitter_s);
        let now = Instant::now();
        let candidate = now + Duration::from_secs(wait_s);
        let effective_until = match st.cooldown_until {
            Some(existing) if existing > candidate => existing,
            _ => candidate,
        };
        st.cooldown_until = Some(effective_until);
        st.next_slot = effective_until;

        let remaining_s = effective_until.duration_since(now).as_secs().max(1);
        let epoch_ms = Utc::now().timestamp_millis() + (remaining_s as i64 * 1000);
        epoch_atom.store(epoch_ms, Ordering::Relaxed);
        remaining_s
    }
}

pub fn parse_retry_after_header(headers: &HeaderMap) -> Option<u64> {
    headers
        .get(RETRY_AFTER)
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.trim().parse::<u64>().ok())
        .filter(|&s| s > 0)
}
