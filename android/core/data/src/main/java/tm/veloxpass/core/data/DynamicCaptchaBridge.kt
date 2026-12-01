package tm.veloxpass.core.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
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
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DynamicCaptchaBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) : FfiCaptchaSolver {

    private val _activePrompt = MutableStateFlow<CaptchaPromptRequest?>(null)
    val activePrompt: StateFlow<CaptchaPromptRequest?> = _activePrompt.asStateFlow()

    private val pendingDeferred = AtomicReference<CompletableDeferred<String>?>(null)

    override fun solveCaptcha(challenge: FfiCaptchaChallenge, locale: FfiLocale): String {
        if (challenge.attempt.toInt() < MANUAL_FALLBACK_ATTEMPT) {
            val autoSolved = TmCaptchaAutoSolver.solve(context, challenge.imagePngBytes)
            if (!autoSolved.isNullOrEmpty()) {
                return autoSolved
            }
            throw FfiException.InvalidCaptcha("Auto-solver requested cleaner captcha")
        }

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

    fun markCaptchaConfirmed() = Unit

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
        const val MANUAL_FALLBACK_ATTEMPT = 2
    }
}
