package tm.veloxpass.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.VaultBankKind
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiCardCredentials
import uniffi.velox_app_ffi.FfiCheckoutHost
import uniffi.velox_app_ffi.FfiException
import uniffi.velox_app_ffi.FfiLocale
import uniffi.velox_app_ffi.FfiLogLevel
import uniffi.velox_app_ffi.FfiTaskEventListener
import uniffi.velox_app_ffi.FfiTaskStatus
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

interface TaskRunnerHostBridge {
    fun loadCard(cardProfileId: String): SavedCardProfile
    suspend fun awaitBankOtp(
        taskId: Long,
        bank: VaultBankKind,
        maskedPhone: String?,
        timeoutSec: Long,
    ): String

    suspend fun attemptAutoRelogin(taskId: Long, language: AppLanguage): Boolean
}

interface TaskRunnerEventSink {
    fun onLog(taskId: Long, message: String)
    fun onStatusChanged(taskId: Long, status: TaskStatusDomain)
    fun onBookingLocked(taskId: Long, hold: BookingHoldDomain)
    fun onAcsFallback(taskId: Long, bank: VaultBankKind, actionUrl: String)
}

internal fun TaskRunnerHostBridge.toFfi(scope: CoroutineScope): FfiCheckoutHost = object : FfiCheckoutHost {
    override fun loadCard(cardProfileId: String): FfiCardCredentials {
        return runCatching { this@toFfi.loadCard(cardProfileId).toFfiCredentials() }
            .getOrElse { err ->
                throw FfiException.InvalidForm(err.message ?: "Card '$cardProfileId' unavailable")
            }
    }

    override fun awaitBankOtp(
        taskId: Long,
        bank: FfiBankKind,
        maskedPhone: String?,
        timeoutSec: ULong,
    ): String {
        val future = CompletableFuture<String>()
        val job = scope.launch(Dispatchers.IO) {
            try {
                future.complete(
                    this@toFfi.awaitBankOtp(taskId, bank.toVault(), maskedPhone, timeoutSec.toLong()),
                )
            } catch (ce: CancellationException) {
                future.cancel(true)
                throw ce
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return runCatching {
            val waitSec = (timeoutSec.toLong() + 5L).coerceAtLeast(10L)
            future.get(waitSec, TimeUnit.SECONDS)
        }.getOrElse { err ->
            job.cancel()
            val cause = err.cause ?: err
            throw FfiException.PaymentException(cause.message ?: "Bank 3DS OTP timed out")
        }
    }

    override fun attemptAutoRelogin(taskId: Long, locale: FfiLocale): Boolean {
        val future = CompletableFuture<Boolean>()
        val job = scope.launch(Dispatchers.IO) {
            try {
                future.complete(this@toFfi.attemptAutoRelogin(taskId, locale.toDomain()))
            } catch (ce: CancellationException) {
                future.cancel(true)
                throw ce
            } catch (_: Throwable) {
                future.complete(false)
            }
        }
        return runCatching {
            future.get(30L, TimeUnit.SECONDS)
        }.getOrElse {
            job.cancel()
            false
        }
    }
}

internal fun TaskRunnerEventSink.toFfi(): FfiTaskEventListener = object : FfiTaskEventListener {
    override fun onLog(taskId: Long, level: FfiLogLevel, message: String) {
        this@toFfi.onLog(taskId, message)
    }

    override fun onStatusChanged(taskId: Long, status: FfiTaskStatus) {
        this@toFfi.onStatusChanged(taskId, status.toDomain())
    }

    override fun onBookingLocked(taskId: Long, hold: FfiBookingHold) {
        this@toFfi.onBookingLocked(taskId, hold.toDomain())
    }

    override fun onAcsFallback(taskId: Long, bank: FfiBankKind, actionUrl: String) {
        this@toFfi.onAcsFallback(taskId, bank.toVault(), actionUrl)
    }
}
