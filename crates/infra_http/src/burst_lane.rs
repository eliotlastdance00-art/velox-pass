//! Bounded release-burst lane (roadmap B1).
//!
//! Seats are released at a known moment, so polling at the normal 1.4–1.75 s pace
//! fumbles the exact second. This module adds a *short, capped* faster lane that
//! only exists while an explicit window is armed. It is a policy object: it holds
//! no I/O and no network state, so it is cheap to unit test.
//!
//! Safety rules (asserted by tests in `rate_governor`):
//! - never more than `cap` burst requests per window;
//! - the burst lane is **off by default** — a disabled governor ignores it completely;
//! - any 429, any success, a closed window or an exhausted cap disarms it and hands
//!   control back to the existing `Normal` ladder;
//! - `High` (checkout / OTP / paygw) is never delayed by the burst lane.

use std::time::Duration;

use tokio::time::Instant;

/// A burst window never issues more than this many requests.
pub const DEFAULT_BURST_CAP: u32 = 20;
/// Fastest spacing inside the window (milliseconds).
pub const BURST_MIN_GAP_MS: u64 = 250;
/// Slowest spacing inside the window (milliseconds).
pub const BURST_MAX_GAP_MS: u64 = 400;

/// Why the burst lane stopped being armed. One of these is reported per window.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BurstDisarm {
    /// The request cap was reached.
    Cap,
    /// The window's `ends_at` passed.
    WindowClosed,
    /// The provider answered 429 (or `Normal` was already in cooldown).
    RateLimited,
    /// A request succeeded — we got what the window was for.
    Booked,
    /// The feature flag was turned off while a window was armed.
    Disabled,
}

/// Tunables, overridable in tests so a cap/expiry can be checked without waiting.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct BurstConfig {
    pub cap: u32,
    pub min_gap_ms: u64,
    pub max_gap_ms: u64,
}

impl Default for BurstConfig {
    fn default() -> Self {
        Self {
            cap: DEFAULT_BURST_CAP,
            min_gap_ms: BURST_MIN_GAP_MS,
            max_gap_ms: BURST_MAX_GAP_MS,
        }
    }
}

/// A read-only snapshot of the burst lane for the health board (roadmap D3).
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct BurstStatus {
    pub enabled: bool,
    pub armed: bool,
    pub used: u32,
    pub cap: u32,
    /// Seconds left in the armed window, 0 when not armed.
    pub window_sec_left: u64,
    pub disarmed_reason: Option<BurstDisarm>,
}

/// Whether a burst request may go out now.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum BurstAdmission {
    /// Go ahead; wait until this instant to respect burst spacing.
    Allowed(Instant),
    /// Not allowed now, and the lane has just been disarmed for this reason.
    Refused(BurstDisarm),
    /// No window is armed, so the caller must use `Normal` pacing.
    NotArmed,
}

#[derive(Debug)]
pub(crate) struct BurstState {
    config: BurstConfig,
    next_slot: Instant,
    used: u32,
    window_end: Option<Instant>,
    disarmed_reason: Option<BurstDisarm>,
    gap_picker: fn(&BurstConfig) -> u64,
}

fn default_gap_picker(config: &BurstConfig) -> u64 {
    let low = config.min_gap_ms;
    let high = config.max_gap_ms.max(low);
    rand::random_range(low..=high)
}

impl BurstState {
    pub(crate) fn new(config: BurstConfig) -> Self {
        Self {
            config,
            next_slot: Instant::now(),
            used: 0,
            window_end: None,
            disarmed_reason: None,
            gap_picker: default_gap_picker,
        }
    }

    #[cfg(test)]
    pub(crate) fn with_gap_picker(mut self, picker: fn(&BurstConfig) -> u64) -> Self {
        self.gap_picker = picker;
        self
    }

    /// Arms a window that closes after `span`. Returns `false` when `span` is zero.
    pub(crate) fn arm(&mut self, span: Duration, now: Instant) -> bool {
        if span.is_zero() {
            return false;
        }
        self.used = 0;
        self.disarmed_reason = None;
        self.next_slot = now;
        self.window_end = Some(now + span);
        true
    }

    pub(crate) fn disarm(&mut self, reason: BurstDisarm) {
        if self.window_end.take().is_some() || self.disarmed_reason.is_none() {
            self.disarmed_reason = Some(reason);
        }
    }

    /// Decides whether one burst request may leave now, and books its slot.
    pub(crate) fn admit(&mut self, now: Instant) -> BurstAdmission {
        let Some(end) = self.window_end else {
            return BurstAdmission::NotArmed;
        };
        if now >= end {
            self.disarm(BurstDisarm::WindowClosed);
            return BurstAdmission::Refused(BurstDisarm::WindowClosed);
        }
        if self.used >= self.config.cap {
            self.disarm(BurstDisarm::Cap);
            return BurstAdmission::Refused(BurstDisarm::Cap);
        }
        self.used = self.used.saturating_add(1);
        let slot = self.next_slot.max(now);
        self.next_slot = slot + Duration::from_millis((self.gap_picker)(&self.config));
        BurstAdmission::Allowed(slot)
    }

    pub(crate) fn status(&self, enabled: bool, now: Instant) -> BurstStatus {
        BurstStatus {
            enabled,
            armed: self.window_end.is_some(),
            used: self.used,
            cap: self.config.cap,
            window_sec_left: self
                .window_end
                .map(|end| end.saturating_duration_since(now).as_secs())
                .unwrap_or(0),
            disarmed_reason: self.disarmed_reason,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn state() -> BurstState {
        BurstState::new(BurstConfig {
            cap: 3,
            min_gap_ms: 0,
            max_gap_ms: 0,
        })
    }

    #[test]
    fn a_window_admits_at_most_cap_requests() {
        let mut burst = state();
        let now = Instant::now();
        assert!(burst.arm(Duration::from_secs(60), now));
        for _ in 0..3 {
            assert!(matches!(burst.admit(now), BurstAdmission::Allowed(_)));
        }
        assert_eq!(burst.admit(now), BurstAdmission::Refused(BurstDisarm::Cap));
        assert_eq!(burst.status(true, now).used, 3);
        assert!(!burst.status(true, now).armed);
    }

    #[test]
    fn a_closed_window_refuses_and_disarms() {
        let mut burst = state();
        let now = Instant::now();
        burst.arm(Duration::from_millis(50), now);
        let later = now + Duration::from_millis(51);
        assert_eq!(
            burst.admit(later),
            BurstAdmission::Refused(BurstDisarm::WindowClosed)
        );
    }

    #[test]
    fn without_a_window_nothing_is_admitted() {
        let mut burst = state();
        assert_eq!(burst.admit(Instant::now()), BurstAdmission::NotArmed);
    }

    #[test]
    fn rearming_resets_the_used_counter() {
        let mut burst = state();
        let now = Instant::now();
        burst.arm(Duration::from_secs(10), now);
        burst.admit(now);
        burst.disarm(BurstDisarm::RateLimited);
        burst.arm(Duration::from_secs(10), now);
        assert_eq!(burst.status(true, now).used, 0);
        assert_eq!(burst.status(true, now).disarmed_reason, None);
    }

    #[test]
    fn burst_spacing_is_booked_between_requests() {
        let mut burst = BurstState::new(BurstConfig {
            cap: 5,
            min_gap_ms: 250,
            max_gap_ms: 250,
        });
        let now = Instant::now();
        burst.arm(Duration::from_secs(60), now);
        let first = burst.admit(now);
        let second = burst.admit(now);
        match (first, second) {
            (BurstAdmission::Allowed(a), BurstAdmission::Allowed(b)) => {
                assert!(b.duration_since(a) >= Duration::from_millis(250));
            }
            other => panic!("expected two admissions, got {other:?}"),
        }
    }
}
