use std::sync::atomic::{AtomicI64, AtomicU64, Ordering};
use std::sync::Mutex as StdMutex;
use std::time::Duration;

use chrono::Utc;
use reqwest::header::{HeaderMap, RETRY_AFTER};
use tokio::sync::Mutex as AsyncMutex;
use tokio::time::Instant;
use velox_domain::error::DomainError;

const NORMAL_MIN_GAP_MS: u64 = 1_400;
const HIGH_MIN_GAP_MS: u64 = 600;

/// How many recent latencies are kept for the median. Small on purpose: this is
/// a diagnostic that must never grow the process.
const LATENCY_WINDOW: usize = 50;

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

/// Read-only health counters for one lane.
///
/// Observation only: nothing in the sniper reads these to make a decision. They
/// exist so timing changes (burst lane, adaptive pacing) can be measured instead
/// of guessed.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct LaneHealth {
    pub requests: u64,
    pub successes: u64,
    pub rate_limited: u64,
    /// Median of the last [`LATENCY_WINDOW`] round-trips.
    pub median_latency_ms: u64,
    /// Seconds of active 429 cooldown, 0 when clean.
    pub cooldown_sec_left: u64,
}

#[derive(Debug, Default)]
struct LaneMetrics {
    requests: AtomicU64,
    successes: AtomicU64,
    rate_limited: AtomicU64,
    latencies_ms: StdMutex<Vec<u64>>,
}

impl LaneMetrics {
    fn observe_latency(&self, ms: u64) {
        if let Ok(mut window) = self.latencies_ms.lock() {
            if window.len() == LATENCY_WINDOW {
                window.remove(0);
            }
            window.push(ms);
        }
    }

    fn median_latency_ms(&self) -> u64 {
        let Ok(window) = self.latencies_ms.lock() else {
            return 0;
        };
        if window.is_empty() {
            return 0;
        }
        let mut sorted = window.clone();
        sorted.sort_unstable();
        sorted[sorted.len() / 2]
    }
}

/// Shared traffic governor across all background tasks and UI calls sharing one IP,
/// with isolated cooldown and spacing lanes for `Normal` polling vs `High`-priority checkout.
pub struct RateGovernor {
    high: AsyncMutex<LaneState>,
    normal: AsyncMutex<LaneState>,
    high_cooldown_until_epoch_ms: AtomicI64,
    normal_cooldown_until_epoch_ms: AtomicI64,
    high_metrics: LaneMetrics,
    normal_metrics: LaneMetrics,
}

impl Default for RateGovernor {
    fn default() -> Self {
        Self::new()
    }
}

impl RateGovernor {
    pub fn new() -> Self {
        let now = Instant::now();
        Self {
            high: AsyncMutex::new(LaneState::new(now)),
            normal: AsyncMutex::new(LaneState::new(now)),
            high_cooldown_until_epoch_ms: AtomicI64::new(0),
            normal_cooldown_until_epoch_ms: AtomicI64::new(0),
            high_metrics: LaneMetrics::default(),
            normal_metrics: LaneMetrics::default(),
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
        let (lane_mutex, epoch_atom) = self.lane(priority);
        let wait_until = {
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

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use std::sync::Arc;

    use super::*;

    #[tokio::test]
    async fn health_counters_report_what_happened() {
        let gov = RateGovernor::new();
        assert_eq!(gov.health(RequestPriority::Normal), LaneHealth::default());

        gov.acquire(RequestPriority::Normal).await.unwrap();
        gov.record_success_for(RequestPriority::Normal).await;
        gov.note_latency(RequestPriority::Normal, Duration::from_millis(200));
        gov.note_latency(RequestPriority::Normal, Duration::from_millis(120));
        gov.note_latency(RequestPriority::Normal, Duration::from_millis(80));

        let health = gov.health(RequestPriority::Normal);
        assert_eq!(health.requests, 1);
        assert_eq!(health.successes, 1);
        assert_eq!(health.rate_limited, 0);
        // Sorted [80, 120, 200] -> upper-median of the window.
        assert_eq!(health.median_latency_ms, 120);
        assert_eq!(health.cooldown_sec_left, 0);
    }

    #[tokio::test]
    async fn health_counts_rate_limits_per_lane() {
        let gov = RateGovernor::new();
        gov.record_rate_limited_for(RequestPriority::High, Some(35))
            .await;

        assert_eq!(gov.health(RequestPriority::High).rate_limited, 1);
        assert!(gov.health(RequestPriority::High).cooldown_sec_left > 0);
        // The other lane is untouched.
        assert_eq!(gov.health(RequestPriority::Normal).rate_limited, 0);
        assert_eq!(gov.health(RequestPriority::Normal).cooldown_sec_left, 0);
    }

    #[tokio::test]
    async fn governor_enforces_cooldown_and_resets_on_success() {
        let gov = RateGovernor::new();
        gov.acquire(RequestPriority::High).await.unwrap();
        let wait_s = gov
            .record_rate_limited_for(RequestPriority::High, Some(35))
            .await;
        assert!(wait_s >= 35);
        let err = gov.acquire(RequestPriority::High).await.unwrap_err();
        assert!(matches!(err, DomainError::RateLimited { .. }));

        gov.record_success_for(RequestPriority::High).await;
        assert_eq!(gov.cooldown_remaining_sec_for(RequestPriority::High), 0);
        assert_eq!(gov.cooldown_remaining_sec(), 0);
        gov.acquire(RequestPriority::High).await.unwrap();
    }

    #[tokio::test]
    async fn record_success_preserves_normal_request_spacing() {
        let gov = RateGovernor::new();
        gov.acquire(RequestPriority::Normal).await.unwrap();
        gov.record_success_for(RequestPriority::Normal).await;
        let t0 = Instant::now();
        gov.acquire(RequestPriority::Normal).await.unwrap();
        assert!(t0.elapsed() >= Duration::from_millis(NORMAL_MIN_GAP_MS - 50));
    }

    #[tokio::test]
    async fn normal_429_cooldown_does_not_block_high_priority_checkout() {
        let gov = RateGovernor::new();
        let wait_s = gov
            .record_rate_limited_for(RequestPriority::Normal, Some(40))
            .await;
        assert!(wait_s >= 40);
        assert!(gov.cooldown_remaining_sec_for(RequestPriority::Normal) > 0);
        assert_eq!(gov.cooldown_remaining_sec_for(RequestPriority::High), 0);
        assert!(gov.cooldown_remaining_sec() > 0);

        let normal_err = gov.acquire(RequestPriority::Normal).await.unwrap_err();
        assert!(matches!(normal_err, DomainError::RateLimited { .. }));

        // Interactive High-priority checkout/booking/OTP must still succeed immediately.
        gov.acquire(RequestPriority::High).await.unwrap();
    }

    #[tokio::test]
    async fn high_429_cooldown_protects_high_lane_without_blocking_normal_lane() {
        let gov = RateGovernor::new();
        let wait_s = gov
            .record_rate_limited_for(RequestPriority::High, Some(40))
            .await;
        assert!(wait_s >= 40);
        assert!(gov.cooldown_remaining_sec_for(RequestPriority::High) > 0);
        assert_eq!(gov.cooldown_remaining_sec_for(RequestPriority::Normal), 0);

        let high_err = gov.acquire(RequestPriority::High).await.unwrap_err();
        assert!(matches!(high_err, DomainError::RateLimited { .. }));

        // Normal lane remains unaffected by High lane's 429 cooldown.
        gov.acquire(RequestPriority::Normal).await.unwrap();
    }

    #[tokio::test]
    async fn high_success_does_not_clear_active_normal_cooldown() {
        let gov = RateGovernor::new();
        gov.record_rate_limited_for(RequestPriority::Normal, Some(40))
            .await;

        gov.acquire(RequestPriority::High).await.unwrap();
        gov.record_success_for(RequestPriority::High).await;

        assert!(gov.cooldown_remaining_sec_for(RequestPriority::Normal) > 0);
        let normal_err = gov.acquire(RequestPriority::Normal).await.unwrap_err();
        assert!(matches!(normal_err, DomainError::RateLimited { .. }));
    }

    #[tokio::test]
    async fn normal_spacing_does_not_delay_high_priority_acquisition() {
        let gov = RateGovernor::new();
        gov.acquire(RequestPriority::Normal).await.unwrap();

        let t0 = Instant::now();
        gov.acquire(RequestPriority::High).await.unwrap();
        assert!(
            t0.elapsed() < Duration::from_millis(250),
            "High lane waited on Normal lane spacing: {:?}",
            t0.elapsed()
        );
    }

    #[tokio::test]
    async fn high_priority_preserves_its_own_min_gap() {
        let gov = RateGovernor::new();
        gov.acquire(RequestPriority::High).await.unwrap();
        let t0 = Instant::now();
        gov.acquire(RequestPriority::High).await.unwrap();
        assert!(t0.elapsed() >= Duration::from_millis(HIGH_MIN_GAP_MS - 50));
    }

    #[tokio::test]
    async fn concurrent_normal_429_does_not_abort_sleeping_high_acquire() {
        let gov = Arc::new(RateGovernor::new());
        gov.acquire(RequestPriority::High).await.unwrap();

        let gov_bg = Arc::clone(&gov);
        let high_task = tokio::spawn(async move { gov_bg.acquire(RequestPriority::High).await });

        tokio::time::sleep(Duration::from_millis(50)).await;
        gov.record_rate_limited_for(RequestPriority::Normal, Some(45))
            .await;

        high_task.await.unwrap().unwrap();
    }
}
