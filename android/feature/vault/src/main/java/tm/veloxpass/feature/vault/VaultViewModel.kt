package tm.veloxpass.feature.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.SecureVault
import java.util.UUID
import javax.inject.Inject

enum class VaultSection {
    ACCOUNTS,
    CARDS,
    PASSENGERS,
}

data class VaultUiState(
    val section: VaultSection = VaultSection.ACCOUNTS,
    val cards: List<SavedCardProfile> = emptyList(),
    val passengers: List<PassengerDraft> = emptyList(),
    val autoOtpEnabled: Boolean = true,
    val biometricEnabled: Boolean = true,
    val errorMessage: String? = null,
)

@HiltViewModel
class VaultViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VaultUiState(
            cards = vault.getCards(),
            passengers = vault.getSavedPassengers(),
            autoOtpEnabled = vault.isAutoOtpEnabled(),
            biometricEnabled = vault.isBiometricRequiredForCards(),
        ),
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    val licenseState: StateFlow<LicenseUiState> = repo.licenseState

    fun selectSection(section: VaultSection) {
        _uiState.update { it.copy(section = section, errorMessage = null) }
    }

    fun setAutoOtp(enabled: Boolean) {
        vault.setAutoOtpEnabled(enabled)
        _uiState.update { it.copy(autoOtpEnabled = enabled) }
    }

    fun setBiometric(enabled: Boolean) {
        vault.setBiometricRequiredForCards(enabled)
        _uiState.update { it.copy(biometricEnabled = enabled) }
    }

    fun setError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun addCard(
        label: String,
        bank: VaultBankKind,
        pan: String,
        month: String,
        year: String,
        cardholder: String,
        cvc: String,
    ): Boolean {
        val cleanPan = pan.filter(Char::isDigit)
        if (!repo.isValidLuhn(cleanPan)) {
            _uiState.update { it.copy(errorMessage = "Invalid card number (Luhn check failed)") }
            return false
        }
        val profile = SavedCardProfile(
            id = UUID.randomUUID().toString(),
            label = label.ifBlank { bank.name },
            bank = bank,
            pan = cleanPan,
            month = month.padStart(2, '0'),
            year = year,
            cardholder = cardholder.trim().uppercase(),
            cvc = cvc.filter(Char::isDigit),
        )
        vault.upsertCard(profile)
        _uiState.update { it.copy(cards = vault.getCards(), errorMessage = null) }
        return true
    }

    fun deleteCard(cardId: String) {
        vault.deleteCard(cardId)
        _uiState.update { it.copy(cards = vault.getCards()) }
    }

    fun addPassenger(
        name: String,
        surname: String,
        dobIso: String,
        gender: String,
        identityType: String,
        prefix: String,
        number: String,
        passportExpiryIso: String,
    ) {
        if (name.isBlank() || surname.isBlank() || dobIso.isBlank() || number.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Fill all passenger fields") }
            return
        }
        val draft = PassengerDraft(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            surname = surname.trim(),
            dobIso = dobIso.trim(),
            gender = gender,
            identityType = identityType,
            identityPrefix = prefix.trim().ifBlank { "I-AS" },
            identityNumber = number.trim(),
            passportExpiryIso = passportExpiryIso.trim(),
        )
        vault.upsertPassenger(draft)
        _uiState.update { it.copy(passengers = vault.getSavedPassengers(), errorMessage = null) }
    }

    fun deletePassenger(id: String) {
        vault.deletePassenger(id)
        _uiState.update { it.copy(passengers = vault.getSavedPassengers()) }
    }

    fun refreshLicense() {
        viewModelScope.launch {
            repo.refreshLicenseRemote()
        }
    }
}
