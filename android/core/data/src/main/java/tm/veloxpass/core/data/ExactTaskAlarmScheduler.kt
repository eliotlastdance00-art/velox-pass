package tm.veloxpass.core.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

/** Pure JVM schedule math shared between [ExactTaskAlarmScheduler] and unit tests. */
object AlarmScheduleCalculator {
    const val PREWARM_LEAD_SECONDS: Long = 90L
    private val ashgabatZone: ZoneId = ZoneId.of("Asia/Ashgabat")

    fun releaseLeadDays(mode: TransportVertical): Long = when (mode) {
        TransportVertical.RAIL -> 14L
        TransportVertical.AIR -> 30L
    }

    fun earliestValidTravelDate(travelDates: List<String>): LocalDate? =
        travelDates.mapNotNull { PassengerRules.normalizeToIsoDate(it)?.let(PassengerRules::parseIsoDate) }
            .minOrNull()

    fun computeMidnightReleaseEpochMs(
        mode: TransportVertical,
        travelDates: List<String>,
        prewarmLeadSeconds: Long = PREWARM_LEAD_SECONDS,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? {
        val earliestTravel = earliestValidTravelDate(travelDates) ?: return null
        val releaseDate = earliestTravel.minusDays(releaseLeadDays(mode))
        val midnightMs = releaseDate.atStartOfDay(ashgabatZone).toInstant().toEpochMilli()
        val leadSec = prewarmLeadSeconds.coerceIn(15L, 300L)
        val triggerMs = midnightMs - (leadSec * 1000L)
        return triggerMs.takeIf { it > nowEpochMs - 60_000L }
    }

    fun computeScheduledAtEpochMs(
        runAtRfc3339: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? {
        val epochMs = runCatching { Instant.parse(runAtRfc3339.trim()).toEpochMilli() }.getOrNull()
            ?: return null
        return epochMs.takeIf { it > nowEpochMs - 30_000L }
    }

    fun computePreMidnightTimeEpochMs(
        mode: TransportVertical,
        travelDates: List<String>,
        hour: Int,
        minute: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? {
        val earliestTravel = earliestValidTravelDate(travelDates) ?: return null
        val releaseDate = earliestTravel.minusDays(releaseLeadDays(mode))
        val prevDay = releaseDate.minusDays(1L)
        val dt = ZonedDateTime.of(prevDay, LocalTime.of(hour, minute), ashgabatZone)
        val ms = dt.toInstant().toEpochMilli()
        return ms.takeIf { it > nowEpochMs + 10_000L }
    }
}

@Singleton
class ExactTaskAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun releaseLeadDays(mode: TransportVertical): Long =
        AlarmScheduleCalculator.releaseLeadDays(mode)

    fun earliestValidTravelDate(travelDates: List<String>): LocalDate? =
        AlarmScheduleCalculator.earliestValidTravelDate(travelDates)

    fun computeMidnightReleaseEpochMs(
        mode: TransportVertical,
        travelDates: List<String>,
        prewarmLeadSeconds: Long = PREWARM_LEAD_SECONDS,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? = AlarmScheduleCalculator.computeMidnightReleaseEpochMs(
        mode = mode,
        travelDates = travelDates,
        prewarmLeadSeconds = prewarmLeadSeconds,
        nowEpochMs = nowEpochMs,
    )

    fun computeMidnightReleaseEpochMs(
        mode: TransportVertical,
        travelDateIso: String,
        prewarmLeadSeconds: Long = PREWARM_LEAD_SECONDS,
    ): Long? = computeMidnightReleaseEpochMs(
        mode = mode,
        travelDates = listOf(travelDateIso),
        prewarmLeadSeconds = prewarmLeadSeconds,
    )

    fun computeScheduledAtEpochMs(
        runAtRfc3339: String,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? = AlarmScheduleCalculator.computeScheduledAtEpochMs(runAtRfc3339, nowEpochMs)

    fun computePreMidnightTimeEpochMs(
        mode: TransportVertical,
        travelDates: List<String>,
        hour: Int,
        minute: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Long? = AlarmScheduleCalculator.computePreMidnightTimeEpochMs(
        mode = mode,
        travelDates = travelDates,
        hour = hour,
        minute = minute,
        nowEpochMs = nowEpochMs,
    )

    fun computePreMidnightTimeEpochMs(
        mode: TransportVertical,
        travelDateIso: String,
        hour: Int,
        minute: Int,
    ): Long? = computePreMidnightTimeEpochMs(
        mode = mode,
        travelDates = listOf(travelDateIso),
        hour = hour,
        minute = minute,
    )

    fun scheduleExactWakeup(
        taskId: Long,
        triggerAtMs: Long,
        receiverClass: Class<*>,
        action: String,
        extraTaskIdKey: String,
        requestCodeOffset: Int = 0,
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, receiverClass).apply {
            this.action = action
            putExtra(extraTaskIdKey, taskId)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            taskId.toInt() + requestCodeOffset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
        if (canExact) {
            val info = AlarmManager.AlarmClockInfo(triggerAtMs, pi)
            runCatching { alarmManager.setAlarmClock(info, pi) }
                .onFailure { alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi) }
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    fun cancelWakeup(
        taskId: Long,
        receiverClass: Class<*>,
        action: String,
        requestCodeOffset: Int = 0,
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val intent = Intent(context, receiverClass).apply { this.action = action }
        val pi = PendingIntent.getBroadcast(
            context,
            taskId.toInt() + requestCodeOffset,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        alarmManager.cancel(pi)
        pi.cancel()
    }

    companion object {
        const val PREWARM_LEAD_SECONDS: Long = AlarmScheduleCalculator.PREWARM_LEAD_SECONDS
    }
}
