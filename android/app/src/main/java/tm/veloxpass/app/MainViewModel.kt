package tm.veloxpass.app

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CaptchaPromptRequest
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.SchedulePrefill
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val repo: VeloxRepository,
) : ViewModel() {

    val language: StateFlow<AppLanguage> = repo.language
    val ghostCloak: StateFlow<Boolean> = repo.ghostCloak
    val railAlive: StateFlow<Boolean> = repo.railAlive
    val airAlive: StateFlow<Boolean> = repo.airAlive
    val licenseState: StateFlow<LicenseUiState> = repo.licenseState
    val activeCaptcha: StateFlow<CaptchaPromptRequest?> = repo.captchaBridge.activePrompt

    private val _rateCooldownSec = MutableStateFlow(0L)
    val rateCooldownSec: StateFlow<Long> = _rateCooldownSec.asStateFlow()

    private val _pendingPrefill = MutableStateFlow<SchedulePrefill?>(null)
    val pendingPrefill: StateFlow<SchedulePrefill?> = _pendingPrefill.asStateFlow()

    private val _activeHold = MutableStateFlow<BookingHoldDomain?>(null)
    val activeHold: StateFlow<BookingHoldDomain?> = _activeHold.asStateFlow()

    init {
        refreshStartup()
        viewModelScope.launch {
            while (isActive) {
                _rateCooldownSec.value = repo.rateLimitCooldownSec()
                delay(1000L)
            }
        }
    }

    fun refreshStartup() {
        viewModelScope.launch {
            val local = repo.initEngineAsync()
            val state = repo.refreshLicenseRemote().getOrDefault(local)
            if (state.status == LicenseStatusKind.ACTIVE) {
                repo.refreshAllSessions()
            }
        }
    }

    fun setLanguage(lang: AppLanguage) {
        repo.setLanguage(lang)
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(lang.tag))
    }

    fun toggleGhostCloak() = repo.toggleGhostCloak()

    fun setPendingPrefill(prefill: SchedulePrefill?) {
        _pendingPrefill.value = prefill
    }

    fun setActiveHold(hold: BookingHoldDomain?) {
        _activeHold.value = hold
    }

    fun submitCaptcha(code: String) = repo.captchaBridge.submitSolution(code)

    fun dismissCaptcha() = repo.captchaBridge.dismiss()
}
