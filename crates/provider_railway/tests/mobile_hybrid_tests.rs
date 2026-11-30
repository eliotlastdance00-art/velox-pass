#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::sync::{Arc, Mutex};

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{BerthPreference, BookingCriteria, RailCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{AvailabilityQuery, Locale, LocationId, TransportMode};
use velox_domain::ports::TransportProvider;
use velox_infra_http::HttpSessionPool;
use velox_provider_railway::provider::RailwayProvider;
use velox_provider_railway::RailTransportMode;

#[derive(Clone)]
struct RecordedReq {
    method: String,
    path: String,
    headers: String,
    body: String,
}

async fn spawn_mock_server<F>(handler: F) -> String
where
    F: Fn(&RecordedReq) -> (u16, String) + Send + Sync + 'static,
{
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let handler = Arc::new(handler);
    tokio::spawn(async move {
        loop {
            let Ok((mut sock, _)) = listener.accept().await else {
                break;
            };
            let h = Arc::clone(&handler);
            tokio::spawn(async move {
                let mut buf = vec![0u8; 32768];
                let n = sock.read(&mut buf).await.unwrap_or(0);
                if n == 0 {
                    return;
                }
                let raw = String::from_utf8_lossy(&buf[..n]).to_string();
                let (head, body) = raw.split_once("\r\n\r\n").unwrap_or((&raw, ""));
                let mut lines = head.lines();
                let req_line = lines.next().unwrap_or("");
                let mut parts = req_line.split_whitespace();
                let method = parts.next().unwrap_or("GET").to_string();
                let path = parts.next().unwrap_or("/").to_string();
                let req = RecordedReq {
                    method,
                    path,
                    headers: head.to_string(),
                    body: body.to_string(),
                };
                let (status, resp_body) = h(&req);
                let reason = match status {
                    200 => "OK",
                    401 => "Unauthorized",
                    429 => "Too Many Requests",
                    _ => "Error",
                };
                let http = format!(
                    "HTTP/1.1 {status} {reason}\r\nContent-Type: application/json\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{resp_body}",
                    resp_body.len()
                );
                let _ = sock.write_all(http.as_bytes()).await;
            });
        }
    });
    format!("http://{addr}")
}

#[tokio::test]
async fn mobile_api_auth_refresh_and_booking_flow_works() {
    let seen: Arc<Mutex<Vec<RecordedReq>>> = Arc::new(Mutex::new(Vec::new()));
    let seen_srv = Arc::clone(&seen);

    let mobile_base = spawn_mock_server(move |req| {
        seen_srv.lock().unwrap().push(req.clone());
        match (req.method.as_str(), req.path.as_str()) {
            ("POST", "/users") => (
                200,
                r#"{"success":true,"data":{"has_user":true,"is_verified":true}}"#.into(),
            ),
            ("POST", "/users/otp") => (
                200,
                r#"{"success":true,"data":{"token":{"access_token":"tok1","refresh_token":"ref1"}}}"#.into(),
            ),
            ("POST", "/auth/token") => (
                200,
                r#"{"success":true,"data":{"token":{"access_token":"tok2","refresh_token":"ref2"}}}"#.into(),
            ),
            ("GET", p) if p.starts_with("/trips?") => {
                if req.headers.contains("Bearer tok1") {
                    (
                        401,
                        r#"{"success":false,"error":{"id":"auth.invalidToken","message":"Expired"}}"#.into(),
                    )
                } else {
                    (
                        200,
                        r#"{"success":true,"data":{"trips":[{"id":9021714,"wagon_types":[{"wagon_type_id":3,"wagon_type_title":"Plaskart","has_seats":true,"price":43.95}],"journeys":[{"id":9021717,"source":"Aşgabat","destination":"Türkmenbaşy","departure_time":"2026-12-01T17:50:00+05:00","arrival_time":"2026-12-02T08:02:00+05:00","travel_time":852,"train_run_number":"606","service_type_id":2,"service_type_title":"Ýolagçy otly","distance":557,"train_wagons":[]}]}]}}"#.into(),
                    )
                }
            }
            ("GET", p) if p.starts_with("/trips/9021714") => (
                200,
                r#"{"success":true,"data":{"trip":{"id":9021714,"journeys":[{"id":9021717,"source":"Aşgabat","destination":"Türkmenbaşy","departure_time":"2026-12-01T17:50:00+05:00","arrival_time":"2026-12-02T08:02:00+05:00","travel_time":852,"train_run_number":"606","service_type_id":2,"service_type_title":"Ýolagçy otly","distance":557,"train_wagons":[{"id":452634,"number":4,"wagon_type_title":"Plaskart","wagon_type_id":3,"layout_map":"PL60.svg","seats":[{"id":50,"label":"1","level":"1","available":true}]}]}]}}}"#.into(),
            ),
            ("GET", p) if p.starts_with("/price_formations?") => (
                200,
                r#"{"success":true,"data":{"price_formation":{"wagon_type_id":3,"wagon_type_name":"Plaskart","adult":1,"child":0,"required":[{"id":1,"title":"Ýol","adult_amount":43.95,"child_amount":20.0,"total":43.95}],"optional":[],"grand_total":43.95}}}"#.into(),
            ),
            ("GET", "/users/me/passengers") => (
                200,
                r#"{"success":true,"data":{"passengers":[]}}"#.into(),
            ),
            ("POST", "/bookings") => (
                200,
                r#"{"success":true,"data":{"booking":{"booking_number":"BN-777","formUrl":"https://mpi.gov.tm/payment/merchants/rws/payment_en.html?mdOrder=abc-999","orderNumber":"abc-999"}}}"#.into(),
            ),
            _ => (404, r#"{"success":false,"error":{"id":"notFound"}}"#.into()),
        }
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let provider =
        RailwayProvider::new_with_urls(Some("http://127.0.0.1:9"), Some(&mobile_base), pool);

    let persisted: Arc<Mutex<Vec<String>>> = Arc::new(Mutex::new(Vec::new()));
    let persisted_hook = Arc::clone(&persisted);
    provider.set_mobile_token_persist_hook(Some(Arc::new(move |val| {
        if let Some(s) = val {
            persisted_hook.lock().unwrap().push(s.to_string());
        }
    })));

    provider
        .request_mobile_otp("63123456", Locale::Tk)
        .await
        .unwrap();
    provider
        .verify_mobile_otp("63123456", "123456", Locale::Tk)
        .await
        .unwrap();
    assert!(provider.has_mobile_session());

    let query = AvailabilityQuery {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_date: "2026-12-01".into(),
        return_date: None,
        adult_count: 1,
        child_count: 0,
        infant_count: 0,
    };
    let offers = provider
        .search_availability(&query, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(offers.len(), 1);
    assert_eq!(offers[0].service_number, "606");
    assert_eq!(offers[0].min_price_dirham, 4395);

    let criteria = BookingCriteria::Rail(RailCriteria {
        allowed_train_numbers: vec!["606".into()],
        wagon_type_priority: vec![3],
        allowed_wagon_numbers: vec![],
        berth_preference: BerthPreference::LowerPreferred,
        require_same_compartment: false,
        prefer_middle_compartments: false,
        preferred_bank: Some(BankKind::AltynAsyr),
        departure_time_min: None,
        departure_time_max: None,
        extras_minimal: true,
        split_compartment_fallback: true,
    });
    let passengers = vec![PassengerInput {
        name: "Maksat".into(),
        surname: "Berdiyev".into(),
        dob: "1995-03-14".into(),
        gender: Gender::Male,
        tariff: Tariff::Adult,
        identity_type: IdentityType::MilitaryCard,
        identity_prefix: "I-AS".into(),
        identity_number: "123456".into(),
        nationality: None,
        passport_expiry: None,
    }];
    let contact = ContactInfo {
        phone_digits: "63123456".into(),
        email: "m@velox.tm".into(),
    };

    let price = provider
        .evaluate_offer(&offers[0], &criteria, &passengers, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(price, Some(4395));

    let hold = provider
        .create_booking_hold(&offers[0], &criteria, &passengers, &contact, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(hold.md_order.as_deref(), Some("abc-999"));

    let logs = seen.lock().unwrap();
    let user_req = logs.iter().find(|r| r.path == "/users").unwrap();
    assert!(user_req.body.contains("\"+99363123456\""));
    assert!(user_req.headers.contains("Turkmenistan Railways: 2.1.3"));

    let book_req = logs.iter().find(|r| r.path == "/bookings").unwrap();
    let book_json: serde_json::Value = serde_json::from_str(&book_req.body).unwrap();
    assert_eq!(book_json["api_client"], "android");
    assert_eq!(book_json["passengers"][0]["identity_type"], "military_id");
    assert_eq!(book_json["passengers"][0]["identity_number"], "I-AS123456");
    assert_eq!(book_json["contact"]["mobile"], "+99363123456");
    assert_eq!(book_json["outbound"]["bedding_type"], "bedding");
    assert_eq!(book_json["outbound"]["has_media_wifi"], false);
    assert!(book_json["outbound"]["selected_journeys"].is_array());

    // Confirm initial OTP token + refreshed token were both persisted
    let p_logs = persisted.lock().unwrap();
    assert!(p_logs.iter().any(|s| s.contains("tok2")));
}

#[tokio::test]
async fn auto_mode_falls_back_to_web_on_mobile_rate_limit_while_mobile_mode_errors() {
    let mobile_base = spawn_mock_server(|_| {
        (
            429,
            r#"{"success":false,"error":{"id":"rate_limited","retryAfter":12}}"#.into(),
        )
    })
    .await;

    let web_base = spawn_mock_server(|req| {
        if req.path.contains("/booking") {
            (
                200,
                r#"1:["$","a",null,{"href":"/booking/checkout?trip=9023127&wagon=3&adult=1&child=0&source=17&destination=4&date=2026-12-01"}]"#.into(),
            )
        } else {
            (404, "not found".into())
        }
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let provider = RailwayProvider::new_with_urls(Some(&web_base), Some(&mobile_base), pool);
    provider
        .import_mobile_tokens_json(r#"{"access_token":"t1","refresh_token":"r1","device_id":"d1"}"#)
        .unwrap();

    let query = AvailabilityQuery {
        mode: TransportMode::Rail,
        origin: LocationId::new("17"),
        destination: LocationId::new("4"),
        travel_date: "2026-12-01".into(),
        return_date: None,
        adult_count: 1,
        child_count: 0,
        infant_count: 0,
    };

    // Auto mode falls back to Web when Mobile API returns 429
    provider.set_transport_mode(RailTransportMode::Auto);
    let web_offers = provider
        .search_availability(&query, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(web_offers.len(), 1);
    assert_eq!(web_offers[0].offer_id, "9023127:3");

    // Strict MobileApi mode returns RateLimited directly without falling back
    provider.set_transport_mode(RailTransportMode::MobileApi);
    let err = provider
        .search_availability(&query, Locale::Tk)
        .await
        .unwrap_err();
    assert!(matches!(err, DomainError::RateLimited { .. }));
}

#[tokio::test]
async fn round_trip_inventory_taken_excludes_both_outbound_and_inbound_seats_on_retry() {
    use std::sync::atomic::{AtomicUsize, Ordering};

    let booking_attempts = Arc::new(AtomicUsize::new(0));
    let attempts_srv = Arc::clone(&booking_attempts);
    let posted_bodies: Arc<Mutex<Vec<serde_json::Value>>> = Arc::new(Mutex::new(Vec::new()));
    let bodies_srv = Arc::clone(&posted_bodies);

    let mobile_base = spawn_mock_server(move |req| {
        match (req.method.as_str(), req.path.as_str()) {
            ("GET", p) if p.starts_with("/trips?") && p.contains("source=4&destination=17") => (
                200,
                r#"{"success":true,"data":{"trips":[{"id":88001,"wagon_types":[{"wagon_type_id":2,"wagon_type_title":"Kupe","has_seats":false,"price":60.0}],"journeys":[]},{"id":88002,"wagon_types":[{"wagon_type_id":2,"wagon_type_title":"Kupe","has_seats":true,"price":60.0}],"journeys":[]}]}}"#.into(),
            ),
            ("GET", p) if p.starts_with("/trips/77001") => (
                200,
                r#"{"success":true,"data":{"trip":{"id":77001,"journeys":[{"id":77011,"source":"Aşgabat","destination":"Türkmenbaşy","departure_time":"2026-12-01T17:50:00+05:00","arrival_time":"2026-12-02T08:02:00+05:00","travel_time":852,"train_run_number":"606","service_type_id":2,"service_type_title":"Ýolagçy otly","distance":557,"train_wagons":[{"id":1001,"number":3,"wagon_type_title":"Kupe","wagon_type_id":2,"layout_map":"KP24.svg","seats":[{"id":101,"label":"1","level":"1","available":true},{"id":102,"label":"3","level":"1","available":true}]}]}]}}}"#.into(),
            ),
            ("GET", p) if p.starts_with("/trips/88002") => (
                200,
                r#"{"success":true,"data":{"trip":{"id":88002,"journeys":[{"id":88012,"source":"Türkmenbaşy","destination":"Aşgabat","departure_time":"2026-12-05T17:50:00+05:00","arrival_time":"2026-12-06T08:02:00+05:00","travel_time":852,"train_run_number":"605","service_type_id":2,"service_type_title":"Ýolagçy otly","distance":557,"train_wagons":[{"id":2002,"number":4,"wagon_type_title":"Kupe","wagon_type_id":2,"layout_map":"KP24.svg","seats":[{"id":201,"label":"5","level":"1","available":true},{"id":202,"label":"7","level":"1","available":true}]}]}]}}}"#.into(),
            ),
            ("GET", p) if p.starts_with("/price_formations?") => (
                200,
                r#"{"success":true,"data":{"price_formation":{"wagon_type_id":2,"wagon_type_name":"Kupe","adult":1,"child":0,"required":[{"id":1,"title":"Ýol","adult_amount":60.0,"child_amount":30.0,"total":60.0}],"optional":[],"grand_total":60.0}}}"#.into(),
            ),
            ("GET", "/users/me/passengers") => {
                (200, r#"{"success":true,"data":{"passengers":[]}}"#.into())
            }
            ("POST", "/bookings") => {
                let n = attempts_srv.fetch_add(1, Ordering::SeqCst);
                let json: serde_json::Value = serde_json::from_str(&req.body).unwrap();
                bodies_srv.lock().unwrap().push(json);
                if n == 0 {
                    (
                        400,
                        r#"{"success":false,"error":{"id":"seat.notAvailable","message":"Seat taken"}}"#
                            .into(),
                    )
                } else {
                    (
                        200,
                        r#"{"success":true,"data":{"booking":{"booking_number":"BN-RT1","formUrl":"https://mpi.gov.tm/payment/merchants/rws/payment_en.html?mdOrder=rt-order-1","orderNumber":"rt-order-1"}}}"#
                            .into(),
                    )
                }
            }
            _ => (404, r#"{"success":false,"error":{"id":"notFound"}}"#.into()),
        }
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let provider =
        RailwayProvider::new_with_urls(Some("http://127.0.0.1:9"), Some(&mobile_base), pool);
    provider
        .import_mobile_tokens_json(r#"{"access_token":"t1","refresh_token":"r1","device_id":"d1"}"#)
        .unwrap();
    provider.set_transport_mode(RailTransportMode::MobileApi);

    let offer = velox_domain::model::offer::TripOffer {
        offer_id: "77001:2".into(),
        mode: TransportMode::Rail,
        service_number: "606".into(),
        travel_date: "2026-12-01".into(),
        departure_time: "17:50".into(),
        arrival_time: "08:02".into(),
        origin_label: "Aşgabat".into(),
        destination_label: "Türkmenbaşy".into(),
        min_price_dirham: 6000,
                currency: Default::default(),
                display_amount_minor: None,
        available_count: 2,
        details: velox_domain::model::offer::OfferDetails::Rail(
            velox_domain::model::offer::RailOfferDetails {
                checkout_path: "/booking/checkout?trip=77001&wagon=2&adult=1&child=0&source=17&destination=4&date=2026-12-01&inbound_date=2026-12-05".into(),
                wagon_classes: vec!["Kupe".into()],
            },
        ),
    };
    let criteria = BookingCriteria::Rail(RailCriteria {
        wagon_type_priority: vec![2],
        berth_preference: BerthPreference::LowerPreferred,
        preferred_bank: Some(BankKind::AltynAsyr),
        ..Default::default()
    });
    let passengers = vec![PassengerInput {
        name: "Aman".into(),
        surname: "Myradow".into(),
        dob: "1995-03-14".into(),
        gender: Gender::Male,
        tariff: Tariff::Adult,
        identity_type: IdentityType::Passport,
        identity_prefix: "I-AS".into(),
        identity_number: "123456".into(),
        nationality: None,
        passport_expiry: None,
    }];
    let contact = ContactInfo {
        phone_digits: "63123456".into(),
        email: "m@velox.tm".into(),
    };

    let hold = provider
        .create_booking_hold(&offer, &criteria, &passengers, &contact, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(hold.md_order.as_deref(), Some("rt-order-1"));
    assert_eq!(hold.total_dirham, 12000);
    assert_eq!(booking_attempts.load(Ordering::SeqCst), 2);

    let bodies = posted_bodies.lock().unwrap();
    assert_eq!(bodies.len(), 2);
    let first_out = bodies[0]["outbound"]["selected_journeys"][0]["seats"][0]["id"]
        .as_u64()
        .unwrap();
    let second_out = bodies[1]["outbound"]["selected_journeys"][0]["seats"][0]["id"]
        .as_u64()
        .unwrap();
    let first_in = bodies[0]["inbound"]["selected_journeys"][0]["seats"][0]["id"]
        .as_u64()
        .unwrap();
    let second_in = bodies[1]["inbound"]["selected_journeys"][0]["seats"][0]["id"]
        .as_u64()
        .unwrap();
    assert_eq!(first_out, 101);
    assert_eq!(second_out, 102);
    assert_eq!(first_in, 201);
    assert_eq!(second_in, 202);
}
