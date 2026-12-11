//! Per-domain reachability memory for the international fallbacks (#149).
//!
//! From a Turkmenistan IP the live probes showed:
//! * `turkmenistanairlines.com` (161.35.200.218) → connection refused,
//! * `turkmenistanairlinestr.com` (behind Cloudflare 188.114.96.1) → connect timeout.
//!
//! Every search used to pay that cost (2–15 s) again and again. A failed connect
//! is now remembered for `COOLDOWN`, so a dead fallback costs nothing until the
//! cooldown expires. Only *transport* failures mark a domain unreachable — an
//! HTTP answer (even 500) proves the host is alive.

use std::time::{Duration, Instant};

/// How long a domain stays "unreachable" after a failed connect.
pub const COOLDOWN: Duration = Duration::from_secs(600);

/// What the caller should do with a request to a domain.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Reach {
    /// No recent failure: try it.
    Try,
    /// Failed recently: skip it, do not wait for the network.
    Skip,
}

/// Small, allocation-free remember-set of unreachable domains.
#[derive(Debug, Default)]
pub struct ReachBook {
    com_down_until: Option<Instant>,
    tr_down_until: Option<Instant>,
}

impl ReachBook {
    pub fn new() -> Self {
        Self::default()
    }

    fn slot_mut(&mut self, domain: &str) -> Option<&mut Option<Instant>> {
        match domain {
            "com" => Some(&mut self.com_down_until),
            "tr" => Some(&mut self.tr_down_until),
            _ => None,
        }
    }

    /// Should a request to `domain` be attempted right now?
    pub fn check(&self, domain: &str, now: Instant) -> Reach {
        let until = match domain {
            "com" => self.com_down_until,
            "tr" => self.tr_down_until,
            _ => None,
        };
        match until {
            Some(t) if now < t => Reach::Skip,
            _ => Reach::Try,
        }
    }

    /// Remember that `domain` could not be reached until `now + COOLDOWN`.
    pub fn mark_down(&mut self, domain: &str, now: Instant) {
        if let Some(slot) = self.slot_mut(domain) {
            *slot = Some(now + COOLDOWN);
        }
    }

    /// The domain answered (any status): forget the failure.
    pub fn mark_alive(&mut self, domain: &str) {
        if let Some(slot) = self.slot_mut(domain) {
            *slot = None;
        }
    }

    /// One-line summary for the in-app air diagnostic, e.g.
    /// `intl: com skipped (unreachable, retry in 8 min), tr tried`.
    pub fn describe(&self, now: Instant) -> String {
        let mut parts = Vec::new();
        for (name, until) in [("com", self.com_down_until), ("tr", self.tr_down_until)] {
            match until {
                Some(t) if now < t => {
                    let mins = t.saturating_duration_since(now).as_secs().div_ceil(60);
                    parts.push(format!("{name} skipped (unreachable, retry in {mins} min)"));
                }
                _ => parts.push(format!("{name} tried")),
            }
        }
        format!("intl: {}", parts.join(", "))
    }
}

/// A transport-level failure means "we never reached the host". An HTTP status,
/// however bad, means the host exists.
pub fn is_unreachable(err: &velox_domain::error::DomainError) -> bool {
    match err {
        velox_domain::error::DomainError::Protocol(msg) => {
            let m = msg.to_ascii_lowercase();
            m.contains("connect")
                || m.contains("dns")
                || m.contains("timed out")
                || m.contains("timeout")
                || m.contains("tls")
                || m.contains("refused")
                || m.contains("unreachable")
        }
        _ => false,
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;

    #[test]
    fn a_dead_domain_is_skipped_within_the_cooldown_and_retried_after_it() {
        let mut book = ReachBook::new();
        let t0 = Instant::now();
        assert_eq!(book.check("com", t0), Reach::Try);
        book.mark_down("com", t0);
        assert_eq!(book.check("com", t0 + Duration::from_secs(1)), Reach::Skip);
        assert_eq!(
            book.check("com", t0 + COOLDOWN + Duration::from_secs(1)),
            Reach::Try
        );
        // A different domain is unaffected.
        assert_eq!(book.check("tr", t0), Reach::Try);
    }

    #[test]
    fn an_answer_of_any_kind_clears_the_failure() {
        let mut book = ReachBook::new();
        let t0 = Instant::now();
        book.mark_down("tr", t0);
        book.mark_alive("tr");
        assert_eq!(book.check("tr", t0), Reach::Try);
    }

    #[test]
    fn describe_names_the_skipped_domain_and_the_remaining_minutes() {
        let mut book = ReachBook::new();
        let t0 = Instant::now();
        book.mark_down("com", t0);
        let line = book.describe(t0 + Duration::from_secs(60));
        assert!(line.starts_with("intl: com skipped (unreachable, retry in 9 min)"));
        assert!(line.ends_with("tr tried"));
    }

    #[test]
    fn only_transport_failures_count_as_unreachable() {
        use velox_domain::error::DomainError;
        assert!(is_unreachable(&DomainError::Protocol(
            "DRCT search: error sending request: connection refused".into()
        )));
        assert!(is_unreachable(&DomainError::Protocol(
            "tr search: operation timed out".into()
        )));
        assert!(!is_unreachable(&DomainError::Protocol(
            "DRCT order HTTP 500: Server Error".into()
        )));
        assert!(!is_unreachable(&DomainError::RateLimited {
            retry_after_sec: Some(30)
        }));
    }
}
