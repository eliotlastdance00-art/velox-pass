use velox_domain::error::DomainError;

/// Map known `railway.gov.tm` server action / RSC error IDs into `DomainError`.
pub fn map_railway_server_code(code: &str, retry_after_sec: Option<u64>) -> DomainError {
    match code {
        "badPhone" => DomainError::BadPhone,
        "wrongOtp" | "errBadOtp" | "errOtpExpired" | "errOtpUsed" => DomainError::WrongOtp,
        "rateLimit" | "api.rateLimited" | "ERR_RATE_LIMIT" | "5" => {
            DomainError::RateLimited { retry_after_sec }
        }
        "userNotFound" => DomainError::UserNotFound,
        "sessionExpired" => DomainError::SessionExpired,
        "seat.notAvailable"
        | "seats.duplicatedSeatsInserted.new"
        | "trainWagon.missingSeats"
        | "trainWagon.mismatchTrainRun.new"
        | "ERR_SEAT_NOT_AVAILABLE"
        | "ERR_SEAT_DUPLICATE_REQUEST" => DomainError::InventoryTaken,
        "booking.seatsPassengersMismatch" | "ERR_PNR_SEAT_NUM_MISMATCH" => {
            DomainError::InventoryMismatch
        }
        "ERR_JOURNEY_DEPARTED" => DomainError::TripDeparted,
        "ERR_FORM" => DomainError::InvalidForm("railway server validation failed".to_string()),
        other => DomainError::Protocol(other.to_string()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maps_railway_server_codes_to_domain_errors() {
        assert_eq!(
            map_railway_server_code("seat.notAvailable", None),
            DomainError::InventoryTaken
        );
        assert_eq!(
            map_railway_server_code("api.rateLimited", Some(45)),
            DomainError::RateLimited {
                retry_after_sec: Some(45)
            }
        );
        assert_eq!(
            map_railway_server_code("ERR_JOURNEY_DEPARTED", None),
            DomainError::TripDeparted
        );
    }
}
