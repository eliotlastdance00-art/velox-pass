use velox_domain::error::DomainError;

/// Map known `railway.gov.tm` Web Server Action & `api.railway.gov.tm/v2/` error IDs
/// into unified `DomainError`.
pub fn map_railway_server_code(code: &str, retry_after_sec: Option<u64>) -> DomainError {
    match code {
        "badPhone" => DomainError::BadPhone,
        "wrongOtp" | "errBadOtp" | "errOtpExpired" | "errOtpUsed" | "otp.wrong"
        | "otp.invalid" | "otp.expired" => DomainError::WrongOtp,
        "rateLimit" | "api.rateLimited" | "rate_limited" | "ERR_RATE_LIMIT" | "5" => {
            DomainError::RateLimited { retry_after_sec }
        }
        "userNotFound" => DomainError::UserNotFound,
        "sessionExpired"
        | "auth.missingToken"
        | "auth.invalidToken"
        | "auth.tokenExpired"
        | "auth.authenticationError"
        | "auth.authorizationError" => DomainError::SessionExpired,
        "seat.notAvailable"
        | "seats.duplicatedSeatsInserted.new"
        | "trainWagon.missingSeats"
        | "trainWagon.mismatchTrainRun.new"
        | "ERR_SEAT_NOT_AVAILABLE"
        | "ERR_SEAT_DUPLICATE_REQUEST" => DomainError::InventoryTaken,
        "booking.seatsPassengersMismatch"
        | "ERR_PNR_SEAT_NUM_MISMATCH"
        | "wagon.channelForbidden"
        | "wagon.typeMismatch"
        | "trip.mismatch" => DomainError::InventoryMismatch,
        "ERR_JOURNEY_DEPARTED" | "journey.departed" => DomainError::TripDeparted,
        "booking.hasnonpendingpnr.new" => DomainError::OrderAlreadyPaid,
        "ERR_FORM"
        | "input.invalidInputParam"
        | "dateTime.mismatch"
        | "phone_blacklisted"
        | "booking.passengerLimitExceeded" => {
            DomainError::InvalidForm(format!("railway server error: {code}"))
        }
        "payment.failure" => DomainError::PaymentError("railway payment.failure".to_string()),
        "maintenance" | "typhoeus.requestFailure" => {
            DomainError::Protocol(format!("railway upstream unavailable: {code}"))
        }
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
            map_railway_server_code("rate_limited", Some(20)),
            DomainError::RateLimited {
                retry_after_sec: Some(20)
            }
        );
        assert_eq!(
            map_railway_server_code("ERR_JOURNEY_DEPARTED", None),
            DomainError::TripDeparted
        );
        assert_eq!(
            map_railway_server_code("journey.departed", None),
            DomainError::TripDeparted
        );
        assert_eq!(
            map_railway_server_code("auth.invalidToken", None),
            DomainError::SessionExpired
        );
        assert_eq!(
            map_railway_server_code("auth.missingToken", None),
            DomainError::SessionExpired
        );
        assert_eq!(
            map_railway_server_code("wagon.channelForbidden", None),
            DomainError::InventoryMismatch
        );
    }
}
