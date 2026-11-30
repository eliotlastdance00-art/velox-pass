package tm.veloxpass.feature.vault

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppFeatureConfig
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.ReadinessStatus
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.SettingsStore
import tm.veloxpass.core.security.TicketAlarmPlayer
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
    val revealedCardIds: Set<String> = emptySet(),
    val passengers: List<PassengerDraft> = emptyList(),
    val syncingPassengers: Boolean = false,
    val autoOtpEnabled: Boolean = true,
    val biometricEnabled: Boolean = true,
    val alarmPreset: AlarmSoundPreset = AlarmSoundPreset.CYBER_PULSE,
    val customAlarmUri: String? = null,
    val customAlarmLabel: String = "",
    val alarmSoundEnabled: Boolean = true,
    val alarmVibrateEnabled: Boolean = true,
    val readiness: ReadinessStatus = ReadinessStatus(
        notificationsGranted = true,
        exactAlarmsAllowed = true,
        batteryUnrestricted = true,
        receiveSmsGranted = false,
        notifListenerEnabled = false,
    ),
    val errorMessage: String? = null,
)

@HiltViewModel
class VaultViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val settings: SettingsStore,
    private val featureConfig: AppFeatureConfig,
) : ViewModel() {

    val licenseGateEnabled: Boolean get() = featureConfig.licenseGateEnabled

    private val _uiState = MutableStateFlow(
        VaultUiState(
            cards = vault.getCards(),
            passengers = vault.getSavedPassengers(),
            autoOtpEnabled = settings.isAutoOtpEnabled(),
            biometricEnabled = settings.isBiometricRequiredForCards(),
            alarmPreset = settings.getAlarmPreset(),
            customAlarmUri = settings.getCustomAlarmUri(),
            customAlarmLabel = settings.getCustomAlarmLabel(),
            alarmSoundEnabled = settings.isAlarmSoundEnabled(),
            alarmVibrateEnabled = settings.isAlarmVibrateEnabled(),
            readiness = PermissionStatusHelper.evaluate(context),
        ),
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    val licenseState: StateFlow<LicenseUiState> = repo.licenseState

    fun refreshReadiness() {
        _uiState.update { it.copy(readiness = PermissionStatusHelper.evaluate(context)) }
    }

    fun selectSection(section: VaultSection) {
        _uiState.update { it.copy(section = section, errorMessage = null) }
    }

    fun setAutoOtp(enabled: Boolean) {
        settings.setAutoOtpEnabled(enabled)
        _uiState.update { it.copy(autoOtpEnabled = enabled) }
        refreshReadiness()
    }

    fun setBiometric(enabled: Boolean) {
        settings.setBiometricRequiredForCards(enabled)
        _uiState.update { it.copy(biometricEnabled = enabled) }
    }

    fun setAlarmPreset(preset: AlarmSoundPreset) {
        settings.setAlarmPreset(preset)
        _uiState.update { it.copy(alarmPreset = preset) }
        TicketAlarmPlayer.playQuickPreview(context, preset, settings.getCustomAlarmUri())
    }

    fun setCustomAlarmSound(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val label = resolveAudioDisplayName(uri)
        val uriString = uri.toString()
        settings.setCustomAlarmUri(uriString)
        settings.setCustomAlarmLabel(label)
        settings.setAlarmPreset(AlarmSoundPreset.CUSTOM)
        _uiState.update {
            it.copy(
                alarmPreset = AlarmSoundPreset.CUSTOM,
                customAlarmUri = uriString,
                customAlarmLabel = label,
            )
        }
        TicketAlarmPlayer.playQuickPreview(context, AlarmSoundPreset.CUSTOM, uriString)
    }

    private fun resolveAudioDisplayName(uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val raw = cursor.getString(idx)
                            if (!raw.isNullOrBlank()) return raw.substringBeforeLast('.').take(28)
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')?.take(28).orEmpty()
    }

    fun setAlarmSoundEnabled(enabled: Boolean) {
        settings.setAlarmSoundEnabled(enabled)
        _uiState.update { it.copy(alarmSoundEnabled = enabled) }
    }

    fun setAlarmVibrateEnabled(enabled: Boolean) {
        settings.setAlarmVibrateEnabled(enabled)
        _uiState.update { it.copy(alarmVibrateEnabled = enabled) }
    }

    fun testAlarm() {
        if (TicketAlarmPlayer.isPlaying.value) TicketAlarmPlayer.stopAlarm(context)
        else TicketAlarmPlayer.playTestSound(context, settings)
    }

    fun toggleRevealCard(cardId: String) {
        _uiState.update { st ->
            val next = if (st.revealedCardIds.contains(cardId)) st.revealedCardIds - cardId
            else st.revealedCardIds + cardId
            st.copy(revealedCardIds = next)
        }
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
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.CARD_LUHN_INVALID)) }
            return false
        }
        val m = month.trim().toIntOrNull()
        val yDigits = year.filter(Char::isDigit)
        val cvcDigits = cvc.filter(Char::isDigit)
        if (m == null || m !in 1..12 || (yDigits.length != 2 && yDigits.length != 4) || cardholder.isBlank() || cvcDigits.length < 3) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.CARD_FIELDS_REQUIRED)) }
            return false
        }
        val profile = SavedCardProfile(
            id = UUID.randomUUID().toString(),
            label = label.ifBlank { bank.name },
            bank = bank,
            pan = cleanPan,
            month = m.toString().padStart(2, '0'),
            year = yDigits,
            cardholder = cardholder.trim().uppercase(),
            cvc = cvcDigits,
        )
        if (!vault.upsertCard(profile)) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.VAULT_ENCRYPTION_UNAVAILABLE)) }
            return false
        }
        _uiState.update { it.copy(cards = vault.getCards(), errorMessage = null) }
        return true
    }

    fun deleteCard(cardId: String) {
        vault.deleteCard(cardId)
        _uiState.update { it.copy(cards = vault.getCards()) }
    }

    fun syncCloudPassengers() {
        viewModelScope.launch {
            _uiState.update { it.copy(syncingPassengers = true, errorMessage = null) }
            repo.listRailSavedPassengers()
                .onSuccess { cloud ->
                    val existing = vault.getSavedPassengers().toMutableList()
                    cloud.forEach { cp ->
                        val dup = existing.any {
                            it.identityNumber.equals(cp.identityNumber, ignoreCase = true) &&
                                it.name.equals(cp.name, ignoreCase = true)
                        }
                        if (!dup) existing.add(cp)
                    }
                    vault.savePassengers(existing)
                    _uiState.update { it.copy(syncingPassengers = false, passengers = existing) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(syncingPassengers = false, errorMessage = classifyFfiError(err).message)
                    }
                }
        }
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
    ): Boolean = savePassengerInternal(
        id = UUID.randomUUID().toString(),
        name = name,
        surname = surname,
        dobIso = dobIso,
        gender = gender,
        identityType = identityType,
        prefix = prefix,
        number = number,
        passportExpiryIso = passportExpiryIso,
    )

    fun updatePassenger(
        id: String,
        name: String,
        surname: String,
        dobIso: String,
        gender: String,
        identityType: String,
        prefix: String,
        number: String,
        passportExpiryIso: String,
    ): Boolean = savePassengerInternal(
        id = id,
        name = name,
        surname = surname,
        dobIso = dobIso,
        gender = gender,
        identityType = identityType,
        prefix = prefix,
        number = number,
        passportExpiryIso = passportExpiryIso,
    )

    private fun savePassengerInternal(
        id: String,
        name: String,
        surname: String,
        dobIso: String,
        gender: String,
        identityType: String,
        prefix: String,
        number: String,
        passportExpiryIso: String,
    ): Boolean {
        val cleanPrefix = if (identityType == "birth_certificate") "" else prefix.trim()
        if (name.isBlank() || surname.isBlank() || dobIso.isBlank() || number.isBlank() ||
            (identityType != "birth_certificate" && cleanPrefix.isBlank())
        ) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.PASSENGER_INCOMPLETE)) }
            return false
        }
        val normalizedDob = PassengerRules.normalizeToIsoDate(dobIso)
        if (normalizedDob == null || !PassengerRules.isDobValid(normalizedDob)) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.PASSENGER_INVALID_DOB)) }
            return false
        }
        val normalizedExpiry = if (passportExpiryIso.isBlank()) {
            ""
        } else {
            PassengerRules.normalizeToIsoDate(passportExpiryIso) ?: run {
                _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.PASSENGER_INVALID_PASSPORT_EXPIRY)) }
                return false
            }
        }
        val draft = PassengerDraft(
            id = id,
            name = name.trim(),
            surname = surname.trim(),
            dobIso = normalizedDob,
            gender = gender,
            identityType = identityType,
            identityPrefix = if (identityType == "birth_certificate") "" else cleanPrefix,
            identityNumber = number.trim(),
            passportExpiryIso = normalizedExpiry,
        )
        vault.upsertPassenger(draft)
        _uiState.update { it.copy(passengers = vault.getSavedPassengers(), errorMessage = null) }
        return true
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
