package tm.veloxpass.core.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.model.VaultBankKind
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

object OtpCaptureBus {
    private data class Waiter(
        val minDigits: Int,
        val maxDigits: Int,
        val bank: VaultBankKind?,
        val deferred: CompletableDeferred<String>,
    )

    private val loginWaiter = AtomicReference<Waiter?>(null)
    private val bankWaiters = ConcurrentHashMap<Long, Waiter>()

    private val loginKeywords = listOf(
        "railway", "otp", "kod", "code", "parol", "tassyk", "вход", "подтвержд",
    )
    private val bankKeywords = listOf(
        "altyn", "senagat", "halkbank", "3ds", "3d-secure", "otp", "tmt",
        "kod", "code", "password", "parol", "оплат", "код", "пароль", "töleg", "toleg",
    )

    fun hasActiveWindow(): Boolean {
        if (loginWaiter.get()?.deferred?.isActive == true) return true
        return bankWaiters.values.any { it.deferred.isActive }
    }

    suspend fun awaitLoginOtp(timeoutMs: Long = 120_000): String? {
        val deferred = CompletableDeferred<String>()
        val waiter = Waiter(minDigits = 6, maxDigits = 6, bank = null, deferred = deferred)
        loginWaiter.set(waiter)
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            loginWaiter.compareAndSet(waiter, null)
        }
    }

    suspend fun awaitBankOtp(taskId: Long, bank: VaultBankKind, timeoutMs: Long = 120_000): String? {
        val deferred = CompletableDeferred<String>()
        val waiter = Waiter(minDigits = 4, maxDigits = 8, bank = bank, deferred = deferred)
        bankWaiters[taskId] = waiter
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            bankWaiters.remove(taskId, waiter)
        }
    }

    fun cancelTaskWaiter(taskId: Long) {
        bankWaiters.remove(taskId)?.deferred?.cancel()
    }

    fun cancelLoginWaiter() {
        loginWaiter.getAndSet(null)?.deferred?.cancel()
    }

    fun submitManualOtpForTask(taskId: Long, code: String): Boolean {
        val waiter = bankWaiters[taskId]
            ?: bankWaiters.values.firstOrNull { it.deferred.isActive }
            ?: return false
        val digits = code.filter(Char::isDigit)
        if (digits.length in waiter.minDigits..waiter.maxDigits) {
            return waiter.deferred.complete(digits)
        }
        return false
    }

    fun submitManualOtp(code: String): Boolean {
        val digits = code.filter(Char::isDigit)
        val bankW = bankWaiters.values.firstOrNull { it.deferred.isActive }
        if (bankW != null && digits.length in bankW.minDigits..bankW.maxDigits) {
            return bankW.deferred.complete(digits)
        }
        val loginW = loginWaiter.get()
        if (loginW != null && loginW.deferred.isActive && digits.length in loginW.minDigits..loginW.maxDigits) {
            return loginW.deferred.complete(digits)
        }
        return false
    }

    fun onIncomingMessage(sender: String?, body: String) {
        val bankEntry = bankWaiters.entries.firstOrNull { it.value.deferred.isActive }
        if (bankEntry != null) {
            val bank = bankEntry.value.bank
            if (bank != null) {
                val extracted = extractBankOtp(bank, sender, body)
                if (extracted != null) {
                    bankEntry.value.deferred.complete(extracted)
                    return
                }
            }
        }

        val loginW = loginWaiter.get()
        if (loginW != null && loginW.deferred.isActive) {
            val extracted = extractLoginOtp(sender, body)
            if (extracted != null) {
                loginW.deferred.complete(extracted)
            }
        }
    }

    fun extractLoginOtp(sender: String?, body: String): String? {
        val combined = "${sender.orEmpty()} $body".lowercase()
        if (loginKeywords.none { combined.contains(it) }) return null
        return Regex("\\b(\\d{6})\\b").find(body)?.groupValues?.get(1)
    }

    fun extractBankOtp(bank: VaultBankKind, sender: String?, body: String): String? {
        val combined = "${sender.orEmpty()} $body".lowercase()
        val bankMatch = when (bank) {
            VaultBankKind.ALTYN_ASYR -> combined.contains("altyn") || combined.contains("halkbank")
            VaultBankKind.SENAGAT_BANK -> combined.contains("senagat")
            VaultBankKind.OTHER -> combined.contains("altyn") ||
                combined.contains("halkbank") ||
                combined.contains("rysgal") ||
                combined.contains("dayhan") ||
                combined.contains("turkmenbashy")
            VaultBankKind.VISA -> combined.contains("visa") ||
                combined.contains("altyn") ||
                combined.contains("halkbank")
        }
        val genericMatch = bankKeywords.any { combined.contains(it) }
        if (!bankMatch && !genericMatch) return null
        val cleaned = body.replace(Regex("\\*+\\d{4}"), " ")
        return Regex("\\b(\\d{5,6})\\b").find(cleaned)?.groupValues?.get(1)
            ?: Regex("\\b(\\d{4})\\b").find(cleaned)?.groupValues?.get(1)
    }
}
