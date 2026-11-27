use serde::{Deserialize, Serialize};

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
    /// Lowest unit price in dirhams / tenne (1 TMT = 100 dirham).
    pub min_price_dirham: u64,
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
                if !rc.allowed_train_numbers.is_empty()
                    && !rc
                        .allowed_train_numbers
                        .iter()
                        .any(|t| t.eq_ignore_ascii_case(&offer.service_number))
                {
                    return false;
                }
                true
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
                if !ac.cabin_priority.is_empty()
                    && !air
                        .cabins
                        .iter()
                        .any(|c| c.seats_left > 0 && ac.cabin_priority.contains(&c.cabin))
                {
                    return false;
                }
                true
            }
            _ => false,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct RailCriteria {
    pub allowed_train_numbers: Vec<String>,
    /// Priority wagon type codes (e.g. `2` = Kupe, `3` = Plaskart, `5` = VIP).
    pub wagon_type_priority: Vec<i64>,
    pub allowed_wagon_numbers: Vec<i32>,
    pub berth_preference: BerthPreference,
    pub require_same_compartment: bool,
    pub prefer_middle_compartments: bool,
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
}
