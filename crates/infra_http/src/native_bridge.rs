use std::error::Error;

use async_trait::async_trait;
use reqwest::header::{HeaderMap, HeaderName, HeaderValue};

#[derive(Debug, Clone)]
pub struct NativeHttpRequest {
    pub method: String,
    pub url: String,
    pub headers: Vec<(String, String)>,
    pub body: Option<Vec<u8>>,
    pub timeout_ms: u64,
}

#[derive(Debug, Clone)]
pub struct NativeHttpResponse {
    pub status: u16,
    pub headers: Vec<(String, String)>,
    pub body: Vec<u8>,
}

/// Host-provided HTTP transport fallback (e.g. Android `HttpURLConnection`) for networks,
/// VPN tunnels, or TLS chains where Rust's `reqwest`/`rustls` socket stack fails to connect.
#[async_trait]
pub trait NativeHttpBridge: Send + Sync {
    async fn execute(&self, req: NativeHttpRequest) -> Result<NativeHttpResponse, String>;
}

/// Format an error together with its underlying `.source()` chain so TLS, DNS, and socket
/// causes are never lost behind `reqwest`'s outer `error sending request for url (...)` text.
pub fn format_error_chain(err: &dyn Error) -> String {
    let mut parts = vec![err.to_string()];
    let mut current = err.source();
    while let Some(src) = current {
        let msg = src.to_string();
        if !msg.is_empty() && !parts.iter().any(|existing| existing == &msg) {
            parts.push(msg);
        }
        current = src.source();
    }
    parts.join(" -> ")
}

pub fn headers_to_pairs(headers: &HeaderMap) -> Vec<(String, String)> {
    headers
        .iter()
        .filter_map(|(name, value)| {
            value
                .to_str()
                .ok()
                .map(|val| (name.as_str().to_string(), val.to_string()))
        })
        .collect()
}

pub fn pairs_to_header_map(pairs: &[(String, String)]) -> HeaderMap {
    let mut map = HeaderMap::new();
    for (k, v) in pairs {
        if let (Ok(name), Ok(val)) = (
            HeaderName::from_bytes(k.trim().as_bytes()),
            HeaderValue::from_str(v.trim()),
        ) {
            map.append(name, val);
        }
    }
    map
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use std::fmt;

    use super::*;

    #[derive(Debug)]
    struct InnerErr(&'static str);
    impl fmt::Display for InnerErr {
        fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
            f.write_str(self.0)
        }
    }
    impl Error for InnerErr {}

    #[derive(Debug)]
    struct OuterErr(&'static str, InnerErr);
    impl fmt::Display for OuterErr {
        fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
            f.write_str(self.0)
        }
    }
    impl Error for OuterErr {
        fn source(&self) -> Option<&(dyn Error + 'static)> {
            Some(&self.1)
        }
    }

    #[test]
    fn formats_full_error_source_chain() {
        let err = OuterErr("error sending request", InnerErr("tls handshake eof"));
        assert_eq!(
            format_error_chain(&err),
            "error sending request -> tls handshake eof"
        );
    }

    #[test]
    fn converts_headers_round_trip() {
        let map = pairs_to_header_map(&[
            (
                "Date".to_string(),
                "Mon, 23 Nov 2026 12:00:00 GMT".to_string(),
            ),
            ("Retry-After".to_string(), "45".to_string()),
        ]);
        let pairs = headers_to_pairs(&map);
        assert_eq!(pairs.len(), 2);
        assert_eq!(map.get("retry-after").unwrap(), "45");
    }
}
