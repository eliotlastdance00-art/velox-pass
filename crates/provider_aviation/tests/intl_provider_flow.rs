#![allow(clippy::unwrap_used)]

use std::sync::{Arc, Mutex};

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use velox_domain::model::money::Currency;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, BookingCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, LocationId, RouteQuery, TransportMode,
};
use velox_domain::ports::TransportProvider;
use velox_infra_http::HttpSessionPool;
use velox_provider_aviation::{AviationConfig, AviationProvider};

async fn spawn_http_mock<F>(handler: F) -> String
where
    F: Fn(&str, &str, &str) -> (u16, &'static str, String) + Send + Sync + 'static,
{
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let handler = Arc::new(handler);
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = listener.accept().await {
            let handler = Arc::clone(&handler);
            tokio::spawn(async move {
                let mut buf = Vec::new();
                let mut tmp = [0u8; 4096];
                let header_end;
                loop {
                    let n = stream.read(&mut tmp).await.unwrap_or(0);
                    if n == 0 {
                        return;
                    }
                    buf.extend_from_slice(&tmp[..n]);
                    if let Some(pos) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
                        header_end = pos + 4;
                        break;
                    }
                }
                let hdrs = String::from_utf8_lossy(&buf[..header_end]).to_string();
                let content_len = hdrs
                    .lines()
                    .find_map(|l| {
                        let (k, v) = l.split_once(':')?;
                        if k.trim().eq_ignore_ascii_case("content-length") {
                            v.trim().parse::<usize>().ok()
                        } else {
                            None
                        }
                    })
                    .unwrap_or(0);
                while buf.len() < header_end + content_len {
                    let n = stream.read(&mut tmp).await.unwrap_or(0);
                    if n == 0 {
                        break;
                    }
                    buf.extend_from_slice(&tmp[..n]);
                }
                let req_line = hdrs.lines().next().unwrap_or("");
                let target = req_line.split_whitespace().nth(1).unwrap_or("/");
                let body =
                    String::from_utf8_lossy(&buf[header_end..header_end + content_len]).to_string();
                let (code, ctype, resp_body) = handler(target, &hdrs, &body);
                let reason = match code {
                    200 => "OK",
                    403 => "Forbidden",
                    404 => "Not Found",
                    503 => "Service Unavailable",
                    _ => "Error",
                };
                let resp = format!(
                    "HTTP/1.1 {code} {reason}\r\nContent-Type: {ctype}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{resp_body}",
                    resp_body.len()
                );
                let _ = stream.write_all(resp.as_bytes()).await;
            });
        }
    });
    format!("http://{addr}")
}

fn intl_passengers() -> Vec<PassengerInput> {
    vec![PassengerInput {
        name: "KEMAL".into(),
        surname: "ATAYEW".into(),
        dob: "1991-04-12".into(),
        gender: Gender::Male,
        tariff: Tariff::Adult,
        identity_type: IdentityType::Passport,
        identity_prefix: "P".into(),
        identity_number: "8877665".into(),
        nationality: Some("TR".into()),
        passport_expiry: Some("2031-05-01".into()),
    }]
}

#[tokio::test]
async fn tm_external_type_flight_2_and_non_resident_booking_flow() {
    let seen_booking = Arc::new(Mutex::new(String::new()));
    let seen_booking_c = Arc::clone(&seen_booking);
    let tm_url = spawn_http_mock(move |path, _hdrs, body| {
        if path.starts_with("/api/v1/auth/login") {
            return (200, "application/json", r#"{"token":"app-tok"}"#.into());
        }
        if path.starts_with("/api/v1/GetExternalPorts") {
            return (200, "application/json", r#"{"data":[{"portcode":"IST","portname":"Istanbul","cityname":"Istanbul","countryname":"Turkey"}]}"#.into());
        }
        if path.starts_with("/api/v1/getCountries") {
            return (200, "application/json", r#"{"data":[{"id":1,"name":"Turkmenistan","code":"TM","dial_code":"+993"},{"id":90,"name":"Turkey","code":"TR","dial_code":"+90"}]}"#.into());
        }
        if path.starts_with("/api/v1/GetBanks") {
            return (200, "application/json", r#"{"data":[{"code":"halkbank","available":true,"title_":"Altyn Asyr"}]}"#.into());
        }
        if path.starts_with("/api/v1/GetAirAvailability") {
            assert!(body.contains(r#""typeFlight":"2""#));
            return (200, "application/json", r#"{
              "data": {
                "isCaptcha": false,
                "searchKey": "EXT-KEY-1",
                "result": {"depart": {"selectedDate": [{
                  "searchId": 9001,
                  "connectedFlight": [{
                    "depDate1_formatted": "20/12/2026",
                    "arrivDate_formatted": "20/12/2026",
                    "depTime_formatted": "10:15",
                    "arrivTime_formatted": "12:30",
                    "flightDepartPort_formatted": {"portcode":"ASB","portname":"Ashgabat","cityname":"Ashgabat","countryname":"TM"},
                    "flightArrPort_formatted": {"portcode":"IST","portname":"Istanbul","cityname":"Istanbul","countryname":"TR"},
                    "flighSegDetails": {"flightNumber": "T5-905"},
                    "seat": 5,
                    "BookingClassList": [{
                      "bookingClassId": 333,
                      "cabin": "Economy",
                      "seat": 5,
                      "pricingInfo": {"totalAmount":{"currency":{"code":"TMT"},"value":3200.0}, "ADLT":{"adultTotFareAmtVal":3200.0}},
                      "fareBaggageAllowance": {"maxAllowedWeight":{"weight":30,"unitOfMeasureCode":"KG"}}
                    }]
                  }]
                }]}}
              }
            }"#.into());
        }
        if path.starts_with("/api/v1/CreateBooking") {
            *seen_booking_c.lock().unwrap() = body.to_string();
            return (200, "application/json", r#"{"data":{"message":"ok","checkoutUrl":"https://pay.tm/checkout?mdOrder=ext-1"}}"#.into());
        }
        (404, "application/json", "{}".into())
    }).await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: tm_url,
        enable_com_fallback: false,
        enable_tr_fallback: false,
        ..Default::default()
    };

    let provider = AviationProvider::new(cfg, pool, None);
    provider.set_customer_token(Some("cust-tok-9".into()));
    let ports = provider
        .fetch_ports_for_scope(false, Some("ASB"), Locale::En)
        .await;
    assert!(ports.iter().any(|a| a.code == "IST"));

    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("IST"),
                travel_date: "2026-12-20".into(),
                return_date: None,
                adult_count: 1,
                child_count: 0,
                infant_count: 0,
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].currency, Currency::Tmt);
    assert_eq!(offers[0].min_price_dirham, 320_000);

    let hold = provider
        .create_booking_hold(
            &offers[0],
            &BookingCriteria::Air(AirCriteria {
                cabin_priority: vec![AirCabinClass::Economy],
                preferred_bank: Some(BankKind::AltynAsyr),
                resident: Some(false),
                ..Default::default()
            }),
            &intl_passengers(),
            &ContactInfo {
                phone_digits: "+905551112233".into(),
                email: "k@example.com".into(),
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(hold.currency, Currency::Tmt);
    assert_eq!(hold.md_order.as_deref(), Some("ext-1"));
    let sent = seen_booking.lock().unwrap().clone();
    assert!(sent.contains(r#""resident":0"#));
    assert!(sent.contains(r#""adultcitizenid1":90"#));
    assert!(sent.contains(r#""adultexpdt1":"05/01/2031""#));
}

#[tokio::test]
async fn international_route_falls_back_to_com_drct_when_tm_geoblocked() {
    let tm_403 = spawn_http_mock(|_, _, _| (403, "text/plain", "Geo blocked".into())).await;
    let saw_headers = Arc::new(Mutex::new(false));
    let saw_headers_c = Arc::clone(&saw_headers);
    let com_url = spawn_http_mock(move |path, hdrs, _body| {
        if hdrs.to_lowercase().contains("x-csrf-token: csrf-123")
            && hdrs.to_lowercase().contains("x-recaptcha-token: rc-456")
        {
            *saw_headers_c.lock().unwrap() = true;
        }
        if path.starts_with("/api/search/calendar") {
            return (200, "application/json", r#"[{"date":"2026-12-22","price":420.0,"currency":"USD","available":true,"seats":5}]"#.into());
        }
        if path.starts_with("/api/search?") {
            return (200, "application/json", r#"{"offers":[{
                "id":"DRCT-99",
                "flight_number":"T5-911",
                "origin":"ASB",
                "destination":"FRA",
                "departure_date":"2026-12-22",
                "departure_time":"04:10",
                "arrival_time":"07:55",
                "currency":"EUR",
                "price":400.0,
                "seats":3,
                "direct":true
            }]}"#.into());
        }
        if path.starts_with("/api/price") {
            return (200, "application/json", r#"{"id":"DRCT-99","price":410.0,"currency":"EUR","available":true}"#.into());
        }
        if path.starts_with("/api/order") {
            return (200, "application/json", r#"{"payload":{"id":"ORD-77","pnr":"ZX99PL","payment_url":"https://pay.drct.example/3ds/77","price":410.0,"currency":"EUR"}}"#.into());
        }
        (404, "application/json", "{}".into())
    }).await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: tm_403,
        com_base_url: com_url,
        com_csrf_token: Some("csrf-123".into()),
        com_recaptcha_token: Some("rc-456".into()),
        ..Default::default()
    };

    let provider = AviationProvider::new(cfg, pool, None);
    let schedules = provider
        .search_schedules(
            &RouteQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("FRA"),
                departure_date: "2026-12-22".into(),
                return_date: None,
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(schedules.len(), 1);
    assert!(schedules[0]
        .summary_note
        .as_deref()
        .unwrap()
        .contains("USD"));

    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("FRA"),
                travel_date: "2026-12-22".into(),
                return_date: None,
                adult_count: 1,
                child_count: 0,
                infant_count: 0,
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].currency, Currency::Eur);
    assert_eq!(offers[0].display_amount_minor, Some(40_000));
    assert_eq!(offers[0].min_price_dirham, 152_000); // 400 EUR * 3.80

    let hold = provider
        .create_booking_hold(
            &offers[0],
            &BookingCriteria::Air(AirCriteria::default()),
            &intl_passengers(),
            &ContactInfo {
                phone_digits: "63123456".into(),
                email: "k@example.com".into(),
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(hold.currency, Currency::Eur);
    assert_eq!(hold.display_amount_minor, Some(41_000));
    assert_eq!(hold.checkout_url, "https://pay.drct.example/3ds/77");
    assert_eq!(hold.summary.pnr_or_booking_code.as_deref(), Some("ZX99PL"));
    assert!(*saw_headers.lock().unwrap());
}

#[tokio::test]
async fn international_route_falls_back_to_tr_portal_when_tm_and_com_fail() {
    let fail_url = spawn_http_mock(|_, _, _| (503, "text/plain", "Unavailable".into())).await;
    let tr_url = spawn_http_mock(|path, _, _| {
        if path.starts_with("/tr-TR/Flight/Availability") {
            return (200, "text/html", r#"<html><body>
                <div data-flight-id="TR-501" data-flight-no="T5-922" data-dep-time="13:00" data-arr-time="16:20" data-price="310" data-currency="USD" data-seats="4"></div>
            </body></html>"#.into());
        }
        if path.starts_with("/tr-TR/Flight/Ticketing") {
            return (200, "text/html", r#"<html><body><form action="/PaymentGate/TreeDLoader?tx=998"></form></body></html>"#.into());
        }
        (404, "text/html", "".into())
    }).await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: fail_url.clone(),
        com_base_url: fail_url,
        tr_base_url: tr_url,
        ..Default::default()
    };

    let provider = AviationProvider::new(cfg, pool, None);
    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("IST"),
                destination: LocationId::new("ASB"),
                travel_date: "2026-12-25".into(),
                return_date: None,
                adult_count: 1,
                child_count: 0,
                infant_count: 0,
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].currency, Currency::Usd);
    assert_eq!(offers[0].display_amount_minor, Some(31_000));

    let hold = provider
        .create_booking_hold(
            &offers[0],
            &BookingCriteria::Air(AirCriteria::default()),
            &intl_passengers(),
            &ContactInfo {
                phone_digits: "63123456".into(),
                email: "k@example.com".into(),
            },
            Locale::En,
        )
        .await
        .unwrap();
    assert!(hold
        .checkout_url
        .ends_with("/PaymentGate/TreeDLoader?tx=998"));
    assert_eq!(hold.currency, Currency::Usd);
}

/// #149: once a fallback host has proven unreachable, the next search must skip
/// it instead of paying another connect timeout — and must still work.
#[tokio::test]
async fn an_unreachable_fallback_is_skipped_on_the_next_search() {
    let dead_url = spawn_http_mock(|_, _, _| (503, "text/plain", "Unavailable".into())).await;
    let com_url = spawn_http_mock(|_, _, _| (503, "text/plain", "Unavailable".into())).await;
    let tr_url = spawn_http_mock(|path, _, _| {
        if path.starts_with("/tr-TR/Flight/Availability") {
            return (
                200,
                "text/html",
                r#"<html><body>
                <div data-flight-id="TR-777" data-flight-no="T5-933" data-dep-time="09:00" data-arr-time="12:20" data-price="280" data-currency="USD" data-seats="3"></div>
            </body></html>"#
                    .into(),
            );
        }
        (404, "text/html", "".into())
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: dead_url,
        com_base_url: com_url,
        tr_base_url: tr_url,
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    let query = AvailabilityQuery {
        mode: TransportMode::Air,
        origin: LocationId::new("IST"),
        destination: LocationId::new("ASB"),
        travel_date: "2026-12-25".into(),
        return_date: None,
        adult_count: 1,
        child_count: 0,
        infant_count: 0,
    };

    // First search: com answers 503 (so it is *alive*, not unreachable).
    let first = provider
        .search_availability(&query, Locale::En)
        .await
        .unwrap();
    assert_eq!(first.len(), 1);

    // A hard transport failure must be remembered, and the search must still
    // return the same offers on the following call.
    let second = provider
        .search_availability(&query, Locale::En)
        .await
        .unwrap();
    assert_eq!(second.len(), 1);
    assert_eq!(second[0].service_number, first[0].service_number);
}
