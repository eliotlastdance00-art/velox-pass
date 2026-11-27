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
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.security.OtpCaptureBus
import javax.inject.Inject

data class TasksMonitorUiState(
    val tasks: List<SniperTaskDomain> = emptyList(),
    val selectedLogsTaskId: Long? = null,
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

    init {
        refresh()
        viewModelScope.launch {
            SniperEventBus.events.collect { event ->
                when (event) {
                    is SniperLiveEvent.StatusChanged,
                    is SniperLiveEvent.BookingLocked,
                    is SniperLiveEvent.AcsFallback -> refresh()
                    is SniperLiveEvent.LogAdded -> {
                        if (_uiState.value.selectedLogsTaskId == event.taskId) {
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
                .onSuccess { list -> _uiState.update { it.copy(loading = false, tasks = list) } }
                .onFailure { err ->
                    _uiState.update { it.copy(loading = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    fun startTask(taskId: Long) {
        SniperForegroundService.startTask(context, taskId)
    }

    fun stopTask(taskId: Long) {
        alarmScheduler.cancelWakeup(
            taskId,
            SniperTaskAlarmReceiver::class.java,
            SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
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
        viewModelScope.launch {
            repo.deleteTask(taskId)
            refresh()
        }
    }

    fun openLogs(taskId: Long) {
        viewModelScope.launch { loadLogs(taskId) }
    }

    fun closeLogs() {
        _uiState.update { it.copy(selectedLogsTaskId = null, selectedLogs = emptyList()) }
    }

    private suspend fun loadLogs(taskId: Long) {
        val entries = repo.getTaskLogs(taskId, 120)
        _uiState.update { it.copy(selectedLogsTaskId = taskId, selectedLogs = entries) }
    }

    fun submitManualBankOtp(taskId: Long, code: String): Boolean =
        OtpCaptureBus.submitManualOtpForTask(taskId, code)
}
