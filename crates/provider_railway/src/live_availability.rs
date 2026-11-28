use std::collections::{BTreeMap, HashSet};

use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_infra_http::RequestPriority;

use crate::booking_helpers::interleave_trip_options;
use crate::client::RailwayClient;
use crate::mobile_client::RailwayMobileClient;
use crate::models::{BookingExtras, TripOption};
use crate::rsc_parser::{calculate_leg_total, parse_search_trips};

const MAX_LIVE_AVAILABILITY_PROBES: usize = 12;

#[derive(Debug, Clone, PartialEq)]
pub struct RailWagonAvailability {
    pub wagon_type_id: u64,
    pub wagon_type_title: String,
    pub available_seats: u32,
    pub lower_seats: u32,
    pub upper_seats: u32,
    pub price_tmt: f64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct RailLiveTripAvailability {
    pub trip_id: u64,
    pub train_run_number: String,
    pub source: String,
    pub destination: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub travel_time_min: u32,
    pub distance_km: u32,
    pub wagon_classes: Vec<RailWagonAvailability>,
}

pub async fn check_rail_live_availability(
    client: &RailwayClient,
    source_id: u64,
    destination_id: u64,
    date: &str,
    locale: Locale,
) -> Result<Vec<RailLiveTripAvailability>, DomainError> {
    let path = format!(
        "/booking?source={source_id}&destination={destination_id}&date={date}&adult=1&child=0"
    );
    let url = client.localized_url(locale, &path);
    let (final_url, body) = client.get_text(&url, RequestPriority::Normal, true).await?;
    let options = parse_search_trips(&final_url, &body)?;

    let mut seen = HashSet::new();
    let deduped: Vec<TripOption> = options
        .into_iter()
        .filter(|o| seen.insert((o.trip_id, o.wagon_type_id)))
        .collect();

    let mut probes = interleave_trip_options(deduped);
    probes.truncate(MAX_LIVE_AVAILABILITY_PROBES);
    if probes.is_empty() {
        return Ok(Vec::new());
    }

    let mut trips_map: BTreeMap<u64, RailLiveTripAvailability> = BTreeMap::new();
    let mut first_err: Option<DomainError> = None;

    for opt in probes {
        if trips_map.get(&opt.trip_id).is_some_and(|existing| {
            existing
                .wagon_classes
                .iter()
                .any(|w| w.wagon_type_id == opt.wagon_type_id)
        }) {
            continue;
        }
        let checkout = match client.fetch_checkout(&opt.checkout_path, locale).await {
            Ok(c) => c,
            Err(err @ DomainError::RateLimited { .. }) => {
                if trips_map.is_empty() {
                    return Err(err);
                }
                first_err = Some(err);
                break;
            }
            Err(e) => {
                if first_err.is_none() {
                    first_err = Some(e);
                }
                continue;
            }
        };

        let Some(leg) = checkout
            .legs
            .iter()
            .find(|l| l.key == "outbound")
            .or_else(|| checkout.legs.first())
        else {
            continue;
        };
        let Some(journey) = leg.trip.journeys.first() else {
            continue;
        };

        let wt_id = leg
            .wagon_type_id
            .or_else(|| leg.pricing.as_ref().map(|p| p.wagon_type_id))
            .or_else(|| journey.train_wagons.first().map(|w| w.wagon_type_id))
            .unwrap_or(opt.wagon_type_id);

        let wt_title = leg
            .pricing
            .as_ref()
            .map(|p| p.wagon_type_name.clone())
            .filter(|s| !s.is_empty())
            .or_else(|| {
                journey
                    .train_wagons
                    .iter()
                    .find(|w| w.wagon_type_id == wt_id)
                    .map(|w| w.wagon_type_title.clone())
            })
            .unwrap_or_else(|| format!("#{wt_id}"));

        let price_tmt = leg
            .pricing
            .as_ref()
            .map(|p| {
                let minimal = calculate_leg_total(p, &BookingExtras::minimal(wt_id));
                if minimal > 0.0 {
                    minimal
                } else {
                    p.grand_total
                }
            })
            .unwrap_or(0.0);

        let mut available_seats: u32 = 0;
        let mut lower_seats: u32 = 0;
        let mut upper_seats: u32 = 0;
        for wagon in journey
            .train_wagons
            .iter()
            .filter(|w| w.wagon_type_id == wt_id || journey.train_wagons.len() == 1)
        {
            for seat in wagon.seats.iter().filter(|s| s.available) {
                available_seats = available_seats.saturating_add(1);
                if seat.tier() == 1 {
                    lower_seats = lower_seats.saturating_add(1);
                } else {
                    upper_seats = upper_seats.saturating_add(1);
                }
            }
        }

        let entry = trips_map
            .entry(opt.trip_id)
            .or_insert_with(|| RailLiveTripAvailability {
                trip_id: opt.trip_id,
                train_run_number: journey.train_run_number.clone(),
                source: journey.source.clone(),
                destination: journey.destination.clone(),
                departure_time: journey.departure_time.clone(),
                arrival_time: journey.arrival_time.clone(),
                travel_time_min: journey.travel_time,
                distance_km: journey.distance,
                wagon_classes: Vec::new(),
            });

        if !entry.wagon_classes.iter().any(|w| w.wagon_type_id == wt_id) {
            entry.wagon_classes.push(RailWagonAvailability {
                wagon_type_id: wt_id,
                wagon_type_title: wt_title,
                available_seats,
                lower_seats,
                upper_seats,
                price_tmt,
            });
        }
    }

    if trips_map.is_empty() {
        if let Some(err) = first_err {
            return Err(err);
        }
    }

    let mut list: Vec<RailLiveTripAvailability> = trips_map.into_values().collect();
    sort_live_availability(&mut list);
    Ok(list)
}

pub async fn check_mobile_live_availability(
    mobile: &RailwayMobileClient,
    source_id: u64,
    destination_id: u64,
    date: &str,
    locale: Locale,
) -> Result<Vec<RailLiveTripAvailability>, DomainError> {
    let trips_data = mobile
        .search_trips(source_id, destination_id, date, 1, locale)
        .await?;
    if trips_data.trips.is_empty() {
        return Ok(Vec::new());
    }

    let mut out = Vec::new();
    let mut first_err: Option<DomainError> = None;
    for summary in trips_data
        .trips
        .into_iter()
        .filter(|s| s.wagon_types.iter().any(|w| w.has_seats))
        .take(MAX_LIVE_AVAILABILITY_PROBES)
    {
        let trip = match mobile
            .fetch_trip_detail(summary.id, 1, 0, None, locale)
            .await
        {
            Ok(t) => t,
            Err(err @ DomainError::RateLimited { .. }) => {
                if out.is_empty() {
                    return Err(err);
                }
                first_err = Some(err);
                break;
            }
            Err(e) => {
                if first_err.is_none() {
                    first_err = Some(e);
                }
                continue;
            }
        };

        let Some(journey) = trip.journeys.first() else {
            continue;
        };

        let mut classes: Vec<RailWagonAvailability> = Vec::new();
        for wt in &summary.wagon_types {
            let mut available_seats = 0u32;
            let mut lower_seats = 0u32;
            let mut upper_seats = 0u32;
            for wagon in journey
                .train_wagons
                .iter()
                .filter(|w| w.wagon_type_id == wt.wagon_type_id)
            {
                for seat in wagon.seats.iter().filter(|s| s.available) {
                    available_seats = available_seats.saturating_add(1);
                    if seat.tier() == 1 {
                        lower_seats = lower_seats.saturating_add(1);
                    } else {
                        upper_seats = upper_seats.saturating_add(1);
                    }
                }
            }
            if available_seats > 0 || wt.has_seats {
                let title = if wt.wagon_type_title.trim().is_empty() {
                    format!("#{}", wt.wagon_type_id)
                } else {
                    wt.wagon_type_title.clone()
                };
                classes.push(RailWagonAvailability {
                    wagon_type_id: wt.wagon_type_id,
                    wagon_type_title: title,
                    available_seats,
                    lower_seats,
                    upper_seats,
                    price_tmt: wt.price,
                });
            }
        }

        if classes.is_empty() {
            continue;
        }
        out.push(RailLiveTripAvailability {
            trip_id: summary.id,
            train_run_number: journey.train_run_number.clone(),
            source: journey.source.clone(),
            destination: journey.destination.clone(),
            departure_time: journey.departure_time.clone(),
            arrival_time: journey.arrival_time.clone(),
            travel_time_min: journey.travel_time,
            distance_km: journey.distance,
            wagon_classes: classes,
        });
    }

    if out.is_empty() {
        if let Some(err) = first_err {
            return Err(err);
        }
    }
    sort_live_availability(&mut out);
    Ok(out)
}

fn sort_live_availability(list: &mut [RailLiveTripAvailability]) {
    for trip in list.iter_mut() {
        trip.wagon_classes.sort_by(|a, b| {
            a.price_tmt
                .total_cmp(&b.price_tmt)
                .then_with(|| a.wagon_type_id.cmp(&b.wagon_type_id))
        });
    }
    list.sort_by(|a, b| a.departure_time.cmp(&b.departure_time));
}
