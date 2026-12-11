use std::collections::HashMap;
use std::path::Path;
use std::sync::Arc;

use parking_lot::Mutex;
use tokio_util::sync::CancellationToken;
use velox_application::auth_coordinator::AuthCoordinator;
use velox_application::registry::ProviderRegistry;
use velox_application::search_service::SearchService;
use velox_application::sniper_runner::SniperRunner;
use velox_domain::model::ticket::BankKind;
use velox_domain::ports::{TaskRepository, TransportProvider};
use velox_infra_http::{HttpSessionPool, SystemClock};
use velox_infra_sqlite::{FieldCrypto, SqliteTaskRepository};
use velox_payment_gateway::gateway::TurkmenBankGateway;
use velox_provider_aviation::{AviationConfig, AviationProvider};
use velox_provider_railway::provider::{RailwayProvider, DEFAULT_RAILWAY_BASE_URL};
use velox_provider_railway::RailTransportMode;

use crate::callbacks::{FfiCaptchaSolver, FfiNativeHttpTransport, NativeHttpAdapter};
use crate::dto_common::{
    FfiAirport, FfiLicenseRequest, FfiLicenseState, FfiLocale, FfiScheduleEntry, FfiSessionSecrets,
    FfiStation, FfiWagonLayout,
};
use crate::dto_offers::FfiRailTransportMode;
use crate::dto_tasks::FfiTaskLogEntry;
use crate::engine_helpers::{
    configure_license_sync, get_air_timetable_sync, get_airports_sync, get_all_stations_sync,
    get_logs_sync, get_wagon_layout_sync, normalize_phone_sync, search_stations_sync,
    validate_luhn_pan_sync, DynamicPromptHolder,
};
use crate::error::FfiError;
use crate::license_ops::LicenseGuard;

pub const KV_RAIL_COOKIES: &str = "rail_cookies_json";
pub const KV_RAIL_MOBILE_TOKENS: &str = "rail_mobile_tokens_json";
pub const KV_RAIL_TRANSPORT_MODE: &str = "rail_transport_mode";
pub const KV_AIR_CUSTOMER_TOKEN: &str = "air_customer_token";

#[uniffi::export]
pub fn normalize_phone(raw: String) -> Result<String, FfiError> {
    normalize_phone_sync(raw)
}

#[uniffi::export]
pub fn validate_luhn_pan(pan: String) -> bool {
    validate_luhn_pan_sync(pan)
}

#[uniffi::export]
pub fn search_stations(query: String, locale: FfiLocale) -> Vec<FfiStation> {
    search_stations_sync(query, locale)
}

#[uniffi::export]
pub fn get_all_stations() -> Vec<FfiStation> {
    get_all_stations_sync()
}

#[uniffi::export]
pub fn get_wagon_layout(layout_code: String) -> Option<FfiWagonLayout> {
    get_wagon_layout_sync(layout_code)
}

#[uniffi::export]
pub fn get_airports() -> Vec<FfiAirport> {
    get_airports_sync()
}

#[uniffi::export]
pub fn get_air_timetable(
    origin: String,
    destination: String,
    date_iso: Option<String>,
    locale: FfiLocale,
) -> Vec<FfiScheduleEntry> {
    get_air_timetable_sync(origin, destination, date_iso, locale)
}

#[derive(uniffi::Object)]
pub struct VeloxEngine {
    pub(crate) storage: Arc<SqliteTaskRepository>,
    pub(crate) rail_pool: Arc<HttpSessionPool>,
    pub(crate) air_pool: Arc<HttpSessionPool>,
    pub(crate) railway: Arc<RailwayProvider>,
    pub(crate) aviation: Arc<AviationProvider>,
    pub(crate) registry: Arc<ProviderRegistry>,
    pub(crate) search: SearchService,
    pub(crate) runner: SniperRunner,
    pub(crate) captcha_prompt: DynamicPromptHolder,
    pub(crate) active_cancels: Mutex<HashMap<i64, CancellationToken>>,
    pub(crate) license: LicenseGuard,
}

impl VeloxEngine {
    fn build(
        storage: SqliteTaskRepository,
        railway_base_url: Option<&str>,
        aviation_base_url: Option<&str>,
    ) -> Result<Arc<Self>, FfiError> {
        let storage = Arc::new(storage);
        let rail_pool = Arc::new(HttpSessionPool::new()?);
        let air_pool = Arc::new(HttpSessionPool::new()?);

        if let Ok(Some(cookies)) = storage.get_kv(KV_RAIL_COOKIES) {
            if !cookies.trim().is_empty() {
                let _ = rail_pool.import_cookies_json(&cookies);
            }
        }

        let captcha_prompt = DynamicPromptHolder::default();
        let railway = Arc::new(RailwayProvider::new(
            railway_base_url,
            Arc::clone(&rail_pool),
        ));

        if let Ok(Some(tokens)) = storage.get_kv(KV_RAIL_MOBILE_TOKENS) {
            if !tokens.trim().is_empty() {
                let _ = railway.import_mobile_tokens_json(&tokens);
            }
        }
        if let Ok(Some(mode_str)) = storage.get_kv(KV_RAIL_TRANSPORT_MODE) {
            railway.set_transport_mode(RailTransportMode::from_str_lossy(&mode_str));
        }

        let mut air_cfg = AviationConfig::default();
        if let Some(url) = aviation_base_url {
            if !url.trim().is_empty() {
                air_cfg.base_url = url.trim().to_string();
            }
        }
        let aviation = Arc::new(AviationProvider::new(
            air_cfg,
            Arc::clone(&air_pool),
            Some(captcha_prompt.as_port()),
        ));

        if let Ok(Some(token)) = storage.get_kv(KV_AIR_CUSTOMER_TOKEN) {
            if !token.trim().is_empty() {
                aviation.set_customer_token(Some(token));
            }
        }

        let paygw_origin = railway_base_url.unwrap_or(DEFAULT_RAILWAY_BASE_URL);
        let altyn = Arc::new(TurkmenBankGateway::new(
            BankKind::AltynAsyr,
            paygw_origin,
            Arc::clone(&rail_pool),
        ));
        let senagat = Arc::new(TurkmenBankGateway::new(
            BankKind::SenagatBank,
            paygw_origin,
            Arc::clone(&rail_pool),
        ));

        let registry = Arc::new(
            ProviderRegistry::new()
                .register_provider(Arc::clone(&railway) as Arc<dyn TransportProvider>)
                .register_provider(Arc::clone(&aviation) as Arc<dyn TransportProvider>)
                .register_gateway(altyn)
                .register_gateway(senagat),
        );

        let clock = Arc::new(SystemClock::with_pools(vec![
            Arc::clone(&rail_pool),
            Arc::clone(&air_pool),
        ]));
        let auth = Arc::new(AuthCoordinator::new());
        let search = SearchService::new(Arc::clone(&registry));
        let runner = SniperRunner::new(
            Arc::clone(&registry),
            Arc::clone(&storage) as Arc<dyn TaskRepository>,
            clock,
            auth,
        );
        let license = LicenseGuard::new(Arc::clone(&storage), Arc::clone(&rail_pool));

        Ok(Arc::new(Self {
            storage,
            rail_pool,
            air_pool,
            railway,
            aviation,
            registry,
            search,
            runner,
            captcha_prompt,
            active_cancels: Mutex::new(HashMap::new()),
            license,
        }))
    }
}

#[uniffi::export]
impl VeloxEngine {
    /// Opens the engine. `field_key` is 32 raw bytes from the Android keystore;
    /// it seals the passenger/passport columns of the local database. `None`
    /// (or a key of the wrong length) keeps the previous plaintext behaviour so
    /// an older build and a fresh install both still start. The key is never
    /// logged, formatted, or returned.
    #[uniffi::constructor]
    pub fn new(
        db_path: String,
        field_key: Option<Vec<u8>>,
        railway_base_url: Option<String>,
        aviation_base_url: Option<String>,
    ) -> Result<Arc<Self>, FfiError> {
        let crypto = field_key
            .as_deref()
            .and_then(FieldCrypto::from_key_bytes)
            .unwrap_or_else(FieldCrypto::disabled);
        let storage = SqliteTaskRepository::open_with_crypto(Path::new(&db_path), crypto)?;
        Self::build(
            storage,
            railway_base_url.as_deref(),
            aviation_base_url.as_deref(),
        )
    }

    #[uniffi::constructor]
    pub fn new_in_memory(
        railway_base_url: Option<String>,
        aviation_base_url: Option<String>,
    ) -> Result<Arc<Self>, FfiError> {
        let storage = SqliteTaskRepository::open_in_memory()?;
        Self::build(
            storage,
            railway_base_url.as_deref(),
            aviation_base_url.as_deref(),
        )
    }

    pub fn set_captcha_solver(&self, solver: Option<Box<dyn FfiCaptchaSolver>>) {
        self.captcha_prompt.set_solver(solver);
    }

    pub fn set_native_http_transport(&self, transport: Option<Box<dyn FfiNativeHttpTransport>>) {
        let bridge = transport.map(|t| {
            let arc: Arc<dyn FfiNativeHttpTransport> = Arc::from(t);
            Arc::new(NativeHttpAdapter::new(arc)) as Arc<dyn velox_infra_http::NativeHttpBridge>
        });
        self.air_pool.set_native_bridge(bridge.clone());
        self.rail_pool.set_native_bridge(bridge);
    }

    pub fn configure_device_license(
        &self,
        raw_android_id: String,
        model: String,
        android_sdk: String,
        app_version: String,
    ) -> FfiLicenseState {
        configure_license_sync(
            &self.license,
            raw_android_id,
            model,
            android_sdk,
            app_version,
        )
    }

    pub fn get_license_state(&self) -> FfiLicenseState {
        self.license.state()
    }

    pub fn prepare_license_check_request(&self) -> Result<FfiLicenseRequest, FfiError> {
        self.license.prepare_request()
    }

    pub fn complete_license_check(
        &self,
        nonce: String,
        raw_json: String,
    ) -> Result<FfiLicenseState, FfiError> {
        self.license.complete_remote(nonce, raw_json)
    }

    pub fn estimated_server_now_ms(&self) -> i64 {
        chrono::Utc::now().timestamp_millis() + self.server_clock_offset_ms()
    }

    pub fn has_rail_auth_cookies(&self) -> bool {
        self.railway.has_auth_cookies()
    }

    pub fn has_rail_mobile_session(&self) -> bool {
        self.railway.has_mobile_session()
    }

    pub fn export_session_secrets(&self) -> FfiSessionSecrets {
        let rail_cookies_json = self
            .rail_pool
            .export_cookies_json()
            .ok()
            .filter(|s| !s.trim().is_empty() && s.trim() != "[]");
        let rail_mobile_tokens_json = self
            .railway
            .export_mobile_tokens_json()
            .ok()
            .flatten()
            .filter(|s| !s.trim().is_empty());
        let air_customer_token = self
            .aviation
            .client()
            .customer_token()
            .filter(|s| !s.trim().is_empty());
        FfiSessionSecrets {
            rail_cookies_json,
            rail_mobile_tokens_json,
            air_customer_token,
        }
    }

    pub fn import_session_secrets(&self, secrets: FfiSessionSecrets) {
        if let Some(cookies) = secrets.rail_cookies_json {
            if !cookies.trim().is_empty() {
                let _ = self.rail_pool.import_cookies_json(&cookies);
            }
        }
        if let Some(tokens) = secrets.rail_mobile_tokens_json {
            if !tokens.trim().is_empty() {
                let _ = self.railway.import_mobile_tokens_json(&tokens);
            }
        }
        if let Some(tok) = secrets.air_customer_token {
            if !tok.trim().is_empty() {
                self.aviation.set_customer_token(Some(tok));
            }
        }
    }

    pub fn clear_legacy_kv_secrets(&self) {
        let _ = self.storage.delete_kv(KV_RAIL_COOKIES);
        let _ = self.storage.delete_kv(KV_RAIL_MOBILE_TOKENS);
        let _ = self.storage.delete_kv(KV_AIR_CUSTOMER_TOKEN);
    }

    pub fn get_rail_transport_mode(&self) -> FfiRailTransportMode {
        self.railway.transport_mode().into()
    }

    pub fn get_air_diagnostic(&self) -> Option<String> {
        self.aviation.last_diagnostic()
    }

    pub fn set_rail_transport_mode(&self, mode: FfiRailTransportMode) -> Result<(), FfiError> {
        let domain_mode: RailTransportMode = mode.into();
        self.railway.set_transport_mode(domain_mode);
        self.storage
            .set_kv(KV_RAIL_TRANSPORT_MODE, domain_mode.as_str())
            .map_err(Into::into)
    }

    pub fn rate_limit_cooldown_sec(&self) -> u64 {
        self.rail_pool
            .governor()
            .cooldown_remaining_sec()
            .max(self.railway.mobile_cooldown_remaining_sec())
            .max(self.air_pool.governor().cooldown_remaining_sec())
    }

    pub fn server_clock_offset_ms(&self) -> i64 {
        if self.rail_pool.is_clock_synced() {
            self.rail_pool.server_clock_offset_ms()
        } else if self.air_pool.is_clock_synced() {
            self.air_pool.server_clock_offset_ms()
        } else {
            0
        }
    }

    pub fn get_kv(&self, key: String) -> Result<Option<String>, FfiError> {
        self.storage.get_kv(&key).map_err(Into::into)
    }

    pub fn set_kv(&self, key: String, value: String) -> Result<(), FfiError> {
        self.storage.set_kv(&key, &value).map_err(Into::into)
    }

    pub fn delete_kv(&self, key: String) -> Result<(), FfiError> {
        self.storage.delete_kv(&key).map_err(Into::into)
    }

    pub fn retry_task(&self, task_id: i64) -> Result<bool, FfiError> {
        self.storage.retry_task(task_id).map_err(Into::into)
    }

    pub fn delete_task(&self, task_id: i64) -> Result<bool, FfiError> {
        self.storage.delete_task(task_id).map_err(Into::into)
    }

    pub fn get_task_logs(
        &self,
        task_id: i64,
        limit: u32,
    ) -> Result<Vec<FfiTaskLogEntry>, FfiError> {
        get_logs_sync(&self.storage, task_id, limit)
    }

    pub fn signal_cancel_task(&self, task_id: i64) -> bool {
        let guard = self.active_cancels.lock();
        if let Some(tok) = guard.get(&task_id) {
            tok.cancel();
            true
        } else {
            false
        }
    }
}
