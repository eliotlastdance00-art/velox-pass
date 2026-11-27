package tm.veloxpass.feature.sniper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.model.TaskStatusDomain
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
            Intent.ACTION_BOOT_COMPLETED -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        repo.initEngineAsync()
                        val tasks = repo.listTasks().getOrDefault(emptyList())
                        tasks.filter { it.status == TaskStatusDomain.PENDING }.forEach { task ->
                            val firstDate = task.travelDates.firstOrNull() ?: return@forEach
                            val wakeupMs = alarmScheduler.computeMidnightReleaseEpochMs(
                                mode = task.mode,
                                travelDateIso = firstDate,
                                windowLeadSeconds = 120L,
                            ) ?: return@forEach
                            alarmScheduler.scheduleExactWakeup(
                                taskId = task.id,
                                triggerAtMs = wakeupMs,
                                receiverClass = SniperTaskAlarmReceiver::class.java,
                                action = ACTION_MIDNIGHT_WAKEUP,
                                extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                            )
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_MIDNIGHT_WAKEUP = "tm.veloxpass.ACTION_MIDNIGHT_WAKEUP"
    }
}
