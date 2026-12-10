package tm.veloxpass.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SecureVault
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SessionAuthDelegate @Inject constructor(
    private val runtime: EngineRuntimeHolder,
    private val vault: SecureVault,
) {
    private val _railAlive = MutableStateFlow(false)
    val railAlive: StateFlow<Boolean> = _railAlive.asStateFlow()

    private val _airAlive = MutableStateFlow(false)
    val airAlive: StateFlow<Boolean> = _airAlive.asStateFlow()

    private val _serverLatencyMs = MutableStateFlow<Long?>(null)
    val serverLatencyMs: StateFlow<Long?> = _serverLatencyMs.asStateFlow()

    /** Searches the airline says are left, or null when it did not report a quota (#151). */
    private val _airSearchQuota = MutableStateFlow<Long?>(null)
    val airSearchQuota: StateFlow<Long?> = _airSearchQuota.asStateFlow()

    fun hasRailAuthCookies(): Boolean = runtime.engineOrNull()?.hasRailAuthCookies() == true

    fun hasRailMobileSession(): Boolean = runtime.engineOrNull()?.hasRailMobileSession() == true

    fun getAirDiagnostic(): String? = runtime.engineOrNull()?.getAirDiagnostic()

    suspend fun importAndVerifyAirToken(
        token: String,
        phoneDigits: String? = null,
    ): Result<Boolean> = runFfiCatching {
        val eng = runtime.requireEngine()
        val ok = eng.importAndVerifyAirToken(token, runtime.language.value.toFfi())
        runtime.syncSessionSecretsToVault(eng)
        _airAlive.value = ok
        if (ok && !phoneDigits.isNullOrBlank()) {
            vault.setAirPhone(phoneDigits)
        }
        ok
    }

    suspend fun checkSession(mode: TransportVertical): Boolean {
        val startedNs = System.nanoTime()
        val result = runFfiCatching {
            val eng = runtime.requireEngine()
            val locale = runtime.language.value.toFfi()
            if (mode == TransportVertical.AIR) {
                eng.checkBookingSessionAlive(mode.toFfi(), locale)
            } else {
                eng.checkSessionAlive(mode.toFfi(), locale)
            }
        }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceIn(1L, 9999L)
        val alive = result.getOrDefault(false)
        if (result.isSuccess) {
            _serverLatencyMs.value = elapsedMs
        }
        if (mode == TransportVertical.RAIL) _railAlive.value = alive else _airAlive.value = alive
        runtime.engineOrNull()?.let(runtime::syncSessionSecretsToVault)
        if (mode == TransportVertical.AIR && alive) refreshAirSearchQuota()
        return alive
    }

    /**
     * Read-only quota probe (#151). A failure or an unreported quota leaves the
     * previous value untouched, so a shape change can never show a false "0 left".
     */
    suspend fun refreshAirSearchQuota() {
        val eng = runtime.engineOrNull() ?: return
        val quota = runCatching {
            eng.fetchAirSearchQuota(runtime.language.value.toFfi())
        }.getOrNull()
        _airSearchQuota.value = quota?.mostConstrained
    }

    suspend fun refreshAllSessions() {
        checkSession(TransportVertical.RAIL)
        checkSession(TransportVertical.AIR)
    }

    suspend fun requestOtp(mode: TransportVertical, phoneDigits: String): Result<Unit> = runFfiCatching {
        runtime.requireEngine().requestOtp(mode.toFfi(), phoneDigits, runtime.language.value.toFfi())
    }

    suspend fun verifyLogin(
        mode: TransportVertical,
        phoneDigits: String,
        secretOrOtp: String,
    ): Result<Unit> = runtime.captchaBridge.withInteractivePermit {
        runFfiCatching {
            val eng = runtime.requireEngine()
            eng.verifyLogin(mode.toFfi(), phoneDigits, secretOrOtp, runtime.language.value.toFfi())
            runtime.syncSessionSecretsToVault(eng)
            if (mode == TransportVertical.RAIL) {
                vault.setRailPhone(phoneDigits)
                _railAlive.value = true
            } else {
                vault.setAirPhone(phoneDigits)
                vault.setAirPassword(secretOrOtp)
                _airAlive.value = true
            }
        }.onSuccess {
            if (mode == TransportVertical.AIR) runtime.captchaBridge.markCaptchaConfirmed()
        }.onFailure { err ->
            if (mode == TransportVertical.AIR) {
                val code = classifyFfiError(err).code
                if (code == AppErrorCode.INVALID_CAPTCHA) {
                    runtime.captchaBridge.markCaptchaFailed("rejected_402")
                } else if (code == AppErrorCode.RATE_LIMITED) {
                    runtime.captchaBridge.markCaptchaFailed("rate_429")
                }
            }
        }
    }

    suspend fun logout(mode: TransportVertical): Result<Unit> = runFfiCatching {
        val eng = runtime.requireEngine()
        eng.logout(mode.toFfi(), runtime.language.value.toFfi())
        runtime.syncSessionSecretsToVault(eng)
        if (mode == TransportVertical.RAIL) _railAlive.value = false else _airAlive.value = false
    }

    suspend fun requestRailMobileOtp(phoneDigits: String): Result<Unit> = runFfiCatching {
        runtime.requireEngine().requestRailMobileOtp(phoneDigits, runtime.language.value.toFfi())
    }

    suspend fun verifyRailMobileOtp(phoneDigits: String, otp: String): Result<Unit> = runFfiCatching {
        val eng = runtime.requireEngine()
        eng.verifyRailMobileOtp(phoneDigits, otp, runtime.language.value.toFfi())
        runtime.syncSessionSecretsToVault(eng)
        vault.setRailPhone(phoneDigits)
    }

    suspend fun logoutRailMobile(): Result<Unit> = runFfiCatching {
        val eng = runtime.requireEngine()
        eng.logoutRailMobile(runtime.language.value.toFfi())
        runtime.syncSessionSecretsToVault(eng)
    }
}
