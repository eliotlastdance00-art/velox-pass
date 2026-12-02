use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::{Arc, RwLock};
use std::time::Duration;

pub mod native_bridge;

pub use native_bridge::{
    format_error_chain, headers_to_pairs, pairs_to_header_map, NativeHttpBridge, NativeHttpRequest,
    NativeHttpResponse,
};

use async_trait::async_trait;
use chrono::{DateTime, NaiveDate, TimeDelta, Utc};
use reqwest::header::{HeaderMap, DATE, RETRY_AFTER};
use reqwest::Client;
use reqwest_cookie_store::{CookieStore, CookieStoreMutex};
use tokio::sync::Mutex as AsyncMutex;
use tokio::time::Instant;
use velox_domain::error::DomainError;
use velox_domain::policy::trigger::ASHGABAT_OFFSET_SECS;
use velox_domain::ports::Clock;

const NORMAL_MIN_GAP_MS: u64 = 1_400;
const HIGH_MIN_GAP_MS: u64 = 600;
const H2_INITIAL_WINDOW_BYTES: u32 = 65_535;
const MAX_CLOCK_SAMPLE_RTT_MS: i64 = 5_000;
const CLOCK_EWMA_JUMP_THRESHOLD_MS: i64 = 2_000;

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
pub struct RateGovernor {
    high: AsyncMutex<LaneState>,
    normal: AsyncMutex<LaneState>,
    high_cooldown_until_epoch_ms: AtomicI64,
    normal_cooldown_until_epoch_ms: AtomicI64,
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

/// Shared HTTP/2 + TLS 1.2+ connection pool with persistent cookie store and clock calibration.
#[derive(Clone)]
pub struct HttpSessionPool {
    http: Client,
    cookie_store: Arc<CookieStoreMutex>,
    governor: Arc<RateGovernor>,
    server_offset_ms: Arc<AtomicI64>,
    clock_synced: Arc<AtomicBool>,
    last_rtt_ms: Arc<AtomicI64>,
    native_bridge: Arc<RwLock<Option<Arc<dyn NativeHttpBridge>>>>,
}

/// Computes an RTT-compensated server clock offset (`server_now - local_now`) from a 1-second
/// truncated HTTP `Date` header, applying EWMA smoothing when the sample is within 2 seconds of
/// the previous estimate.
pub fn compute_rtt_compensated_offset_ms(
    server_header_epoch_ms: i64,
    local_now_ms: i64,
    rtt_ms: i64,
    previous_offset_ms: Option<i64>,
) -> i64 {
    let clamped_rtt = rtt_ms.clamp(0, MAX_CLOCK_SAMPLE_RTT_MS);
    // HTTP Date headers truncate sub-second precision; +500ms centers the expected emission time.
    let estimated_server_now_ms = server_header_epoch_ms + 500 + (clamped_rtt / 2);
    let raw_offset = estimated_server_now_ms - local_now_ms;

    match previous_offset_ms {
        Some(prev) if (raw_offset - prev).abs() < CLOCK_EWMA_JUMP_THRESHOLD_MS => {
            (prev * 3 + raw_offset) / 4
        }
        _ => raw_offset,
    }
}

impl HttpSessionPool {
    pub fn new() -> Result<Self, DomainError> {
        let cookie_store = Arc::new(CookieStoreMutex::new(CookieStore::default()));
        Self::with_cookie_store(cookie_store)
    }

    pub fn from_cookies_json(cookies_json: &str) -> Result<Self, DomainError> {
        let store: CookieStore = serde_json::from_str(cookies_json)
            .map_err(|e| DomainError::Protocol(format!("invalid cookie store JSON: {e}")))?;
        Self::with_cookie_store(Arc::new(CookieStoreMutex::new(store)))
    }

    fn with_cookie_store(cookie_store: Arc<CookieStoreMutex>) -> Result<Self, DomainError> {
        let http = Client::builder()
            .cookie_provider(Arc::clone(&cookie_store))
            .tls_backend_rustls()
            .min_tls_version(reqwest::tls::Version::TLS_1_2)
            .user_agent("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36")
            .timeout(Duration::from_secs(20))
            .connect_timeout(Duration::from_secs(10))
            .tcp_nodelay(true)
            .tcp_keepalive(Some(Duration::from_secs(30)))
            .pool_idle_timeout(Some(Duration::from_secs(90)))
            .pool_max_idle_per_host(8)
            .http2_initial_stream_window_size(H2_INITIAL_WINDOW_BYTES)
            .http2_initial_connection_window_size(H2_INITIAL_WINDOW_BYTES)
            .http2_adaptive_window(false)
            .http2_keep_alive_interval(Some(Duration::from_secs(20)))
            .http2_keep_alive_timeout(Duration::from_secs(10))
            .http2_keep_alive_while_idle(true)
            .build()
            .map_err(|e| DomainError::Protocol(format!("failed to build HTTP client: {e}")))?;

        Ok(Self {
            http,
            cookie_store,
            governor: Arc::new(RateGovernor::new()),
            server_offset_ms: Arc::new(AtomicI64::new(0)),
            clock_synced: Arc::new(AtomicBool::new(false)),
            last_rtt_ms: Arc::new(AtomicI64::new(-1)),
            native_bridge: Arc::new(RwLock::new(None)),
        })
    }

    pub fn set_native_bridge(&self, bridge: Option<Arc<dyn NativeHttpBridge>>) {
        if let Ok(mut guard) = self.native_bridge.write() {
            *guard = bridge;
        }
    }

    pub fn native_bridge(&self) -> Option<Arc<dyn NativeHttpBridge>> {
        self.native_bridge.read().ok().and_then(|g| g.clone())
    }

    pub fn http(&self) -> &Client {
        &self.http
    }

    pub fn governor(&self) -> &RateGovernor {
        &self.governor
    }

    pub fn server_clock_offset_ms(&self) -> i64 {
        self.server_offset_ms.load(Ordering::Relaxed)
    }

    pub fn last_rtt_ms(&self) -> Option<u64> {
        let raw = self.last_rtt_ms.load(Ordering::Relaxed);
        if raw >= 0 {
            Some(raw as u64)
        } else {
            None
        }
    }

    pub fn update_clock_offset(&self, headers: &HeaderMap) {
        self.update_clock_offset_with_rtt(headers, Duration::ZERO);
    }

    pub fn update_clock_offset_with_rtt(&self, headers: &HeaderMap, rtt: Duration) {
        let rtt_ms = i64::try_from(rtt.as_millis()).unwrap_or(i64::MAX);
        if rtt > Duration::ZERO {
            self.last_rtt_ms.store(rtt_ms, Ordering::Relaxed);
        }
        if rtt_ms > MAX_CLOCK_SAMPLE_RTT_MS {
            return;
        }
        let Some(date_val) = headers.get(DATE).and_then(|v| v.to_str().ok()) else {
            return;
        };
        if let Ok(server_dt) = DateTime::parse_from_rfc2822(date_val) {
            let previous = if self.clock_synced.load(Ordering::Relaxed) {
                Some(self.server_offset_ms.load(Ordering::Relaxed))
            } else {
                None
            };
            let offset = compute_rtt_compensated_offset_ms(
                server_dt.timestamp_millis(),
                Utc::now().timestamp_millis(),
                rtt_ms,
                previous,
            );
            self.server_offset_ms.store(offset, Ordering::Relaxed);
            self.clock_synced.store(true, Ordering::Relaxed);
        }
    }

    pub fn export_cookies_json(&self) -> Result<String, DomainError> {
        let guard = self
            .cookie_store
            .lock()
            .map_err(|_| DomainError::Protocol("cookie store lock poisoned".into()))?;
        serde_json::to_string(&*guard)
            .map_err(|e| DomainError::Protocol(format!("failed to serialize cookies: {e}")))
    }

    pub fn import_cookies_json(&self, cookies_json: &str) -> Result<(), DomainError> {
        let store: CookieStore = serde_json::from_str(cookies_json)
            .map_err(|e| DomainError::Protocol(format!("invalid cookie store JSON: {e}")))?;
        let mut guard = self
            .cookie_store
            .lock()
            .map_err(|_| DomainError::Protocol("cookie store lock poisoned".into()))?;
        *guard = store;
        Ok(())
    }

    pub fn has_any_cookie(&self, names: &[&str]) -> bool {
        let Ok(guard) = self.cookie_store.lock() else {
            return false;
        };
        let found = guard.iter_any().any(|c| names.contains(&c.name()));
        found
    }
}

/// Real system clock optionally synchronized to server HTTP `Date` headers.
#[derive(Default)]
pub struct SystemClock {
    pool: Option<Arc<HttpSessionPool>>,
}

impl SystemClock {
    pub fn with_pool(pool: Arc<HttpSessionPool>) -> Self {
        Self { pool: Some(pool) }
    }
}

#[async_trait]
impl Clock for SystemClock {
    fn now_unix_ms(&self) -> i64 {
        let offset = self
            .pool
            .as_ref()
            .map(|p| p.server_clock_offset_ms())
            .unwrap_or(0);
        Utc::now().timestamp_millis() + offset
    }

    fn now_ashgabat_date(&self) -> NaiveDate {
        let utc_ms = self.now_unix_ms();
        let utc_dt = DateTime::<Utc>::from_timestamp_millis(utc_ms).unwrap_or_else(Utc::now);
        (utc_dt + TimeDelta::seconds(ASHGABAT_OFFSET_SECS as i64)).date_naive()
    }

    async fn sleep_ms(&self, ms: u64) {
        tokio::time::sleep(Duration::from_millis(ms)).await;
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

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

    #[test]
    fn rtt_clock_offset_compensates_half_rtt_and_half_second_truncation() {
        // Server header truncated to 1_700_000_000_000ms, local clock matches at +560ms, RTT=120ms.
        // Estimated server now = 1_700_000_000_000 + 500 + 60 = 1_700_000_000_560 => offset = 0ms.
        let offset =
            compute_rtt_compensated_offset_ms(1_700_000_000_000, 1_700_000_000_560, 120, None);
        assert_eq!(offset, 0);
    }

    #[test]
    fn rtt_clock_offset_smooths_small_jitter_and_snaps_on_large_jump() {
        // Previous offset = +400ms, new raw sample = +800ms (delta < 2000ms):
        // EWMA = (400 * 3 + 800) / 4 = +500ms.
        let prev = Some(400);
        let smoothed =
            compute_rtt_compensated_offset_ms(1_700_000_000_000, 1_699_999_999_750, 100, prev);
        assert_eq!(smoothed, 500);

        // Large jump (>= 2000ms) snaps immediately without lag.
        let jumped =
            compute_rtt_compensated_offset_ms(1_700_000_010_000, 1_700_000_000_500, 0, prev);
        assert_eq!(jumped, 10_000);
    }

    #[test]
    fn update_clock_offset_with_rtt_updates_offset_and_rejects_slow_outliers() {
        let pool = HttpSessionPool::new().unwrap();
        assert_eq!(pool.last_rtt_ms(), None);

        let now_plus_10s = (Utc::now() + TimeDelta::seconds(10)).to_rfc2822();
        let mut headers = HeaderMap::new();
        headers.insert(DATE, now_plus_10s.parse().unwrap());

        pool.update_clock_offset_with_rtt(&headers, Duration::from_millis(84));
        assert_eq!(pool.last_rtt_ms(), Some(84));
        let synced_offset = pool.server_clock_offset_ms();
        assert!(
            (8_500..=12_000).contains(&synced_offset),
            "expected ~10s positive offset, got {synced_offset}"
        );

        // A stalled 9s outlier updates last_rtt_ms telemetry but must NOT corrupt server_offset_ms.
        let bad_date = (Utc::now() - TimeDelta::seconds(120)).to_rfc2822();
        let mut bad_headers = HeaderMap::new();
        bad_headers.insert(DATE, bad_date.parse().unwrap());
        pool.update_clock_offset_with_rtt(&bad_headers, Duration::from_millis(9_000));
        assert_eq!(pool.last_rtt_ms(), Some(9_000));
        assert_eq!(pool.server_clock_offset_ms(), synced_offset);
    }

    #[test]
    fn update_clock_offset_ignores_missing_or_invalid_date_header() {
        let pool = HttpSessionPool::new().unwrap();
        let mut headers = HeaderMap::new();
        headers.insert(DATE, "not-a-valid-http-date".parse().unwrap());
        pool.update_clock_offset_with_rtt(&headers, Duration::from_millis(50));
        assert_eq!(pool.last_rtt_ms(), Some(50));
        assert_eq!(pool.server_clock_offset_ms(), 0);
    }
}
