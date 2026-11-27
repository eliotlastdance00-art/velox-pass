use std::collections::{HashMap, HashSet};
use std::sync::LazyLock;

use regex::Regex;
use velox_domain::error::DomainError;

use crate::models::{
    BookingExtras, CheckoutLeg, CheckoutPageData, Pricing, SavedPassenger, TripOption,
};

static CHECKOUT_LINK_RE: LazyLock<Option<Regex>> =
    LazyLock::new(|| Regex::new(r#"/booking/checkout\?([a-zA-Z0-9_=&%+\-]+)"#).ok());

pub fn is_login_redirect(final_url: &str, body: &str) -> bool {
    final_url.contains("/login") || body.contains("login?next=") || body.contains("\"LoginForm\"")
}

pub fn parse_search_trips(final_url: &str, body: &str) -> Result<Vec<TripOption>, DomainError> {
    if is_login_redirect(final_url, body) {
        return Err(DomainError::SessionExpired);
    }

    if !body.contains("/booking/checkout?")
        && (body.contains("\"error\":\"errRateLimit\"")
            || body.contains("\\\"error\\\":\\\"errRateLimit\\\""))
    {
        return Err(DomainError::RateLimited {
            retry_after_sec: None,
        });
    }

    let Some(re) = CHECKOUT_LINK_RE.as_ref() else {
        return Err(DomainError::Internal("checkout link regex invalid".into()));
    };

    let normalized = body.replace("&amp;", "&").replace("\\u0026", "&");
    let mut seen: HashSet<(u64, u64)> = HashSet::new();
    let mut results = Vec::new();

    for cap in re.captures_iter(&normalized) {
        let query = &cap[1];
        let params = parse_query_params(query);

        let Some(trip_id) = params.get("trip").and_then(|v| v.parse::<u64>().ok()) else {
            continue;
        };
        let Some(wagon_type_id) = params.get("wagon").and_then(|v| v.parse::<u64>().ok()) else {
            continue;
        };
        if !seen.insert((trip_id, wagon_type_id)) {
            continue;
        }

        let adult = params
            .get("adult")
            .and_then(|v| v.parse::<u32>().ok())
            .unwrap_or(1);
        let child = params
            .get("child")
            .and_then(|v| v.parse::<u32>().ok())
            .unwrap_or(0);
        let source_id = params
            .get("source")
            .and_then(|v| v.parse::<u64>().ok())
            .unwrap_or(0);
        let destination_id = params
            .get("destination")
            .and_then(|v| v.parse::<u64>().ok())
            .unwrap_or(0);
        let date = params.get("date").cloned().unwrap_or_default();
        let inbound_date = params.get("inbound_date").cloned();

        results.push(TripOption {
            trip_id,
            wagon_type_id,
            adult,
            child,
            source_id,
            destination_id,
            date,
            inbound_date,
            checkout_path: format!("/booking/checkout?{query}"),
        });
    }

    Ok(results)
}

pub fn parse_checkout_payload(
    final_url: &str,
    body: &str,
) -> Result<CheckoutPageData, DomainError> {
    if is_login_redirect(final_url, body) {
        return Err(DomainError::SessionExpired);
    }

    let normalized = if body.contains("\"legs\":[") {
        body.to_string()
    } else {
        body.replace("\\\"", "\"")
    };

    let legs_json =
        extract_json_after_key(&normalized, "\"legs\":", '[', ']').ok_or_else(|| {
            DomainError::Protocol("checkout response missing \"legs\" payload".to_string())
        })?;

    let legs: Vec<CheckoutLeg> = serde_json::from_str(legs_json)
        .map_err(|e| DomainError::Protocol(format!("failed to parse checkout legs: {e}")))?;

    let saved_passengers = if let Some(sp_json) =
        extract_json_after_key(&normalized, "\"savedPassengers\":", '[', ']')
    {
        serde_json::from_str::<Vec<SavedPassenger>>(sp_json).unwrap_or_default()
    } else {
        Vec::new()
    };

    Ok(CheckoutPageData {
        legs,
        saved_passengers,
    })
}

pub fn calculate_leg_total(pricing: &Pricing, extras: &BookingExtras) -> f64 {
    let required_sum: f64 = pricing.required.iter().map(|r| r.total).sum();

    let mut optional_sum = 0.0;
    for opt in &pricing.optional {
        match opt.key.as_str() {
            "bedding_type" => {
                if let Some(chosen) = opt
                    .options
                    .iter()
                    .find(|o| o.string_value == extras.bedding_type)
                {
                    optional_sum += chosen.total;
                }
            }
            "has_media_wifi" if extras.has_media_wifi => {
                optional_sum += opt.total;
            }
            "has_hygienic_supplies" if extras.has_hygienic_supplies => {
                optional_sum += opt.total;
            }
            _ => {}
        }
    }

    required_sum + optional_sum
}

pub fn tmt_to_dirham(amount_tmt: f64) -> u64 {
    if amount_tmt <= 0.0 {
        0
    } else {
        (amount_tmt * 100.0).round() as u64
    }
}

fn parse_query_params(query: &str) -> HashMap<String, String> {
    let mut map = HashMap::new();
    for pair in query.split('&') {
        if let Some((k, v)) = pair.split_once('=') {
            map.insert(k.to_string(), v.to_string());
        }
    }
    map
}

fn extract_json_after_key<'a>(
    haystack: &'a str,
    key: &str,
    open_ch: char,
    close_ch: char,
) -> Option<&'a str> {
    let start_key = haystack.find(key)?;
    let rest = &haystack[start_key + key.len()..];
    let first_non_ws = rest.find(open_ch)?;
    let json_slice = &rest[first_non_ws..];

    let mut depth = 0usize;
    let mut in_string = false;
    let mut escaped = false;

    for (idx, ch) in json_slice.char_indices() {
        if in_string {
            if escaped {
                escaped = false;
            } else if ch == '\\' {
                escaped = true;
            } else if ch == '"' {
                in_string = false;
            }
            continue;
        }

        match ch {
            '"' => in_string = true,
            c if c == open_ch => depth += 1,
            c if c == close_ch => {
                depth = depth.saturating_sub(1);
                if depth == 0 {
                    return Some(&json_slice[..idx + ch.len_utf8()]);
                }
            }
            _ => {}
        }
    }

    None
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;

    #[test]
    fn parses_search_trips_from_rsc_and_ignores_next_intl_dict() {
        let rsc = r#"
        1:["$","div",null,{"messages":{"errRateLimit":"Too many attempts"}}]
        3:["$","a",null,{"href":"/en/booking/checkout?trip=9023127&wagon=3&adult=1&child=0&source=17&destination=4&date=2026-11-26"}]
        4:["$","a",null,{"href":"/en/booking/checkout?trip=9023127&amp;wagon=2&amp;adult=1&amp;child=0&amp;source=17&amp;destination=4&amp;date=2026-11-26"}]
        5:["$","a",null,{"href":"/en/booking/checkout?trip=9023127&wagon=2&adult=1&child=0&source=17&destination=4&date=2026-11-26"}]
        "#;

        let trips = parse_search_trips("https://railway.gov.tm/en/booking", rsc).unwrap();
        assert_eq!(trips.len(), 2);
        assert_eq!(trips[0].trip_id, 9023127);
        assert_eq!(trips[0].wagon_type_id, 3);
        assert_eq!(trips[1].wagon_type_id, 2);
    }

    #[test]
    fn detects_login_and_explicit_rate_limit() {
        assert_eq!(
            parse_search_trips("https://railway.gov.tm/en/login?next=%2Fbooking", "").unwrap_err(),
            DomainError::SessionExpired
        );
        assert_eq!(
            parse_search_trips(
                "https://railway.gov.tm/en/booking",
                r#"1:{"error":"errRateLimit"}"#
            )
            .unwrap_err(),
            DomainError::RateLimited {
                retry_after_sec: None
            }
        );
    }

    #[test]
    fn parses_escaped_checkout_html_and_computes_price() {
        let html = r#"<script>self.__next_f.push([1,"{\"legs\":[{\"key\":\"outbound\",\"trip\":{\"trip_id\":9021714,\"journeys\":[{\"id\":9021717,\"source\":\"Aşgabat\",\"destination\":\"Türkmenbaşy\",\"departure_time\":\"2026-11-25T17:50:00+05:00\",\"arrival_time\":\"2026-11-26T08:02:00+05:00\",\"travel_time\":852,\"train_run_number\":\"606\",\"service_type_id\":2,\"service_type_title\":\"Ýolagçy otly\",\"distance\":557,\"train_wagons\":[{\"id\":452634,\"number\":4,\"wagon_type_title\":\"Plaskart\",\"wagon_type_id\":3,\"layout_map\":\"https://api.railway.gov.tm/static/wagons/PL60.svg\",\"seats\":[{\"id\":50,\"label\":\"1\",\"level\":\"1\",\"available\":true}]}]}]},\"pricing\":{\"wagon_type_id\":3,\"wagon_type_name\":\"Plaskart\",\"adult\":1,\"child\":0,\"required\":[{\"id\":1,\"title\":\"Ýol nyrhy\",\"adult_amount\":21.7,\"child_amount\":7.5,\"total\":21.7},{\"id\":3,\"title\":\"Hyzmatlar\",\"adult_amount\":12,\"child_amount\":12,\"total\":12},{\"id\":2,\"title\":\"Ätiýaçlandyryş\",\"adult_amount\":0.25,\"child_amount\":0.25,\"total\":0.25},{\"id\":7,\"title\":\"Sanitariýa\",\"adult_amount\":5,\"child_amount\":5,\"total\":5}],\"optional\":[{\"id\":5,\"title\":\"Ýapynja\",\"amount\":5,\"total\":5,\"key\":\"bedding_type\",\"type\":\"string\",\"string_default_value\":\"bedding\",\"options\":[{\"id\":5,\"string_value\":\"bedding\",\"title\":\"Ýapynja\",\"amount\":5,\"total\":5},{\"id\":16,\"string_value\":\"one_time_bedding\",\"title\":\"Bir gezeklik\",\"amount\":13,\"total\":13}]},{\"id\":10,\"title\":\"Multimedia portal\",\"amount\":5,\"total\":5,\"key\":\"has_media_wifi\",\"type\":\"bool\",\"string_default_value\":\"true\",\"options\":[]}],\"grand_total\":48.95}}],\"savedPassengers\":[]}"])</script>"#;

        let parsed =
            parse_checkout_payload("https://railway.gov.tm/en/booking/checkout", html).unwrap();
        let pricing = parsed.legs[0].pricing.as_ref().unwrap();
        assert_eq!(
            tmt_to_dirham(calculate_leg_total(pricing, &BookingExtras::minimal(3))),
            4395
        );
    }
}
