use std::sync::atomic::{AtomicBool, AtomicI64, Ordering};
use std::sync::{Arc, RwLock};
use std::time::Duration;

pub mod burst_lane;
pub mod lane_metrics;
pub mod native_bridge;
pub mod rate_governor;

pub use burst_lane::{BurstDisarm, BurstStatus};
pub use lane_metrics::LaneHealth;
pub use native_bridge::{
    format_error_chain, headers_to_pairs, pairs_to_header_map, NativeHttpBridge, NativeHttpRequest,
    NativeHttpResponse,
};
pub use rate_governor::{parse_retry_after_header, RateGovernor, RequestPriority};

use async_trait::async_trait;
use chrono::{DateTime, NaiveDate, TimeDelta, Utc};
use reqwest::header::{HeaderMap, DATE};
use reqwest::Client;
use reqwest_cookie_store::{CookieStore, CookieStoreMutex};
use velox_domain::error::DomainError;
use velox_domain::policy::trigger::ASHGABAT_OFFSET_SECS;
use velox_domain::ports::Clock;

const H2_INITIAL_WINDOW_BYTES: u32 = 65_535;
const MAX_CLOCK_SAMPLE_RTT_MS: i64 = 5_000;
const CLOCK_EWMA_JUMP_THRESHOLD_MS: i64 = 2_000;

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

    pub fn is_clock_synced(&self) -> bool {
        self.clock_synced.load(Ordering::Relaxed)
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

/// Real system clock optionally synchronized to server HTTP `Date` headers across pools.
#[derive(Default)]
pub struct SystemClock {
    pools: Vec<Arc<HttpSessionPool>>,
}

impl SystemClock {
    pub fn with_pool(pool: Arc<HttpSessionPool>) -> Self {
        Self { pools: vec![pool] }
    }

    pub fn with_pools(pools: Vec<Arc<HttpSessionPool>>) -> Self {
        Self { pools }
    }

    fn effective_offset_ms(&self) -> i64 {
        self.pools
            .iter()
            .find(|p| p.is_clock_synced())
            .map(|p| p.server_clock_offset_ms())
            .unwrap_or(0)
    }
}

#[async_trait]
impl Clock for SystemClock {
    fn now_unix_ms(&self) -> i64 {
        Utc::now().timestamp_millis() + self.effective_offset_ms()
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
        assert!(!pool.is_clock_synced());

        let now_plus_10s = (Utc::now() + TimeDelta::seconds(10)).to_rfc2822();
        let mut headers = HeaderMap::new();
        headers.insert(DATE, now_plus_10s.parse().unwrap());

        pool.update_clock_offset_with_rtt(&headers, Duration::from_millis(84));
        assert!(pool.is_clock_synced());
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
        assert!(!pool.is_clock_synced());
        assert_eq!(pool.server_clock_offset_ms(), 0);
    }

    #[test]
    fn system_clock_falls_back_to_second_synced_pool() {
        let rail_pool = Arc::new(HttpSessionPool::new().unwrap());
        let air_pool = Arc::new(HttpSessionPool::new().unwrap());

        let now_plus_15s = (Utc::now() + TimeDelta::seconds(15)).to_rfc2822();
        let mut headers = HeaderMap::new();
        headers.insert(DATE, now_plus_15s.parse().unwrap());
        air_pool.update_clock_offset_with_rtt(&headers, Duration::from_millis(40));

        let clock = SystemClock::with_pools(vec![Arc::clone(&rail_pool), Arc::clone(&air_pool)]);
        assert!(!rail_pool.is_clock_synced());
        assert!(air_pool.is_clock_synced());
        let delta = clock.now_unix_ms() - Utc::now().timestamp_millis();
        assert!(
            (13_000..=17_000).contains(&delta),
            "expected SystemClock to use air_pool ~15s offset, got {delta}"
        );
    }
}
