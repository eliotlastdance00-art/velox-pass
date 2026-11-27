package tm.veloxpass.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class AlarmSoundPreset(val id: String) {
    CYBER_PULSE("cyber_pulse"),
    CHIME("chime"),
    RAIL_BELL("rail_bell"),
    SIREN("siren");

    companion object {
        fun fromId(id: String?): AlarmSoundPreset =
            entries.firstOrNull { it.id == id } ?: CYBER_PULSE
    }
}

@Serializable
enum class VaultBankKind {
    ALTYN_ASYR,
    SENAGAT_BANK,
}

@Serializable
data class SavedCardProfile(
    val id: String,
    val label: String,
    val bank: VaultBankKind,
    val pan: String,
    val month: String,
    val year: String,
    val cardholder: String,
    val cvc: String = "",
) {
    fun maskedPan(): String {
        val digits = pan.filter { it.isDigit() }
        val tail = if (digits.length >= 4) digits.takeLast(4) else digits
        return "•••• $tail"
    }
}

@Serializable
data class DepartureReminderRecord(
    val bookingNumber: String,
    val serviceNumber: String,
    val route: String,
    val unitLabel: String,
    val departureEpochMs: Long,
    val triggerAtMs: Long,
)

enum class LicenseStatusKind {
    UNREGISTERED,
    PENDING,
    ACTIVE,
    BLOCKED,
    EXPIRED,
}

data class LicenseUiState(
    val deviceId: String = "",
    val status: LicenseStatusKind = LicenseStatusKind.UNREGISTERED,
    val expiresAtUnix: Long = 0L,
    val issuedAtUnix: Long = 0L,
    val detail: String = "",
)

enum class CaptchaKindUi {
    SEARCH,
    BOOKING,
}

data class CaptchaPromptRequest(
    val requestId: String,
    val key: String,
    val imagePngBytes: ByteArray,
    val kind: CaptchaKindUi,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CaptchaPromptRequest) return false
        return requestId == other.requestId && key == other.key && kind == other.kind
    }

    override fun hashCode(): Int {
        var result = requestId.hashCode()
        result = 31 * result + key.hashCode()
        result = 31 * result + kind.hashCode()
        return result
    }
}
