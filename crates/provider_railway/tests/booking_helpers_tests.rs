use velox_provider_railway::map_records_to_passes;
use velox_provider_railway::models::{
    BookingPaymentRecord, BookingRecord, PnrRecord, TicketPassenger, TicketRecord, TripOption,
};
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

#[test]
fn map_records_to_passes_filters_unpaid_and_keeps_pdf_url() {
    let sample_pnr = PnrRecord {
        id: 55,
        source: "Aşgabat".into(),
        destination: "Türkmenbaşy".into(),
        departure_time: "2026-12-01T18:15:00".into(),
        arrival_time: "2026-12-02T05:30:00".into(),
        train_run_number: "606".into(),
        wagon_type_title: "Kupe".into(),
        wagon_number: serde_json::json!(4),
        seat_label: "11".into(),
        status: 1,
    };
    let unpaid = BookingRecord {
        booking_number: "UNPAID-1".into(),
        total_price: 80.0,
        tickets: vec![TicketRecord {
            passenger: TicketPassenger {
                name: Some("Ali".into()),
                surname: Some("Veli".into()),
            },
            pnrs: vec![sample_pnr.clone()],
            qr_code: None,
            pdf_url: None,
        }],
        payments: vec![],
    };
    let paid = BookingRecord {
        booking_number: "PAID-2".into(),
        total_price: 80.0,
        tickets: vec![TicketRecord {
            passenger: TicketPassenger {
                name: Some("Merjen".into()),
                surname: Some("Atayeva".into()),
            },
            pnrs: vec![sample_pnr],
            qr_code: Some("QR-123".into()),
            pdf_url: Some("https://railway.gov.tm/tickets/55.pdf".into()),
        }],
        payments: vec![BookingPaymentRecord {
            payment_type: "card".into(),
            payment_date: "2026-11-23".into(),
            details: None,
            amount: Some(80.0),
        }],
    };
    let passes = map_records_to_passes(vec![unpaid, paid]);
    assert_eq!(passes.len(), 1);
    assert_eq!(passes[0].booking_reference, "PAID-2");
    assert_eq!(
        passes[0].pdf_url.as_deref(),
        Some("https://railway.gov.tm/tickets/55.pdf")
    );
}
