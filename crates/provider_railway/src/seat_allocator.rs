use std::collections::{HashMap, HashSet};

use velox_domain::error::DomainError;
use velox_domain::model::offer::{BerthPreference, RailCriteria};

use crate::booking_helpers::train_number_matches;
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

const SAME_COMPARTMENT_BONUS: i64 = 100_000;
const COMPARTMENT_SPAN_PENALTY: i64 = 2_000;
const DISTINCT_COMPARTMENT_PENALTY: i64 = 500;

#[derive(Debug, Clone)]
pub struct LegAllocation {
    pub journey_selections: Vec<JourneySelection>,
    pub chosen_seats: Vec<AllocatedSeat>,
    pub used_split_fallback: bool,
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
    let mut used_split_fallback = false;

    for journey in &leg.trip.journeys {
        if journey.train_wagons.is_empty() {
            continue;
        }

        if !train_number_matches(&criteria.allowed_train_numbers, &journey.train_run_number) {
            return Err(DomainError::InventoryTaken);
        }

        let (selected, is_same_compartment) = pick_best_wagon_seats(
            journey.id,
            &journey.train_wagons,
            passenger_count,
            criteria,
            excluded_seats,
        )
        .ok_or(DomainError::InventoryTaken)?;

        if criteria.require_same_compartment && !is_same_compartment {
            used_split_fallback = true;
        }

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
        used_split_fallback,
    })
}

fn pick_best_wagon_seats(
    journey_id: u64,
    wagons: &[TrainWagon],
    passenger_count: usize,
    criteria: &RailCriteria,
    excluded_seats: &HashSet<(u64, u64)>,
) -> Option<(Vec<AllocatedSeat>, bool)> {
    let mut best_candidate: Option<(i64, bool, Vec<AllocatedSeat>)> = None;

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
                    && is_seat_tier_allowed(s, wagon, criteria)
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
                    .map(|s| make_allocated_seat(journey_id, wagon, s, *comp))
                    .collect();

                let score = score_selection(&pick, true, criteria, max_comp);
                if best_candidate.as_ref().is_none_or(|(b, _, _)| score > *b) {
                    best_candidate = Some((score, true, pick));
                }
            }
        }

        if criteria.require_same_compartment && !criteria.split_compartment_fallback {
            continue;
        }

        if let Some((score, pick)) = pick_split_compartment_seats(
            journey_id,
            wagon,
            &comp_keys,
            &by_comp,
            passenger_count,
            criteria,
            max_comp,
        ) {
            if best_candidate.as_ref().is_none_or(|(b, _, _)| score > *b) {
                best_candidate = Some((score, false, pick));
            }
        }
    }

    best_candidate.map(|(_, same_comp, seats)| (seats, same_comp))
}

fn make_allocated_seat(
    journey_id: u64,
    wagon: &TrainWagon,
    seat: &Seat,
    compartment_index: usize,
) -> AllocatedSeat {
    AllocatedSeat {
        journey_id,
        train_wagon_id: wagon.id,
        wagon_number: wagon.number,
        seat_id: seat.id,
        seat_label: seat.label.clone(),
        level: seat.level.clone(),
        compartment_index,
    }
}

fn pick_split_compartment_seats(
    journey_id: u64,
    wagon: &TrainWagon,
    comp_keys: &[usize],
    by_comp: &HashMap<usize, Vec<&Seat>>,
    passenger_count: usize,
    criteria: &RailCriteria,
    max_comp: usize,
) -> Option<(i64, Vec<AllocatedSeat>)> {
    let mut best: Option<(i64, Vec<AllocatedSeat>)> = None;

    for start in 0..comp_keys.len() {
        let mut window_seats: Vec<(&Seat, usize, usize)> = Vec::new();
        for &comp in &comp_keys[start..] {
            let bay_len = by_comp[&comp].len();
            for &seat in &by_comp[&comp] {
                window_seats.push((seat, comp, bay_len));
            }
            if window_seats.len() < passenger_count {
                continue;
            }

            // Evaluate both fullest-bay-first (maximizes co-seated pairs) and berth-rank-first.
            let mut by_density = window_seats.clone();
            by_density.sort_by_key(|(s, comp, bay_len)| {
                (std::cmp::Reverse(*bay_len), seat_rank(s, criteria), *comp)
            });
            let pick_density: Vec<AllocatedSeat> = by_density
                .into_iter()
                .take(passenger_count)
                .map(|(s, comp, _)| make_allocated_seat(journey_id, wagon, s, comp))
                .collect();
            let density_score = score_selection(&pick_density, false, criteria, max_comp);
            if best.as_ref().is_none_or(|(b, _)| density_score > *b) {
                best = Some((density_score, pick_density));
            }

            let mut by_berth = window_seats.clone();
            by_berth.sort_by_key(|(s, comp, _)| (seat_rank(s, criteria), *comp));
            let pick_berth: Vec<AllocatedSeat> = by_berth
                .into_iter()
                .take(passenger_count)
                .map(|(s, comp, _)| make_allocated_seat(journey_id, wagon, s, comp))
                .collect();
            let berth_score = score_selection(&pick_berth, false, criteria, max_comp);
            if best.as_ref().is_none_or(|(b, _)| berth_score > *b) {
                best = Some((berth_score, pick_berth));
            }
        }
    }

    best
}

fn is_seated_coach(wagon: &TrainWagon) -> bool {
    wagon.wagon_type_id == 6 || wagon.layout_code() == Some("UW80")
}

fn is_seat_tier_allowed(seat: &Seat, wagon: &TrainWagon, criteria: &RailCriteria) -> bool {
    if is_seated_coach(wagon) {
        return true;
    }
    let tier = seat.tier();
    if tier == 3 && criteria.berth_preference != BerthPreference::Any {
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
        score += SAME_COMPARTMENT_BONUS;
    }
    let unique_comps: HashSet<usize> = seats.iter().map(|s| s.compartment_index).collect();
    let min_comp = seats.iter().map(|s| s.compartment_index).min().unwrap_or(0);
    let max_selected_comp = seats.iter().map(|s| s.compartment_index).max().unwrap_or(0);
    let comp_span = max_selected_comp.saturating_sub(min_comp) as i64;
    score -= comp_span * COMPARTMENT_SPAN_PENALTY;
    score -= (unique_comps.len() as i64) * DISTINCT_COMPARTMENT_PENALTY;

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
