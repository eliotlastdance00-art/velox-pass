package tm.veloxpass.feature.checkout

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
import tm.veloxpass.core.data.toDomain
import tm.veloxpass.core.data.toFfiCredentials
import tm.veloxpass.core.data.toVault
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault
import uniffi.velox_app_ffi.FfiAcsChallenge
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiPaymentOutcome
import javax.inject.Inject

data class CheckoutUiState(
    val hold: FfiBookingHold? = null,
    val cards: List<SavedCardProfile> = emptyList(),
    val selectedCardId: String = "",
    val cvcOverride: String = "",
    val acsChallenge: FfiAcsChallenge? = null,
    val otpCode: String = "",
    val remainingSecs: Long? = null,
    val fallbackUrl: String? = null,
    val completed: Boolean = false,
    val busy: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class CheckoutViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CheckoutUiState())
    val uiState: StateFlow<CheckoutUiState> = _uiState.asStateFlow()

    private var smsJob: Job? = null

    fun attachHold(hold: FfiBookingHold) {
        val cards = vault.getCards()
        val matching = cards.firstOrNull { it.bank == hold.bank.toVault() } ?: cards.firstOrNull()
        _uiState.value = CheckoutUiState(
            hold = hold,
            cards = cards,
            selectedCardId = matching?.id.orEmpty(),
            cvcOverride = matching?.cvc.orEmpty(),
        )
        val mdOrder = hold.mdOrder
        if (!mdOrder.isNullOrBlank()) {
            viewModelScope.launch {
                repo.getPaymentSessionInfo(hold.bank, mdOrder).onSuccess { info ->
                    if (info.isPaid) {
                        _uiState.update { it.copy(completed = true) }
                    } else {
                        _uiState.update { it.copy(remainingSecs = info.remainingSecs) }
                    }
                }
            }
        }
    }

    fun selectCard(cardId: String) {
        val card = _uiState.value.cards.firstOrNull { it.id == cardId }
        _uiState.update {
            it.copy(
                selectedCardId = cardId,
                cvcOverride = card?.cvc.orEmpty(),
                errorMessage = null,
            )
        }
    }

    fun updateCvc(v: String) {
        _uiState.update { it.copy(cvcOverride = v.filter(Char::isDigit).take(4)) }
    }

    fun updateOtp(v: String) {
        _uiState.update { it.copy(otpCode = v.filter(Char::isDigit).take(8)) }
    }

    fun pay() {
        val st = _uiState.value
        val hold = st.hold ?: return
        val card = st.cards.firstOrNull { it.id == st.selectedCardId }
        if (card == null) {
            _uiState.update { it.copy(errorMessage = "Add or select a bank card in Vault") }
            return
        }
        val finalCard = card.copy(cvc = st.cvcOverride.ifBlank { card.cvc })
        if (finalCard.cvc.length < 3) {
            _uiState.update { it.copy(errorMessage = "Enter 3-digit CVC") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.submitCardPayment(hold, finalCard.toFfiCredentials())
                .onSuccess { outcome -> handleOutcome(outcome) }
                .onFailure { err ->
                    _uiState.update { it.copy(busy = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    fun submitOtp() {
        val st = _uiState.value
        val challenge = st.acsChallenge ?: return
        if (st.otpCode.length < 4) {
            _uiState.update { it.copy(errorMessage = "Enter SMS OTP code") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.submitAcsOtp(
                bank = challenge.bank,
                actionUrl = challenge.actionUrl,
                hiddenFields = challenge.hiddenFields,
                otpFieldName = challenge.otpFieldName,
                otpCode = st.otpCode,
            ).onSuccess { outcome -> handleOutcome(outcome) }
                .onFailure { err ->
                    _uiState.update { it.copy(busy = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    fun cancelHold(onCancelled: () -> Unit) {
        val hold = _uiState.value.hold ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.cancelHold(hold.summary.mode.toDomain(), hold)
                .onSuccess {
                    _uiState.update { it.copy(busy = false) }
                    onCancelled()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(busy = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    private fun handleOutcome(outcome: FfiPaymentOutcome) {
        when (outcome) {
            is FfiPaymentOutcome.Completed -> {
                smsJob?.cancel()
                _uiState.update { it.copy(busy = false, completed = true, acsChallenge = null) }
            }
            is FfiPaymentOutcome.Redirected -> {
                _uiState.update { it.copy(busy = false, fallbackUrl = outcome.targetUrl) }
            }
            is FfiPaymentOutcome.AcsFallbackRequired -> {
                _uiState.update { it.copy(busy = false, fallbackUrl = outcome.actionUrl) }
            }
            is FfiPaymentOutcome.AcsOtpRequired -> {
                _uiState.update {
                    it.copy(
                        busy = false,
                        acsChallenge = outcome.challenge,
                        errorMessage = outcome.challenge.errorMessage,
                    )
                }
                startSmsAutoListen(outcome.challenge)
            }
        }
    }

    private fun startSmsAutoListen(challenge: FfiAcsChallenge) {
        smsJob?.cancel()
        if (!vault.isAutoOtpEnabled()) return
        smsJob = viewModelScope.launch(Dispatchers.Default) {
            val code = OtpCaptureBus.awaitBankOtp(999_999L, challenge.bank.toVault(), 120_000L)
            if (!code.isNullOrBlank()) {
                _uiState.update { it.copy(otpCode = code) }
                submitOtp()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        smsJob?.cancel()
    }
}
