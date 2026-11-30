use chrono::{Datelike, NaiveDate};
use velox_domain::model::offer::TripOffer;
use velox_domain::model::passenger::Tariff;
use velox_domain::model::task::SniperTaskConfig;
use velox_domain::model::transport::TransportMode;

pub(crate) fn compute_query_counts(cfg: &SniperTaskConfig, today: NaiveDate) -> (u8, u8, u8) {
    if cfg.mode == TransportMode::Air {
        let (mut adults, mut children, mut raw_infants) = (0_u8, 0_u8, 0_u8);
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
                Some(a) if a < 5 => raw_infants = raw_infants.saturating_add(1),
                Some(a) if a < 12 => children = children.saturating_add(1),
                None if p.tariff == Tariff::Child => children = children.saturating_add(1),
                _ => adults = adults.saturating_add(1),
            }
        }
        let infants = raw_infants.min(adults);
        let overflow_children = raw_infants.saturating_sub(infants);
        return (adults, children.saturating_add(overflow_children), infants);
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

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;
    use velox_domain::model::offer::{AirCriteria, BookingCriteria};
    use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput};
    use velox_domain::model::task::{PaymentPolicy, TriggerMode};
    use velox_domain::model::ticket::BankKind;
    use velox_domain::model::transport::{Locale, LocationId};

    #[test]
    fn air_query_counts_cap_lap_infants_at_one_per_adult() {
        let today = NaiveDate::from_ymd_opt(2026, 11, 23).unwrap();
        let adult = PassengerInput {
            name: "A".into(),
            surname: "B".into(),
            dob: "1990-01-01".into(),
            gender: Gender::Male,
            tariff: Tariff::Adult,
            identity_type: IdentityType::Passport,
            identity_prefix: "I-AS".into(),
            identity_number: "123456".into(),
            nationality: None,
            passport_expiry: None,
        };
        let mut inf1 = adult.clone();
        inf1.dob = "2024-01-01".into();
        let mut inf2 = adult.clone();
        inf2.dob = "2025-01-01".into();
        let cfg = SniperTaskConfig {
            mode: TransportMode::Air,
            origin: LocationId::new("ASB"),
            destination: LocationId::new("KRW"),
            travel_dates: vec!["2026-12-01".into()],
            return_date: None,
            passengers: vec![adult, inf1, inf2],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "a@b.tm".into(),
            },
            criteria: BookingCriteria::Air(AirCriteria::default()),
            departure_time_min: None,
            departure_time_max: None,
            max_total_dirham: None,
            trigger: TriggerMode::Immediate {
                poll_interval_sec: 10,
            },
            payment_policy: PaymentPolicy::NotifyOnly,
            locale: Locale::Tk,
            dry_run: true,
        };
        assert_eq!(compute_query_counts(&cfg, today), (1, 1, 1));
    }
}
