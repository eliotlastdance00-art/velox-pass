use chrono::NaiveDate;
use velox_domain::error::DomainError;
use velox_domain::model::money::{Currency, CurrencyRates, Money};
use velox_domain::model::offer::{AirCabinClass, AirCriteria, OfferDetails, TripOffer};
use velox_domain::model::passenger::{ContactInfo, Gender, PassengerInput};
use velox_domain::model::ticket::{BankKind, BookingHold, HoldSummary};
use velox_domain::model::transport::{AvailabilityQuery, Locale, ScheduleEntry, TransportMode};

use crate::booking_mapper::SplitPassengers;
use crate::config::AviationConfig;
use crate::drct_client::DrctClient;
use crate::drct_models::{
    drct_calendar_to_schedules, drct_offer_to_trip_offer, DrctOrderPassenger, DrctOrderRequest,
};
use crate::intl_reach::Reach;
use crate::tm_booking::CachedAirOffer;
use crate::tr_client::TrClient;

/// Which fallback domains to attempt (#149).
#[derive(Debug, Clone, Copy)]
pub(crate) struct IntlReach {
    pub com: Reach,
    pub tr: Reach,
}

impl Default for IntlReach {
    fn default() -> Self {
        Self {
            com: Reach::Try,
            tr: Reach::Try,
        }
    }
}

/// What the fallback attempt learned, so the caller can remember dead domains.
#[derive(Debug, Default)]
pub(crate) struct IntlOutcome {
    /// Domains that could not be reached at all (transport failure).
    pub unreachable: Vec<&'static str>,
}

/// Result of the international fallback: offers plus what was learned.
pub(crate) type IntlSearchResult = (Vec<(TripOffer, CachedAirOffer)>, IntlOutcome);

#[allow(clippy::too_many_arguments)]
pub(crate) async fn search_intl_fallback_offers(
    drct: &DrctClient,
    tr: &TrClient,
    cfg: &AviationConfig,
    query: &AvailabilityQuery,
    origin_code: &str,
    dest_code: &str,
    locale: Locale,
    mut last_err: Option<DomainError>,
    reach: IntlReach,
) -> Result<IntlSearchResult, DomainError> {
    let mut outcome = IntlOutcome::default();
    if cfg.enable_com_fallback && reach.com == Reach::Try {
        match search_com_drct_offers(
            drct,
            query,
            origin_code,
            dest_code,
            locale,
            cfg.currency_rates,
        )
        .await
        {
            Ok(offers) if !offers.is_empty() => {
                return Ok((
                    offers
                        .into_iter()
                        .map(|o| {
                            let id = match &o.details {
                                OfferDetails::Air(a) => a.flight_id.clone(),
                                OfferDetails::Rail(_) => o.offer_id.clone(),
                            };
                            let cached = CachedAirOffer::ComDrct {
                                raw_offer_id: id,
                                trip_offer: o.clone(),
                            };
                            (o, cached)
                        })
                        .collect(),
                    outcome,
                ));
            }
            Ok(_) => {}
            Err(e) => {
                if crate::intl_reach::is_unreachable(&e) {
                    outcome.unreachable.push("com");
                }
                last_err = Some(e);
            }
        }
    }

    if cfg.enable_tr_fallback && reach.tr == Reach::Try {
        match tr
            .search_flights(
                origin_code,
                dest_code,
                &query.travel_date,
                usize::from(query.adult_count.max(1)),
                locale,
                cfg.currency_rates,
            )
            .await
        {
            Ok(offers) if !offers.is_empty() => {
                return Ok((
                    offers
                        .into_iter()
                        .map(|o| {
                            let fid = match &o.details {
                                OfferDetails::Air(a) => a.flight_id.clone(),
                                OfferDetails::Rail(_) => o.offer_id.clone(),
                            };
                            let cached = CachedAirOffer::TrPortal {
                                flight_id: fid,
                                trip_offer: o.clone(),
                            };
                            (o, cached)
                        })
                        .collect(),
                    outcome,
                ));
            }
            Ok(_) => return Ok((Vec::new(), outcome)),
            Err(e) => {
                if crate::intl_reach::is_unreachable(&e) {
                    outcome.unreachable.push("tr");
                }
                last_err = Some(e);
            }
        }
    }

    match last_err {
        Some(e) => Err(e),
        None => Ok((Vec::new(), outcome)),
    }
}

pub(crate) fn select_drct_cabin_totals(
    offer: &TripOffer,
    ac: &AirCriteria,
    split: &SplitPassengers<'_>,
) -> Option<(u64, Option<u64>, AirCabinClass)> {
    let OfferDetails::Air(air) = &offer.details else {
        return None;
    };
    let seated = split.seated_count().max(1) as u64;
    let priorities = if ac.cabin_priority.is_empty() {
        vec![
            AirCabinClass::Economy,
            AirCabinClass::Comfort,
            AirCabinClass::Business,
        ]
    } else {
        ac.cabin_priority.clone()
    };
    for wanted in priorities {
        if let Some(c) = air
            .cabins
            .iter()
            .filter(|c| {
                c.cabin == wanted
                    && c.seats_left >= seated as usize
                    && (!ac.require_baggage || c.baggage_kg > 0)
                    && (!ac.refundable_only || c.refundable)
            })
            .min_by_key(|c| c.price_dirham)
        {
            let total_dirham = c.price_dirham.saturating_mul(seated);
            let display_minor = c.display_amount_minor.map(|m| m.saturating_mul(seated));
            return Some((total_dirham, display_minor, c.cabin));
        }
    }
    None
}

pub(crate) fn validate_international_passports(
    passengers: &[PassengerInput],
) -> Result<(), DomainError> {
    for p in passengers {
        let exp = p.passport_expiry.as_deref().unwrap_or("").trim();
        if exp.is_empty() {
            return Err(DomainError::InvalidForm(format!(
                "international flights require passport expiry for {} {}",
                p.name, p.surname
            )));
        }
        NaiveDate::parse_from_str(exp, "%Y-%m-%d").map_err(|_| {
            DomainError::InvalidForm(format!(
                "invalid passport expiry '{exp}' for {} {}",
                p.name, p.surname
            ))
        })?;
    }
    Ok(())
}

pub(crate) async fn search_com_drct_schedules(
    drct: &DrctClient,
    origin_code: &str,
    dest_code: &str,
    locale: Locale,
) -> Result<Vec<ScheduleEntry>, DomainError> {
    let days = drct.fetch_calendar(origin_code, dest_code, locale).await?;
    Ok(drct_calendar_to_schedules(
        days,
        origin_code,
        dest_code,
        locale,
    ))
}

pub(crate) async fn search_com_drct_offers(
    drct: &DrctClient,
    query: &AvailabilityQuery,
    origin_code: &str,
    dest_code: &str,
    locale: Locale,
    rates: CurrencyRates,
) -> Result<Vec<TripOffer>, DomainError> {
    let raw = drct
        .search_offers(
            origin_code,
            dest_code,
            &query.travel_date,
            usize::from(query.adult_count.max(1)),
            usize::from(query.child_count),
            usize::from(query.infant_count),
            locale,
        )
        .await?;
    Ok(raw
        .iter()
        .filter_map(|o| {
            drct_offer_to_trip_offer(o, &query.travel_date, origin_code, dest_code, rates)
        })
        .collect())
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn create_drct_hold(
    drct: &DrctClient,
    raw_offer_id: &str,
    offer: &TripOffer,
    ac: &AirCriteria,
    passengers: &[PassengerInput],
    split: &SplitPassengers<'_>,
    contact: &ContactInfo,
    locale: Locale,
    rates: CurrencyRates,
) -> Result<BookingHold, DomainError> {
    validate_international_passports(passengers)?;
    let (mut total_dirham, mut display_minor, chosen_cabin) =
        select_drct_cabin_totals(offer, ac, split).ok_or(DomainError::InventoryTaken)?;
    let mut currency = offer.currency;

    // Confirm live DRCT pricing when /api/price is available (non-fatal if 404 on mock/alt hosts).
    if let Ok(price_info) = drct.price_offer(raw_offer_id, locale).await {
        if price_info.available == Some(false) {
            return Err(DomainError::InventoryTaken);
        }
        if let Some(p) = price_info.price.filter(|&v| v > 0.0) {
            if let Some(code) = price_info.currency.as_deref() {
                currency = Currency::from_code_lossy(code);
            }
            let money = Money::from_major_f64(p, currency);
            total_dirham = money.to_tmt_dirham(rates);
            display_minor = if currency == Currency::Tmt {
                None
            } else {
                Some(money.minor_units)
            };
        }
    }

    let order_pax = passengers
        .iter()
        .map(|p| {
            let pax_type = if split.infants.iter().any(|x| std::ptr::eq(*x, p)) {
                "INF"
            } else if split.children.iter().any(|x| std::ptr::eq(*x, p)) {
                "CHD"
            } else {
                "ADT"
            };
            DrctOrderPassenger {
                r#type: pax_type.to_string(),
                gender: match p.gender {
                    Gender::Male => "M".into(),
                    Gender::Female => "F".into(),
                },
                first_name: p.name.trim().to_string(),
                last_name: p.surname.trim().to_string(),
                birth_date: p.dob.trim().to_string(),
                nationality: p
                    .nationality
                    .as_deref()
                    .map(str::trim)
                    .filter(|s| !s.is_empty())
                    .unwrap_or("TM")
                    .to_string(),
                document_number: format!(
                    "{}{}",
                    p.identity_prefix.trim(),
                    p.identity_number.trim()
                ),
                document_expiry: p.passport_expiry.clone().unwrap_or_default(),
            }
        })
        .collect();

    let order = drct
        .create_order(
            &DrctOrderRequest {
                offer_id: raw_offer_id.to_string(),
                email: contact.email.trim().to_string(),
                phone: contact.phone_digits.trim().to_string(),
                passengers: order_pax,
            },
            locale,
        )
        .await?;

    if order.payment_url.trim().is_empty() {
        return Err(DomainError::Protocol(
            "DRCT order returned empty payment_url".into(),
        ));
    }

    if let Some(p) = order.price.filter(|&v| v > 0.0) {
        if let Some(code) = order.currency.as_deref() {
            currency = Currency::from_code_lossy(code);
        }
        let money = Money::from_major_f64(p, currency);
        total_dirham = money.to_tmt_dirham(rates);
        display_minor = if currency == Currency::Tmt {
            None
        } else {
            Some(money.minor_units)
        };
    }

    let hold_id = if order.id.trim().is_empty() {
        format!("drct-{raw_offer_id}")
    } else {
        order.id.clone()
    };
    let bank = ac.preferred_bank.unwrap_or(BankKind::AltynAsyr);
    Ok(BookingHold {
        hold_id,
        checkout_url: order.payment_url,
        bank,
        md_order: None,
        total_dirham,
        currency,
        display_amount_minor: display_minor,
        expires_at_unix: Some(chrono::Utc::now().timestamp() + 900),
        summary: HoldSummary {
            mode: TransportMode::Air,
            service_number: offer.service_number.clone(),
            origin: offer.origin_label.clone(),
            destination: offer.destination_label.clone(),
            departure_at: format!("{} {}", offer.travel_date, offer.departure_time),
            arrival_at: offer.arrival_time.clone(),
            unit_label: format!("{chosen_cabin:?} · {}", offer.service_number),
            total_dirham,
            currency,
            display_amount_minor: display_minor,
            pnr_or_booking_code: order.pnr,
        },
    })
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn create_tr_hold(
    tr: &TrClient,
    flight_id: &str,
    offer: &TripOffer,
    ac: &AirCriteria,
    passengers: &[PassengerInput],
    split: &SplitPassengers<'_>,
    contact: &ContactInfo,
    locale: Locale,
) -> Result<BookingHold, DomainError> {
    validate_international_passports(passengers)?;
    let (total_dirham, display_minor, chosen_cabin) =
        select_drct_cabin_totals(offer, ac, split).ok_or(DomainError::InventoryTaken)?;
    let checkout_url = tr
        .submit_ticketing(flight_id, passengers, contact, locale)
        .await?;
    let bank = ac.preferred_bank.unwrap_or(BankKind::AltynAsyr);
    Ok(BookingHold {
        hold_id: format!("tr-{flight_id}"),
        checkout_url,
        bank,
        md_order: None,
        total_dirham,
        currency: offer.currency,
        display_amount_minor: display_minor,
        expires_at_unix: Some(chrono::Utc::now().timestamp() + 900),
        summary: HoldSummary {
            mode: TransportMode::Air,
            service_number: offer.service_number.clone(),
            origin: offer.origin_label.clone(),
            destination: offer.destination_label.clone(),
            departure_at: format!("{} {}", offer.travel_date, offer.departure_time),
            arrival_at: offer.arrival_time.clone(),
            unit_label: format!("{chosen_cabin:?} · {}", offer.service_number),
            total_dirham,
            currency: offer.currency,
            display_amount_minor: display_minor,
            pnr_or_booking_code: None,
        },
    })
}
