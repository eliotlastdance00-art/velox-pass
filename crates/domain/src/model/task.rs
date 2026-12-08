use chrono::{DateTime, NaiveDate};
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};

use crate::error::DomainError;

use super::offer::BookingCriteria;
use super::passenger::{ContactInfo, IdentityType, PassengerInput};
use super::ticket::{BankKind, BookingHold, HoldSummary};
use super::transport::{Locale, LocationId, TransportMode};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum TriggerMode {
    Immediate {
        poll_interval_sec: u64,
    },
    ScheduledAt {
        run_at_rfc3339: String,
        poll_interval_sec: u64,
    },
    MidnightRelease {
        window_sec: u64,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case")]
pub enum PaymentPolicy {
    NotifyOnly,
    ReserveOnly {
        bank: BankKind,
    },
    AutoPay {
        card_profile_id: String,
        bank: BankKind,
    },
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum TaskStatus {
    Pending,
    Running,
    BookingLocked,
    Paying,
    Completed,
    Failed,
    Cancelled,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SniperTaskConfig {
    pub mode: TransportMode,
    pub origin: LocationId,
    pub destination: LocationId,
    /// Ordered preference of `YYYY-MM-DD` travel dates (1..=7).
    pub travel_dates: Vec<String>,
    pub return_date: Option<String>,
    pub passengers: Vec<PassengerInput>,
    pub contact: ContactInfo,
    pub criteria: BookingCriteria,
    pub departure_time_min: Option<String>,
    pub departure_time_max: Option<String>,
    pub max_total_dirham: Option<u64>,
    pub trigger: TriggerMode,
    pub payment_policy: PaymentPolicy,
    pub locale: Locale,
    pub dry_run: bool,
}

impl SniperTaskConfig {
    /// Stable fingerprint of "what this task asks for", used to make task
    /// creation idempotent: a double tap must not buy two tickets.
    ///
    /// Only fields that change the purchase are included — the task name, locale
    /// and dry-run flag are *not* part of the identity.
    pub fn content_hash(&self) -> String {
        let mut hasher = Sha256::new();
        hasher.update(self.mode.as_str().as_bytes());
        hasher.update([0x1f]);
        hasher.update(self.origin.0.trim().as_bytes());
        hasher.update([0x1f]);
        hasher.update(self.destination.0.trim().as_bytes());
        for date in &self.travel_dates {
            hasher.update([0x1f]);
            hasher.update(date.trim().as_bytes());
        }
        if let Some(ret) = &self.return_date {
            hasher.update([0x1f]);
            hasher.update(ret.trim().as_bytes());
        }
        for p in &self.passengers {
            hasher.update([0x1f]);
            hasher.update(p.name.trim().to_uppercase().as_bytes());
            hasher.update([0x1e]);
            hasher.update(p.surname.trim().to_uppercase().as_bytes());
            hasher.update([0x1e]);
            hasher.update(p.identity_number.trim().as_bytes());
        }
        if let Some(max) = self.max_total_dirham {
            hasher.update([0x1f]);
            hasher.update(max.to_string().as_bytes());
        }
        hasher.update([0x1f]);
        hasher.update(format!("{:?}", self.criteria).as_bytes());
        hasher.update([0x1f]);
        hasher.update(format!("{:?}", self.payment_policy).as_bytes());
        hex::encode(hasher.finalize())
    }

    /// Validate task invariants before persisting or scheduling execution.
    pub fn validate(&self) -> Result<(), DomainError> {
        let origin = self.origin.0.trim();
        let destination = self.destination.0.trim();
        if origin.is_empty() || destination.is_empty() {
            return Err(DomainError::InvalidForm(
                "origin and destination are required".into(),
            ));
        }
        if origin == destination {
            return Err(DomainError::InvalidForm(
                "origin and destination must differ".into(),
            ));
        }
        if self.travel_dates.is_empty() || self.travel_dates.len() > 7 {
            return Err(DomainError::InvalidForm(
                "provide 1 to 7 valid travel dates".into(),
            ));
        }

        let mut earliest: Option<NaiveDate> = None;
        for raw_date in &self.travel_dates {
            let parsed = NaiveDate::parse_from_str(raw_date.trim(), "%Y-%m-%d").map_err(|_| {
                DomainError::InvalidForm(format!("invalid travel date: {raw_date}"))
            })?;
            earliest = Some(match earliest {
                Some(prev) => prev.min(parsed),
                None => parsed,
            });
        }

        if let Some(raw_ret) = self.return_date.as_deref() {
            let ret_date = NaiveDate::parse_from_str(raw_ret.trim(), "%Y-%m-%d")
                .map_err(|_| DomainError::InvalidForm(format!("invalid return date: {raw_ret}")))?;
            if let Some(first_dep) = earliest {
                if ret_date < first_dep {
                    return Err(DomainError::InvalidForm(
                        "return date cannot be before travel date".into(),
                    ));
                }
            }
        }

        if self.passengers.is_empty() {
            return Err(DomainError::InvalidForm(
                "at least one passenger is required".into(),
            ));
        }
        for p in &self.passengers {
            if p.name.trim().is_empty() || p.surname.trim().is_empty() {
                return Err(DomainError::InvalidForm(
                    "passenger name and surname are required".into(),
                ));
            }
            if NaiveDate::parse_from_str(p.dob.trim(), "%Y-%m-%d").is_err() {
                return Err(DomainError::InvalidForm(
                    "invalid passenger birth date".into(),
                ));
            }
            if p.identity_number.trim().is_empty() {
                return Err(DomainError::InvalidForm(
                    "passenger document number is required".into(),
                ));
            }
            if p.identity_type != IdentityType::BirthCertificate
                && p.identity_prefix.trim().is_empty()
            {
                return Err(DomainError::InvalidForm(
                    "passenger document series is required".into(),
                ));
            }
        }

        if self.mode == TransportMode::Air && !is_valid_email(&self.contact.email) {
            return Err(DomainError::InvalidForm(
                "valid contact email is required for air booking".into(),
            ));
        }

        if let Some(min_t) = self.departure_time_min.as_deref() {
            if !is_valid_hhmm(min_t) {
                return Err(DomainError::InvalidForm(
                    "invalid minimum departure time".into(),
                ));
            }
        }
        if let Some(max_t) = self.departure_time_max.as_deref() {
            if !is_valid_hhmm(max_t) {
                return Err(DomainError::InvalidForm(
                    "invalid maximum departure time".into(),
                ));
            }
        }
        if let (Some(min_t), Some(max_t)) = (
            self.departure_time_min.as_deref(),
            self.departure_time_max.as_deref(),
        ) {
            if min_t.trim() > max_t.trim() {
                return Err(DomainError::InvalidForm(
                    "departure time minimum exceeds maximum".into(),
                ));
            }
        }

        match &self.trigger {
            TriggerMode::ScheduledAt { run_at_rfc3339, .. } => {
                if DateTime::parse_from_rfc3339(run_at_rfc3339.trim()).is_err() {
                    return Err(DomainError::InvalidForm(
                        "invalid scheduled timestamp".into(),
                    ));
                }
            }
            TriggerMode::Immediate { .. } | TriggerMode::MidnightRelease { .. } => {}
        }

        Ok(())
    }
}

fn is_valid_hhmm(raw: &str) -> bool {
    let t = raw.trim();
    if t.len() != 5 || t.as_bytes()[2] != b':' {
        return false;
    }
    let Ok(h) = t[..2].parse::<u8>() else {
        return false;
    };
    let Ok(m) = t[3..5].parse::<u8>() else {
        return false;
    };
    h < 24 && m < 60
}

fn is_valid_email(raw: &str) -> bool {
    let trimmed = raw.trim();
    let Some((local, domain)) = trimmed.split_once('@') else {
        return false;
    };
    !local.is_empty()
        && !local.contains(char::is_whitespace)
        && domain.contains('.')
        && !domain.starts_with('.')
        && !domain.ends_with('.')
        && !domain.contains(char::is_whitespace)
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SniperTask {
    pub id: i64,
    pub name: String,
    pub status: TaskStatus,
    pub config: SniperTaskConfig,
    pub booking_hold: Option<BookingHold>,
    pub last_error: Option<String>,
    pub created_at_ts: i64,
    pub updated_at_ts: i64,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub enum TaskOutcome {
    DryRunMatched {
        offer_id: String,
        estimated_dirham: u64,
    },
    AlertMatched {
        summary: HoldSummary,
    },
    BookingLocked {
        hold: BookingHold,
    },
    Completed {
        hold: BookingHold,
    },
    AcsFallbackPending {
        bank: BankKind,
        action_url: String,
    },
    Cancelled,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LogLevel {
    Info,
    Warn,
    Error,
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::offer::RailCriteria;
    use crate::model::passenger::{Gender, Tariff};
    use crate::model::ticket::BankKind;

    fn valid_config() -> SniperTaskConfig {
        SniperTaskConfig {
            mode: TransportMode::Rail,
            origin: LocationId::new("17"),
            destination: LocationId::new("6"),
            travel_dates: vec!["2026-12-10".into()],
            return_date: None,
            passengers: vec![PassengerInput {
                name: "MERDAN".into(),
                surname: "AMANOW".into(),
                dob: "1995-05-15".into(),
                gender: Gender::Male,
                tariff: Tariff::Adult,
                identity_type: IdentityType::Passport,
                identity_prefix: "I-AS".into(),
                identity_number: "123456".into(),
                nationality: Some("TM".into()),
                passport_expiry: None,
            }],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "user@velox.tm".into(),
            },
            criteria: BookingCriteria::Rail(RailCriteria::default()),
            departure_time_min: None,
            departure_time_max: None,
            max_total_dirham: None,
            trigger: TriggerMode::Immediate {
                poll_interval_sec: 15,
            },
            payment_policy: PaymentPolicy::ReserveOnly {
                bank: BankKind::AltynAsyr,
            },
            locale: Locale::Tk,
            dry_run: true,
        }
    }

    #[test]
    fn validate_accepts_valid_config_and_birth_cert_without_series() {
        let mut cfg = valid_config();
        cfg.passengers[0].identity_type = IdentityType::BirthCertificate;
        cfg.passengers[0].identity_prefix.clear();
        assert!(cfg.validate().is_ok());
    }

    #[test]
    fn validate_rejects_same_route_empty_passengers_bad_dates_and_time_window() {
        let mut same = valid_config();
        same.destination = LocationId::new("17");
        assert!(matches!(same.validate(), Err(DomainError::InvalidForm(_))));

        let mut no_pax = valid_config();
        no_pax.passengers.clear();
        assert!(matches!(
            no_pax.validate(),
            Err(DomainError::InvalidForm(_))
        ));

        let mut bad_date = valid_config();
        bad_date.travel_dates = vec!["10.12.2026".into()];
        assert!(matches!(
            bad_date.validate(),
            Err(DomainError::InvalidForm(_))
        ));

        let mut bad_return = valid_config();
        bad_return.return_date = Some("2026-12-09".into());
        assert!(matches!(
            bad_return.validate(),
            Err(DomainError::InvalidForm(_))
        ));

        let mut bad_window = valid_config();
        bad_window.departure_time_min = Some("18:00".into());
        bad_window.departure_time_max = Some("08:00".into());
        assert!(matches!(
            bad_window.validate(),
            Err(DomainError::InvalidForm(_))
        ));

        let mut bad_sched = valid_config();
        bad_sched.trigger = TriggerMode::ScheduledAt {
            run_at_rfc3339: "not-a-timestamp".into(),
            poll_interval_sec: 10,
        };
        assert!(matches!(
            bad_sched.validate(),
            Err(DomainError::InvalidForm(_))
        ));

        let mut air_bad_email = valid_config();
        air_bad_email.mode = TransportMode::Air;
        air_bad_email.contact.email = "not-an-email".into();
        assert!(matches!(
            air_bad_email.validate(),
            Err(DomainError::InvalidForm(_))
        ));
    }
}
