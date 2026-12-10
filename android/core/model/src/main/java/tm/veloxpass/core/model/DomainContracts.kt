package tm.veloxpass.core.model

import kotlinx.serialization.Serializable

data class AppFeatureConfig(
    val licenseGateEnabled: Boolean = false,
)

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
    val isDomestic: Boolean = true,
) {
    fun localizedLabel(lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> "${cityTk.ifBlank { titleTk }} ($code)"
        AppLanguage.RU -> "${cityRu.ifBlank { titleRu }} ($code)"
        AppLanguage.EN -> "${cityEn.ifBlank { titleEn }} ($code)"
    }
}

enum class CurrencyDomain(val code: String) {
    TMT("TMT"),
    USD("USD"),
    EUR("EUR"),
    TRY("TRY"),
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
    val displayAmountMinor: Long? = null,
    val seatsLeft: Int,
    val baggageKg: Int,
    val refundable: Boolean,
)

@Serializable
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
    /** LIVE unless the row came from the bundled timetable (#146). */
    val source: ScheduleSourceDomain = ScheduleSourceDomain.LIVE,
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
    val currency: CurrencyDomain = CurrencyDomain.TMT,
    val displayAmountMinor: Long? = null,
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
    val currency: CurrencyDomain = CurrencyDomain.TMT,
    val displayAmountMinor: Long? = null,
    val pnrOrBookingCode: String? = null,
)

data class BookingHoldDomain(
    /** Owning sniper task, when the hold came from a task (0 = ad-hoc hold). */
    val taskId: Long = 0L,
    val holdId: String,
    val checkoutUrl: String,
    val bank: VaultBankKind,
    val mdOrder: String? = null,
    val totalDirham: Long,
    val currency: CurrencyDomain = CurrencyDomain.TMT,
    val displayAmountMinor: Long? = null,
    val expiresAtUnix: Long? = null,
    val summary: HoldSummaryDomain,
)

data class RailWagonAvailabilityDomain(
    val wagonTypeId: Long,
    val wagonTypeTitle: String,
    val availableSeats: Int,
    val lowerSeats: Int,
    val upperSeats: Int,
    val priceTmt: Double,
)

data class RailLiveTripAvailabilityDomain(
    val tripId: Long,
    val trainRunNumber: String,
    val source: String,
    val destination: String,
    val departureTime: String,
    val arrivalTime: String,
    val travelTimeMin: Int,
    val distanceKm: Int,
    val wagonClasses: List<RailWagonAvailabilityDomain>,
)

data class WagonSeatCoordDomain(
    val label: String,
    val x: Double,
    val y: Double,
    val w: Double,
    val h: Double,
)

data class WagonLayoutDomain(
    val code: String,
    val width: Double,
    val height: Double,
    val seats: List<WagonSeatCoordDomain>,
)

@Serializable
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
    val currency: CurrencyDomain = CurrencyDomain.TMT,
    val displayAmountMinor: Long? = null,
    val qrPayload: String,
    val statusLabel: String,
    val pdfUrl: String? = null,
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
    val returnDateIso: String? = null,
    val passengers: List<PassengerDraft>,
    val contactPhoneDigits: String,
    val contactEmail: String,
    val allowedServiceNumbers: List<String>,
    val railWagonTypes: List<Long>,
    val allowedWagonNumbers: List<Int> = emptyList(),
    val railBerthPref: BerthPreferenceDomain,
    val railSameCompartment: Boolean,
    val preferMiddleCompartments: Boolean = true,
    val extrasMinimal: Boolean = true,
    val departureTimeMin: String? = null,
    val departureTimeMax: String? = null,
    val maxTotalDirham: Long? = null,
    val airCabins: List<AirCabinDomain>,
    val airDirectOnly: Boolean,
    val airRequireBaggage: Boolean,
    val airRefundableOnly: Boolean,
    val airResident: Boolean? = null,
    val preferredBank: VaultBankKind,
    val isMidnightRelease: Boolean,
    val scheduledRunAtRfc3339: String? = null,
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
    val originId: String = "",
    val destinationId: String = "",
    val travelDates: List<String>,
    val returnDateIso: String? = null,
    val passengers: List<PassengerDraft> = emptyList(),
    val contactPhoneDigits: String = "",
    val contactEmail: String = "",
    val allowedServiceNumbers: List<String> = emptyList(),
    val railWagonTypes: List<Long> = emptyList(),
    val allowedWagonNumbers: List<Int> = emptyList(),
    val railBerthPref: BerthPreferenceDomain = BerthPreferenceDomain.ANY,
    val railSameCompartment: Boolean = false,
    val preferMiddleCompartments: Boolean = true,
    val extrasMinimal: Boolean = true,
    val airCabins: List<AirCabinDomain> = emptyList(),
    val airDirectOnly: Boolean = false,
    val airRequireBaggage: Boolean = false,
    val airRefundableOnly: Boolean = false,
    val airResident: Boolean? = null,
    val departureTimeMin: String? = null,
    val departureTimeMax: String? = null,
    val preferredBank: VaultBankKind = VaultBankKind.ALTYN_ASYR,
    val isMidnightRelease: Boolean = false,
    val scheduledRunAtRfc3339: String? = null,
    val pollIntervalSec: Long = 10L,
    val midnightWindowSec: Long = 240L,
    val paymentPolicyMode: PaymentPolicyKind = PaymentPolicyKind.RESERVE_ONLY,
    val autoPayCardId: String = "",
    val maxTotalDirham: Long? = null,
    val dryRun: Boolean = false,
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
    /** Intermediate bank page the customer may still have to finish. */
    val redirectUrl: String? = null,
)

/**
 * Verdict of a payment reconciliation round-trip. Mirrors the Rust
 * `PaymentReconcile` enum: only [Paid] may be shown as "ticket bought".
 */
sealed interface PaymentReconcileDomain {
    data object NotPayable : PaymentReconcileDomain
    data object Paid : PaymentReconcileDomain
    data object Expired : PaymentReconcileDomain
    data class Pending(
        val remainingSecs: Long? = null,
        val resumeUrl: String? = null,
    ) : PaymentReconcileDomain
}

/**
 * Result of one payment-recovery sweep: the app asked the bank about orders it
 * had already started. Money can only move in the user's direction here
 * (`paid` = bank confirmed, which completes the task).
 */
data class PaymentRecoveryReportDomain(
    val candidates: Int = 0,
    val checked: Int = 0,
    val paid: Int = 0,
    val stillPending: Int = 0,
    val expired: Int = 0,
    val rateLimited: Boolean = false,
) {
    /** Something happened that the user must be told about. */
    val isNoteworthy: Boolean get() = paid > 0 || expired > 0
}

/** Result of one hold-lease sweep (inventory nobody was going to pay for). */
data class HoldLeaseReportDomain(
    val expired: Int = 0,
    val released: Int = 0,
    val skippedPaying: Int = 0,
    val rateLimited: Boolean = false,
)

/** Read-only traffic health for one lane ("rail/high", "air/normal", ...). */
data class LaneHealthDomain(
    val lane: String,
    val requests: Long = 0,
    val successes: Long = 0,
    val rateLimited: Long = 0,
    val medianLatencyMs: Long = 0,
    val cooldownSecLeft: Long = 0,
)

fun formatDirhamAsTmt(dirham: Long): String {
    val manat = dirham / 100L
    val tenge = dirham % 100L
    return if (tenge == 0L) "$manat TMT" else "$manat.${tenge.toString().padStart(2, '0')} TMT"
}

fun formatMoneyAmount(
    dirham: Long,
    currency: CurrencyDomain = CurrencyDomain.TMT,
    displayAmountMinor: Long? = null,
): String {
    if (currency == CurrencyDomain.TMT || displayAmountMinor == null) {
        return formatDirhamAsTmt(dirham)
    }
    val major = displayAmountMinor / 100L
    val minor = displayAmountMinor % 100L
    return if (minor == 0L) {
        "$major ${currency.code}"
    } else {
        "$major.${minor.toString().padStart(2, '0')} ${currency.code}"
    }
}
