use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::Arc;
use std::time::Duration;

use async_trait::async_trait;
use chrono::{DateTime, NaiveDate, TimeDelta, Utc};
use rand::Rng;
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

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum RequestPriority {
    /// Interactive checkout, booking creation, and OTP submission.
    High,
    /// Background polling, live availability checks, schedule & tickets refresh.
    Normal,
}

#[derive(Debug)]
struct RateGovernorState {
    next_slot: Instant,
    cooldown_until: Option<Instant>,
    consecutive_429: u32,
}

/// Shared traffic governor across all background tasks and UI calls sharing one IP.
pub struct RateGovernor {
    state: AsyncMutex<RateGovernorState>,
    cooldown_until_epoch_ms: AtomicI64,
}

impl Default for RateGovernor {
    fn default() -> Self {
        Self::new()
    }
}

impl RateGovernor {
    pub fn new() -> Self {
        Self {
            state: AsyncMutex::new(RateGovernorState {
                next_slot: Instant::now(),
                cooldown_until: None,
                consecutive_429: 0,
            }),
            cooldown_until_epoch_ms: AtomicI64::new(0),
        }
    }

    pub fn cooldown_remaining_sec(&self) -> u64 {
        let until = self.cooldown_until_epoch_ms.load(Ordering::Relaxed);
        let now = Utc::now().timestamp_millis();
        if until > now {
            ((until - now + 999) / 1000) as u64
        } else {
            0
        }
    }

    pub async fn acquire(&self, priority: RequestPriority) -> Result<(), DomainError> {
        let wait_until = {
            let mut st = self.state.lock().await;
            let now = Instant::now();
            if let Some(until) = st.cooldown_until {
                if until > now {
                    let rem = until.duration_since(now).as_secs().max(1);
                    return Err(DomainError::RateLimited {
                        retry_after_sec: Some(rem),
                    });
                }
                st.cooldown_until = None;
                self.cooldown_until_epoch_ms.store(0, Ordering::Relaxed);
            }

            let slot = st.next_slot.max(now);
            let spacing_ms = match priority {
                RequestPriority::High => HIGH_MIN_GAP_MS,
                RequestPriority::Normal => {
                    let jitter: u64 = rand::thread_rng().gen_range(100..=350);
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

        let rem = self.cooldown_remaining_sec();
        if rem > 0 {
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(rem),
            });
        }
        Ok(())
    }

    pub async fn record_success(&self) {
        let mut st = self.state.lock().await;
        st.consecutive_429 = 0;
        if st.cooldown_until.take().is_some() {
            // Only clear an active 429 cooldown; never erase normal request spacing in `next_slot`.
            let now = Instant::now();
            if st.next_slot > now {
                st.next_slot = now;
            }
        }
        self.cooldown_until_epoch_ms.store(0, Ordering::Relaxed);
    }

    pub async fn record_rate_limited(&self, retry_after_header_sec: Option<u64>) -> u64 {
        let mut st = self.state.lock().await;
        st.consecutive_429 = st.consecutive_429.saturating_add(1);
        let base_s = match st.consecutive_429 {
            1 => 45,
            2 => 90,
            3 => 180,
            _ => 300,
        };
        let jitter_s: u64 = rand::thread_rng().gen_range(2..=8);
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
        self.cooldown_until_epoch_ms
            .store(epoch_ms, Ordering::Relaxed);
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
            .use_rustls_tls()
            .min_tls_version(reqwest::tls::Version::TLS_1_2)
            .user_agent("Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36")
            .timeout(Duration::from_secs(20))
            .connect_timeout(Duration::from_secs(10))
            .tcp_keepalive(Some(Duration::from_secs(30)))
            .pool_idle_timeout(Some(Duration::from_secs(90)))
            .pool_max_idle_per_host(8)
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
        })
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

    pub fn update_clock_offset(&self, headers: &HeaderMap) {
        let Some(date_val) = headers.get(DATE).and_then(|v| v.to_str().ok()) else {
            return;
        };
        if let Ok(server_dt) = DateTime::parse_from_rfc2822(date_val) {
            let offset = server_dt.timestamp_millis() - Utc::now().timestamp_millis();
            self.server_offset_ms.store(offset, Ordering::Relaxed);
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
        let wait_s = gov.record_rate_limited(Some(35)).await;
        assert!(wait_s >= 35);
        let err = gov.acquire(RequestPriority::High).await.unwrap_err();
        assert!(matches!(err, DomainError::RateLimited { .. }));

        gov.record_success().await;
        assert_eq!(gov.cooldown_remaining_sec(), 0);
        gov.acquire(RequestPriority::High).await.unwrap();
    }

    #[tokio::test]
    async fn record_success_preserves_normal_request_spacing() {
        let gov = RateGovernor::new();
        gov.acquire(RequestPriority::Normal).await.unwrap();
        gov.record_success().await;
        let t0 = Instant::now();
        gov.acquire(RequestPriority::Normal).await.unwrap();
        assert!(t0.elapsed() >= Duration::from_millis(NORMAL_MIN_GAP_MS - 50));
    }
}
