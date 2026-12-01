use std::sync::{Arc, RwLock};

use async_trait::async_trait;
use serde::de::DeserializeOwned;
use serde::Serialize;
use tokio::sync::Mutex as AsyncMutex;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BookingCriteria, TripOffer};
use velox_domain::model::passenger::{ContactInfo, PassengerInput};
use velox_domain::model::ticket::{BookingHold, TicketPass};
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, RouteQuery, ScheduleEntry, TransportMode,
};
use velox_domain::policy::validation::{is_valid_otp, normalize_turkmen_phone};
use velox_domain::ports::{AuthProvider, TransportProvider};
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::booking_helpers::filter_schedule_entries;
use crate::client::RailwayClient;
use crate::hybrid_checkout::{
    check_hybrid_session_alive, evaluate_hybrid_offer, list_hybrid_tickets,
    search_hybrid_availability,
};
use crate::hybrid_helpers::{
    create_hybrid_booking_hold, fetch_hybrid_checkout, should_fallback_to_web, CheckoutCache,
    HybridTransport, RailTransportMode,
};
use crate::live_availability::{
    check_mobile_live_availability, check_rail_live_availability, RailLiveTripAvailability,
};
use crate::mobile_client::{
    RailwayMobileClient, TokenPersistHook, DEFAULT_RAILWAY_MOBILE_BASE_URL,
};
use crate::models::{CheckoutPageData, RequestOtpResult, SavedPassenger};
use crate::schedule::parse_schedule_html;

pub use crate::booking_helpers::interleave_trip_options;
pub use crate::client::DEFAULT_RAILWAY_BASE_URL;

/// Dual-transport adapter for Turkmenistan Railways (`railway.gov.tm` Web + `api.railway.gov.tm/v2/`).
pub struct RailwayProvider {
    client: RailwayClient,
    mobile_client: RailwayMobileClient,
    transport_mode: RwLock<RailTransportMode>,
    availability_fetch_lock: AsyncMutex<()>,
    checkout_cache: AsyncMutex<CheckoutCache>,
}

impl RailwayProvider {
    pub fn new(base_url: Option<&str>, pool: Arc<HttpSessionPool>) -> Self {
        let mobile_url = if base_url.is_none() {
            Some(DEFAULT_RAILWAY_MOBILE_BASE_URL)
        } else {
            None
        };
        Self::new_with_urls(base_url, mobile_url, pool)
    }

    pub fn new_with_urls(
        web_base_url: Option<&str>,
        mobile_base_url: Option<&str>,
        pool: Arc<HttpSessionPool>,
    ) -> Self {
        Self {
            client: RailwayClient::new(web_base_url, Arc::clone(&pool)),
            mobile_client: RailwayMobileClient::new(mobile_base_url, pool),
            transport_mode: RwLock::new(RailTransportMode::Auto),
            availability_fetch_lock: AsyncMutex::new(()),
            checkout_cache: AsyncMutex::new(CheckoutCache::default()),
        }
    }

    pub fn transport_mode(&self) -> RailTransportMode {
        self.transport_mode
            .read()
            .map(|g| *g)
            .unwrap_or(RailTransportMode::Auto)
    }

    pub fn set_transport_mode(&self, mode: RailTransportMode) {
        if let Ok(mut g) = self.transport_mode.write() {
            *g = mode;
        }
    }

    pub fn set_mobile_token_persist_hook(&self, hook: Option<TokenPersistHook>) {
        self.mobile_client.set_token_persist_hook(hook);
    }

    pub fn import_mobile_tokens_json(&self, raw: &str) -> Result<(), DomainError> {
        self.mobile_client.import_tokens_json(raw)
    }

    pub fn export_mobile_tokens_json(&self) -> Result<Option<String>, DomainError> {
        self.mobile_client.export_tokens_json()
    }

    pub fn has_mobile_session(&self) -> bool {
        self.mobile_client.has_tokens()
    }

    pub fn mobile_cooldown_remaining_sec(&self) -> u64 {
        self.mobile_client.cooldown_remaining_sec()
    }

    pub async fn request_mobile_otp(
        &self,
        phone_digits: &str,
        locale: Locale,
    ) -> Result<(), DomainError> {
        self.mobile_client.request_otp(phone_digits, locale).await
    }

    pub async fn verify_mobile_otp(
        &self,
        phone_digits: &str,
        otp: &str,
        locale: Locale,
    ) -> Result<String, DomainError> {
        let pair = self
            .mobile_client
            .verify_otp(phone_digits, otp, locale)
            .await?;
        serde_json::to_string(&pair)
            .map_err(|e| DomainError::Internal(format!("serialize mobile tokens: {e}")))
    }

    pub async fn logout_mobile(&self, locale: Locale) -> Result<(), DomainError> {
        self.mobile_client.logout(locale).await
    }

    fn prefer_mobile(&self) -> bool {
        match self.transport_mode() {
            RailTransportMode::MobileApi => self.mobile_client.is_configured(),
            RailTransportMode::Web => false,
            RailTransportMode::Auto => self.mobile_client.has_tokens(),
        }
    }

    fn allow_web_fallback(&self) -> bool {
        self.transport_mode() == RailTransportMode::Auto
    }

    fn hybrid_ctx(&self) -> HybridTransport<'_> {
        HybridTransport {
            web_client: &self.client,
            mobile_client: &self.mobile_client,
            checkout_cache: &self.checkout_cache,
            prefer_mobile: self.prefer_mobile(),
            allow_web_fallback: self.allow_web_fallback(),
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
        fetch_hybrid_checkout(&self.hybrid_ctx(), checkout_path, locale).await
    }

    pub async fn list_saved_passengers(
        &self,
        locale: Locale,
    ) -> Result<Vec<SavedPassenger>, DomainError> {
        if self.prefer_mobile() {
            match self.mobile_client.list_saved_passengers(locale).await {
                Ok(list) => return Ok(list),
                Err(e) if self.allow_web_fallback() && should_fallback_to_web(&e) => {}
                Err(e) => return Err(e),
            }
        }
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
        if self.prefer_mobile() {
            match check_mobile_live_availability(
                &self.mobile_client,
                source_id,
                destination_id,
                date,
                locale,
            )
            .await
            {
                Ok(v) => return Ok(v),
                Err(e) if self.allow_web_fallback() && should_fallback_to_web(&e) => {}
                Err(e) => return Err(e),
            }
        }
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
        check_hybrid_session_alive(&self.hybrid_ctx(), locale).await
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
        let routes = parse_schedule_html(&html)?;
        Ok(filter_schedule_entries(routes, query))
    }

    async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let _fetch_guard = self.availability_fetch_lock.lock().await;
        search_hybrid_availability(&self.hybrid_ctx(), query, locale).await
    }

    async fn evaluate_offer(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        locale: Locale,
    ) -> Result<Option<u64>, DomainError> {
        let BookingCriteria::Rail(rc) = criteria else {
            return Ok(None);
        };
        evaluate_hybrid_offer(&self.hybrid_ctx(), offer, rc, passengers, locale).await
    }

    async fn create_booking_hold(
        &self,
        offer: &TripOffer,
        criteria: &BookingCriteria,
        passengers: &[PassengerInput],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<BookingHold, DomainError> {
        let BookingCriteria::Rail(rc) = criteria else {
            return Err(DomainError::InvalidForm(
                "RailwayProvider requires Rail criteria & offer".into(),
            ));
        };
        create_hybrid_booking_hold(&self.hybrid_ctx(), offer, rc, passengers, contact, locale).await
    }

    async fn cancel_booking(
        &self,
        _hold: &BookingHold,
        _locale: Locale,
    ) -> Result<(), DomainError> {
        Ok(())
    }

    async fn list_tickets(&self, locale: Locale) -> Result<Vec<TicketPass>, DomainError> {
        list_hybrid_tickets(&self.hybrid_ctx(), locale).await
    }
}

#[async_trait]
impl AuthProvider for RailwayProvider {
    async fn request_otp(&self, phone_digits: &str, locale: Locale) -> Result<(), DomainError> {
        if self.transport_mode() == RailTransportMode::MobileApi {
            return self.request_mobile_otp(phone_digits, locale).await;
        }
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
        if self.transport_mode() == RailTransportMode::MobileApi {
            return self.verify_mobile_otp(phone_digits, otp, locale).await;
        }
        let local8 = normalize_turkmen_phone(phone_digits)?;
        if !is_valid_otp(otp, 6) {
            return Err(DomainError::WrongOtp);
        }
        let _: serde_json::Value = self
            .call_server_action(locale, "/login", "verifyOtp", &[local8, otp.to_string()])
            .await?;
        self.client.pool().export_cookies_json()
    }

    async fn logout(&self, locale: Locale) -> Result<(), DomainError> {
        if self.transport_mode() == RailTransportMode::MobileApi {
            return self.logout_mobile(locale).await;
        }
        let empty: [serde_json::Value; 0] = [];
        let _ = self
            .call_server_action::<_, serde_json::Value>(locale, "/me", "logout", &empty)
            .await;
        if self.has_mobile_session() {
            let _ = self.logout_mobile(locale).await;
        }
        Ok(())
    }
}
