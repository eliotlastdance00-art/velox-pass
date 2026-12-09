package tm.veloxpass.feature.tickets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offline ticket payload rules. A wrong or empty payload at a gate means the
 * passenger is not boarded, so these are guarded by tests.
 */
class TicketQrPayloadTest {

    @Test
    fun providerPayloadWinsOverTheBookingReference() {
        assertEquals(
            "https://railway.gov.tm/t/QR-ABC",
            TicketQrRenderer.payloadFor("  https://railway.gov.tm/t/QR-ABC  ", "PNR123"),
        )
    }

    @Test
    fun blankPayloadFallsBackToTheReference() {
        assertEquals("PNR123", TicketQrRenderer.payloadFor("", " PNR123 "))
        assertEquals("PNR123", TicketQrRenderer.payloadFor("   ", "PNR123"))
    }

    @Test
    fun anEmptyTicketNeverProducesAPayload() {
        assertEquals("", TicketQrRenderer.payloadFor("", "  "))
    }

    @Test
    fun senselessInputDoesNotCrashTheRenderer() {
        // Nothing can be encoded from an empty string, and a zero size is refused.
        assertNull(TicketQrRenderer.render(""))
        assertNull(TicketQrRenderer.render("PNR123", sizePx = 0))
    }

    @Test
    fun quietZoneFitsInsideTheRequestedSize() {
        assertTrue(TicketQrRenderer.QUIET_ZONE_PX * 2 < TicketQrRenderer.DEFAULT_SIZE_PX)
    }
}
