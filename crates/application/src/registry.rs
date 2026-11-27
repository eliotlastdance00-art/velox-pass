use std::collections::HashMap;
use std::sync::Arc;

use velox_domain::error::DomainError;
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::TransportMode;
use velox_domain::ports::{PaymentGateway, TransportProvider};

/// Registry resolving transport verticals (`Rail`, `Air`, ...) and bank payment gateways.
#[derive(Default, Clone)]
pub struct ProviderRegistry {
    providers: HashMap<TransportMode, Arc<dyn TransportProvider>>,
    gateways: HashMap<BankKind, Arc<dyn PaymentGateway>>,
}

impl ProviderRegistry {
    pub fn new() -> Self {
        Self::default()
    }

    pub fn register_provider(mut self, provider: Arc<dyn TransportProvider>) -> Self {
        self.providers.insert(provider.mode(), provider);
        self
    }

    pub fn register_gateway(mut self, gateway: Arc<dyn PaymentGateway>) -> Self {
        self.gateways.insert(gateway.bank(), gateway);
        self
    }

    pub fn provider(&self, mode: TransportMode) -> Result<Arc<dyn TransportProvider>, DomainError> {
        self.providers
            .get(&mode)
            .cloned()
            .ok_or_else(|| DomainError::ProviderNotRegistered(mode.as_str().to_string()))
    }

    pub fn gateway(&self, bank: BankKind) -> Result<Arc<dyn PaymentGateway>, DomainError> {
        self.gateways
            .get(&bank)
            .cloned()
            .ok_or_else(|| DomainError::PaymentError(format!("gateway not registered: {bank:?}")))
    }
}
