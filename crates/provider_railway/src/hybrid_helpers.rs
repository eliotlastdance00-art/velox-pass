use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::time::{Duration, Instant};
use tokio::sync::Mutex as AsyncMutex;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{OfferDetails, RailCriteria, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold};
use velox_domain::model::transport::Locale;

use crate::booking_helpers::{
    booking_extras_for, build_hold_from_form_url, inbound_criteria, leg_matches_rail_criteria,
    leg_price_dirham, parse_wagon_type_from_offer_id,
};
use crate::client::RailwayClient;
use crate::mobile_booking_models::{
    mobile_api_client_for_bank, MobileBookingContact, MobileBookingDirection,
    MobileBookingPassenger, MobileCreateBookingRequest,
};
use crate::mobile_client::RailwayMobileClient;
use crate::models::{
    railway_api_client_for_bank, CheckoutPageData, CreateBookingRequest, JourneySelection,
    RailwayContactWire, RailwayPassengerWire, RawCreateBookingData,
};
use crate::seat_allocator::allocate_seats_for_leg;

const MAX_SEAT_TAKEN_RETRIES: usize = 3;
const MAX_CHECKOUT_CACHE_ENTRIES: usize = 128;
pub const DEFAULT_CHECKOUT_CACHE_TTL: Duration = Duration::from_secs(8);

struct CachedCheckout {
    cached_at: Instant,
    data: CheckoutPageData,
}

/// Short-TTL cache for checkout seat maps between `evaluate_offer` and `create_booking_hold`.
pub struct CheckoutCache {
    ttl: Duration,
    entries: HashMap<String, CachedCheckout>,
}

impl Default for CheckoutCache {
    fn default() -> Self {
        Self::new(DEFAULT_CHECKOUT_CACHE_TTL)
    }
}

impl CheckoutCache {
    pub fn new(ttl: Duration) -> Self {
        Self {
            ttl,
            entries: HashMap::new(),
        }
    }

    pub fn insert(&mut self, key: String, data: CheckoutPageData) {
        self.insert_at(key, data, Instant::now());
    }

    pub fn insert_at(&mut self, key: String, data: CheckoutPageData, now: Instant) {
        self.entries
            .retain(|_, v| now.saturating_duration_since(v.cached_at) <= self.ttl);
        if self.entries.len() >= MAX_CHECKOUT_CACHE_ENTRIES {
            self.entries.clear();
        }
        self.entries.insert(
            key,
            CachedCheckout {
                cached_at: now,
                data,
            },
        );
    }

    pub fn take_fresh(&mut self, key: &str) -> Option<CheckoutPageData> {
        self.take_fresh_at(key, Instant::now())
    }

    pub fn take_fresh_at(&mut self, key: &str, now: Instant) -> Option<CheckoutPageData> {
        let entry = self.entries.remove(key)?;
        if now.saturating_duration_since(entry.cached_at) <= self.ttl {
            Some(entry.data)
        } else {
            None
        }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }
}

pub struct HybridTransport<'a> {
    pub web_client: &'a RailwayClient,
    pub mobile_client: &'a RailwayMobileClient,
    pub checkout_cache: &'a AsyncMutex<CheckoutCache>,
    pub prefer_mobile: bool,
    pub allow_web_fallback: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum RailTransportMode {
    #[default]
    Auto,
    MobileApi,
    Web,
}

impl RailTransportMode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Auto => "auto",
            Self::MobileApi => "mobile_api",
            Self::Web => "web",
        }
    }

    pub fn from_str_lossy(raw: &str) -> Self {
        match raw.trim().to_ascii_lowercase().as_str() {
            "mobile" | "mobile_api" | "mobileapi" => Self::MobileApi,
            "web" => Self::Web,
            _ => Self::Auto,
        }
    }
}

pub struct CheckoutParams {
    pub trip_id: u64,
    pub wagon_type_id: u64,
    pub adult: u32,
    pub child: u32,
    pub source_id: u64,
    pub destination_id: u64,
    pub inbound_date: Option<String>,
}

pub fn parse_checkout_params(checkout_path: &str) -> Option<CheckoutParams> {
    let synthetic = if checkout_path.starts_with("http") {
        checkout_path.to_string()
    } else {
        format!("https://railway.gov.tm{checkout_path}")
    };
    let parsed = Url::parse(&synthetic).ok()?;
    let mut trip_id = None;
    let mut wagon_type_id = None;
    let mut adult = 1u32;
    let mut child = 0u32;
    let mut source_id = 0u64;
    let mut destination_id = 0u64;
    let mut inbound_date = None;

    for (k, v) in parsed.query_pairs() {
        match k.as_ref() {
            "trip" => trip_id = v.parse::<u64>().ok(),
            "wagon" => wagon_type_id = v.parse::<u64>().ok(),
            "adult" => adult = v.parse::<u32>().unwrap_or(1),
            "child" => child = v.parse::<u32>().unwrap_or(0),
            "source" => source_id = v.parse::<u64>().unwrap_or(0),
            "destination" => destination_id = v.parse::<u64>().unwrap_or(0),
            "inbound_date" if !v.trim().is_empty() => inbound_date = Some(v.to_string()),
            _ => {}
        }
    }
    Some(CheckoutParams {
        trip_id: trip_id?,
        wagon_type_id: wagon_type_id?,
        adult,
        child,
        source_id,
        destination_id,
        inbound_date,
    })
}

pub async fn fetch_mobile_checkout_by_path(
    mobile: &RailwayMobileClient,
    checkout_path: &str,
    locale: Locale,
) -> Result<CheckoutPageData, DomainError> {
    let params = parse_checkout_params(checkout_path).ok_or_else(|| {
        DomainError::InvalidForm(format!("unparseable checkout path: {checkout_path}"))
    })?;
    let inbound_trip_id = if let Some(ref in_date) = params.inbound_date {
        if params.source_id > 0 && params.destination_id > 0 {
            let ret_trips = mobile
                .search_trips(
                    params.destination_id,
                    params.source_id,
                    in_date,
                    params.adult.max(1),
                    locale,
                )
                .await
                .ok();
            ret_trips.and_then(|data| {
                data.trips
                    .iter()
                    .find(|t| {
                        t.wagon_types
                            .iter()
                            .any(|w| w.wagon_type_id == params.wagon_type_id && w.has_seats)
                    })
                    .or_else(|| {
                        data.trips
                            .iter()
                            .find(|t| t.wagon_types.iter().any(|w| w.has_seats))
                    })
                    .or_else(|| data.trips.first())
                    .map(|t| t.id)
            })
        } else {
            None
        }
    } else {
        None
    };

    mobile
        .fetch_checkout_data(
            params.trip_id,
            params.wagon_type_id,
            params.adult,
            params.child,
            inbound_trip_id,
            locale,
        )
        .await
}

pub fn should_fallback_to_web(err: &DomainError) -> bool {
    matches!(
        err,
        DomainError::RateLimited { .. } | DomainError::SessionExpired | DomainError::Protocol(_)
    )
}

pub async fn fetch_hybrid_checkout(
    ctx: &HybridTransport<'_>,
    checkout_path: &str,
    locale: Locale,
) -> Result<CheckoutPageData, DomainError> {
    if ctx.prefer_mobile {
        match fetch_mobile_checkout_by_path(ctx.mobile_client, checkout_path, locale).await {
            Ok(data) => return Ok(data),
            Err(e) if ctx.allow_web_fallback && should_fallback_to_web(&e) => {}
            Err(e) => return Err(e),
        }
    }
    ctx.web_client.fetch_checkout(checkout_path, locale).await
}

pub async fn create_hybrid_booking_hold(
    ctx: &HybridTransport<'_>,
    offer: &TripOffer,
    rc: &RailCriteria,
    passengers: &[PassengerInput],
    contact: &ContactInfo,
    locale: Locale,
) -> Result<BookingHold, DomainError> {
    let OfferDetails::Rail(rail) = &offer.details else {
        return Err(DomainError::InvalidForm(
            "RailwayProvider requires Rail criteria & offer".into(),
        ));
    };
    let checkout_path = &rail.checkout_path;
    let offer_id = &offer.offer_id;
    let wagon_type_id = parse_wagon_type_from_offer_id(offer_id);
    let bank = rc.preferred_bank.unwrap_or(BankKind::AltynAsyr);
    let mut excluded_out_seats: HashSet<(u64, u64)> = HashSet::new();
    let mut excluded_in_seats: HashSet<(u64, u64)> = HashSet::new();

    for retry_idx in 0..=MAX_SEAT_TAKEN_RETRIES {
        let checkout = if retry_idx == 0 {
            let cached = ctx.checkout_cache.lock().await.take_fresh(checkout_path);
            match cached {
                Some(c) => c,
                None => fetch_hybrid_checkout(ctx, checkout_path, locale).await?,
            }
        } else {
            fetch_hybrid_checkout(ctx, checkout_path, locale).await?
        };

        let outbound_leg = checkout
            .legs
            .iter()
            .find(|l| l.key == "outbound")
            .ok_or(DomainError::InventoryTaken)?;
        if !leg_matches_rail_criteria(outbound_leg, rc) {
            return Err(DomainError::InventoryMismatch);
        }
        let out_alloc =
            allocate_seats_for_leg(outbound_leg, passengers.len(), rc, &excluded_out_seats)?;

        let mut total_dirham =
            leg_price_dirham(outbound_leg, wagon_type_id, rc.extras_minimal).unwrap_or(0);
        let extras = booking_extras_for(rc, wagon_type_id);
        let (inbound_journeys, inbound_chosen_seats, inbound_extras) =
            if let Some(inbound_leg) = checkout.legs.iter().find(|l| l.key == "inbound") {
                let inbound_rc = inbound_criteria(rc);
                let in_alloc = allocate_seats_for_leg(
                    inbound_leg,
                    passengers.len(),
                    &inbound_rc,
                    &excluded_in_seats,
                )?;
                total_dirham +=
                    leg_price_dirham(inbound_leg, wagon_type_id, rc.extras_minimal).unwrap_or(0);
                (
                    Some(in_alloc.journey_selections),
                    in_alloc.chosen_seats,
                    Some(extras.clone()),
                )
            } else {
                (None, Vec::new(), None)
            };

        let resolved = submit_hybrid_hold(
            ctx,
            checkout_action_page_path(checkout_path),
            passengers,
            contact,
            &out_alloc.journey_selections,
            inbound_journeys,
            wagon_type_id,
            bank,
            rc,
            extras,
            inbound_extras,
            locale,
        )
        .await;

        match resolved {
            Ok(form_url) => {
                return Ok(build_hold_from_form_url(
                    form_url,
                    offer_id,
                    bank,
                    outbound_leg,
                    &out_alloc,
                    total_dirham,
                ));
            }
            Err(DomainError::InventoryTaken) if retry_idx < MAX_SEAT_TAKEN_RETRIES => {
                for s in out_alloc.chosen_seats {
                    excluded_out_seats.insert((s.train_wagon_id, s.seat_id));
                }
                for s in inbound_chosen_seats {
                    excluded_in_seats.insert((s.train_wagon_id, s.seat_id));
                }
            }
            Err(e) => return Err(e),
        }
    }

    Err(DomainError::InventoryTaken)
}

fn checkout_action_page_path(checkout_path: &str) -> &str {
    let trimmed = checkout_path.trim();
    if trimmed.is_empty() {
        return "/booking/checkout";
    }
    if let Some(rest) = trimmed
        .strip_prefix("/ru")
        .or_else(|| trimmed.strip_prefix("/en"))
    {
        if rest.starts_with("/booking/checkout") {
            return rest;
        }
    }
    if trimmed.starts_with('/') {
        trimmed
    } else {
        "/booking/checkout"
    }
}

#[allow(clippy::too_many_arguments)]
async fn submit_hybrid_hold(
    ctx: &HybridTransport<'_>,
    checkout_page_path: &str,
    passengers: &[PassengerInput],
    contact: &ContactInfo,
    outbound_journeys: &[JourneySelection],
    inbound_journeys: Option<Vec<JourneySelection>>,
    wagon_type_id: u64,
    bank: BankKind,
    rc: &RailCriteria,
    outbound_extras: crate::models::BookingExtras,
    inbound_extras: Option<crate::models::BookingExtras>,
    locale: Locale,
) -> Result<String, DomainError> {
    if ctx.prefer_mobile {
        let extras = booking_extras_for(rc, wagon_type_id);
        let req = MobileCreateBookingRequest {
            api_client: mobile_api_client_for_bank(bank).to_string(),
            contact: MobileBookingContact::from_contact(contact, passengers),
            outbound: MobileBookingDirection::from_leg(outbound_journeys, &extras),
            inbound: inbound_journeys
                .as_deref()
                .map(|j| MobileBookingDirection::from_leg(j, &extras)),
            passengers: passengers
                .iter()
                .map(MobileBookingPassenger::from)
                .collect(),
        };
        match ctx.mobile_client.create_booking(&req, locale).await {
            Ok(created) if !created.booking.form_url.trim().is_empty() => {
                return Ok(created.booking.form_url);
            }
            Ok(_) => {
                return Err(DomainError::Protocol(
                    "Mobile API /bookings returned empty formUrl".to_string(),
                ));
            }
            Err(e) if ctx.allow_web_fallback && should_fallback_to_web(&e) => {}
            Err(e) => return Err(e),
        }
    }

    let req = CreateBookingRequest {
        passengers: passengers.iter().map(RailwayPassengerWire::from).collect(),
        contact: RailwayContactWire::from(contact),
        outbound_journeys: outbound_journeys.to_vec(),
        inbound_journeys,
        wagon_type_id,
        api_client: railway_api_client_for_bank(bank).to_string(),
        outbound_extras,
        inbound_extras,
    };
    ctx.web_client
        .call_server_action::<_, RawCreateBookingData>(
            locale,
            checkout_page_path,
            "createBooking",
            &[req],
        )
        .await
        .map(|raw| raw.form_url)
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    fn empty_checkout() -> CheckoutPageData {
        CheckoutPageData {
            legs: Vec::new(),
            saved_passengers: Vec::new(),
        }
    }

    #[test]
    fn checkout_cache_returns_fresh_entry_and_expires_stale_entry() {
        let mut cache = CheckoutCache::new(Duration::from_secs(8));
        let t0 = Instant::now();
        cache.insert_at("/booking/checkout?trip=1".into(), empty_checkout(), t0);

        assert!(cache
            .take_fresh_at("/booking/checkout?trip=1", t0 + Duration::from_secs(5))
            .is_some());
        assert!(cache.is_empty());

        cache.insert_at("/booking/checkout?trip=2".into(), empty_checkout(), t0);
        assert!(cache
            .take_fresh_at("/booking/checkout?trip=2", t0 + Duration::from_secs(9))
            .is_none());
        assert!(cache.is_empty());
    }

    #[test]
    fn checkout_cache_prunes_expired_entries_on_insert() {
        let mut cache = CheckoutCache::new(Duration::from_secs(5));
        let t0 = Instant::now();
        cache.insert_at("old-1".into(), empty_checkout(), t0);
        cache.insert_at("old-2".into(), empty_checkout(), t0);
        assert_eq!(cache.len(), 2);

        cache.insert_at(
            "fresh".into(),
            empty_checkout(),
            t0 + Duration::from_secs(6),
        );
        assert_eq!(cache.len(), 1);
        assert!(cache
            .take_fresh_at("fresh", t0 + Duration::from_secs(7))
            .is_some());
    }

    #[test]
    fn checkout_action_page_path_preserves_query_and_strips_locale() {
        assert_eq!(
            checkout_action_page_path("/booking/checkout?trip=77001&wagon=3"),
            "/booking/checkout?trip=77001&wagon=3"
        );
        assert_eq!(
            checkout_action_page_path("/en/booking/checkout?trip=77001&wagon=3"),
            "/booking/checkout?trip=77001&wagon=3"
        );
        assert_eq!(
            checkout_action_page_path("/ru/booking/checkout?trip=77001"),
            "/booking/checkout?trip=77001"
        );
        assert_eq!(checkout_action_page_path("  "), "/booking/checkout");
    }
}
