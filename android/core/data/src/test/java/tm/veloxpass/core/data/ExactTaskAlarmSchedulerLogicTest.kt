package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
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

    @Test
    fun isRescheduleActionMatchesBootPackageReplacedExactAlarmAndTimeChanges() {
        assertTrue(AlarmScheduleCalculator.isRescheduleAction(AlarmScheduleCalculator.ACTION_BOOT_COMPLETED))
        assertTrue(AlarmScheduleCalculator.isRescheduleAction(AlarmScheduleCalculator.ACTION_MY_PACKAGE_REPLACED))
        assertTrue(
            AlarmScheduleCalculator.isRescheduleAction(
                AlarmScheduleCalculator.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
            ),
        )
        assertTrue(AlarmScheduleCalculator.isRescheduleAction(AlarmScheduleCalculator.ACTION_TIME_CHANGED))
        assertTrue(AlarmScheduleCalculator.isRescheduleAction(AlarmScheduleCalculator.ACTION_TIMEZONE_CHANGED))

        assertFalse(AlarmScheduleCalculator.isRescheduleAction(null))
        assertFalse(AlarmScheduleCalculator.isRescheduleAction(""))
        assertFalse(AlarmScheduleCalculator.isRescheduleAction("tm.veloxpass.ACTION_MIDNIGHT_WAKEUP"))
    }

    @Test
    fun planRescheduleAlarmsFiltersOnlyEligiblePendingScheduledAndMidnightTasks() {
        val nowMs = ZonedDateTime.of(2027, 3, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val scheduledIso = "2027-03-05T10:15:00Z"
        val scheduledMs = Instant.parse(scheduledIso).toEpochMilli()

        val tasks = listOf(
            // 1. Eligible PENDING scheduled task
            sampleTask(
                id = 1L,
                status = TaskStatusDomain.PENDING,
                scheduledRunAtRfc3339 = scheduledIso,
            ),
            // 2. Eligible PENDING midnight rail task (travel 2027-04-10 -> release 2027-03-27 00:00 TMT)
            sampleTask(
                id = 2L,
                status = TaskStatusDomain.PENDING,
                mode = TransportVertical.RAIL,
                travelDates = listOf("2027-04-10"),
                isMidnightRelease = true,
            ),
            // 3. Ineligible PENDING immediate task (no scheduledRunAt, no midnight release)
            sampleTask(
                id = 3L,
                status = TaskStatusDomain.PENDING,
                travelDates = listOf("2027-04-10"),
                isMidnightRelease = false,
            ),
            // 4. Ineligible PENDING midnight task with empty travelDates
            sampleTask(
                id = 4L,
                status = TaskStatusDomain.PENDING,
                travelDates = emptyList(),
                isMidnightRelease = true,
            ),
            // 5-10. Ineligible non-PENDING statuses even with future midnight/scheduled config
            sampleTask(id = 5L, status = TaskStatusDomain.RUNNING, isMidnightRelease = true),
            sampleTask(id = 6L, status = TaskStatusDomain.BOOKING_LOCKED, isMidnightRelease = true),
            sampleTask(id = 7L, status = TaskStatusDomain.PAYING, isMidnightRelease = true),
            sampleTask(id = 8L, status = TaskStatusDomain.COMPLETED, isMidnightRelease = true),
            sampleTask(id = 9L, status = TaskStatusDomain.FAILED, scheduledRunAtRfc3339 = scheduledIso),
            sampleTask(id = 10L, status = TaskStatusDomain.CANCELLED, isMidnightRelease = true),
        )

        val plans = AlarmScheduleCalculator.planRescheduleAlarms(tasks, nowEpochMs = nowMs)
        assertEquals(2, plans.size)

        assertEquals(1L, plans[0].taskId)
        assertEquals(scheduledMs, plans[0].wakeupAtMs)
        assertNull(plans[0].preMidnightHealthAtMs)

        val expectedWakeup2 =
            ZonedDateTime.of(2027, 3, 26, 23, 58, 30, 0, zone).toInstant().toEpochMilli()
        val expectedHealth2 =
            ZonedDateTime.of(2027, 3, 26, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(2L, plans[1].taskId)
        assertEquals(expectedWakeup2, plans[1].wakeupAtMs)
        assertEquals(expectedHealth2, plans[1].preMidnightHealthAtMs)
    }

    @Test
    fun planRescheduleAlarmsDropsExpiredTasksAndRetainsLatePreMidnightWakeup() {
        // 23:45:00 TMT on 2027-03-26: 23:30 health check already passed, 23:58:30 prewarm is still upcoming.
        val nowMs = ZonedDateTime.of(2027, 3, 26, 23, 45, 0, 0, zone).toInstant().toEpochMilli()
        val tasks = listOf(
            sampleTask(
                id = 11L,
                status = TaskStatusDomain.PENDING,
                travelDates = listOf("2027-04-10"),
                isMidnightRelease = true,
            ),
            // Expired scheduled timestamp (2 minutes in past)
            sampleTask(
                id = 12L,
                status = TaskStatusDomain.PENDING,
                scheduledRunAtRfc3339 = Instant.ofEpochMilli(nowMs - 120_000L).toString(),
            ),
            // Expired midnight release
            sampleTask(
                id = 13L,
                status = TaskStatusDomain.PENDING,
                travelDates = listOf("2027-03-28"),
                isMidnightRelease = true,
            ),
        )

        val plans = AlarmScheduleCalculator.planRescheduleAlarms(tasks, nowEpochMs = nowMs)
        assertEquals(1, plans.size)
        assertEquals(11L, plans[0].taskId)
        val expectedWakeup =
            ZonedDateTime.of(2027, 3, 26, 23, 58, 30, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedWakeup, plans[0].wakeupAtMs)
        assertNull(plans[0].preMidnightHealthAtMs)
    }

    @Test
    fun planRescheduleAlarmsPrefersScheduledRunAtWhenBothFlagsSet() {
        val nowMs = ZonedDateTime.of(2027, 3, 1, 12, 0, 0, 0, zone).toInstant().toEpochMilli()
        val scheduledIso = "2027-03-02T08:00:00Z"
        val task = sampleTask(
            id = 21L,
            status = TaskStatusDomain.PENDING,
            travelDates = listOf("2027-04-10"),
            isMidnightRelease = true,
            scheduledRunAtRfc3339 = scheduledIso,
        )

        val plans = AlarmScheduleCalculator.planRescheduleAlarms(listOf(task), nowEpochMs = nowMs)
        assertEquals(1, plans.size)
        assertEquals(Instant.parse(scheduledIso).toEpochMilli(), plans[0].wakeupAtMs)
        assertNull(plans[0].preMidnightHealthAtMs)
    }

    private fun sampleTask(
        id: Long,
        status: TaskStatusDomain,
        mode: TransportVertical = TransportVertical.RAIL,
        travelDates: List<String> = listOf("2027-04-10"),
        isMidnightRelease: Boolean = false,
        scheduledRunAtRfc3339: String? = null,
    ) = SniperTaskDomain(
        id = id,
        name = "Task #$id",
        mode = mode,
        travelDates = travelDates,
        isMidnightRelease = isMidnightRelease,
        scheduledRunAtRfc3339 = scheduledRunAtRfc3339,
        status = status,
    )
}
