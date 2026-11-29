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

fn kp24_leg(wagons: Vec<TrainWagon>) -> CheckoutLeg {
    CheckoutLeg {
        key: "outbound".into(),
        trip: Trip {
            trip_id: 300,
            journeys: vec![Journey {
                id: 301,
                source: "Aşgabat".into(),
                destination: "Türkmenbaşy".into(),
                departure_time: "2026-11-26T17:50:00+05:00".into(),
                arrival_time: "2026-11-27T08:02:00+05:00".into(),
                travel_time: 852,
                train_run_number: "606".into(),
                service_type_id: 2,
                service_type_title: "Ýolagçy otly".into(),
                distance: 557,
                train_wagons: wagons,
            }],
        },
        pricing: None,
        wagon_type_id: Some(2),
    }
}

#[test]
fn same_compartment_fallback_picks_closest_adjacent_bays_over_distant_ends() {
    // Bay 0: 13 (lower), Bay 3: 25 (lower), Bay 4: 29 (lower).
    // No single bay has 2 seats; fallback must pick adjacent Bay 3 + Bay 4 (25, 29),
    // NOT Bay 0 + Bay 3 (13, 25).
    let wagon = TrainWagon {
        id: 901,
        number: 6,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
            Seat {
                id: 13,
                label: "13".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 25,
                label: "25".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 29,
                label: "29".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };

    let criteria = RailCriteria {
        require_same_compartment: true,
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(&kp24_leg(vec![wagon]), 2, &criteria, &HashSet::new())
        .expect("split-compartment fallback should lock adjacent bays");
    assert!(plan.used_split_fallback);
    let mut labels: Vec<&str> = plan
        .chosen_seats
        .iter()
        .map(|s| s.seat_label.as_str())
        .collect();
    labels.sort_unstable();
    assert_eq!(labels, vec!["25", "29"]);
}

#[test]
fn exact_same_compartment_in_another_wagon_beats_split_fallback() {
    // Wagon 1 only has split seats across Bay 0 and Bay 1.
    let split_wagon = TrainWagon {
        id: 902,
        number: 3,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
            Seat {
                id: 1,
                label: "13".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 2,
                label: "17".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };
    // Wagon 2 has 2 seats in the exact same compartment (Bay 2: 21, 23).
    let same_bay_wagon = TrainWagon {
        id: 903,
        number: 4,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
            Seat {
                id: 3,
                label: "21".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 4,
                label: "23".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };

    let criteria = RailCriteria {
        require_same_compartment: true,
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    let plan = allocate_seats_for_leg(
        &kp24_leg(vec![split_wagon, same_bay_wagon]),
        2,
        &criteria,
        &HashSet::new(),
    )
    .unwrap();
    assert!(!plan.used_split_fallback);
    assert!(plan.chosen_seats.iter().all(|s| s.wagon_number == 4));
    assert_eq!(
        plan.chosen_seats[0].compartment_index,
        plan.chosen_seats[1].compartment_index
    );
}

#[test]
fn strict_same_compartment_without_fallback_rejects_split_seats() {
    let wagon = TrainWagon {
        id: 904,
        number: 5,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
            Seat {
                id: 1,
                label: "13".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 2,
                label: "17".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };

    let strict = RailCriteria {
        require_same_compartment: true,
        split_compartment_fallback: false,
        ..Default::default()
    };
    assert!(allocate_seats_for_leg(&kp24_leg(vec![wagon]), 2, &strict, &HashSet::new()).is_err());
}

#[test]
fn three_passenger_fallback_prefers_two_plus_one_adjacent_bays_over_three_separate_bays() {
    // Bay 0: 13 (1 seat)
    // Bay 2: 21 (1 seat)
    // Bay 3: 25, 27 (2 seats)
    // Bay 4: 29 (1 seat)
    // Optimal for 3 passengers: Bay 3 (25, 27) + Bay 4 (29) -> span 1, only 2 bays.
    let wagon = TrainWagon {
        id: 905,
        number: 7,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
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
                label: "25".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 4,
                label: "27".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 5,
                label: "29".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };

    let criteria = RailCriteria {
        require_same_compartment: true,
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    let plan =
        allocate_seats_for_leg(&kp24_leg(vec![wagon]), 3, &criteria, &HashSet::new()).unwrap();
    assert!(plan.used_split_fallback);
    let mut labels: Vec<&str> = plan
        .chosen_seats
        .iter()
        .map(|s| s.seat_label.as_str())
        .collect();
    labels.sort_unstable();
    assert_eq!(labels, vec!["25", "27", "29"]);
}

#[test]
fn fallback_prefers_lower_berths_when_comparing_equally_adjacent_bay_pairs() {
    // Pair A: Bay 0 + Bay 1 (14 upper, 18 upper)
    // Pair B: Bay 4 + Bay 5 (29 lower, 33 lower)
    // Under LowerPreferred, Pair B wins cleanly.
    let wagon = TrainWagon {
        id: 906,
        number: 8,
        wagon_type_title: "Kupe".into(),
        wagon_type_id: 2,
        layout_map: "https://api.railway.gov.tm/static/wagons/KP24.svg".into(),
        seats: vec![
            Seat {
                id: 1,
                label: "14".into(),
                level: "2".into(),
                available: true,
            },
            Seat {
                id: 2,
                label: "18".into(),
                level: "2".into(),
                available: true,
            },
            Seat {
                id: 3,
                label: "29".into(),
                level: "1".into(),
                available: true,
            },
            Seat {
                id: 4,
                label: "33".into(),
                level: "1".into(),
                available: true,
            },
        ],
    };

    let criteria = RailCriteria {
        require_same_compartment: true,
        berth_preference: BerthPreference::LowerPreferred,
        ..Default::default()
    };
    let plan =
        allocate_seats_for_leg(&kp24_leg(vec![wagon]), 2, &criteria, &HashSet::new()).unwrap();
    assert!(plan.used_split_fallback);
    let mut labels: Vec<&str> = plan
        .chosen_seats
        .iter()
        .map(|s| s.seat_label.as_str())
        .collect();
    labels.sort_unstable();
    assert_eq!(labels, vec!["29", "33"]);
}

#[test]
fn deserializing_legacy_rail_criteria_defaults_split_fallback_to_true() {
    let legacy_json = r#"{
        "allowed_train_numbers": ["606"],
        "wagon_type_priority": [2],
        "allowed_wagon_numbers": [],
        "berth_preference": "lower_preferred",
        "require_same_compartment": true,
        "prefer_middle_compartments": true
    }"#;
    let parsed: RailCriteria = serde_json::from_str(legacy_json).unwrap();
    assert!(parsed.require_same_compartment);
    assert!(parsed.split_compartment_fallback);
}
