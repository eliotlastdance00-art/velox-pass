#![allow(clippy::unwrap_used, clippy::expect_used)]

use std::sync::Arc;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_infra_http::HttpSessionPool;
use velox_provider_railway::client::RailwayClient;

async fn spawn_raw_server<F>(handler: F) -> String
where
    F: Fn(&str, &str) -> String + Send + Sync + 'static,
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
                let mut buf = vec![0u8; 16384];
                let n = sock.read(&mut buf).await.unwrap_or(0);
                if n == 0 {
                    return;
                }
                let raw = String::from_utf8_lossy(&buf[..n]).to_string();
                let first_line = raw.lines().next().unwrap_or("");
                let mut parts = first_line.split_whitespace();
                let method = parts.next().unwrap_or("GET");
                let path = parts.next().unwrap_or("/");
                let response = h(method, path);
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
    let base = spawn_raw_server(|method, path| match (method, path) {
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
        let base = spawn_raw_server(move |_, _| {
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
    let base_hdr = spawn_raw_server(|_, _| {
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
    let client_hdr =
        RailwayClient::new(Some(&base_hdr), Arc::new(HttpSessionPool::new().unwrap()));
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

    let base_body = spawn_raw_server(|_, _| {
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
    let base = spawn_raw_server(|method, path| match (method, path) {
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
