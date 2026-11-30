#![allow(clippy::unwrap_used)]

use std::sync::{Arc, Mutex};

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use velox_domain::model::money::Currency;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, BookingCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{AvailabilityQuery, Locale, RouteQuery, StationCode};
use velox_domain::ports::TransportProvider;
use velox_infra_http::{HttpPoolConfig, HttpSessionPool};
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
                let mut buf = vec![0u8; 32 * 1024];
                let n = stream.read(&mut buf).await.unwrap_or(0);
                if n == 0 {
                    return;
                }
                let raw = String::from_utf8_lossy(&buf[..n]).to_string();
                let mut lines = raw.split("\r\n");
                let req_line = lines.next().unwrap_or("");
                let target = req_line.split_whitespace().nth(1).unwrap_or("/");
                let header_end = raw.find("\r\n\r\n").unwrap_or(raw.len());
                let headers = &raw[..header_end];
                let body = if header_end + 4 <= raw.len() {
                    &raw[header_end + 4..]
                } else {
                    ""
                };
                let (code, ctype, resp_body) = handler(target, headers, body);
                let resp = format!(
                    "HTTP/1.1 {code} OK\r\nContent-Type: {ctype}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{resp_body}",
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
            return (200, "application/json", r#"{"data":{"token":"app-tok"}}"#.into());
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

    let pool = Arc::new(
        HttpSessionPool::new(HttpPoolConfig {
            min_request_interval_ms: 0,
            ..Default::default()
        })
        .unwrap(),
    );
    let mut cfg = AviationConfig::default();
    cfg.base_url = tm_url;
    cfg.enable_com_fallback = false;
    cfg.enable_tr_fallback = false;

    let provider = AviationProvider::new(cfg, pool, None);
    let ports = provider
        .fetch_ports_for_scope(false, Some("ASB"), Locale::En)
        .await;
    assert!(ports.iter().any(|a| a.code == "IST"));

    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                origin: StationCode("ASB".into()),
                destination: StationCode("IST".into()),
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

    let pool = Arc::new(
        HttpSessionPool::new(HttpPoolConfig {
            min_request_interval_ms: 0,
            ..Default::default()
        })
        .unwrap(),
    );
    let mut cfg = AviationConfig::default();
    cfg.base_url = tm_403;
    cfg.com_base_url = com_url;
    cfg.com_csrf_token = Some("csrf-123".into());
    cfg.com_recaptcha_token = Some("rc-456".into());

    let provider = AviationProvider::new(cfg, pool, None);
    let schedules = provider
        .search_schedules(
            &RouteQuery {
                origin: StationCode("ASB".into()),
                destination: StationCode("FRA".into()),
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
                origin: StationCode("ASB".into()),
                destination: StationCode("FRA".into()),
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

    let pool = Arc::new(
        HttpSessionPool::new(HttpPoolConfig {
            min_request_interval_ms: 0,
            ..Default::default()
        })
        .unwrap(),
    );
    let mut cfg = AviationConfig::default();
    cfg.base_url = fail_url.clone();
    cfg.com_base_url = fail_url;
    cfg.tr_base_url = tr_url;

    let provider = AviationProvider::new(cfg, pool, None);
    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                origin: StationCode("IST".into()),
                destination: StationCode("ASB".into()),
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
