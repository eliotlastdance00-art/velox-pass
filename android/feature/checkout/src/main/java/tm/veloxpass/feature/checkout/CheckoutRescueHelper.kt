package tm.veloxpass.feature.checkout

import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CurrencyDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind

internal object CheckoutRescueHelper {
    const val URGENT_RESCUE_THRESHOLD_SECS: Long = 180L

    fun isUrgentHoldExpiry(remainingSecs: Long?): Boolean =
        remainingSecs != null && remainingSecs in 1L..URGENT_RESCUE_THRESHOLD_SECS

    fun isInternationalHold(hold: BookingHoldDomain): Boolean =
        hold.currency != CurrencyDomain.TMT ||
            hold.checkoutUrl.contains(".com", ignoreCase = true) ||
            hold.checkoutUrl.contains(".tr", ignoreCase = true)

    fun pickBackupCard(
        hold: BookingHoldDomain,
        cards: List<SavedCardProfile>,
        currentCardId: String,
    ): SavedCardProfile? {
        val candidates = cards.filter { it.id != currentCardId }
        if (candidates.isEmpty()) return null
        val intl = isInternationalHold(hold)
        return if (intl) {
            candidates.firstOrNull { it.bank == VaultBankKind.VISA } ?: candidates.first()
        } else {
            candidates.firstOrNull { it.bank == hold.bank } ?: candidates.first()
        }
    }
}
