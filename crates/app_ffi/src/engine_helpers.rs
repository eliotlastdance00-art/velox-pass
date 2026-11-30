use std::sync::Arc;

use velox_domain::model::transport::Locale;
use velox_domain::ports::CaptchaPrompt;
use velox_infra_sqlite::SqliteTaskRepository;
use velox_provider_aviation::{AirTimetableCatalog, AirportCatalog};
use velox_provider_railway::stations::{StationCatalog, WAGON_LAYOUTS};

use crate::callbacks::{DynamicCaptchaPrompt, FfiCaptchaSolver};
use crate::dto_common::{FfiAirport, FfiLocale, FfiScheduleEntry, FfiStation, FfiWagonLayout};
use crate::dto_tasks::FfiTaskLogEntry;

use crate::dto_common::FfiLicenseState;
use crate::error::FfiError;
use crate::license_ops::LicenseGuard;

#[derive(Default)]
pub struct DynamicPromptHolder(pub Arc<DynamicCaptchaPrompt>);

impl DynamicPromptHolder {
    pub fn as_port(&self) -> Arc<dyn CaptchaPrompt> {
        Arc::clone(&self.0) as Arc<dyn CaptchaPrompt>
    }

    pub fn set_solver(&self, solver: Option<Box<dyn FfiCaptchaSolver>>) {
        let arc_solver: Option<Arc<dyn FfiCaptchaSolver>> = solver.map(Arc::from);
        self.0.set_solver(arc_solver);
    }
}

pub fn normalize_phone_sync(raw: String) -> Result<String, FfiError> {
    velox_domain::policy::validation::normalize_turkmen_phone(&raw).map_err(Into::into)
}

pub fn validate_luhn_pan_sync(pan: String) -> bool {
    velox_domain::policy::validation::is_valid_pan(&pan)
}

pub fn search_stations_sync(query: String, locale: FfiLocale) -> Vec<FfiStation> {
    let loc: Locale = locale.into();
    StationCatalog::global()
        .search(&query, loc)
        .into_iter()
        .map(FfiStation::from)
        .collect()
}

pub fn get_all_stations_sync() -> Vec<FfiStation> {
    StationCatalog::global()
        .all()
        .iter()
        .map(FfiStation::from)
        .collect()
}

pub fn get_wagon_layout_sync(layout_code: String) -> Option<FfiWagonLayout> {
    WAGON_LAYOUTS
        .get(&layout_code)
        .map(|l| FfiWagonLayout::from((&layout_code, l)))
}

pub fn get_airports_sync() -> Vec<FfiAirport> {
    AirportCatalog::global()
        .all()
        .iter()
        .map(FfiAirport::from)
        .collect()
}

pub fn get_air_timetable_sync(
    origin: String,
    destination: String,
    date_iso: Option<String>,
    locale: FfiLocale,
) -> Vec<FfiScheduleEntry> {
    let loc: Locale = locale.into();
    AirTimetableCatalog::global()
        .find_route(&origin, &destination, date_iso.as_deref(), loc)
        .into_iter()
        .map(Into::into)
        .collect()
}

pub fn get_logs_sync(
    storage: &SqliteTaskRepository,
    task_id: i64,
    limit: u32,
) -> Result<Vec<FfiTaskLogEntry>, FfiError> {
    let entries = storage.get_logs(task_id, limit as usize)?;
    Ok(entries.into_iter().map(Into::into).collect())
}

pub fn configure_license_sync(
    license: &LicenseGuard,
    raw_android_id: String,
    model: String,
    android_sdk: String,
    app_version: String,
) -> FfiLicenseState {
    license.configure(raw_android_id, model, android_sdk, app_version)
}
