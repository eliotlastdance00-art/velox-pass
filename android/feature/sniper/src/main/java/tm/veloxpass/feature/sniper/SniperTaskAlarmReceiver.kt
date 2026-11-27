package tm.veloxpass.feature.sniper

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TransportVertical
import javax.inject.Inject

@AndroidEntryPoint
class SniperTaskAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var repo: VeloxRepository
    @Inject lateinit var alarmScheduler: ExactTaskAlarmScheduler

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            ACTION_MIDNIGHT_WAKEUP -> {
                val taskId = intent.getLongExtra(SniperForegroundService.EXTRA_TASK_ID, -1L)
                if (taskId > 0L) {
                    SniperForegroundService.startTask(context, taskId)
                }
            }
            ACTION_PRE_MIDNIGHT_HEALTH -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        repo.initEngineAsync()
                        val alive = repo.checkSession(TransportVertical.RAIL)
                        if (!alive) {
                            notifyHealthWarning(context)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        repo.initEngineAsync()
                        val tasks = repo.listTasks().getOrDefault(emptyList())
                        tasks.filter { it.status == TaskStatusDomain.PENDING }.forEach { task ->
                            val firstDate = task.travelDates.firstOrNull()
                            val wakeupMs = when {
                                !task.scheduledRunAtRfc3339.isNullOrBlank() ->
                                    alarmScheduler.computeScheduledAtEpochMs(task.scheduledRunAtRfc3339.orEmpty())
                                task.isMidnightRelease && firstDate != null ->
                                    alarmScheduler.computeMidnightReleaseEpochMs(
                                        mode = task.mode,
                                        travelDateIso = firstDate,
                                        windowLeadSeconds = task.midnightWindowSec,
                                    )
                                else -> null
                            } ?: return@forEach

                            alarmScheduler.scheduleExactWakeup(
                                taskId = task.id,
                                triggerAtMs = wakeupMs,
                                receiverClass = SniperTaskAlarmReceiver::class.java,
                                action = ACTION_MIDNIGHT_WAKEUP,
                                extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                            )
                            if (task.isMidnightRelease && firstDate != null) {
                                alarmScheduler.computePreMidnightTimeEpochMs(task.mode, firstDate, 23, 30)
                                    ?.let { healthMs ->
                                        alarmScheduler.scheduleExactWakeup(
                                            taskId = task.id,
                                            triggerAtMs = healthMs,
                                            receiverClass = SniperTaskAlarmReceiver::class.java,
                                            action = ACTION_PRE_MIDNIGHT_HEALTH,
                                            extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                                            requestCodeOffset = HEALTH_OFFSET,
                                        )
                                    }
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun notifyHealthWarning(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_HEALTH, "Pre-Midnight Readiness", NotificationManager.IMPORTANCE_HIGH),
            )
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_HEALTH)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("00:00 TMT Sniper Alert")
            .setContentText("Rail session is offline — open VeloxPass and sign in before midnight release.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(HEALTH_NOTIF_ID, notif)
    }

    companion object {
        const val ACTION_MIDNIGHT_WAKEUP = "tm.veloxpass.ACTION_MIDNIGHT_WAKEUP"
        const val ACTION_PRE_MIDNIGHT_HEALTH = "tm.veloxpass.ACTION_PRE_MIDNIGHT_HEALTH"
        const val HEALTH_OFFSET = 50_000
        private const val HEALTH_NOTIF_ID = 4199
        private const val CHANNEL_HEALTH = "velox_alerts_channel"
    }
}
