use velox_provider_railway::models::TripOption;
use velox_provider_railway::provider::interleave_trip_options;

fn opt(trip_id: u64, wagon: u64) -> TripOption {
    TripOption {
        trip_id,
        wagon_type_id: wagon,
        adult: 1,
        child: 0,
        source_id: 17,
        destination_id: 4,
        date: "2026-12-01".into(),
        inbound_date: None,
        checkout_path: format!("/booking/checkout?trip={trip_id}&wagon={wagon}"),
    }
}

#[test]
fn interleaves_trip_options_fairly_across_trains() {
    let input = vec![opt(100, 2), opt(100, 3), opt(200, 2), opt(200, 3)];
    let out = interleave_trip_options(input);
    let pairs: Vec<(u64, u64)> = out.iter().map(|o| (o.trip_id, o.wagon_type_id)).collect();
    assert_eq!(pairs, vec![(100, 2), (200, 2), (100, 3), (200, 3)]);
}
