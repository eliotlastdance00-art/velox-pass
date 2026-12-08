#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::sync::Arc;

use async_trait::async_trait;
use chrono::NaiveDate;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use tokio::sync::Mutex;
use tokio_util::sync::CancellationToken;
use velox_application::auth_coordinator::AuthCoordinator;
use velox_application::registry::ProviderRegistry;
use velox_application::sniper_runner::SniperRunner;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{AirCabinClass, AirCriteria, BookingCriteria};
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_domain::model::task::{
    PaymentPolicy, SniperTaskConfig, TaskOutcome, TaskStatus, TriggerMode,
};
use velox_domain::model::ticket::{BankKind, CardCredentials};
use velox_domain::model::transport::{Locale, LocationId, TransportMode};
use velox_domain::ports::{CheckoutHostBridge, Clock, NoopEventSink, TaskRepository};
use velox_infra_http::HttpSessionPool;
use velox_infra_sqlite::SqliteTaskRepository;
use velox_payment_gateway::gateway::TurkmenBankGateway;
use velox_provider_aviation::{AviationConfig, AviationProvider};

struct FastClock;

#[async_trait]
impl Clock for FastClock {
    fn now_unix_ms(&self) -> i64 {
        1_795_000_000_000
    }

    fn now_ashgabat_date(&self) -> NaiveDate {
        NaiveDate::from_ymd_opt(2026, 12, 1).unwrap()
    }

    async fn sleep_ms(&self, _ms: u64) {
        tokio::task::yield_now().await;
    }
}

struct E2eHostBridge {
    otp_requests: AtomicUsize,
}

impl E2eHostBridge {
    fn otp_for_attempt(n: usize) -> &'static str {
        if n == 0 {
            "000000"
        } else {
            "654321"
        }
    }
}

#[async_trait]
impl CheckoutHostBridge for E2eHostBridge {
    async fn load_card(&self, _card_profile_id: &str) -> Result<CardCredentials, DomainError> {
        Ok(CardCredentials {
            bank: BankKind::AltynAsyr,
            pan: "5555555555554444".into(),
            expiry_month: "12".into(),
            expiry_year: "2029".into(),
            cardholder: "ALI WELIYEW".into(),
            cvc: "123".into(),
        })
    }

    async fn await_bank_otp(
        &self,
        _task_id: i64,
        _bank: BankKind,
        _masked_phone: Option<&str>,
        _timeout_sec: u64,
    ) -> Result<String, DomainError> {
        let n = self.otp_requests.fetch_add(1, Ordering::SeqCst);
        Ok(Self::otp_for_attempt(n).to_string())
    }

    async fn attempt_auto_relogin(
        &self,
        _task_id: i64,
        _locale: Locale,
    ) -> Result<bool, DomainError> {
        Ok(false)
    }
}

async fn read_req(stream: &mut tokio::net::TcpStream) -> Option<(String, String, String)> {
    let mut buf = Vec::with_capacity(4096);
    let mut tmp = [0_u8; 2048];
    let header_end = loop {
        let n = stream.read(&mut tmp).await.ok()?;
        if n == 0 {
            return None;
        }
        buf.extend_from_slice(&tmp[..n]);
        if let Some(pos) = buf.windows(4).position(|w| w == b"\r\n\r\n") {
            break pos + 4;
        }
    };
    let head = String::from_utf8_lossy(&buf[..header_end]).to_string();
    let content_len = head
        .lines()
        .find_map(|l| {
            let (k, v) = l.split_once(':')?;
            k.eq_ignore_ascii_case("content-length")
                .then(|| v.trim().parse::<usize>().ok())
                .flatten()
        })
        .unwrap_or(0);
    while buf.len() < header_end + content_len {
        let n = stream.read(&mut tmp).await.ok()?;
        if n == 0 {
            break;
        }
        buf.extend_from_slice(&tmp[..n]);
    }
    let mut parts = head.lines().next().unwrap_or("").split_whitespace();
    let method = parts.next().unwrap_or("").to_string();
    let path = parts.next().unwrap_or("").to_string();
    let body = String::from_utf8_lossy(&buf[header_end..header_end + content_len]).to_string();
    Some((method, path, body))
}

async fn write_resp(
    stream: &mut tokio::net::TcpStream,
    status: u16,
    content_type: &str,
    body: &str,
) {
    let phrase = if status == 200 { "OK" } else { "Not Found" };
    let resp = format!(
        "HTTP/1.1 {status} {phrase}\r\nContent-Type: {content_type}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n{body}",
        body.len()
    );
    let _ = stream.write_all(resp.as_bytes()).await;
}

/// Everything the mock RBS/airline server needs to answer a request, so the
/// handler keeps a small signature.
struct MockState {
    base: String,
    booking_calls: Arc<AtomicUsize>,
    otp_submitted: Arc<Mutex<String>>,
    bank_paid: Arc<AtomicBool>,
}

async fn handle_mock_request(
    stream: &mut tokio::net::TcpStream,
    method: &str,
    path: &str,
    body: &str,
    state: &MockState,
) {
    let MockState {
        base,
        booking_calls,
        otp_submitted,
        bank_paid,
    } = state;
    // `TurkmenBankGateway` routes paygw calls through its own proxy prefix
    // (`/paygw/altyn/...`) whenever the checkout URL lives on the proxy host, so
    // match on the path that follows the prefix.
    let paygw_path = match path
        .strip_prefix("/paygw/altyn")
        .or_else(|| path.strip_prefix("/paygw/senagat"))
    {
        Some(rest) => format!("/payment/rest{rest}"),
        None => path.to_string(),
    };
    let path = paygw_path.as_str();
    match (method, path) {
        ("POST", "/api/v1/auth/login") => {
            write_resp(stream, 200, "application/json", r#"{"token":"api-e2e-1"}"#).await;
        }
        ("GET", "/api/v1/customers/info") => {
            write_resp(stream, 200, "application/json", r#"{"data":{"id":42}}"#).await;
        }
        ("GET", "/api/v1/GetBanks") => {
            write_resp(
                stream,
                200,
                "application/json",
                r#"{"data":[{"code":"halkbank","image":"","available":true,"title_":"Altyn Asyr"}]}"#,
            )
            .await;
        }
        ("GET", "/api/v1/getCountries") => {
            write_resp(
                stream,
                200,
                "application/json",
                r#"{"data":[{"id":216,"name":"Turkmenistan","dial_code":"+993"}]}"#,
            )
            .await;
        }
        ("POST", "/api/v1/GetAirAvailability") => {
            let resp = serde_json::json!({
                "data": {
                    "isCaptcha": false,
                    "needConfirm": false,
                    "searchKey": "SK-E2E-1",
                    "result": {
                        "depart": {
                            "selectedDate": [{
                                "searchId": 101,
                                "connectedFlight": [{
                                    "depDate1_formatted": "01/12/2026",
                                    "arrivDate_formatted": "01/12/2026",
                                    "depTime_formatted": "08:00",
                                    "arrivTime_formatted": "08:50",
                                    "flightDepartPort_formatted": {"portcode": "ASB"},
                                    "flightArrPort_formatted": {"portcode": "MYP"},
                                    "flighSegDetails": {"flightNumber": "T5-110"},
                                    "seat": 4,
                                    "BookingClassList": [{
                                        "bookingClassId": 701,
                                        "cabin": "Economy",
                                        "seat": 4,
                                        "pricingInfo": {
                                            "totalAmount": {"value": 256.0},
                                            "ADLT": {"adultTotFareAmtVal": 256.0}
                                        },
                                        "fareBaggageAllowance": {
                                            "maxAllowedWeight": {"weight": 20}
                                        }
                                    }]
                                }]
                            }]
                        }
                    }
                }
            })
            .to_string();
            write_resp(stream, 200, "application/json", &resp).await;
        }
        ("POST", "/api/v1/CreateBooking") => {
            booking_calls.fetch_add(1, Ordering::SeqCst);
            let resp = format!(
                r#"{{"data":{{"message":"ok","checkoutUrl":"{base}/payment/merchants/tm/pay.html?mdOrder=air-md-e2e"}}}}"#
            );
            write_resp(stream, 200, "application/json", &resp).await;
        }
        ("POST", "/payment/rest/getSessionStatus.do") => {
            // Mirrors a real RBS: orderStatus is 2 only after the bank accepted the OTP.
            let order_status = if bank_paid.load(Ordering::SeqCst) {
                2
            } else {
                0
            };
            let resp = format!(
                r#"{{"orderStatus":{order_status},"remainingSecs":900,"amount":"256.00"}}"#
            );
            write_resp(stream, 200, "application/json", &resp).await;
        }
        ("POST", "/payment/rest/processform.do") => {
            let resp = format!(
                r#"{{"acsUrl":"{base}/acs/verify","paReq":"pareq-e2e","termUrl":"{base}/finish"}}"#
            );
            write_resp(stream, 200, "application/json", &resp).await;
        }
        ("POST", "/acs/verify") => {
            let html = format!(
                r#"<html><body><p>Telefon: +99363****56</p><form action="{base}/acs/submit" method="post"><input type="hidden" name="creq" value="abc" /><input type="text" name="otp" /></form></body></html>"#
            );
            write_resp(stream, 200, "text/html", &html).await;
        }
        ("POST", "/acs/submit") => {
            *otp_submitted.lock().await = body.to_string();
            if body.contains("otp=654321") {
                // OTP accepted: the bank now reports orderStatus == 2 on the next poll.
                bank_paid.store(true, Ordering::SeqCst);
                write_resp(
                    stream,
                    200,
                    "text/html",
                    "<html><body>Üstünlikli töleg tamamlandy</body></html>",
                )
                .await;
            } else {
                // Wrong OTP: RBS re-renders the OTP form with an error message.
                let html = format!(
                    r#"<html><body><p>Неверный код подтверждения. Попробуйте ещё раз.</p><form action="{base}/acs/submit" method="post"><input type="hidden" name="creq" value="abc" /><input type="text" name="otp" /></form></body></html>"#
                );
                write_resp(stream, 200, "text/html", &html).await;
            }
        }
        _ => write_resp(stream, 404, "text/plain", "not found").await,
    }
}

/// On failure, surface the stored audit log — it names the exact step that
/// refused to claim a sale, which is the whole point of the payment-truth layer.
fn dump_task_log(repo: &SqliteTaskRepository, task_id: i64) {
    if let Ok(logs) = repo.get_logs(task_id, 100) {
        for entry in &logs {
            eprintln!("task log [{:?}] {}", entry.level, entry.message);
        }
    }
}

#[tokio::test]
async fn air_sniper_end_to_end_booking_and_rbs_3ds_payment_succeeds() {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let addr = listener.local_addr().unwrap();
    let base_url = format!("http://{addr}");

    let booking_calls = Arc::new(AtomicUsize::new(0));
    let otp_submitted = Arc::new(Mutex::new(String::new()));
    let bank_paid = Arc::new(AtomicBool::new(false));
    let state = MockState {
        base: base_url.clone(),
        booking_calls: Arc::clone(&booking_calls),
        otp_submitted: Arc::clone(&otp_submitted),
        bank_paid: Arc::clone(&bank_paid),
    };

    tokio::spawn(async move {
        loop {
            let Ok((mut stream, _)) = listener.accept().await else {
                break;
            };
            let state = MockState {
                base: state.base.clone(),
                booking_calls: Arc::clone(&state.booking_calls),
                otp_submitted: Arc::clone(&state.otp_submitted),
                bank_paid: Arc::clone(&state.bank_paid),
            };
            tokio::spawn(async move {
                if let Some((method, path, body)) = read_req(&mut stream).await {
                    handle_mock_request(&mut stream, &method, &path, &body, &state).await;
                }
            });
        }
    });

    let pool = Arc::new(HttpSessionPool::new().unwrap());
    let aviation = Arc::new(AviationProvider::new(
        AviationConfig {
            base_url: base_url.clone(),
            ..Default::default()
        },
        Arc::clone(&pool),
        None,
    ));
    aviation.set_customer_token(Some("cust-jwt-e2e".into()));

    let gateway = Arc::new(TurkmenBankGateway::new(
        BankKind::AltynAsyr,
        base_url.clone(),
        pool,
    ));

    let registry = Arc::new(
        ProviderRegistry::new()
            .register_provider(aviation)
            .register_gateway(gateway),
    );
    let repo = Arc::new(SqliteTaskRepository::open_in_memory().unwrap());
    let runner = SniperRunner::new(
        registry,
        repo.clone(),
        Arc::new(FastClock),
        Arc::new(AuthCoordinator::new()),
    );

    let cfg = SniperTaskConfig {
        mode: TransportMode::Air,
        origin: LocationId::new("ASB"),
        destination: LocationId::new("MYP"),
        travel_dates: vec!["2026-12-01".into()],
        return_date: None,
        passengers: vec![PassengerInput {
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
        }],
        contact: ContactInfo {
            phone_digits: "63123456".into(),
            email: "ali@example.tm".into(),
        },
        criteria: BookingCriteria::Air(AirCriteria {
            cabin_priority: vec![AirCabinClass::Economy],
            allowed_flight_numbers: vec!["T5-110".into()],
            ..Default::default()
        }),
        departure_time_min: None,
        departure_time_max: None,
        max_total_dirham: Some(30_000),
        trigger: TriggerMode::Immediate {
            poll_interval_sec: 1,
        },
        payment_policy: PaymentPolicy::AutoPay {
            card_profile_id: "card-1".into(),
            bank: BankKind::AltynAsyr,
        },
        locale: Locale::Tk,
        dry_run: false,
    };

    let task = repo.create_task("Air E2E ASB->MYP", &cfg).await.unwrap();
    let host = Arc::new(E2eHostBridge {
        otp_requests: AtomicUsize::new(0),
    });

    let outcome = runner
        .run_task(
            task.id,
            host.clone(),
            Arc::new(NoopEventSink),
            CancellationToken::new(),
        )
        .await
        .unwrap();

    if !matches!(outcome, TaskOutcome::Completed { .. }) {
        dump_task_log(&repo, task.id);
    }
    assert!(
        matches!(outcome, TaskOutcome::Completed { .. }),
        "expected Completed outcome, got {outcome:?}"
    );
    assert_eq!(booking_calls.load(Ordering::SeqCst), 1);
    // First OTP is rejected by the bank (error form), the retry is accepted.
    assert_eq!(host.otp_requests.load(Ordering::SeqCst), 2);
    assert!(otp_submitted.lock().await.contains("otp=654321"));
    assert!(bank_paid.load(Ordering::SeqCst));
    let saved = repo.get_task(task.id).await.unwrap().unwrap();
    assert_eq!(saved.status, TaskStatus::Completed);
    let hold = saved.booking_hold.expect("saved booking hold");
    assert_eq!(hold.md_order.as_deref(), Some("air-md-e2e"));
    assert!(hold.expires_at_unix.is_some());
}
