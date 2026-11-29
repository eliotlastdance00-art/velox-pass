use std::sync::Arc;

use chrono::Utc;
use parking_lot::Mutex;
use velox_infra_http::HttpSessionPool;
use velox_infra_sqlite::SqliteTaskRepository;
use velox_security::{
    build_check_request, check_license_remote, derive_device_id, effective_license_now,
    verify_grant_json, DeviceIdentity, LAST_SEEN_UNIX_KV_KEY, LICENSE_KV_KEY,
};

use crate::dto_common::{FfiLicenseRequest, FfiLicenseState, FfiLicenseStatus};
use crate::error::FfiError;

const fn is_truthy_env(val: Option<&str>) -> bool {
    match val {
        Some(s) => matches!(s.as_bytes(), b"1" | b"true" | b"TRUE"),
        None => false,
    }
}

/// Disabled by default during internal testing; automatically enabled when
/// `VELOX_ENFORCE_LICENSE=1|true` or `VELOX_STRICT_RELEASE=1|true` is set at compile time.
pub const LICENSE_ENFORCEMENT_ENABLED: bool = is_truthy_env(option_env!("VELOX_ENFORCE_LICENSE"))
    || is_truthy_env(option_env!("VELOX_STRICT_RELEASE"));

pub struct LicenseGuard {
    storage: Arc<SqliteTaskRepository>,
    rail_pool: Arc<HttpSessionPool>,
    identity: Mutex<Option<DeviceIdentity>>,
}

impl LicenseGuard {
    pub fn new(storage: Arc<SqliteTaskRepository>, rail_pool: Arc<HttpSessionPool>) -> Self {
        Self {
            storage,
            rail_pool,
            identity: Mutex::new(None),
        }
    }

    pub fn wall_clock_now_unix(&self) -> i64 {
        let server_ms = Utc::now().timestamp_millis() + self.rail_pool.server_clock_offset_ms();
        (server_ms / 1000).max(Utc::now().timestamp())
    }

    pub fn effective_now_unix(&self) -> i64 {
        let wall_now = self.wall_clock_now_unix();
        let stored_last_seen = self
            .storage
            .get_kv(LAST_SEEN_UNIX_KV_KEY)
            .ok()
            .flatten()
            .and_then(|s| s.trim().parse::<i64>().ok());

        let effective = effective_license_now(wall_now, stored_last_seen);
        let prev = stored_last_seen.unwrap_or(0);
        if wall_now >= prev.saturating_add(30) || prev == 0 {
            let _ = self
                .storage
                .set_kv(LAST_SEEN_UNIX_KV_KEY, &wall_now.to_string());
        }
        effective
    }

    pub fn configure(
        &self,
        raw_android_id: String,
        model: String,
        android_sdk: String,
        app_version: String,
    ) -> FfiLicenseState {
        let device_id = derive_device_id(&raw_android_id);
        let ident = DeviceIdentity {
            device_id,
            model,
            android_sdk,
            app_version,
        };
        *self.identity.lock() = Some(ident);
        self.state()
    }

    pub fn state(&self) -> FfiLicenseState {
        let ident = self.identity.lock().clone();
        let Some(ident) = ident else {
            return FfiLicenseState {
                device_id: String::new(),
                status: FfiLicenseStatus::Unregistered,
                expires_at: 0,
                issued_at: 0,
                detail: "Device identity not configured".to_string(),
            };
        };

        let now_unix = self.effective_now_unix();
        match self.storage.get_kv(LICENSE_KV_KEY) {
            Ok(Some(raw_json)) => {
                match verify_grant_json(&ident.device_id, &raw_json, None, now_unix) {
                    Ok(state) => state.into(),
                    Err(err) => FfiLicenseState {
                        device_id: ident.device_id,
                        status: FfiLicenseStatus::Unregistered,
                        expires_at: 0,
                        issued_at: 0,
                        detail: err.to_string(),
                    },
                }
            }
            _ => FfiLicenseState {
                device_id: ident.device_id,
                status: FfiLicenseStatus::Unregistered,
                expires_at: 0,
                issued_at: 0,
                detail: "No local license grant".to_string(),
            },
        }
    }

    pub async fn refresh_remote(&self, timeout_ms: u64) -> Result<FfiLicenseState, FfiError> {
        let ident = self
            .identity
            .lock()
            .clone()
            .ok_or_else(|| FfiError::Protocol {
                detail: "Device identity not configured".to_string(),
            })?;
        let wall_now = self.wall_clock_now_unix();
        let (raw_json, state) = check_license_remote(&ident, timeout_ms, wall_now).await?;
        self.storage.set_kv(LICENSE_KV_KEY, &raw_json)?;
        let anchored = wall_now.max(state.issued_at);
        let _ = self
            .storage
            .set_kv(LAST_SEEN_UNIX_KV_KEY, &anchored.to_string());
        Ok(state.into())
    }

    pub fn prepare_request(&self) -> Result<FfiLicenseRequest, FfiError> {
        let ident = self
            .identity
            .lock()
            .clone()
            .ok_or_else(|| FfiError::Protocol {
                detail: "Device identity not configured".to_string(),
            })?;
        let (url, nonce, body_json) = build_check_request(&ident)?;
        Ok(FfiLicenseRequest {
            url,
            nonce,
            body_json,
        })
    }

    pub fn complete_remote(
        &self,
        nonce: String,
        raw_json: String,
    ) -> Result<FfiLicenseState, FfiError> {
        let ident = self
            .identity
            .lock()
            .clone()
            .ok_or_else(|| FfiError::Protocol {
                detail: "Device identity not configured".to_string(),
            })?;
        let wall_now = self.wall_clock_now_unix();
        let state = verify_grant_json(&ident.device_id, &raw_json, Some(&nonce), wall_now)?;
        self.storage.set_kv(LICENSE_KV_KEY, &raw_json)?;
        let anchored = wall_now.max(state.issued_at);
        let _ = self
            .storage
            .set_kv(LAST_SEEN_UNIX_KV_KEY, &anchored.to_string());
        Ok(state.into())
    }

    pub fn ensure_licensed(&self) -> Result<(), FfiError> {
        self.ensure_licensed_with(LICENSE_ENFORCEMENT_ENABLED)
    }

    fn ensure_licensed_with(&self, enforced: bool) -> Result<(), FfiError> {
        if !enforced {
            return Ok(());
        }
        if self.identity.lock().is_none() {
            return Err(FfiError::Protocol {
                detail: "Device license not initialized".to_string(),
            });
        }
        let st = self.state();
        if st.status == FfiLicenseStatus::Active {
            Ok(())
        } else {
            Err(FfiError::Protocol {
                detail: format!("Device license inactive ({:?})", st.status),
            })
        }
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn strict_enforcement_rejects_uninitialized_or_unregistered_device() {
        let storage = Arc::new(SqliteTaskRepository::open_in_memory().unwrap());
        let pool = Arc::new(HttpSessionPool::new().unwrap());
        let guard = LicenseGuard::new(storage, pool);

        assert!(guard.ensure_licensed_with(false).is_ok());
        assert!(guard.ensure_licensed_with(true).is_err());

        guard.configure(
            "android-id-1".into(),
            "Pixel".into(),
            "35".into(),
            "1.0.0".into(),
        );
        assert!(guard.ensure_licensed_with(true).is_err());
    }
}
