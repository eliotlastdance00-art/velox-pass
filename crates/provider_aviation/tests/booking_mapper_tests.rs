#![allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]

use chrono::NaiveDate;
use velox_domain::model::offer::AirCabinClass;
use velox_domain::model::passenger::{ContactInfo, Gender, IdentityType, PassengerInput, Tariff};
use velox_provider_aviation::booking_mapper::{
    build_create_booking_json, split_passenger_tariffs, to_cabin_option, CreateBookingPayloadParams,
};
use velox_provider_aviation::models::{RawCountry, RawFlightSearchEnvelope};

#[test]
fn parses_flight_search_and_builds_flat_booking_payload() {
    let raw = r#"{
      "data": {
        "isCaptcha": false,
        "needConfirm": false,
        "searchKey": "SK-999",
        "result": {
          "depart": {
            "selectedDate": [{
              "searchId": 42,
              "connectedFlight": [{
                "depDate1_formatted": "05/12/2026",
                "arrivDate_formatted": "05/12/2026",
                "depTime_formatted": "06:20",
                "arrivTime_formatted": "07:20",
                "flightDepartPort_formatted": {"portcode":"ASB","portname":"Aşgabat","cityname":"Aşgabat","countryname":"TM"},
                "flightArrPort_formatted": {"portcode":"KRW","portname":"Türkmenbaşy","cityname":"Türkmenbaşy","countryname":"TM"},
                "duration_formatted": "01:00",
                "flighSegDetails": {"flightNumber": "T5-241", "distance": 520},
                "seat": 8,
                "BookingClassList": [{
                  "bookingClassId": 777,
                  "cabin": "Economy",
                  "seat": 8,
                  "pricingInfo": {
                    "totalAmount": {"currency":{"code":"TMT"},"value": 250.50},
                    "ADLT": {"adultTotFareAmtVal": 250.50},
                    "CHLD": {"childTotFareAmtVal": 125.25}
                  },
                  "fareBaggageAllowance": {
                    "maxAllowedWeight": {"weight": 20, "unitOfMeasureCode": "KG"}
                  }
                }]
              }]
            }]
          }
        }
      }
    }"#;
    let parsed: RawFlightSearchEnvelope = serde_json::from_str(raw).unwrap();
    assert!(!parsed.data.is_captcha);
    assert_eq!(parsed.data.search_key, "SK-999");
    let seg = &parsed.data.result.unwrap().depart.unwrap().selected_date[0].connected_flight[0];
    let opt = to_cabin_option(&seg.booking_class_list[0]);
    assert_eq!(opt.price_dirham, 25_050);
    assert_eq!(opt.baggage_kg, 20);
    assert_eq!(opt.cabin, AirCabinClass::Economy);

    let today = NaiveDate::from_ymd_opt(2026, 11, 23).unwrap();
    let pax = vec![
        PassengerInput {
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
        },
        PassengerInput {
            name: "AYNA".into(),
            surname: "WELIYEWA".into(),
            dob: "2024-01-15".into(),
            gender: Gender::Female,
            tariff: Tariff::Child,
            identity_type: IdentityType::BirthCertificate,
            identity_prefix: "I-AS".into(),
            identity_number: "654321".into(),
            nationality: None,
            passport_expiry: None,
        },
    ];
    let split = split_passenger_tariffs(&pax, today).unwrap();
    let payload = build_create_booking_json(&CreateBookingPayloadParams {
        search_key: "SK-999",
        captcha_key: "CK-1",
        captcha_api: "4821",
        search_id: 42,
        booking_class_id: 777,
        return_leg: None,
        payment_type: "halkbank",
        resident: true,
        require_passport_expiry: false,
        split: &split,
        contact: &ContactInfo {
            phone_digits: "63123456".into(),
            email: "ali@example.tm".into(),
        },
        countries: &[],
        default_tm_country_id: 1,
        today,
    })
    .unwrap();
    assert_eq!(payload["adultname1"], "ALI");
    assert_eq!(payload["adultdob1"], "05/10/1994");
    assert_eq!(payload["adultdocser1"], "I-AS123456");
    assert_eq!(payload["infantname1"], "AYNA");
    assert_eq!(payload["resident"], 1);
    assert_eq!(payload["tripType"], "ow");
}

#[test]
fn international_booking_enforces_expiry_and_maps_foreign_citizenid() {
    let today = NaiveDate::from_ymd_opt(2026, 11, 23).unwrap();
    let mut pax = PassengerInput {
        name: "AHMET".into(),
        surname: "YILMAZ".into(),
        dob: "1990-01-01".into(),
        gender: Gender::Male,
        tariff: Tariff::Adult,
        identity_type: IdentityType::Passport,
        identity_prefix: "U".into(),
        identity_number: "99887766".into(),
        nationality: Some("Turkey".into()),
        passport_expiry: None,
    };
    let split = split_passenger_tariffs(std::slice::from_ref(&pax), today).unwrap();
    let countries = vec![
        RawCountry {
            id: 1,
            name: "Turkmenistan".into(),
            code: "TM".into(),
            dial_code: "+993".into(),
        },
        RawCountry {
            id: 90,
            name: "Turkey".into(),
            code: "TR".into(),
            dial_code: "+90".into(),
        },
    ];
    let contact = ContactInfo {
        phone_digits: "63123456".into(),
        email: "ahmet@example.com".into(),
    };
    assert!(build_create_booking_json(&CreateBookingPayloadParams {
        search_key: "SK-EXT",
        captcha_key: "",
        captcha_api: "",
        search_id: 101,
        booking_class_id: 555,
        return_leg: None,
        payment_type: "halkbank",
        resident: false,
        require_passport_expiry: true,
        split: &split,
        contact: &contact,
        countries: &countries,
        default_tm_country_id: 1,
        today,
    })
    .is_err());

    pax.passport_expiry = Some("2030-06-15".into());
    let split2 = split_passenger_tariffs(std::slice::from_ref(&pax), today).unwrap();
    let payload = build_create_booking_json(&CreateBookingPayloadParams {
        search_key: "SK-EXT",
        captcha_key: "",
        captcha_api: "",
        search_id: 101,
        booking_class_id: 555,
        return_leg: None,
        payment_type: "halkbank",
        resident: false,
        require_passport_expiry: true,
        split: &split2,
        contact: &contact,
        countries: &countries,
        default_tm_country_id: 1,
        today,
    })
    .unwrap();
    assert_eq!(payload["resident"], 0);
    assert_eq!(payload["adultcitizenid1"], 90);
    assert_eq!(payload["adultexpdt1"], "06/15/2030");
}
