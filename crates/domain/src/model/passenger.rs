use serde::{Deserialize, Serialize};

pub const PASSPORT_PREFIXES: &[&str] = &[
    "I-AS", "II-AS", "I-AK", "II-AK", "I-AH", "II-AH", "I-BN", "II-BN", "I-DZ", "II-DZ", "I-LB",
    "II-LB", "I-MR", "II-MR",
];

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Gender {
    #[default]
    Male,
    Female,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Tariff {
    #[default]
    Adult,
    Child,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum IdentityType {
    #[default]
    Passport,
    BirthCertificate,
    MilitaryCard,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct PassengerInput {
    pub name: String,
    pub surname: String,
    /// `YYYY-MM-DD`
    pub dob: String,
    pub gender: Gender,
    pub tariff: Tariff,
    pub identity_type: IdentityType,
    pub identity_prefix: String,
    pub identity_number: String,
    #[serde(default)]
    pub nationality: Option<String>,
    /// `YYYY-MM-DD` (used for international Aviation bookings).
    #[serde(default)]
    pub passport_expiry: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ContactInfo {
    /// 8 local Turkmen digits (e.g. `63123456`).
    pub phone_digits: String,
    pub email: String,
}
