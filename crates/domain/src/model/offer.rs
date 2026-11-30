use serde::{Deserialize, Serialize};

use super::money::Currency;
use super::transport::TransportMode;

/// Provider-agnostic candidate trip or flight returned by `TransportProvider::search_availability`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TripOffer {
    /// Stable identifier within a single search/date pass (used for `non_matching_trips` cooldown).
    pub offer_id: String,
    pub mode: TransportMode,
    /// Train number (`"606"`) or flight number (`"T5-101"`).
    pub service_number: String,
    /// `YYYY-MM-DD`
    pub travel_date: String,
    /// `HH:MM` local departure time.
    pub departure_time: String,
    /// `HH:MM` local arrival time.
    pub arrival_time: String,
    pub origin_label: String,
    pub destination_label: String,
    /// Lowest unit price normalized to TMT dirhams (1 TMT = 100 dirham).
    pub min_price_dirham: u64,
    /// Native settlement currency (`TMT` for domestic `.tm` / `.tm` external, `USD`/`EUR`/`TRY` for `.com`/`.tr`).
    #[serde(default)]
    pub currency: Currency,
    /// Price in native `currency` minor units when non-TMT (or `None` when already in `TMT`).
    #[serde(default)]
    pub display_amount_minor: Option<u64>,
    /// Number of available seats/inventories across matching options.
    pub available_count: usize,
    /// Provider-specific details (`Rail` wagons/berths or `Air` cabin/fare options).
    pub details: OfferDetails,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "mode", rename_all = "snake_case")]
pub enum OfferDetails {
    Rail(RailOfferDetails),
    Air(AirOfferDetails),
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RailOfferDetails {
    pub checkout_path: String,
    pub wagon_classes: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AirOfferDetails {
    pub flight_id: String,
    pub airline_code: String,
    pub direct_flight: bool,
    pub cabins: Vec<AirCabinOption>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AirCabinOption {
    pub fare_id: String,
    pub cabin: AirCabinClass,
    pub price_dirham: u64,
    #[serde(default)]
    pub display_amount_minor: Option<u64>,
    pub seats_left: usize,
    pub baggage_kg: u16,
    pub refundable: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum AirCabinClass {
    #[default]
    Economy,
    Comfort,
    Business,
}

/// Provider-specific filter/allocation criteria stored on a `SniperTaskConfig`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "mode", rename_all = "snake_case")]
pub enum BookingCriteria {
    Rail(RailCriteria),
    Air(AirCriteria),
}

impl BookingCriteria {
    pub fn mode(&self) -> TransportMode {
        match self {
            Self::Rail(_) => TransportMode::Rail,
            Self::Air(_) => TransportMode::Air,
        }
    }

    pub fn matches_offer(&self, offer: &TripOffer) -> bool {
        match (self, &offer.details) {
            (Self::Rail(rc), OfferDetails::Rail(_)) => {
                rc.allowed_train_numbers.is_empty()
                    || offer.service_number.trim().is_empty()
                    || rc
                        .allowed_train_numbers
                        .iter()
                        .any(|t| t.eq_ignore_ascii_case(&offer.service_number))
            }
            (Self::Air(ac), OfferDetails::Air(air)) => {
                if !ac.allowed_flight_numbers.is_empty()
                    && !ac
                        .allowed_flight_numbers
                        .iter()
                        .any(|f| f.eq_ignore_ascii_case(&offer.service_number))
                {
                    return false;
                }
                if ac.direct_only && !air.direct_flight {
                    return false;
                }
                air.cabins.iter().any(|c| {
                    c.seats_left > 0
                        && (ac.cabin_priority.is_empty() || ac.cabin_priority.contains(&c.cabin))
                        && (!ac.require_baggage || c.baggage_kg > 0)
                        && (!ac.refundable_only || c.refundable)
                })
            }
            _ => false,
        }
    }
}

fn default_extras_minimal() -> bool {
    true
}

fn default_split_compartment_fallback() -> bool {
    true
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RailCriteria {
    pub allowed_train_numbers: Vec<String>,
    /// Priority wagon type codes (e.g. `2` = Kupe, `3` = Plaskart, `5` = VIP).
    pub wagon_type_priority: Vec<i64>,
    pub allowed_wagon_numbers: Vec<i32>,
    pub berth_preference: BerthPreference,
    pub require_same_compartment: bool,
    /// When `require_same_compartment` is `true` and no single bay can seat all passengers,
    /// fall back to closest adjacent compartments instead of failing the booking lock.
    #[serde(default = "default_split_compartment_fallback")]
    pub split_compartment_fallback: bool,
    pub prefer_middle_compartments: bool,
    #[serde(default)]
    pub preferred_bank: Option<crate::model::ticket::BankKind>,
    #[serde(default)]
    pub departure_time_min: Option<String>,
    #[serde(default)]
    pub departure_time_max: Option<String>,
    #[serde(default = "default_extras_minimal")]
    pub extras_minimal: bool,
}

impl Default for RailCriteria {
    fn default() -> Self {
        Self {
            allowed_train_numbers: Vec::new(),
            wagon_type_priority: Vec::new(),
            allowed_wagon_numbers: Vec::new(),
            berth_preference: BerthPreference::default(),
            require_same_compartment: false,
            split_compartment_fallback: true,
            prefer_middle_compartments: false,
            preferred_bank: None,
            departure_time_min: None,
            departure_time_max: None,
            extras_minimal: true,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum BerthPreference {
    #[default]
    Any,
    LowerOnly,
    UpperOnly,
    LowerPreferred,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct AirCriteria {
    pub allowed_flight_numbers: Vec<String>,
    pub cabin_priority: Vec<AirCabinClass>,
    pub direct_only: bool,
    pub require_baggage: bool,
    pub refundable_only: bool,
    #[serde(default)]
    pub preferred_bank: Option<crate::model::ticket::BankKind>,
    /// `None` / `Some(true)` uses resident flag `"1"` on `.tm`; `Some(false)` sends `"0"` for foreign non-residents.
    #[serde(default)]
    pub resident: Option<bool>,
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn air_criteria_enforces_baggage_and_refundable_flags() {
        let offer = TripOffer {
            offer_id: "f-101".into(),
            mode: TransportMode::Air,
            service_number: "T5-101".into(),
            travel_date: "2026-12-05".into(),
            departure_time: "09:00".into(),
            arrival_time: "10:00".into(),
            origin_label: "ASB".into(),
            destination_label: "KRW".into(),
            min_price_dirham: 25_000,
            currency: Currency::Tmt,
            display_amount_minor: None,
            available_count: 3,
            details: OfferDetails::Air(AirOfferDetails {
                flight_id: "f-101".into(),
                airline_code: "T5".into(),
                direct_flight: true,
                cabins: vec![AirCabinOption {
                    fare_id: "ECO-LIGHT".into(),
                    cabin: AirCabinClass::Economy,
                    price_dirham: 25_000,
                    display_amount_minor: None,
                    seats_left: 3,
                    baggage_kg: 0,
                    refundable: false,
                }],
            }),
        };

        let any_eco = BookingCriteria::Air(AirCriteria {
            cabin_priority: vec![AirCabinClass::Economy],
            ..Default::default()
        });
        assert!(any_eco.matches_offer(&offer));

        let with_baggage = BookingCriteria::Air(AirCriteria {
            cabin_priority: vec![AirCabinClass::Economy],
            require_baggage: true,
            ..Default::default()
        });
        assert!(!with_baggage.matches_offer(&offer));

        let refundable_only = BookingCriteria::Air(AirCriteria {
            refundable_only: true,
            ..Default::default()
        });
        assert!(!refundable_only.matches_offer(&offer));
    }
}
