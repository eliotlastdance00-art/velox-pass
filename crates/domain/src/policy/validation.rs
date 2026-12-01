use chrono::{Datelike, NaiveDate};

use crate::error::DomainError;
use crate::model::passenger::{IdentityType, PassengerInput, Tariff, PASSPORT_PREFIXES};
use crate::model::transport::TransportMode;

/// Strip `+993`, `00993`, `993`, or leading `8` (9 digits) and return 8 local digits.
pub fn normalize_turkmen_phone(raw: &str) -> Result<String, DomainError> {
    let mut digits: String = raw.chars().filter(|c| c.is_ascii_digit()).collect();
    if digits.starts_with("00993") && digits.len() > 8 {
        digits = digits[5..].to_string();
    } else if digits.starts_with("993") && digits.len() > 8 {
        digits = digits[3..].to_string();
    } else if digits.starts_with('8') && digits.len() == 9 {
        digits = digits[1..].to_string();
    }

    if digits.len() != 8 {
        return Err(DomainError::BadPhone);
    }

    let prefix = &digits[..2];
    if !matches!(
        prefix,
        "60" | "61" | "62" | "63" | "64" | "65" | "70" | "71"
    ) {
        return Err(DomainError::BadOperatorCode);
    }

    Ok(digits)
}

pub fn format_phone_display(local8: &str) -> String {
    if local8.len() == 8 {
        format!("+993 ({}) {}", &local8[..2], &local8[2..])
    } else {
        format!("+993 {local8}")
    }
}

pub fn is_valid_otp(code: &str, expected_digits: usize) -> bool {
    code.len() == expected_digits && code.chars().all(|c| c.is_ascii_digit())
}

pub fn is_valid_otp_range(code: &str, min_digits: usize, max_digits: usize) -> bool {
    let trimmed = code.trim();
    (min_digits..=max_digits).contains(&trimmed.len())
        && trimmed.chars().all(|c| c.is_ascii_digit())
}

/// Child age threshold by transport vertical (Rail: `< 10`, Air: `< 12` IATA standard).
pub fn is_child_age(
    dob_iso: &str,
    today: NaiveDate,
    mode: TransportMode,
) -> Result<bool, DomainError> {
    let dob = NaiveDate::parse_from_str(dob_iso, "%Y-%m-%d")
        .map_err(|_| DomainError::InvalidForm("invalid dob (expected YYYY-MM-DD)".into()))?;
    if dob > today {
        return Err(DomainError::InvalidForm(
            "dob cannot be in the future".into(),
        ));
    }
    let mut age = today.year() - dob.year();
    if (today.month(), today.day()) < (dob.month(), dob.day()) {
        age -= 1;
    }
    let threshold = match mode {
        TransportMode::Rail => 10,
        TransportMode::Air => 12,
    };
    Ok(age < threshold)
}

pub fn validate_passenger(
    p: &PassengerInput,
    today: NaiveDate,
    mode: TransportMode,
) -> Result<(), DomainError> {
    if p.name.trim().is_empty() || p.surname.trim().is_empty() {
        return Err(DomainError::InvalidForm(
            "name and surname are required".into(),
        ));
    }

    let child = is_child_age(&p.dob, today, mode)?;
    if p.tariff == Tariff::Adult && child {
        return Err(DomainError::InvalidForm(
            "passenger under child age limit must use child tariff".into(),
        ));
    }

    match p.identity_type {
        IdentityType::Passport => {
            if mode == TransportMode::Rail
                && !PASSPORT_PREFIXES.contains(&p.identity_prefix.as_str())
            {
                return Err(DomainError::InvalidForm("invalid passport series".into()));
            }
            if p.identity_prefix.trim().is_empty() || p.identity_number.trim().is_empty() {
                return Err(DomainError::InvalidForm(
                    "passport series and number are required".into(),
                ));
            }
            if mode == TransportMode::Rail && !is_valid_otp(&p.identity_number, 6) {
                return Err(DomainError::InvalidForm(
                    "passport number must be 6 digits".into(),
                ));
            }
        }
        IdentityType::BirthCertificate | IdentityType::MilitaryCard => {
            if p.identity_number.trim().is_empty() {
                return Err(DomainError::InvalidForm(
                    "document number is required".into(),
                ));
            }
        }
    }

    Ok(())
}

/// Validate bank card PAN (12–19 digits + Luhn checksum, rejecting all-identical digits).
pub fn is_valid_pan(raw_pan: &str) -> bool {
    let digits: Vec<u32> = raw_pan
        .chars()
        .filter(|c| c.is_ascii_digit())
        .filter_map(|c| c.to_digit(10))
        .collect();

    if !(12..=19).contains(&digits.len()) {
        return false;
    }
    if digits.iter().all(|&d| d == digits[0]) {
        return false;
    }

    let sum: u32 = digits
        .iter()
        .rev()
        .enumerate()
        .map(|(idx, &d)| {
            if idx % 2 == 1 {
                let doubled = d * 2;
                if doubled > 9 {
                    doubled - 9
                } else {
                    doubled
                }
            } else {
                d
            }
        })
        .sum();

    sum.is_multiple_of(10)
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;
    use crate::model::passenger::Gender;

    #[test]
    fn normalizes_turkmen_phone_formats() {
        assert_eq!(normalize_turkmen_phone("+99363123456").unwrap(), "63123456");
        assert_eq!(
            normalize_turkmen_phone("00993 65 11-22-33").unwrap(),
            "65112233"
        );
        assert_eq!(normalize_turkmen_phone("871000001").unwrap(), "71000001");
        assert_eq!(
            normalize_turkmen_phone("+99369123456"),
            Err(DomainError::BadOperatorCode)
        );
        assert_eq!(normalize_turkmen_phone("12345"), Err(DomainError::BadPhone));
    }

    #[test]
    fn validates_passenger_child_rule_for_rail_and_air() {
        let today = NaiveDate::from_ymd_opt(2026, 11, 23).unwrap();
        let pax_11yo = PassengerInput {
            name: "ALI".into(),
            surname: "WELIYEW".into(),
            dob: "2015-06-01".into(),
            gender: Gender::Male,
            tariff: Tariff::Adult,
            identity_type: IdentityType::Passport,
            identity_prefix: "I-AS".into(),
            identity_number: "123456".into(),
            nationality: None,
            passport_expiry: None,
        };
        // 11 years old is adult on Rail (<10), child on Air (<12).
        assert!(validate_passenger(&pax_11yo, today, TransportMode::Rail).is_ok());
        assert!(validate_passenger(&pax_11yo, today, TransportMode::Air).is_err());
    }

    #[test]
    fn validates_luhn_pan() {
        assert!(is_valid_pan("4532 0151 1283 0366"));
        assert!(!is_valid_pan("4532 0151 1283 0367"));
        assert!(!is_valid_pan("0000 0000 0000 0000"));
    }
}
