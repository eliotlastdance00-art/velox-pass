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
import tm.veloxpass.core.data.AlarmScheduleCalculator
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.designsystem.R as DesignR
import tm.veloxpass.core.model.TransportVertical
import javax.inject.Inject

@AndroidEntryPoint
class SniperTaskAlarmReceiver : BroadcastReceiver() {

    @Inject lateinit var repo: VeloxRepository
    @Inject lateinit var alarmScheduler: ExactTaskAlarmScheduler

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when {
            action == ACTION_MIDNIGHT_WAKEUP -> {
                val taskId = intent.getLongExtra(SniperForegroundService.EXTRA_TASK_ID, -1L)
                if (taskId > 0L) {
                    SniperForegroundService.startTask(context, taskId)
                }
            }
            action == ACTION_PRE_MIDNIGHT_HEALTH -> {
                val taskId = intent.getLongExtra(SniperForegroundService.EXTRA_TASK_ID, -1L)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching {
                            repo.initEngineAsync()
                            val mode = if (taskId > 0L) {
                                repo.getTask(taskId).getOrNull()?.mode ?: TransportVertical.RAIL
                            } else {
                                TransportVertical.RAIL
                            }
                            val alive = repo.checkSession(mode)
                            if (!alive) {
                                notifyHealthWarning(context, mode)
                            }
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            AlarmScheduleCalculator.isRescheduleAction(action) -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        runCatching {
                            repo.initEngineAsync()
                            val tasks = repo.listTasks().getOrDefault(emptyList())
                            alarmScheduler.reschedulePendingTasks(
                                tasks = tasks,
                                receiverClass = SniperTaskAlarmReceiver::class.java,
                                wakeupAction = ACTION_MIDNIGHT_WAKEUP,
                                preMidnightHealthAction = ACTION_PRE_MIDNIGHT_HEALTH,
                                extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                                healthRequestCodeOffset = HEALTH_OFFSET,
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    private fun notifyHealthWarning(context: Context, mode: TransportVertical) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_HEALTH,
                    context.getString(DesignR.string.notif_channel_health),
                    NotificationManager.IMPORTANCE_HIGH,
                ),
            )
        }
        val bodyRes = if (mode == TransportVertical.RAIL) {
            DesignR.string.notif_midnight_health_rail_body
        } else {
            DesignR.string.notif_midnight_health_air_body
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_HEALTH)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle(context.getString(DesignR.string.notif_midnight_health_title))
            .setContentText(context.getString(bodyRes))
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
