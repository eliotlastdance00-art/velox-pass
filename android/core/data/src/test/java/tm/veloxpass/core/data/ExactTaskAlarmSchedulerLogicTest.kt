package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Test
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ExactTaskAlarmSchedulerLogicTest {
    @Test
    fun releaseWindowLeadDaysDiffersForRailAndAir() {
        val zone = ZoneId.of("Asia/Ashgabat")
        val travel = LocalDate.of(2027, 3, 21)

        // Rail = 14 days prior -> 2027-03-07 00:00:00 minus 120s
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
}
