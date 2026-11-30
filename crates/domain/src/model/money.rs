use serde::{Deserialize, Serialize};

/// Supported settlement and display currencies across domestic (`.tm`) and international
/// (`.com` DRCT / `.tr`) aviation portals.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, Default)]
#[serde(rename_all = "UPPERCASE")]
pub enum Currency {
    #[default]
    Tmt,
    Usd,
    Eur,
    Try,
}

impl Currency {
    pub fn code(self) -> &'static str {
        match self {
            Self::Tmt => "TMT",
            Self::Usd => "USD",
            Self::Eur => "EUR",
            Self::Try => "TRY",
        }
    }

    pub fn from_code_lossy(raw: &str) -> Self {
        match raw.trim().to_ascii_uppercase().as_str() {
            "USD" | "$" => Self::Usd,
            "EUR" | "€" => Self::Eur,
            "TRY" | "TL" | "₺" => Self::Try,
            _ => Self::Tmt,
        }
    }
}

/// Monetary amount in minor units (dirham / cents / kuruş).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct Money {
    pub minor_units: u64,
    #[serde(default)]
    pub currency: Currency,
}

/// Exchange rates expressed as TMT dirham per 100 minor units of foreign currency (1 unit).
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub struct CurrencyRates {
    pub usd_to_tmt_dirham: u64,
    pub eur_to_tmt_dirham: u64,
    pub try_to_tmt_dirham: u64,
}

impl Default for CurrencyRates {
    fn default() -> Self {
        // CBU official reference fallback rates (1 USD = 3.50 TMT, 1 EUR = 3.80 TMT, 1 TRY = 0.10 TMT)
        Self {
            usd_to_tmt_dirham: 350,
            eur_to_tmt_dirham: 380,
            try_to_tmt_dirham: 10,
        }
    }
}

impl Money {
    pub fn new(minor_units: u64, currency: Currency) -> Self {
        Self {
            minor_units,
            currency,
        }
    }

    pub fn from_major_f64(amount: f64, currency: Currency) -> Self {
        let minor = if amount.is_finite() && amount > 0.0 {
            (amount * 100.0).round() as u64
        } else {
            0
        };
        Self {
            minor_units: minor,
            currency,
        }
    }

    /// Convert to TMT dirhams using `rates` for cross-currency budget comparison.
    pub fn to_tmt_dirham(self, rates: CurrencyRates) -> u64 {
        match self.currency {
            Currency::Tmt => self.minor_units,
            Currency::Usd => self.minor_units.saturating_mul(rates.usd_to_tmt_dirham) / 100,
            Currency::Eur => self.minor_units.saturating_mul(rates.eur_to_tmt_dirham) / 100,
            Currency::Try => self.minor_units.saturating_mul(rates.try_to_tmt_dirham) / 100,
        }
    }

    pub fn format_display(self) -> String {
        let major = self.minor_units / 100;
        let minor = self.minor_units % 100;
        if minor == 0 {
            format!("{major} {}", self.currency.code())
        } else {
            format!("{major}.{minor:02} {}", self.currency.code())
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn currency_parsing_and_tmt_conversion_work() {
        assert_eq!(Currency::from_code_lossy("usd"), Currency::Usd);
        assert_eq!(Currency::from_code_lossy("EUR"), Currency::Eur);
        assert_eq!(Currency::from_code_lossy("TRY"), Currency::Try);
        assert_eq!(Currency::from_code_lossy("unknown"), Currency::Tmt);

        let rates = CurrencyRates::default();
        let usd = Money::from_major_f64(100.0, Currency::Usd);
        assert_eq!(usd.minor_units, 10_000);
        assert_eq!(usd.to_tmt_dirham(rates), 35_000);
        assert_eq!(usd.format_display(), "100 USD");

        let eur = Money::new(12_550, Currency::Eur);
        assert_eq!(eur.format_display(), "125.50 EUR");
    }
}
