use std::collections::HashMap;
use std::sync::Arc;

use async_trait::async_trait;
use chrono::{Datelike, NaiveDate};
use tokio::sync::Mutex as AsyncMutex;
use url::Url;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, BookingCriteria, OfferDetails, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary, TicketPass};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, TransportMode,
};
use velox_domain::policy::trigger::ASHGABAT_OFFSET_SECS;
use velox_domain::policy::validation::normalize_turkmen_phone;
use velox_domain::ports::{AuthProvider, CaptchaPrompt, TransportProvider};
use velox_infra_http::HttpSessionPool;

use crate::airports::AirportCatalog;
use crate::booking_mapper::{
    build_create_booking_json, iso_to_mm_dd_yyyy, resolve_payment_type_code,
    split_passenger_tariffs, wire_date_to_iso,
};
use crate::config::AviationConfig;
use crate::models::{
    AvailableDatesForm, FlightSearchRequest, RawBank, RawTicketItem, TM_RESIDENT_FLAG,
    TM_TRIP_ONE_WAY, TM_TRIP_ROUND_TRIP, TM_TYPE_FLIGHT_DOMESTIC,
};
use crate::offer_mapper::{
    calculate_total_dirham, history_row_to_ticket_pass, select_matching_cabin, ticket_item_to_offer,
};
use crate::tm_client::TmClient;

const MAX_OFFER_CACHE_ENTRIES: usize = 256;

#[derive(Debug, Clone)]
struct CachedAirOffer {
    search_key: String,
    item: RawTicketItem,
    origin_code: String,
    destination_code: String,
    travel_date_iso: String,
}

/// Clean Architecture adapter for Turkmenistan Airlines domestic flights
/// (`https://turkmenistanairlines.tm/`, `typeFlight = "1"`).
pub struct AviationProvider {
    client: TmClient,
    offer_cache: AsyncMutex<HashMap<String, CachedAirOffer>>,
    bank_cache: AsyncMutex<Option<Vec<RawBank>>>,
    tm_country_id: AsyncMutex<Option<i64>>,
}

impl AviationProvider {
    pub fn new(
        config: AviationConfig,
        pool: Arc<HttpSessionPool>,
        captcha_prompt: Option<Arc<dyn CaptchaPrompt>>,
    ) -> Self {
        Self {
            client: TmClient::new(config, pool, captcha_prompt),
            offer_cache: AsyncMutex::new(HashMap::new()),
            bank_cache: AsyncMutex::new(None),
            tm_country_id: AsyncMutex::new(None),
        }
    }

    pub fn client(&self) -> &TmClient {
        &self.client
    }

    /// Authenticate a customer session (`X-Customer-Authorization`) with Turkmen phone + password.
    pub async fn login_customer(
        &self,
        phone_digits: &str,
        password: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        let full = format!("+993{local8}");
        self.client.login_customer(&full, password, locale).await
    }

    pub fn set_customer_token(&self, token: Option<String>) {
        self.client.set_customer_token(token);
    }

    fn resolve_domestic_port(raw: &str) -> Result<String, DomainError> {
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

    fn current_ashgabat_date() -> NaiveDate {
        let now = chrono::Utc::now() + chrono::TimeDelta::seconds(ASHGABAT_OFFSET_SECS as i64);
        now.date_naive()
    }

    async fn resolve_tm_country_id(&self, locale: Locale) -> i64 {
        if let Some(cached) = *self.tm_country_id.lock().await {
            return cached;
        }
        if let Ok(countries) = self.client.fetch_countries(locale).await {
            if let Some(tm) = countries.iter().find(|c| {
                c.dial_code.contains("993")
                    || c.name.to_lowercase().contains("turkmen")
                    || c.name.to_lowercase().contains("türkmen")
            }) {
                *self.tm_country_id.lock().await = Some(tm.id);
                return tm.id;
            }
        }
        1
    }

    async fn resolve_payment_type(&self, bank: BankKind, locale: Locale) -> String {
        let mut guard = self.bank_cache.lock().await;
        if guard.is_none() {
            if let Ok(banks) = self.client.fetch_banks(locale).await {
                *guard = Some(banks);
            }
        }
        let banks = guard.as_deref().unwrap_or(&[]);
        resolve_payment_type_code(bank, banks)
    }
}

#[async_trait]
impl TransportProvider for AviationProvider {
    fn mode(&self) -> TransportMode {
        TransportMode::Air
    }

    /// Validates guest/app search session (`api_token`), keeping phone credentials untouched.
    async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        self.client.ensure_api_token(locale).await?;
        Ok(true)
    }

    /// Validates customer-authenticated booking session (`X-Customer-Authorization`).
    async fn check_booking_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        self.client.ensure_api_token(locale).await?;
        self.client.check_customer_info(locale).await
    }

    async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError> {
        let origin_code = Self::resolve_domestic_port(&query.origin.0)?;
        let dest_code = Self::resolve_domestic_port(&query.destination.0)?;

        let dep_date = NaiveDate::parse_from_str(query.departure_date.trim(), "%Y-%m-%d")
            .map_err(|_| DomainError::InvalidForm("invalid departure_date".into()))?;
        let month_first = dep_date.with_day(1).unwrap_or(dep_date);
        let depart_month_mm_dd_yyyy = month_first.format("%m/%d/%Y").to_string();

        let form = AvailableDatesForm {
            depart_port: origin_code.clone(),
            arrival_port: dest_code.clone(),
            depart_month_mm_dd_yyyy,
            resident: TM_RESIDENT_FLAG.to_string(),
            trip_type: if query.return_date.is_some() {
                TM_TRIP_ROUND_TRIP.to_string()
            } else {
                TM_TRIP_ONE_WAY.to_string()
            },
            adult: "1".to_string(),
            child: "0".to_string(),
            infant: "0".to_string(),
            type_flight: TM_TYPE_FLIGHT_DOMESTIC.to_string(),
            key: String::new(),
            captcha_api: String::new(),
        };

        let map = self.client.fetch_available_dates(form, locale).await?;
        let catalog = AirportCatalog::global();
        let origin_label = catalog
            .find_by_code(&origin_code)
            .map(|a| a.localized_title(locale).to_string())
            .unwrap_or_else(|| origin_code.clone());
        let dest_label = catalog
            .find_by_code(&dest_code)
            .map(|a| a.localized_title(locale).to_string())
            .unwrap_or_else(|| dest_code.clone());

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
        Ok(entries.into_iter().map(|(_, e)| e).collect())
    }

    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let origin_code = Self::resolve_domestic_port(&query.origin.0)?;
        let dest_code = Self::resolve_domestic_port(&query.destination.0)?;
        let depart_date = iso_to_mm_dd_yyyy(&query.travel_date)?;
        let arrival_date = match &query.return_date {
            Some(rt) if !rt.trim().is_empty() => Some(iso_to_mm_dd_yyyy(rt)?),
            _ => None,
        };
        let trip_type = if arrival_date.is_some() {
            TM_TRIP_ROUND_TRIP
        } else {
            TM_TRIP_ONE_WAY
        };

        let req = FlightSearchRequest {
            trip_type: trip_type.to_string(),
            resident: TM_RESIDENT_FLAG.to_string(),
            depart_port: origin_code.clone(),
            arrival_port: dest_code.clone(),
            depart_date,
            arrival_date,
            adult: query.adult_count.max(1).to_string(),
            child: query.child_count.to_string(),
            infant: query.infant_count.to_string(),
            type_flight: TM_TYPE_FLIGHT_DOMESTIC.to_string(),
            key: String::new(),
            captcha_api: String::new(),
        };

        let data = self.client.search_flights(req, locale).await?;
        let items = data
            .result
            .and_then(|r| r.depart)
            .map(|d| d.selected_date)
            .unwrap_or_default();

        let mut offers = Vec::new();
        let mut cache = self.offer_cache.lock().await;
        if cache.len() >= MAX_OFFER_CACHE_ENTRIES {
            cache.clear();
        }
        for item in items {
            if let Some(offer) =
                ticket_item_to_offer(&item, &query.travel_date, &origin_code, &dest_code)
            {
                cache.insert(
                    offer.offer_id.clone(),
                    CachedAirOffer {
                        search_key: data.search_key.clone(),
                        item,
                        origin_code: origin_code.clone(),
                        destination_code: dest_code.clone(),
                        travel_date_iso: offer.travel_date.clone(),
                    },
                );
                offers.push(offer);
            }
        }
        Ok(offers)
    }

    async fn evaluate_offer(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        _locale: Locale,
    ) -> Result<Option<u64>, DomainError> {
        let (BookingCriteria::Air(ac), OfferDetails::Air(air)) = (criteria, &offer.details) else {
            return Ok(None);
        };
        if !criteria.matches_offer(offer) {
            return Ok(None);
        }

        let today = Self::current_ashgabat_date();
        let split = split_passenger_tariffs(passengers, today)?;
        let seated = split.seated_count();

        let cached = self.offer_cache.lock().await.get(&offer.offer_id).cloned();
        if let Some(entry) = cached {
            let Some(bc) = select_matching_cabin(&entry.item, ac, seated) else {
                return Ok(None);
            };
            return Ok(Some(calculate_total_dirham(bc, &split)));
        }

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
                return Ok(Some(c.price_dirham * (seated as u64)));
            }
        }
        Ok(None)
    }

    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<BookingHold, DomainError> {
        let BookingCriteria::Air(ac) = criteria else {
            return Err(DomainError::InvalidForm(
                "AviationProvider requires Air criteria".into(),
            ));
        };
        if passengers.is_empty() {
            return Err(DomainError::InvalidForm(
                "at least one passenger is required".into(),
            ));
        }

        let cached = self
            .offer_cache
            .lock()
            .await
            .get(&offer.offer_id)
            .cloned()
            .ok_or(DomainError::InventoryTaken)?;

        let today = Self::current_ashgabat_date();
        let split = split_passenger_tariffs(passengers, today)?;
        let seated = split.seated_count();

        let bc =
            select_matching_cabin(&cached.item, ac, seated).ok_or(DomainError::InventoryTaken)?;
        let total_dirham = calculate_total_dirham(bc, &split);

        let bank = ac.preferred_bank.unwrap_or(BankKind::AltynAsyr);
        let payment_type = self.resolve_payment_type(bank, locale).await;
        let citizen_country_id = self.resolve_tm_country_id(locale).await;

        let payload = build_create_booking_json(
            &cached.search_key,
            "",
            "",
            cached.item.search_id,
            bc.booking_class_id,
            &payment_type,
            &split,
            contact,
            citizen_country_id,
            today,
        )?;

        let summary_res = self.client.create_booking(payload, locale).await?;
        if summary_res.checkout_url.trim().is_empty() {
            let msg = if summary_res.message.trim().is_empty() {
                "CreateBooking returned empty checkoutUrl".to_string()
            } else {
                summary_res.message
            };
            return Err(DomainError::Protocol(msg));
        }

        let md_order = Url::parse(&summary_res.checkout_url).ok().and_then(|u| {
            u.query_pairs()
                .find(|(k, _)| k == "mdOrder")
                .map(|(_, v)| v.to_string())
        });
        let hold_id = md_order
            .clone()
            .unwrap_or_else(|| format!("air-{}-{}", cached.item.search_id, bc.booking_class_id));

        Ok(BookingHold {
            hold_id,
            checkout_url: summary_res.checkout_url,
            bank,
            md_order,
            total_dirham,
            expires_at_unix: None,
            summary: HoldSummary {
                mode: TransportMode::Air,
                service_number: offer.service_number.clone(),
                origin: cached.origin_code,
                destination: cached.destination_code,
                departure_at: format!("{} {}", cached.travel_date_iso, offer.departure_time),
                arrival_at: offer.arrival_time.clone(),
                unit_label: format!("{} · {}", bc.cabin, offer.service_number),
                total_dirham,
                pnr_or_booking_code: None,
            },
        })
    }

    async fn cancel_booking(
        &self,
        _hold: &BookingHold,
        _locale: Locale,
    ) -> Result<(), DomainError> {
        Ok(())
    }

    async fn list_tickets(&self, locale: Locale) -> Result<Vec<TicketPass>, DomainError> {
        let rows = self.client.fetch_booking_list(1, 20, locale).await?;
        Ok(rows.into_iter().map(history_row_to_ticket_pass).collect())
    }
}

#[async_trait]
impl AuthProvider for AviationProvider {
    async fn request_otp(&self, phone_digits: &str, _locale: Locale) -> Result<(), DomainError> {
        let _ = normalize_turkmen_phone(phone_digits)?;
        Ok(())
    }

    async fn verify_otp(
        &self,
        phone_digits: &str,
        password_or_secret: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        self.login_customer(phone_digits, password_or_secret, locale)
            .await
    }

    async fn logout(&self, _locale: Locale) -> Result<(), DomainError> {
        self.client.set_customer_token(None);
        Ok(())
    }
}
