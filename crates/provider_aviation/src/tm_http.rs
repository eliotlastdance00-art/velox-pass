use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

use reqwest::header::{HeaderMap, HeaderValue, CONTENT_TYPE};
use velox_domain::error::DomainError;
use velox_infra_http::{
    format_error_chain, headers_to_pairs, pairs_to_header_map, HttpSessionPool, NativeHttpBridge,
    NativeHttpRequest,
};

use crate::tm_client::RequestPayload;

pub(crate) struct RawHttpOutcome {
    pub status: u16,
    pub headers: HeaderMap,
    pub body: String,
}

#[allow(clippy::too_many_arguments)]
pub(crate) async fn execute_tm_http(
    pool: &HttpSessionPool,
    prefer_native: &AtomicBool,
    method: reqwest::Method,
    url: &str,
    diag_path: &str,
    mut headers: HeaderMap,
    payload: &RequestPayload<'_>,
    record_diag: impl Fn(String),
) -> Result<RawHttpOutcome, DomainError> {
    let body_bytes = prepare_payload_bytes(&mut headers, payload, diag_path)?;
    let native_bridge = pool.native_bridge();

    if prefer_native.load(Ordering::Relaxed) {
        if let Some(ref bridge) = native_bridge {
            match run_native(pool, bridge, &method, url, &headers, body_bytes.as_deref()).await {
                Ok(out) => return Ok(out),
                Err(native_err) => {
                    record_diag(format!("{diag_path}->native_err:{native_err}"));
                    return Err(DomainError::Protocol(format!(
                        "TM native HTTP {diag_path} failed: {native_err}"
                    )));
                }
            }
        }
    }

    match run_reqwest(
        pool,
        method.clone(),
        url,
        headers.clone(),
        body_bytes.clone(),
    )
    .await
    {
        Ok(out) => Ok(out),
        Err(req_err) => {
            record_diag(format!("{diag_path}->net_err:{req_err}"));
            if let Some(ref bridge) = native_bridge {
                match run_native(pool, bridge, &method, url, &headers, body_bytes.as_deref()).await
                {
                    Ok(out) => {
                        prefer_native.store(true, Ordering::Relaxed);
                        record_diag(format!("{diag_path}->native_ok:{}", out.status));
                        return Ok(out);
                    }
                    Err(native_err) => {
                        record_diag(format!("{diag_path}->native_err:{native_err}"));
                        return Err(DomainError::Protocol(format!(
                            "TM request {diag_path} failed ({req_err}; native: {native_err})"
                        )));
                    }
                }
            }
            Err(DomainError::Protocol(format!(
                "TM request {diag_path} failed: {req_err}"
            )))
        }
    }
}

fn prepare_payload_bytes(
    headers: &mut HeaderMap,
    payload: &RequestPayload<'_>,
    diag_path: &str,
) -> Result<Option<Vec<u8>>, DomainError> {
    match payload {
        RequestPayload::Empty => Ok(None),
        RequestPayload::Json(v) => {
            if !headers.contains_key(CONTENT_TYPE) {
                headers.insert(CONTENT_TYPE, HeaderValue::from_static("application/json"));
            }
            serde_json::to_vec(v).map(Some).map_err(|e| {
                DomainError::Protocol(format!("JSON encode error on {diag_path}: {e}"))
            })
        }
        RequestPayload::Multipart { boundary, body } => {
            let ct = HeaderValue::from_str(&format!("multipart/form-data; boundary={boundary}"))
                .map_err(|e| DomainError::Protocol(format!("invalid multipart header: {e}")))?;
            headers.insert(CONTENT_TYPE, ct);
            Ok(Some(body.clone()))
        }
    }
}

async fn run_reqwest(
    pool: &HttpSessionPool,
    method: reqwest::Method,
    url: &str,
    headers: HeaderMap,
    body_bytes: Option<Vec<u8>>,
) -> Result<RawHttpOutcome, String> {
    let mut req = pool.http().request(method, url).headers(headers);
    if let Some(bytes) = body_bytes {
        req = req.body(bytes);
    }
    let started = Instant::now();
    let resp = req.send().await.map_err(|e| format_error_chain(&e))?;
    pool.update_clock_offset_with_rtt(resp.headers(), started.elapsed());
    let status = resp.status().as_u16();
    let headers = resp.headers().clone();
    let body = resp
        .text()
        .await
        .map_err(|e| format!("read error: {}", format_error_chain(&e)))?;
    Ok(RawHttpOutcome {
        status,
        headers,
        body,
    })
}

async fn run_native(
    pool: &HttpSessionPool,
    bridge: &std::sync::Arc<dyn NativeHttpBridge>,
    method: &reqwest::Method,
    url: &str,
    headers: &HeaderMap,
    body: Option<&[u8]>,
) -> Result<RawHttpOutcome, String> {
    let req = NativeHttpRequest {
        method: method.as_str().to_string(),
        url: url.to_string(),
        headers: headers_to_pairs(headers),
        body: body.map(|b| b.to_vec()),
        timeout_ms: 20_000,
    };
    let started = Instant::now();
    let resp = bridge.execute(req).await?;
    let resp_headers = pairs_to_header_map(&resp.headers);
    pool.update_clock_offset_with_rtt(&resp_headers, started.elapsed());
    let body_str = String::from_utf8_lossy(&resp.body).into_owned();
    Ok(RawHttpOutcome {
        status: resp.status,
        headers: resp_headers,
        body: body_str,
    })
}
