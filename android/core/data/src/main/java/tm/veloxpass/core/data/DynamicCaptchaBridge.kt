package tm.veloxpass.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.model.CaptchaKindUi
import tm.veloxpass.core.model.CaptchaPromptRequest
import uniffi.velox_app_ffi.FfiCaptchaChallenge
import uniffi.velox_app_ffi.FfiCaptchaKind
import uniffi.velox_app_ffi.FfiCaptchaSolver
import uniffi.velox_app_ffi.FfiException
import uniffi.velox_app_ffi.FfiLocale
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DynamicCaptchaBridge @Inject constructor() : FfiCaptchaSolver {

    private val _activePrompt = MutableStateFlow<CaptchaPromptRequest?>(null)
    val activePrompt: StateFlow<CaptchaPromptRequest?> = _activePrompt.asStateFlow()

    private val pendingDeferred = AtomicReference<CompletableDeferred<String>?>(null)
    private val lastAutoAttemptAtMs = AtomicLong(0L)

    override fun solveCaptcha(challenge: FfiCaptchaChallenge, locale: FfiLocale): String {
        tryAutoSolve(challenge)?.let { return it }

        val deferred = CompletableDeferred<String>()
        pendingDeferred.getAndSet(deferred)?.cancel()

        val req = CaptchaPromptRequest(
            requestId = UUID.randomUUID().toString(),
            key = challenge.key,
            imagePngBytes = challenge.imagePngBytes,
            kind = when (challenge.kind) {
                FfiCaptchaKind.SEARCH -> CaptchaKindUi.SEARCH
                FfiCaptchaKind.BOOKING -> CaptchaKindUi.BOOKING
            },
        )
        _activePrompt.value = req

        val solution = runBlocking {
            try {
                withTimeoutOrNull(CAPTCHA_TIMEOUT_MS) { deferred.await() }
            } finally {
                _activePrompt.compareAndSet(req, null)
                pendingDeferred.compareAndSet(deferred, null)
            }
        }

        val clean = solution?.trim().orEmpty()
        if (clean.isEmpty()) {
            throw FfiException.Cancelled("CAPTCHA cancelled or timed out")
        }
        return clean
    }

    private fun tryAutoSolve(challenge: FfiCaptchaChallenge): String? {
        val now = System.currentTimeMillis()
        val prev = lastAutoAttemptAtMs.get()
        if (prev != 0L && (now - prev) <= AUTO_RETRY_COOLDOWN_MS) {
            lastAutoAttemptAtMs.set(0L)
            return null
        }
        val autoSolved = TmCaptchaAutoSolver.solve(challenge.imagePngBytes) ?: return null
        lastAutoAttemptAtMs.set(now)
        return autoSolved
    }

    fun markCaptchaConfirmed() {
        lastAutoAttemptAtMs.set(0L)
    }

    fun submitSolution(code: String) {
        val trimmed = code.trim()
        if (trimmed.isNotEmpty()) {
            pendingDeferred.get()?.complete(trimmed)
        }
    }

    fun dismiss() {
        pendingDeferred.getAndSet(null)?.complete("")
        _activePrompt.value = null
    }

    private companion object {
        const val CAPTCHA_TIMEOUT_MS = 90_000L
        const val AUTO_RETRY_COOLDOWN_MS = 12_000L
    }
}
