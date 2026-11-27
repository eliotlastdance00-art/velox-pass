use std::collections::{HashMap, HashSet};

use velox_domain::error::DomainError;
use velox_domain::model::offer::{BerthPreference, RailCriteria};

use crate::models::{CheckoutLeg, JourneySelection, Seat, SeatRef, TrainWagon};
use crate::stations::WAGON_LAYOUTS;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AllocatedSeat {
    pub journey_id: u64,
    pub train_wagon_id: u64,
    pub wagon_number: u32,
    pub seat_id: u64,
    pub seat_label: String,
    pub level: String,
    pub compartment_index: usize,
}

#[derive(Debug, Clone)]
pub struct LegAllocation {
    pub journey_selections: Vec<JourneySelection>,
    pub chosen_seats: Vec<AllocatedSeat>,
}

pub fn compute_compartment_map(layout_code: Option<&str>) -> HashMap<String, usize> {
    let mut map = HashMap::new();
    let Some(code) = layout_code else {
        return map;
    };
    if code == "UW80" {
        return map;
    }
    let Some(layout) = WAGON_LAYOUTS.get(code) else {
        return map;
    };

    let min_x = layout
        .seats
        .iter()
        .map(|s| s.x)
        .fold(f64::INFINITY, f64::min);

    let mut intervals: Vec<(f64, f64)> = layout
        .seats
        .iter()
        .map(|s| (s.x - min_x, s.x - min_x + s.w))
        .collect();
    intervals.sort_by(|a, b| a.0.total_cmp(&b.0));

    let mut columns: Vec<(f64, f64)> = Vec::new();
    for (start, end) in intervals {
        if let Some(last) = columns.last_mut() {
            if start <= last.1 + 0.5 {
                last.1 = last.1.max(end);
                continue;
            }
        }
        columns.push((start, end));
    }

    let bays: Vec<(f64, f64)> = columns
        .chunks(2)
        .map(|pair| {
            let start = pair[0].0;
            let end = pair.get(1).unwrap_or(&pair[0]).1;
            (start, end)
        })
        .collect();

    for seat in &layout.seats {
        let sx = seat.x - min_x + seat.w * 0.5;
        let comp_idx = bays
            .iter()
            .position(|(b_start, b_end)| sx >= *b_start - 0.5 && sx <= *b_end + 0.5)
            .unwrap_or(0);
        map.insert(seat.label.clone(), comp_idx);
    }

    map
}

pub fn allocate_seats_for_leg(
    leg: &CheckoutLeg,
    passenger_count: usize,
    criteria: &RailCriteria,
    excluded_seats: &HashSet<(u64, u64)>,
) -> Result<LegAllocation, DomainError> {
    if passenger_count == 0 {
        return Err(DomainError::InventoryMismatch);
    }

    let mut journey_selections = Vec::new();
    let mut chosen_seats = Vec::new();

    for journey in &leg.trip.journeys {
        if journey.train_wagons.is_empty() {
            continue;
        }

        if !criteria.allowed_train_numbers.is_empty()
            && !criteria
                .allowed_train_numbers
                .iter()
                .any(|t| t.eq_ignore_ascii_case(&journey.train_run_number))
        {
            return Err(DomainError::InventoryTaken);
        }

        let selected = pick_best_wagon_seats(
            journey.id,
            &journey.train_wagons,
            passenger_count,
            criteria,
            excluded_seats,
        )
        .ok_or(DomainError::InventoryTaken)?;

        let refs = selected
            .iter()
            .map(|s| SeatRef {
                id: s.seat_id,
                train_wagon_id: s.train_wagon_id,
            })
            .collect();

        journey_selections.push(JourneySelection {
            id: journey.id,
            trip_id: leg.trip.trip_id,
            seats: refs,
        });
        chosen_seats.extend(selected);
    }

    if journey_selections.is_empty() {
        return Err(DomainError::InventoryTaken);
    }

    Ok(LegAllocation {
        journey_selections,
        chosen_seats,
    })
}

fn pick_best_wagon_seats(
    journey_id: u64,
    wagons: &[TrainWagon],
    passenger_count: usize,
    criteria: &RailCriteria,
    excluded_seats: &HashSet<(u64, u64)>,
) -> Option<Vec<AllocatedSeat>> {
    let mut best_candidate: Option<(i64, Vec<AllocatedSeat>)> = None;

    for wagon in wagons {
        if !criteria.allowed_wagon_numbers.is_empty()
            && !criteria
                .allowed_wagon_numbers
                .contains(&(wagon.number as i32))
        {
            continue;
        }

        let comp_map = compute_compartment_map(wagon.layout_code());
        let max_comp = comp_map.values().copied().max().unwrap_or(0);
        let eligible: Vec<(&Seat, usize)> = wagon
            .seats
            .iter()
            .filter(|s| {
                s.available
                    && !excluded_seats.contains(&(wagon.id, s.id))
                    && is_seat_tier_allowed(s, criteria)
            })
            .map(|s| {
                let comp = comp_map.get(&s.label).copied().unwrap_or(0);
                (s, comp)
            })
            .collect();

        if eligible.len() < passenger_count {
            continue;
        }

        let mut by_comp: HashMap<usize, Vec<&Seat>> = HashMap::new();
        for (seat, comp) in &eligible {
            by_comp.entry(*comp).or_default().push(*seat);
        }

        let mut comp_keys: Vec<usize> = by_comp.keys().copied().collect();
        comp_keys.sort_unstable();

        for comp in &comp_keys {
            let seats_in_comp = &by_comp[comp];
            if seats_in_comp.len() >= passenger_count {
                let mut sorted = seats_in_comp.clone();
                sorted.sort_by_key(|s| seat_rank(s, criteria));
                let pick: Vec<AllocatedSeat> = sorted
                    .into_iter()
                    .take(passenger_count)
                    .map(|s| AllocatedSeat {
                        journey_id,
                        train_wagon_id: wagon.id,
                        wagon_number: wagon.number,
                        seat_id: s.id,
                        seat_label: s.label.clone(),
                        level: s.level.clone(),
                        compartment_index: *comp,
                    })
                    .collect();

                let score = score_selection(&pick, true, criteria, max_comp);
                if best_candidate.as_ref().is_none_or(|(b, _)| score > *b) {
                    best_candidate = Some((score, pick));
                }
            }
        }

        if criteria.require_same_compartment {
            continue;
        }

        let mut sorted_all = eligible.clone();
        sorted_all.sort_by_key(|(s, comp)| (*comp, seat_rank(s, criteria)));
        let pick: Vec<AllocatedSeat> = sorted_all
            .into_iter()
            .take(passenger_count)
            .map(|(s, comp)| AllocatedSeat {
                journey_id,
                train_wagon_id: wagon.id,
                wagon_number: wagon.number,
                seat_id: s.id,
                seat_label: s.label.clone(),
                level: s.level.clone(),
                compartment_index: comp,
            })
            .collect();

        let score = score_selection(&pick, false, criteria, max_comp);
        if best_candidate.as_ref().is_none_or(|(b, _)| score > *b) {
            best_candidate = Some((score, pick));
        }
    }

    best_candidate.map(|(_, seats)| seats)
}

fn is_seat_tier_allowed(seat: &Seat, criteria: &RailCriteria) -> bool {
    let tier = seat.tier();
    if tier == 3 {
        return false;
    }
    match criteria.berth_preference {
        BerthPreference::LowerOnly => tier == 1,
        BerthPreference::UpperOnly => tier == 2,
        BerthPreference::LowerPreferred | BerthPreference::Any => true,
    }
}

fn seat_rank(seat: &Seat, criteria: &RailCriteria) -> (u8, u32) {
    let tier_rank = match criteria.berth_preference {
        BerthPreference::LowerOnly | BerthPreference::LowerPreferred => match seat.tier() {
            1 => 0,
            2 => 1,
            t => t,
        },
        BerthPreference::UpperOnly => match seat.tier() {
            2 => 0,
            1 => 1,
            t => t,
        },
        BerthPreference::Any => 0,
    };
    let num = seat.label.parse::<u32>().unwrap_or(999);
    (tier_rank, num)
}

fn score_selection(
    seats: &[AllocatedSeat],
    same_compartment: bool,
    criteria: &RailCriteria,
    max_comp: usize,
) -> i64 {
    let mut score: i64 = 0;
    if same_compartment {
        score += 10_000;
    }
    let unique_comps: HashSet<usize> = seats.iter().map(|s| s.compartment_index).collect();
    score -= (unique_comps.len() as i64) * 500;

    for s in seats {
        let tier = s.level.trim().parse::<u8>().unwrap_or(99);
        score += match criteria.berth_preference {
            BerthPreference::LowerOnly | BerthPreference::LowerPreferred => match tier {
                1 => 200,
                2 => 50,
                _ => -100,
            },
            BerthPreference::UpperOnly => match tier {
                2 => 200,
                1 => 50,
                _ => -100,
            },
            BerthPreference::Any => 50,
        };
        if criteria.prefer_middle_compartments && max_comp >= 2 {
            let mid_x2 = max_comp as i64;
            let dist_x2 = ((s.compartment_index as i64) * 2 - mid_x2).abs();
            let bonus = ((mid_x2 - dist_x2) * 30) / mid_x2;
            score += bonus;
        }
    }

    score
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;
    use crate::models::{Journey, Trip};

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
}
