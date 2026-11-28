#![allow(clippy::unwrap_used)]

use std::collections::HashSet;

use velox_domain::model::offer::{BerthPreference, RailCriteria};
use velox_provider_railway::models::{CheckoutLeg, Journey, Seat, TrainWagon, Trip};
use velox_provider_railway::seat_allocator::allocate_seats_for_leg;

fn make_kp24_wagon() -> TrainWagon {
    let seats = vec![
        Seat {
            id: 1,
            label: "13".into(),
            level: "1".into(),
            available: false,
        },
        Seat {
            id: 2,
            label: "14".into(),
            level: "2".into(),
            available: true,
        },
        Seat {
            id: 3,
            label: "15".into(),
            level: "1".into(),
            available: false,
        },
        Seat {
            id: 4,
            label: "16".into(),
            level: "2".into(),
            available: true,
        },
        Seat {
            id: 5,
            label: "17".into(),
            level: "1".into(),
            available: true,
        },
        Seat {
            id: 6,
            label: "18".into(),
            level: "2".into(),
            available: true,
        },
        Seat {
            id: 7,
            label: "19".into(),
            level: "1".into(),
            available: true,
        },
        Seat {
            id: 8,
            label: "20".into(),
            level: "2".into(),
            available: true,
        },
    ];
    TrainWagon {
        id: 777,
        number: 5,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats,
    }
}

#[test]
fn groups_two_passengers_into_same_compartment_preferring_lower_berths() {
    let leg = CheckoutLeg {
        key: "outbound".into(),
        trip: Trip {
            trip_id: 100,
            journeys: vec![Journey {
                id: 101,
                source: "Aşgabat".into(),
                destination: "Türkmenbaşy".into(),
                departure_time: "2026-11-26T17:50:00+05:00".into(),
                arrival_time: "2026-11-27T08:02:00+05:00".into(),
                travel_time: 852,
                train_run_number: "606".into(),
                service_type_id: 2,
                service_type_title: "Ýolagçy otly".into(),
                distance: 557,
                train_wagons: vec![make_kp24_wagon()],
            }],
        },
        pricing: None,
        wagon_type_id: Some(2),
    };

    let criteria = RailCriteria {
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(&leg, 2, &criteria, &HashSet::new()).unwrap();
    let labels: Vec<&str> = plan
        .chosen_seats
        .iter()
        .map(|s| s.seat_label.as_str())
        .collect();
    assert_eq!(labels, vec!["17", "19"]);
    assert_eq!(
        plan.chosen_seats[0].compartment_index,
        plan.chosen_seats[1].compartment_index
    );
}

#[test]
fn prefers_middle_compartments_away_from_carriage_ends() {
    let seats = vec![
        Seat {
            id: 1,
            label: "13".into(),
            level: "1".into(),
            available: true,
        },
        Seat {
            id: 2,
            label: "21".into(),
            level: "1".into(),
            available: true,
        },
        Seat {
            id: 3,
            label: "33".into(),
            level: "1".into(),
            available: true,
        },
        Seat {
            id: 4,
            label: "36".into(),
            level: "2".into(),
            available: false,
        },
    ];
    let wagon = TrainWagon {
        id: 778,
        number: 5,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats,
    };
    let leg = CheckoutLeg {
        key: "outbound".into(),
        trip: Trip {
            trip_id: 100,
            journeys: vec![Journey {
                id: 101,
                source: "Aşgabat".into(),
                destination: "Türkmenbaşy".into(),
                departure_time: "2026-11-26T17:50:00+05:00".into(),
                arrival_time: "2026-11-27T08:02:00+05:00".into(),
                travel_time: 852,
                train_run_number: "606".into(),
                service_type_id: 2,
                service_type_title: "Ýolagçy otly".into(),
                distance: 557,
                train_wagons: vec![wagon],
            }],
        },
        pricing: None,
        wagon_type_id: Some(2),
    };
    let criteria = RailCriteria {
        prefer_middle_compartments: true,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(&leg, 1, &criteria, &HashSet::new()).unwrap();
    assert_eq!(plan.chosen_seats[0].seat_label, "21");
}

#[test]
fn seated_coach_uw80_allows_all_seats_under_lower_only_and_normalizes_train_zeros() {
    let wagon = TrainWagon {
        id: 880,
        number: 2,
        wagon_type_title: "Oturgyçly".into(),
        wagon_type_id: 6,
        layout_map: "https://api.railway.gov.tm/static/wagons/UW80.svg".into(),
        seats: vec![
            Seat {
                id: 10,
                label: "1".into(),
                level: "".into(),
                available: true,
            },
            Seat {
                id: 11,
                label: "2".into(),
                level: "3".into(),
                available: true,
            },
        ],
    };
    let leg = CheckoutLeg {
        key: "outbound".into(),
        trip: Trip {
            trip_id: 200,
            journeys: vec![Journey {
                id: 201,
                source: "Aşgabat".into(),
                destination: "Mary".into(),
                departure_time: "2026-11-26T09:00:00+05:00".into(),
                arrival_time: "2026-11-26T14:00:00+05:00".into(),
                travel_time: 300,
                train_run_number: "0606".into(),
                service_type_id: 2,
                service_type_title: "Ýolagçy otly".into(),
                distance: 350,
                train_wagons: vec![wagon],
            }],
        },
        pricing: None,
        wagon_type_id: Some(6),
    };
    let criteria = RailCriteria {
        allowed_train_numbers: vec!["606".into()],
        berth_preference: BerthPreference::LowerOnly,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(&leg, 2, &criteria, &HashSet::new()).unwrap();
    assert_eq!(plan.chosen_seats.len(), 2);
}

#[test]
fn third_tier_excluded_for_lower_preferred_but_fallback_allowed_for_any() {
    let wagon = TrainWagon {
        id: 881,
        number: 4,
        wagon_type_title: "Plaskart".into(),
        wagon_type_id: 3,
        layout_map: "https://api.railway.gov.tm/static/wagons/PL60.svg".into(),
        seats: vec![Seat {
            id: 30,
            label: "3".into(),
            level: "3".into(),
            available: true,
        }],
    };
    let leg = CheckoutLeg {
        key: "outbound".into(),
        trip: Trip {
            trip_id: 202,
            journeys: vec![Journey {
                id: 203,
                source: "Aşgabat".into(),
                destination: "Mary".into(),
                departure_time: "2026-11-26T09:00:00+05:00".into(),
                arrival_time: "2026-11-26T14:00:00+05:00".into(),
                travel_time: 300,
                train_run_number: "606".into(),
                service_type_id: 2,
                service_type_title: "Ýolagçy otly".into(),
                distance: 350,
                train_wagons: vec![wagon],
            }],
        },
        pricing: None,
        wagon_type_id: Some(3),
    };

    let strict = RailCriteria {
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    assert!(allocate_seats_for_leg(&leg, 1, &strict, &HashSet::new()).is_err());

    let any = RailCriteria {
        berth_preference: BerthPreference::Any,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(&leg, 1, &any, &HashSet::new()).unwrap();
    assert_eq!(plan.chosen_seats[0].seat_label, "3");
}
