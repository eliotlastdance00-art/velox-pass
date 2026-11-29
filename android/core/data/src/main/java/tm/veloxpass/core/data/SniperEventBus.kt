package tm.veloxpass.core.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.VaultBankKind

interface SniperServiceController {
    fun startTask(taskId: Long)
    fun stopTask(taskId: Long)
}

sealed interface SniperLiveEvent {
    data class StatusChanged(val taskId: Long, val status: TaskStatusDomain) : SniperLiveEvent
    data class LogAdded(val taskId: Long, val message: String) : SniperLiveEvent
    data class BookingLocked(val taskId: Long, val hold: BookingHoldDomain) : SniperLiveEvent
    data class AcsFallback(val taskId: Long, val bank: VaultBankKind, val actionUrl: String) : SniperLiveEvent
}

object SniperEventBus {
    private val _events = MutableSharedFlow<SniperLiveEvent>(extraBufferCapacity = 64)
    val events: SharedFlow<SniperLiveEvent> = _events.asSharedFlow()

    private val _runningTaskIds = MutableStateFlow<Set<Long>>(emptySet())
    val runningTaskIds: StateFlow<Set<Long>> = _runningTaskIds.asStateFlow()

    private val _awaitingOtpTaskId = MutableStateFlow<Long?>(null)
    val awaitingOtpTaskId: StateFlow<Long?> = _awaitingOtpTaskId.asStateFlow()

    fun setRunning(taskId: Long, running: Boolean) {
        _runningTaskIds.value = if (running) {
            _runningTaskIds.value + taskId
        } else {
            _runningTaskIds.value - taskId
        }
    }

    fun setAwaitingOtp(taskId: Long?) {
        _awaitingOtpTaskId.value = taskId
    }

    fun emit(event: SniperLiveEvent) {
        _events.tryEmit(event)
    }
}
