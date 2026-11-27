package tm.veloxpass.feature.sniper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class SniperTaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_MIDNIGHT_WAKEUP) return
        val taskId = intent.getLongExtra(SniperForegroundService.EXTRA_TASK_ID, -1L)
        if (taskId > 0L) {
            SniperForegroundService.startTask(context, taskId)
        }
    }

    companion object {
        const val ACTION_MIDNIGHT_WAKEUP = "tm.veloxpass.ACTION_MIDNIGHT_WAKEUP"
    }
}
