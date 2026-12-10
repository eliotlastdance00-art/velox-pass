use serde::{Deserialize, Serialize};

/// Provider-reported search allowance for a logged-in customer (#151).
///
/// `internal` / `external` are the raw arrays the airline returns under
/// `personSearch`; what each of the four numbers means is not verified yet, so
/// they are passed through verbatim instead of being interpreted. `None` says
/// "the server did not report a quota", which must never block searching.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, Default)]
pub struct SearchQuota {
    #[serde(default)]
    pub internal: Vec<i64>,
    #[serde(default)]
    pub external: Vec<i64>,
}

impl SearchQuota {
    /// Most conservative remaining-search estimate, if any number was reported.
    pub fn most_constrained(&self) -> Option<i64> {
        self.internal
            .iter()
            .chain(self.external.iter())
            .copied()
            .min()
    }

    /// True when the server reported a quota that has nothing left.
    pub fn is_exhausted(&self) -> bool {
        matches!(self.most_constrained(), Some(0))
    }
}

/// Supported UI and provider locales.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, Default)]
#[serde(rename_all = "lowercase")]
pub enum Locale {
    #[default]
    Tk,
    Ru,
    En,
}

impl Locale {
    pub fn as_code(self) -> &'static str {
        match self {
            Self::Tk => "tk",
            Self::Ru => "ru",
            Self::En => "en",
        }
    }

    pub fn paygw_language(self) -> &'static str {
        match self {
            Self::En => "en",
            Self::Tk | Self::Ru => "ru",
        }
    }
}

/// Supported transport verticals.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum TransportMode {
    #[default]
    Rail,
    Air,
}

impl TransportMode {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Rail => "rail",
            Self::Air => "air",
        }
    }
}

/// Provider-agnostic route endpoint identifier (station ID for Rail, IATA code for Air).
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub struct LocationId(pub String);

impl LocationId {
    pub fn new(raw: impl Into<String>) -> Self {
        Self(raw.into().trim().to_string())
    }
}

/// Schedule / radar query across any transport vertical.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RouteQuery {
    pub mode: TransportMode,
    pub origin: LocationId,
    pub destination: LocationId,
    /// `YYYY-MM-DD`
    pub departure_date: String,
    pub return_date: Option<String>,
}

/// Live availability query for a specific date & passenger count.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct AvailabilityQuery {
    pub mode: TransportMode,
    pub origin: LocationId,
    pub destination: LocationId,
    /// `YYYY-MM-DD`
    pub travel_date: String,
    pub return_date: Option<String>,
    pub adult_count: u8,
    pub child_count: u8,
    #[serde(default)]
    pub infant_count: u8,
}

/// Where a schedule row actually came from (#146).
///
/// The airline now answers `330 {"message":"You must login"}` on the search
/// endpoints, so a row can be the bundled timetable instead of live seat data.
/// The UI must be able to say which one it is showing.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, Default)]
#[serde(rename_all = "snake_case")]
pub enum ScheduleSource {
    /// Returned by the provider for this exact request.
    #[default]
    Live,
    /// Bundled timetable (`data/schedules.json`) used because the live call failed.
    StaticCatalog,
}

/// Lightweight schedule / radar entry for UI exploration.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ScheduleEntry {
    pub mode: TransportMode,
    /// Train number (`606`) or flight number (`T5-101`).
    pub service_number: String,
    pub origin_label: String,
    pub destination_label: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub duration_label: String,
    pub operating_days: Vec<String>,
    pub summary_note: Option<String>,
    /// `Live` unless this row came from the bundled timetable.
    #[serde(default)]
    pub source: ScheduleSource,
}
