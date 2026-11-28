use reqwest::Method;
use serde::Serialize;
use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;
use velox_domain::policy::validation::{is_valid_otp, normalize_turkmen_phone};
use velox_infra_http::RequestPriority;

use crate::mobile_client::RailwayMobileClient;
use crate::mobile_models::{MobileTokenData, MobileTokenPair};

impl RailwayMobileClient {
    pub async fn request_otp(&self, phone_digits: &str, locale: Locale) -> Result<(), DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        #[derive(Serialize)]
        struct Body {
            phone_number: String,
        }
        let _: serde_json::Value = self
            .send_json(
                Method::POST,
                "/users",
                Some(&Body {
                    phone_number: format!("+993{local8}"),
                }),
                locale,
                RequestPriority::High,
                false,
            )
            .await?;
        Ok(())
    }

    pub async fn verify_otp(
        &self,
        phone_digits: &str,
        otp: &str,
        locale: Locale,
    ) -> Result<MobileTokenPair, DomainError> {
        let local8 = normalize_turkmen_phone(phone_digits)?;
        if !is_valid_otp(otp, 6) {
            return Err(DomainError::WrongOtp);
        }
        #[derive(Serialize)]
        struct Body {
            phone_number: String,
            otp: String,
        }
        let data: MobileTokenData = self
            .send_json(
                Method::POST,
                "/users/otp",
                Some(&Body {
                    phone_number: format!("+993{local8}"),
                    otp: otp.trim().to_string(),
                }),
                locale,
                RequestPriority::High,
                false,
            )
            .await?;
        let pair = MobileTokenPair {
            access_token: data.token.access_token,
            refresh_token: data.token.refresh_token,
            device_id: self.current_device_id(),
        };
        self.store_tokens(Some(pair.clone()), true);
        Ok(pair)
    }

    pub async fn refresh_if_needed(
        &self,
        failed_access_token: &str,
        locale: Locale,
    ) -> Result<MobileTokenPair, DomainError> {
        let _guard = self.refresh_lock.lock().await;
        let current = self.current_tokens().ok_or(DomainError::SessionExpired)?;
        if !current.access_token.is_empty() && current.access_token != failed_access_token {
            return Ok(current);
        }
        if current.refresh_token.trim().is_empty() {
            return Err(DomainError::SessionExpired);
        }
        #[derive(Serialize)]
        struct Body {
            refresh_token: String,
        }
        let res: Result<MobileTokenData, DomainError> = self
            .send_raw_json(
                Method::POST,
                "/auth/token",
                Some(&Body {
                    refresh_token: current.refresh_token.clone(),
                }),
                locale,
                RequestPriority::High,
                None,
            )
            .await;

        match res {
            Ok(data) => {
                let next = MobileTokenPair {
                    access_token: data.token.access_token,
                    refresh_token: data.token.refresh_token,
                    device_id: current.device_id,
                };
                self.store_tokens(Some(next.clone()), true);
                Ok(next)
            }
            Err(err @ DomainError::SessionExpired) => {
                self.store_tokens(None, true);
                Err(err)
            }
            Err(err) => Err(err),
        }
    }

    pub async fn logout(&self, locale: Locale) -> Result<(), DomainError> {
        if let Some(pair) = self.current_tokens() {
            #[derive(Serialize)]
            struct Body {
                access_token: String,
                refresh_token: String,
            }
            let _ = self
                .send_raw_json::<_, serde_json::Value>(
                    Method::POST,
                    "/auth/logout",
                    Some(&Body {
                        access_token: pair.access_token,
                        refresh_token: pair.refresh_token,
                    }),
                    locale,
                    RequestPriority::High,
                    None,
                )
                .await;
        }
        self.clear_tokens();
        Ok(())
    }

    pub async fn check_session_alive(&self, locale: Locale) -> Result<bool, DomainError> {
        if !self.has_tokens() {
            return Ok(false);
        }
        match self
            .send_json::<(), serde_json::Value>(
                Method::GET,
                "/users/me",
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await
        {
            Ok(_) => Ok(true),
            Err(DomainError::SessionExpired) => Ok(false),
            Err(e) => Err(e),
        }
    }
}
