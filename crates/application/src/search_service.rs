use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::offer::TripOffer;
use velox_domain::model::transport::{AvailabilityQuery, Locale, RouteQuery, ScheduleEntry};

use crate::registry::ProviderRegistry;

/// Unified search & schedule exploration service across Rail and Air.
pub struct SearchService {
    registry: Arc<ProviderRegistry>,
}

impl SearchService {
    pub fn new(registry: Arc<ProviderRegistry>) -> Self {
        Self { registry }
    }

    pub async fn search_schedules(
        &self,
        query: &RouteQuery,
        locale: Locale,
    ) -> Result<Vec<ScheduleEntry>, DomainError> {
        let provider = self.registry.provider(query.mode)?;
        provider.search_schedules(query, locale).await
    }

    pub async fn search_availability(
        &self,
        query: &AvailabilityQuery,
        locale: Locale,
    ) -> Result<Vec<TripOffer>, DomainError> {
        let provider = self.registry.provider(query.mode)?;
        provider.search_availability(query, locale).await
    }
}
