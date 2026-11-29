use std::collections::HashSet;

use serde::Serialize;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{OfferDetails, RailCriteria, TripOffer};
use velox_domain::model::passenger::PassengerInput;
use velox_domain::model::ticket::TicketPass;
use velox_domain::model::transport::{AvailabilityQuery, Locale};
use velox_infra_http::RequestPriority;

use crate::booking_helpers::{
    build_booking_search_path, inbound_criteria, leg_matches_rail_criteria, leg_price_dirham,
    map_records_to_passes, map_trip_options_to_offers, parse_wagon_type_from_offer_id,
};
use crate::hybrid_helpers::{fetch_hybrid_checkout, should_fallback_to_web, HybridTransport};
use crate::mobile_endpoints::map_mobile_trips_to_offers;
use crate::models::BookingRecord;
use crate::rsc_parser::{is_login_redirect, parse_search_trips};
use crate::seat_allocator::allocate_seats_for_leg;

const MAX_CHECKOUT_CACHE_ENTRIES: usize = 128;

pub async fn search_hybrid_availability(
    ctx: &HybridTransport<'_>,
    query: &AvailabilityQuery,
    locale: Locale,
) -> Result<Vec<TripOffer>, DomainError> {
    let source_id = query.origin.0.parse::<u64>().unwrap_or(0);
    let destination_id = query.destination.0.parse::<u64>().unwrap_or(0);

    if ctx.prefer_mobile && source_id > 0 && destination_id > 0 {
        let adult = query.adult_count.max(1) as u32;
        match ctx
            .mobile_client
            .search_trips(source_id, destination_id, &query.travel_date, adult, locale)
            .await
        {
            Ok(data) => {
                return Ok(map_mobile_trips_to_offers(
                    data,
                    source_id,
                    destination_id,
                    query,
                    locale,
                ));
            }
            Err(e) if ctx.allow_web_fallback && should_fallback_to_web(&e) => {}
            Err(e) => return Err(e),
        }
    }

    let path = build_booking_search_path(query, source_id, destination_id);
    let url = ctx.web_client.localized_url(locale, &path);
    let (final_url, body) = ctx
        .web_client
        .get_text(&url, RequestPriority::Normal, true)
        .await?;
    let parsed = match parse_search_trips(&final_url, &body) {
        Ok(v) => v,
        Err(DomainError::RateLimited { retry_after_sec }) => {
            let wait_s = ctx
                .web_client
                .pool()
                .governor()
                .record_rate_limited_for(RequestPriority::Normal, retry_after_sec)
                .await;
            return Err(DomainError::RateLimited {
                retry_after_sec: Some(wait_s),
            });
        }
        Err(e) => return Err(e),
    };
    Ok(map_trip_options_to_offers(
        parsed,
        source_id,
        destination_id,
        &query.origin.0,
        &query.destination.0,
        locale,
    ))
}

pub async fn evaluate_hybrid_offer(
    ctx: &HybridTransport<'_>,
    offer: &TripOffer,
    rc: &RailCriteria,
    passengers: &[PassengerInput],
    locale: Locale,
) -> Result<Option<u64>, DomainError> {
    let OfferDetails::Rail(rail) = &offer.details else {
        return Ok(None);
    };
    let wagon_type_id = parse_wagon_type_from_offer_id(&offer.offer_id);
    if !rc.wagon_type_priority.is_empty()
        && !rc.wagon_type_priority.contains(&(wagon_type_id as i64))
    {
        return Ok(None);
    }

    let checkout = fetch_hybrid_checkout(ctx, &rail.checkout_path, locale).await?;

    let Some(outbound_leg) = checkout.legs.iter().find(|l| l.key == "outbound") else {
        return Ok(None);
    };
    if !leg_matches_rail_criteria(outbound_leg, rc) {
        return Ok(None);
    }
    if allocate_seats_for_leg(outbound_leg, passengers.len(), rc, &HashSet::new()).is_err() {
        return Ok(None);
    }

    let mut total_dirham =
        leg_price_dirham(outbound_leg, wagon_type_id, rc.extras_minimal).unwrap_or(0);
    if let Some(inbound_leg) = checkout.legs.iter().find(|l| l.key == "inbound") {
        let inbound_rc = inbound_criteria(rc);
        if allocate_seats_for_leg(inbound_leg, passengers.len(), &inbound_rc, &HashSet::new())
            .is_err()
        {
            return Ok(None);
        }
        total_dirham +=
            leg_price_dirham(inbound_leg, wagon_type_id, rc.extras_minimal).unwrap_or(0);
    }

    let mut cache = ctx.checkout_cache.lock().await;
    if cache.len() >= MAX_CHECKOUT_CACHE_ENTRIES {
        cache.clear();
    }
    cache.insert(rail.checkout_path.clone(), checkout);
    Ok(Some(total_dirham))
}

pub async fn check_hybrid_session_alive(
    ctx: &HybridTransport<'_>,
    locale: Locale,
) -> Result<bool, DomainError> {
    if ctx.prefer_mobile {
        if let Ok(true) = ctx.mobile_client.check_session_alive(locale).await {
            return Ok(true);
        }
        if !ctx.allow_web_fallback {
            return Ok(false);
        }
    }
    let url = ctx.web_client.localized_url(locale, "/me");
    let (final_url, body) = ctx
        .web_client
        .get_text(&url, RequestPriority::Normal, false)
        .await?;
    Ok(!is_login_redirect(&final_url, &body))
}

pub async fn list_hybrid_tickets(
    ctx: &HybridTransport<'_>,
    locale: Locale,
) -> Result<Vec<TicketPass>, DomainError> {
    if ctx.prefer_mobile {
        match ctx.mobile_client.list_tickets(locale).await {
            Ok(records) => return Ok(map_records_to_passes(records)),
            Err(e) if ctx.allow_web_fallback && should_fallback_to_web(&e) => {}
            Err(e) => return Err(e),
        }
    }
    #[derive(Serialize)]
    struct PageArgs {
        offset: u32,
        limit: u32,
    }
    let records: Vec<BookingRecord> = ctx
        .web_client
        .call_server_action(
            locale,
            "/me/tickets",
            "fetchMyTickets",
            &[PageArgs {
                offset: 0,
                limit: 50,
            }],
        )
        .await?;
    Ok(map_records_to_passes(records))
}
