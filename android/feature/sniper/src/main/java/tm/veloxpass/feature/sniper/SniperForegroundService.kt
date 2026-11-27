package tm.veloxpass.feature.sniper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.toFfiCredentials
import tm.veloxpass.core.data.toVault
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiCardCredentials
import uniffi.velox_app_ffi.FfiCheckoutHost
import uniffi.velox_app_ffi.FfiException
import uniffi.velox_app_ffi.FfiLocale
import uniffi.velox_app_ffi.FfiLogLevel
import uniffi.velox_app_ffi.FfiTaskEventListener
import uniffi.velox_app_ffi.FfiTaskStatus
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@AndroidEntryPoint
class SniperForegroundService : Service() {

    @Inject lateinit var repo: VeloxRepository
    @Inject lateinit var vault: SecureVault

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: return START_NOT_STICKY
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        if (taskId <= 0L) return START_NOT_STICKY

        when (action) {
            ACTION_START_TASK -> startTask(taskId)
            ACTION_STOP_TASK -> stopTask(taskId)
        }
        return START_REDELIVER_INTENT
    }

    private fun startTask(taskId: Long) {
        if (activeJobs[taskId]?.isActive == true) return
        startForeground(NOTIF_ID_SERVICE, buildOngoingNotification(activeJobs.size + 1))
        acquireWakeLock()
        SniperEventBus.setRunning(taskId, true)

        val job = serviceScope.launch {
            try {
                val host = buildCheckoutHost()
                val listener = buildListener()
                repo.runTask(taskId, host, listener)
                    .onFailure { err ->
                        SniperEventBus.emit(
                            SniperLiveEvent.LogAdded(taskId, err.message ?: "Task failed"),
                        )
                    }
            } finally {
                activeJobs.remove(taskId)
                SniperEventBus.setRunning(taskId, false)
                SniperEventBus.setAwaitingOtp(null)
                OtpCaptureBus.cancelTaskWaiter(taskId)
                if (activeJobs.isEmpty()) {
                    releaseWakeLock()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        activeJobs[taskId] = job
    }

    private fun stopTask(taskId: Long) {
        serviceScope.launch {
            repo.signalCancelTask(taskId)
            repo.cancelTask(taskId)
            OtpCaptureBus.cancelTaskWaiter(taskId)
            activeJobs.remove(taskId)?.cancel()
            SniperEventBus.setRunning(taskId, false)
            if (activeJobs.isEmpty()) {
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun buildCheckoutHost(): FfiCheckoutHost = object : FfiCheckoutHost {
        override fun loadCard(cardProfileId: String): FfiCardCredentials {
            val card = vault.getCardById(cardProfileId)
                ?: throw FfiException.InvalidForm("Card '$cardProfileId' not found in SecureVault")
            return card.toFfiCredentials()
        }

        override fun awaitBankOtp(
            taskId: Long,
            bank: FfiBankKind,
            maskedPhone: String?,
            timeoutSec: ULong,
        ): String {
            SniperEventBus.setAwaitingOtp(taskId)
            val code = runBlocking {
                OtpCaptureBus.awaitBankOtp(taskId, bank.toVault(), timeoutSec.toLong() * 1000L)
            }
            SniperEventBus.setAwaitingOtp(null)
            return code ?: throw FfiException.PaymentException("Bank 3DS OTP timed out")
        }

        override fun attemptAutoRelogin(taskId: Long, locale: FfiLocale): Boolean {
            val phone = vault.getAirPhone()
            val password = vault.getAirPassword()
            if (phone.isBlank() || password.isBlank()) return false
            return runBlocking {
                repo.verifyLogin(TransportVertical.AIR, phone, password).isSuccess
            }
        }
    }

    private fun buildListener(): FfiTaskEventListener = object : FfiTaskEventListener {
        override fun onLog(taskId: Long, level: FfiLogLevel, message: String) {
            SniperEventBus.emit(SniperLiveEvent.LogAdded(taskId, message))
        }

        override fun onStatusChanged(taskId: Long, status: FfiTaskStatus) {
            SniperEventBus.emit(SniperLiveEvent.StatusChanged(taskId, status))
        }

        override fun onBookingLocked(taskId: Long, hold: FfiBookingHold) {
            SniperEventBus.emit(SniperLiveEvent.BookingLocked(taskId, hold))
            notifyUrgent(
                "VeloxPass · #${hold.summary.serviceNumber}",
                "${hold.summary.origin} → ${hold.summary.destination} (${hold.summary.unitLabel})",
            )
        }

        override fun onAcsFallback(taskId: Long, bank: FfiBankKind, actionUrl: String) {
            SniperEventBus.emit(SniperLiveEvent.AcsFallback(taskId, bank, actionUrl))
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SERVICE, "VeloxPass Sniper", NotificationManager.IMPORTANCE_LOW),
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Booking Alerts", NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun buildOngoingNotification(count: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle("VeloxPass Sniper")
            .setContentText("Active tasks: $count")
            .setOngoing(true)
            .build()

    private fun notifyUrgent(title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify(System.currentTimeMillis().toInt(), notif)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "veloxpass:sniper")
            .apply { acquire(10 * 60_000L) }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) {
            runCatching { wakeLock?.release() }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseWakeLock()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_START_TASK = "tm.veloxpass.ACTION_START_TASK"
        const val ACTION_STOP_TASK = "tm.veloxpass.ACTION_STOP_TASK"
        const val EXTRA_TASK_ID = "task_id"
        private const val NOTIF_ID_SERVICE = 4101
        private const val CHANNEL_SERVICE = "velox_sniper_channel"
        private const val CHANNEL_ALERTS = "velox_alerts_channel"

        fun startTask(context: Context, taskId: Long) {
            val intent = Intent(context, SniperForegroundService::class.java).apply {
                action = ACTION_START_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stopTask(context: Context, taskId: Long) {
            val intent = Intent(context, SniperForegroundService::class.java).apply {
                action = ACTION_STOP_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }
            context.startService(intent)
        }
    }
}
