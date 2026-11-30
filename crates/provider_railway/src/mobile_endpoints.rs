use reqwest::Method;
use velox_domain::error::DomainError;
use velox_domain::model::offer::{OfferDetails, RailOfferDetails, TripOffer};
use velox_domain::model::transport::{AvailabilityQuery, Locale, TransportMode};
use velox_infra_http::RequestPriority;

use crate::booking_helpers::{extract_hhmm, wagon_type_label};
use crate::mobile_booking_models::{
    MobileCreateBookingData, MobileCreateBookingRequest, MobileTicketsData,
};
use crate::mobile_client::RailwayMobileClient;
use crate::mobile_models::{
    MobileBookingsData, MobilePriceFormationData, MobileSavedPassengersData, MobileTripDetailData,
    MobileTripsData,
};
use crate::models::{BookingRecord, CheckoutLeg, CheckoutPageData, Pricing, SavedPassenger, Trip};
use crate::rsc_parser::tmt_to_dirham;
use crate::stations::StationCatalog;

impl RailwayMobileClient {
    pub async fn search_trips(
        &self,
        source_id: u64,
        destination_id: u64,
        date: &str,
        adult: u32,
        locale: Locale,
    ) -> Result<MobileTripsData, DomainError> {
        let path = format!(
            "/trips?source={source_id}&destination={destination_id}&date={date}&adult={adult}"
        );
        self.send_json::<(), MobileTripsData>(
            Method::GET,
            &path,
            None,
            locale,
            RequestPriority::Normal,
            true,
        )
        .await
    }

    pub async fn fetch_trip_detail(
        &self,
        trip_id: u64,
        adult: u32,
        child: u32,
        outbound_wagon_type_id: Option<u64>,
        locale: Locale,
    ) -> Result<Trip, DomainError> {
        let mut path = format!("/trips/{trip_id}?adult={adult}&child={child}");
        if let Some(wt) = outbound_wagon_type_id {
            path.push_str(&format!("&outbound_wagon_type_id={wt}"));
        }
        let data: MobileTripDetailData = self
            .send_json::<(), MobileTripDetailData>(
                Method::GET,
                &path,
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(Trip {
            trip_id: data.trip.id,
            journeys: data.trip.journeys,
        })
    }

    pub async fn fetch_price_formation(
        &self,
        trip_id: u64,
        wagon_type_id: u64,
        adult: u32,
        child: u32,
        locale: Locale,
    ) -> Result<Option<Pricing>, DomainError> {
        let path = format!(
            "/price_formations?trip_id={trip_id}&wagon_type_id={wagon_type_id}&adult={adult}&child={child}&api_client=android"
        );
        let data: MobilePriceFormationData = self
            .send_json::<(), MobilePriceFormationData>(
                Method::GET,
                &path,
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(data.price_formation.or(data.pricing))
    }

    pub async fn fetch_checkout_leg(
        &self,
        key: &str,
        trip_id: u64,
        wagon_type_id: u64,
        adult: u32,
        child: u32,
        locale: Locale,
    ) -> Result<CheckoutLeg, DomainError> {
        let (trip_res, price_res) = tokio::join!(
            self.fetch_trip_detail(trip_id, adult, child, Some(wagon_type_id), locale),
            self.fetch_price_formation(trip_id, wagon_type_id, adult, child, locale)
        );
        let trip = trip_res?;
        let pricing = price_res.ok().flatten();
        Ok(CheckoutLeg {
            key: key.to_string(),
            trip,
            pricing,
            wagon_type_id: Some(wagon_type_id),
        })
    }

    pub async fn fetch_checkout_data(
        &self,
        trip_id: u64,
        wagon_type_id: u64,
        adult: u32,
        child: u32,
        inbound_trip_id: Option<u64>,
        locale: Locale,
    ) -> Result<CheckoutPageData, DomainError> {
        let outbound = self
            .fetch_checkout_leg("outbound", trip_id, wagon_type_id, adult, child, locale)
            .await?;
        let mut legs = vec![outbound];
        if let Some(in_tid) = inbound_trip_id {
            if let Ok(inbound) = self
                .fetch_checkout_leg("inbound", in_tid, wagon_type_id, adult, child, locale)
                .await
            {
                legs.push(inbound);
            }
        }
        let saved_passengers = self.list_saved_passengers(locale).await.unwrap_or_default();
        Ok(CheckoutPageData {
            legs,
            saved_passengers,
        })
    }

    pub async fn create_booking(
        &self,
        req: &MobileCreateBookingRequest,
        locale: Locale,
    ) -> Result<MobileCreateBookingData, DomainError> {
        self.send_json(
            Method::POST,
            "/bookings",
            Some(req),
            locale,
            RequestPriority::High,
            true,
        )
        .await
    }

    pub async fn list_saved_passengers(
        &self,
        locale: Locale,
    ) -> Result<Vec<SavedPassenger>, DomainError> {
        let data: MobileSavedPassengersData = self
            .send_json::<(), MobileSavedPassengersData>(
                Method::GET,
                "/users/me/passengers",
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(data
            .passengers
            .into_iter()
            .map(SavedPassenger::from)
            .collect())
    }

    pub async fn list_tickets(&self, locale: Locale) -> Result<Vec<BookingRecord>, DomainError> {
        let data: MobileTicketsData = self
            .send_json::<(), MobileTicketsData>(
                Method::GET,
                "/users/me/tickets?offset=0&limit=50",
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(data.0)
    }

    pub async fn fetch_bookings(
        &self,
        booking_numbers: &[String],
        locale: Locale,
    ) -> Result<Vec<BookingRecord>, DomainError> {
        if booking_numbers.is_empty() {
            return Ok(Vec::new());
        }
        let qs: String = booking_numbers
            .iter()
            .map(|n| format!("booking_numbers[]={n}"))
            .collect::<Vec<_>>()
            .join("&");
        let path = format!("/bookings?{qs}");
        let data: MobileBookingsData = self
            .send_json::<(), MobileBookingsData>(
                Method::GET,
                &path,
                None,
                locale,
                RequestPriority::Normal,
                true,
            )
            .await?;
        Ok(data.bookings)
    }
}

pub fn map_mobile_trips_to_offers(
    trips: MobileTripsData,
    source_id: u64,
    destination_id: u64,
    query: &AvailabilityQuery,
    locale: Locale,
) -> Vec<TripOffer> {
    let date = &query.travel_date;
    let inbound_date = query.return_date.as_deref();
    let adult = query.adult_count.max(1) as u32;
    let child = query.child_count as u32;
    let catalog = StationCatalog::global();
    let src_label = catalog
        .find_by_id(source_id)
        .map(|s| s.localized_title(locale).to_string())
        .unwrap_or_else(|| source_id.to_string());
    let dst_label = catalog
        .find_by_id(destination_id)
        .map(|s| s.localized_title(locale).to_string())
        .unwrap_or_else(|| destination_id.to_string());

    let mut offers = Vec::new();
    for trip in trips.trips {
        let j = trip.journeys.first();
        let service_number = j.map(|x| x.train_run_number.clone()).unwrap_or_default();
        let dep_hhmm = j
            .map(|x| extract_hhmm(&x.departure_time))
            .filter(|s| s != "--:--")
            .unwrap_or_default();
        let arr_hhmm = j
            .map(|x| extract_hhmm(&x.arrival_time))
            .filter(|s| s != "--:--")
            .unwrap_or_default();
        let origin = j
            .map(|x| x.source.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| src_label.clone());
        let dest = j
            .map(|x| x.destination.clone())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| dst_label.clone());

        for wt in trip.wagon_types {
            if !wt.has_seats {
                continue;
            }
            let mut checkout_path = format!(
                "/booking/checkout?trip={}&wagon={}&adult={adult}&child={child}&source={source_id}&destination={destination_id}&date={date}",
                trip.id, wt.wagon_type_id
            );
            if let Some(in_date) = inbound_date {
                checkout_path.push_str(&format!("&inbound_date={in_date}"));
            }
            let class_name = if wt.wagon_type_title.trim().is_empty() {
                wagon_type_label(wt.wagon_type_id).to_string()
            } else {
                wt.wagon_type_title.clone()
            };
            offers.push(TripOffer {
                offer_id: format!("{}:{}", trip.id, wt.wagon_type_id),
                mode: TransportMode::Rail,
                service_number: service_number.clone(),
                travel_date: date.to_string(),
                departure_time: dep_hhmm.clone(),
                arrival_time: arr_hhmm.clone(),
                origin_label: origin.clone(),
                destination_label: dest.clone(),
                min_price_dirham: tmt_to_dirham(wt.price),
                currency: Default::default(),
                display_amount_minor: None,
                available_count: 1,
                details: OfferDetails::Rail(RailOfferDetails {
                    checkout_path,
                    wagon_classes: vec![class_name],
                }),
            });
        }
    }
    offers
}
