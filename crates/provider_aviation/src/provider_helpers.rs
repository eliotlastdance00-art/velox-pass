use std::collections::HashMap;

use chrono::{Datelike, NaiveDate};
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, AirOfferDetails};
use velox_domain::model::transport::{
    Locale, RouteQuery, ScheduleEntry, ScheduleSource, TransportMode,
};
use velox_domain::policy::trigger::ASHGABAT_OFFSET_SECS;

use crate::airports::{Airport, AirportCatalog, AirportScope};
use crate::booking_mapper::wire_date_to_iso;
use crate::config::AviationConfig;
use crate::drct_client::DrctClient;
use crate::intl_routing::search_com_drct_schedules;
use crate::models::{
    AvailableDatesForm, RawAirport, RawAvailableDate, TM_RESIDENT_FLAG, TM_TRIP_ONE_WAY,
    TM_TRIP_ROUND_TRIP, TM_TYPE_FLIGHT_DOMESTIC, TM_TYPE_FLIGHT_EXTERNAL,
};
use crate::tm_client::TmClient;

pub(crate) async fn fetch_ports_with_fallback(
    tm: &TmClient,
    drct: &DrctClient,
    cfg: &AviationConfig,
    is_domestic: bool,
    from_port: Option<&str>,
    locale: Locale,
) -> Vec<Airport> {
    let cat = AirportCatalog::global();
    if is_domestic {
        if let Ok(raw) = tm.fetch_internal_ports(from_port, locale).await {
            return cat.merge_remote_with_scope(&raw, locale, AirportScope::Domestic);
        }
        return cat.domestic_airports().into_iter().cloned().collect();
    }
    if let Ok(raw) = tm.fetch_external_ports(from_port, locale).await {
        return cat.merge_remote_with_scope(&raw, locale, AirportScope::International);
    }
    if cfg.enable_com_fallback {
        if let Ok(drct_ports) = drct.fetch_airports(locale).await {
            let raw: Vec<RawAirport> = drct_ports
                .into_iter()
                .map(|p| RawAirport {
                    portcode: p.code,
                    portname: p.name,
                    cityname: p.city,
                    countryname: p.country,
                })
                .collect();
            return cat.merge_remote_with_scope(&raw, locale, AirportScope::International);
        }
    }
    cat.all().to_vec()
}

/// Resolve domestic OR international airport codes/localized names into a 3-letter IATA code.
pub(crate) fn resolve_port(raw: &str) -> Result<String, DomainError> {
    let catalog = AirportCatalog::global();
    if let Some(a) = catalog.find_by_name_or_code(raw) {
        return Ok(a.code.clone());
    }
    let upper = raw.trim().to_uppercase();
    if upper.len() == 3 && upper.chars().all(|c| c.is_ascii_alphabetic()) {
        return Ok(upper);
    }
    Err(DomainError::InvalidForm(format!("unknown airport: {raw}")))
}

pub(crate) fn is_domestic_route(origin_code: &str, dest_code: &str) -> bool {
    let cat = AirportCatalog::global();
    cat.is_domestic_code(origin_code) && cat.is_domestic_code(dest_code)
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
                    source: ScheduleSource::Live,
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

pub(crate) async fn execute_schedule_search(
    tm: &TmClient,
    drct: &DrctClient,
    cfg: &AviationConfig,
    query: &RouteQuery,
    locale: Locale,
) -> Result<Vec<ScheduleEntry>, DomainError> {
    let origin_code = resolve_port(&query.origin.0)?;
    let dest_code = resolve_port(&query.destination.0)?;
    let is_domestic = is_domestic_route(&origin_code, &dest_code);

    let dep_date = NaiveDate::parse_from_str(query.departure_date.trim(), "%Y-%m-%d")
        .map_err(|_| DomainError::InvalidForm("invalid departure_date".into()))?;
    let month_first = dep_date.with_day(1).unwrap_or(dep_date);
    let form = AvailableDatesForm {
        depart_port: origin_code.clone(),
        arrival_port: dest_code.clone(),
        depart_month_mm_dd_yyyy: month_first.format("%m/%d/%Y").to_string(),
        resident: TM_RESIDENT_FLAG.to_string(),
        trip_type: if query.return_date.is_some() {
            TM_TRIP_ROUND_TRIP.into()
        } else {
            TM_TRIP_ONE_WAY.into()
        },
        adult: "1".into(),
        child: "0".into(),
        infant: "0".into(),
        type_flight: if is_domestic {
            TM_TYPE_FLIGHT_DOMESTIC
        } else {
            TM_TYPE_FLIGHT_EXTERNAL
        }
        .into(),
        key: String::new(),
        captcha_api: String::new(),
    };

    match tm.fetch_available_dates(form, locale).await {
        Ok(map) => {
            let entries = map_available_dates_to_schedules(map, &origin_code, &dest_code, locale);
            if !entries.is_empty() || is_domestic || !cfg.enable_com_fallback {
                return Ok(entries);
            }
            search_com_drct_schedules(drct, &origin_code, &dest_code, locale).await
        }
        Err(err) => {
            if !is_domestic && cfg.enable_com_fallback {
                if let Ok(drct_res) =
                    search_com_drct_schedules(drct, &origin_code, &dest_code, locale).await
                {
                    if !drct_res.is_empty() {
                        return Ok(drct_res);
                    }
                }
            }
            // A login/captcha/rate failure must surface: silently returning the
            // bundled timetable is exactly what made the app look alive while it
            // was only showing static rows (#146). Only a plain transport error
            // falls back, and those rows are tagged `StaticCatalog`.
            let can_fall_back = is_domestic
                && !matches!(
                    err,
                    DomainError::SessionExpired
                        | DomainError::CaptchaRequired { .. }
                        | DomainError::InvalidCaptcha
                        | DomainError::RateLimited { .. }
                );
            if can_fall_back {
                let fallback = crate::AirTimetableCatalog::global().find_route(
                    &origin_code,
                    &dest_code,
                    Some(query.departure_date.trim()),
                    locale,
                );
                if !fallback.is_empty() {
                    return Ok(fallback);
                }
            }
            Err(err)
        }
    }
}
