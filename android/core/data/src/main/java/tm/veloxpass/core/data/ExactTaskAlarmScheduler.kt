package tm.veloxpass.core.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ExactTaskAlarmScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val ashgabatZone = ZoneId.of("Asia/Ashgabat")

    fun releaseLeadDays(mode: TransportVertical): Long = when (mode) {
        TransportVertical.RAIL -> 14L
        TransportVertical.AIR -> 30L
    }

    fun computeMidnightReleaseEpochMs(
        mode: TransportVertical,
        travelDateIso: String,
        windowLeadSeconds: Long,
    ): Long? {
        val travelDate = runCatching { LocalDate.parse(travelDateIso.trim()) }.getOrNull() ?: return null
        val releaseDate = travelDate.minusDays(releaseLeadDays(mode))
        val midnightMs = releaseDate.atStartOfDay(ashgabatZone).toInstant().toEpochMilli()
        val triggerMs = midnightMs - (windowLeadSeconds.coerceIn(5L, 600L) * 1000L)
        return triggerMs.takeIf { it > System.currentTimeMillis() - 60_000L }
    }

    fun computeScheduledAtEpochMs(runAtRfc3339: String): Long? {
        val epochMs = runCatching { Instant.parse(runAtRfc3339.trim()).toEpochMilli() }.getOrNull()
            ?: return null
        return epochMs.takeIf { it > System.currentTimeMillis() - 30_000L }
    }

    fun computePreMidnightTimeEpochMs(
        mode: TransportVertical,
        travelDateIso: String,
        hour: Int,
        minute: Int,
    ): Long? {
        val travelDate = runCatching { LocalDate.parse(travelDateIso.trim()) }.getOrNull() ?: return null
        val releaseDate = travelDate.minusDays(releaseLeadDays(mode))
        val prevDay = releaseDate.minusDays(1L)
        val dt = ZonedDateTime.of(prevDay, LocalTime.of(hour, minute), ashgabatZone)
        val ms = dt.toInstant().toEpochMilli()
        return ms.takeIf { it > System.currentTimeMillis() + 10_000L }
    }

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
}
