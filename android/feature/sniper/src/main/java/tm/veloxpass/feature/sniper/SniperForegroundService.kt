package tm.veloxpass.feature.sniper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import tm.veloxpass.core.data.SniperEventBus
import tm.veloxpass.core.data.SniperLiveEvent
import tm.veloxpass.core.data.TaskRunnerEventSink
import tm.veloxpass.core.data.TaskRunnerHostBridge
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.R as DesignR
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.OtpQuickReplyReceiver
import tm.veloxpass.core.security.RedactionHelper
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.StopAlarmReceiver
import tm.veloxpass.core.security.TicketAlarmPlayer
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@AndroidEntryPoint
class SniperForegroundService : Service() {

    @Inject lateinit var repo: VeloxRepository
    @Inject lateinit var vault: SecureVault

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()
    private val wakeLockLock = Any()
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeLockRenewalJob: Job? = null
    private val activeTaskStore by lazy { ActiveSniperTaskStore(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            recoverActiveTasks()
            return START_STICKY
        }
        val action = intent.action ?: return START_NOT_STICKY
        if (action == ACTION_RECOVER_TASKS) {
            recoverActiveTasks()
            return START_STICKY
        }
        val taskId = intent.getLongExtra(EXTRA_TASK_ID, -1L)
        if (taskId <= 0L) {
            return if (activeJobs.isEmpty()) START_NOT_STICKY else START_STICKY
        }

        when (action) {
            ACTION_START_TASK -> startTask(taskId, resumeLocked = false)
            ACTION_RESUME_PAYMENT -> startTask(taskId, resumeLocked = true)
            ACTION_STOP_TASK -> stopTask(taskId)
        }
        return if (action == ACTION_STOP_TASK && activeJobs.isEmpty()) {
            START_NOT_STICKY
        } else {
            START_STICKY
        }
    }

    private fun startTask(taskId: Long, resumeLocked: Boolean) {
        if (activeJobs[taskId]?.isActive == true) return
        activeTaskStore.markActive(taskId, resumeLocked)
        startForeground(NOTIF_ID_SERVICE, buildOngoingNotification(activeJobs.size + 1))
        ensureWakeLockAndRenewal()
        SniperEventBus.setRunning(taskId, true)

        val job = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                val host = buildCheckoutHost()
                val sink = buildEventSink()
                val res = if (resumeLocked) {
                    repo.resumeLockedPayment(taskId, host, sink)
                } else {
                    repo.runTask(taskId, host, sink)
                }
                res.onFailure { err ->
                    SniperEventBus.emit(
                        SniperLiveEvent.LogAdded(taskId, classifyFfiError(err).toUiToken()),
                    )
                }
            } finally {
                activeJobs.remove(taskId)
                activeTaskStore.markInactive(taskId)
                SniperEventBus.setRunning(taskId, false)
                SniperEventBus.setAwaitingOtp(null)
                OtpCaptureBus.cancelTaskWaiter(taskId)
                if (activeJobs.isEmpty()) {
                    stopServiceCleanly()
                } else {
                    updateOngoingNotification()
                }
            }
        }
        activeJobs[taskId] = job
        updateOngoingNotification()
        job.start()
    }

    private fun recoverActiveTasks() {
        val persisted = activeTaskStore.list()
        if (persisted.isEmpty()) {
            if (activeJobs.isEmpty()) {
                stopSelf()
            }
            return
        }
        startForeground(NOTIF_ID_SERVICE, buildOngoingNotification(persisted.size))
        ensureWakeLockAndRenewal()

        serviceScope.launch {
            try {
                repo.initEngineAsync()
                val tasks = repo.listTasks().getOrNull() ?: return@launch
                val toRecover = SniperServiceRecoveryPlanner.planRecoveries(persisted, tasks)
                activeTaskStore.replaceAll(toRecover)
                for (entry in toRecover) {
                    startTask(entry.taskId, entry.resumeLocked)
                }
            } finally {
                if (activeJobs.isEmpty()) {
                    stopServiceCleanly()
                }
            }
        }
    }

    private fun stopTask(taskId: Long) {
        serviceScope.launch {
            repo.signalCancelTask(taskId)
            repo.cancelTask(taskId)
            OtpCaptureBus.cancelTaskWaiter(taskId)
            activeTaskStore.markInactive(taskId)
            activeJobs.remove(taskId)?.cancel()
            SniperEventBus.setRunning(taskId, false)
            if (activeJobs.isEmpty()) {
                stopServiceCleanly()
            } else {
                updateOngoingNotification()
            }
        }
    }

    private fun stopServiceCleanly() {
        releaseWakeLockAndStopRenewal()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateOngoingNotification() {
        val count = activeJobs.size
        if (count <= 0) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.notify(NOTIF_ID_SERVICE, buildOngoingNotification(count))
    }

    private fun buildCheckoutHost(): TaskRunnerHostBridge = object : TaskRunnerHostBridge {
        override fun loadCard(cardProfileId: String): SavedCardProfile {
            return vault.getCardById(cardProfileId)
                ?: throw IllegalStateException("Card '$cardProfileId' not found in SecureVault")
        }

        override fun awaitBankOtp(
            taskId: Long,
            bank: VaultBankKind,
            maskedPhone: String?,
            timeoutSec: Long,
        ): String {
            SniperEventBus.setAwaitingOtp(taskId)
            notifyOtpQuickReply(taskId, bank, maskedPhone)
            val code = runBlocking {
                OtpCaptureBus.awaitBankOtp(taskId, bank, timeoutSec * 1000L)
            }
            SniperEventBus.setAwaitingOtp(null)
            return code ?: throw IllegalStateException("Bank 3DS OTP timed out")
        }

        override fun attemptAutoRelogin(taskId: Long, language: AppLanguage): Boolean {
            return runBlocking {
                val task = repo.getTask(taskId).getOrNull() ?: return@runBlocking false
                if (task.mode != TransportVertical.AIR) {
                    return@runBlocking false
                }
                val phone = vault.getAirPhone()
                val password = vault.getAirPassword()
                if (phone.isBlank() || password.isBlank()) return@runBlocking false
                repo.verifyLogin(TransportVertical.AIR, phone, password).isSuccess
            }
        }
    }

    private fun buildEventSink(): TaskRunnerEventSink = object : TaskRunnerEventSink {
        override fun onLog(taskId: Long, message: String) {
            SniperEventBus.emit(SniperLiveEvent.LogAdded(taskId, RedactionHelper.redact(message)))
        }

        override fun onStatusChanged(taskId: Long, status: TaskStatusDomain) {
            SniperEventBus.emit(SniperLiveEvent.StatusChanged(taskId, status))
            if (status == TaskStatusDomain.COMPLETED) {
                TicketAlarmPlayer.startAlarm(this@SniperForegroundService, vault, isPurchase = true)
                notifyUrgent(
                    getString(DesignR.string.notif_ticket_purchased_title),
                    getString(DesignR.string.notif_ticket_purchased_body_fmt, taskId),
                )
            }
        }

        override fun onBookingLocked(taskId: Long, hold: BookingHoldDomain) {
            SniperEventBus.emit(SniperLiveEvent.BookingLocked(taskId, hold))
            TicketAlarmPlayer.startAlarm(this@SniperForegroundService, vault, isPurchase = false)
            notifyUrgent(
                "VeloxPass · #${hold.summary.serviceNumber}",
                "${hold.summary.origin} → ${hold.summary.destination} (${hold.summary.unitLabel})",
            )
        }

        override fun onAcsFallback(taskId: Long, bank: VaultBankKind, actionUrl: String) {
            SniperEventBus.emit(SniperLiveEvent.AcsFallback(taskId, bank, actionUrl))
        }
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE,
                getString(DesignR.string.notif_channel_sniper),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERTS,
                getString(DesignR.string.notif_channel_alerts),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    private fun buildOngoingNotification(count: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setContentTitle(getString(DesignR.string.notif_sniper_title))
            .setContentText(getString(DesignR.string.notif_sniper_active_fmt, count))
            .setOngoing(true)
            .build()

    private fun notifyUrgent(title: String, body: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val channelId = resolveAlertChannelId(nm)
        val stopIntent = Intent(this, StopAlarmReceiver::class.java).apply {
            action = TicketAlarmPlayer.ACTION_STOP_ALARM
        }
        val stopPi = PendingIntent.getBroadcast(
            this,
            9001,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(android.R.drawable.ic_media_pause, getString(DesignR.string.notif_stop_siren), stopPi)
            .setAutoCancel(true)
            .build()
        nm.notify(System.currentTimeMillis().toInt(), notif)
    }

    private fun resolveAlertChannelId(nm: NotificationManager): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return CHANNEL_ALERTS
        val customUriStr = vault.getCustomAlarmUri()
        if (vault.getAlarmPreset() != AlarmSoundPreset.CUSTOM || customUriStr.isNullOrBlank()) {
            return CHANNEL_ALERTS
        }
        val customId = "${CHANNEL_ALERTS}_custom_${customUriStr.hashCode().toUInt()}"
        if (nm.getNotificationChannel(customId) == null) {
            val uri = runCatching { Uri.parse(customUriStr) }.getOrNull() ?: return CHANNEL_ALERTS
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val ch = NotificationChannel(
                customId,
                "${getString(DesignR.string.notif_channel_alerts)} (Custom)",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                setSound(uri, attrs)
                enableVibration(vault.isAlarmVibrateEnabled())
            }
            nm.createNotificationChannel(ch)
        }
        return customId
    }

    private fun notifyOtpQuickReply(taskId: Long, bank: VaultBankKind, maskedPhone: String?) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        val remoteInput = RemoteInput.Builder(OtpQuickReplyReceiver.KEY_OTP_INPUT)
            .setLabel(getString(DesignR.string.notif_otp_label))
            .build()
        val replyIntent = Intent(this, OtpQuickReplyReceiver::class.java).apply {
            action = OtpQuickReplyReceiver.ACTION_QUICK_OTP
            putExtra(OtpQuickReplyReceiver.EXTRA_TASK_ID, taskId)
        }
        val replyPi = PendingIntent.getBroadcast(
            this,
            (taskId + 8000L).toInt(),
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val action = NotificationCompat.Action.Builder(
            android.R.drawable.ic_dialog_email,
            getString(DesignR.string.notif_otp_action),
            replyPi,
        ).addRemoteInput(remoteInput).build()

        val notif = NotificationCompat.Builder(this, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(getString(DesignR.string.notif_otp_title_fmt, bank.name))
            .setContentText(
                maskedPhone?.let { getString(DesignR.string.notif_otp_sent_fmt, it) }
                    ?: getString(DesignR.string.notif_otp_enter_prompt),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(action)
            .setAutoCancel(true)
            .build()
        nm.notify((taskId + 9100L).toInt(), notif)
    }

    private fun ensureWakeLockAndRenewal() {
        synchronized(wakeLockLock) {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = wakeLock ?: pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "veloxpass:sniper")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
            if (!wl.isHeld) {
                runCatching { wl.acquire(WAKE_LOCK_TIMEOUT_MS) }
            }
            if (wakeLockRenewalJob?.isActive != true) {
                wakeLockRenewalJob = serviceScope.launch {
                    while (isActive && activeJobs.isNotEmpty()) {
                        delay(WAKE_LOCK_RENEW_INTERVAL_MS)
                        if (!isActive || activeJobs.isEmpty()) break
                        synchronized(wakeLockLock) {
                            if (activeJobs.isNotEmpty()) {
                                runCatching { wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun releaseWakeLockAndStopRenewal() {
        synchronized(wakeLockLock) {
            wakeLockRenewalJob?.cancel()
            wakeLockRenewalJob = null
            if (wakeLock?.isHeld == true) {
                runCatching { wakeLock?.release() }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseWakeLockAndStopRenewal()
        serviceScope.cancel()
    }

    companion object {
        const val ACTION_START_TASK = "tm.veloxpass.ACTION_START_TASK"
        const val ACTION_RESUME_PAYMENT = "tm.veloxpass.ACTION_RESUME_PAYMENT"
        const val ACTION_STOP_TASK = "tm.veloxpass.ACTION_STOP_TASK"
        const val ACTION_RECOVER_TASKS = "tm.veloxpass.ACTION_RECOVER_TASKS"
        const val EXTRA_TASK_ID = "task_id"
        private const val NOTIF_ID_SERVICE = 4101
        private const val CHANNEL_SERVICE = "velox_sniper_channel"
        private const val CHANNEL_ALERTS = "velox_alerts_channel"
        private const val WAKE_LOCK_TIMEOUT_MS = 10 * 60_000L
        private const val WAKE_LOCK_RENEW_INTERVAL_MS = 8 * 60_000L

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
