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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton

internal object CaptchaFallbackPolicy {
    const val MANUAL_FALLBACK_ATTEMPT = 2

    fun isManualFallbackAllowed(
        @Suppress("UNUSED_PARAMETER") kind: FfiCaptchaKind,
        interactivePermitDepth: Int,
    ): Boolean = interactivePermitDepth > 0

    fun strictnessFor(kind: FfiCaptchaKind, attempt: Int): CaptchaSolveStrictness =
        if (kind == FfiCaptchaKind.BOOKING || attempt >= 1) {
            CaptchaSolveStrictness.STRICT
        } else {
            CaptchaSolveStrictness.STANDARD
        }

    fun shouldEscalateToManual(
        autoSolveEnabled: Boolean,
        kind: FfiCaptchaKind,
        attempt: Int,
        interactivePermitDepth: Int,
    ): Boolean {
        if (!isManualFallbackAllowed(kind, interactivePermitDepth)) return false
        return !autoSolveEnabled || attempt >= MANUAL_FALLBACK_ATTEMPT
    }
}

@Singleton
class DynamicCaptchaBridge @Inject constructor(
    @ApplicationContext private val context: Context,
    internal val datasetStore: CaptchaDatasetStore,
) : FfiCaptchaSolver {

    private val _activePrompt = MutableStateFlow<CaptchaPromptRequest?>(null)
    val activePrompt: StateFlow<CaptchaPromptRequest?> = _activePrompt.asStateFlow()

    private val _autoSolveEnabled = MutableStateFlow(true)
    val autoSolveEnabled: StateFlow<Boolean> = _autoSolveEnabled.asStateFlow()

    private val pendingDeferred = AtomicReference<CompletableDeferred<String>?>(null)
    private val lastChallengeKey = AtomicReference<String?>(null)
    private val interactivePermits = AtomicInteger(0)

    fun setAutoSolveEnabled(enabled: Boolean) {
        _autoSolveEnabled.value = enabled
    }

    fun setBridgeDatasetCapture(enabled: Boolean) {
        datasetStore.setBridgeCaptureEnabled(enabled)
    }

    suspend fun <T> withInteractivePermit(block: suspend () -> T): T {
        interactivePermits.incrementAndGet()
        return try {
            block()
        } finally {
            interactivePermits.decrementAndGet()
        }
    }

    internal fun isManualFallbackAllowed(kind: FfiCaptchaKind): Boolean =
        CaptchaFallbackPolicy.isManualFallbackAllowed(kind, interactivePermits.get())

    override fun solveCaptcha(challenge: FfiCaptchaChallenge, locale: FfiLocale): String {
        val uiKind = when (challenge.kind) {
            FfiCaptchaKind.SEARCH -> CaptchaKindUi.SEARCH
            FfiCaptchaKind.BOOKING -> CaptchaKindUi.BOOKING
        }
        val strictness = CaptchaFallbackPolicy.strictnessFor(challenge.kind, challenge.attempt.toInt())
        val report = TmCaptchaAutoSolver.analyze(context, challenge.imagePngBytes, strictness)
        val captureEnabled = datasetStore.isBridgeCaptureEnabled()
        if (captureEnabled) {
            datasetStore.recordChallenge(
                source = "bridge",
                kind = uiKind,
                key = challenge.key,
                rawShape = "bridge_attempt_${challenge.attempt}",
                imgPrefix = "",
                imageBytes = challenge.imagePngBytes,
                report = report,
            )
        }
        lastChallengeKey.set(null)

        val autoEnabled = _autoSolveEnabled.value
        if (autoEnabled) {
            val autoSolved = report.prediction
            if (!autoSolved.isNullOrEmpty()) {
                if (captureEnabled) lastChallengeKey.set(challenge.key)
                return autoSolved
            }
        }

        if (!CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = autoEnabled,
                kind = challenge.kind,
                attempt = challenge.attempt.toInt(),
                interactivePermitDepth = interactivePermits.get(),
            )
        ) {
            val reason = if (autoEnabled) {
                "Auto-solver: ${report.rejectReason}"
            } else {
                "Background task skipped manual CAPTCHA"
            }
            throw FfiException.InvalidCaptcha(reason)
        }

        return awaitManualSolution(challenge, uiKind, captureEnabled)
    }

    private fun awaitManualSolution(
        challenge: FfiCaptchaChallenge,
        uiKind: CaptchaKindUi,
        captureEnabled: Boolean,
    ): String {
        val deferred = CompletableDeferred<String>()
        pendingDeferred.getAndSet(deferred)?.cancel()

        val req = CaptchaPromptRequest(
            requestId = UUID.randomUUID().toString(),
            key = challenge.key,
            imagePngBytes = challenge.imagePngBytes,
            kind = uiKind,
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
        if (captureEnabled) {
            lastChallengeKey.set(challenge.key)
            datasetStore.updateVerdictByKey(challenge.key, "submitted_manual", manualLabel = clean)
        }
        return clean
    }

    fun markCaptchaConfirmed() {
        lastChallengeKey.getAndSet(null)?.let { key ->
            datasetStore.updateVerdictByKey(key, "accepted")
        }
    }

    fun markCaptchaFailed(verdict: String) {
        lastChallengeKey.get()?.let { key ->
            datasetStore.updateVerdictByKey(key, verdict)
        }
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
    }
}
