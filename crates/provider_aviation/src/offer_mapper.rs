use velox_domain::model::money::{Currency, CurrencyRates, Money};
use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirCriteria, AirOfferDetails, OfferDetails, TripOffer,
};
use velox_domain::model::ticket::TicketPass;
use velox_domain::model::transport::TransportMode;

use crate::booking_mapper::{
    raw_booking_class_currency, tmt_f64_to_dirham, to_cabin_option, to_cabin_option_with_rates,
    wire_date_to_iso, SplitPassengers,
};
use crate::models::{RawBookingClass, RawOperationHistoryTicket, RawTicketItem};

pub fn ticket_item_to_offer(
    item: &RawTicketItem,
    fallback_date_iso: &str,
    origin_code: &str,
    destination_code: &str,
) -> Option<TripOffer> {
    ticket_item_to_offer_with_rates(
        item,
        fallback_date_iso,
        origin_code,
        destination_code,
        CurrencyRates::default(),
    )
}

pub fn ticket_item_to_offer_with_rates(
    item: &RawTicketItem,
    fallback_date_iso: &str,
    origin_code: &str,
    destination_code: &str,
    rates: CurrencyRates,
) -> Option<TripOffer> {
    let first_seg = item.connected_flight.first()?;
    let last_seg = item.connected_flight.last()?;
    let direct_flight = item.connected_flight.len() == 1;

    let service_number = first_seg
        .flight_seg_details
        .as_ref()
        .and_then(|d| {
            d.flight_number
                .as_deref()
                .or(d.flight_code.as_deref())
                .map(|s| s.trim().to_string())
        })
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| format!("T5-{}", item.search_id));

    let travel_date = wire_date_to_iso(&first_seg.dep_date_formatted)
        .unwrap_or_else(|| fallback_date_iso.to_string());

    let currency = first_seg
        .booking_class_list
        .first()
        .map(raw_booking_class_currency)
        .unwrap_or(Currency::Tmt);

    let cabins: Vec<AirCabinOption> = first_seg
        .booking_class_list
        .iter()
        .map(|bc| to_cabin_option_with_rates(bc, rates))
        .collect();

    let available_count = cabins
        .iter()
        .map(|c| c.seats_left)
        .max()
        .unwrap_or_else(|| first_seg.seat.unwrap_or(0).max(0) as usize);

    let min_cabin = cabins
        .iter()
        .filter(|c| c.seats_left > 0 && c.price_dirham > 0)
        .min_by_key(|c| c.price_dirham);
    let min_price_dirham = min_cabin.map(|c| c.price_dirham).unwrap_or(0);
    let display_amount_minor = min_cabin.and_then(|c| c.display_amount_minor);

    let origin_label = first_seg
        .flight_depart_port
        .as_ref()
        .map(|p| p.portcode.trim().to_uppercase())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| origin_code.to_string());

    let destination_label = last_seg
        .flight_arr_port
        .as_ref()
        .map(|p| p.portcode.trim().to_uppercase())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| destination_code.to_string());

    Some(TripOffer {
        offer_id: item.search_id.to_string(),
        mode: TransportMode::Air,
        service_number,
        travel_date,
        departure_time: first_seg.dep_time_formatted.trim().to_string(),
        arrival_time: last_seg.arriv_time_formatted.trim().to_string(),
        origin_label,
        destination_label,
        min_price_dirham,
        currency,
        display_amount_minor,
        available_count,
        details: OfferDetails::Air(AirOfferDetails {
            flight_id: item.search_id.to_string(),
            airline_code: "T5".to_string(),
            direct_flight,
            cabins,
        }),
    })
}

pub fn select_matching_cabin<'a>(
    item: &'a RawTicketItem,
    ac: &AirCriteria,
    seated_count: usize,
) -> Option<&'a RawBookingClass> {
    let seg = item.connected_flight.first()?;
    let ordered_priorities: Vec<AirCabinClass> = if ac.cabin_priority.is_empty() {
        vec![
            AirCabinClass::Economy,
            AirCabinClass::Comfort,
            AirCabinClass::Business,
        ]
    } else {
        ac.cabin_priority.clone()
    };

    for wanted in ordered_priorities {
        let mut candidates: Vec<&RawBookingClass> = seg
            .booking_class_list
            .iter()
            .filter(|bc| {
                let opt = to_cabin_option(bc);
                opt.cabin == wanted
                    && opt.seats_left >= seated_count.max(1)
                    && (!ac.require_baggage || opt.baggage_kg > 0)
                    && (!ac.refundable_only || opt.refundable)
            })
            .collect();
        candidates.sort_by_key(|bc| to_cabin_option(bc).price_dirham);
        if let Some(best) = candidates.into_iter().next() {
            return Some(best);
        }
    }
    None
}

pub fn calculate_total_dirham(bc: &RawBookingClass, split: &SplitPassengers<'_>) -> u64 {
    let base_unit = to_cabin_option(bc).price_dirham;
    let Some(pi) = &bc.pricing_info else {
        return base_unit * (split.seated_count() as u64);
    };
    let adlt_unit = pi
        .adlt
        .as_ref()
        .and_then(|a| a.val)
        .map(tmt_f64_to_dirham)
        .filter(|&v| v > 0)
        .unwrap_or(base_unit);
    let chld_unit = pi
        .chld
        .as_ref()
        .and_then(|c| c.val)
        .map(tmt_f64_to_dirham)
        .filter(|&v| v > 0)
        .unwrap_or(adlt_unit);
    let inft_unit = pi
        .inft
        .as_ref()
        .and_then(|i| i.val)
        .map(tmt_f64_to_dirham)
        .unwrap_or(0);

    adlt_unit * (split.adults.len() as u64)
        + chld_unit * (split.children.len() as u64)
        + inft_unit * (split.infants.len() as u64)
}

pub fn history_row_to_ticket_pass(r: RawOperationHistoryTicket) -> TicketPass {
    let total_val = r
        .booking_total
        .as_f64()
        .or_else(|| r.booking_total.as_str().and_then(|s| s.parse::<f64>().ok()))
        .unwrap_or(0.0);
    let currency = Currency::from_code_lossy(&r.currency);
    let money = Money::from_major_f64(total_val, currency);
    let ref_code = if !r.pnr_number.trim().is_empty() {
        r.pnr_number.clone()
    } else {
        r.booking_code.clone()
    };
    TicketPass {
        ticket_id: if !r.booking_code.trim().is_empty() {
            r.booking_code.clone()
        } else {
            ref_code.clone()
        },
        booking_reference: ref_code.clone(),
        mode: TransportMode::Air,
        service_number: r.departure_ticket_type,
        origin: r.departure_airport,
        destination: r.arrival_airport,
        departure_at: format!("{} {}", r.departure_date, r.departure_time)
            .trim()
            .to_string(),
        arrival_at: format!("{} {}", r.arrival_date, r.arrival_time)
            .trim()
            .to_string(),
        passenger_name: String::new(),
        unit_assignment: if r.trip.trim().eq_ignore_ascii_case("rt") {
            "RT · 20kg (5kg hand)".into()
        } else {
            "OW · 20kg (5kg hand)".into()
        },
        total_dirham: money.to_tmt_dirham(CurrencyRates::default()),
        currency,
        display_amount_minor: if currency == Currency::Tmt {
            None
        } else {
            Some(money.minor_units)
        },
        qr_payload: ref_code,
        status_label: format!("{} / {}", r.booking_status, r.payment_status),
        pdf_url: None,
    }
}
