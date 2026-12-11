#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::Arc;

use async_trait::async_trait;
use base64::engine::general_purpose::STANDARD as BASE64;
use base64::Engine;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use tokio::sync::Mutex;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, BookingCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{
    AvailabilityQuery, Locale, LocationId, RouteQuery, TransportMode,
};
use velox_domain::ports::{CaptchaChallenge, CaptchaKind, CaptchaPrompt, TransportProvider};
use velox_infra_http::HttpSessionPool;
use velox_provider_aviation::{AviationConfig, AviationProvider};

struct MockRequest {
    method: String,
    path: String,
    headers: HashMap<String, String>,
    body: String,
}

async fn read_http_request(stream: &mut tokio::net::TcpStream) -> Option<MockRequest> {
    let mut buf = Vec::new();
    let mut tmp = [0_u8; 4096];
    let header_end;
    loop {
        let n = stream.read(&mut tmp).await.ok()?;
        if n == 0 {
            return None;
        }
        buf.extend_from_slice(&tmp[..n]);
        if let Some(pos) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
            header_end = pos + 4;
            break;
        }
    }
    let header_str = String::from_utf8_lossy(&buf[..header_end]);
    let mut lines = header_str.split("\r\n");
    let req_line = lines.next()?;
    let mut parts = req_line.split_whitespace();
    let method = parts.next()?.to_string();
    let path = parts.next()?.to_string();
    let mut headers = HashMap::new();
    for line in lines {
        if let Some((k, v)) = line.split_once(':') {
            headers.insert(k.trim().to_lowercase(), v.trim().to_string());
        }
    }
    let content_len = headers
        .get("content-length")
        .and_then(|v| v.parse::<usize>().ok())
        .unwrap_or(0);
    while buf.len() < header_end + content_len {
        let n = stream.read(&mut tmp).await.ok()?;
        if n == 0 {
            break;
        }
        buf.extend_from_slice(&tmp[..n]);
    }
    let body = String::from_utf8_lossy(&buf[header_end..header_end + content_len]).to_string();
    Some(MockRequest {
        method,
        path,
        headers,
        body,
    })
}

async fn write_http_response(stream: &mut tokio::net::TcpStream, status: u16, json_body: &str) {
    let reason = match status {
        200 => "OK",
        401 => "Unauthorized",
        429 => "Too Many Requests",
        _ => "Error",
    };
    let resp = format!(
        "HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{json_body}",
        json_body.len()
    );
    let _ = stream.write_all(resp.as_bytes()).await;
}

struct FixedCaptchaPrompt {
    answer: String,
    calls: AtomicUsize,
}

#[async_trait]
impl CaptchaPrompt for FixedCaptchaPrompt {
    async fn solve_captcha(
        &self,
        challenge: &CaptchaChallenge,
        _locale: Locale,
    ) -> Result<String, DomainError> {
        self.calls.fetch_add(1, Ordering::SeqCst);
        assert_eq!(challenge.kind, CaptchaKind::Search);
        assert!(!challenge.image_png_bytes.is_empty());
        Ok(self.answer.clone())
    }
}

fn sample_passengers() -> Vec<PassengerInput> {
    vec![
        PassengerInput {
            name: "ALI".into(),
            surname: "WELIYEW".into(),
            dob: "1994-05-10".into(),
            gender: Gender::Male,
            tariff: Tariff::Adult,
            identity_type: IdentityType::Passport,
            identity_prefix: "I-AS".into(),
            identity_number: "123456".into(),
            nationality: None,
            passport_expiry: None,
        },
        PassengerInput {
            name: "AYNA".into(),
            surname: "WELIYEWA".into(),
            dob: "2024-01-15".into(),
            gender: Gender::Female,
            tariff: Tariff::Child,
            identity_type: IdentityType::BirthCertificate,
            identity_prefix: "I-AS".into(),
            identity_number: "654321".into(),
            nationality: None,
            passport_expiry: None,
        },
    ]
}

#[tokio::test]
async fn domestic_search_captcha_hold_and_ticket_history_work_against_mock_tm() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let captured_booking = Arc::new(Mutex::new(Option::<serde_json::Value>::None));
    let captured_booking_srv = captured_booking.clone();
    let search_hits = Arc::new(AtomicUsize::new(0));
    let search_hits_srv = search_hits.clone();

    tokio::spawn(async move {
        let png_b64 = BASE64.encode([0x89_u8, 0x50, 0x4E, 0x47]);
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let captured_booking_srv = captured_booking_srv.clone();
            let search_hits_srv = search_hits_srv.clone();
            let png_b64 = png_b64.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        assert_eq!(v["login"], "android");
                        assert_eq!(v["password"], "HayG](bk3%6,rEdA");
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-1"}"#).await;
                    }
                    ("POST", "/api/v1/GetAirAvailability") => {
                        assert_eq!(
                            req.headers.get("authorization").map(String::as_str),
                            Some("Bearer api-tok-1")
                        );
                        assert!(req
                            .headers
                            .get("user-agent")
                            .is_some_and(|u| u.starts_with("Android/14;")));
                        // Guest search must NOT attach customer token when none logged in.
                        let hit = search_hits_srv.fetch_add(1, Ordering::SeqCst);
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        assert_eq!(v["typeFlight"], "1");
                        assert_eq!(v["departDate"], "12/05/2026");
                        if hit == 0 {
                            write_http_response(
                                &mut stream,
                                200,
                                r#"{"data":{"isCaptcha":true,"needConfirm":false,"searchKey":""}}"#,
                            )
                            .await;
                        } else {
                            assert_eq!(v["key"], "cap-key-1");
                            assert_eq!(v["captcha_api"], "7391");
                            write_http_response(
                                &mut stream,
                                200,
                                r#"{
                                  "data":{
                                    "isCaptcha":false,
                                    "needConfirm":false,
                                    "searchKey":"SK-DOM-1",
                                    "result":{
                                      "depart":{
                                        "selectedDate":[{
                                          "searchId":101,
                                          "connectedFlight":[{
                                            "depDate1_formatted":"05/12/2026",
                                            "arrivDate_formatted":"05/12/2026",
                                            "depTime_formatted":"06:20",
                                            "arrivTime_formatted":"07:20",
                                            "flightDepartPort_formatted":{"portcode":"ASB","portname":"Aşgabat","cityname":"Aşgabat","countryname":"TM"},
                                            "flightArrPort_formatted":{"portcode":"KRW","portname":"Türkmenbaşy","cityname":"Türkmenbaşy","countryname":"TM"},
                                            "duration_formatted":"01:00",
                                            "flighSegDetails":{"flightNumber":"T5-241","distance":520},
                                            "seat":6,
                                            "BookingClassList":[{
                                              "bookingClassId":555,
                                              "cabin":"Economy",
                                              "seat":6,
                                              "pricingInfo":{
                                                "totalAmount":{"currency":{"code":"TMT"},"value":256.0},
                                                "ADLT":{"adultTotFareAmtVal":256.0},
                                                "CHLD":{"childTotFareAmtVal":128.0},
                                                "INFT":{"infantTotFareAmtVal":0.0}
                                              },
                                              "fareBaggageAllowance":{"maxAllowedWeight":{"weight":20,"unitOfMeasureCode":"KG"}}
                                            }]
                                          }]
                                        }]
                                      }
                                    }
                                  }
                                }"#,
                            )
                            .await;
                        }
                    }
                    ("GET", "/api/v1/captcha/finding") => {
                        let body = format!(
                            r#"{{"key":"cap-key-1","img":"data:image/png;base64,{png_b64}"}}"#
                        );
                        write_http_response(&mut stream, 200, &body).await;
                    }
                    ("POST", "/api/v1/GetAirAvailabilityForMonth") => {
                        assert!(req.body.contains("name=\"departPort\"\r\n\r\nASB"));
                        assert!(req
                            .body
                            .contains("name=\"departMonthDate\"\r\n\r\n12/01/2026"));
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":{"result":{"depart":{"availabledDate":{"05/12/2026":{"price":256,"seat":6}}}}}}"#,
                        )
                        .await;
                    }
                    ("GET", "/api/v1/GetBanks") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":[{"code":"halkbank","image":"","available":true,"title_":"Altyn Asyr"}]}"#,
                        )
                        .await;
                    }
                    ("GET", "/api/v1/getCountries") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":[{"id":216,"name":"Turkmenistan","dial_code":"+993"}]}"#,
                        )
                        .await;
                    }
                    ("POST", "/api/v1/customers/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"cust-tok-9"}"#).await;
                    }
                    ("POST", "/api/v1/CreateBooking") => {
                        assert_eq!(
                            req.headers
                                .get("x-customer-authorization")
                                .map(String::as_str),
                            Some("Bearer cust-tok-9")
                        );
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        *captured_booking_srv.lock().await = Some(v);
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":{"message":"ok","checkoutUrl":"https://mpi.gov.tm/pay?mdOrder=air-md-77"}}"#,
                        )
                        .await;
                    }
                    ("GET", "/api/v1/customers/info") => {
                        if req.headers.contains_key("x-customer-authorization") {
                            write_http_response(&mut stream, 200, r#"{"data":{"id":1}}"#).await;
                        } else {
                            write_http_response(&mut stream, 403, r#"{"message":"Unauthorised"}"#)
                                .await;
                        }
                    }
                    ("POST", "/api/v1/customers/booking/list") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":[{"PNRNumber":"PNR777","bookingCode":"BC777","trip":"ow","departure_airport":"ASB","departure_date":"05/12/2026","departure_time":"06:20","departure_ticket_type":"T5-241","arrival_airport":"KRW","arrival_date":"05/12/2026","arrival_time":"07:20","booking_total":256.0,"currency":"TMT","payment_status":"paid","booking_status":"booked"}]}"#,
                        )
                        .await;
                    }
                    _ => write_http_response(&mut stream, 404, r#"{"message":"not found"}"#).await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let prompt = Arc::new(FixedCaptchaPrompt {
        answer: "7391".into(),
        calls: AtomicUsize::new(0),
    });
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, Some(prompt.clone()));

    assert!(!provider
        .check_booking_session_alive(Locale::Tk)
        .await
        .unwrap());
    // #146: an api token alone is no longer a live air session — live search
    // needs the customer token, so this reports "not alive" until login.
    assert!(!provider.check_session_alive(Locale::Tk).await.unwrap());

    // Live search requires the customer token (#146); this fixture focuses on the
    // captcha/booking flow, so the customer session is seeded directly.
    provider.set_customer_token(Some("cust-tok-9".into()));
    assert!(provider.check_session_alive(Locale::Tk).await.unwrap());

    // 1. Schedule radar via GetAirAvailabilityForMonth
    let schedules = provider
        .search_schedules(
            &RouteQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("KRW"),
                departure_date: "2026-12-05".into(),
                return_date: None,
            },
            Locale::Tk,
        )
        .await
        .unwrap();
    assert_eq!(schedules.len(), 1);
    assert_eq!(
        schedules[0].summary_note.as_deref(),
        Some("256 TMT · 6 seats")
    );

    // 2. Flight search (customer token attached) triggers CaptchaPrompt once & resolves T5-241
    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("KRW"),
                travel_date: "2026-12-05".into(),
                return_date: None,
                adult_count: 1,
                child_count: 1,
                infant_count: 0,
            },
            Locale::Tk,
        )
        .await
        .unwrap();
    assert_eq!(prompt.calls.load(Ordering::SeqCst), 1);
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].service_number, "T5-241");
    assert_eq!(offers[0].departure_time, "06:20");
    assert_eq!(offers[0].min_price_dirham, 25_600);

    // 3. Evaluate offer (1 adult + 1 <5yo infant = 25,600 dirham)
    let criteria = BookingCriteria::Air(AirCriteria {
        allowed_flight_numbers: vec!["T5-241".into()],
        cabin_priority: vec![AirCabinClass::Economy],
        direct_only: true,
        require_baggage: true,
        refundable_only: false,
        preferred_bank: Some(BankKind::AltynAsyr),
        resident: None,
    });
    let pax = sample_passengers();
    let est = provider
        .evaluate_offer(&offers[0], &criteria, &pax, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(est, Some(25_600));

    // 4. Customer login + CreateBooking hold
    let test_pass =
        std::env::var("VELOX_TEST_INPUT").unwrap_or_else(|_| format!("mock-input-{}", addr.port()));
    let cust_tok = provider
        .login_customer("63123456", &test_pass, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(cust_tok, "cust-tok-9");
    assert!(provider
        .check_booking_session_alive(Locale::Tk)
        .await
        .unwrap());

    let hold = provider
        .create_booking_hold(
            &offers[0],
            &criteria,
            &pax,
            &ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            Locale::Tk,
        )
        .await
        .unwrap();
    assert_eq!(hold.md_order.as_deref(), Some("air-md-77"));
    assert_eq!(hold.total_dirham, 25_600);
    assert_eq!(hold.bank, BankKind::AltynAsyr);
    let now_s = chrono::Utc::now().timestamp();
    let exp = hold.expires_at_unix.expect("15-min hold expiry set");
    assert!(exp >= now_s + 850 && exp <= now_s + 950);

    let sent = captured_booking.lock().await.clone().unwrap();
    assert_eq!(sent["searchKey"], "SK-DOM-1");
    assert_eq!(sent["bookingClassId"], 555);
    assert_eq!(sent["paymentType"], "halkbank");
    assert_eq!(sent["adultcitizenid1"], 216);
    assert_eq!(sent["infantname1"], "AYNA");

    // 5. List customer tickets
    let tickets = provider.list_tickets(Locale::Tk).await.unwrap();
    assert_eq!(tickets.len(), 1);
    assert_eq!(tickets[0].booking_reference, "PNR777");
    assert_eq!(tickets[0].total_dirham, 25_600);
    assert!(tickets[0].unit_assignment.contains("20kg"));
}

#[tokio::test]
async fn reject_captcha_prompt_fails_fast_with_captcha_required() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let png_b64 = BASE64.encode([0x89_u8, 0x50, 0x4E, 0x47]);

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let png_b64 = png_b64.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-1"}"#).await;
                    }
                    ("POST", "/api/v1/GetAirAvailability") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":{"isCaptcha":true,"searchKey":""}}"#,
                        )
                        .await;
                    }
                    ("GET", "/api/v1/captcha/finding") => {
                        let body =
                            format!(r#"{{"key":"cap-k","img":"data:image/png;base64,{png_b64}"}}"#);
                        write_http_response(&mut stream, 200, &body).await;
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    // Live search needs the customer token (#146); this fixture tests the
    // captcha path only, so the session is seeded directly.
    provider.set_customer_token(Some("cust-tok-captcha".into()));
    let err = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("MYP"),
                travel_date: "2026-12-05".into(),
                return_date: None,
                adult_count: 1,
                child_count: 0,
                infant_count: 0,
            },
            Locale::Tk,
        )
        .await
        .unwrap_err();

    assert_eq!(
        err,
        DomainError::CaptchaRequired {
            kind: "search".into()
        }
    );
}

/// #146 regression: a rate-limited search must surface the rate limit instead of
/// silently returning the bundled timetable (which looked like live data).
#[tokio::test]
async fn a_rate_limited_search_reports_the_limit_instead_of_static_rows() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-1"}"#).await;
                    }
                    ("POST", "/api/v1/GetAirAvailabilityForMonth") => {
                        write_http_response(&mut stream, 429, r#"{"message":"limit exceeded"}"#)
                            .await;
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    provider.set_customer_token(Some("cust-tok-1".into()));
    let err = provider
        .search_schedules(
            &RouteQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("KEA"),
                departure_date: "2026-11-23".into(),
                return_date: None,
            },
            Locale::Tk,
        )
        .await
        .expect_err("a rate limit must not be hidden behind static rows");
    assert!(
        matches!(err, DomainError::RateLimited { .. }),
        "expected RateLimited, got {err:?}"
    );
}

/// #146: without a customer token the search endpoints answer `330 {"message":
/// "You must login"}`. The client must fail locally as `SessionExpired` (so the
/// UI can send the user to login) instead of making the call and falling back.
#[tokio::test]
async fn a_search_without_a_customer_token_asks_for_login() {
    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: "http://127.0.0.1:9".into(),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    let err = provider
        .search_schedules(
            &RouteQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("KEA"),
                departure_date: "2026-11-23".into(),
                return_date: None,
            },
            Locale::Tk,
        )
        .await
        .expect_err("no customer token means no live search");
    assert_eq!(err, DomainError::SessionExpired);
}

#[tokio::test]
async fn round_trip_search_pairs_legs_and_submits_rt_booking() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let captured = Arc::new(Mutex::new(Option::<serde_json::Value>::None));
    let captured_srv = captured.clone();

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let captured_srv = captured_srv.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-rt-1"}"#).await;
                    }
                    ("POST", "/api/v1/customers/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"cust-rt-1"}"#).await;
                    }
                    ("GET", "/api/v1/GetBanks") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":[{"code":"halkbank","available":true,"title_":"Altyn Asyr"}]}"#,
                        )
                        .await;
                    }
                    ("GET", "/api/v1/getCountries") => {
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":[{"id":1,"name":"Turkmenistan","dial_code":"+993"}]}"#,
                        )
                        .await;
                    }
                    ("POST", "/api/v1/GetAirAvailability") => {
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        assert_eq!(v["tripType"], "rt");
                        assert_eq!(v["arrivalDate"], "12/08/2026");
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{
                              "data":{
                                "isCaptcha":false,
                                "searchKey":"SK-RT-1",
                                "result":{
                                  "depart":{"selectedDate":[{
                                    "searchId":301,
                                    "connectedFlight":[{
                                      "depDate1_formatted":"05/12/2026","arrivDate_formatted":"05/12/2026",
                                      "depTime_formatted":"06:30","arrivTime_formatted":"07:30",
                                      "flighSegDetails":{"flightNumber":"T5-241"},
                                      "seat":4,
                                      "BookingClassList":[{
                                        "bookingClassId":801,"cabin":"Economy","seat":4,
                                        "pricingInfo":{"totalAmount":{"value":250.0},"ADLT":{"adultTotFareAmtVal":250.0}},
                                        "fareBaggageAllowance":{"maxAllowedWeight":{"weight":20,"unitOfMeasureCode":"KG"}}
                                      }]
                                    }]
                                  }]},
                                  "return":{"selectedDate":[{
                                    "searchId":402,
                                    "connectedFlight":[{
                                      "depDate1_formatted":"08/12/2026","arrivDate_formatted":"08/12/2026",
                                      "depTime_formatted":"20:30","arrivTime_formatted":"21:30",
                                      "flighSegDetails":{"flightNumber":"T5-248"},
                                      "seat":4,
                                      "BookingClassList":[{
                                        "bookingClassId":902,"cabin":"Economy","seat":4,
                                        "pricingInfo":{"totalAmount":{"value":250.0},"ADLT":{"adultTotFareAmtVal":250.0}},
                                        "fareBaggageAllowance":{"maxAllowedWeight":{"weight":20,"unitOfMeasureCode":"KG"}}
                                      }]
                                    }]
                                  }]}
                                }
                              }
                            }"#,
                        )
                        .await;
                    }
                    ("POST", "/api/v1/CreateBooking") => {
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        *captured_srv.lock().await = Some(v);
                        write_http_response(
                            &mut stream,
                            200,
                            r#"{"data":{"message":"ok","checkoutUrl":"https://mpi.gov.tm/pay?mdOrder=rt-99"}}"#,
                        )
                        .await;
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    let test_pass =
        std::env::var("VELOX_TEST_INPUT").unwrap_or_else(|_| format!("mock-input-{}", addr.port()));
    provider
        .login_customer("63123456", &test_pass, Locale::Tk)
        .await
        .unwrap();

    let offers = provider
        .search_availability(
            &AvailabilityQuery {
                mode: TransportMode::Air,
                origin: LocationId::new("ASB"),
                destination: LocationId::new("KRW"),
                travel_date: "2026-12-05".into(),
                return_date: Some("2026-12-08".into()),
                adult_count: 1,
                child_count: 0,
                infant_count: 0,
            },
            Locale::Tk,
        )
        .await
        .unwrap();
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].service_number, "T5-241/T5-248");
    assert_eq!(offers[0].min_price_dirham, 50_000);

    let criteria = BookingCriteria::Air(AirCriteria::default());
    let pax = vec![sample_passengers()[0].clone()];
    let est = provider
        .evaluate_offer(&offers[0], &criteria, &pax, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(est, Some(50_000));

    let hold = provider
        .create_booking_hold(
            &offers[0],
            &criteria,
            &pax,
            &ContactInfo {
                phone_digits: "63123456".into(),
                email: "ali@example.tm".into(),
            },
            Locale::Tk,
        )
        .await
        .unwrap();
    assert_eq!(hold.total_dirham, 50_000);

    let sent = captured.lock().await.clone().unwrap();
    assert_eq!(sent["tripType"], "rt");
    assert_eq!(sent["searchId"], 301);
    assert_eq!(sent["bookingClassId"], 801);
    assert_eq!(sent["rtsearchId"], 402);
    assert_eq!(sent["rtbookingClassId"], 902);
}

#[tokio::test]
async fn customer_scoped_403_clears_stale_customer_token() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") | ("POST", "/api/v1/refresh_api_token") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-fresh"}"#).await;
                    }
                    ("POST", "/api/v1/customers/booking/list") => {
                        write_http_response(&mut stream, 403, r#"{"message":"forbidden"}"#).await;
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    provider.set_customer_token(Some("stale-customer-jwt".into()));
    assert!(provider.client().customer_token().is_some());

    let err = provider.list_tickets(Locale::Tk).await.unwrap_err();
    assert_eq!(err, DomainError::SessionExpired);
    assert!(provider.client().customer_token().is_none());
}

#[tokio::test]
async fn search_attaches_customer_token_when_logged_in_and_maps_330() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let auth_hits = Arc::new(AtomicUsize::new(0));
    let auth_hits_srv = auth_hits.clone();

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let auth_hits_srv = auth_hits_srv.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        auth_hits_srv.fetch_add(1, Ordering::SeqCst);
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-330"}"#).await;
                    }
                    ("POST", "/api/v1/refresh_api_token") => {
                        auth_hits_srv.fetch_add(1, Ordering::SeqCst);
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-ref"}"#).await;
                    }
                    ("POST", "/api/v1/GetAirAvailability") => {
                        let cust = req
                            .headers
                            .get("x-customer-authorization")
                            .map(String::as_str);
                        if cust == Some("Bearer cust-live-1") {
                            write_http_response(
                                &mut stream,
                                200,
                                r#"{"data":{"isCaptcha":false,"needConfirm":false,"searchKey":"SK","result":{"depart":{"selectedDate":[]}}}}"#,
                            )
                            .await;
                        } else {
                            write_http_response(
                                &mut stream,
                                330,
                                r#"{"data":null,"message":"You must login","success":false}"#,
                            )
                            .await;
                        }
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    let q = AvailabilityQuery {
        mode: TransportMode::Air,
        origin: LocationId::new("ASB"),
        destination: LocationId::new("KRW"),
        travel_date: "2026-12-05".into(),
        return_date: None,
        adult_count: 1,
        child_count: 0,
        infant_count: 0,
    };

    // Without a customer token the client fails locally (#146): no HTTP at all,
    // because the server would only answer `330 You must login`.
    let err = provider
        .search_availability(&q, Locale::Tk)
        .await
        .unwrap_err();
    assert_eq!(err, DomainError::SessionExpired);
    assert_eq!(auth_hits.load(Ordering::SeqCst), 0);

    // With customer token -> X-Customer-Authorization is attached & search succeeds.
    provider.set_customer_token(Some("cust-live-1".into()));
    let offers = provider.search_availability(&q, Locale::Tk).await.unwrap();
    assert!(offers.is_empty());
    assert_eq!(auth_hits.load(Ordering::SeqCst), 1);
}

struct MockNativeHttpBridge {
    calls: AtomicUsize,
}

#[async_trait]
impl velox_infra_http::NativeHttpBridge for MockNativeHttpBridge {
    async fn execute(
        &self,
        req: velox_infra_http::NativeHttpRequest,
    ) -> Result<velox_infra_http::NativeHttpResponse, String> {
        self.calls.fetch_add(1, Ordering::SeqCst);
        let body = if req.url.ends_with("/api/v1/auth/login") {
            r#"{"token":"native-api-tok"}"#
        } else if req.url.ends_with("/api/v1/customers/auth/login") {
            let auth = req
                .headers
                .iter()
                .find(|(k, _)| k.eq_ignore_ascii_case("authorization"))
                .map(|(_, v)| v.as_str());
            assert_eq!(auth, Some("Bearer native-api-tok"));
            r#"{"token":"native-cust-tok"}"#
        } else {
            "{}"
        };
        Ok(velox_infra_http::NativeHttpResponse {
            status: 200,
            headers: vec![("Content-Type".into(), "application/json".into())],
            body: body.as_bytes().to_vec(),
        })
    }
}

#[tokio::test]
async fn tm_client_falls_back_to_native_http_bridge_when_reqwest_fails() {
    // Bind and drop immediately so port refuses connections on reqwest.
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let dead_addr = listener.local_addr().unwrap();
    drop(listener);

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let bridge = Arc::new(MockNativeHttpBridge {
        calls: AtomicUsize::new(0),
    });
    pool.set_native_bridge(Some(bridge.clone()));

    let cfg = AviationConfig {
        base_url: format!("http://{dead_addr}"),
        ..Default::default()
    };
    let provider = AviationProvider::new(cfg, pool, None);
    let test_pass = std::env::var("VELOX_TEST_INPUT")
        .unwrap_or_else(|_| format!("mock-input-{}", dead_addr.port()));
    let cust_tok = provider
        .login_customer("63123456", &test_pass, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(cust_tok, "native-cust-tok");
    assert_eq!(bridge.calls.load(Ordering::SeqCst), 2);
}

struct RejectUntilCallCaptchaPrompt {
    succeed_on_call: usize,
    answer: String,
    calls: AtomicUsize,
}

#[async_trait]
impl CaptchaPrompt for RejectUntilCallCaptchaPrompt {
    async fn solve_captcha(
        &self,
        challenge: &CaptchaChallenge,
        _locale: Locale,
    ) -> Result<String, DomainError> {
        let idx = self.calls.fetch_add(1, Ordering::SeqCst);
        if idx < self.succeed_on_call {
            return Err(DomainError::InvalidCaptcha);
        }
        assert!(!challenge.image_png_bytes.is_empty());
        Ok(self.answer.clone())
    }
}

#[tokio::test]
async fn booking_refreshes_locally_until_confident_without_wasting_booking_posts() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let captcha_gets = Arc::new(AtomicUsize::new(0));
    let booking_posts = Arc::new(AtomicUsize::new(0));
    let captcha_gets_srv = captcha_gets.clone();
    let booking_posts_srv = booking_posts.clone();

    tokio::spawn(async move {
        let png_b64 = BASE64.encode([0x89_u8, 0x50, 0x4E, 0x47]);
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let captcha_gets_srv = captcha_gets_srv.clone();
            let booking_posts_srv = booking_posts_srv.clone();
            let png_b64 = png_b64.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-b"}"#).await;
                    }
                    ("GET", "/api/v1/captcha/booking") => {
                        let n = captcha_gets_srv.fetch_add(1, Ordering::SeqCst);
                        let body = format!(
                            r#"{{"key":"bk-key-{n}","img":"data:image/png;base64,{png_b64}"}}"#
                        );
                        write_http_response(&mut stream, 200, &body).await;
                    }
                    ("POST", "/api/v1/CreateBooking") => {
                        let post_idx = booking_posts_srv.fetch_add(1, Ordering::SeqCst);
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        if post_idx == 0 {
                            assert!(v["captcha_api"].as_str().unwrap_or("").is_empty());
                            write_http_response(&mut stream, 401, r#"{"message":"Wrong captcha"}"#)
                                .await;
                        } else {
                            assert_eq!(v["key"], "bk-key-4");
                            assert_eq!(v["captcha_api"], "51923");
                            write_http_response(
                                &mut stream,
                                200,
                                r#"{"data":{"message":"ok","checkoutUrl":"https://mpi.gov.tm/pay?mdOrder=bk-99"}}"#,
                            )
                            .await;
                        }
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let prompt = Arc::new(RejectUntilCallCaptchaPrompt {
        succeed_on_call: 4,
        answer: "51923".into(),
        calls: AtomicUsize::new(0),
    });
    let client = velox_provider_aviation::tm_client::TmClient::new(cfg, pool, Some(prompt.clone()));
    client.set_customer_token(Some("cust-tok-b".into()));

    let summary = client
        .create_booking(serde_json::json!({"searchKey": "SK-1"}), Locale::Tk)
        .await
        .unwrap();
    assert!(summary.checkout_url.contains("bk-99"));
    assert_eq!(captcha_gets.load(Ordering::SeqCst), 5);
    assert_eq!(prompt.calls.load(Ordering::SeqCst), 5);
    // Only 2 POSTs total: initial empty fast-path + 1 confident solved booking POST.
    assert_eq!(booking_posts.load(Ordering::SeqCst), 2);
}

#[tokio::test]
async fn login_caps_captcha_post_retries_and_fast_fails_bad_credentials() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let login_posts = Arc::new(AtomicUsize::new(0));
    let captcha_gets = Arc::new(AtomicUsize::new(0));
    let login_posts_srv = login_posts.clone();
    let captcha_gets_srv = captcha_gets.clone();

    tokio::spawn(async move {
        let png_b64 = BASE64.encode([0x89_u8, 0x50, 0x4E, 0x47]);
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let login_posts_srv = login_posts_srv.clone();
            let captcha_gets_srv = captcha_gets_srv.clone();
            let png_b64 = png_b64.clone();
            tokio::spawn(async move {
                let Some(req) = read_http_request(&mut stream).await else {
                    return;
                };
                match (req.method.as_str(), req.path.as_str()) {
                    ("POST", "/api/v1/auth/login") => {
                        write_http_response(&mut stream, 200, r#"{"token":"api-tok-l"}"#).await;
                    }
                    ("GET", "/api/v1/captcha/finding") => {
                        let n = captcha_gets_srv.fetch_add(1, Ordering::SeqCst);
                        let body = format!(
                            r#"{{"key":"lk-{n}","img":"data:image/png;base64,{png_b64}"}}"#
                        );
                        write_http_response(&mut stream, 200, &body).await;
                    }
                    ("POST", "/api/v1/customers/auth/login") => {
                        let v: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                        login_posts_srv.fetch_add(1, Ordering::SeqCst);
                        let is_bad_cred =
                            v["phone"].as_str().is_some_and(|p| p.ends_with("63000001"));
                        if is_bad_cred {
                            write_http_response(&mut stream, 401, r#"{"message":"Unauthorized"}"#)
                                .await;
                        } else {
                            write_http_response(&mut stream, 401, r#"{"message":"Wrong captcha"}"#)
                                .await;
                        }
                    }
                    _ => write_http_response(&mut stream, 404, "{}").await,
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let cfg = AviationConfig {
        base_url: format!("http://{addr}"),
        ..Default::default()
    };
    let prompt = Arc::new(FixedCaptchaPrompt {
        answer: "84210".into(),
        calls: AtomicUsize::new(0),
    });
    let provider = AviationProvider::new(cfg, pool, Some(prompt.clone()));
    let secret = std::env::var("VELOX_TEST_INPUT")
        .unwrap_or_else(|_| format!("mock-secret-{}", addr.port()));

    // 1) Wrong password must fail across phone format tries without touching CAPTCHA.
    let cred_err = provider
        .login_customer("63000001", &secret, Locale::Tk)
        .await
        .unwrap_err();
    assert_eq!(cred_err, DomainError::InvalidCredentials);
    assert_eq!(captcha_gets.load(Ordering::SeqCst), 0);
    assert_eq!(login_posts.load(Ordering::SeqCst), 3);

    // 2) Repeated server captcha rejection stops after MAX_CAPTCHA_ATTEMPTS (2) solved POSTs.
    let cap_err = provider
        .login_customer("63000002", &secret, Locale::Tk)
        .await
        .unwrap_err();
    assert_eq!(cap_err, DomainError::InvalidCaptcha);
    // 3 bad-credential POSTs + (1 initial empty POST + 2 solved CAPTCHA POSTs) = 6 total.
    assert_eq!(login_posts.load(Ordering::SeqCst), 6);
    assert_eq!(prompt.calls.load(Ordering::SeqCst), 2);
}
