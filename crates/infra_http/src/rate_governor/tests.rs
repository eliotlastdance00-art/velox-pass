#![allow(clippy::unwrap_used, clippy::panic)]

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

fn fast_burst_governor(cap: u32) -> RateGovernor {
    RateGovernor::with_burst_config(BurstConfig {
        cap,
        min_gap_ms: 0,
        max_gap_ms: 0,
    })
}

#[tokio::test]
async fn burst_lane_is_off_by_default_and_ignores_arming() {
    let gov = fast_burst_governor(5);
    assert!(!gov.burst_enabled());
    assert!(!gov.arm_burst_window(Duration::from_secs(30)));
    assert!(!gov.burst_status().armed);
    // Disabled: polling is exactly `Normal` pacing.
    gov.acquire_polling().await.unwrap();
    assert_eq!(gov.burst_status().used, 0);
}

#[tokio::test]
async fn a_window_issues_exactly_cap_requests_then_falls_back_to_normal() {
    let gov = fast_burst_governor(3);
    gov.set_burst_enabled(true);
    assert!(gov.arm_burst_window(Duration::from_secs(60)));

    for expected in 1..=3 {
        gov.acquire_polling().await.unwrap();
        assert_eq!(gov.burst_status().used, expected);
    }
    assert!(gov.burst_status().armed);

    // Further attempts cannot produce even one more burst request, and pacing
    // becomes the Normal ladder (which spaces subsequent calls).
    gov.acquire_polling().await.unwrap();
    assert_eq!(gov.burst_status().used, 3);
    let t0 = Instant::now();
    gov.acquire_polling().await.unwrap();
    assert!(
        t0.elapsed() >= Duration::from_millis(NORMAL_MIN_GAP_MS - 50),
        "after the cap, polling must fall back to Normal pacing: {:?}",
        t0.elapsed()
    );
    assert_eq!(gov.burst_status().used, 3);

    let status = gov.burst_status();
    assert!(!status.armed);
    assert_eq!(status.disarmed_reason, Some(BurstDisarm::Cap));
    // Normal lane counters still see every attempt.
    assert_eq!(gov.health(RequestPriority::Normal).requests, 5);
}

#[tokio::test]
async fn a_429_on_polling_disarms_the_burst_without_delaying_high() {
    let gov = fast_burst_governor(20);
    gov.set_burst_enabled(true);
    assert!(gov.arm_burst_window(Duration::from_secs(60)));
    gov.acquire_polling().await.unwrap();

    gov.record_rate_limited_for(RequestPriority::Normal, Some(40))
        .await;

    let status = gov.burst_status();
    assert!(!status.armed);
    assert_eq!(status.disarmed_reason, Some(BurstDisarm::RateLimited));

    // Checkout must stay immediate: the burst 429 is the polling lane's problem.
    let t0 = Instant::now();
    gov.acquire(RequestPriority::High).await.unwrap();
    assert!(
        t0.elapsed() < Duration::from_millis(250),
        "High lane was delayed by the burst 429: {:?}",
        t0.elapsed()
    );
}

#[tokio::test]
async fn a_successful_booking_disarms_the_burst() {
    let gov = fast_burst_governor(20);
    gov.set_burst_enabled(true);
    assert!(gov.arm_burst_window(Duration::from_secs(60)));
    gov.record_success_for(RequestPriority::High).await;
    assert_eq!(
        gov.burst_status().disarmed_reason,
        Some(BurstDisarm::Booked)
    );
    assert!(!gov.burst_status().armed);
}

#[tokio::test]
async fn a_closed_window_behaves_like_normal_pacing() {
    let gov = fast_burst_governor(20);
    gov.set_burst_enabled(true);
    gov.arm_burst_window(Duration::from_millis(1));
    tokio::time::sleep(Duration::from_millis(10)).await;

    gov.acquire_polling().await.unwrap();
    assert_eq!(gov.burst_status().used, 0, "a closed window admits nothing");
    let t0 = Instant::now();
    gov.acquire_polling().await.unwrap();
    assert!(
        t0.elapsed() >= Duration::from_millis(NORMAL_MIN_GAP_MS - 50),
        "closed window must use Normal pacing: {:?}",
        t0.elapsed()
    );
}

#[tokio::test]
async fn disabling_the_flag_kills_an_open_window() {
    let gov = fast_burst_governor(20);
    gov.set_burst_enabled(true);
    assert!(gov.arm_burst_window(Duration::from_secs(60)));
    gov.set_burst_enabled(false);
    assert_eq!(
        gov.burst_status().disarmed_reason,
        Some(BurstDisarm::Disabled)
    );
    gov.acquire_polling().await.unwrap();
    assert_eq!(gov.burst_status().used, 0);
}
