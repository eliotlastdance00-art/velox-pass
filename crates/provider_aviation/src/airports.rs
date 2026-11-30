use std::sync::OnceLock;

use serde::{Deserialize, Serialize};
use velox_domain::model::transport::Locale;

use crate::models::RawAirport;

const AIRPORTS_JSON: &str = include_str!("../data/airports.json");

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum AirportScope {
    #[default]
    Domestic,
    International,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Airport {
    pub code: String,
    #[serde(default)]
    pub scope: AirportScope,
    pub title_tk: String,
    pub title_ru: String,
    pub title_en: String,
    pub city_tk: String,
    pub city_ru: String,
    pub city_en: String,
    #[serde(default)]
    pub aliases: Vec<String>,
}

impl Airport {
    pub fn is_domestic(&self) -> bool {
        self.scope == AirportScope::Domestic
    }

    pub fn localized_title(&self, locale: Locale) -> &str {
        match locale {
            Locale::Tk => &self.title_tk,
            Locale::Ru => &self.title_ru,
            Locale::En => &self.title_en,
        }
    }

    pub fn from_raw(raw: &RawAirport, locale: Locale) -> Self {
        Self::from_raw_with_scope(raw, locale, AirportScope::Domestic)
    }

    pub fn from_raw_with_scope(raw: &RawAirport, locale: Locale, scope: AirportScope) -> Self {
        let code = raw.portcode.trim().to_uppercase();
        let name = if raw.portname.trim().is_empty() {
            raw.cityname.trim().to_string()
        } else {
            raw.portname.trim().to_string()
        };
        let city = if raw.cityname.trim().is_empty() {
            name.clone()
        } else {
            raw.cityname.trim().to_string()
        };
        let _ = locale;
        Self {
            code,
            scope,
            title_tk: name.clone(),
            title_ru: name.clone(),
            title_en: name,
            city_tk: city.clone(),
            city_ru: city.clone(),
            city_en: city,
            aliases: Vec::new(),
        }
    }
}

/// Embedded catalog of Turkmenistan domestic & international aviation hubs.
pub struct AirportCatalog {
    airports: Vec<Airport>,
}

static GLOBAL_AIRPORTS: OnceLock<AirportCatalog> = OnceLock::new();

impl AirportCatalog {
    pub fn global() -> &'static Self {
        GLOBAL_AIRPORTS.get_or_init(Self::load_embedded)
    }

    pub fn load_embedded() -> Self {
        let airports: Vec<Airport> = serde_json::from_str(AIRPORTS_JSON).unwrap_or_default();
        Self { airports }
    }

    pub fn all(&self) -> &[Airport] {
        &self.airports
    }

    pub fn domestic_airports(&self) -> Vec<&Airport> {
        self.airports
            .iter()
            .filter(|a| a.scope == AirportScope::Domestic)
            .collect()
    }

    pub fn international_airports(&self) -> Vec<&Airport> {
        self.airports
            .iter()
            .filter(|a| a.scope == AirportScope::International)
            .collect()
    }

    pub fn find_by_code(&self, code: &str) -> Option<&Airport> {
        let norm = code.trim().to_uppercase();
        self.airports.iter().find(|a| a.code == norm)
    }

    pub fn find_by_name_or_code(&self, query: &str) -> Option<&Airport> {
        let q = query.trim().to_lowercase();
        if q.is_empty() {
            return None;
        }
        if let Some(exact) = self.airports.iter().find(|a| a.code.to_lowercase() == q) {
            return Some(exact);
        }
        self.airports.iter().find(|a| {
            a.title_tk.to_lowercase() == q
                || a.title_ru.to_lowercase() == q
                || a.title_en.to_lowercase() == q
                || a.city_tk.to_lowercase() == q
                || a.city_ru.to_lowercase() == q
                || a.city_en.to_lowercase() == q
                || a.aliases.iter().any(|al| al.eq_ignore_ascii_case(&q))
        })
    }

    pub fn is_domestic_code(&self, code: &str) -> bool {
        self.find_by_code(code).is_some_and(Airport::is_domestic)
    }

    pub fn is_international_code(&self, code: &str) -> bool {
        self.find_by_code(code).is_some_and(|a| !a.is_domestic())
    }

    /// Merge live `GetInternalPorts` / `GetExternalPorts` entries onto the embedded catalog.
    pub fn merge_remote(&self, raw_ports: &[RawAirport], locale: Locale) -> Vec<Airport> {
        self.merge_remote_with_scope(raw_ports, locale, AirportScope::Domestic)
    }

    pub fn merge_remote_with_scope(
        &self,
        raw_ports: &[RawAirport],
        locale: Locale,
        scope: AirportScope,
    ) -> Vec<Airport> {
        let mut merged = self.airports.clone();
        for raw in raw_ports {
            let code = raw.portcode.trim().to_uppercase();
            if code.is_empty() {
                continue;
            }
            if let Some(existing) = merged.iter_mut().find(|a| a.code == code) {
                let remote_name = raw.portname.trim();
                if !remote_name.is_empty() {
                    match locale {
                        Locale::Tk => existing.title_tk = remote_name.to_string(),
                        Locale::Ru => existing.title_ru = remote_name.to_string(),
                        Locale::En => existing.title_en = remote_name.to_string(),
                    }
                }
            } else {
                merged.push(Airport::from_raw_with_scope(raw, locale, scope));
            }
        }
        merged
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn embedded_catalog_resolves_domestic_and_international_ports() {
        let cat = AirportCatalog::global();
        assert!(cat.domestic_airports().len() >= 7);
        assert!(cat.international_airports().len() >= 12);
        let asb = cat.find_by_code("asb").unwrap();
        assert_eq!(asb.localized_title(Locale::Tk), "Aşgabat");
        assert_eq!(cat.find_by_name_or_code("Türkmenbaşy").unwrap().code, "KRW");
        assert_eq!(cat.find_by_name_or_code("Дашогуз").unwrap().code, "TAZ");
        assert_eq!(cat.find_by_name_or_code("Kerki").unwrap().code, "KEA");
        assert_eq!(cat.find_by_name_or_code("LBZ").unwrap().code, "KEA");
        assert_eq!(cat.find_by_name_or_code("Jebel").unwrap().code, "BKN");
        assert!(cat.is_domestic_code("CRZ"));
        assert!(cat.is_domestic_code("KEA"));
        assert!(!cat.is_domestic_code("IST"));
        assert!(cat.is_international_code("IST"));
        assert!(cat.is_international_code("AUH"));
        assert_eq!(cat.find_by_name_or_code("Стамбул").unwrap().code, "IST");
        assert_eq!(cat.find_by_name_or_code("Frankfurt").unwrap().code, "FRA");
        assert_eq!(cat.find_by_name_or_code("Dubai").unwrap().code, "DXB");
    }

    #[test]
    fn merge_remote_preserves_embedded_and_adds_new_ports() {
        let cat = AirportCatalog::global();
        let merged = cat.merge_remote_with_scope(
            &[
                RawAirport {
                    portcode: "ASB".into(),
                    portname: "Ashgabat Intl".into(),
                    cityname: "Ashgabat".into(),
                    countryname: "Turkmenistan".into(),
                },
                RawAirport {
                    portcode: "NEW".into(),
                    portname: "New Intl".into(),
                    cityname: "New City".into(),
                    countryname: "Other".into(),
                },
            ],
            Locale::En,
            AirportScope::International,
        );
        assert_eq!(
            merged.iter().find(|a| a.code == "ASB").unwrap().title_en,
            "Ashgabat Intl"
        );
        let new_port = merged.iter().find(|a| a.code == "NEW").unwrap();
        assert_eq!(new_port.scope, AirportScope::International);
    }
}
