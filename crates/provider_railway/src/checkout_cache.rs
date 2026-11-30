use std::collections::HashMap;
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};
use tokio::sync::Mutex as AsyncMutex;

use crate::client::RailwayClient;
use crate::mobile_client::RailwayMobileClient;
use crate::models::CheckoutPageData;

const MAX_CHECKOUT_CACHE_ENTRIES: usize = 128;
pub const DEFAULT_CHECKOUT_CACHE_TTL: Duration = Duration::from_secs(8);

struct CachedCheckout {
    cached_at: Instant,
    data: CheckoutPageData,
}

/// Short-TTL cache for checkout seat maps between `evaluate_offer` and `create_booking_hold`.
pub struct CheckoutCache {
    ttl: Duration,
    entries: HashMap<String, CachedCheckout>,
}

impl Default for CheckoutCache {
    fn default() -> Self {
        Self::new(DEFAULT_CHECKOUT_CACHE_TTL)
    }
}

impl CheckoutCache {
    pub fn new(ttl: Duration) -> Self {
        Self {
            ttl,
            entries: HashMap::new(),
        }
    }

    pub fn insert(&mut self, key: String, data: CheckoutPageData) {
        self.insert_at(key, data, Instant::now());
    }

    pub fn insert_at(&mut self, key: String, data: CheckoutPageData, now: Instant) {
        self.entries
            .retain(|_, v| now.saturating_duration_since(v.cached_at) <= self.ttl);
        if self.entries.len() >= MAX_CHECKOUT_CACHE_ENTRIES {
            self.entries.clear();
        }
        self.entries.insert(
            key,
            CachedCheckout {
                cached_at: now,
                data,
            },
        );
    }

    pub fn take_fresh(&mut self, key: &str) -> Option<CheckoutPageData> {
        self.take_fresh_at(key, Instant::now())
    }

    pub fn take_fresh_at(&mut self, key: &str, now: Instant) -> Option<CheckoutPageData> {
        let entry = self.entries.remove(key)?;
        if now.saturating_duration_since(entry.cached_at) <= self.ttl {
            Some(entry.data)
        } else {
            None
        }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
}

pub struct HybridTransport<'a> {
    pub web_client: &'a RailwayClient,
    pub mobile_client: &'a RailwayMobileClient,
    pub checkout_cache: &'a AsyncMutex<CheckoutCache>,
    pub prefer_mobile: bool,
    pub allow_web_fallback: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RailTransportMode {
    #[default]
    Auto,
    MobileApi,
    Web,
}

impl RailTransportMode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Auto => "auto",
            Self::MobileApi => "mobile_api",
            Self::Web => "web",
        }
    }

    pub fn from_str_lossy(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "mobile" | "mobile_api" | "mobileapi" => Self::MobileApi,
            "web" => Self::Web,
            _ => Self::Auto,
        }
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    fn empty_checkout() -> CheckoutPageData {
        CheckoutPageData {
            legs: Vec::new(),
            saved_passengers: Vec::new(),
        }
    }

    #[test]
    fn checkout_cache_returns_fresh_entry_and_expires_stale_entry() {
        let mut cache = CheckoutCache::new(Duration::from_secs(8));
        let t0 = Instant::now();
        cache.insert_at("/booking/checkout?trip=1".into(), empty_checkout(), t0);

        assert!(cache
            .take_fresh_at("/booking/checkout?trip=1", t0 + Duration::from_secs(5))
            .is_some());
        assert!(cache.is_empty());

        cache.insert_at("/booking/checkout?trip=2".into(), empty_checkout(), t0);
        assert!(cache
            .take_fresh_at("/booking/checkout?trip=2", t0 + Duration::from_secs(9))
            .is_none());
        assert!(cache.is_empty());
    }

    #[test]
    fn checkout_cache_prunes_expired_entries_on_insert() {
        let mut cache = CheckoutCache::new(Duration::from_secs(5));
        let t0 = Instant::now();
        cache.insert_at("old-1".into(), empty_checkout(), t0);
        cache.insert_at("old-2".into(), empty_checkout(), t0);
        assert_eq!(cache.len(), 2);

        cache.insert_at(
            "fresh".into(),
            empty_checkout(),
            t0 + Duration::from_secs(6),
        );
        assert_eq!(cache.len(), 1);
        assert!(cache
            .take_fresh_at("fresh", t0 + Duration::from_secs(7))
            .is_some());
    }
}
