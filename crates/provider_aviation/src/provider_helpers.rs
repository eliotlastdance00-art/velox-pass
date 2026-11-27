use std::collections::HashMap;

use chrono::NaiveDate;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, AirOfferDetails};
use velox_domain::model::transport::{Locale, ScheduleEntry, TransportMode};
use velox_domain::policy::trigger::ASHGABAT_OFFSET_SECS;

use crate::airports::AirportCatalog;
use crate::booking_mapper::wire_date_to_iso;
use crate::models::RawAvailableDate;

pub(crate) fn resolve_domestic_port(raw: &str) -> Result<String, DomainError> {
    let catalog = AirportCatalog::global();
    if let Some(a) = catalog.find_by_name_or_code(raw) {
        return Ok(a.code.clone());
    }
    let upper = raw.trim().to_uppercase();
    if upper.len() == 3 && upper.chars().all(|c| c.is_ascii_alphabetic()) {
        return Err(DomainError::InvalidForm(format!(
            "airport '{upper}' is not a supported domestic port"
        )));
    }
    Err(DomainError::InvalidForm(format!(
        "unknown domestic airport: {raw}"
    )))
}

pub(crate) fn current_ashgabat_date() -> NaiveDate {
    let now = chrono::Utc::now() + chrono::TimeDelta::seconds(ASHGABAT_OFFSET_SECS as i64);
    now.date_naive()
}

pub(crate) fn map_available_dates_to_schedules(
    map: HashMap<String, RawAvailableDate>,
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

    let mut entries: Vec<(String, ScheduleEntry)> = map
        .into_iter()
        .filter_map(|(date_str, info)| {
            let iso = wire_date_to_iso(&date_str).unwrap_or(date_str);
            let seats = info.seat.unwrap_or(0);
            if seats <= 0 {
                return None;
            }
            let price_note = info
                .price
                .map(|p| format!("{p:.0} TMT · {seats} seats"))
                .unwrap_or_else(|| format!("{seats} seats"));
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
                    summary_note: Some(price_note),
                },
            ))
        })
        .collect();

    entries.sort_by(|a, b| a.0.cmp(&b.0));
    entries.into_iter().map(|(_, e)| e).collect()
}

pub(crate) fn evaluate_uncached_air_offer(
    air: &AirOfferDetails,
    ac: &AirCriteria,
    seated: usize,
) -> Option<u64> {
    let ordered_priorities = if ac.cabin_priority.is_empty() {
        vec![
            AirCabinClass::Economy,
            AirCabinClass::Comfort,
            AirCabinClass::Business,
        ]
    } else {
        ac.cabin_priority.clone()
    };

    for wanted in ordered_priorities {
        if let Some(c) = air
            .cabins
            .iter()
            .filter(|c| {
                c.cabin == wanted
                    && c.seats_left >= seated.max(1)
                    && (!ac.require_baggage || c.baggage_kg > 0)
                    && (!ac.refundable_only || c.refundable)
            })
            .min_by_key(|c| c.price_dirham)
        {
            return Some(c.price_dirham * (seated as u64));
        }
    }
    None
}
