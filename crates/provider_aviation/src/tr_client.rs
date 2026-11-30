use std::sync::Arc;

use reqwest::header::{HeaderMap, HeaderValue, ACCEPT_LANGUAGE};
use scraper::{Html, Selector};
use velox_domain::error::DomainError;
use velox_domain::model::money::{Currency, CurrencyRates, Money};
use velox_domain::model::offer::{
    AirCabinClass, AirCabinOption, AirOfferDetails, OfferDetails, TripOffer,
};
use velox_domain::model::passenger::{ContactInfo, Gender, PassengerInput};
use velox_domain::model::transport::{Locale, TransportMode};
use velox_infra_http::{HttpSessionPool, RequestPriority};

use crate::config::AviationConfig;

/// Secondary ASP.NET MVC fallback client for `https://turkmenistanairlinestr.com/tr-TR`.
pub struct TrClient {
    config: AviationConfig,
    pool: Arc<HttpSessionPool>,
}

impl TrClient {
    pub fn new(config: AviationConfig, pool: Arc<HttpSessionPool>) -> Self {
        Self { config, pool }
    }

    fn url(&self, path: &str) -> String {
        let base = self.config.tr_base_url.trim_end_matches('/');
        let rel = path.trim_start_matches('/');
        format!("{base}/{rel}")
    }

    fn headers(&self, locale: Locale) -> HeaderMap {
        let mut h = HeaderMap::new();
        h.insert(ACCEPT_LANGUAGE, HeaderValue::from_static(locale.as_code()));
        h
    }

    pub async fn search_flights(
        &self,
        from: &str,
        to: &str,
        date_iso: &str,
        adults: usize,
        locale: Locale,
        rates: CurrencyRates,
    ) -> Result<Vec<TripOffer>, DomainError> {
        self.pool
            .governor()
            .acquire(RequestPriority::Normal)
            .await?;
        let path = format!(
            "tr-TR/Flight/Availability?from={}&to={}&date={}&adult={}",
            from.trim().to_uppercase(),
            to.trim().to_uppercase(),
            date_iso.trim(),
            adults.max(1)
        );
        let resp = self
            .pool
            .http()
            .get(self.url(&path))
            .headers(self.headers(locale))
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("TR portal GET: {e}")))?;

        let status = resp.status();
        let html = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("TR portal read: {e}")))?;

        if !status.is_success() {
            return Err(DomainError::Protocol(format!(
                "TR portal HTTP {}",
                status.as_u16()
            )));
        }

        Ok(parse_tr_availability_html(&html, from, to, date_iso, rates))
    }

    pub async fn submit_ticketing(
        &self,
        flight_id: &str,
        passengers: &[PassengerInput],
        contact: &ContactInfo,
        locale: Locale,
    ) -> Result<String, DomainError> {
        self.pool.governor().acquire(RequestPriority::High).await?;
        let mut form: Vec<(String, String)> = vec![
            ("FlightId".into(), flight_id.to_string()),
            ("ContactEmail".into(), contact.email.trim().to_string()),
            (
                "ContactPhone".into(),
                contact.phone_digits.trim().to_string(),
            ),
        ];
        for (i, p) in passengers.iter().enumerate() {
            form.push((format!("Passengers[{i}].Name"), p.name.trim().to_string()));
            form.push((
                format!("Passengers[{i}].Surname"),
                p.surname.trim().to_string(),
            ));
            form.push((
                format!("Passengers[{i}].BirthDate"),
                p.dob.trim().to_string(),
            ));
            form.push((
                format!("Passengers[{i}].Gender"),
                match p.gender {
                    Gender::Male => "M".into(),
                    Gender::Female => "F".into(),
                },
            ));
            form.push((
                format!("Passengers[{i}].DocumentNo"),
                format!("{}{}", p.identity_prefix.trim(), p.identity_number.trim()),
            ));
            if let Some(exp) = p
                .passport_expiry
                .as_deref()
                .filter(|s| !s.trim().is_empty())
            {
                form.push((
                    format!("Passengers[{i}].PassportExpiry"),
                    exp.trim().to_string(),
                ));
            }
        }

        let resp = self
            .pool
            .http()
            .post(self.url("tr-TR/Flight/Ticketing"))
            .headers(self.headers(locale))
            .form(&form)
            .send()
            .await
            .map_err(|e| DomainError::Protocol(format!("TR ticketing POST: {e}")))?;

        let final_url = resp.url().to_string();
        let status = resp.status();
        let body = resp
            .text()
            .await
            .map_err(|e| DomainError::Protocol(format!("TR ticketing read: {e}")))?;

        if !status.is_success() && !status.is_redirection() {
            return Err(DomainError::Protocol(format!(
                "TR ticketing HTTP {}",
                status.as_u16()
            )));
        }

        if let Some(tree_d_url) = extract_3ds_action_url(&body, &self.config.tr_base_url) {
            return Ok(tree_d_url);
        }
        if final_url.contains("TreeDLoader") || final_url.contains("PaymentGate") {
            return Ok(final_url);
        }

        Err(DomainError::Protocol(
            "TR ticketing did not yield a TreeDLoader 3DS URL".into(),
        ))
    }
}

pub fn parse_tr_availability_html(
    html: &str,
    from: &str,
    to: &str,
    date_iso: &str,
    rates: CurrencyRates,
) -> Vec<TripOffer> {
    let doc = Html::parse_document(html);
    let Ok(row_sel) = Selector::parse("[data-flight-id]") else {
        return Vec::new();
    };
    let mut out = Vec::new();
    for el in doc.select(&row_sel) {
        let attr = |k: &str| el.value().attr(k).unwrap_or("").trim().to_string();
        let fid = attr("data-flight-id");
        if fid.is_empty() {
            continue;
        }
        let price_val = attr("data-price").parse::<f64>().unwrap_or(0.0);
        let curr_raw = attr("data-currency");
        let currency = if curr_raw.is_empty() {
            Currency::Usd
        } else {
            Currency::from_code_lossy(&curr_raw)
        };
        let money = Money::from_major_f64(price_val, currency);
        let dirham = money.to_tmt_dirham(rates);
        let display_minor = if currency == Currency::Tmt {
            None
        } else {
            Some(money.minor_units)
        };
        let svc = attr("data-flight-no");
        let service_number = if svc.is_empty() {
            format!("T5-{fid}")
        } else {
            svc
        };
        let dep = attr("data-dep-time");
        let arr = attr("data-arr-time");
        let seats = attr("data-seats").parse::<usize>().unwrap_or(4);

        out.push(TripOffer {
            offer_id: format!("tr:{fid}"),
            mode: TransportMode::Air,
            service_number,
            travel_date: date_iso.to_string(),
            departure_time: dep,
            arrival_time: arr,
            origin_label: from.trim().to_uppercase(),
            destination_label: to.trim().to_uppercase(),
            min_price_dirham: dirham,
            currency,
            display_amount_minor: display_minor,
            available_count: seats,
            details: OfferDetails::Air(AirOfferDetails {
                flight_id: fid.clone(),
                airline_code: "T5".into(),
                direct_flight: true,
                cabins: vec![AirCabinOption {
                    fare_id: fid,
                    cabin: AirCabinClass::Economy,
                    price_dirham: dirham,
                    display_amount_minor: display_minor,
                    seats_left: seats,
                    baggage_kg: 20,
                    refundable: false,
                }],
            }),
        });
    }
    out
}

pub fn extract_3ds_action_url(html: &str, base_url: &str) -> Option<String> {
    let doc = Html::parse_document(html);
    if let Ok(sel) = Selector::parse("form[action]") {
        for form in doc.select(&sel) {
            if let Some(action) = form.value().attr("action") {
                if action.contains("TreeDLoader") || action.contains("PaymentGate") {
                    if action.starts_with("http") {
                        return Some(action.to_string());
                    }
                    let base = base_url.trim_end_matches('/');
                    let rel = action.trim_start_matches('/');
                    return Some(format!("{base}/{rel}"));
                }
            }
        }
    }
    None
}
