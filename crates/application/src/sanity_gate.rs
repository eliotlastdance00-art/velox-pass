use velox_domain::model::task::SniperTaskConfig;
use velox_domain::model::ticket::BookingHold;

use crate::sniper_filters::departure_within_window;

/// Why a hold was refused. Every variant carries both values so the log line can
/// explain the decision to the user instead of silently doing nothing.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum SanityViolation {
    /// Hold exists but the bank/inventory price is above the task budget.
    PriceAboveBudget { actual_dirham: u64, max_dirham: u64 },
    /// Hold exists but the travel date is not one of the requested dates.
    DateNotRequested { got: String },
    /// Hold exists but departure is outside the requested time window.
    TimeOutsideWindow {
        got: String,
        min: Option<String>,
        max: Option<String>,
    },
    /// Hold exists but the passenger list does not match the task.
    PassengerCountMismatch { expected: usize, got: usize },
}

/// Final gate between "we hold a seat" and "we spend money".
///
/// Pure, no I/O: it only answers "is this the ticket the user asked for?".
/// A refusal must release the hold (the caller does that) and is always logged,
/// so the sniper never refuses silently.
///
/// Deliberately conservative: it can only *block* a purchase, never start one.
pub fn check_hold(hold: &BookingHold, cfg: &SniperTaskConfig) -> Result<(), SanityViolation> {
    if let Some(max_dirham) = cfg.max_total_dirham {
        if hold.total_dirham > max_dirham {
            return Err(SanityViolation::PriceAboveBudget {
                actual_dirham: hold.total_dirham,
                max_dirham,
            });
        }
    }

    // The hold summary always carries the date the provider actually locked.
    let held_date = hold
        .summary
        .departure_at
        .split_whitespace()
        .next()
        .unwrap_or_default();
    if !held_date.is_empty() && !cfg.travel_dates.iter().any(|d| d == held_date) {
        return Err(SanityViolation::DateNotRequested {
            got: held_date.to_string(),
        });
    }

    if !departure_within_window(cfg, &hold.summary.departure_at) {
        return Err(SanityViolation::TimeOutsideWindow {
            got: hold.summary.departure_at.clone(),
            min: cfg.departure_time_min.clone(),
            max: cfg.departure_time_max.clone(),
        });
    }

    // Seat count is embedded in `unit_label` for both providers, e.g.
    // "Wagon 4 · Seats 12, 14" or "Economy · 2 seats". Rather than parse prose,
    // only compare when the provider gave us a trustworthy count: a summary that
    // mentions fewer seats than passengers is always wrong.
    if let Some(seats) = seats_in_label(&hold.summary.unit_label) {
        let expected = cfg.passengers.len();
        if seats < expected {
            return Err(SanityViolation::PassengerCountMismatch {
                expected,
                got: seats,
            });
        }
    }

    Ok(())
}

/// Extract a seat count from a summary label when the provider states it plainly.
///
/// Handles `"Wagon 4 · Seats 12, 14"`, `"Economy · 3 seats"` and `"2 seats"`.
/// Returns `None` when the label does not clearly state a number, in which case
/// the check is skipped rather than guessed.
fn seats_in_label(label: &str) -> Option<usize> {
    let lower = label.to_lowercase();
    let needle = ["seat", "мест", "orun"]
        .iter()
        .find(|n| lower.contains(**n))?;
    let idx = lower.find(needle)?;
    // Numbers *before* the keyword: "Seats 12, 14" / "3 seats" / "2 мест".
    let before: Vec<usize> = lower[..idx]
        .split(|c: char| !c.is_ascii_digit())
        .filter(|s| !s.is_empty())
        .filter_map(|s| s.parse::<usize>().ok())
        .collect();
    let after: Vec<usize> = lower[idx + needle.len()..]
        .split(|c: char| !c.is_ascii_digit())
        .filter(|s| !s.is_empty())
        .filter_map(|s| s.parse::<usize>().ok())
        .collect();
    // "Seats 12, 14" -> numbers after the keyword; "3 seats" -> before.
    if !after.is_empty() {
        Some(after.len())
    } else if let Some(&n) = before.first() {
        Some(n)
    } else {
        None
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;

    fn cfg() -> SniperTaskConfig {
        use velox_domain::model::offer::{BookingCriteria, RailCriteria};
        use velox_domain::model::passenger::{
            ContactInfo, Gender, IdentityType, PassengerInput, Tariff,
        };
        use velox_domain::model::task::{PaymentPolicy, TriggerMode};
        use velox_domain::model::ticket::BankKind;
        use velox_domain::model::transport::{Locale, LocationId, TransportMode};

        SniperTaskConfig {
            mode: TransportMode::Rail,
            origin: LocationId::new("1"),
            destination: LocationId::new("2"),
            travel_dates: vec!["2026-12-01".into()],
            return_date: None,
            passengers: vec![PassengerInput {
                name: "ALI".into(),
                surname: "WELIYEW".into(),
                dob: "1994-05-10".into(),
                gender: Gender::Male,
                tariff: Tariff::Adult,
                identity_type: IdentityType::Passport,
                identity_prefix: "I-AS".into(),
                identity_number: "123456".into(),
                nationality: None,
                passport_expiry: None,
            }],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            criteria: BookingCriteria::Rail(RailCriteria::default()),
            departure_time_min: None,
            departure_time_max: None,
            max_total_dirham: Some(10_000),
            trigger: TriggerMode::Immediate {
                poll_interval_sec: 5,
            },
            payment_policy: PaymentPolicy::AutoPay {
                card_profile_id: "card-1".into(),
                bank: BankKind::AltynAsyr,
            },
            locale: Locale::Tk,
            dry_run: false,
        }
    }

    fn hold(date: &str, time_and_price: (&str, u64), label: &str) -> BookingHold {
        use velox_domain::model::money::Currency;
        use velox_domain::model::ticket::BankKind;
        use velox_domain::model::transport::TransportMode;

        BookingHold {
            hold_id: "h-1".into(),
            checkout_url: "https://railway.gov.tm/pay".into(),
            bank: BankKind::AltynAsyr,
            md_order: Some("md-1".into()),
            total_dirham: time_and_price.1,
            currency: Currency::Tmt,
            display_amount_minor: None,
            expires_at_unix: None,
            summary: velox_domain::model::ticket::HoldSummary {
                mode: TransportMode::Rail,
                service_number: "606".into(),
                origin: "ASB".into(),
                destination: "MYP".into(),
                departure_at: format!("{date} {}", time_and_price.0),
                arrival_at: format!("{date} 18:00"),
                unit_label: label.into(),
                total_dirham: time_and_price.1,
                currency: Currency::Tmt,
                display_amount_minor: None,
                pnr_or_booking_code: None,
            },
        }
    }

    #[test]
    fn a_matching_hold_passes() {
        let h = hold("2026-12-01", ("08:00", 4_000), "Wagon 4 · Seats 12");
        assert_eq!(check_hold(&h, &cfg()), Ok(()));
    }

    #[test]
    fn over_budget_is_refused_with_both_values() {
        let h = hold("2026-12-01", ("08:00", 12_500), "Wagon 4 · Seats 12");
        assert_eq!(
            check_hold(&h, &cfg()),
            Err(SanityViolation::PriceAboveBudget {
                actual_dirham: 12_500,
                max_dirham: 10_000,
            })
        );
    }

    #[test]
    fn a_date_the_user_never_asked_for_is_refused() {
        let h = hold("2026-12-05", ("08:00", 4_000), "Wagon 4 · Seats 12");
        assert_eq!(
            check_hold(&h, &cfg()),
            Err(SanityViolation::DateNotRequested {
                got: "2026-12-05".into(),
            })
        );
    }

    #[test]
    fn a_departure_outside_the_window_is_refused() {
        let mut c = cfg();
        c.departure_time_min = Some("07:00".into());
        c.departure_time_max = Some("09:00".into());
        let h = hold("2026-12-01", ("23:30", 4_000), "Wagon 4 · Seats 12");
        assert!(matches!(
            check_hold(&h, &c),
            Err(SanityViolation::TimeOutsideWindow { .. })
        ));
    }

    #[test]
    fn fewer_seats_than_passengers_is_refused_and_unknown_labels_are_skipped() {
        let mut c = cfg();
        c.passengers.push(c.passengers[0].clone());
        let too_few = hold("2026-12-01", ("08:00", 4_000), "Economy · 1 seat");
        assert_eq!(
            check_hold(&too_few, &c),
            Err(SanityViolation::PassengerCountMismatch {
                expected: 2,
                got: 1,
            })
        );

        let unlabelled = hold("2026-12-01", ("08:00", 4_000), "Economy · PNR AB12CD");
        assert_eq!(check_hold(&unlabelled, &c), Ok(()));
    }

    #[test]
    fn seat_parsing_understands_the_shipped_labels() {
        assert_eq!(seats_in_label("Wagon 4 · Seats 12, 14"), Some(2));
        assert_eq!(seats_in_label("Economy · 3 seats"), Some(3));
        assert_eq!(seats_in_label("Economy · PNR AB12CD"), None);
    }
}
