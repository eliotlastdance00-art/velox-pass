package tm.veloxpass.feature.sniper

import android.content.Context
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
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.OtpCaptureBus
import javax.inject.Inject

data class TasksMonitorUiState(
    val tasks: List<SniperTaskDomain> = emptyList(),
    val selectedTaskForLogs: SniperTaskDomain? = null,
    val selectedLogs: List<TaskLogDomain> = emptyList(),
    val loading: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class TasksMonitorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val alarmScheduler: ExactTaskAlarmScheduler,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TasksMonitorUiState())
    val uiState: StateFlow<TasksMonitorUiState> = _uiState.asStateFlow()

    val runningTaskIds: StateFlow<Set<Long>> = SniperEventBus.runningTaskIds
    val awaitingOtpTaskId: StateFlow<Long?> = SniperEventBus.awaitingOtpTaskId

    private val stationNames: Map<String, String> by lazy {
        val lang = repo.language.value
        repo.allStations().associate { it.id.toString() to it.localizedTitle(lang) }
    }

    init {
        refresh()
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
        val oLbl = if (task.mode == TransportVertical.RAIL) stationNames[task.originId] ?: task.originId else task.originId
        val dLbl = if (task.mode == TransportVertical.RAIL) stationNames[task.destinationId] ?: task.destinationId else task.destinationId
        return SchedulePrefill(
            mode = task.mode,
            originId = task.originId,
            originLabel = oLbl,
            destinationId = task.destinationId,
            destinationLabel = dLbl,
            travelDateIso = task.travelDates.firstOrNull().orEmpty(),
            serviceNumber = task.allowedServiceNumbers.joinToString(","),
        )
    }
}
