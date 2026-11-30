use std::collections::HashMap;

use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::money::{Currency, CurrencyRates};
use velox_domain::model::offer::{AirCriteria, TripOffer};
use velox_domain::model::passenger::ContactInfo;
use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary};
use velox_domain::model::transport::{AvailabilityQuery, Locale, TransportMode};

use crate::booking_mapper::{
    build_create_booking_json, CreateBookingPayloadParams, SplitPassengers,
};
use crate::models::{RawCountry, RawFlightSearchData, RawTicketItem};
use crate::offer_mapper::{
    calculate_total_dirham, select_matching_cabin, ticket_item_to_offer_with_rates,
};
use crate::provider_helpers::current_ashgabat_date;
use crate::tm_client::TmClient;

pub(crate) const MAX_OFFER_CACHE_ENTRIES: usize = 256;

#[derive(Debug, Clone)]
pub(crate) enum CachedAirOffer {
    Tm {
        search_key: String,
        item: RawTicketItem,
        return_item: Option<RawTicketItem>,
        origin_code: String,
        destination_code: String,
        travel_date_iso: String,
        is_external: bool,
    },
    ComDrct {
        raw_offer_id: String,
        trip_offer: TripOffer,
    },
    TrPortal {
        flight_id: String,
        trip_offer: TripOffer,
    },
}

fn extract_md_order(checkout_url: &str) -> Option<String> {
    Url::parse(checkout_url).ok().and_then(|u| {
        u.query_pairs()
            .find(|(k, _)| k.eq_ignore_ascii_case("mdorder") || k.eq_ignore_ascii_case("orderid"))
            .map(|(_, v)| v.trim().to_string())
            .filter(|v| !v.is_empty())
    })
}

pub(crate) fn cache_tm_offers_into(
    cache: &mut HashMap<String, CachedAirOffer>,
    query: &AvailabilityQuery,
    origin_code: &str,
    dest_code: &str,
    is_external: bool,
    data: RawFlightSearchData,
    rates: CurrencyRates,
) -> Vec<TripOffer> {
    let (items, return_items) = match data.result {
        Some(r) => (
            r.depart.map(|d| d.selected_date).unwrap_or_default(),
            r.return_leg.map(|d| d.selected_date).unwrap_or_default(),
        ),
        None => (Vec::new(), Vec::new()),
    };

    let mut offers = Vec::new();
    if cache.len() >= MAX_OFFER_CACHE_ENTRIES {
        cache.clear();
    }
    if return_items.is_empty() {
        for item in items {
            if let Some(offer) = ticket_item_to_offer_with_rates(
                &item,
                &query.travel_date,
                origin_code,
                dest_code,
                rates,
            ) {
                cache.insert(
                    offer.offer_id.clone(),
                    CachedAirOffer::Tm {
                        search_key: data.search_key.clone(),
                        item,
                        return_item: None,
                        origin_code: origin_code.to_string(),
                        destination_code: dest_code.to_string(),
                        travel_date_iso: offer.travel_date.clone(),
                        is_external,
                    },
                );
                offers.push(offer);
            }
        }
    } else {
        let ret_date = query.return_date.as_deref().unwrap_or(&query.travel_date);
        for out_item in &items {
            let Some(out_offer) = ticket_item_to_offer_with_rates(
                out_item,
                &query.travel_date,
                origin_code,
                dest_code,
                rates,
            ) else {
                continue;
            };
            for ret_item in return_items.iter().take(6) {
                let Some(ret_offer) = ticket_item_to_offer_with_rates(
                    ret_item,
                    ret_date,
                    dest_code,
                    origin_code,
                    rates,
                ) else {
                    continue;
                };
                let mut combined = out_offer.clone();
                combined.offer_id = format!("{}:{}", out_item.search_id, ret_item.search_id);
                combined.service_number =
                    format!("{}/{}", out_offer.service_number, ret_offer.service_number);
                combined.min_price_dirham = out_offer
                    .min_price_dirham
                    .saturating_add(ret_offer.min_price_dirham);
                combined.display_amount_minor = match (
                    out_offer.display_amount_minor,
                    ret_offer.display_amount_minor,
                ) {
                    (Some(a), Some(b)) => Some(a.saturating_add(b)),
                    _ => out_offer.display_amount_minor,
                };
                combined.available_count = out_offer.available_count.min(ret_offer.available_count);
                cache.insert(
                    combined.offer_id.clone(),
                    CachedAirOffer::Tm {
                        search_key: data.search_key.clone(),
                        item: out_item.clone(),
                        return_item: Some(ret_item.clone()),
                        origin_code: origin_code.to_string(),
                        destination_code: dest_code.to_string(),
                        travel_date_iso: out_offer.travel_date.clone(),
                        is_external,
                    },
                );
                offers.push(combined);
            }
        }
    }
    offers
}

pub(crate) fn evaluate_tm_cached(
    item: &RawTicketItem,
    return_item: Option<&RawTicketItem>,
    ac: &AirCriteria,
    split: &SplitPassengers<'_>,
) -> Option<u64> {
    let seated = split.seated_count();
    let bc = select_matching_cabin(item, ac, seated)?;
    let mut total = calculate_total_dirham(bc, split);
    if let Some(ret_item) = return_item {
        let ret_bc = select_matching_cabin(ret_item, ac, seated)?;
        total = total.saturating_add(calculate_total_dirham(ret_bc, split));
    }
    Some(total)
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn create_tm_booking_hold(
    client: &TmClient,
    offer: &TripOffer,
    ac: &AirCriteria,
    split: &SplitPassengers<'_>,
    contact: &ContactInfo,
    payment_type: &str,
    countries: &[RawCountry],
    default_tm_country_id: i64,
    locale: Locale,
    search_key: &str,
    item: &RawTicketItem,
    return_item: Option<&RawTicketItem>,
    origin_code: String,
    destination_code: String,
    travel_date_iso: String,
    is_external: bool,
) -> Result<BookingHold, DomainError> {
    let seated = split.seated_count();
    let bc = select_matching_cabin(item, ac, seated).ok_or(DomainError::InventoryTaken)?;
    let mut total_dirham = calculate_total_dirham(bc, split);
    let return_leg = if let Some(ret_item) = return_item {
        let ret_bc =
            select_matching_cabin(ret_item, ac, seated).ok_or(DomainError::InventoryTaken)?;
        total_dirham = total_dirham.saturating_add(calculate_total_dirham(ret_bc, split));
        Some((ret_item.search_id, ret_bc.booking_class_id))
    } else {
        None
    };

    let today = current_ashgabat_date();
    let bank = ac.preferred_bank.unwrap_or(BankKind::AltynAsyr);
    let payload = build_create_booking_json(&CreateBookingPayloadParams {
        search_key,
        captcha_key: "",
        captcha_api: "",
        search_id: item.search_id,
        booking_class_id: bc.booking_class_id,
        return_leg,
        payment_type,
        resident: ac.resident.unwrap_or(true),
        require_passport_expiry: is_external,
        split,
        contact,
        countries,
        default_tm_country_id,
        today,
    })?;

    let summary_res = client.create_booking(payload, locale).await?;
    if summary_res.checkout_url.trim().is_empty() {
        let msg = if summary_res.message.trim().is_empty() {
            "CreateBooking returned empty checkoutUrl".to_string()
        } else {
            summary_res.message
        };
        return Err(DomainError::Protocol(msg));
    }

    let md_order = extract_md_order(&summary_res.checkout_url);
    let hold_id = md_order
        .clone()
        .unwrap_or_else(|| format!("air-{}-{}", item.search_id, bc.booking_class_id));
    Ok(BookingHold {
        hold_id,
        checkout_url: summary_res.checkout_url,
        bank,
        md_order,
        total_dirham,
        currency: Currency::Tmt,
        display_amount_minor: None,
        expires_at_unix: Some(chrono::Utc::now().timestamp() + 900),
        summary: HoldSummary {
            mode: TransportMode::Air,
            service_number: offer.service_number.clone(),
            origin: origin_code,
            destination: destination_code,
            departure_at: format!("{travel_date_iso} {}", offer.departure_time),
            arrival_at: offer.arrival_time.clone(),
            unit_label: format!("{} · {}", bc.cabin, offer.service_number),
            total_dirham,
            currency: Currency::Tmt,
            display_amount_minor: None,
            pnr_or_booking_code: None,
        },
    })
}
