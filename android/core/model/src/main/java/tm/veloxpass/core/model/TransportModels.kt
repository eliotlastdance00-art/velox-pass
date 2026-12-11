package tm.veloxpass.core.model

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

@Serializable
enum class AppLanguage(val tag: String, val label: String) {
    TK("tk", "Türkmençe"),
    RU("ru", "Русский"),
    EN("en", "English");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag.equals(tag, ignoreCase = true) } ?: TK
    }
}

/** Where a schedule row came from (#146). STATIC means the bundled timetable. */
@Serializable
enum class ScheduleSourceDomain {
    LIVE,
    STATIC,
}

@Serializable
enum class TransportVertical {
    RAIL,
    AIR,
}

@Serializable
data class SchedulePrefill(
    val mode: TransportVertical = TransportVertical.RAIL,
    val originId: String = "",
    val originLabel: String = "",
    val destinationId: String = "",
    val destinationLabel: String = "",
    val travelDateIso: String = "",
    val extraDates: List<String> = emptyList(),
    val returnDateIso: String = "",
    val serviceNumber: String = "",
    val departureTime: String = "",
    val passengers: List<PassengerDraft> = emptyList(),
    val contactPhone: String = "",
    val contactEmail: String = "",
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
    val departureTimeMin: String = "",
    val departureTimeMax: String = "",
    val maxTotalDirham: Long? = null,
    val preferredBank: VaultBankKind = VaultBankKind.ALTYN_ASYR,
    val isMidnightRelease: Boolean = false,
    val scheduledRunAtRfc3339: String? = null,
    val pollIntervalSec: Long = 10L,
    val midnightWindowSec: Long = 240L,
    val paymentPolicyMode: PaymentPolicyKind = PaymentPolicyKind.RESERVE_ONLY,
    val autoPayCardId: String = "",
    val dryRun: Boolean = false,
    val isClone: Boolean = false,
)

@Serializable
data class PassengerGroupRecord(
    val id: String,
    val name: String,
    val passengerIds: List<String>,
)

@Serializable
data class RecentRouteRecord(
    val mode: TransportVertical,
    val originId: String,
    val originLabel: String,
    val destinationId: String,
    val destinationLabel: String,
)

enum class PassengerGender {
    MALE,
    FEMALE,
}

enum class PassengerTariff {
    ADULT,
    CHILD,
}

enum class PassengerDocumentType {
    PASSPORT,
    BIRTH_CERTIFICATE,
    MILITARY_CARD,
}

@Serializable
data class PassengerDraft(
    val id: String = "",
    val name: String = "",
    val surname: String = "",
    val dobIso: String = "",
    val gender: String = "male",
    val tariff: String = "adult",
    val identityType: String = "passport",
    val identityPrefix: String = "I-AS",
    val identityNumber: String = "",
    val passportExpiryIso: String = "",
    val nationality: String = "TM",
)

enum class AirAgeGroup {
    INFANT,
    CHILD,
    ADULT,
}

enum class AirEffectiveTariff {
    INFANT_FREE,
    INFANT_OVERFLOW_CHILD_HALF,
    CHILD_HALF,
    ADULT,
}

object PassengerRules {
    val PASSPORT_SERIES: List<String> = listOf(
        "I-AS", "II-AS", "I-AK", "II-AK", "I-AH", "II-AH", "I-BN", "II-BN",
        "I-DZ", "II-DZ", "I-LB", "II-LB", "I-MR", "II-MR",
    )

    private val acceptedDateFormatters: List<DateTimeFormatter> = listOf(
        DateTimeFormatter.ISO_LOCAL_DATE,
        DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("dd-MM-uuuu").withResolverStyle(ResolverStyle.STRICT),
        DateTimeFormatter.ofPattern("uuuu/MM/dd").withResolverStyle(ResolverStyle.STRICT),
    )

    fun parseIsoDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()

    /** Parses `YYYY-MM-DD`, `DD.MM.YYYY`, `DD/MM/YYYY`, or `DD-MM-YYYY` into canonical `YYYY-MM-DD`. */
    fun normalizeToIsoDate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        for (fmt in acceptedDateFormatters) {
            val parsed = runCatching { LocalDate.parse(trimmed, fmt) }.getOrNull()
            if (parsed != null) return parsed.format(DateTimeFormatter.ISO_LOCAL_DATE)
        }
        return null
    }

    fun formatDisplayDate(raw: String): String {
        val iso = normalizeToIsoDate(raw) ?: return raw.trim()
        val parsed = parseIsoDate(iso) ?: return raw.trim()
        return parsed.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))
    }

    fun isDobValid(raw: String, referenceDate: LocalDate = LocalDate.now()): Boolean {
        val iso = normalizeToIsoDate(raw) ?: return false
        val dob = parseIsoDate(iso) ?: return false
        return dob.year >= 1900 && !dob.isAfter(referenceDate)
    }

    fun isPassportExpiryValid(
        raw: String,
        required: Boolean = false,
        referenceDate: LocalDate = LocalDate.now(),
    ): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return !required
        val iso = normalizeToIsoDate(trimmed) ?: return false
        val exp = parseIsoDate(iso) ?: return false
        return !exp.isBefore(referenceDate)
    }

    fun normalizeTimeHm(raw: String): String? {
        val trimmed = raw.trim()
        val parts = trimmed.split(':')
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
    }

    fun isValidTimeHm(raw: String): Boolean = normalizeTimeHm(raw) != null

    fun ageYearsAt(dobIso: String, referenceDate: LocalDate = LocalDate.now()): Int? {
        val normalized = normalizeToIsoDate(dobIso) ?: return null
        val dob = parseIsoDate(normalized) ?: return null
        if (dob.isAfter(referenceDate)) return null
        return Period.between(dob, referenceDate).years
    }

    fun isChildForMode(
        dobIso: String,
        mode: TransportVertical,
        referenceDate: LocalDate = LocalDate.now(),
    ): Boolean? {
        val age = ageYearsAt(dobIso, referenceDate) ?: return null
        return when (mode) {
            TransportVertical.RAIL -> age < 10
            TransportVertical.AIR -> age < 12
        }
    }

    fun airAgeGroup(dobIso: String, referenceDate: LocalDate = LocalDate.now()): AirAgeGroup? {
        val age = ageYearsAt(dobIso, referenceDate) ?: return null
        return when {
            age < 5 -> AirAgeGroup.INFANT
            age < 12 -> AirAgeGroup.CHILD
            else -> AirAgeGroup.ADULT
        }
    }

    fun airEffectiveTariffs(
        passengers: List<PassengerDraft>,
        referenceDate: LocalDate = LocalDate.now(),
    ): List<AirEffectiveTariff?> {
        val groups = passengers.map { airAgeGroup(it.dobIso, referenceDate) }
        var freeInfantsRemaining = groups.count { it == AirAgeGroup.ADULT }
        return groups.map { group ->
            when (group) {
                AirAgeGroup.ADULT -> AirEffectiveTariff.ADULT
                AirAgeGroup.CHILD -> AirEffectiveTariff.CHILD_HALF
                AirAgeGroup.INFANT -> {
                    if (freeInfantsRemaining > 0) {
                        freeInfantsRemaining -= 1
                        AirEffectiveTariff.INFANT_FREE
                    } else {
                        AirEffectiveTariff.INFANT_OVERFLOW_CHILD_HALF
                    }
                }
                null -> null
            }
        }
    }

    fun isValidEmail(raw: String): Boolean {
        val trimmed = raw.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 0 || atIdx != trimmed.lastIndexOf('@')) return false
        val local = trimmed.substring(0, atIdx)
        val domain = trimmed.substring(atIdx + 1)
        if (local.any { it.isWhitespace() } || domain.any { it.isWhitespace() }) return false
        val dotIdx = domain.indexOf('.')
        return dotIdx > 0 && !domain.endsWith('.')
    }
}
