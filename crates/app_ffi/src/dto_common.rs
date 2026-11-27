use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirOfferDetails, OfferDetails, RailOfferDetails, TripOffer,
};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{Locale, ScheduleEntry, TransportMode};
use velox_domain::ports::{CaptchaChallenge, CaptchaKind};
use velox_provider_aviation::Airport;
use velox_provider_railway::models::{SeatCoord, Station, WagonLayout};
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

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCaptchaChallenge {
    pub key: String,
    pub image_png_bytes: Vec<u8>,
    pub kind: FfiCaptchaKind,
}

impl From<&CaptchaChallenge> for FfiCaptchaChallenge {
    fn from(c: &CaptchaChallenge) -> Self {
        Self {
            key: c.key.clone(),
            image_png_bytes: c.image_png_bytes.clone(),
            kind: c.kind.into(),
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
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiAirCabinClass {
    Economy,
    Comfort,
    Business,
}

impl From<FfiAirCabinClass> for AirCabinClass {
    fn from(v: FfiAirCabinClass) -> Self {
        match v {
            FfiAirCabinClass::Economy => Self::Economy,
            FfiAirCabinClass::Comfort => Self::Comfort,
            FfiAirCabinClass::Business => Self::Business,
        }
    }
}

impl From<AirCabinClass> for FfiAirCabinClass {
    fn from(v: AirCabinClass) -> Self {
        match v {
            AirCabinClass::Economy => Self::Economy,
            AirCabinClass::Comfort => Self::Comfort,
            AirCabinClass::Business => Self::Business,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAirCabinOption {
    pub fare_id: String,
    pub cabin: FfiAirCabinClass,
    pub price_dirham: u64,
    pub seats_left: u32,
    pub baggage_kg: u16,
    pub refundable: bool,
}

impl From<AirCabinOption> for FfiAirCabinOption {
    fn from(c: AirCabinOption) -> Self {
        Self {
            fare_id: c.fare_id,
            cabin: c.cabin.into(),
            price_dirham: c.price_dirham,
            seats_left: c.seats_left as u32,
            baggage_kg: c.baggage_kg,
            refundable: c.refundable,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTripOffer {
    pub offer_id: String,
    pub mode: FfiTransportMode,
    pub service_number: String,
    pub travel_date: String,
    pub departure_time: String,
    pub arrival_time: String,
    pub origin_label: String,
    pub destination_label: String,
    pub min_price_dirham: u64,
    pub available_count: u32,
    pub rail_checkout_path: Option<String>,
    pub rail_wagon_classes: Vec<String>,
    pub air_flight_id: Option<String>,
    pub air_airline_code: Option<String>,
    pub air_direct_flight: Option<bool>,
    pub air_cabins: Vec<FfiAirCabinOption>,
}

impl From<TripOffer> for FfiTripOffer {
    fn from(o: TripOffer) -> Self {
        match o.details {
            OfferDetails::Rail(RailOfferDetails {
                checkout_path,
                wagon_classes,
            }) => Self {
                offer_id: o.offer_id,
                mode: o.mode.into(),
                service_number: o.service_number,
                travel_date: o.travel_date,
                departure_time: o.departure_time,
                arrival_time: o.arrival_time,
                origin_label: o.origin_label,
                destination_label: o.destination_label,
                min_price_dirham: o.min_price_dirham,
                available_count: o.available_count as u32,
                rail_checkout_path: Some(checkout_path),
                rail_wagon_classes: wagon_classes,
                air_flight_id: None,
                air_airline_code: None,
                air_direct_flight: None,
                air_cabins: Vec::new(),
            },
            OfferDetails::Air(AirOfferDetails {
                flight_id,
                airline_code,
                direct_flight,
                cabins,
            }) => Self {
                offer_id: o.offer_id,
                mode: o.mode.into(),
                service_number: o.service_number,
                travel_date: o.travel_date,
                departure_time: o.departure_time,
                arrival_time: o.arrival_time,
                origin_label: o.origin_label,
                destination_label: o.destination_label,
                min_price_dirham: o.min_price_dirham,
                available_count: o.available_count as u32,
                rail_checkout_path: None,
                rail_wagon_classes: Vec::new(),
                air_flight_id: Some(flight_id),
                air_airline_code: Some(airline_code),
                air_direct_flight: Some(direct_flight),
                air_cabins: cabins.into_iter().map(FfiAirCabinOption::from).collect(),
            },
        }
    }
}
