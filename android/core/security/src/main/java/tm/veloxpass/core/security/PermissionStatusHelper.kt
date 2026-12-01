package tm.veloxpass.core.security

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class ReadinessStatus(
    val notificationsGranted: Boolean,
    val exactAlarmsAllowed: Boolean,
    val batteryUnrestricted: Boolean,
    val receiveSmsGranted: Boolean,
    val notifListenerEnabled: Boolean,
) {
    val allCoreReady: Boolean
        get() = notificationsGranted && exactAlarmsAllowed && batteryUnrestricted

    val allReady: Boolean
        get() = allCoreReady && receiveSmsGranted && notifListenerEnabled

    val grantedCount: Int
        get() = listOf(
            notificationsGranted,
            exactAlarmsAllowed,
            batteryUnrestricted,
            receiveSmsGranted,
            notifListenerEnabled,
        ).count { it }
}

object PermissionStatusHelper {
    fun evaluate(context: Context): ReadinessStatus {
        val systemNotifEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED && systemNotifEnabled
        } else {
            systemNotifEnabled
        }

        val exactOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)
                ?.canScheduleExactAlarms() ?: false
        } else {
            true
        }

        val batteryOk = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.isIgnoringBatteryOptimizations(context.packageName) ?: true

        val smsOk = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECEIVE_SMS,
        ) == PackageManager.PERMISSION_GRANTED

        val enabledPackages = NotificationManagerCompat.getEnabledListenerPackages(context)
        val enabledListeners = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners",
        ).orEmpty()
        val expected = ComponentName(context, OtpNotificationListenerService::class.java)
            .flattenToString()
        val listenerOk = enabledPackages.contains(context.packageName) ||
            enabledListeners.contains(expected, ignoreCase = true) ||
            enabledListeners.contains(OtpNotificationListenerService::class.java.simpleName)

        return ReadinessStatus(
            notificationsGranted = notifOk,
            exactAlarmsAllowed = exactOk,
            batteryUnrestricted = batteryOk,
            receiveSmsGranted = smsOk,
            notifListenerEnabled = listenerOk,
        )
    }

    fun shouldOpenSettingsForPermission(context: Context, permission: String): Boolean {
        val activity = context.findActivity() ?: return true
        return !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
    }

    fun notificationSettingsIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            if (intent.resolveActivity(context.packageManager) != null) {
                return intent
            }
        }
        return appDetailsIntent(context)
    }

    fun batteryOptimizationIntent(context: Context): Intent {
        val reqIntent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        if (reqIntent.resolveActivity(context.packageManager) != null) {
            return reqIntent
        }
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun exactAlarmIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                return intent
            }
        }
        return appDetailsIntent(context)
    }

    fun notificationListenerIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }

    fun openBatteryOptimizationSettings(context: Context) {
        val reqIntent = batteryOptimizationIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallbackIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(reqIntent) }
            .onFailure { runCatching { context.startActivity(fallbackIntent) } }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val intent = exactAlarmIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun openNotificationListenerSettings(context: Context) {
        val intent = notificationListenerIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAppDetailsSettings(context: Context) {
        val intent = appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
