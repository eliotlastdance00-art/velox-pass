//! Read-only traffic counters for one rate-governor lane.
//!
//! Observation only: nothing in the sniper reads these to take a decision. They
//! exist so timing changes (burst lane, adaptive pacing) can be measured instead
//! of guessed — see `docs/ROADMAP_SMART_LAYERS.md`, D3.

use std::sync::atomic::AtomicU64;
use std::sync::Mutex as StdMutex;

/// How many recent latencies are kept for the median. Small on purpose: this is
/// a diagnostic that must never grow the process.
pub const LATENCY_WINDOW: usize = 50;

/// Read-only health counters for one lane.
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
pub(crate) struct LaneMetrics {
    pub(crate) requests: AtomicU64,
    pub(crate) successes: AtomicU64,
    pub(crate) rate_limited: AtomicU64,
    latencies_ms: StdMutex<Vec<u64>>,
}

impl LaneMetrics {
    pub(crate) fn observe_latency(&self, ms: u64) {
        if let Ok(mut window) = self.latencies_ms.lock() {
            if window.len() == LATENCY_WINDOW {
                window.remove(0);
            }
            window.push(ms);
        }
    }

    pub(crate) fn median_latency_ms(&self) -> u64 {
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

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn window_keeps_only_the_recent_samples() {
        let metrics = LaneMetrics::default();
        for ms in 0..(LATENCY_WINDOW as u64 + 20) {
            metrics.observe_latency(ms);
        }
        // Oldest samples are dropped: [20..70) remains, upper median 45.
        assert_eq!(metrics.median_latency_ms(), 45);
    }

    #[test]
    fn empty_window_reports_zero() {
        assert_eq!(LaneMetrics::default().median_latency_ms(), 0);
    }
}
