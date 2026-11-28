package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class ExactTaskAlarmSchedulerLogicTest {
    private val zone = ZoneId.of("Asia/Ashgabat")

    @Test
    fun releaseWindowLeadDaysDiffersForRailAndAir() {
        val travel = LocalDate.of(2027, 3, 21)

        // Rail = 14 days prior -> 2027-03-07 00:00:00 TMT
        val railMidnight = travel.minusDays(14).atStartOfDay(zone).toInstant().toEpochMilli()
        val airMidnight = travel.minusDays(30).atStartOfDay(zone).toInstant().toEpochMilli()

        assertEquals(
            LocalDate.of(2027, 3, 7),
            Instant.ofEpochMilli(railMidnight).atZone(zone).toLocalDate(),
        )
        assertEquals(
            LocalDate.of(2027, 2, 19),
            Instant.ofEpochMilli(airMidnight).atZone(zone).toLocalDate(),
        )
        assertEquals(16L * 86_400_000L, railMidnight - airMidnight)
    }

    @Test
    fun prewarmLeadIsFixedAt90SecondsAndUsesEarliestDateAcrossMultiDateList() {
        assertEquals(90L, AlarmScheduleCalculator.PREWARM_LEAD_SECONDS)

        val earlier = LocalDate.of(2027, 4, 10)
        val later = LocalDate.of(2027, 4, 15)
        val nowMs = ZonedDateTime.of(2027, 3, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

        // Unsorted multi-date list including dd.MM.yyyy format
        val triggerMs = AlarmScheduleCalculator.computeMidnightReleaseEpochMs(
            mode = TransportVertical.RAIL,
            travelDates = listOf(later.toString(), "10.04.2027"),
            nowEpochMs = nowMs,
        )
        assertNotNull(triggerMs)

        // Rail release for 2027-04-10 is 2027-03-27 00:00:00 TMT minus 90 seconds = 2027-03-26 23:58:30 TMT
        val expectedMs = ZonedDateTime.of(2027, 3, 26, 23, 58, 30, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedMs, triggerMs)
    }

    @Test
    fun pastMidnightReleaseReturnsNull() {
        val nowMs = ZonedDateTime.of(2027, 4, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val triggerMs = AlarmScheduleCalculator.computeMidnightReleaseEpochMs(
            mode = TransportVertical.RAIL,
            travelDates = listOf("2027-04-05"),
            nowEpochMs = nowMs,
        )
        assertNull(triggerMs)
    }
}
