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
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault
import javax.inject.Inject

data class AuthUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val railPhone: String = "",
    val railOtp: String = "",
    val railOtpSent: Boolean = false,
    val airPhone: String = "",
    val airPassword: String = "",
    val busy: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class AuthViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        AuthUiState(
            railPhone = vault.getRailPhone(),
            airPhone = vault.getAirPhone(),
            airPassword = vault.getAirPassword(),
        ),
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    val railAlive: StateFlow<Boolean> = repo.railAlive
    val airAlive: StateFlow<Boolean> = repo.airAlive

    private var otpListenJob: Job? = null

    fun selectMode(mode: TransportVertical) {
        _uiState.update { it.copy(mode = mode, errorMessage = null, statusMessage = null) }
    }

    fun updateRailPhone(value: String) {
        val clean = value.filter { it.isDigit() || it == '+' || it == ' ' }.take(16)
        _uiState.update { it.copy(railPhone = clean, errorMessage = null) }
    }

    fun resetRailOtp() {
        otpListenJob?.cancel()
        _uiState.update { it.copy(railOtpSent = false, railOtp = "", errorMessage = null, statusMessage = null) }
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
            _uiState.update { it.copy(errorMessage = err.message ?: "Invalid phone") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            repo.requestOtp(TransportVertical.RAIL, normalized)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            railPhone = normalized,
                            railOtpSent = true,
                            statusMessage = "OTP -> +993 $normalized",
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
        if (!vault.isAutoOtpEnabled()) return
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
            _uiState.update { it.copy(errorMessage = err.message ?: "Invalid phone") }
            return
        }
        if (state.railOtp.length < 4) {
            _uiState.update { it.copy(errorMessage = "Enter 6-digit SMS code") }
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
                        statusMessage = "Rail session active",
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
            _uiState.update { it.copy(errorMessage = err.message ?: "Invalid phone") }
            return
        }
        if (state.airPassword.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Password is required") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            repo.verifyLogin(TransportVertical.AIR, normalized, state.airPassword)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            busy = false,
                            airPhone = normalized,
                            statusMessage = "Aviation session active",
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(busy = false, errorMessage = classifyFfiError(err).message)
                    }
                }
        }
    }

    fun verifySession(mode: TransportVertical) {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null, statusMessage = null) }
            val ok = repo.checkSession(mode)
            _uiState.update {
                if (ok) it.copy(busy = false, statusMessage = "Session verified")
                else it.copy(busy = false, errorMessage = "Session expired")
            }
        }
    }

    fun logout(mode: TransportVertical) {
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.logout(mode)
                .onSuccess {
                    _uiState.update { it.copy(busy = false, statusMessage = "Signed out ($mode)") }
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
