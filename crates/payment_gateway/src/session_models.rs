use std::sync::{Arc, LazyLock};
use std::time::Duration;

use regex::Regex;
use serde::Deserialize;
use velox_infra_http::HttpSessionPool;

pub static MAESTRO_BIN_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"^(50|5[6-8]|6[0-9])").ok());

#[derive(Debug, Clone, Deserialize)]
pub struct PaymentSessionStatus {
    #[serde(default)]
    pub amount: Option<String>,
    #[serde(rename = "remainingSecs", default)]
    pub remaining_secs: Option<i64>,
    #[serde(rename = "orderStatus", default)]
    pub order_status: Option<i64>,
    #[serde(rename = "feeEnabled", default)]
    pub fee_enabled: Option<bool>,
    #[serde(rename = "errorCode", default)]
    pub error_code: Option<serde_json::Value>,
    #[serde(default)]
    pub error: Option<String>,
    #[serde(default)]
    pub redirect: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ProcessFormResponse {
    #[serde(rename = "errorCode", default)]
    pub error_code: Option<serde_json::Value>,
    #[serde(default)]
    pub error: Option<String>,
    #[serde(default)]
    pub info: Option<String>,
    #[serde(default)]
    pub redirect: Option<String>,
    #[serde(rename = "acsUrl", default)]
    pub acs_url: Option<String>,
    #[serde(rename = "cReq", default)]
    pub c_req: Option<String>,
    #[serde(rename = "paReq", default)]
    pub pa_req: Option<String>,
    #[serde(rename = "termUrl", default)]
    pub term_url: Option<String>,
}

#[derive(Debug, Clone, Deserialize)]
pub struct ThreeDs2UrlsResponse {
    #[serde(default)]
    pub completed: Option<serde_json::Value>,
    #[serde(rename = "is3Ds2Eligible", default)]
    pub is_3ds2_eligible: Option<serde_json::Value>,
    #[serde(rename = "threeDSMethodURLServer", default)]
    pub three_ds_method_url_server: Option<String>,
    #[serde(rename = "threeDSMethodURL", default)]
    pub three_ds_method_url: Option<String>,
    #[serde(rename = "threeDSMethodDataPacked", default)]
    pub three_ds_method_data_packed: Option<String>,
}

pub fn json_value_as_code(v: Option<&serde_json::Value>) -> Option<String> {
    let val = v?;
    match val {
        serde_json::Value::String(s) => {
            let trimmed = s.trim();
            if trimmed.is_empty() || trimmed == "0" {
                None
            } else {
                Some(trimmed.to_string())
            }
        }
        serde_json::Value::Number(n) => {
            let s = n.to_string();
            if s == "0" {
                None
            } else {
                Some(s)
            }
        }
        _ => None,
    }
}

pub async fn trigger_threeds2_methods(pool: &Arc<HttpSessionPool>, res: &ThreeDs2UrlsResponse) {
    let server_fut = async {
        if let Some(ref server_url) = res.three_ds_method_url_server {
            let _ = tokio::time::timeout(
                Duration::from_millis(2500),
                pool.http().post(server_url).send(),
            )
            .await;
        }
    };
    let method_fut = async {
        if let Some(ref method_url) = res.three_ds_method_url {
            if method_url != "null" {
                let packed = res.three_ds_method_data_packed.as_deref().unwrap_or("");
                let _ = tokio::time::timeout(
                    Duration::from_millis(2500),
                    pool.http()
                        .post(method_url)
                        .form(&[("threeDSMethodData", packed)])
                        .send(),
                )
                .await;
            }
        }
    };
    tokio::join!(server_fut, method_fut);
}
