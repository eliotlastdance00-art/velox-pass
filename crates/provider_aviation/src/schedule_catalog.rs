use std::sync::OnceLock;

use chrono::{Datelike, NaiveDate};
use serde::Deserialize;
use velox_domain::model::transport::{Locale, ScheduleEntry, ScheduleSource, TransportMode};

use crate::airports::AirportCatalog;

const SCHEDULES_JSON: &str = include_str!("../data/schedules.json");

#[derive(Debug, Clone, Deserialize)]
pub struct DomesticFlightRule {
    pub flight: String,
    pub origin: String,
    pub dest: String,
    pub dep: String,
    pub arr: String,
    pub duration_min: u16,
    pub days: Vec<u8>,
}

/// Embedded catalog of recurring Turkmenistan Airlines (`T5-*`) domestic flights.
pub struct AirTimetableCatalog {
    flights: Vec<DomesticFlightRule>,
}

static GLOBAL_AIR_TIMETABLE: OnceLock<AirTimetableCatalog> = OnceLock::new();

impl AirTimetableCatalog {
    pub fn global() -> &'static Self {
        GLOBAL_AIR_TIMETABLE.get_or_init(Self::load_embedded)
    }

    pub fn load_embedded() -> Self {
        let flights: Vec<DomesticFlightRule> =
            serde_json::from_str(SCHEDULES_JSON).unwrap_or_default();
        Self { flights }
    }

    pub fn all(&self) -> &[DomesticFlightRule] {
        &self.flights
    }

    /// Return timetable entries for an origin→destination airport pair, sorted by departure time.
    /// When `date_iso` is provided, filter to flights operating on that ISO weekday (`1=Mon..7=Sun`).
    pub fn find_route(
        &self,
        origin_code: &str,
        dest_code: &str,
        date_iso: Option<&str>,
        locale: Locale,
    ) -> Vec<ScheduleEntry> {
        let catalog = AirportCatalog::global();
        let norm_origin = catalog
            .find_by_name_or_code(origin_code)
            .map(|a| a.code.as_str())
            .unwrap_or_else(|| origin_code.trim());
        let norm_dest = catalog
            .find_by_name_or_code(dest_code)
            .map(|a| a.code.as_str())
            .unwrap_or_else(|| dest_code.trim());

        let weekday_num = date_iso
            .and_then(|d| NaiveDate::parse_from_str(d.trim(), "%Y-%m-%d").ok())
            .map(|d| d.weekday().number_from_monday() as u8);

        let origin_label = catalog
            .find_by_code(norm_origin)
            .map(|a| a.localized_title(locale).to_string())
            .unwrap_or_else(|| norm_origin.to_string());
        let dest_label = catalog
            .find_by_code(norm_dest)
            .map(|a| a.localized_title(locale).to_string())
            .unwrap_or_else(|| norm_dest.to_string());

        let mut rows: Vec<ScheduleEntry> = self
            .flights
            .iter()
            .filter(|f| {
                f.origin.eq_ignore_ascii_case(norm_origin)
                    && f.dest.eq_ignore_ascii_case(norm_dest)
                    && weekday_num.is_none_or(|wd| f.days.contains(&wd))
            })
            .map(|f| ScheduleEntry {
                mode: TransportMode::Air,
                service_number: f.flight.clone(),
                origin_label: origin_label.clone(),
                destination_label: dest_label.clone(),
                departure_time: f.dep.clone(),
                arrival_time: f.arr.clone(),
                duration_label: format_duration(f.duration_min, locale),
                operating_days: format_days(&f.days, locale),
                summary_note: Some("T5".to_string()),
                source: ScheduleSource::StaticCatalog,
            })
            .collect();

        rows.sort_by(|a, b| a.departure_time.cmp(&b.departure_time));
        rows
    }
}

fn format_duration(mins: u16, locale: Locale) -> String {
    let h = mins / 60;
    let m = mins % 60;
    match locale {
        Locale::Tk => {
            if h > 0 {
                format!("{h}s {m}m")
            } else {
                format!("{m}m")
            }
        }
        Locale::Ru => {
            if h > 0 {
                format!("{h}ч {m}м")
            } else {
                format!("{m}м")
            }
        }
        Locale::En => {
            if h > 0 {
                format!("{h}h {m}m")
            } else {
                format!("{m}m")
            }
        }
    }
}

fn format_days(days: &[u8], locale: Locale) -> Vec<String> {
    if days.len() == 7 {
        return vec![match locale {
            Locale::Tk => "Her gün".to_string(),
            Locale::Ru => "Ежедневно".to_string(),
            Locale::En => "Daily".to_string(),
        }];
    }
    days.iter()
        .map(|&d| match (locale, d) {
            (Locale::Tk, 1) => "Duş",
            (Locale::Tk, 2) => "Siş",
            (Locale::Tk, 3) => "Çar",
            (Locale::Tk, 4) => "Pen",
            (Locale::Tk, 5) => "Ann",
            (Locale::Tk, 6) => "Şen",
            (Locale::Tk, _) => "Ýek",
            (Locale::Ru, 1) => "Пн",
            (Locale::Ru, 2) => "Вт",
            (Locale::Ru, 3) => "Ср",
            (Locale::Ru, 4) => "Чт",
            (Locale::Ru, 5) => "Пт",
            (Locale::Ru, 6) => "Сб",
            (Locale::Ru, _) => "Вс",
            (Locale::En, 1) => "Mon",
            (Locale::En, 2) => "Tue",
            (Locale::En, 3) => "Wed",
            (Locale::En, 4) => "Thu",
            (Locale::En, 5) => "Fri",
            (Locale::En, 6) => "Sat",
            (Locale::En, _) => "Sun",
        })
        .map(ToString::to_string)
        .collect()
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn resolves_kerki_and_ashgabat_routes_and_filters_weekdays() {
        let cat = AirTimetableCatalog::global();
        assert!(!cat.all().is_empty());

        let all_kea = cat.find_route("ASB", "KEA", None, Locale::Tk);
        assert!(all_kea.iter().any(|s| s.service_number == "T5-313"));
        assert!(all_kea.iter().any(|s| s.service_number == "T5-315"));

        // 2026-11-23 is Monday -> only T5-313 operates (days 1..5)
        let mon_kea = cat.find_route("ASB", "KEA", Some("2026-11-23"), Locale::En);
        assert_eq!(mon_kea.len(), 1);
        assert_eq!(mon_kea[0].service_number, "T5-313");
        assert_eq!(mon_kea[0].departure_time, "10:00");
        assert_eq!(mon_kea[0].arrival_time, "11:00");

        // Legacy LBZ code still maps to KEA via AirportCatalog alias.
        let legacy_lbz = cat.find_route("ASB", "LBZ", Some("2026-11-23"), Locale::Tk);
        assert_eq!(legacy_lbz.len(), 1);
        assert_eq!(legacy_lbz[0].destination_label, "Kerki");
    }
}
