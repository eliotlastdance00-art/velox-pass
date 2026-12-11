use std::sync::LazyLock;

use chrono::{Datelike, NaiveDate, Weekday};
use regex::Regex;
use scraper::{Html, Selector};
use serde::{Deserialize, Serialize};
use velox_domain::error::DomainError;
use velox_domain::model::transport::{Locale, ScheduleEntry, ScheduleSource, TransportMode};

use crate::stations::StationCatalog;

static TIME_RE: LazyLock<Option<Regex>> = LazyLock::new(|| Regex::new(r"\b(\d{2}:\d{2})\b").ok());
static KM_RE: LazyLock<Option<Regex>> = LazyLock::new(|| Regex::new(r"(\d+)\s*km\b").ok());

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct WeekdaySchedule {
    pub day_index: u8, // 0 = Mon .. 6 = Sun
    pub departure_time: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct ScheduleRoute {
    pub source_name: String,
    pub destination_name: String,
    pub source_id: Option<u64>,
    pub destination_id: Option<u64>,
    pub train_run_number: String,
    pub service_type: String,
    pub duration_text: String,
    pub distance_km: Option<u32>,
    pub weekly: Vec<WeekdaySchedule>,
}

impl ScheduleRoute {
    pub fn departure_on(&self, date: NaiveDate) -> Option<&str> {
        let idx = date.weekday().num_days_from_monday() as u8;
        self.weekly
            .iter()
            .find(|w| w.day_index == idx)
            .and_then(|w| w.departure_time.as_deref())
    }

    pub fn to_schedule_entry(&self, date: Option<NaiveDate>) -> ScheduleEntry {
        let dep = date
            .and_then(|d| self.departure_on(d))
            .map(str::to_string)
            .or_else(|| self.weekly.iter().find_map(|w| w.departure_time.clone()))
            .unwrap_or_else(|| "--:--".to_string());

        let operating_days: Vec<String> = self
            .weekly
            .iter()
            .filter(|w| w.departure_time.is_some())
            .map(|w| weekday_short(weekday_from_index(w.day_index)).to_string())
            .collect();

        ScheduleEntry {
            mode: TransportMode::Rail,
            service_number: self.train_run_number.clone(),
            origin_label: self.source_name.clone(),
            destination_label: self.destination_name.clone(),
            departure_time: dep,
            arrival_time: String::new(),
            duration_label: self.duration_text.clone(),
            operating_days,
            summary_note: Some(self.service_type.clone()),
            source: ScheduleSource::Live,
        }
    }
}

fn weekday_short(w: Weekday) -> &'static str {
    match w {
        Weekday::Mon => "Mon",
        Weekday::Tue => "Tue",
        Weekday::Wed => "Wed",
        Weekday::Thu => "Thu",
        Weekday::Fri => "Fri",
        Weekday::Sat => "Sat",
        Weekday::Sun => "Sun",
    }
}

pub fn weekday_from_index(idx: u8) -> Weekday {
    match idx % 7 {
        0 => Weekday::Mon,
        1 => Weekday::Tue,
        2 => Weekday::Wed,
        3 => Weekday::Thu,
        4 => Weekday::Fri,
        5 => Weekday::Sat,
        _ => Weekday::Sun,
    }
}

fn parse_weekday_from_title(title: &str) -> Option<(u8, Option<String>)> {
    let lower = title.to_lowercase();
    let day_index = if lower.starts_with("monday")
        || lower.starts_with("duşenbe")
        || lower.starts_with("понедельник")
    {
        0
    } else if lower.starts_with("tuesday")
        || lower.starts_with("sişenbe")
        || lower.starts_with("вторник")
    {
        1
    } else if lower.starts_with("wednesday")
        || lower.starts_with("çarşenbe")
        || lower.starts_with("среда")
    {
        2
    } else if lower.starts_with("thursday")
        || lower.starts_with("penşenbe")
        || lower.starts_with("четверг")
    {
        3
    } else if lower.starts_with("friday")
        || lower.starts_with("anna")
        || lower.starts_with("пятница")
    {
        4
    } else if lower.starts_with("saturday")
        || lower.starts_with("şenbe")
        || lower.starts_with("суббота")
    {
        5
    } else if lower.starts_with("sunday")
        || lower.starts_with("ýekşenbe")
        || lower.starts_with("воскресенье")
    {
        6
    } else {
        return None;
    };

    let time = TIME_RE
        .as_ref()
        .and_then(|re| re.find(title))
        .map(|m| m.as_str().to_string());
    Some((day_index, time))
}

pub fn parse_schedule_html(html: &str) -> Result<Vec<ScheduleRoute>, DomainError> {
    let doc = Html::parse_document(html);
    let li_sel =
        Selector::parse("li").map_err(|_| DomainError::Internal("invalid li selector".into()))?;
    let h2_sel =
        Selector::parse("h2").map_err(|_| DomainError::Internal("invalid h2 selector".into()))?;
    let badge_sel = Selector::parse("[data-slot='badge']")
        .map_err(|_| DomainError::Internal("invalid badge selector".into()))?;
    let p_sel =
        Selector::parse("p").map_err(|_| DomainError::Internal("invalid p selector".into()))?;
    let title_sel = Selector::parse("[title]")
        .map_err(|_| DomainError::Internal("invalid title selector".into()))?;

    let catalog = StationCatalog::global();
    let mut routes = Vec::new();

    for li in doc.select(&li_sel) {
        let Some(h2) = li.select(&h2_sel).next() else {
            continue;
        };
        let heading_text = h2
            .text()
            .collect::<Vec<_>>()
            .join(" ")
            .split_whitespace()
            .collect::<Vec<_>>()
            .join(" ");

        let Some((src_raw, dst_raw)) = heading_text.split_once('→') else {
            continue;
        };
        let source_name = src_raw.trim().to_string();
        let destination_name = dst_raw.trim().to_string();

        let train_run_number = li
            .select(&badge_sel)
            .next()
            .map(|b| b.text().collect::<String>().trim().to_string())
            .unwrap_or_default();

        if train_run_number.is_empty() {
            continue;
        }

        let paragraphs: Vec<String> = li
            .select(&p_sel)
            .map(|p| {
                p.text()
                    .collect::<Vec<_>>()
                    .join(" ")
                    .split_whitespace()
                    .collect::<Vec<_>>()
                    .join(" ")
            })
            .collect();

        let service_type = paragraphs.first().cloned().unwrap_or_default();
        let meta_line = paragraphs.get(1).cloned().unwrap_or_default();
        let distance_km = KM_RE
            .as_ref()
            .and_then(|re| re.captures(&meta_line))
            .and_then(|c| c[1].parse::<u32>().ok());

        let mut weekly = Vec::new();
        for el in li.select(&title_sel) {
            if let Some(title) = el.value().attr("title") {
                if let Some((day_index, departure_time)) = parse_weekday_from_title(title) {
                    weekly.push(WeekdaySchedule {
                        day_index,
                        departure_time,
                    });
                }
            }
        }
        weekly.sort_by_key(|w| w.day_index);

        let source_id = catalog
            .search(&source_name, Locale::Tk)
            .first()
            .map(|s| s.id);
        let destination_id = catalog
            .search(&destination_name, Locale::Tk)
            .first()
            .map(|s| s.id);

        routes.push(ScheduleRoute {
            source_name,
            destination_name,
            source_id,
            destination_id,
            train_run_number,
            service_type,
            duration_text: meta_line,
            distance_km,
            weekly,
        });
    }

    Ok(routes)
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn parses_schedule_card_with_active_and_inactive_days() {
        let html = r#"
        <ul>
          <li>
            <div>
              <h2>Aşgabat <span>→</span> Türkmenbaşy</h2>
              <span data-slot="badge">606</span>
              <p>Ýolagçy otly</p>
              <p>14 h 12 min 557 km</p>
              <div>
                <div title="Monday — 17:50">Mon 17:50</div>
                <div title="Tuesday — 17:50">Tue 17:50</div>
                <div title="Wednesday">Wed</div>
                <div title="Thursday — 17:50">Thu 17:50</div>
                <div title="Friday — 17:50">Fri 17:50</div>
                <div title="Saturday — 17:50">Sat 17:50</div>
                <div title="Sunday — 17:50">Sun 17:50</div>
              </div>
            </div>
          </li>
        </ul>
        "#;

        let routes = parse_schedule_html(html).unwrap();
        assert_eq!(routes.len(), 1);
        let r = &routes[0];
        assert_eq!(r.train_run_number, "606");
        assert_eq!(r.source_id, Some(17));
        assert_eq!(r.destination_id, Some(4));
        assert_eq!(r.distance_km, Some(557));
        assert_eq!(
            r.departure_on(NaiveDate::from_ymd_opt(2026, 11, 24).unwrap()),
            Some("17:50")
        );
        assert_eq!(
            r.departure_on(NaiveDate::from_ymd_opt(2026, 11, 25).unwrap()),
            None
        );
    }
}
