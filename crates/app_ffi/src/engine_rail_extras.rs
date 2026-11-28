use velox_domain::model::task::LogLevel;
use velox_domain::model::transport::Locale;
use velox_domain::ports::TaskRepository;

use crate::dto_common::{FfiLocale, FfiRailLiveTripAvailability, FfiSavedPassenger};
use crate::engine::VeloxEngine;
use crate::error::FfiError;

#[uniffi::export(async_runtime = "tokio")]
impl VeloxEngine {
    pub async fn check_rail_live_availability(
        &self,
        source_id: u64,
        destination_id: u64,
        date: String,
        locale: FfiLocale,
    ) -> Result<Vec<FfiRailLiveTripAvailability>, FfiError> {
        self.license.ensure_licensed()?;
        let loc: Locale = locale.into();
        let list = self
            .railway
            .check_live_availability(source_id, destination_id, &date, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(list.into_iter().map(Into::into).collect())
    }

    pub async fn list_rail_saved_passengers(
        &self,
        locale: FfiLocale,
    ) -> Result<Vec<FfiSavedPassenger>, FfiError> {
        let loc: Locale = locale.into();
        let list = self
            .railway
            .list_saved_passengers(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(list.into_iter().map(Into::into).collect())
    }

    pub async fn download_rail_ticket_pdf(
        &self,
        pdf_url: String,
        locale: FfiLocale,
    ) -> Result<Vec<u8>, FfiError> {
        let loc: Locale = locale.into();
        self.railway
            .download_ticket_pdf(&pdf_url)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn append_task_log(&self, task_id: i64, message: String) -> Result<(), FfiError> {
        self.storage
            .append_log(task_id, LogLevel::Info, &message)
            .await
            .map_err(Into::into)
    }

    pub async fn request_rail_mobile_otp(
        &self,
        phone_digits: String,
        locale: FfiLocale,
    ) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        self.railway
            .request_mobile_otp(&phone_digits, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }

    pub async fn verify_rail_mobile_otp(
        &self,
        phone_digits: String,
        otp: String,
        locale: FfiLocale,
    ) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        self.railway
            .verify_mobile_otp(&phone_digits, &otp, loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))?;
        Ok(())
    }

    pub async fn logout_rail_mobile(&self, locale: FfiLocale) -> Result<(), FfiError> {
        let loc: Locale = locale.into();
        self.railway
            .logout_mobile(loc)
            .await
            .map_err(|e| FfiError::from_domain(e, loc))
    }
}
