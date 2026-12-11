use velox_domain::model::money::Currency;
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{Locale, ScheduleEntry, ScheduleSource, TransportMode};
use velox_domain::ports::{CaptchaChallenge, CaptchaKind};
use velox_provider_aviation::Airport;
use velox_provider_railway::models::{SavedPassenger, SeatCoord, Station, WagonLayout};
use velox_provider_railway::{RailLiveTripAvailability, RailWagonAvailability};
use velox_security::{LicenseState, LicenseStatusKind};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLocale {
    Tk,
    Ru,
    En,
}

impl From<FfiLocale> for Locale {
    fn from(v: FfiLocale) -> Self {
        match v {
            FfiLocale::Tk => Self::Tk,
            FfiLocale::Ru => Self::Ru,
            FfiLocale::En => Self::En,
        }
    }
}

impl From<Locale> for FfiLocale {
    fn from(v: Locale) -> Self {
        match v {
            Locale::Tk => Self::Tk,
            Locale::Ru => Self::Ru,
            Locale::En => Self::En,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiTransportMode {
    Rail,
    Air,
}

/// Where a schedule row came from (#146). `STATIC_CATALOG` means the live call
/// failed and the bundled timetable is being shown instead.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiScheduleSource {
    Live,
    StaticCatalog,
}

impl From<ScheduleSource> for FfiScheduleSource {
    fn from(v: ScheduleSource) -> Self {
        match v {
            ScheduleSource::Live => Self::Live,
            ScheduleSource::StaticCatalog => Self::StaticCatalog,
        }
    }
}

impl From<FfiTransportMode> for TransportMode {
    fn from(v: FfiTransportMode) -> Self {
        match v {
            FfiTransportMode::Rail => Self::Rail,
            FfiTransportMode::Air => Self::Air,
        }
    }
}

impl From<TransportMode> for FfiTransportMode {
    fn from(v: TransportMode) -> Self {
        match v {
            TransportMode::Rail => Self::Rail,
            TransportMode::Air => Self::Air,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiBankKind {
    AltynAsyr,
    SenagatBank,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiCurrency {
    Tmt,
    Usd,
    Eur,
    Try,
}

impl From<Currency> for FfiCurrency {
    fn from(v: Currency) -> Self {
        match v {
            Currency::Tmt => Self::Tmt,
            Currency::Usd => Self::Usd,
            Currency::Eur => Self::Eur,
            Currency::Try => Self::Try,
        }
    }
}

impl From<FfiCurrency> for Currency {
    fn from(v: FfiCurrency) -> Self {
        match v {
            FfiCurrency::Tmt => Self::Tmt,
            FfiCurrency::Usd => Self::Usd,
            FfiCurrency::Eur => Self::Eur,
            FfiCurrency::Try => Self::Try,
        }
    }
}

impl From<FfiBankKind> for BankKind {
    fn from(v: FfiBankKind) -> Self {
        match v {
            FfiBankKind::AltynAsyr => Self::AltynAsyr,
            FfiBankKind::SenagatBank => Self::SenagatBank,
        }
    }
}

impl From<BankKind> for FfiBankKind {
    fn from(v: BankKind) -> Self {
        match v {
            BankKind::AltynAsyr => Self::AltynAsyr,
            BankKind::SenagatBank => Self::SenagatBank,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLicenseStatus {
    Unregistered,
    Pending,
    Active,
    Blocked,
    Expired,
}

impl From<LicenseStatusKind> for FfiLicenseStatus {
    fn from(v: LicenseStatusKind) -> Self {
        match v {
            LicenseStatusKind::Unregistered => Self::Unregistered,
            LicenseStatusKind::Pending => Self::Pending,
            LicenseStatusKind::Active => Self::Active,
            LicenseStatusKind::Blocked => Self::Blocked,
            LicenseStatusKind::Expired => Self::Expired,
        }
    }
}

/// Read-only traffic health for one governor lane.
///
/// Nothing in the sniper reads this: it exists so timing changes can be measured
/// before they are tuned (see `docs/ROADMAP_SMART_LAYERS.md`, D3).
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct FfiLaneHealth {
    /// "high" (checkout/OTP) or "normal" (background polling).
    pub lane: String,
    pub requests: u64,
    pub successes: u64,
    pub rate_limited: u64,
    /// Median round-trip of the last 50 calls.
    pub median_latency_ms: u64,
    /// Seconds of active 429 cooldown, 0 when clean.
    pub cooldown_sec_left: u64,
}

/// Read-only burst-lane state (roadmap B1). Off by default.
///
/// `disarmed_reason` is one of `cap`, `windowclosed`, `ratelimited`, `booked`,
/// `disabled` — the `Debug` spelling of `BurstDisarm`, lowercased.
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct FfiBurstStatus {
    pub enabled: bool,
    pub armed: bool,
    pub used: u32,
    pub cap: u32,
    pub window_sec_left: u64,
    pub disarmed_reason: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLicenseRequest {
    pub url: String,
    pub nonce: String,
    pub body_json: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRailWagonAvailability {
    pub wagon_type_id: u64,
    pub wagon_type_title: String,
    pub available_seats: u32,
    pub lower_seats: u32,
    pub upper_seats: u32,
    pub price_tmt: f64,
}

impl From<RailWagonAvailability> for FfiRailWagonAvailability {
    fn from(w: RailWagonAvailability) -> Self {
        Self {
            wagon_type_id: w.wagon_type_id,
            wagon_type_title: w.wagon_type_title,
            available_seats: w.available_seats,
            lower_seats: w.lower_seats,
            upper_seats: w.upper_seats,
            price_tmt: w.price_tmt,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRailLiveTripAvailability {
    pub trip_id: u64,
    pub train_run_number: String,
    pub source: String,
    pub destination: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub travel_time_min: u32,
    pub distance_km: u32,
    pub wagon_classes: Vec<FfiRailWagonAvailability>,
}

impl From<RailLiveTripAvailability> for FfiRailLiveTripAvailability {
    fn from(t: RailLiveTripAvailability) -> Self {
        Self {
            trip_id: t.trip_id,
            train_run_number: t.train_run_number,
            source: t.source,
            destination: t.destination,
            departure_time: t.departure_time,
            arrival_time: t.arrival_time,
            travel_time_min: t.travel_time_min,
            distance_km: t.distance_km,
            wagon_classes: t.wagon_classes.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSavedPassenger {
    pub id: u64,
    pub name: String,
    pub surname: String,
    pub dob: String,
    pub gender: String,
    pub identity_type: String,
    pub identity_prefix: String,
    pub identity_number: String,
}

impl From<SavedPassenger> for FfiSavedPassenger {
    fn from(p: SavedPassenger) -> Self {
        Self {
            id: p.id,
            name: p.name,
            surname: p.surname,
            dob: p.dob,
            gender: serde_json::to_value(p.gender)
                .ok()
                .and_then(|v| v.as_str().map(ToString::to_string))
                .unwrap_or_else(|| "male".to_string()),
            identity_type: serde_json::to_value(p.identity_type)
                .ok()
                .and_then(|v| v.as_str().map(ToString::to_string))
                .unwrap_or_else(|| "passport".to_string()),
            identity_prefix: p.identity_prefix,
            identity_number: p.identity_number,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLicenseState {
    pub device_id: String,
    pub status: FfiLicenseStatus,
    pub expires_at: i64,
    pub issued_at: i64,
    pub detail: String,
}

impl From<LicenseState> for FfiLicenseState {
    fn from(s: LicenseState) -> Self {
        Self {
            device_id: s.device_id,
            status: s.status.into(),
            expires_at: s.expires_at,
            issued_at: s.issued_at,
            detail: s.detail,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiCaptchaKind {
    Search,
    Booking,
}

impl From<CaptchaKind> for FfiCaptchaKind {
    fn from(v: CaptchaKind) -> Self {
        match v {
            CaptchaKind::Search => Self::Search,
            CaptchaKind::Booking => Self::Booking,
        }
    }
}

impl From<FfiCaptchaKind> for CaptchaKind {
    fn from(v: FfiCaptchaKind) -> Self {
        match v {
            FfiCaptchaKind::Search => Self::Search,
            FfiCaptchaKind::Booking => Self::Booking,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCaptchaChallenge {
    pub key: String,
    pub image_png_bytes: Vec<u8>,
    pub kind: FfiCaptchaKind,
    pub attempt: u8,
}

impl From<&CaptchaChallenge> for FfiCaptchaChallenge {
    fn from(c: &CaptchaChallenge) -> Self {
        Self {
            key: c.key.clone(),
            image_png_bytes: c.image_png_bytes.clone(),
            kind: c.kind.into(),
            attempt: c.attempt,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiStation {
    pub id: u64,
    pub title_tm: String,
    pub title_ru: String,
    pub title_en: String,
    pub latitude: Option<f64>,
    pub longitude: Option<f64>,
}

impl From<&Station> for FfiStation {
    fn from(s: &Station) -> Self {
        Self {
            id: s.id,
            title_tm: s.title_tm.clone(),
            title_ru: s.title_ru.clone(),
            title_en: s.title_en.clone(),
            latitude: s.latitude,
            longitude: s.longitude,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAirport {
    pub code: String,
    pub is_domestic: bool,
    pub title_tk: String,
    pub title_ru: String,
    pub title_en: String,
    pub city_tk: String,
    pub city_ru: String,
    pub city_en: String,
}

impl From<&Airport> for FfiAirport {
    fn from(a: &Airport) -> Self {
        Self {
            code: a.code.clone(),
            is_domestic: a.is_domestic(),
            title_tk: a.title_tk.clone(),
            title_ru: a.title_ru.clone(),
            title_en: a.title_en.clone(),
            city_tk: a.city_tk.clone(),
            city_ru: a.city_ru.clone(),
            city_en: a.city_en.clone(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSeatCoord {
    pub label: String,
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
}

impl From<&SeatCoord> for FfiSeatCoord {
    fn from(c: &SeatCoord) -> Self {
        Self {
            label: c.label.clone(),
            x: c.x,
            y: c.y,
            w: c.w,
            h: c.h,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiWagonLayout {
    pub code: String,
    pub width: f64,
    pub height: f64,
    pub seats: Vec<FfiSeatCoord>,
}

impl From<(&String, &WagonLayout)> for FfiWagonLayout {
    fn from((code, l): (&String, &WagonLayout)) -> Self {
        Self {
            code: code.clone(),
            width: l.width,
            height: l.height,
            seats: l.seats.iter().map(FfiSeatCoord::from).collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiScheduleEntry {
    pub mode: FfiTransportMode,
    pub service_number: String,
    pub origin_label: String,
    pub destination_label: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub duration_label: String,
    pub operating_days: Vec<String>,
    pub summary_note: Option<String>,
    pub source: FfiScheduleSource,
}

impl From<ScheduleEntry> for FfiScheduleEntry {
    fn from(e: ScheduleEntry) -> Self {
        Self {
            mode: e.mode.into(),
            service_number: e.service_number,
            origin_label: e.origin_label,
            destination_label: e.destination_label,
            departure_time: e.departure_time,
            arrival_time: e.arrival_time,
            duration_label: e.duration_label,
            operating_days: e.operating_days,
            summary_note: e.summary_note,
            source: e.source.into(),
        }
    }
}

#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct FfiSessionSecrets {
    pub rail_cookies_json: Option<String>,
    pub rail_mobile_tokens_json: Option<String>,
    pub air_customer_token: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiHttpHeader {
    pub name: String,
    pub value: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiNativeHttpRequest {
    pub method: String,
    pub url: String,
    pub headers: Vec<FfiHttpHeader>,
    pub body: Option<Vec<u8>>,
    pub timeout_ms: u64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiNativeHttpResponse {
    pub status: u16,
    pub headers: Vec<FfiHttpHeader>,
    pub body: Vec<u8>,
}

/// Search allowance reported by the airline for the logged-in customer (#151).
/// `internal` / `external` are raw server arrays; `None` means "not reported",
/// which must never be shown as zero.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSearchQuota {
    pub internal: Vec<i64>,
    pub external: Vec<i64>,
    pub most_constrained: Option<i64>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCaptchaSample {
    pub key: String,
    pub kind: FfiCaptchaKind,
    pub raw_shape: String,
    pub img_prefix: String,
    pub image_bytes: Vec<u8>,
}
