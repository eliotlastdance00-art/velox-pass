package tm.veloxpass.core.data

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

interface TaskRunnerHostBridge {
    fun loadCard(cardProfileId: String): SavedCardProfile
    fun awaitBankOtp(taskId: Long, bank: VaultBankKind, maskedPhone: String?, timeoutSec: Long): String
    fun attemptAutoRelogin(taskId: Long, language: AppLanguage): Boolean
}

interface TaskRunnerEventSink {
    fun onLog(taskId: Long, message: String)
    fun onStatusChanged(taskId: Long, status: TaskStatusDomain)
    fun onBookingLocked(taskId: Long, hold: BookingHoldDomain)
    fun onAcsFallback(taskId: Long, bank: VaultBankKind, actionUrl: String)
}

internal fun TaskRunnerHostBridge.toFfi(): FfiCheckoutHost = object : FfiCheckoutHost {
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
        return runCatching {
            this@toFfi.awaitBankOtp(taskId, bank.toVault(), maskedPhone, timeoutSec.toLong())
        }.getOrElse { err ->
            throw FfiException.PaymentException(err.message ?: "Bank 3DS OTP timed out")
        }
    }

    override fun attemptAutoRelogin(taskId: Long, locale: FfiLocale): Boolean {
        return runCatching {
            this@toFfi.attemptAutoRelogin(taskId, locale.toDomain())
        }.getOrDefault(false)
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
