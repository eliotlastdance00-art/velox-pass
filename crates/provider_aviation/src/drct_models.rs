use serde::{Deserialize, Serialize};
use serde_json::Value;
use velox_domain::model::money::{Currency, CurrencyRates, Money};
use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirOfferDetails, OfferDetails, TripOffer,
};
use velox_domain::model::transport::{Locale, ScheduleEntry, ScheduleSource, TransportMode};

use crate::airports::AirportCatalog;
use crate::booking_mapper::{classify_cabin, wire_date_to_iso};

#[derive(Debug, Clone, Deserialize)]
pub struct DrctAirport {
    #[serde(alias = "iata", alias = "portcode", default)]
    pub code: String,
    #[serde(alias = "title", alias = "portname", default)]
    pub name: String,
    #[serde(alias = "cityname", default)]
    pub city: String,
    #[serde(alias = "countryname", default)]
    pub country: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctCalendarEntry {
    #[serde(default)]
    pub date: String,
    #[serde(default)]
    pub price: Option<f64>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub available: Option<bool>,
    #[serde(default)]
    pub seats: Option<i64>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctOffer {
    #[serde(alias = "offer_id", default)]
    pub id: String,
    #[serde(alias = "flight_number", alias = "flightNumber", default)]
    pub flight_number: String,
    #[serde(alias = "airline", alias = "airline_code", default)]
    pub airline_code: String,
    #[serde(alias = "from", alias = "origin", default)]
    pub origin: String,
    #[serde(alias = "to", alias = "destination", default)]
    pub destination: String,
    #[serde(alias = "departure_date", alias = "dep_date", default)]
    pub departure_date: String,
    #[serde(alias = "departure_time", alias = "dep_time", default)]
    pub departure_time: String,
    #[serde(alias = "arrival_time", alias = "arr_time", default)]
    pub arrival_time: String,
    #[serde(alias = "total_price", alias = "amount", default)]
    pub price: Option<f64>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(alias = "seats_left", default)]
    pub seats: Option<usize>,
    #[serde(default)]
    pub direct: Option<bool>,
    #[serde(default)]
    pub segments: Vec<DrctSegment>,
    #[serde(alias = "fares", alias = "cabins", default)]
    pub offers: Vec<DrctFareOption>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctSegment {
    #[serde(alias = "flight_number", default)]
    pub flight_number: String,
    #[serde(alias = "from", default)]
    pub origin: String,
    #[serde(alias = "to", default)]
    pub destination: String,
    #[serde(alias = "departure_date", default)]
    pub departure_date: String,
    #[serde(alias = "departure_time", default)]
    pub departure_time: String,
    #[serde(alias = "arrival_time", default)]
    pub arrival_time: String,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctFareOption {
    #[serde(alias = "fare_id", default)]
    pub id: String,
    #[serde(alias = "cabin_class", alias = "class", default)]
    pub cabin: String,
    #[serde(alias = "amount", default)]
    pub price: f64,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(alias = "seats_left", default)]
    pub seats: Option<usize>,
    #[serde(alias = "baggage", default)]
    pub baggage_kg: Option<u16>,
    #[serde(default)]
    pub refundable: Option<bool>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctPriceInfo {
    #[serde(alias = "offer_id", default)]
    pub id: String,
    #[serde(alias = "amount", alias = "total_price", default)]
    pub price: Option<f64>,
    #[serde(default)]
    pub currency: Option<String>,
    #[serde(default)]
    pub available: Option<bool>,
}

#[derive(Debug, Clone, Serialize)]
pub struct DrctOrderPassenger {
    pub r#type: String,
    pub gender: String,
    pub first_name: String,
    pub last_name: String,
    pub birth_date: String,
    pub nationality: String,
    pub document_number: String,
    pub document_expiry: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct DrctOrderRequest {
    pub offer_id: String,
    pub email: String,
    pub phone: String,
    pub passengers: Vec<DrctOrderPassenger>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct DrctOrderResponse {
    #[serde(alias = "order_id", alias = "booking_id", default)]
    pub id: String,
    #[serde(default)]
    pub pnr: Option<String>,
    #[serde(alias = "checkout_url", alias = "redirect_url", default)]
    pub payment_url: String,
    #[serde(alias = "total", alias = "amount", default)]
    pub price: Option<f64>,
    #[serde(default)]
    pub currency: Option<String>,
}

pub fn unwrap_drct_list(val: Value) -> Vec<Value> {
    if let Value::Array(arr) = val {
        return arr;
    }
    if let Value::Object(mut obj) = val {
        for key in ["data", "offers", "flights", "results", "items", "payload"] {
            if let Some(inner) = obj.remove(key) {
                let list = unwrap_drct_list(inner);
                if !list.is_empty() {
                    return list;
                }
            }
        }
    }
    Vec::new()
}

pub fn drct_offer_to_trip_offer(
    raw: &DrctOffer,
    fallback_date: &str,
    origin_code: &str,
    dest_code: &str,
    rates: CurrencyRates,
) -> Option<TripOffer> {
    if raw.id.trim().is_empty() {
        return None;
    }
    let first_seg = raw.segments.first();
    let last_seg = raw.segments.last();

    let flight_number = if !raw.flight_number.trim().is_empty() {
        raw.flight_number.trim().to_string()
    } else if let Some(seg) = first_seg.filter(|s| !s.flight_number.trim().is_empty()) {
        seg.flight_number.trim().to_string()
    } else {
        format!("T5-{}", raw.id.trim())
    };

    let travel_date = first_seg
        .and_then(|s| wire_date_to_iso(&s.departure_date))
        .or_else(|| wire_date_to_iso(&raw.departure_date))
        .unwrap_or_else(|| fallback_date.to_string());

    let dep_time = first_seg
        .map(|s| s.departure_time.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| raw.departure_time.trim())
        .to_string();

    let arr_time = last_seg
        .map(|s| s.arrival_time.trim())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| raw.arrival_time.trim())
        .to_string();

    let origin_label = first_seg
        .map(|s| s.origin.trim().to_uppercase())
        .filter(|s| !s.is_empty())
        .or_else(|| Some(raw.origin.trim().to_uppercase()).filter(|s| !s.is_empty()))
        .unwrap_or_else(|| origin_code.to_string());

    let destination_label = last_seg
        .map(|s| s.destination.trim().to_uppercase())
        .filter(|s| !s.is_empty())
        .or_else(|| Some(raw.destination.trim().to_uppercase()).filter(|s| !s.is_empty()))
        .unwrap_or_else(|| dest_code.to_string());

    let default_curr = raw
        .currency
        .as_deref()
        .map(Currency::from_code_lossy)
        .unwrap_or(Currency::Usd);

    let cabins: Vec<AirCabinOption> = if raw.offers.is_empty() {
        let money = Money::from_major_f64(raw.price.unwrap_or(0.0), default_curr);
        vec![AirCabinOption {
            fare_id: raw.id.clone(),
            cabin: AirCabinClass::Economy,
            price_dirham: money.to_tmt_dirham(rates),
            display_amount_minor: if default_curr == Currency::Tmt {
                None
            } else {
                Some(money.minor_units)
            },
            seats_left: raw.seats.unwrap_or(4),
            baggage_kg: 20,
            refundable: false,
        }]
    } else {
        raw.offers
            .iter()
            .map(|f| {
                let curr = f
                    .currency
                    .as_deref()
                    .map(Currency::from_code_lossy)
                    .unwrap_or(default_curr);
                let money = Money::from_major_f64(f.price, curr);
                AirCabinOption {
                    fare_id: if f.id.is_empty() {
                        raw.id.clone()
                    } else {
                        f.id.clone()
                    },
                    cabin: classify_cabin(&f.cabin),
                    price_dirham: money.to_tmt_dirham(rates),
                    display_amount_minor: if curr == Currency::Tmt {
                        None
                    } else {
                        Some(money.minor_units)
                    },
                    seats_left: f.seats.unwrap_or_else(|| raw.seats.unwrap_or(4)),
                    baggage_kg: f.baggage_kg.unwrap_or(20),
                    refundable: f.refundable.unwrap_or(false),
                }
            })
            .collect()
    };

    let min_cabin = cabins
        .iter()
        .filter(|c| c.seats_left > 0 && c.price_dirham > 0)
        .min_by_key(|c| c.price_dirham)
        .or_else(|| cabins.first());

    let available_count = cabins.iter().map(|c| c.seats_left).max().unwrap_or(0);
    let direct_flight = raw.direct.unwrap_or(raw.segments.len() <= 1);
    let airline_code = if raw.airline_code.trim().is_empty() {
        "T5".to_string()
    } else {
        raw.airline_code.trim().to_uppercase()
    };

    Some(TripOffer {
        offer_id: format!("drct:{}", raw.id.trim()),
        mode: TransportMode::Air,
        service_number: flight_number,
        travel_date,
        departure_time: dep_time,
        arrival_time: arr_time,
        origin_label,
        destination_label,
        min_price_dirham: min_cabin.map(|c| c.price_dirham).unwrap_or(0),
        currency: default_curr,
        display_amount_minor: min_cabin.and_then(|c| c.display_amount_minor),
        available_count,
        details: OfferDetails::Air(AirOfferDetails {
            flight_id: raw.id.trim().to_string(),
            airline_code,
            direct_flight,
            cabins,
        }),
    })
}

pub fn drct_calendar_to_schedules(
    days: Vec<DrctCalendarEntry>,
    origin_code: &str,
    dest_code: &str,
    locale: Locale,
) -> Vec<ScheduleEntry> {
    let catalog = AirportCatalog::global();
    let origin_label = catalog
        .find_by_code(origin_code)
        .map(|a| a.localized_title(locale).to_string())
        .unwrap_or_else(|| origin_code.to_string());
    let dest_label = catalog
        .find_by_code(dest_code)
        .map(|a| a.localized_title(locale).to_string())
        .unwrap_or_else(|| dest_code.to_string());

    let mut entries: Vec<(String, ScheduleEntry)> = days
        .into_iter()
        .filter(|d| d.available.unwrap_or(true) && d.seats.unwrap_or(1) > 0)
        .filter_map(|d| {
            let iso = wire_date_to_iso(&d.date).unwrap_or(d.date);
            if iso.trim().is_empty() {
                return None;
            }
            let curr = d
                .currency
                .as_deref()
                .map(Currency::from_code_lossy)
                .unwrap_or(Currency::Usd);
            let note = d
                .price
                .map(|p| format!("{p:.0} {}", curr.code()))
                .unwrap_or_else(|| "Available".into());
            Some((
                iso.clone(),
                ScheduleEntry {
                    mode: TransportMode::Air,
                    service_number: format!("{origin_code}→{dest_code}"),
                    origin_label: origin_label.clone(),
                    destination_label: dest_label.clone(),
                    departure_time: iso.clone(),
                    arrival_time: String::new(),
                    duration_label: String::new(),
                    operating_days: vec![iso],
                    summary_note: Some(note),
                    source: ScheduleSource::Live,
                },
            ))
        })
        .collect();
    entries.sort_by(|a, b| a.0.cmp(&b.0));
    entries.into_iter().map(|(_, e)| e).collect()
}
