package tm.veloxpass.feature.sniper

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.designsystem.R as DesignR
import tm.veloxpass.core.model.PaymentRecoveryReportDomain
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Settles payments the bank already accepted while nobody was watching.
 *
 * A payment the bank accepted during a killed process is **money already spent**:
 * if we never ask, the ticket is lost and the user pays for nothing. This runner
 * only *asks* — it never charges, never locks or releases a hold.
 *
 * All ordering, the per-sweep cap and the 429 back-off live in Rust
 * (`application::payment_recovery`); this class is just the scheduler.
 */
internal class PaymentRecoveryRunner(
    private val context: Context,
    private val repo: VeloxRepository,
    private val scope: CoroutineScope,
) {
    private val busy = AtomicBoolean(false)

    /** Start the periodic ticker; safe to call once per service start. */
    fun start() {
        scope.launch {
            while (isActive) {
                tick()
                delay(TICK_MS)
            }
        }
    }

    /** Cheap nudge on any service wake-up (no-op while a sweep is running). */
    fun tickNow() {
        scope.launch { sweepOnce() }
    }

    private suspend fun tick() {
        sweepOnce()
    }

    private suspend fun sweepOnce() {
        if (!busy.compareAndSet(false, true)) return
        try {
            // 1) Settle payments the bank already accepted (money already spent).
            repo.sweepUnconfirmedPayments().onSuccess { report ->
                if (report.isNoteworthy) notifyUser(report)
            }
            // 2) Release inventory nobody is going to pay for. Independent of the
            //    payment sweep: it skips `Paying` tasks by construction.
            repo.sweepExpiredHolds()
        } finally {
            busy.set(false)
        }
    }

    private fun notifyUser(report: PaymentRecoveryReportDomain) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val text = if (report.paid > 0) {
            context.getString(DesignR.string.sniper_recovery_paid_fmt, report.paid)
        } else {
            context.getString(DesignR.string.sniper_recovery_expired_fmt, report.expired)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(context.getString(DesignR.string.sniper_recovery_title))
            .setContentText(text)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIF_ID_RECOVERY, notification)
    }

    private companion object {
        /** Recovery is a background duty, not a poll loop: 10 minutes is plenty. */
        const val TICK_MS = 10 * 60 * 1000L
        const val NOTIF_ID_RECOVERY = 9_207
        const val CHANNEL_ALERTS = "velox_alerts_channel"
    }
}
