use velox_domain::model::offer::{AirCriteria, BerthPreference, BookingCriteria, RailCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};

use crate::dto_common::FfiBankKind;
use crate::dto_offers::FfiAirCabinClass;

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiGender {
    Male,
    Female,
}

impl From<FfiGender> for Gender {
    fn from(v: FfiGender) -> Self {
        match v {
            FfiGender::Male => Self::Male,
            FfiGender::Female => Self::Female,
        }
    }
}

impl From<Gender> for FfiGender {
    fn from(v: Gender) -> Self {
        match v {
            Gender::Male => Self::Male,
            Gender::Female => Self::Female,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiTariff {
    Adult,
    Child,
}

impl From<FfiTariff> for Tariff {
    fn from(v: FfiTariff) -> Self {
        match v {
            FfiTariff::Adult => Self::Adult,
            FfiTariff::Child => Self::Child,
        }
    }
}

impl From<Tariff> for FfiTariff {
    fn from(v: Tariff) -> Self {
        match v {
            Tariff::Adult => Self::Adult,
            Tariff::Child => Self::Child,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiIdentityType {
    Passport,
    BirthCertificate,
    MilitaryCard,
}

impl From<FfiIdentityType> for IdentityType {
    fn from(v: FfiIdentityType) -> Self {
        match v {
            FfiIdentityType::Passport => Self::Passport,
            FfiIdentityType::BirthCertificate => Self::BirthCertificate,
            FfiIdentityType::MilitaryCard => Self::MilitaryCard,
        }
    }
}

impl From<IdentityType> for FfiIdentityType {
    fn from(v: IdentityType) -> Self {
        match v {
            IdentityType::Passport => Self::Passport,
            IdentityType::BirthCertificate => Self::BirthCertificate,
            IdentityType::MilitaryCard => Self::MilitaryCard,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPassengerInput {
    pub name: String,
    pub surname: String,
    pub dob: String,
    pub gender: FfiGender,
    pub tariff: FfiTariff,
    pub identity_type: FfiIdentityType,
    pub identity_prefix: String,
    pub identity_number: String,
    pub nationality: Option<String>,
    pub passport_expiry: Option<String>,
}

impl From<FfiPassengerInput> for PassengerInput {
    fn from(p: FfiPassengerInput) -> Self {
        Self {
            name: p.name,
            surname: p.surname,
            dob: p.dob,
            gender: p.gender.into(),
            tariff: p.tariff.into(),
            identity_type: p.identity_type.into(),
            identity_prefix: p.identity_prefix,
            identity_number: p.identity_number,
            nationality: p.nationality,
            passport_expiry: p.passport_expiry,
        }
    }
}

impl From<PassengerInput> for FfiPassengerInput {
    fn from(p: PassengerInput) -> Self {
        Self {
            name: p.name,
            surname: p.surname,
            dob: p.dob,
            gender: p.gender.into(),
            tariff: p.tariff.into(),
            identity_type: p.identity_type.into(),
            identity_prefix: p.identity_prefix,
            identity_number: p.identity_number,
            nationality: p.nationality,
            passport_expiry: p.passport_expiry,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiContactInfo {
    pub phone_digits: String,
    pub email: String,
}

impl From<FfiContactInfo> for ContactInfo {
    fn from(c: FfiContactInfo) -> Self {
        Self {
            phone_digits: c.phone_digits,
            email: c.email,
        }
    }
}

impl From<ContactInfo> for FfiContactInfo {
    fn from(c: ContactInfo) -> Self {
        Self {
            phone_digits: c.phone_digits,
            email: c.email,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiBerthPreference {
    Any,
    LowerOnly,
    UpperOnly,
    LowerPreferred,
}

impl From<FfiBerthPreference> for BerthPreference {
    fn from(v: FfiBerthPreference) -> Self {
        match v {
            FfiBerthPreference::Any => Self::Any,
            FfiBerthPreference::LowerOnly => Self::LowerOnly,
            FfiBerthPreference::UpperOnly => Self::UpperOnly,
            FfiBerthPreference::LowerPreferred => Self::LowerPreferred,
        }
    }
}

impl From<BerthPreference> for FfiBerthPreference {
    fn from(v: BerthPreference) -> Self {
        match v {
            BerthPreference::Any => Self::Any,
            BerthPreference::LowerOnly => Self::LowerOnly,
            BerthPreference::UpperOnly => Self::UpperOnly,
            BerthPreference::LowerPreferred => Self::LowerPreferred,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRailCriteria {
    pub allowed_train_numbers: Vec<String>,
    pub wagon_type_priority: Vec<i64>,
    pub allowed_wagon_numbers: Vec<i32>,
    pub berth_preference: FfiBerthPreference,
    pub require_same_compartment: bool,
    pub prefer_middle_compartments: bool,
    pub preferred_bank: Option<FfiBankKind>,
    pub extras_minimal: bool,
}

impl From<FfiRailCriteria> for RailCriteria {
    fn from(c: FfiRailCriteria) -> Self {
        Self {
            allowed_train_numbers: c.allowed_train_numbers,
            wagon_type_priority: c.wagon_type_priority,
            allowed_wagon_numbers: c.allowed_wagon_numbers,
            berth_preference: c.berth_preference.into(),
            require_same_compartment: c.require_same_compartment,
            prefer_middle_compartments: c.prefer_middle_compartments,
            preferred_bank: c.preferred_bank.map(Into::into),
            extras_minimal: c.extras_minimal,
            ..Self::default()
        }
    }
}

impl From<RailCriteria> for FfiRailCriteria {
    fn from(c: RailCriteria) -> Self {
        Self {
            allowed_train_numbers: c.allowed_train_numbers,
            wagon_type_priority: c.wagon_type_priority,
            allowed_wagon_numbers: c.allowed_wagon_numbers,
            berth_preference: c.berth_preference.into(),
            require_same_compartment: c.require_same_compartment,
            prefer_middle_compartments: c.prefer_middle_compartments,
            preferred_bank: c.preferred_bank.map(Into::into),
            extras_minimal: c.extras_minimal,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAirCriteria {
    pub allowed_flight_numbers: Vec<String>,
    pub cabin_priority: Vec<FfiAirCabinClass>,
    pub direct_only: bool,
    pub require_baggage: bool,
    pub refundable_only: bool,
    pub preferred_bank: Option<FfiBankKind>,
    pub resident: Option<bool>,
}

impl From<FfiAirCriteria> for AirCriteria {
    fn from(c: FfiAirCriteria) -> Self {
        Self {
            allowed_flight_numbers: c.allowed_flight_numbers,
            cabin_priority: c.cabin_priority.into_iter().map(Into::into).collect(),
            direct_only: c.direct_only,
            require_baggage: c.require_baggage,
            refundable_only: c.refundable_only,
            preferred_bank: c.preferred_bank.map(Into::into),
            resident: c.resident,
        }
    }
}

impl From<AirCriteria> for FfiAirCriteria {
    fn from(c: AirCriteria) -> Self {
        Self {
            allowed_flight_numbers: c.allowed_flight_numbers,
            cabin_priority: c.cabin_priority.into_iter().map(Into::into).collect(),
            direct_only: c.direct_only,
            require_baggage: c.require_baggage,
            refundable_only: c.refundable_only,
            preferred_bank: c.preferred_bank.map(Into::into),
            resident: c.resident,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiBookingCriteria {
    Rail { criteria: FfiRailCriteria },
    Air { criteria: FfiAirCriteria },
}

impl From<FfiBookingCriteria> for BookingCriteria {
    fn from(v: FfiBookingCriteria) -> Self {
        match v {
            FfiBookingCriteria::Rail { criteria } => Self::Rail(criteria.into()),
            FfiBookingCriteria::Air { criteria } => Self::Air(criteria.into()),
        }
    }
}

impl From<BookingCriteria> for FfiBookingCriteria {
    fn from(v: BookingCriteria) -> Self {
        match v {
            BookingCriteria::Rail(c) => Self::Rail { criteria: c.into() },
            BookingCriteria::Air(c) => Self::Air { criteria: c.into() },
        }
    }
}
