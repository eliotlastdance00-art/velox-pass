package tm.veloxpass.core.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class SmsBroadcastReceiver : BroadcastReceiver() {

    @Inject
    lateinit var settings: SettingsStore

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!OtpCaptureBus.hasActiveWindow()) return
        if (!settings.isAutoOtpEnabled()) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = messages.firstOrNull()?.displayOriginatingAddress
        val body = messages.joinToString(" ") { it.messageBody.orEmpty() }
        if (body.isNotBlank()) {
            OtpCaptureBus.onIncomingMessage(sender, body)
        }
    }
}
