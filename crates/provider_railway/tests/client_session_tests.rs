#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex};

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{
    BerthPreference, BookingCriteria, OfferDetails, RailCriteria, RailOfferDetails, TripOffer,
};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::ticket::BankKind;
use velox_domain::model::transport::{Locale, TransportMode};
use velox_domain::ports::{AuthProvider, TransportProvider};
use velox_infra_http::HttpSessionPool;
use velox_provider_railway::client::RailwayClient;
use velox_provider_railway::provider::RailwayProvider;
use velox_provider_railway::RailTransportMode;

async fn spawn_raw_server<F>(handler: F) -> String
where
    F: Fn(&str, &str, &str) -> String + Send + Sync + 'static,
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
                let (head, _) = raw.split_once("\r\n\r\n").unwrap_or((&raw, ""));
                let first_line = head.lines().next().unwrap_or("");
                let mut parts = first_line.split_whitespace();
                let method = parts.next().unwrap_or("GET");
                let path = parts.next().unwrap_or("/");
                let response = h(method, path, head);
                let _ = sock.write_all(response.as_bytes()).await;
            });
        }
    });
    format!("http://{addr}")
}

fn http_response(status: &str, headers: &[(&str, &str)], body: &str) -> String {
    let mut out = format!("HTTP/1.1 {status}\r\nContent-Length: {}\r\n", body.len());
    for (k, v) in headers {
        out.push_str(&format!("{k}: {v}\r\n"));
    }
    out.push_str("Connection: close\r\n\r\n");
    out.push_str(body);
    out
}

#[tokio::test]
async fn call_server_action_treats_307_login_redirect_as_session_expired() {
    let base = spawn_raw_server(|method, path, _| match (method, path) {
        ("POST", "/me/tickets") => http_response(
            "307 Temporary Redirect",
            &[("Location", "/login?next=%2Fme%2Ftickets")],
            "",
        ),
        (_, p) if p.starts_with("/login") => http_response(
            "200 OK",
            &[("Content-Type", "text/html; charset=utf-8")],
            "<html><body>Login page</body></html>",
        ),
        _ => http_response("404 Not Found", &[], "not found"),
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let client = RailwayClient::new(Some(&base), pool);
    let err = client
        .call_server_action::<[serde_json::Value; 0], serde_json::Value>(
            Locale::Tk,
            "/me/tickets",
            "fetchMyTickets",
            &[],
        )
        .await
        .unwrap_err();
    assert!(matches!(err, DomainError::SessionExpired), "got {err:?}");
}

#[tokio::test]
async fn call_server_action_treats_401_and_403_as_session_expired() {
    for status in ["401 Unauthorized", "403 Forbidden"] {
        let status_owned = status.to_string();
        let base = spawn_raw_server(move |_, _, _| {
            http_response(&status_owned, &[("Content-Type", "application/json")], "{}")
        })
        .await;

        let pool = Arc::new(HttpSessionPool::new().unwrap());
        let client = RailwayClient::new(Some(&base), pool);
        let err = client
            .call_server_action::<[serde_json::Value; 0], serde_json::Value>(
                Locale::Tk,
                "/me/passengers",
                "listPassengersAction",
                &[],
            )
            .await
            .unwrap_err();
        assert!(
            matches!(err, DomainError::SessionExpired),
            "status {status} -> got {err:?}"
        );
    }
}

#[tokio::test]
async fn call_server_action_treats_nextjs_redirect_and_login_body_as_session_expired() {
    let base_hdr = spawn_raw_server(|_, _, _| {
        http_response(
            "200 OK",
            &[
                ("Content-Type", "text/x-component"),
                ("x-nextjs-redirect", "/login?next=%2Fme%2Fpassengers"),
            ],
            "0:{}\n",
        )
    })
    .await;
    let client_hdr = RailwayClient::new(Some(&base_hdr), Arc::new(HttpSessionPool::new().unwrap()));
    let err_hdr = client_hdr
        .call_server_action::<[serde_json::Value; 0], serde_json::Value>(
            Locale::Tk,
            "/me/passengers",
            "listPassengersAction",
            &[],
        )
        .await
        .unwrap_err();
    assert!(matches!(err_hdr, DomainError::SessionExpired));

    let base_body = spawn_raw_server(|_, _, _| {
        http_response(
            "200 OK",
            &[("Content-Type", "text/html")],
            r#"<html><div id="LoginForm">Sign in</div></html>"#,
        )
    })
    .await;
    let client_body =
        RailwayClient::new(Some(&base_body), Arc::new(HttpSessionPool::new().unwrap()));
    let err_body = client_body
        .call_server_action::<[serde_json::Value; 0], serde_json::Value>(
            Locale::Tk,
            "/me/passengers",
            "listPassengersAction",
            &[],
        )
        .await
        .unwrap_err();
    assert!(matches!(err_body, DomainError::SessionExpired));
}

#[tokio::test]
async fn call_server_action_refresh_login_redirect_returns_session_expired() {
    let base = spawn_raw_server(|method, path, _| match (method, path) {
        ("POST", "/me/passengers") => http_response(
            "200 OK",
            &[("x-nextjs-action-not-found", "1")],
            "Action not found",
        ),
        ("GET", "/me/passengers") => http_response(
            "307 Temporary Redirect",
            &[("Location", "/login?next=%2Fme%2Fpassengers")],
            "",
        ),
        ("GET", p) if p.starts_with("/login") => http_response(
            "200 OK",
            &[("Content-Type", "text/html")],
            "<html>Login</html>",
        ),
        _ => http_response("404 Not Found", &[], "not found"),
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let client = RailwayClient::new(Some(&base), pool);
    let err = client
        .call_server_action::<[serde_json::Value; 0], serde_json::Value>(
            Locale::Tk,
            "/me/passengers",
            "listPassengersAction",
            &[],
        )
        .await
        .unwrap_err();
    assert!(matches!(err, DomainError::SessionExpired), "got {err:?}");
}

#[tokio::test]
async fn create_booking_hold_refreshes_action_hash_from_parameterized_checkout_path() {
    let checkout_path =
        "/booking/checkout?trip=9021714&wagon=3&adult=1&child=0&source=17&destination=4&date=2026-11-25";
    let expected_path = checkout_path.to_string();
    let seen_paths: Arc<Mutex<Vec<(String, String)>>> = Arc::new(Mutex::new(Vec::new()));
    let seen_srv = Arc::clone(&seen_paths);
    let post_count = Arc::new(AtomicUsize::new(0));
    let post_srv = Arc::clone(&post_count);

    let checkout_html = concat!(
        r#"<html><head><script src="/_next/static/chunks/checkout-refresh-123.js"></script></head>"#,
        r#"<body><script>self.__next_f.push([1,"{\"legs\":[{\"key\":\"outbound\",\"trip\":{\"trip_id\":9021714,\"journeys\":[{\"id\":9021717,\"source\":\"Aşgabat\",\"destination\":\"Türkmenbaşy\",\"departure_time\":\"2026-11-25T17:50:00+05:00\",\"arrival_time\":\"2026-11-26T08:02:00+05:00\",\"travel_time\":852,\"train_run_number\":\"606\",\"service_type_id\":2,\"service_type_title\":\"Ýolagçy otly\",\"distance\":557,\"train_wagons\":[{\"id\":452634,\"number\":4,\"wagon_type_title\":\"Plaskart\",\"wagon_type_id\":3,\"layout_map\":\"PL60.svg\",\"seats\":[{\"id\":50,\"label\":\"1\",\"level\":\"1\",\"available\":true}]}]}]},\"pricing\":{\"wagon_type_id\":3,\"wagon_type_name\":\"Plaskart\",\"adult\":1,\"child\":0,\"required\":[{\"id\":1,\"title\":\"Ýol\",\"adult_amount\":21.7,\"child_amount\":7.5,\"total\":21.7}],\"optional\":[],\"grand_total\":21.7}}],\"savedPassengers\":[]}"])</script></body></html>"#
    );

    let base = spawn_raw_server(move |method, path, head| {
        seen_srv
            .lock()
            .unwrap()
            .push((method.to_string(), path.to_string()));
        if method == "GET" && path == expected_path {
            return http_response(
                "200 OK",
                &[("Content-Type", "text/html; charset=utf-8")],
                checkout_html,
            );
        }
        if method == "GET" && path == "/_next/static/chunks/checkout-refresh-123.js" {
            return http_response(
                "200 OK",
                &[("Content-Type", "application/javascript")],
                r#"createServerReference)("feedfacefeedfacefeedfacefeedfacefeedface","createBooking")"#,
            );
        }
        if method == "POST" && path == expected_path {
            let n = post_srv.fetch_add(1, Ordering::SeqCst);
            if n == 0 {
                return http_response(
                    "200 OK",
                    &[("x-nextjs-action-not-found", "1")],
                    "Action not found",
                );
            }
            let expected_hdr = "next-action: feedfacefeedfacefeedfacefeedfacefeedface";
            let has_refreshed_hash = head.lines().any(|l| l.eq_ignore_ascii_case(expected_hdr));
            if has_refreshed_hash {
                return http_response(
                    "200 OK",
                    &[("Content-Type", "text/x-component")],
                    r#"1:{"ok":true,"data":{"formUrl":"https://mpi.gov.tm/pay?mdOrder=ok-1"}}"#,
                );
            }
            return http_response("400 Bad Request", &[], "missing refreshed action hash");
        }
        http_response("404 Not Found", &[], "bare path not allowed")
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let provider = RailwayProvider::new_with_urls(Some(&base), None, pool);
    provider.set_transport_mode(RailTransportMode::Web);

    let offer = TripOffer {
        offer_id: "9021714:3".into(),
        mode: TransportMode::Rail,
        service_number: "606".into(),
        travel_date: "2026-11-25".into(),
        departure_time: "17:50".into(),
        arrival_time: "08:02".into(),
        origin_label: "Aşgabat".into(),
        destination_label: "Türkmenbaşy".into(),
        min_price_dirham: 2170,
        currency: Default::default(),
        display_amount_minor: None,
        available_count: 1,
        details: OfferDetails::Rail(RailOfferDetails {
            checkout_path: checkout_path.into(),
            wagon_classes: vec!["Plaskart".into()],
        }),
    };
    let criteria = BookingCriteria::Rail(RailCriteria {
        wagon_type_priority: vec![3],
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
        email: "a@velox.tm".into(),
    };

    let hold = provider
        .create_booking_hold(&offer, &criteria, &passengers, &contact, Locale::Tk)
        .await
        .unwrap();
    assert_eq!(hold.md_order.as_deref(), Some("ok-1"));

    let recorded = seen_paths.lock().unwrap();
    assert!(
        !recorded.iter().any(|(_, p)| p == "/booking/checkout"),
        "bare /booking/checkout must never be called: {recorded:?}"
    );
    assert_eq!(
        recorded
            .iter()
            .filter(|(m, p)| m == "GET" && p == checkout_path)
            .count(),
        2
    );
}

#[tokio::test]
async fn login_request_and_verify_otp_on_login_path_do_not_trigger_session_expired() {
    let base = spawn_raw_server(|method, path, head| match (method, path) {
        ("POST", "/en/login") => {
            let is_request_otp = head.lines().any(|l| {
                l.to_ascii_lowercase()
                    .contains("401a4c579932453c6b27db8010990a6a5ccf5f177a")
            });
            if is_request_otp {
                http_response(
                    "200 OK",
                    &[("Content-Type", "text/x-component")],
                    "0:{\"a\":\"$@1\"}\n1:{\"ok\":true,\"data\":{\"hasUser\":true,\"isVerified\":true}}\n",
                )
            } else {
                http_response(
                    "200 OK",
                    &[
                        ("Content-Type", "text/x-component"),
                        ("Set-Cookie", "rws_access=abc123; Path=/; Max-Age=3600; HttpOnly"),
                    ],
                    "0:{\"a\":\"$@1\"}\n1:{\"ok\":true,\"data\":{\"verified\":true}}\n",
                )
            }
        }
        _ => http_response("404 Not Found", &[], "not found"),
    })
    .await;

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let provider = RailwayProvider::new_with_urls(Some(&base), None, pool);
    provider.set_transport_mode(RailTransportMode::Web);

    provider.request_otp("63935026", Locale::En).await.unwrap();
    let cookies = provider
        .verify_otp("63935026", "123456", Locale::En)
        .await
        .unwrap();
    assert!(provider.has_auth_cookies(), "expected auth cookie in pool");
    assert!(
        cookies.contains("rws_access"),
        "expected rws_access cookie, got: {cookies}"
    );
}
