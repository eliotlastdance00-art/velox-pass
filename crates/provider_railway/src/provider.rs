use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use async_trait::async_trait;
use chrono::NaiveDate;
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use tokio::sync::Mutex as AsyncMutex;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BookingCriteria, OfferDetails, RailOfferDetails, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary, TicketPass};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, TransportMode,
};
use velox_domain::policy::validation::{is_valid_otp, normalize_turkmen_phone};
use velox_domain::ports::{AuthProvider, TransportProvider};
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::client::RailwayClient;
use crate::models::{
    railway_api_client_for_bank, BookingExtras, BookingRecord, CheckoutLeg, CheckoutPageData,
    CreateBookingRequest, RailwayContactWire, RailwayPassengerWire, SavedPassenger, TripOption,
};
use crate::rsc_parser::{
    calculate_leg_total, is_login_redirect, parse_search_trips, tmt_to_dirham,
};
use crate::schedule::parse_schedule_html;
use crate::seat_allocator::{allocate_seats_for_leg, LegAllocation};
use crate::stations::StationCatalog;

pub use crate::client::DEFAULT_RAILWAY_BASE_URL;

const MAX_SEAT_TAKEN_RETRIES: usize = 3;
const MAX_CHECKOUT_CACHE_ENTRIES: usize = 128;

#[derive(Debug, Deserialize)]
struct RawCreateBookingData {
    #[serde(rename = "formUrl")]
    form_url: String,
    #[serde(rename = "customPage", default)]
    _custom_page: bool,
}

#[derive(Debug, Deserialize)]
pub struct RequestOtpResult {
    #[serde(rename = "hasUser")]
    pub has_user: bool,
    #[serde(rename = "isVerified")]
    pub is_verified: bool,
}

/// Clean Architecture adapter for `railway.gov.tm` implementing both
/// `TransportProvider` (`TransportMode::Rail`) and `AuthProvider`.
pub struct RailwayProvider {
    client: RailwayClient,
    availability_fetch_lock: AsyncMutex<()>,
    checkout_cache: AsyncMutex<HashMap<String, CheckoutPageData>>,
}

impl RailwayProvider {
    pub fn new(base_url: Option<&str>, pool: Arc<HttpSessionPool>) -> Self {
        Self {
            client: RailwayClient::new(base_url, pool),
            availability_fetch_lock: AsyncMutex::new(()),
            checkout_cache: AsyncMutex::new(HashMap::new()),
        }
    }

    pub async fn call_server_action<P: Serialize + ?Sized, R: DeserializeOwned>(
        &self,
        locale: Locale,
        page_path: &str,
        action_name: &str,
        args: &P,
    ) -> Result<R, DomainError> {
        self.client
            .call_server_action(locale, page_path, action_name, args)
            .await
    }

    pub async fn fetch_checkout(
        &self,
        checkout_path: &str,
        locale: Locale,
    ) -> Result<CheckoutPageData, DomainError> {
        self.client.fetch_checkout(checkout_path, locale).await
    }

    pub async fn list_saved_passengers(
        &self,
        locale: Locale,
    ) -> Result<Vec<SavedPassenger>, DomainError> {
        self.client.list_saved_passengers(locale).await
    }

    pub async fn download_ticket_pdf(&self, pdf_url: &str) -> Result<Vec<u8>, DomainError> {
        self.client.download_ticket_pdf(pdf_url).await
    }
}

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

fn wagon_type_label(wagon_type_id: u64) -> &'static str {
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

fn leg_price_dirham(leg: &CheckoutLeg, wagon_type_id: u64) -> Option<u64> {
    let pricing = leg.pricing.as_ref()?;
    let extras = BookingExtras::minimal(wagon_type_id);
    let calculated = calculate_leg_total(pricing, &extras);
    let tmt = if calculated > 0.0 {
        calculated
    } else {
        pricing.grand_total
    };
    Some(tmt_to_dirham(tmt))
}

fn parse_wagon_type_from_offer_id(offer_id: &str) -> u64 {
    offer_id
        .split(':')
        .nth(1)
        .and_then(|s| s.parse::<u64>().ok())
        .unwrap_or(0)
}

fn extract_hhmm(iso_ts: &str) -> String {
    iso_ts
        .split('T')
        .nth(1)
        .and_then(|rest| rest.get(..5))
        .unwrap_or("--:--")
        .to_string()
}

fn build_rail_hold_summary(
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
        pnr_or_booking_code: None,
    }
}

#[async_trait]
impl TransportProvider for RailwayProvider {
    fn mode(&self) -> TransportMode {
        TransportMode::Rail
    }

    async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        let url = self.client.localized_url(locale, "/me");
        let (final_url, body) = self
            .client
            .get_text(&url, RequestPriority::Normal, false)
            .await?;
        Ok(!is_login_redirect(&final_url, &body))
    }

    async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError> {
        let url = self.client.localized_url(locale, "/schedule");
        let (_, html) = self
            .client
            .get_text(&url, RequestPriority::Normal, false)
            .await?;

        let src_id = query.origin.0.parse::<u64>().ok();
        let dst_id = query.destination.0.parse::<u64>().ok();
        let target_date = NaiveDate::parse_from_str(&query.departure_date, "%Y-%m-%d").ok();

        let routes = parse_schedule_html(&html)?;
        let entries = routes
            .into_iter()
            .filter(|r| {
                src_id.is_none_or(|s| r.source_id == Some(s))
                    && dst_id.is_none_or(|d| r.destination_id == Some(d))
                    && target_date.is_none_or(|d| r.departure_on(d).is_some())
            })
            .map(|r| r.to_schedule_entry(target_date))
            .collect();
        Ok(entries)
    }

    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let _fetch_guard = self.availability_fetch_lock.lock().await;

        let source_id = query.origin.0.parse::<u64>().unwrap_or(0);
        let destination_id = query.destination.0.parse::<u64>().unwrap_or(0);
        let mut path = format!(
            "/booking?source={source_id}&destination={destination_id}&date={}&adult={}&child={}",
            query.travel_date, query.adult_count, query.child_count
        );
        if let Some(ref ret) = query.return_date {
            path.push_str(&format!("&inbound_date={ret}"));
        }

        let url = self.client.localized_url(locale, &path);
        let (final_url, body) = self
            .client
            .get_text(&url, RequestPriority::Normal, true)
            .await?;
        let parsed = match parse_search_trips(&final_url, &body) {
            Ok(v) => v,
            Err(DomainError::RateLimited { retry_after_sec }) => {
                let wait_s = self
                    .client
                    .pool()
                    .governor()
                    .record_rate_limited(retry_after_sec)
                    .await;
                return Err(DomainError::RateLimited {
                    retry_after_sec: Some(wait_s),
                });
            }
            Err(e) => return Err(e),
        };

        let catalog = StationCatalog::global();
        let src_label = catalog
            .find_by_id(source_id)
            .map(|s| s.localized_title(locale).to_string())
            .unwrap_or_else(|| query.origin.0.clone());
        let dst_label = catalog
            .find_by_id(destination_id)
            .map(|s| s.localized_title(locale).to_string())
            .unwrap_or_else(|| query.destination.0.clone());

        let interleaved = interleave_trip_options(parsed);
        let offers = interleaved
            .into_iter()
            .map(|opt| TripOffer {
                offer_id: format!("{}:{}", opt.trip_id, opt.wagon_type_id),
                mode: TransportMode::Rail,
                service_number: opt.trip_id.to_string(),
                travel_date: opt.date,
                departure_time: String::new(),
                arrival_time: String::new(),
                origin_label: src_label.clone(),
                destination_label: dst_label.clone(),
                min_price_dirham: 0,
                available_count: 1,
                details: OfferDetails::Rail(RailOfferDetails {
                    checkout_path: opt.checkout_path,
                    wagon_classes: vec![wagon_type_label(opt.wagon_type_id).to_string()],
                }),
            })
            .collect();
        Ok(offers)
    }

    async fn evaluate_offer(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        locale: Locale,
    ) -> Result<Option<u64>, DomainError> {
        let (BookingCriteria::Rail(rc), OfferDetails::Rail(rail)) = (criteria, &offer.details)
        else {
            return Ok(None);
        };
        let wagon_type_id = parse_wagon_type_from_offer_id(&offer.offer_id);
        if !rc.wagon_type_priority.is_empty()
            && !rc.wagon_type_priority.contains(&(wagon_type_id as i64))
        {
            return Ok(None);
        }

        let checkout = self.fetch_checkout(&rail.checkout_path, locale).await?;
        let Some(outbound_leg) = checkout.legs.iter().find(|l| l.key == "outbound") else {
            return Ok(None);
        };
        if allocate_seats_for_leg(outbound_leg, passengers.len(), rc, &HashSet::new()).is_err() {
            return Ok(None);
        }

        let mut total_dirham = leg_price_dirham(outbound_leg, wagon_type_id).unwrap_or(0);
        if let Some(inbound_leg) = checkout.legs.iter().find(|l| l.key == "inbound") {
            if allocate_seats_for_leg(inbound_leg, passengers.len(), rc, &HashSet::new()).is_err() {
                return Ok(None);
            }
            total_dirham += leg_price_dirham(inbound_leg, wagon_type_id).unwrap_or(0);
        }

        let mut cache = self.checkout_cache.lock().await;
        if cache.len() >= MAX_CHECKOUT_CACHE_ENTRIES {
            cache.clear();
        }
        cache.insert(rail.checkout_path.clone(), checkout);
        Ok(Some(total_dirham))
    }

    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<BookingHold, DomainError> {
        let (BookingCriteria::Rail(rc), OfferDetails::Rail(rail)) = (criteria, &offer.details)
        else {
            return Err(DomainError::InvalidForm(
                "RailwayProvider requires Rail criteria & offer".into(),
            ));
        };
        let wagon_type_id = parse_wagon_type_from_offer_id(&offer.offer_id);
        let bank = rc.preferred_bank.unwrap_or(BankKind::AltynAsyr);
        let mut excluded_seats: HashSet<(u64, u64)> = HashSet::new();

        for retry_idx in 0..=MAX_SEAT_TAKEN_RETRIES {
            let checkout = if retry_idx == 0 {
                let cached = self.checkout_cache.lock().await.remove(&rail.checkout_path);
                match cached {
                    Some(c) => c,
                    None => self.fetch_checkout(&rail.checkout_path, locale).await?,
                }
            } else {
                self.fetch_checkout(&rail.checkout_path, locale).await?
            };

            let outbound_leg = checkout
                .legs
                .iter()
                .find(|l| l.key == "outbound")
                .ok_or(DomainError::InventoryTaken)?;
            let out_alloc =
                allocate_seats_for_leg(outbound_leg, passengers.len(), rc, &excluded_seats)?;

            let mut total_dirham = leg_price_dirham(outbound_leg, wagon_type_id).unwrap_or(0);
            let (inbound_journeys, inbound_extras) =
                if let Some(inbound_leg) = checkout.legs.iter().find(|l| l.key == "inbound") {
                    let in_alloc =
                        allocate_seats_for_leg(inbound_leg, passengers.len(), rc, &excluded_seats)?;
                    total_dirham += leg_price_dirham(inbound_leg, wagon_type_id).unwrap_or(0);
                    (
                        Some(in_alloc.journey_selections),
                        Some(BookingExtras::minimal(wagon_type_id)),
                    )
                } else {
                    (None, None)
                };

            let req = CreateBookingRequest {
                passengers: passengers.iter().map(RailwayPassengerWire::from).collect(),
                contact: RailwayContactWire::from(contact),
                outbound_journeys: out_alloc.journey_selections.clone(),
                inbound_journeys,
                wagon_type_id,
                api_client: railway_api_client_for_bank(bank).to_string(),
                outbound_extras: BookingExtras::minimal(wagon_type_id),
                inbound_extras,
            };

            match self
                .call_server_action::<_, RawCreateBookingData>(
                    locale,
                    "/booking/checkout",
                    "createBooking",
                    &[req],
                )
                .await
            {
                Ok(raw) => {
                    let md_order = Url::parse(&raw.form_url).ok().and_then(|u| {
                        u.query_pairs()
                            .find(|(k, _)| k == "mdOrder")
                            .map(|(_, v)| v.to_string())
                    });
                    let summary = build_rail_hold_summary(outbound_leg, &out_alloc, total_dirham);
                    let hold_id = md_order
                        .clone()
                        .unwrap_or_else(|| format!("rail-{}", offer.offer_id));
                    return Ok(BookingHold {
                        hold_id,
                        checkout_url: raw.form_url,
                        bank,
                        md_order,
                        total_dirham,
                        expires_at_unix: None,
                        summary,
                    });
                }
                Err(DomainError::InventoryTaken) if retry_idx < MAX_SEAT_TAKEN_RETRIES => {
                    for s in out_alloc.chosen_seats {
                        excluded_seats.insert((s.train_wagon_id, s.seat_id));
                    }
                }
                Err(e) => return Err(e),
            }
        }

        Err(DomainError::InventoryTaken)
    }

    async fn cancel_booking(
        &self,
        _hold: &BookingHold,
        _locale: Locale,
    ) -> Result<(), DomainError> {
        // Unpaid railway.gov.tm holds expire automatically after ~3 minutes; no cancel endpoint exists.
        Ok(())
    }

    async fn list_tickets(&self, locale: Locale) -> Result<Vec<TicketPass>, DomainError> {
        #[derive(Serialize)]
        struct PageArgs {
            offset: u32,
            limit: u32,
        }
        let records: Vec<BookingRecord> = self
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

        let mut passes = Vec::new();
        for rec in records {
            let total_dirham = tmt_to_dirham(rec.total_price);
            for ticket in rec.tickets {
                let full_name = format!(
                    "{} {}",
                    ticket.passenger.name.as_deref().unwrap_or(""),
                    ticket.passenger.surname.as_deref().unwrap_or("")
                )
                .trim()
                .to_string();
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
                        unit_assignment: format!(
                            "{} {} · Seat {}",
                            pnr.wagon_type_title, wagon_str, pnr.seat_label
                        ),
                        total_dirham,
                        qr_payload: ticket.qr_code.clone().unwrap_or_default(),
                        status_label: format!("status:{}", pnr.status),
                    });
                }
            }
        }
        Ok(passes)
    }
}

#[async_trait]
impl AuthProvider for RailwayProvider {
    async fn request_otp(&self, phone_digits: &str, locale: Locale) -> Result<(), DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        let _: RequestOtpResult = self
            .call_server_action(locale, "/login", "requestOtp", &[local8])
            .await?;
        Ok(())
    }

    async fn verify_otp(
        &self,
        phone_digits: &str,
        otp: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        if !is_valid_otp(otp, 6) {
            return Err(DomainError::WrongOtp);
        }
        let _: () = self
            .call_server_action(locale, "/login", "verifyOtp", &[local8, otp.to_string()])
            .await?;
        self.client.pool().export_cookies_json()
    }

    async fn logout(&self, locale: Locale) -> Result<(), DomainError> {
        let empty: [serde_json::Value; 0] = [];
        self.call_server_action::<_, ()>(locale, "/me", "logout", &empty)
            .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn opt(trip_id: u64, wagon: u64) -> TripOption {
        TripOption {
            trip_id,
            wagon_type_id: wagon,
            adult: 1,
            child: 0,
            source_id: 17,
            destination_id: 4,
            date: "2026-12-01".into(),
            inbound_date: None,
            checkout_path: format!("/booking/checkout?trip={trip_id}&wagon={wagon}"),
        }
    }

    #[test]
    fn interleaves_trip_options_fairly_across_trains() {
        let input = vec![opt(100, 2), opt(100, 3), opt(200, 2), opt(200, 3)];
        let out = interleave_trip_options(input);
        let pairs: Vec<(u64, u64)> = out.iter().map(|o| (o.trip_id, o.wagon_type_id)).collect();
        assert_eq!(pairs, vec![(100, 2), (200, 2), (100, 3), (200, 3)]);
    }
}
