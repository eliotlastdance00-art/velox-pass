use chrono::{DateTime, Duration, FixedOffset, NaiveDate, NaiveTime};

use crate::model::task::TriggerMode;

pub const ASHGABAT_OFFSET_SECS: i32 = 5 * 3600;
pub const RAIL_RELEASE_ADVANCE_DAYS: i64 = 14;
pub const AIR_RELEASE_ADVANCE_DAYS: i64 = 30;
pub const MIDNIGHT_PREWARM_LEAD_MS: i64 = 30_000;
pub const MIDNIGHT_BURST_LEAD_MS: i64 = 350;
pub const MIDNIGHT_BURST_MS: i64 = 4_000;
pub const MIDNIGHT_BURST_INTERVAL_MS: u64 = 850;
pub const MIDNIGHT_FAST_INTERVAL_MS: u64 = 1_500;

/// Compute Ashgabat `00:00:00` release timestamp in Unix milliseconds for the earliest travel date
/// (`travel_date - advance_days` at `00:00:00+05:00`).
pub fn compute_midnight_release_ms(travel_dates: &[String], advance_days: i64) -> Option<i64> {
    let earliest = travel_dates
        .iter()
        .filter_map(|d| NaiveDate::parse_from_str(d.trim(), "%Y-%m-%d").ok())
        .min()?;
    let release_date = earliest - Duration::days(advance_days);
    let ashgabat = FixedOffset::east_opt(ASHGABAT_OFFSET_SECS)?;
    let midnight = NaiveTime::from_hms_opt(0, 0, 0)?;
    let dt = release_date
        .and_time(midnight)
        .and_local_timezone(ashgabat)
        .single()?;
    Some(dt.timestamp_millis())
}

/// Compute initial wait duration (in ms) before a task starts polling or pre-warming.
pub fn compute_trigger_wait_ms(
    trigger: &TriggerMode,
    travel_dates: &[String],
    now_unix_ms: i64,
    advance_days: i64,
) -> Option<u64> {
    match trigger {
        TriggerMode::Immediate { .. } => None,
        TriggerMode::ScheduledAt { run_at_rfc3339, .. } => {
            let target = DateTime::parse_from_rfc3339(run_at_rfc3339).ok()?;
            let delta = target.timestamp_millis() - now_unix_ms;
            if delta > 0 {
                Some(delta as u64)
            } else {
                None
            }
        }
        TriggerMode::MidnightRelease { .. } => {
            let release_ms = compute_midnight_release_ms(travel_dates, advance_days)?;
            let prewarm_at = release_ms - MIDNIGHT_PREWARM_LEAD_MS;
            let delta = prewarm_at - now_unix_ms;
            if delta > 0 {
                Some(delta as u64)
            } else {
                None
            }
        }
    }
}

/// Returns adaptive polling interval (in ms) based on trigger mode and proximity to `00:00:00`.
pub fn adaptive_poll_interval_ms(
    trigger: &TriggerMode,
    release_ms: Option<i64>,
    now_unix_ms: i64,
) -> u64 {
    match trigger {
        TriggerMode::Immediate { poll_interval_sec }
        | TriggerMode::ScheduledAt {
            poll_interval_sec, ..
        } => (*poll_interval_sec).max(1) * 1000,
        TriggerMode::MidnightRelease { .. } => {
            if let Some(target_ms) = release_ms {
                let elapsed_from_midnight = now_unix_ms - target_ms;
                if elapsed_from_midnight < -MIDNIGHT_BURST_LEAD_MS {
                    // Pre-warm window before 00:00: wake right at 00:00:00 - 300ms.
                    ((-elapsed_from_midnight - 300).max(50) as u64)
                        .min(MIDNIGHT_PREWARM_LEAD_MS as u64)
                } else if elapsed_from_midnight <= MIDNIGHT_BURST_MS {
                    // Burst window [-350ms .. +4s] around 00:00: ~850ms cadence.
                    MIDNIGHT_BURST_INTERVAL_MS
                } else {
                    MIDNIGHT_FAST_INTERVAL_MS
                }
            } else {
                MIDNIGHT_FAST_INTERVAL_MS
            }
        }
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn midnight_release_waits_until_30s_prewarm() {
        let dates = vec!["2026-12-14".to_string()];
        // Release is 2026-11-30 00:00:00+05:00; pre-warm is 23:59:30 on 2026-11-29.
        let release_ms = compute_midnight_release_ms(&dates, RAIL_RELEASE_ADVANCE_DAYS).unwrap();
        let now = release_ms - 90_000;
        let trig = TriggerMode::MidnightRelease { window_sec: 240 };
        let wait = compute_trigger_wait_ms(&trig, &dates, now, RAIL_RELEASE_ADVANCE_DAYS).unwrap();
        assert_eq!(wait, 60_000);
    }

    #[test]
    fn burst_cadence_is_850ms_within_first_4s() {
        let dates = vec!["2026-12-14".to_string()];
        let release_ms = compute_midnight_release_ms(&dates, RAIL_RELEASE_ADVANCE_DAYS).unwrap();
        let trig = TriggerMode::MidnightRelease { window_sec: 240 };
        assert_eq!(
            adaptive_poll_interval_ms(&trig, Some(release_ms), release_ms + 2_000),
            MIDNIGHT_BURST_INTERVAL_MS
        );
        assert_eq!(
            adaptive_poll_interval_ms(&trig, Some(release_ms), release_ms + 6_000),
            MIDNIGHT_FAST_INTERVAL_MS
        );
    }
}
