package tm.veloxpass.core.model

data class StationItem(
    val id: Long,
    val titleTm: String,
    val titleRu: String,
    val titleEn: String,
) {
    fun localizedTitle(lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> titleTm.ifBlank { titleEn }
        AppLanguage.RU -> titleRu.ifBlank { titleEn }
        AppLanguage.EN -> titleEn.ifBlank { titleTm }
    }
}

data class AirportItem(
    val code: String,
    val titleTk: String,
    val titleRu: String,
    val titleEn: String,
    val cityTk: String,
    val cityRu: String,
    val cityEn: String,
) {
    fun localizedLabel(lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> "${cityTk.ifBlank { titleTk }} ($code)"
        AppLanguage.RU -> "${cityRu.ifBlank { titleRu }} ($code)"
        AppLanguage.EN -> "${cityEn.ifBlank { titleEn }} ($code)"
    }
}

enum class AirCabinDomain {
    ECONOMY,
    COMFORT,
    BUSINESS,
}

enum class BerthPreferenceDomain {
    ANY,
    LOWER_ONLY,
    UPPER_ONLY,
    LOWER_PREFERRED,
}

data class AirCabinOptionDomain(
    val fareId: String,
    val cabin: AirCabinDomain,
    val priceDirham: Long,
    val seatsLeft: Int,
    val baggageKg: Int,
    val refundable: Boolean,
)

data class ScheduleEntryDomain(
    val mode: TransportVertical,
    val serviceNumber: String,
    val originLabel: String,
    val destinationLabel: String,
    val departureTime: String,
    val arrivalTime: String,
    val durationLabel: String,
    val operatingDays: List<String>,
    val summaryNote: String? = null,
)

data class TripOfferDomain(
    val offerId: String,
    val mode: TransportVertical,
    val serviceNumber: String,
    val travelDate: String,
    val departureTime: String,
    val arrivalTime: String,
    val originLabel: String,
    val destinationLabel: String,
    val minPriceDirham: Long,
    val availableCount: Int,
    val railWagonClasses: List<String> = emptyList(),
    val airCabins: List<AirCabinOptionDomain> = emptyList(),
)

data class HoldSummaryDomain(
    val mode: TransportVertical,
    val serviceNumber: String,
    val origin: String,
    val destination: String,
    val departureAt: String,
    val arrivalAt: String,
    val unitLabel: String,
    val totalDirham: Long,
    val pnrOrBookingCode: String? = null,
)

data class BookingHoldDomain(
    val holdId: String,
    val checkoutUrl: String,
    val bank: VaultBankKind,
    val mdOrder: String? = null,
    val totalDirham: Long,
    val expiresAtUnix: Long? = null,
    val summary: HoldSummaryDomain,
)

data class TicketPassDomain(
    val ticketId: String,
    val bookingReference: String,
    val mode: TransportVertical,
    val serviceNumber: String,
    val origin: String,
    val destination: String,
    val departureAt: String,
    val arrivalAt: String,
    val passengerName: String,
    val unitAssignment: String,
    val totalDirham: Long,
    val qrPayload: String,
    val statusLabel: String,
)

enum class TaskStatusDomain {
    PENDING,
    RUNNING,
    BOOKING_LOCKED,
    PAYING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class TaskLogDomain(
    val id: Long,
    val taskId: Long,
    val timestampUnix: Long,
    val message: String,
)

data class CreateSniperTaskRequest(
    val name: String,
    val mode: TransportVertical,
    val originId: String,
    val destinationId: String,
    val travelDates: List<String>,
    val passengers: List<PassengerDraft>,
    val contactPhoneDigits: String,
    val contactEmail: String,
    val allowedServiceNumbers: List<String>,
    val railWagonTypes: List<Long>,
    val railBerthPref: BerthPreferenceDomain,
    val railSameCompartment: Boolean,
    val airCabins: List<AirCabinDomain>,
    val airDirectOnly: Boolean,
    val airRequireBaggage: Boolean,
    val airRefundableOnly: Boolean,
    val preferredBank: VaultBankKind,
    val isMidnightRelease: Boolean,
    val pollIntervalSec: Long,
    val midnightWindowSec: Long,
    val paymentPolicyMode: PaymentPolicyKind,
    val autoPayCardId: String,
    val dryRun: Boolean,
)

enum class PaymentPolicyKind {
    NOTIFY_ONLY,
    RESERVE_ONLY,
    AUTO_PAY,
}

data class SniperTaskDomain(
    val id: Long,
    val name: String,
    val mode: TransportVertical,
    val travelDates: List<String>,
    val status: TaskStatusDomain,
    val bookingHold: BookingHoldDomain? = null,
    val lastError: String? = null,
)

data class AcsHiddenFieldDomain(
    val name: String,
    val value: String,
)

data class AcsChallengeDomain(
    val bank: VaultBankKind,
    val actionUrl: String,
    val maskedPhone: String? = null,
    val hiddenFields: List<AcsHiddenFieldDomain>,
    val otpFieldName: String,
    val errorMessage: String? = null,
)

sealed interface PaymentOutcomeDomain {
    data object Completed : PaymentOutcomeDomain
    data class Redirected(val targetUrl: String) : PaymentOutcomeDomain
    data class AcsOtpRequired(val challenge: AcsChallengeDomain) : PaymentOutcomeDomain
    data class AcsFallbackRequired(val actionUrl: String) : PaymentOutcomeDomain
}

data class PaymentSessionInfoDomain(
    val remainingSecs: Long? = null,
    val isPaid: Boolean = false,
)

fun formatDirhamAsTmt(dirham: Long): String {
    val manat = dirham / 100L
    val tenge = dirham % 100L
    return if (tenge == 0L) "$manat TMT" else "$manat.${tenge.toString().padStart(2, '0')} TMT"
}
