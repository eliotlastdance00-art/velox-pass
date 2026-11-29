package tm.veloxpass.feature.sniper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TransportVertical

class SniperServiceRecoveryPlannerTest {

    private fun sampleTask(
        id: Long,
        status: TaskStatusDomain,
        policy: PaymentPolicyKind = PaymentPolicyKind.RESERVE_ONLY,
    ): SniperTaskDomain = SniperTaskDomain(
        id = id,
        name = "Task #$id",
        mode = TransportVertical.RAIL,
        travelDates = listOf("2026-12-01"),
        paymentPolicyMode = policy,
        status = status,
    )

    @Test
    fun encodeDecodeRoundTripsAndDeduplicates() {
        val decoded = SniperServiceRecoveryPlanner.decodeEntries(
            setOf("10:0", "11:1", "10:1", "invalid", "0:0", "-3:1"),
        )
        assertEquals(
            setOf(
                ActiveTaskEntry(10L, resumeLocked = true),
                ActiveTaskEntry(11L, resumeLocked = true),
            ),
            decoded.toSet(),
        )

        val encoded = SniperServiceRecoveryPlanner.encodeEntries(
            listOf(ActiveTaskEntry(10L, false), ActiveTaskEntry(11L, true), ActiveTaskEntry(-1L, false)),
        )
        assertEquals(setOf("10:0", "11:1"), encoded)
    }

    @Test
    fun planRecoveriesRestoresMultipleActiveTasksWithoutDuplicatingHolds() {
        val persisted = listOf(
            ActiveTaskEntry(1L, resumeLocked = false),
            ActiveTaskEntry(2L, resumeLocked = false),
            ActiveTaskEntry(3L, resumeLocked = true),
            ActiveTaskEntry(4L, resumeLocked = false),
            ActiveTaskEntry(5L, resumeLocked = false),
            ActiveTaskEntry(6L, resumeLocked = false),
            ActiveTaskEntry(99L, resumeLocked = false),
        )
        val tasks = listOf(
            // #1 & #2 were RUNNING before OS kill and recovered to PENDING by SQLite init
            sampleTask(1L, TaskStatusDomain.PENDING),
            sampleTask(2L, TaskStatusDomain.PENDING),
            // #3 was locked and awaiting payment resume
            sampleTask(3L, TaskStatusDomain.BOOKING_LOCKED, PaymentPolicyKind.AUTO_PAY),
            // #4 already locked a hold in ReserveOnly mode -> must NOT restart or double-hold
            sampleTask(4L, TaskStatusDomain.BOOKING_LOCKED, PaymentPolicyKind.RESERVE_ONLY),
            // #5 finished or failed -> must be pruned
            sampleTask(5L, TaskStatusDomain.COMPLETED),
            sampleTask(6L, TaskStatusDomain.FAILED),
            // #7 is a future midnight PENDING task that was never started -> not in persisted list
            sampleTask(7L, TaskStatusDomain.PENDING),
        )

        val recoveries = SniperServiceRecoveryPlanner.planRecoveries(persisted, tasks)
        assertEquals(
            listOf(
                ActiveTaskEntry(1L, resumeLocked = false),
                ActiveTaskEntry(2L, resumeLocked = false),
                ActiveTaskEntry(3L, resumeLocked = true),
            ),
            recoveries,
        )
    }

    @Test
    fun planRecoveriesReturnsEmptyWhenNoMatchingTasks() {
        val recoveries = SniperServiceRecoveryPlanner.planRecoveries(
            listOf(ActiveTaskEntry(1L, false)),
            listOf(sampleTask(1L, TaskStatusDomain.CANCELLED)),
        )
        assertTrue(recoveries.isEmpty())
    }
}
