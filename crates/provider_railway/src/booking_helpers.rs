use std::collections::HashMap;

use chrono::{NaiveDate, Utc};
use velox_domain::model::offer::RailCriteria;
use velox_domain::model::ticket::{HoldSummary, TicketPass};
use velox_domain::model::transport::{AvailabilityQuery, RouteQuery, ScheduleEntry, TransportMode};

use crate::models::{BookingExtras, BookingRecord, CheckoutLeg, TripOption};
use crate::rsc_parser::{calculate_leg_total, tmt_to_dirham};
use crate::schedule::ScheduleRoute;
use crate::seat_allocator::LegAllocation;

const RAIL_HOLD_TTL_SECS: i64 = 900;

/// Group `TripOption` rows by `trip_id` and interleave across trains so multiple trains
/// get fair representation when exploring or probing offers.
pub fn interleave_trip_options(options: Vec<TripOption>) -> Vec<TripOption> {
    let mut order: Vec<u64> = Vec::new();
    let mut by_trip: HashMap<u64, Vec<TripOption>> = HashMap::new();
    for opt in options {
        if !by_trip.contains_key(&opt.trip_id) {
            order.push(opt.trip_id);
        }
        by_trip.entry(opt.trip_id).or_default().push(opt);
    }
    let mut out = Vec::new();
    loop {
        let mut progressed = false;
        for tid in &order {
            if let Some(bucket) = by_trip.get_mut(tid) {
                if !bucket.is_empty() {
                    out.push(bucket.remove(0));
                    progressed = true;
                }
            }
        }
        if !progressed {
            break;
        }
    }
    out
}

pub(crate) fn wagon_type_label(wagon_type_id: u64) -> &'static str {
    match wagon_type_id {
        1 => "Umumy",
        2 => "Kupe",
        3 => "Plaskart",
        4 => "SW",
        5 => "VIP",
        6 => "Oturgyçly",
        _ => "Wagon",
    }
}

pub(crate) fn leg_price_dirham(
    leg: &CheckoutLeg,
    wagon_type_id: u64,
    extras_minimal: bool,
) -> Option<u64> {
    let pricing = leg.pricing.as_ref()?;
    let extras = if extras_minimal {
        BookingExtras::minimal(wagon_type_id)
    } else {
        BookingExtras::standard(wagon_type_id)
    };
    let calculated = calculate_leg_total(pricing, &extras);
    let tmt = if calculated > 0.0 {
        calculated
    } else {
        pricing.grand_total
    };
    Some(tmt_to_dirham(tmt))
}

pub(crate) fn inbound_criteria(rc: &RailCriteria) -> RailCriteria {
    let mut out = rc.clone();
    out.allowed_train_numbers.clear();
    out.departure_time_min = None;
    out.departure_time_max = None;
    out
}

pub(crate) fn booking_extras_for(rc: &RailCriteria, wagon_type_id: u64) -> BookingExtras {
    if rc.extras_minimal {
        BookingExtras::minimal(wagon_type_id)
    } else {
        BookingExtras::standard(wagon_type_id)
    }
}

pub(crate) fn train_number_matches(allowed_list: &[String], actual_run: &str) -> bool {
    if allowed_list.is_empty() {
        return true;
    }
    let actual = actual_run.trim();
    if actual.is_empty() {
        return false;
    }
    allowed_list.iter().any(|allowed| {
        let a = allowed.trim();
        !a.is_empty()
            && (actual.eq_ignore_ascii_case(a)
                || actual.trim_start_matches('0') == a.trim_start_matches('0'))
    })
}

pub(crate) fn leg_matches_rail_criteria(leg: &CheckoutLeg, rc: &RailCriteria) -> bool {
    if leg.trip.journeys.is_empty() {
        return false;
    }
    leg.trip.journeys.iter().any(|j| {
        if !train_number_matches(&rc.allowed_train_numbers, &j.train_run_number) {
            return false;
        }
        let hhmm = extract_hhmm(&j.departure_time);
        if hhmm != "--:--" {
            if let Some(ref min_t) = rc.departure_time_min {
                if !min_t.trim().is_empty() && hhmm.as_str() < min_t.trim() {
                    return false;
                }
            }
            if let Some(ref max_t) = rc.departure_time_max {
                if !max_t.trim().is_empty() && hhmm.as_str() > max_t.trim() {
                    return false;
                }
            }
        }
        true
    })
}

pub(crate) fn parse_wagon_type_from_offer_id(offer_id: &str) -> u64 {
    offer_id
        .split(':')
        .nth(1)
        .and_then(|s| s.parse::<u64>().ok())
        .unwrap_or(0)
}

pub(crate) fn extract_hhmm(iso_ts: &str) -> String {
    iso_ts
        .split('T')
        .nth(1)
        .and_then(|rest| rest.get(..5))
        .unwrap_or("--:--")
        .to_string()
}

pub(crate) fn build_rail_hold_summary(
    outbound_leg: &CheckoutLeg,
    allocation: &LegAllocation,
    total_dirham: u64,
) -> HoldSummary {
    let journey_id = allocation.journey_selections.first().map(|j| j.id);
    let journey = journey_id
        .and_then(|jid| outbound_leg.trip.journeys.iter().find(|j| j.id == jid))
        .or_else(|| outbound_leg.trip.journeys.first());

    let primary_wagon_id = allocation.chosen_seats.first().map(|s| s.train_wagon_id);
    let wagon = journey.and_then(|j| {
        primary_wagon_id
            .and_then(|wid| j.train_wagons.iter().find(|w| w.id == wid))
            .or_else(|| j.train_wagons.first())
    });

    let seat_list: Vec<&str> = allocation
        .chosen_seats
        .iter()
        .map(|s| s.seat_label.as_str())
        .collect();
    let wagon_num = allocation
        .chosen_seats
        .first()
        .map(|s| s.wagon_number.to_string())
        .or_else(|| wagon.map(|w| w.number.to_string()))
        .unwrap_or_else(|| "?".into());

    HoldSummary {
        mode: TransportMode::Rail,
        service_number: journey
            .map(|j| j.train_run_number.clone())
            .unwrap_or_default(),
        origin: journey.map(|j| j.source.clone()).unwrap_or_default(),
        destination: journey.map(|j| j.destination.clone()).unwrap_or_default(),
        departure_at: journey
            .map(|j| j.departure_time.clone())
            .unwrap_or_default(),
        arrival_at: journey.map(|j| j.arrival_time.clone()).unwrap_or_default(),
        unit_label: format!("Wagon {} · Seats {}", wagon_num, seat_list.join(", ")),
        total_dirham,
        currency: Default::default(),
        display_amount_minor: None,
        pnr_or_booking_code: None,
    }
}

pub(crate) fn map_trip_options_to_offers(
    parsed: Vec<TripOption>,
    source_id: u64,
    destination_id: u64,
    origin_fallback: &str,
    dest_fallback: &str,
    locale: velox_domain::model::transport::Locale,
) -> Vec<velox_domain::model::offer::TripOffer> {
    use velox_domain::model::offer::{OfferDetails, RailOfferDetails, TripOffer};

    let catalog = crate::stations::StationCatalog::global();
    let src_label = catalog
        .find_by_id(source_id)
        .map(|s| s.localized_title(locale).to_string())
        .unwrap_or_else(|| origin_fallback.to_string());
    let dst_label = catalog
        .find_by_id(destination_id)
        .map(|s| s.localized_title(locale).to_string())
        .unwrap_or_else(|| dest_fallback.to_string());

    interleave_trip_options(parsed)
        .into_iter()
        .map(|opt| TripOffer {
            offer_id: format!("{}:{}", opt.trip_id, opt.wagon_type_id),
            mode: TransportMode::Rail,
            service_number: String::new(),
            travel_date: opt.date,
            departure_time: String::new(),
            arrival_time: String::new(),
            origin_label: src_label.clone(),
            destination_label: dst_label.clone(),
            min_price_dirham: 0,
            currency: Default::default(),
            display_amount_minor: None,
            available_count: 1,
            details: OfferDetails::Rail(RailOfferDetails {
                checkout_path: opt.checkout_path,
                wagon_classes: vec![wagon_type_label(opt.wagon_type_id).to_string()],
            }),
        })
        .collect()
}

pub(crate) fn build_hold_from_form_url(
    form_url: String,
    offer_id: &str,
    bank: velox_domain::model::ticket::BankKind,
    outbound_leg: &CheckoutLeg,
    out_alloc: &LegAllocation,
    total_dirham: u64,
) -> velox_domain::model::ticket::BookingHold {
    let md_order = url::Url::parse(&form_url).ok().and_then(|u| {
        u.query_pairs()
            .find(|(k, _)| k == "mdOrder")
            .map(|(_, v)| v.to_string())
    });
    let summary = build_rail_hold_summary(outbound_leg, out_alloc, total_dirham);
    let hold_id = md_order
        .clone()
        .unwrap_or_else(|| format!("rail-{offer_id}"));
    velox_domain::model::ticket::BookingHold {
        hold_id,
        checkout_url: form_url,
        bank,
        md_order,
        total_dirham,
        currency: Default::default(),
        display_amount_minor: None,
        expires_at_unix: Some(Utc::now().timestamp() + RAIL_HOLD_TTL_SECS),
        summary,
    }
}

pub fn is_purchased_booking(rec: &BookingRecord) -> bool {
    if rec.tickets.is_empty() {
        return false;
    }
    let has_valid_payment = rec
        .payments
        .iter()
        .any(|p| p.amount.is_none_or(|a| a > 0.0));
    let has_issued_artifacts = rec.tickets.iter().any(|t| {
        t.pdf_url.as_deref().is_some_and(|s| !s.trim().is_empty())
            || t.qr_code.as_deref().is_some_and(|s| !s.trim().is_empty())
    });
    has_valid_payment || has_issued_artifacts
}

pub fn map_records_to_passes(records: Vec<BookingRecord>) -> Vec<TicketPass> {
    let mut passes = Vec::new();
    for rec in records.into_iter().filter(is_purchased_booking) {
        let total_dirham = tmt_to_dirham(rec.total_price);
        for ticket in rec.tickets {
            let full_name = format!(
                "{} {}",
                ticket.passenger.name.as_deref().unwrap_or(""),
                ticket.passenger.surname.as_deref().unwrap_or("")
            )
            .trim()
            .to_string();
            let pdf_url = ticket.pdf_url.clone().filter(|s| !s.trim().is_empty());
            for pnr in ticket.pnrs {
                let wagon_str = match &pnr.wagon_number {
                    serde_json::Value::String(s) => s.clone(),
                    serde_json::Value::Number(n) => n.to_string(),
                    _ => String::new(),
                };
                passes.push(TicketPass {
                    ticket_id: pnr.id.to_string(),
                    booking_reference: rec.booking_number.clone(),
                    mode: TransportMode::Rail,
                    service_number: pnr.train_run_number.clone(),
                    origin: pnr.source.clone(),
                    destination: pnr.destination.clone(),
                    departure_at: format!(
                        "{} {}",
                        pnr.departure_time.split('T').next().unwrap_or(""),
                        extract_hhmm(&pnr.departure_time)
                    )
                    .trim()
                    .to_string(),
                    arrival_at: extract_hhmm(&pnr.arrival_time),
                    passenger_name: full_name.clone(),
                    unit_assignment: if wagon_str.is_empty() {
                        format!("{} · {}", pnr.wagon_type_title, pnr.seat_label)
                    } else {
                        format!(
                            "{} #{} · {}",
                            pnr.wagon_type_title, wagon_str, pnr.seat_label
                        )
                    },
                    total_dirham,
                    currency: Default::default(),
                    display_amount_minor: None,
                    qr_payload: ticket
                        .qr_code
                        .clone()
                        .filter(|s| !s.trim().is_empty())
                        .unwrap_or_else(|| format!("{}:{}", rec.booking_number, pnr.id)),
                    status_label: format!("PAID · {}", pnr.status),
                    pdf_url: pdf_url.clone(),
                });
            }
        }
    }
    passes
}

pub(crate) fn filter_schedule_entries(
    routes: Vec<ScheduleRoute>,
    query: &RouteQuery,
) -> Vec<ScheduleEntry> {
    let src_id = query.origin.0.parse::<u64>().ok();
    let dst_id = query.destination.0.parse::<u64>().ok();
    let target_date = NaiveDate::parse_from_str(&query.departure_date, "%Y-%m-%d").ok();

    routes
        .into_iter()
        .filter(|r| {
            src_id.is_none_or(|s| r.source_id == Some(s))
                && dst_id.is_none_or(|d| r.destination_id == Some(d))
                && target_date.is_none_or(|d| r.departure_on(d).is_some())
        })
        .map(|r| r.to_schedule_entry(target_date))
        .collect()
}

pub(crate) fn build_booking_search_path(
    query: &AvailabilityQuery,
    source_id: u64,
    destination_id: u64,
) -> String {
    let mut path = format!(
        "/booking?source={source_id}&destination={destination_id}&date={}&adult={}&child={}",
        query.travel_date, query.adult_count, query.child_count
    );
    if let Some(ref ret) = query.return_date {
        path.push_str(&format!("&inbound_date={ret}"));
    }
    path
}
