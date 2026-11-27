package tm.veloxpass.feature.tickets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import javax.inject.Inject

data class TicketsUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val tickets: List<TicketPassDomain> = emptyList(),
    val selectedTicket: TicketPassDomain? = null,
    val loading: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class TicketsViewModel @Inject constructor(
    private val repo: VeloxRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TicketsUiState())
    val uiState: StateFlow<TicketsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        _uiState.update { it.copy(mode = mode, tickets = emptyList(), errorMessage = null) }
        refresh()
    }

    fun refresh() {
        val mode = _uiState.value.mode
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            repo.listTickets(mode)
                .onSuccess { list -> _uiState.update { it.copy(loading = false, tickets = list) } }
                .onFailure { err ->
                    _uiState.update { it.copy(loading = false, errorMessage = classifyFfiError(err).message) }
                }
        }
    }

    fun openQrModal(ticket: TicketPassDomain) {
        _uiState.update { it.copy(selectedTicket = ticket) }
    }

    fun closeQrModal() {
        _uiState.update { it.copy(selectedTicket = null) }
    }
}
