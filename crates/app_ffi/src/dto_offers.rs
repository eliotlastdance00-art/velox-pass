use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirOfferDetails, OfferDetails, RailOfferDetails, TripOffer,
};
use velox_provider_railway::RailTransportMode;

use crate::dto_common::{FfiCurrency, FfiTransportMode};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiAirCabinClass {
    Economy,
    Comfort,
    Business,
}

impl From<FfiAirCabinClass> for AirCabinClass {
    fn from(v: FfiAirCabinClass) -> Self {
        match v {
            FfiAirCabinClass::Economy => Self::Economy,
            FfiAirCabinClass::Comfort => Self::Comfort,
            FfiAirCabinClass::Business => Self::Business,
        }
    }
}

impl From<AirCabinClass> for FfiAirCabinClass {
    fn from(v: AirCabinClass) -> Self {
        match v {
            AirCabinClass::Economy => Self::Economy,
            AirCabinClass::Comfort => Self::Comfort,
            AirCabinClass::Business => Self::Business,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAirCabinOption {
    pub fare_id: String,
    pub cabin: FfiAirCabinClass,
    pub price_dirham: u64,
    pub display_amount_minor: Option<u64>,
    pub seats_left: u32,
    pub baggage_kg: u16,
    pub refundable: bool,
}

impl From<AirCabinOption> for FfiAirCabinOption {
    fn from(c: AirCabinOption) -> Self {
        Self {
            fare_id: c.fare_id,
            cabin: c.cabin.into(),
            price_dirham: c.price_dirham,
            display_amount_minor: c.display_amount_minor,
            seats_left: c.seats_left as u32,
            baggage_kg: c.baggage_kg,
            refundable: c.refundable,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTripOffer {
    pub offer_id: String,
    pub mode: FfiTransportMode,
    pub service_number: String,
    pub travel_date: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub origin_label: String,
    pub destination_label: String,
    pub min_price_dirham: u64,
    pub currency: FfiCurrency,
    pub display_amount_minor: Option<u64>,
    pub available_count: u32,
    pub rail_checkout_path: Option<String>,
    pub rail_wagon_classes: Vec<String>,
    pub air_flight_id: Option<String>,
    pub air_airline_code: Option<String>,
    pub air_direct_flight: Option<bool>,
    pub air_cabins: Vec<FfiAirCabinOption>,
}

impl From<TripOffer> for FfiTripOffer {
    fn from(o: TripOffer) -> Self {
        match o.details {
            OfferDetails::Rail(RailOfferDetails {
                checkout_path,
                wagon_classes,
            }) => Self {
                offer_id: o.offer_id,
                mode: o.mode.into(),
                service_number: o.service_number,
                travel_date: o.travel_date,
                departure_time: o.departure_time,
                arrival_time: o.arrival_time,
                origin_label: o.origin_label,
                destination_label: o.destination_label,
                min_price_dirham: o.min_price_dirham,
                currency: o.currency.into(),
                display_amount_minor: o.display_amount_minor,
                available_count: o.available_count as u32,
                rail_checkout_path: Some(checkout_path),
                rail_wagon_classes: wagon_classes,
                air_flight_id: None,
                air_airline_code: None,
                air_direct_flight: None,
                air_cabins: Vec::new(),
            },
            OfferDetails::Air(AirOfferDetails {
                flight_id,
                airline_code,
                direct_flight,
                cabins,
            }) => Self {
                offer_id: o.offer_id,
                mode: o.mode.into(),
                service_number: o.service_number,
                travel_date: o.travel_date,
                departure_time: o.departure_time,
                arrival_time: o.arrival_time,
                origin_label: o.origin_label,
                destination_label: o.destination_label,
                min_price_dirham: o.min_price_dirham,
                currency: o.currency.into(),
                display_amount_minor: o.display_amount_minor,
                available_count: o.available_count as u32,
                rail_checkout_path: None,
                rail_wagon_classes: Vec::new(),
                air_flight_id: Some(flight_id),
                air_airline_code: Some(airline_code),
                air_direct_flight: Some(direct_flight),
                air_cabins: cabins.into_iter().map(FfiAirCabinOption::from).collect(),
            },
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiRailTransportMode {
    Auto,
    MobileApi,
    Web,
}

impl From<FfiRailTransportMode> for RailTransportMode {
    fn from(m: FfiRailTransportMode) -> Self {
        match m {
            FfiRailTransportMode::Auto => Self::Auto,
            FfiRailTransportMode::MobileApi => Self::MobileApi,
            FfiRailTransportMode::Web => Self::Web,
        }
    }
}

impl From<RailTransportMode> for FfiRailTransportMode {
    fn from(m: RailTransportMode) -> Self {
        match m {
            RailTransportMode::Auto => Self::Auto,
            RailTransportMode::MobileApi => Self::MobileApi,
            RailTransportMode::Web => Self::Web,
        }
    }
}
