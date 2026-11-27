use chrono::{Datelike, NaiveDate};
use velox_domain::model::offer::TripOffer;
use velox_domain::model::passenger::Tariff;
use velox_domain::model::task::SniperTaskConfig;
use velox_domain::model::transport::TransportMode;

pub(crate) fn compute_query_counts(cfg: &SniperTaskConfig, today: NaiveDate) -> (u8, u8, u8) {
    if cfg.mode == TransportMode::Air {
        let (mut adults, mut children, mut infants) = (0_u8, 0_u8, 0_u8);
        for p in &cfg.passengers {
            let age = NaiveDate::parse_from_str(p.dob.trim(), "%Y-%m-%d")
                .ok()
                .map(|dob| {
                    let mut a = today.year() - dob.year();
                    if (today.month(), today.day()) < (dob.month(), dob.day()) {
                        a -= 1;
                    }
                    a
                });
            match age {
                Some(a) if a < 5 => infants = infants.saturating_add(1),
                Some(a) if a < 12 => children = children.saturating_add(1),
                None if p.tariff == Tariff::Child => children = children.saturating_add(1),
                _ => adults = adults.saturating_add(1),
            }
        }
        return (adults, children, infants);
    }

    let adults = cfg
        .passengers
        .iter()
        .filter(|p| p.tariff == Tariff::Adult)
        .count() as u8;
    let children = cfg
        .passengers
        .iter()
        .filter(|p| p.tariff == Tariff::Child)
        .count() as u8;
    (adults, children, 0)
}

pub(crate) fn offer_matches_filters(cfg: &SniperTaskConfig, offer: &TripOffer) -> bool {
    if !cfg.criteria.matches_offer(offer) {
        return false;
    }
    if offer.departure_time.trim().is_empty() {
        return true;
    }
    departure_within_window(cfg, &offer.departure_time)
}

pub(crate) fn departure_within_window(cfg: &SniperTaskConfig, raw_ts: &str) -> bool {
    let Some(hhmm) = extract_hhmm_from_ts(raw_ts) else {
        return true;
    };
    if let Some(min_t) = &cfg.departure_time_min {
        if hhmm.as_str() < min_t.as_str() {
            return false;
        }
    }
    if let Some(max_t) = &cfg.departure_time_max {
        if hhmm.as_str() > max_t.as_str() {
            return false;
        }
    }
    true
}

fn extract_hhmm_from_ts(raw: &str) -> Option<String> {
    let trimmed = raw.trim();
    if trimmed.len() >= 5
        && trimmed.as_bytes()[2] == b':'
        && trimmed[..2].chars().all(|c| c.is_ascii_digit())
    {
        return Some(trimmed[..5].to_string());
    }
    if let Some(rest) = trimmed
        .split('T')
        .nth(1)
        .or_else(|| trimmed.split(' ').nth(1))
    {
        if rest.len() >= 5 && rest.as_bytes()[2] == b':' {
            return Some(rest[..5].to_string());
        }
    }
    None
}
