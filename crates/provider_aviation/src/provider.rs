use std::collections::HashMap;
use std::sync::Arc;

use async_trait::async_trait;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BookingCriteria, OfferDetails, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold, TicketPass};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, SearchQuota, TransportMode,
};
use velox_domain::policy::validation::normalize_turkmen_phone;
use velox_domain::ports::{AuthProvider, CaptchaPrompt, TransportProvider};
use velox_infra_http::HttpSessionPool;

use crate::airports::Airport;
use crate::booking_mapper::{
    iso_to_mm_dd_yyyy, resolve_payment_type_code, split_passenger_tariffs,
};
use crate::config::AviationConfig;
use crate::drct_client::DrctClient;
use crate::intl_reach::{Reach, ReachBook};
use crate::intl_routing::{
    create_drct_hold, create_tr_hold, search_intl_fallback_offers, select_drct_cabin_totals,
    IntlReach,
};
use crate::models::{
    FlightSearchRequest, RawBank, RawCountry, TM_RESIDENT_FLAG, TM_TRIP_ONE_WAY,
    TM_TRIP_ROUND_TRIP, TM_TYPE_FLIGHT_DOMESTIC, TM_TYPE_FLIGHT_EXTERNAL,
};
use crate::offer_mapper::history_row_to_ticket_pass;
use crate::provider_helpers::{
    current_ashgabat_date, evaluate_uncached_air_offer, execute_schedule_search,
    fetch_ports_with_fallback, is_domestic_route, resolve_port,
};
use crate::tm_booking::{
    cache_tm_offers_into, create_tm_booking_hold, evaluate_tm_cached, CachedAirOffer,
    MAX_OFFER_CACHE_ENTRIES,
};
use crate::tm_client::TmClient;
use crate::tr_client::TrClient;

/// Clean Architecture adapter for Turkmenistan Airlines domestic (`.tm` `typeFlight = "1"`)
/// and international routes (`.tm` external `typeFlight = "2"`, `.com` DRCT NDC, `.tr` fallback).
pub struct AviationProvider {
    config: AviationConfig,
    client: TmClient,
    drct_client: DrctClient,
    tr_client: TrClient,
    offer_cache: AsyncMutex<HashMap<String, CachedAirOffer>>,
    bank_cache: AsyncMutex<Option<Vec<RawBank>>>,
    countries_cache: AsyncMutex<Option<Vec<RawCountry>>>,
    /// Which international fallback domains were unreachable recently (#149).
    reach: AsyncMutex<ReachBook>,
}

impl AviationProvider {
    pub fn new(
        config: AviationConfig,
        pool: Arc<HttpSessionPool>,
        captcha_prompt: Option<Arc<dyn CaptchaPrompt>>,
    ) -> Self {
        Self {
            client: TmClient::new(config.clone(), pool.clone(), captcha_prompt),
            drct_client: DrctClient::new(config.clone(), pool.clone()),
            tr_client: TrClient::new(config.clone(), pool),
            config,
            offer_cache: AsyncMutex::new(HashMap::new()),
            bank_cache: AsyncMutex::new(None),
            countries_cache: AsyncMutex::new(None),
            reach: AsyncMutex::new(ReachBook::new()),
        }
    }

    pub fn client(&self) -> &TmClient {
        &self.client
    }

    pub async fn fetch_ports_for_scope(
        &self,
        is_domestic: bool,
        from_port: Option<&str>,
        locale: Locale,
    ) -> Vec<Airport> {
        fetch_ports_with_fallback(
            &self.client,
            &self.drct_client,
            &self.config,
            is_domestic,
            from_port,
            locale,
        )
        .await
    }

    pub async fn login_customer(
        &self,
        phone_digits: &str,
        password: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        let candidates = [format!("+993{local8}"), format!("993{local8}"), local8];
        let mut last_err = DomainError::InvalidCredentials;
        for candidate in candidates {
            match self
                .client
                .login_customer(&candidate, password, locale)
                .await
            {
                Ok(tok) => return Ok(tok),
                Err(
                    err @ (DomainError::InvalidForm(_)
                    | DomainError::UserNotFound
                    | DomainError::InvalidCredentials),
                ) => {
                    last_err = err;
                }
                Err(err) => return Err(err),
            }
        }
        Err(last_err)
    }

    pub fn set_customer_token(&self, token: Option<String>) {
        self.client.set_customer_token(token);
    }

    pub fn last_diagnostic(&self) -> Option<String> {
        self.client.last_diagnostic()
    }

    async fn resolve_countries(&self, locale: Locale) -> (Vec<RawCountry>, i64) {
        let mut guard = self.countries_cache.lock().await;
        if guard.is_none() {
            if let Ok(countries) = self.client.fetch_countries(locale).await {
                *guard = Some(countries);
            }
        }
        let list = guard.clone().unwrap_or_default();
        let tm_id = list
            .iter()
            .find(|c| {
                c.dial_code.contains("993")
                    || c.name.to_lowercase().contains("turkmen")
                    || c.name.to_lowercase().contains("türkmen")
            })
            .map(|c| c.id)
            .unwrap_or(1);
        (list, tm_id)
    }

    async fn resolve_payment_type(&self, bank: BankKind, locale: Locale) -> String {
        let mut guard = self.bank_cache.lock().await;
        if guard.is_none() {
            if let Ok(banks) = self.client.fetch_banks(locale).await {
                *guard = Some(banks);
            }
        }
        resolve_payment_type_code(bank, guard.as_deref().unwrap_or(&[]))
    }
}

#[async_trait]
impl TransportProvider for AviationProvider {
    fn mode(&self) -> TransportMode {
        TransportMode::Air
    }

    async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        self.client.ensure_api_token(locale).await?;
        // `GetAirAvailability` and the monthly calendar answer `330 {"message":
        // "You must login"}` without a customer token, so an api-token-only
        // "session" is not alive for air at all (#146).
        Ok(self.client.customer_token().is_some())
    }

    /// Server-side search quota (`personSearch`), read-only and non-fatal.
    async fn fetch_search_quota(&self, locale: Locale) -> Result<Option<SearchQuota>, DomainError> {
        Ok(self
            .client
            .fetch_search_quota(locale)
            .await?
            .map(|raw| SearchQuota {
                internal: raw.internal,
                external: raw.external,
            }))
    }

    async fn check_booking_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        if self.client.customer_token().is_none() {
            return Ok(false);
        }
        self.client.ensure_api_token(locale).await?;
        self.client.check_customer_info(locale).await
    }

    async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError> {
        execute_schedule_search(&self.client, &self.drct_client, &self.config, query, locale).await
    }

    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let origin_code = resolve_port(&query.origin.0)?;
        let dest_code = resolve_port(&query.destination.0)?;
        let is_domestic = is_domestic_route(&origin_code, &dest_code);

        let depart_date = iso_to_mm_dd_yyyy(&query.travel_date)?;
        let arrival_date = match &query.return_date {
            Some(rt) if !rt.trim().is_empty() => Some(iso_to_mm_dd_yyyy(rt)?),
            _ => None,
        };
        let req = FlightSearchRequest {
            trip_type: if arrival_date.is_some() {
                TM_TRIP_ROUND_TRIP
            } else {
                TM_TRIP_ONE_WAY
            }
            .into(),
            resident: TM_RESIDENT_FLAG.into(),
            depart_port: origin_code.clone(),
            arrival_port: dest_code.clone(),
            depart_date,
            arrival_date,
            adult: query.adult_count.max(1).to_string(),
            child: query.child_count.to_string(),
            infant: query.infant_count.to_string(),
            type_flight: if is_domestic {
                TM_TYPE_FLIGHT_DOMESTIC
            } else {
                TM_TYPE_FLIGHT_EXTERNAL
            }
            .into(),
            key: String::new(),
            captcha_api: String::new(),
        };

        let mut last_err = None;
        match self.client.search_flights(req, locale).await {
            Ok(data) => {
                let mut cache = self.offer_cache.lock().await;
                let offers = cache_tm_offers_into(
                    &mut cache,
                    query,
                    &origin_code,
                    &dest_code,
                    !is_domestic,
                    data,
                    self.config.currency_rates,
                );
                if !offers.is_empty() || is_domestic {
                    return Ok(offers);
                }
            }
            Err(err) if is_domestic => return Err(err),
            Err(err) => last_err = Some(err),
        }

        // Translate the remembered failures into "try / skip" (#149).
        let now = std::time::Instant::now();
        let reach = {
            let book = self.reach.lock().await;
            IntlReach {
                com: book.check("com", now),
                tr: book.check("tr", now),
            }
        };
        let (pairs, outcome) = search_intl_fallback_offers(
            &self.drct_client,
            &self.tr_client,
            &self.config,
            query,
            &origin_code,
            &dest_code,
            locale,
            last_err,
            reach,
        )
        .await?;
        {
            let now = std::time::Instant::now();
            let mut book = self.reach.lock().await;
            for domain in &outcome.unreachable {
                book.mark_down(domain, now);
            }
            // A domain we actually tried and that was *not* a transport failure
            // answered us (even with an HTTP error), so it is reachable again.
            for (name, reach) in [("com", reach.com), ("tr", reach.tr)] {
                let attempted = reach == Reach::Try;
                let failed = outcome.unreachable.contains(&name);
                if attempted && !failed {
                    book.mark_alive(name);
                }
            }
            self.client.record_diagnostic(book.describe(now));
        }

        let mut cache = self.offer_cache.lock().await;
        if cache.len() >= MAX_OFFER_CACHE_ENTRIES {
            cache.clear();
        }
        let mut offers = Vec::with_capacity(pairs.len());
        for (offer, cached) in pairs {
            cache.insert(offer.offer_id.clone(), cached);
            offers.push(offer);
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
        let split = split_passenger_tariffs(passengers, current_ashgabat_date())?;
        let seated = split.seated_count();
        let cached = self.offer_cache.lock().await.get(&offer.offer_id).cloned();
        let total = match cached {
            Some(CachedAirOffer::Tm {
                item, return_item, ..
            }) => evaluate_tm_cached(&item, return_item.as_ref(), ac, &split),
            Some(CachedAirOffer::ComDrct { trip_offer, .. })
            | Some(CachedAirOffer::TrPortal { trip_offer, .. }) => {
                select_drct_cabin_totals(&trip_offer, ac, &split).map(|t| t.0)
            }
            None => evaluate_uncached_air_offer(air, ac, seated),
        };
        Ok(total)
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
        let split = split_passenger_tariffs(passengers, current_ashgabat_date())?;

        match cached {
            CachedAirOffer::ComDrct {
                raw_offer_id,
                trip_offer,
            } => {
                create_drct_hold(
                    &self.drct_client,
                    &raw_offer_id,
                    &trip_offer,
                    ac,
                    passengers,
                    &split,
                    contact,
                    locale,
                    self.config.currency_rates,
                )
                .await
            }
            CachedAirOffer::TrPortal {
                flight_id,
                trip_offer,
            } => {
                create_tr_hold(
                    &self.tr_client,
                    &flight_id,
                    &trip_offer,
                    ac,
                    passengers,
                    &split,
                    contact,
                    locale,
                )
                .await
            }
            CachedAirOffer::Tm {
                search_key,
                item,
                return_item,
                origin_code,
                destination_code,
                travel_date_iso,
                is_external,
            } => {
                let bank = ac.preferred_bank.unwrap_or(BankKind::AltynAsyr);
                let payment_type = self.resolve_payment_type(bank, locale).await;
                let (countries, default_tm_country_id) = self.resolve_countries(locale).await;
                create_tm_booking_hold(
                    &self.client,
                    offer,
                    ac,
                    &split,
                    contact,
                    &payment_type,
                    &countries,
                    default_tm_country_id,
                    locale,
                    &search_key,
                    &item,
                    return_item.as_ref(),
                    origin_code,
                    destination_code,
                    travel_date_iso,
                    is_external,
                )
                .await
            }
        }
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
