package tm.veloxpass.feature.sniper

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.SniperEventBus
import tm.veloxpass.core.data.SniperLiveEvent
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.LaneHealthDomain
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.OtpCaptureBus
import java.time.LocalDate
import javax.inject.Inject

data class TasksMonitorUiState(
    val tasks: List<SniperTaskDomain> = emptyList(),
    val selectedTaskForLogs: SniperTaskDomain? = null,
    val selectedLogs: List<TaskLogDomain> = emptyList(),
    val loading: Boolean = false,
    val errorMessage: String? = null,
    /** Read-only traffic health; empty until the user opens the debug sheet. */
    val laneHealth: List<LaneHealthDomain> = emptyList(),
)

@HiltViewModel
class TasksMonitorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val alarmScheduler: ExactTaskAlarmScheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TasksMonitorUiState())
    val uiState: StateFlow<TasksMonitorUiState> = _uiState.asStateFlow()

    /** `taskId -> last reconcile attempt (elapsedRealtime ms)` — anti-storm guard. */
    private val lastReconcileAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()

    val runningTaskIds: StateFlow<Set<Long>> = SniperEventBus.runningTaskIds
    val awaitingOtpTaskId: StateFlow<Long?> = SniperEventBus.awaitingOtpTaskId
    val language: StateFlow<AppLanguage> = repo.language

    fun currentServerNowMs(): Long = repo.estimatedServerNowMs()

    private val stationNames: Map<String, String> by lazy {
        val lang = repo.language.value
        repo.allStations().associate { it.id.toString() to it.localizedTitle(lang) }
    }

    private val airportNames: Map<String, String> by lazy {
        val lang = repo.language.value
        repo.allAirports().associate { it.code to it.localizedLabel(lang) }
    }

    private fun resolveLocationLabel(mode: TransportVertical, id: String): String =
        if (mode == TransportVertical.RAIL) stationNames[id] ?: id else airportNames[id] ?: id

    init {
        refresh()
        reconcilePendingPayments()
        viewModelScope.launch {
            SniperEventBus.events.collect { event ->
                when (event) {
                    is SniperLiveEvent.StatusChanged,
                    is SniperLiveEvent.BookingLocked,
                    is SniperLiveEvent.AcsFallback -> refresh()
                    is SniperLiveEvent.LogAdded -> {
                        if (_uiState.value.selectedTaskForLogs?.id == event.taskId) {
                            loadLogs(event.taskId)
                        }
                    }
                }
            }
        }
    }

    /**
     * A `Paying` task means the bank never confirmed. Ask the bank now instead of
     * leaving a dead-end row: it either completes the sale or expires the hold.
     */
    fun reconcilePendingPayments() {
        viewModelScope.launch {
            val pending = repo.listTasks().getOrDefault(emptyList())
                .filter { it.status == TaskStatusDomain.PAYING }
            for (task in pending) {
                val hold = task.bookingHold ?: continue
                val mdOrder = hold.mdOrder ?: continue
                if (mdOrder.isBlank()) continue
                val now = SystemClock.elapsedRealtime()
                val last = lastReconcileAt[task.id] ?: 0L
                if (now - last < RECONCILE_MIN_GAP_MS) continue
                lastReconcileAt[task.id] = now
                repo.reconcileTaskPayment(task.id, hold.bank, mdOrder)
                    .onSuccess { refresh() }
            }
        }
    }

    /** Loads the read-only traffic counters for the debug sheet. */
    fun loadLaneHealth() {
        _uiState.update { it.copy(laneHealth = repo.providerHealth()) }
    }

    fun refresh() {
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            repo.listTasks()
                .onSuccess { list ->
                    _uiState.update { cur ->
                        val updatedSelected = cur.selectedTaskForLogs?.let { sel ->
                            list.firstOrNull { it.id == sel.id }
                        }
                        cur.copy(loading = false, tasks = list, selectedTaskForLogs = updatedSelected)
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(loading = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    fun startTask(taskId: Long) = SniperForegroundService.startTask(context, taskId)

    fun stopTask(taskId: Long) {
        alarmScheduler.cancelWakeup(
            taskId,
            SniperTaskAlarmReceiver::class.java,
            SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
        )
        alarmScheduler.cancelWakeup(
            taskId,
            SniperTaskAlarmReceiver::class.java,
            SniperTaskAlarmReceiver.ACTION_PRE_MIDNIGHT_HEALTH,
            requestCodeOffset = SniperTaskAlarmReceiver.HEALTH_OFFSET,
        )
        SniperForegroundService.stopTask(context, taskId)
        refresh()
    }

    fun retryTask(taskId: Long) {
        viewModelScope.launch {
            if (repo.retryTask(taskId)) {
                SniperForegroundService.startTask(context, taskId)
                refresh()
            }
        }
    }

    fun deleteTask(taskId: Long) {
        alarmScheduler.cancelWakeup(
            taskId,
            SniperTaskAlarmReceiver::class.java,
            SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
        )
        alarmScheduler.cancelWakeup(
            taskId,
            SniperTaskAlarmReceiver::class.java,
            SniperTaskAlarmReceiver.ACTION_PRE_MIDNIGHT_HEALTH,
            requestCodeOffset = SniperTaskAlarmReceiver.HEALTH_OFFSET,
        )
        viewModelScope.launch {
            repo.deleteTask(taskId)
            refresh()
        }
    }

    fun openLogs(task: SniperTaskDomain) {
        _uiState.update { it.copy(selectedTaskForLogs = task) }
        viewModelScope.launch { loadLogs(task.id) }
    }

    fun openLogsById(taskId: Long) {
        val existing = _uiState.value.tasks.firstOrNull { it.id == taskId }
        if (existing != null) {
            _uiState.update { it.copy(selectedTaskForLogs = existing) }
        }
        viewModelScope.launch {
            if (existing == null) refresh()
            loadLogs(taskId)
        }
    }

    fun closeLogs() {
        _uiState.update { it.copy(selectedTaskForLogs = null, selectedLogs = emptyList()) }
    }

    private suspend fun loadLogs(taskId: Long) {
        val entries = repo.getTaskLogs(taskId, 150)
        _uiState.update { it.copy(selectedLogs = entries) }
    }

    fun submitManualBankOtp(taskId: Long, code: String): Boolean =
        OtpCaptureBus.submitManualOtpForTask(taskId, code)

    fun buildClonePrefill(task: SniperTaskDomain): SchedulePrefill {
        val oLbl = resolveLocationLabel(task.mode, task.originId)
        val dLbl = resolveLocationLabel(task.mode, task.destinationId)
        return SchedulePrefill(
            mode = task.mode,
            originId = task.originId,
            originLabel = oLbl,
            destinationId = task.destinationId,
            destinationLabel = dLbl,
            travelDateIso = task.travelDates.firstOrNull().orEmpty(),
            extraDates = task.travelDates.drop(1),
            returnDateIso = task.returnDateIso.orEmpty(),
            serviceNumber = task.allowedServiceNumbers.joinToString(", "),
            passengers = task.passengers,
            contactPhone = task.contactPhoneDigits,
            contactEmail = task.contactEmail,
            railWagonTypes = task.railWagonTypes,
            allowedWagonNumbers = task.allowedWagonNumbers,
            railBerthPref = task.railBerthPref,
            railSameCompartment = task.railSameCompartment,
            preferMiddleCompartments = task.preferMiddleCompartments,
            extrasMinimal = task.extrasMinimal,
            airCabins = task.airCabins,
            airDirectOnly = task.airDirectOnly,
            airRequireBaggage = task.airRequireBaggage,
            airRefundableOnly = task.airRefundableOnly,
            departureTimeMin = task.departureTimeMin.orEmpty(),
            departureTimeMax = task.departureTimeMax.orEmpty(),
            maxTotalDirham = task.maxTotalDirham,
            preferredBank = task.preferredBank,
            isMidnightRelease = task.isMidnightRelease,
            scheduledRunAtRfc3339 = task.scheduledRunAtRfc3339,
            pollIntervalSec = task.pollIntervalSec,
            midnightWindowSec = task.midnightWindowSec,
            paymentPolicyMode = task.paymentPolicyMode,
            autoPayCardId = task.autoPayCardId,
            dryRun = task.dryRun,
            isClone = true,
        )
    }

    fun buildReturnPrefill(task: SniperTaskDomain): SchedulePrefill {
        val oLbl = resolveLocationLabel(task.mode, task.destinationId)
        val dLbl = resolveLocationLabel(task.mode, task.originId)
        val nextDay = task.travelDates.firstOrNull()
            ?.let { runCatching { LocalDate.parse(it).plusDays(1).toString() }.getOrNull() }
            ?: LocalDate.now().plusDays(2).toString()
        return SchedulePrefill(
            mode = task.mode,
            originId = task.destinationId,
            originLabel = oLbl,
            destinationId = task.originId,
            destinationLabel = dLbl,
            travelDateIso = nextDay,
            passengers = task.passengers,
            contactPhone = task.contactPhoneDigits,
            contactEmail = task.contactEmail,
            railWagonTypes = task.railWagonTypes,
            railBerthPref = task.railBerthPref,
            railSameCompartment = task.railSameCompartment,
            preferMiddleCompartments = task.preferMiddleCompartments,
            extrasMinimal = task.extrasMinimal,
            airCabins = task.airCabins,
            airDirectOnly = task.airDirectOnly,
            airRequireBaggage = task.airRequireBaggage,
            airRefundableOnly = task.airRefundableOnly,
            preferredBank = task.preferredBank,
            paymentPolicyMode = task.paymentPolicyMode,
            autoPayCardId = task.autoPayCardId,
        )
    }
}

private const val RECONCILE_MIN_GAP_MS = 20_000L
