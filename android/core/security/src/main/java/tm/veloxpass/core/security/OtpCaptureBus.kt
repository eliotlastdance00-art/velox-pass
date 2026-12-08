package tm.veloxpass.core.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.model.VaultBankKind
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

object OtpCaptureBus {
    private data class Waiter(
        val taskId: Long?,
        val minDigits: Int,
        val maxDigits: Int,
        val bank: VaultBankKind?,
        val deferred: CompletableDeferred<String>,
        val armedAtMs: Long = System.currentTimeMillis(),
    )

    private val loginWaiter = AtomicReference<Waiter?>(null)
    private val bankWaiters = ConcurrentHashMap<Long, Waiter>()

    private val TASK_REFERENCE = Regex("(?i)\\bT-(\\d{1,10})\\b")
    private const val TASK_REFERENCE_SEPARATOR = " · T-"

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
        val waiter = Waiter(
            taskId = null,
            minDigits = 6,
            maxDigits = 6,
            bank = null,
            deferred = deferred,
        )
        loginWaiter.set(waiter)
        return try {
            withTimeoutOrNull(timeoutMs) { deferred.await() }
        } finally {
            loginWaiter.compareAndSet(waiter, null)
        }
    }

    suspend fun awaitBankOtp(taskId: Long, bank: VaultBankKind, timeoutMs: Long = 120_000): String? {
        val deferred = CompletableDeferred<String>()
        val waiter = Waiter(
            taskId = taskId,
            minDigits = 4,
            maxDigits = 8,
            bank = bank,
            deferred = deferred,
        )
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

    /** Numbers of tasks that are waiting for a bank code right now. */
    fun armedTaskIds(): List<Long> =
        bankWaiters.entries.filter { it.value.deferred.isActive }.map { it.key }.sorted()

    fun submitManualOtpForTask(taskId: Long, code: String): Boolean {
        val waiter = bankWaiters[taskId]
            ?: oldestArmed()
            ?: return false
        val digits = code.filter(Char::isDigit)
        if (digits.length in waiter.minDigits..waiter.maxDigits) {
            return waiter.deferred.complete(digits)
        }
        return false
    }

    fun submitManualOtp(code: String): Boolean {
        val digits = code.filter(Char::isDigit)
        val bankW = oldestArmed()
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
        // One SMS must resolve at most one waiter, and it goes to the waiter the
        // message names when the bank puts the task reference in the text.
        val routed = routeBankOtp(sender, body)
        if (routed != null) return

        val loginW = loginWaiter.get()
        if (loginW != null && loginW.deferred.isActive) {
            val extracted = extractLoginOtp(sender, body)
            if (extracted != null) {
                loginW.deferred.complete(extracted)
            }
        }
    }

    /**
     * Resolves the one bank waiter the message belongs to, if any.
     *
     * Order: (a) the message names an armed task, (b) only one waiter is armed,
     * (c) the oldest armed waiter. Only used by [onIncomingMessage]; the debug
     * channel and tests go through [deliverForTest], never through SMS parsing.
     */
    fun routeBankOtp(sender: String?, body: String): Long? {
        val armed = bankWaiters.entries
            .filter { it.value.deferred.isActive }
            .sortedBy { it.value.armedAtMs }
        if (armed.isEmpty()) return null

        val named = referencedTaskId(body)?.let { hinted -> armed.firstOrNull { it.key == hinted } }
        val target = named ?: armed.singleOrNull() ?: armed.first()
        val bank = target.value.bank ?: return null
        val extracted = extractBankOtp(bank, sender, body) ?: return null
        return if (target.value.deferred.complete(extracted)) target.key else null
    }

    /** Finds a `T5-110`-style task reference in the SMS and maps it to a task id. */
    fun referencedTaskId(body: String, taskIds: List<Long> = armedTaskIds()): Long? {
        val hint = taskReferenceHint(body) ?: return null
        return taskIds.firstOrNull { it.toString() == hint }
    }

    /** The digits of the first `T5-110`-style reference in `body`, if any. */
    fun taskReferenceHint(body: String): String? =
        TASK_REFERENCE.find(body)?.groupValues?.get(1)

    /** Appends the task reference so the arrival can be routed unambiguously. */
    fun withTaskReference(body: String, taskId: Long): String =
        if (taskReferenceHint(body) == null) "$body$TASK_REFERENCE_SEPARATOR$taskId" else body

    /**
     * Test/debug hook: routes one code to [taskId] only, with no fallback.
     *
     * A wrong-task code must never resolve a waiter that belongs to another task,
     * so this deliberately returns `false` instead of falling back.
     */
    internal fun deliverForTest(taskId: Long, code: String): Boolean {
        val waiter = bankWaiters[taskId] ?: return false
        if (!waiter.deferred.isActive) return false
        val digits = code.filter(Char::isDigit)
        if (digits.length !in waiter.minDigits..waiter.maxDigits) return false
        return waiter.deferred.complete(digits)
    }

    /** Test hook: clears every waiter so tests stay independent. */
    internal fun resetForTest() {
        loginWaiter.getAndSet(null)?.deferred?.cancel()
        bankWaiters.values.forEach { it.deferred.cancel() }
        bankWaiters.clear()
    }

    private fun oldestArmed(): Waiter? = bankWaiters.entries
        .filter { it.value.deferred.isActive }
        .minByOrNull { it.value.armedAtMs }
        ?.value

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
