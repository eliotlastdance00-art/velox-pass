package tm.veloxpass.core.security

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class OtpNotificationListenerService : NotificationListenerService() {

    @Inject
    lateinit var settings: SettingsStore

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (!OtpCaptureBus.hasActiveWindow()) return
        if (!settings.isAutoOtpEnabled()) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val body = listOf(title, text, bigText).filter { it.isNotBlank() }.joinToString(" ")
        if (body.isNotBlank()) {
            OtpCaptureBus.onIncomingMessage(sbn.packageName, body)
        }
    }
}
