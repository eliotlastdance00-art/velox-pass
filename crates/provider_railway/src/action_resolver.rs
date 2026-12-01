use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;

use regex::Regex;
use serde::de::DeserializeOwned;
use serde::Deserialize;
use velox_domain::error::DomainError;

use crate::error_mapper::map_railway_server_code;

static CHUNK_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r"/_next/static/chunks/[a-zA-Z0-9_.-]+\.js").ok());

static ACTION_RE: LazyLock<Option<Regex>> = LazyLock::new(|| {
    Regex::new(r#"createServerReference\)\("([a-f0-9]{32,64})"[^)]*?"([a-zA-Z0-9_]+)"\)"#).ok()
});

#[derive(Debug, Clone)]
pub struct ActionRegistry {
    actions: HashMap<String, String>,
}

impl Default for ActionRegistry {
    fn default() -> Self {
        Self::with_defaults()
    }
}

impl ActionRegistry {
    pub fn with_defaults() -> Self {
        let mut actions = HashMap::new();
        let defaults = [
            ("requestOtp", "401a4c579932453c6b27db8010990a6a5ccf5f177a"),
            ("verifyOtp", "6011f8f654eea408a4133bc1d8b5c2b0baa50a42a0"),
            ("logout", "00d2fef4ac33f3e8235a7eaaf3201c462a78c613a6"),
            (
                "createBooking",
                "40005915b00b1ff03b947184d934a64645d2c68c1e",
            ),
            (
                "fetchMyTickets",
                "40745eb41c919aedb4784e20cc8e429fe5a471184e",
            ),
            (
                "listPassengersAction",
                "006a3bd34a284e6315c3805ff1b7c73740f9986c89",
            ),
            (
                "createPassengerAction",
                "40e5cfb81899823f168dede2f5470876597593282f",
            ),
            (
                "updatePassengerAction",
                "609d22d9717e5abafb1264479fdf2230060cfef1a4",
            ),
            (
                "deletePassengerAction",
                "40390784b0ea1cd72a2b3913360c640b894058d4d4",
            ),
            (
                "importPassengersAction",
                "4040461268d86a5f84d28f0f53fbb1ee821f84e0b7",
            ),
            (
                "updateProfile",
                "40f55ae0b31888cbc9fcc5755090ffbc01cf9f6769",
            ),
            (
                "lookupBooking",
                "4003512e2621c8bb6349ae3ae5af263d744214f1a7",
            ),
            (
                "requestRefundOtp",
                "4002adc82c69da8f679c3a54440736d828a144014b",
            ),
            (
                "confirmRefund",
                "401e1c53a32363a06d45a97abb616ebf548c271412",
            ),
        ];
        for (name, id) in defaults {
            actions.insert(name.to_string(), id.to_string());
        }
        Self { actions }
    }

    pub fn get(&self, name: &str) -> Result<&str, DomainError> {
        self.actions
            .get(name)
            .map(String::as_str)
            .ok_or_else(|| DomainError::Protocol(format!("Next.js action not found: {name}")))
    }

    pub fn ingest_js_chunk(&mut self, js_source: &str) -> usize {
        let Some(re) = ACTION_RE.as_ref() else {
            return 0;
        };
        let mut updated = 0;
        for cap in re.captures_iter(js_source) {
            let hash = cap[1].to_string();
            let name = cap[2].to_string();
            if self.actions.get(&name) != Some(&hash) {
                self.actions.insert(name, hash);
                updated += 1;
            }
        }
        updated
    }
}

pub fn extract_chunk_paths(body: &str) -> Vec<String> {
    let Some(re) = CHUNK_RE.as_ref() else {
        return Vec::new();
    };
    let mut seen = HashSet::new();
    let mut out = Vec::new();
    for m in re.find_iter(body) {
        let path = m.as_str().to_string();
        if seen.insert(path.clone()) {
            out.push(path);
        }
    }
    out
}

#[derive(Debug, Deserialize)]
struct ActionErrorBody {
    #[serde(default)]
    code: Option<String>,
    #[serde(default)]
    id: Option<String>,
    #[serde(rename = "retryAfterSec", default)]
    retry_after_sec: Option<u64>,
}

#[derive(Debug, Deserialize)]
struct ActionEnvelope {
    ok: bool,
    #[serde(default)]
    data: Option<serde_json::Value>,
    #[serde(default)]
    error: Option<ActionErrorBody>,
}

pub fn parse_action_response<T: DeserializeOwned>(rsc_body: &str) -> Result<T, DomainError> {
    let mut json_candidate: Option<&str> = None;
    for line in rsc_body.lines() {
        let trimmed = line.trim();
        if let Some((_id, payload)) = trimmed.split_once(':') {
            if payload.starts_with('{') && payload.contains("\"ok\"") {
                json_candidate = Some(payload);
                break;
            }
        }
    }

    let raw_json = json_candidate.ok_or_else(|| {
        DomainError::Protocol("missing Server Action JSON envelope in RSC response".into())
    })?;

    let env: ActionEnvelope = serde_json::from_str(raw_json)
        .map_err(|e| DomainError::Protocol(format!("invalid action JSON: {e}")))?;

    if env.ok {
        let val = env.data.unwrap_or(serde_json::Value::Null);
        serde_json::from_value(val)
            .map_err(|e| DomainError::Protocol(format!("failed to decode action data: {e}")))
    } else if let Some(err) = env.error {
        let code = err.id.or(err.code).unwrap_or_else(|| "generic".to_string());
        Err(map_railway_server_code(&code, err.retry_after_sec))
    } else {
        Err(DomainError::Protocol("unknown action failure".into()))
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[derive(Debug, Deserialize, PartialEq)]
    struct OtpData {
        #[serde(rename = "hasUser")]
        has_user: bool,
        #[serde(rename = "isVerified")]
        is_verified: bool,
    }

    #[test]
    fn extracts_chunks_and_ingests_actions() {
        let html = r#"<script src="/_next/static/chunks/abc123.js"></script><script src="/_next/static/chunks/def-456.js"></script>"#;
        assert_eq!(
            extract_chunk_paths(html),
            vec![
                "/_next/static/chunks/abc123.js",
                "/_next/static/chunks/def-456.js"
            ]
        );

        let js = r#"let p=(0,u.createServerReference)("1111111111111111111111111111111111111111",u.callServer,void 0,u.findSourceMapURL,"requestOtp");"#;
        let mut reg = ActionRegistry::with_defaults();
        assert_eq!(reg.ingest_js_chunk(js), 1);
        assert_eq!(
            reg.get("requestOtp").unwrap(),
            "1111111111111111111111111111111111111111"
        );
    }

    #[test]
    fn parses_success_and_error_action_envelopes() {
        let ok_rsc =
            "0:{\"a\":\"$@1\"}\n1:{\"ok\":true,\"data\":{\"hasUser\":true,\"isVerified\":true}}\n";
        let data: OtpData = parse_action_response(ok_rsc).unwrap();
        assert!(data.has_user && data.is_verified);

        let err_rsc = "1:{\"ok\":false,\"error\":{\"id\":\"seat.notAvailable\"}}\n";
        assert_eq!(
            parse_action_response::<serde_json::Value>(err_rsc).unwrap_err(),
            DomainError::InventoryTaken
        );
    }
}
