use std::collections::{HashMap, HashSet};
use std::sync::Arc;

use async_trait::async_trait;
use chrono::NaiveDate;
use serde::de::DeserializeOwned;
use serde::Serialize;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BookingCriteria, OfferDetails, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold, TicketPass};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, TransportMode,
};
use velox_domain::policy::validation::{is_valid_otp, normalize_turkmen_phone};
use velox_domain::ports::{AuthProvider, TransportProvider};
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::booking_helpers::{
    build_hold_from_form_url, leg_price_dirham, map_records_to_passes, map_trip_options_to_offers,
    parse_wagon_type_from_offer_id,
};
use crate::client::RailwayClient;
use crate::live_availability::{check_rail_live_availability, RailLiveTripAvailability};
use crate::models::{
    railway_api_client_for_bank, BookingExtras, BookingRecord, CheckoutPageData,
    CreateBookingRequest, RailwayContactWire, RailwayPassengerWire, RawCreateBookingData,
    RequestOtpResult, SavedPassenger,
};
use crate::rsc_parser::{is_login_redirect, parse_search_trips};
use crate::schedule::parse_schedule_html;
use crate::seat_allocator::allocate_seats_for_leg;

pub use crate::booking_helpers::interleave_trip_options;
pub use crate::client::DEFAULT_RAILWAY_BASE_URL;

const MAX_SEAT_TAKEN_RETRIES: usize = 3;
const MAX_CHECKOUT_CACHE_ENTRIES: usize = 128;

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

    pub async fn check_live_availability(
        &self,
        source_id: u64,
        destination_id: u64,
        date: &str,
        locale: Locale,
    ) -> Result<Vec<RailLiveTripAvailability>, DomainError> {
        let _fetch_guard = self.availability_fetch_lock.lock().await;
        check_rail_live_availability(&self.client, source_id, destination_id, date, locale).await
    }

    pub fn has_auth_cookies(&self) -> bool {
        self.client
            .pool()
            .has_any_cookie(&["rws_access", "rws_refresh", "rws_session"])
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

        Ok(map_trip_options_to_offers(
            parsed,
            source_id,
            destination_id,
            &query.origin.0,
            &query.destination.0,
            locale,
        ))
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
                    return Ok(build_hold_from_form_url(
                        raw.form_url,
                        &offer.offer_id,
                        bank,
                        outbound_leg,
                        &out_alloc,
                        total_dirham,
                    ));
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
        Ok(map_records_to_passes(records))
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
