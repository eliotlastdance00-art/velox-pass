package tm.veloxpass.feature.checkout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CurrencyDomain
import tm.veloxpass.core.model.HoldSummaryDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind

class CheckoutRescueHelperTest {
    private fun hold(currency: CurrencyDomain = CurrencyDomain.TMT): BookingHoldDomain =
        BookingHoldDomain(
            holdId = "h1",
            bank = VaultBankKind.ALTYN_ASYR,
            totalDirham = 12_000L,
            currency = currency,
            checkoutUrl = "https://turkmenistanairlines.tm/pay/1",
            summary = HoldSummaryDomain(
                mode = TransportVertical.AIR,
                serviceNumber = "T5-115",
                origin = "ASB",
                destination = "KRW",
                departureAt = "2026-12-20 10:00",
                arrivalAt = "2026-12-20 11:00",
                unitLabel = "12A",
                totalDirham = 12_000L,
            ),
        )

    private fun card(id: String, bank: VaultBankKind, last4: String): SavedCardProfile =
        SavedCardProfile(
            id = id,
            label = bank.name,
            bank = bank,
            pan = "993400000000$last4",
            month = "12",
            year = "28",
            cardholder = "MYRAT",
            cvc = "123",
        )

    @Test
    fun detectsUrgentThreeMinuteRescueWindow() {
        assertFalse(CheckoutRescueHelper.isUrgentHoldExpiry(null))
        assertFalse(CheckoutRescueHelper.isUrgentHoldExpiry(0L))
        assertTrue(CheckoutRescueHelper.isUrgentHoldExpiry(180L))
        assertTrue(CheckoutRescueHelper.isUrgentHoldExpiry(45L))
        assertFalse(CheckoutRescueHelper.isUrgentHoldExpiry(181L))
    }

    @Test
    fun picksCompatibleBackupCardPreferringSameBankOrVisaForIntl() {
        val c1 = card("c1", VaultBankKind.SENAGAT_BANK, "1111")
        val c2 = card("c2", VaultBankKind.ALTYN_ASYR, "2222")
        val c3 = card("c3", VaultBankKind.VISA, "3333")

        val domBackup = CheckoutRescueHelper.pickBackupCard(hold(CurrencyDomain.TMT), listOf(c1, c2, c3), "c1")
        assertEquals("c2", domBackup?.id)

        val intlBackup = CheckoutRescueHelper.pickBackupCard(hold(CurrencyDomain.USD), listOf(c1, c2, c3), "c1")
        assertEquals("c3", intlBackup?.id)

        assertNull(CheckoutRescueHelper.pickBackupCard(hold(), listOf(c1), "c1"))
    }
}
