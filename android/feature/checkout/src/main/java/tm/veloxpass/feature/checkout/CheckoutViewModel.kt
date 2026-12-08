package tm.veloxpass.feature.checkout

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AcsChallengeDomain
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.PaymentOutcomeDomain
import tm.veloxpass.core.model.PaymentReconcileDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.SettingsStore
import javax.inject.Inject

data class CheckoutUiState(
    val hold: BookingHoldDomain? = null,
    val cards: List<SavedCardProfile> = emptyList(),
    val selectedCardId: String = "",
    val cvcOverride: String = "",
    val biometricRequired: Boolean = true,
    val acsChallenge: AcsChallengeDomain? = null,
    val otpCode: String = "",
    val remainingSecs: Long? = null,
    val fallbackUrl: String? = null,
    /** Bank confirmed the sale (`orderStatus == 2`). */
    val completed: Boolean = false,
    /** Customer still has a bank page to finish; money NOT confirmed yet. */
    val awaitingBankConfirmation: Boolean = false,
    /** Short, redaction-safe payment state line for the UI. */
    val paymentHint: String? = null,
    val busy: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class CheckoutViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val settings: SettingsStore,
) : ViewModel() {

    private val _uiState = MutableStateFlow(CheckoutUiState())
    val uiState: StateFlow<CheckoutUiState> = _uiState.asStateFlow()

    private var smsJob: Job? = null
    private var countdownJob: Job? = null
    private var deadlineElapsedMs: Long? = null

    fun attachHold(hold: BookingHoldDomain) {
        val cards = vault.getCards()
        val matching = cards.firstOrNull { it.bank == hold.bank } ?: cards.firstOrNull()
        val autoBankUrl = if (cards.isEmpty()) {
            BankWebViewConfig.resolveSafeHttpsUrl(hold.checkoutUrl)
        } else {
            null
        }
        val initialRemaining = hold.expiresAtUnix?.let { exp ->
            (exp - (System.currentTimeMillis() / 1000L)).coerceAtLeast(0L)
        }
        deadlineElapsedMs = initialRemaining?.let { SystemClock.elapsedRealtime() + it * 1_000L }
        _uiState.value = CheckoutUiState(
            hold = hold,
            cards = cards,
            selectedCardId = matching?.id.orEmpty(),
            cvcOverride = matching?.cvc.orEmpty(),
            biometricRequired = settings.isBiometricRequiredForCards(),
            remainingSecs = initialRemaining,
            fallbackUrl = autoBankUrl,
        )
        startCountdownTicker()
        refreshPaymentStatus()
    }

    private fun startCountdownTicker() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val st = _uiState.value
                if (st.completed) break
                val deadline = deadlineElapsedMs ?: continue
                val nextRem = ((deadline - SystemClock.elapsedRealtime()) / 1_000L).coerceAtLeast(0L)
                _uiState.update { it.copy(remainingSecs = nextRem) }
                if (nextRem == 0L) break
            }
        }
    }

    fun openBankCheckoutPage() {
        val hold = _uiState.value.hold ?: return
        val safeUrl = BankWebViewConfig.resolveSafeHttpsUrl(hold.checkoutUrl) ?: return
        _uiState.update { it.copy(fallbackUrl = safeUrl, errorMessage = null) }
    }

    fun switchToSavedCards() {
        _uiState.update { it.copy(fallbackUrl = null, errorMessage = null) }
    }

    /**
     * Reconcile with the bank. Only `Paid` from the bank may set [completed] —
     * a redirect URL or "Done" tap is never treated as a sold ticket.
     */
    fun refreshPaymentStatus() {
        val hold = _uiState.value.hold ?: return
        val mdOrder = hold.mdOrder ?: return
        if (mdOrder.isBlank()) return
        viewModelScope.launch {
            repo.reconcileTaskPayment(hold.taskId, hold.bank, mdOrder)
                .onSuccess { verdict -> handleReconcileVerdict(verdict) }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    private fun handleReconcileVerdict(verdict: PaymentReconcileDomain) {
        when (verdict) {
            is PaymentReconcileDomain.Paid -> {
                countdownJob?.cancel()
                _uiState.update {
                    it.copy(completed = true, awaitingBankConfirmation = false, fallbackUrl = null)
                }
            }
            is PaymentReconcileDomain.Pending -> {
                verdict.remainingSecs?.let { secs ->
                    deadlineElapsedMs = SystemClock.elapsedRealtime() + secs * 1_000L
                }
                _uiState.update {
                    it.copy(
                        remainingSecs = verdict.remainingSecs ?: it.remainingSecs,
                        fallbackUrl = verdict.resumeUrl ?: it.fallbackUrl,
                        awaitingBankConfirmation = true,
                        busy = false,
                    )
                }
            }
            is PaymentReconcileDomain.Expired -> {
                countdownJob?.cancel()
                _uiState.update {
                    it.copy(
                        awaitingBankConfirmation = false,
                        fallbackUrl = null,
                        busy = false,
                        paymentHint = errorToken(AppErrorCode.PAYMENT_EXPIRED),
                    )
                }
            }
            is PaymentReconcileDomain.NotPayable -> {
                _uiState.update {
                    it.copy(awaitingBankConfirmation = false, busy = false)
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

    fun switchToBackupCard() {
        val st = _uiState.value
        val hold = st.hold ?: return
        val backup = CheckoutRescueHelper.pickBackupCard(hold, st.cards, st.selectedCardId) ?: return
        smsJob?.cancel()
        _uiState.update {
            it.copy(
                selectedCardId = backup.id,
                cvcOverride = backup.cvc,
                acsChallenge = null,
                fallbackUrl = null,
                otpCode = "",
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

    fun setError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun pay() {
        val st = _uiState.value
        val hold = st.hold ?: return
        val card = st.cards.firstOrNull { it.id == st.selectedCardId }
        if (card == null) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.CARD_NOT_SELECTED)) }
            return
        }
        val finalCard = card.copy(cvc = st.cvcOverride.ifBlank { card.cvc })
        if (finalCard.cvc.length < 3) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.CVC_REQUIRED)) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(busy = true, errorMessage = null) }
            repo.submitCardPayment(hold, finalCard)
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
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.OTP_CODE_REQUIRED)) }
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
            repo.cancelHold(hold.summary.mode, hold)
                .onSuccess {
                    _uiState.update { it.copy(busy = false) }
                    onCancelled()
                }
                .onFailure { err ->
                    _uiState.update { it.copy(busy = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    private fun handleOutcome(outcome: PaymentOutcomeDomain) {
        when (outcome) {
            is PaymentOutcomeDomain.Completed -> {
                smsJob?.cancel()
                countdownJob?.cancel()
                _uiState.update {
                    it.copy(
                        busy = false,
                        completed = true,
                        acsChallenge = null,
                        fallbackUrl = null,
                        awaitingBankConfirmation = false,
                        paymentHint = null,
                    )
                }
            }
            is PaymentOutcomeDomain.Redirected -> {
                _uiState.update {
                    it.copy(
                        busy = false,
                        fallbackUrl = outcome.targetUrl.ifBlank { it.fallbackUrl },
                        awaitingBankConfirmation = true,
                        paymentHint = errorToken(AppErrorCode.PAYMENT_UNCONFIRMED),
                    )
                }
                refreshPaymentStatus()
            }
            is PaymentOutcomeDomain.AcsFallbackRequired -> {
                _uiState.update {
                    it.copy(
                        busy = false,
                        fallbackUrl = outcome.actionUrl,
                        awaitingBankConfirmation = true,
                        paymentHint = errorToken(AppErrorCode.PAYMENT_UNCONFIRMED),
                    )
                }
            }
            is PaymentOutcomeDomain.AcsOtpRequired -> {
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

    private fun startSmsAutoListen(challenge: AcsChallengeDomain) {
        smsJob?.cancel()
        if (!settings.isAutoOtpEnabled()) return
        smsJob = viewModelScope.launch(Dispatchers.Default) {
            val code = OtpCaptureBus.awaitBankOtp(999_999L, challenge.bank, 120_000L)
            if (!code.isNullOrBlank()) {
                _uiState.update { it.copy(otpCode = code) }
                submitOtp()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        smsJob?.cancel()
        countdownJob?.cancel()
    }
}
