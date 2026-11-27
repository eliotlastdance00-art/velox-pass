package tm.veloxpass.core.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput

class OtpQuickReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val safeIntent = intent ?: return
        val taskId = safeIntent.getLongExtra(EXTRA_TASK_ID, -1L)
        val results = RemoteInput.getResultsFromIntent(safeIntent)
        val raw = results?.getCharSequence(KEY_OTP_INPUT)?.toString()?.trim().orEmpty()
        val digits = raw.filter { it.isDigit() }
        if (digits.length in 4..8) {
            if (taskId > 0L) {
                OtpCaptureBus.submitManualOtpForTask(taskId, digits)
            } else {
                OtpCaptureBus.submitManualOtp(digits)
            }
        }
    }

    companion object {
        const val ACTION_QUICK_OTP = "tm.veloxpass.action.QUICK_OTP"
        const val KEY_OTP_INPUT = "key_otp_input"
        const val EXTRA_TASK_ID = "extra_task_id"
    }
}
