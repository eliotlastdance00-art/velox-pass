package tm.veloxpass.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.SettingsStore
import javax.inject.Inject

enum class AuthStatusKind {
    OTP_SENT,
    RAIL_ACTIVE,
    AIR_ACTIVE,
    VERIFIED,
    SIGNED_OUT,
}

data class AuthUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val displayName: String = "",
    val railPhone: String = "",
    val railOtp: String = "",
    val railOtpSent: Boolean = false,
    val airPhone: String = "",
    val airPassword: String = "",
    val busy: Boolean = false,
    val statusKind: AuthStatusKind? = null,
    val statusPhone: String = "",
    val errorMessage: String? = null,
    val airDiagnostic: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val settings: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthUiState(
            displayName = resolveInitialDisplayName(),
            railPhone = vault.getRailPhone(),
            airPhone = vault.getAirPhone(),
            airPassword = vault.getAirPassword(),
        ),
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    val railAlive: StateFlow<Boolean> = repo.railAlive
    val airAlive: StateFlow<Boolean> = repo.airAlive
    val language: StateFlow<AppLanguage> = repo.language

    private var otpListenJob: Job? = null

    private fun resolveInitialDisplayName(): String {
        val explicit = settings.getAccountDisplayName()
        if (explicit.isNotBlank()) return explicit
        return vault.getSavedPassengers().firstOrNull()
            ?.let { "${it.name} ${it.surname}".trim() }
            .orEmpty()
    }

    fun updateDisplayName(name: String) {
        val clean = name.trim().take(60)
        settings.setAccountDisplayName(clean)
        _uiState.update { it.copy(displayName = clean) }
    }

    fun selectMode(mode: TransportVertical) {
        _uiState.update {
            it.copy(mode = mode, errorMessage = null, airDiagnostic = null, statusKind = null)
        }
    }

    fun updateRailPhone(value: String) {
        val clean = value.filter { it.isDigit() || it == '+' || it == ' ' }.take(16)
        _uiState.update { it.copy(railPhone = clean, errorMessage = null) }
    }

    fun resetRailOtp() {
        otpListenJob?.cancel()
        _uiState.update {
            it.copy(railOtpSent = false, railOtp = "", errorMessage = null, statusKind = null)
        }
    }

    fun updateRailOtp(value: String) {
        val clean = value.filter(Char::isDigit).take(6)
        _uiState.update { it.copy(railOtp = clean, errorMessage = null) }
    }

    fun updateAirPhone(value: String) {
        val clean = value.filter { it.isDigit() || it == '+' || it == ' ' }.take(16)
        _uiState.update { it.copy(airPhone = clean, errorMessage = null) }
    }

    fun updateAirPassword(value: String) {
        _uiState.update { it.copy(airPassword = value, errorMessage = null) }
    }

    fun requestRailOtp() {
        val rawPhone = _uiState.value.railPhone
        val normalized = repo.normalizePhoneNumber(rawPhone).getOrElse { err ->
            _uiState.update { it.copy(errorMessage = classifyFfiError(err).message) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusKind = null) }
            repo.requestOtp(TransportVertical.RAIL, normalized)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            railPhone = normalized,
                            railOtpSent = true,
                            statusKind = AuthStatusKind.OTP_SENT,
                            statusPhone = normalized,
                        )
                    }
                    startOtpAutoCapture(normalized)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(busy = false, errorMessage = classifyFfiError(err).message)
                    }
                }
        }
    }

    private fun startOtpAutoCapture(normalizedPhone: String) {
        otpListenJob?.cancel()
        if (!settings.isAutoOtpEnabled()) return
        otpListenJob = viewModelScope.launch(Dispatchers.Default) {
            val captured = OtpCaptureBus.awaitLoginOtp(timeoutMs = 120_000L)
            if (!captured.isNullOrBlank()) {
                _uiState.update { it.copy(railOtp = captured) }
                verifyRailOtpInternal(normalizedPhone, captured)
            }
        }
    }

    fun verifyRailOtp() {
        val state = _uiState.value
        val normalized = repo.normalizePhoneNumber(state.railPhone).getOrElse { err ->
            _uiState.update { it.copy(errorMessage = classifyFfiError(err).message) }
            return
        }
        if (state.railOtp.length < 4) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.OTP_REQUIRED)) }
            return
        }
        viewModelScope.launch {
            verifyRailOtpInternal(normalized, state.railOtp)
        }
    }

    private suspend fun verifyRailOtpInternal(normalizedPhone: String, code: String) {
        _uiState.update { it.copy(busy = true, errorMessage = null) }
        repo.verifyLogin(TransportVertical.RAIL, normalizedPhone, code)
            .onSuccess {
                otpListenJob?.cancel()
                _uiState.update {
                    it.copy(
                        busy = false,
                        railOtpSent = false,
                        railOtp = "",
                        statusKind = AuthStatusKind.RAIL_ACTIVE,
                    )
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(busy = false, errorMessage = classifyFfiError(err).message)
                }
            }
    }

    fun loginAir() {
        val state = _uiState.value
        val normalized = repo.normalizePhoneNumber(state.airPhone).getOrElse { err ->
            _uiState.update { it.copy(errorMessage = classifyFfiError(err).message) }
            return
        }
        if (state.airPassword.isBlank()) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.PASSWORD_REQUIRED)) }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, errorMessage = null, airDiagnostic = null, statusKind = null)
            }
            repo.verifyLogin(TransportVertical.AIR, normalized, state.airPassword)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            airPhone = normalized,
                            airDiagnostic = null,
                            statusKind = AuthStatusKind.AIR_ACTIVE,
                        )
                    }
                }
                .onFailure { err ->
                    val diag = repo.getAirDiagnostic()
                    _uiState.update {
                        it.copy(
                            busy = false,
                            errorMessage = classifyFfiError(err).message,
                            airDiagnostic = diag,
                        )
                    }
                }
        }
    }

    fun onPortalTokenCaptured(token: String) {
        val phoneHint = repo.normalizePhoneNumber(_uiState.value.airPhone).getOrNull()
        viewModelScope.launch {
            _uiState.update {
                it.copy(busy = true, errorMessage = null, airDiagnostic = null, statusKind = null)
            }
            repo.importAndVerifyAirToken(token, phoneHint)
                .onSuccess { ok ->
                    _uiState.update {
                        if (ok) {
                            it.copy(busy = false, statusKind = AuthStatusKind.AIR_ACTIVE)
                        } else {
                            it.copy(
                                busy = false,
                                airDiagnostic = repo.getAirDiagnostic(),
                                errorMessage = errorToken(AppErrorCode.SESSION_EXPIRED),
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            busy = false,
                            errorMessage = classifyFfiError(err).message,
                            airDiagnostic = repo.getAirDiagnostic(),
                        )
                    }
                }
        }
    }

    fun verifySession(mode: TransportVertical) {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusKind = null) }
            val ok = repo.checkSession(mode)
            _uiState.update {
                if (ok) it.copy(busy = false, statusKind = AuthStatusKind.VERIFIED)
                else it.copy(busy = false, errorMessage = errorToken(AppErrorCode.SESSION_EXPIRED))
            }
        }
    }

    fun logout(mode: TransportVertical) {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.logout(mode)
                .onSuccess {
                    _uiState.update { it.copy(busy = false, statusKind = AuthStatusKind.SIGNED_OUT) }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(busy = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        otpListenJob?.cancel()
    }
}
