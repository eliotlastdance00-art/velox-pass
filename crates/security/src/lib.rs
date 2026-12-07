use std::sync::OnceLock;
use std::time::Duration;

use base64::engine::general_purpose::STANDARD as B64;
use base64::Engine;
use ed25519_dalek::{Signature, VerifyingKey};
use rand::distr::Alphanumeric;
use rand::RngExt;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use velox_domain::error::DomainError;

pub const LICENSE_ENDPOINT: &str = "https://vrail-gate.vrail-tm.workers.dev/v1/device/check";
pub const ED25519_PUBLIC_KEY_HEX: &str =
    "cdf67b63d9c9012700977b1cb130b0579ef8df4fad2a1dd4bc007cbfe737efc6";
pub const LICENSE_KV_KEY: &str = "license_grant_json";
pub const LAST_SEEN_UNIX_KV_KEY: &str = "license_last_seen_unix";

#[derive(Debug, Clone)]
pub struct LicenseConfig {
    pub endpoint: String,
    pub public_key_hex: String,
}

impl Default for LicenseConfig {
    fn default() -> Self {
        Self {
            endpoint: LICENSE_ENDPOINT.to_string(),
            public_key_hex: ED25519_PUBLIC_KEY_HEX.to_string(),
        }
    }
}

static LICENSE_HTTP_CLIENT: OnceLock<reqwest::Client> = OnceLock::new();

fn shared_license_client() -> Result<&'static reqwest::Client, DomainError> {
    if let Some(c) = LICENSE_HTTP_CLIENT.get() {
        return Ok(c);
    }
    let built = reqwest::Client::builder()
        .tls_backend_rustls()
        .https_only(true)
        .min_tls_version(reqwest::tls::Version::TLS_1_2)
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(15))
        .tcp_keepalive(Some(Duration::from_secs(30)))
        .pool_idle_timeout(Some(Duration::from_secs(90)))
        .pool_max_idle_per_host(2)
        .http2_keep_alive_interval(Some(Duration::from_secs(20)))
        .http2_keep_alive_timeout(Duration::from_secs(10))
        .http2_keep_alive_while_idle(true)
        .build()
        .map_err(|e| DomainError::Protocol(format!("license client init failed: {e}")))?;
    let _ = LICENSE_HTTP_CLIENT.set(built);
    LICENSE_HTTP_CLIENT
        .get()
        .ok_or_else(|| DomainError::Internal("license HTTP client unavailable".to_string()))
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LicenseStatusKind {
    Unregistered,
    Pending,
    Active,
    Blocked,
    Expired,
}

#[derive(Debug, Clone)]
pub struct DeviceIdentity {
    pub device_id: String,
    pub model: String,
    pub android_sdk: String,
    pub app_version: String,
}

#[derive(Debug, Clone)]
pub struct LicenseState {
    pub device_id: String,
    pub status: LicenseStatusKind,
    pub expires_at: i64,
    pub issued_at: i64,
    pub detail: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GrantPayload {
    pub v: u32,
    pub device_id: String,
    pub status: String,
    pub expires_at: i64,
    pub issued_at: i64,
    pub nonce: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GrantEnvelope {
    pub ok: bool,
    pub payload: GrantPayload,
    pub sig: String,
}

#[derive(Debug, Serialize)]
struct CheckRequestBody<'a> {
    device_id: &'a str,
    model: &'a str,
    android_sdk: &'a str,
    app_version: &'a str,
    nonce: &'a str,
}

pub fn derive_device_id(raw_android_id: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(b"vrail-v1:");
    hasher.update(raw_android_id.trim().as_bytes());
    let digest = hasher.finalize();
    let hex_full = hex::encode_upper(digest);
    format!("VR-{}", &hex_full[..16])
}

/// Anti-rollback monotonic clock guard for offline license validation.
pub fn effective_license_now(wall_now_unix: i64, last_seen_unix: Option<i64>) -> i64 {
    last_seen_unix
        .map(|seen| wall_now_unix.max(seen))
        .unwrap_or(wall_now_unix)
}

fn load_verifying_key(pub_hex: &str) -> Result<VerifyingKey, String> {
    let bytes = hex::decode(pub_hex.trim()).map_err(|e| format!("bad pubkey hex: {e}"))?;
    let arr: [u8; 32] = bytes
        .try_into()
        .map_err(|_| "pubkey must be 32 bytes".to_string())?;
    VerifyingKey::from_bytes(&arr).map_err(|e| format!("invalid ed25519 pubkey: {e}"))
}

pub fn verify_grant_json_with_key(
    pub_hex: &str,
    expected_device_id: &str,
    grant_json: &str,
    expected_nonce: Option<&str>,
    now_unix: i64,
) -> Result<LicenseState, String> {
    let env: GrantEnvelope =
        serde_json::from_str(grant_json).map_err(|e| format!("grant json parse failed: {e}"))?;
    if !env.ok || env.payload.v != 1 {
        return Err("grant envelope rejected".to_string());
    }
    if env.payload.device_id != expected_device_id {
        return Err("device_id mismatch".to_string());
    }
    if let Some(exp_n) = expected_nonce {
        if env.payload.nonce != exp_n {
            return Err("nonce mismatch".to_string());
        }
    }

    let vk = load_verifying_key(pub_hex)?;
    let sig_bytes = B64
        .decode(env.sig.trim())
        .map_err(|e| format!("sig base64 decode failed: {e}"))?;
    let sig_arr: [u8; 64] = sig_bytes
        .try_into()
        .map_err(|_| "sig must be 64 bytes".to_string())?;
    let signature = Signature::from_bytes(&sig_arr);

    let canonical = format!(
        "v1|{}|{}|{}|{}|{}",
        env.payload.device_id,
        env.payload.status,
        env.payload.expires_at,
        env.payload.issued_at,
        env.payload.nonce
    );

    vk.verify_strict(canonical.as_bytes(), &signature)
        .map_err(|e| format!("ed25519 signature invalid: {e}"))?;

    let effective_now = now_unix.max(env.payload.issued_at);
    let status = match env.payload.status.as_str() {
        "active" => {
            if env.payload.expires_at > 0 && effective_now > env.payload.expires_at {
                LicenseStatusKind::Expired
            } else {
                LicenseStatusKind::Active
            }
        }
        "pending" => LicenseStatusKind::Pending,
        "blocked" => LicenseStatusKind::Blocked,
        "expired" => LicenseStatusKind::Expired,
        other => return Err(format!("unknown license status: {other}")),
    };

    Ok(LicenseState {
        device_id: env.payload.device_id,
        status,
        expires_at: env.payload.expires_at,
        issued_at: env.payload.issued_at,
        detail: String::new(),
    })
}

pub fn verify_grant_json(
    expected_device_id: &str,
    grant_json: &str,
    expected_nonce: Option<&str>,
    now_unix: i64,
) -> Result<LicenseState, DomainError> {
    verify_grant_json_with_key(
        ED25519_PUBLIC_KEY_HEX,
        expected_device_id,
        grant_json,
        expected_nonce,
        now_unix,
    )
    .map_err(|e| DomainError::Protocol(format!("license verify failed: {e}")))
}

pub fn build_check_request_with_config(
    config: &LicenseConfig,
    identity: &DeviceIdentity,
) -> Result<(String, String, String), DomainError> {
    let nonce: String = rand::rng()
        .sample_iter(&Alphanumeric)
        .take(20)
        .map(char::from)
        .collect();
    let body_json = serde_json::to_string(&CheckRequestBody {
        device_id: &identity.device_id,
        model: &identity.model,
        android_sdk: &identity.android_sdk,
        app_version: &identity.app_version,
        nonce: &nonce,
    })
    .map_err(|e| DomainError::Protocol(format!("license request serialize failed: {e}")))?;
    Ok((config.endpoint.clone(), nonce, body_json))
}

pub fn build_check_request(
    identity: &DeviceIdentity,
) -> Result<(String, String, String), DomainError> {
    build_check_request_with_config(&LicenseConfig::default(), identity)
}

pub async fn check_license_remote(
    identity: &DeviceIdentity,
    timeout_ms: u64,
    now_unix: i64,
) -> Result<(String, LicenseState), DomainError> {
    check_license_remote_with_config(&LicenseConfig::default(), identity, timeout_ms, now_unix)
        .await
}

pub async fn check_license_remote_with_config(
    config: &LicenseConfig,
    identity: &DeviceIdentity,
    timeout_ms: u64,
    now_unix: i64,
) -> Result<(String, LicenseState), DomainError> {
    let (url, nonce, body_json) = build_check_request_with_config(config, identity)?;
    let total_timeout = Duration::from_millis(timeout_ms.max(2000));
    let client = shared_license_client()?;

    let resp = client
        .post(&url)
        .timeout(total_timeout)
        .header("content-type", "application/json")
        .body(body_json)
        .send()
        .await
        .map_err(|e| DomainError::Protocol(format!("license network error: {e}")))?;

    if !resp.status().is_success() {
        return Err(DomainError::Protocol(format!(
            "license server HTTP {}",
            resp.status().as_u16()
        )));
    }

    let raw_json = resp
        .text()
        .await
        .map_err(|e| DomainError::Protocol(format!("license body read failed: {e}")))?;

    let state = verify_grant_json_with_key(
        &config.public_key_hex,
        &identity.device_id,
        &raw_json,
        Some(&nonce),
        now_unix,
    )
    .map_err(|e| DomainError::Protocol(format!("license verify failed: {e}")))?;

    Ok((raw_json, state))
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used)]
mod tests {
    use super::*;
    use ed25519_dalek::{Signer, SigningKey};

    fn make_signed(
        sk: &SigningKey,
        device_id: &str,
        status: &str,
        expires_at: i64,
        issued_at: i64,
        nonce: &str,
    ) -> String {
        let canonical = format!("v1|{device_id}|{status}|{expires_at}|{issued_at}|{nonce}");
        let sig = sk.sign(canonical.as_bytes());
        let env = GrantEnvelope {
            ok: true,
            payload: GrantPayload {
                v: 1,
                device_id: device_id.to_string(),
                status: status.to_string(),
                expires_at,
                issued_at,
                nonce: nonce.to_string(),
            },
            sig: B64.encode(sig.to_bytes()),
        };
        serde_json::to_string(&env).unwrap()
    }

    #[test]
    fn device_id_derivation_and_anti_rollback_work() {
        let id1 = derive_device_id("abc123");
        let id2 = derive_device_id("abc123");
        assert_eq!(id1, id2);
        assert!(id1.starts_with("VR-"));
        assert_eq!(
            effective_license_now(1_600_000_000, Some(1_800_000_000)),
            1_800_000_000
        );
        assert_eq!(
            effective_license_now(1_900_000_000, Some(1_800_000_000)),
            1_900_000_000
        );
    }

    #[test]
    fn ed25519_grant_verification_enforces_sig_device_nonce_expiry() {
        let sk = SigningKey::from_bytes(&[7u8; 32]);
        let pub_hex = hex::encode(sk.verifying_key().to_bytes());
        let dev = "VR-0011223344556677";
        let nanos = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.as_nanos())
            .unwrap_or(1);
        let nonce = std::env::var("VELOX_TEST_NONCE").unwrap_or_else(|_| nanos.to_string());
        let wrong_nonce =
            std::env::var("VELOX_TEST_WRONG_NONCE").unwrap_or_else(|_| (nanos + 1).to_string());

        let raw = make_signed(&sk, dev, "active", 2_000_000_000, 1_700_000_000, &nonce);
        let ok = verify_grant_json_with_key(&pub_hex, dev, &raw, Some(&nonce), 1_800_000_000)
            .expect("valid grant");
        assert_eq!(ok.status, LicenseStatusKind::Active);

        let tampered = raw.replace("2000000000", "2999999999");
        assert!(verify_grant_json_with_key(
            &pub_hex,
            dev,
            &tampered,
            Some(&wrong_nonce),
            1_800_000_000
        )
        .is_err());

        let expired = verify_grant_json_with_key(&pub_hex, dev, &raw, None, 2_100_000_000)
            .expect("parses as expired");
        assert_eq!(expired.status, LicenseStatusKind::Expired);
    }
}
