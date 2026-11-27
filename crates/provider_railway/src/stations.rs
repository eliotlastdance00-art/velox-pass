use std::collections::HashMap;
use std::sync::LazyLock;

use velox_domain::model::transport::Locale;

use crate::models::{Station, WagonLayout};

const STATIONS_JSON: &str = include_str!("../data/stations.json");
const WAGON_LAYOUTS_JSON: &str = include_str!("../data/wagon_layouts.json");

pub static WAGON_LAYOUTS: LazyLock<HashMap<String, WagonLayout>> =
    LazyLock::new(|| serde_json::from_str(WAGON_LAYOUTS_JSON).unwrap_or_default());

pub struct StationCatalog {
    stations: Vec<Station>,
}

impl StationCatalog {
    pub fn global() -> &'static Self {
        static INSTANCE: LazyLock<StationCatalog> = LazyLock::new(|| {
            let stations: Vec<Station> = serde_json::from_str(STATIONS_JSON).unwrap_or_default();
            StationCatalog { stations }
        });
        &INSTANCE
    }

    pub fn all(&self) -> &[Station] {
        &self.stations
    }

    pub fn find_by_id(&self, id: u64) -> Option<&Station> {
        self.stations.iter().find(|s| s.id == id)
    }

    pub fn search(&self, query: &str, preferred_locale: Locale) -> Vec<&Station> {
        let q = fold_search_text(query);
        if q.is_empty() {
            return self.stations.iter().collect();
        }

        let mut scored: Vec<(u8, &Station)> = self
            .stations
            .iter()
            .filter_map(|s| {
                let primary = fold_search_text(s.localized_title(preferred_locale));
                let tm = fold_search_text(&s.title_tm);
                let ru = fold_search_text(&s.title_ru);
                let en = fold_search_text(&s.title_en);

                let score = if primary == q || tm == q || ru == q || en == q {
                    0
                } else if primary.starts_with(&q) {
                    1
                } else if tm.starts_with(&q) || ru.starts_with(&q) || en.starts_with(&q) {
                    2
                } else if primary.contains(&q)
                    || tm.contains(&q)
                    || ru.contains(&q)
                    || en.contains(&q)
                {
                    3
                } else {
                    return None;
                };

                Some((score, s))
            })
            .collect();

        scored.sort_by(|a, b| a.0.cmp(&b.0).then_with(|| a.1.id.cmp(&b.1.id)));
        scored.into_iter().map(|(_, s)| s).collect()
    }
}

pub fn fold_search_text(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    for ch in input.trim().chars() {
        match ch {
            'ş' | 'Ş' => out.push('s'),
            'ç' | 'Ç' => out.push('c'),
            'ý' | 'Ý' => out.push('y'),
            'ň' | 'Ň' => out.push('n'),
            'ž' | 'Ž' => out.push('z'),
            'ä' | 'Ä' => out.push('a'),
            'ö' | 'Ö' => out.push('o'),
            'ü' | 'Ü' => out.push('u'),
            'ğ' | 'Ğ' => out.push('g'),
            'ё' | 'Ё' => out.push('е'),
            other => {
                for lc in other.to_lowercase() {
                    out.push(lc);
                }
            }
        }
    }
    out.replace("sh", "s").replace("ch", "c")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn loads_all_142_stations_and_11_layouts() {
        let catalog = StationCatalog::global();
        assert_eq!(catalog.all().len(), 142);
        assert_eq!(WAGON_LAYOUTS.len(), 11);
        assert!(WAGON_LAYOUTS.contains_key("PL60"));
        assert!(WAGON_LAYOUTS.contains_key("KP24"));
    }

    #[test]
    fn trilingual_and_translit_search_works() {
        let catalog = StationCatalog::global();
        assert_eq!(
            catalog.search("asgabat", Locale::Tk).first().map(|s| s.id),
            Some(17)
        );
        assert_eq!(
            catalog.search("Ashgabat", Locale::En).first().map(|s| s.id),
            Some(17)
        );
        assert_eq!(
            catalog.search("Ашхабад", Locale::Ru).first().map(|s| s.id),
            Some(17)
        );
        assert_eq!(
            catalog
                .search("turkmenbasy", Locale::Tk)
                .first()
                .map(|s| s.id),
            Some(4)
        );
    }
}
