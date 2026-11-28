package tm.veloxpass.core.model

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.Period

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
    val serviceNumber: String = "",
    val departureTime: String = "",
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
)

enum class AirAgeGroup {
    INFANT,
    CHILD,
    ADULT,
}

object PassengerRules {
    val PASSPORT_SERIES: List<String> = listOf(
        "I-AS", "II-AS", "I-AK", "II-AK", "I-AH", "II-AH", "I-BN", "II-BN",
        "I-DZ", "II-DZ", "I-LB", "II-LB", "I-MR", "II-MR",
    )

    fun parseIsoDate(raw: String): LocalDate? =
        runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

    fun ageYearsAt(dobIso: String, referenceDate: LocalDate = LocalDate.now()): Int? {
        val dob = parseIsoDate(dobIso) ?: return null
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
}
