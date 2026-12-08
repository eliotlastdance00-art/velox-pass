package tm.veloxpass.app

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.SniperEventBus
import tm.veloxpass.core.data.SniperLiveEvent
import tm.veloxpass.core.data.SniperServiceController
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.HudTelemetry
import tm.veloxpass.core.model.AppFeatureConfig
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CaptchaPromptRequest
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.SettingsStore
import tm.veloxpass.core.security.TicketAlarmPlayer
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repo: VeloxRepository,
    private val settings: SettingsStore,
    private val featureConfig: AppFeatureConfig,
    private val sniperController: SniperServiceController,
) : ViewModel() {

    val licenseGateEnabled: Boolean get() = featureConfig.licenseGateEnabled

    private val lastReconcileAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    init {
        // On every cold start, settle any order that the bank never confirmed
        // (e.g. the customer closed the 3DS page). Only the bank can complete it.
        reconcileUnconfirmedPayments()
    }

    fun reconcileUnconfirmedPayments() {
        viewModelScope.launch {
            val pending = repo.listTasks().getOrDefault(emptyList())
                .filter { it.status == TaskStatusDomain.PAYING }
            for (task in pending) {
                val hold = task.bookingHold ?: continue
                val mdOrder = hold.mdOrder ?: continue
                if (mdOrder.isBlank()) continue
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - (lastReconcileAt[task.id] ?: 0L) < RECONCILE_MIN_GAP_MS) continue
                lastReconcileAt[task.id] = now
                repo.reconcileTaskPayment(task.id, hold.bank, mdOrder)
            }
        }
    }

    val language: StateFlow<AppLanguage> = repo.language
    val ghostCloak: StateFlow<Boolean> = repo.ghostCloak
    val railAlive: StateFlow<Boolean> = repo.railAlive
    val airAlive: StateFlow<Boolean> = repo.airAlive
    val licenseState: StateFlow<LicenseUiState> = repo.licenseState
    val startupError: StateFlow<String?> = repo.startupError
    val activeCaptcha: StateFlow<CaptchaPromptRequest?> = repo.captchaBridge.activePrompt
    val alarmPlaying: StateFlow<Boolean> = TicketAlarmPlayer.isPlaying

    private val _hudTelemetry = MutableStateFlow(HudTelemetry())
    val hudTelemetry: StateFlow<HudTelemetry> = _hudTelemetry.asStateFlow()

    private val _licenseChecking = MutableStateFlow(false)
    val licenseChecking: StateFlow<Boolean> = _licenseChecking.asStateFlow()

    private val _licenseError = MutableStateFlow<String?>(null)
    val licenseError: StateFlow<String?> = _licenseError.asStateFlow()

    private val _panicBusy = MutableStateFlow(false)
    val panicBusy: StateFlow<Boolean> = _panicBusy.asStateFlow()

    /** Called from `MainActivity.onResume` — returning from the bank page. */
    fun onAppForegrounded() {
        reconcileUnconfirmedPayments()
    }

    private val _pendingPrefill = MutableStateFlow<SchedulePrefill?>(null)
    val pendingPrefill: StateFlow<SchedulePrefill?> = _pendingPrefill.asStateFlow()

    private val _activeHold = MutableStateFlow<BookingHoldDomain?>(null)
    val activeHold: StateFlow<BookingHoldDomain?> = _activeHold.asStateFlow()

    private val _showPermissionsOnboarding = MutableStateFlow(false)
    val showPermissionsOnboarding: StateFlow<Boolean> = _showPermissionsOnboarding.asStateFlow()

    private val autoOpenedHoldTaskIds = mutableSetOf<Long>()

    init {
        refreshStartup()
        viewModelScope.launch(Dispatchers.IO) {
            val needOnboarding = !settings.isPermissionsOnboardingAcked() &&
                !PermissionStatusHelper.evaluate(appContext).allCoreReady
            _showPermissionsOnboarding.value = needOnboarding
        }
        viewModelScope.launch {
            SniperEventBus.events.collect { event ->
                if (event is SniperLiveEvent.StatusChanged || event is SniperLiveEvent.BookingLocked) {
                    refreshTaskCountsAsync()
                }
                if (event is SniperLiveEvent.BookingLocked && autoOpenedHoldTaskIds.add(event.taskId)) {
                    val task = repo.listTasks().getOrDefault(emptyList()).firstOrNull { it.id == event.taskId }
                    if (task == null || task.paymentPolicyMode != PaymentPolicyKind.AUTO_PAY) {
                        _activeHold.value = event.hold
                    }
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            var tick = 0
            var cachedActive = 0
            var cachedLocked = 0
            while (isActive) {
                val cooldown = repo.rateLimitCooldownSec().toInt()
                val nowMs = repo.estimatedServerNowMs()
                val shouldQueryDb = tick == 0 || cachedActive > 0 || cachedLocked > 0 || tick % 5 == 0
                if (shouldQueryDb) {
                    val (activeCount, lockedCount) = queryTaskCounts()
                    cachedActive = activeCount
                    cachedLocked = lockedCount
                }
                _hudTelemetry.value = HudTelemetry(
                    activeTasks = cachedActive,
                    lockedTasks = cachedLocked,
                    rateCooldownSec = cooldown,
                    serverNowMs = nowMs,
                    latencyMs = repo.serverLatencyMs.value,
                )
                tick = (tick + 1) % 60
                delay(1_000L)
            }
        }
    }

    private suspend fun queryTaskCounts(): Pair<Int, Int> {
        val licenseReady = !featureConfig.licenseGateEnabled ||
            repo.licenseState.value.status == LicenseStatusKind.ACTIVE
        val tasks = if (repo.startupError.value == null && licenseReady) {
            repo.listTasks().getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val activeCount = tasks.count {
            it.status == TaskStatusDomain.RUNNING ||
                it.status == TaskStatusDomain.PAYING ||
                it.status == TaskStatusDomain.PENDING
        }
        val lockedCount = tasks.count { it.status == TaskStatusDomain.BOOKING_LOCKED }
        return activeCount to lockedCount
    }

    private fun refreshTaskCountsAsync() {
        viewModelScope.launch(Dispatchers.IO) {
            val (activeCount, lockedCount) = queryTaskCounts()
            _hudTelemetry.value = _hudTelemetry.value.copy(
                activeTasks = activeCount,
                lockedTasks = lockedCount,
            )
        }
    }

    fun refreshStartup() {
        viewModelScope.launch {
            _licenseChecking.value = true
            _licenseError.value = null
            val initRes = repo.initEngineAsync()
            if (initRes.isFailure) {
                _licenseChecking.value = false
                return@launch
            }
            if (!featureConfig.licenseGateEnabled) {
                _licenseChecking.value = false
                repo.refreshAllSessions()
                return@launch
            }
            val remoteRes = repo.refreshLicenseRemote()
            val state = remoteRes.getOrElse { err ->
                _licenseError.value = classifyFfiError(err).toUiToken()
                initRes.getOrDefault(repo.licenseState.value)
            }
            _licenseChecking.value = false
            if (state.status == LicenseStatusKind.ACTIVE) {
                repo.refreshAllSessions()
            }
        }
    }

    fun setLanguage(lang: AppLanguage) {
        repo.setLanguage(lang)
        LocaleManager.applyAppLocale(lang)
    }

    fun toggleGhostCloak() = repo.toggleGhostCloak()

    fun panicStopAll() {
        viewModelScope.launch(Dispatchers.IO) {
            _panicBusy.value = true
            val tasks = repo.listTasks().getOrDefault(emptyList())
            tasks.filter {
                it.status == TaskStatusDomain.RUNNING ||
                    it.status == TaskStatusDomain.PAYING ||
                    it.status == TaskStatusDomain.PENDING
            }.forEach { task ->
                repo.signalCancelTask(task.id)
                repo.cancelTask(task.id)
                sniperController.stopTask(task.id)
            }
            TicketAlarmPlayer.stopAlarm(appContext)
            _panicBusy.value = false
        }
    }

    fun testSiren() {
        if (TicketAlarmPlayer.isPlaying.value) {
            TicketAlarmPlayer.stopAlarm(appContext)
        } else {
            TicketAlarmPlayer.playTestSound(appContext, settings)
        }
    }

    fun stopSiren() = TicketAlarmPlayer.stopAlarm(appContext)

    fun setPendingPrefill(prefill: SchedulePrefill?) {
        _pendingPrefill.value = prefill
    }

    fun setActiveHold(hold: BookingHoldDomain?) {
        _activeHold.value = hold
    }

    fun dismissPermissionsOnboarding() {
        settings.setPermissionsOnboardingAcked(true)
        _showPermissionsOnboarding.value = false
    }

    fun submitCaptcha(code: String) = repo.captchaBridge.submitSolution(code)

    fun dismissCaptcha() = repo.captchaBridge.dismiss()
}

private const val RECONCILE_MIN_GAP_MS = 20_000L
