package tm.veloxpass.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TravelDayCompanionTest {
    private val zone = ZoneId.of("Asia/Ashgabat")

    private fun airTicket(origin: String = "ASB", dest: String = "KRW"): TicketPassDomain =
        TicketPassDomain(
            ticketId = "t1",
            bookingReference = "PNR7788",
            mode = TransportVertical.AIR,
            serviceNumber = "T5-115",
            origin = origin,
            destination = dest,
            departureAt = "2026-12-20 14:30",
            arrivalAt = "2026-12-20 15:30",
            passengerName = "MYRAT AMANOW",
            unitAssignment = "12A",
            totalDirham = 20_000L,
            qrPayload = "T5-PNR7788",
            statusLabel = "PAID",
            pdfUrl = null,
        )

    @Test
    fun differentiatesDomesticVsInternationalCheckInLeadTimes() {
        val dom = TravelDayCompanion.computeCheckInWindow(airTicket("ASB", "KRW"), zone)
        val intl = TravelDayCompanion.computeCheckInWindow(airTicket("ASB", "IST"), zone)
        val domCheck = checkNotNull(dom)
        val intlCheck = checkNotNull(intl)

        assertTrue(domCheck.isDomesticAir)
        assertEquals(2, domCheck.leadHours)
        assertEquals(40, domCheck.closeMinutesBefore)

        assertFalse(intlCheck.isDomesticAir)
        assertEquals(3, intlCheck.leadHours)
        assertEquals(40, intlCheck.closeMinutesBefore)
    }

    @Test
    fun estimatesOfficialAirRefundTiersAccurately() {
        val ticket = airTicket()
        val depMs = LocalDateTime.of(2026, 12, 20, 14, 30)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()

        val over24h = TravelDayCompanion.estimateAirRefund(ticket, depMs - 30 * 3_600_000L, zone)
        assertEquals(0, checkNotNull(over24h).feePercent)
        assertEquals(20_000L, over24h.netDirham)

        val tier10 = TravelDayCompanion.estimateAirRefund(ticket, depMs - 6 * 3_600_000L, zone)
        assertEquals(10, checkNotNull(tier10).feePercent)
        assertEquals(2_000L, tier10.feeDirham)
        assertEquals(18_000L, tier10.netDirham)

        val tier25 = TravelDayCompanion.estimateAirRefund(ticket, depMs - 2 * 3_600_000L, zone)
        assertEquals(25, checkNotNull(tier25).feePercent)
        assertEquals(5_000L, tier25.feeDirham)
        assertEquals(15_000L, tier25.netDirham)
    }

    @Test
    fun buildsValidIcsCalendarWithReminderAlarm() {
        val ics = TravelDayCompanion.buildTicketIcs(airTicket("ASB", "IST"), zone)
        assertNotNull(ics)
        val text = checkNotNull(ics)
        assertTrue(text.contains("BEGIN:VCALENDAR"))
        assertTrue(text.contains("SUMMARY:T5-115 ASB -> IST"))
        assertTrue(text.contains("TRIGGER:-PT180M"))
        assertTrue(text.contains("END:VCALENDAR"))
    }
}
