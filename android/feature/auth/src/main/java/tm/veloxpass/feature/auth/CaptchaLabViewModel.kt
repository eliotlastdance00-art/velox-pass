package tm.veloxpass.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.CaptchaKindUi
import tm.veloxpass.core.model.CaptchaSampleRecord
import java.io.File
import javax.inject.Inject

data class CaptchaLabUiState(
    val busy: Boolean = false,
    val progressLabel: String? = null,
    val error: String? = null,
)

@HiltViewModel
class CaptchaLabViewModel @Inject constructor(
    private val repo: VeloxRepository,
) : ViewModel() {

    val samples: StateFlow<List<CaptchaSampleRecord>> = repo.captchaSamples
    val autoEnabled: StateFlow<Boolean> = repo.autoCaptchaEnabled

    private val _uiState = MutableStateFlow(CaptchaLabUiState())
    val uiState: StateFlow<CaptchaLabUiState> = _uiState.asStateFlow()

    init {
        repo.captchaBridge.setBridgeDatasetCapture(true)
    }

    override fun onCleared() {
        repo.captchaBridge.setBridgeDatasetCapture(false)
        super.onCleared()
    }

    fun toggleAutoSolver(enabled: Boolean) {
        repo.setAutoCaptchaEnabled(enabled)
    }

    fun fetchBatch(count: Int, kind: CaptchaKindUi = CaptchaKindUi.SEARCH) {
        if (_uiState.value.busy) return
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.update { it.copy(busy = true, error = null, progressLabel = "0/$count") }
            for (idx in 1..count) {
                _uiState.update { it.copy(progressLabel = "$idx/$count") }
                val res = repo.fetchCaptchaSample(kind)
                if (res.isFailure) {
                    val err = res.exceptionOrNull()
                    val detail = err?.let { classifyFfiError(it).message } ?: "Fetch failed"
                    val diag = repo.getAirDiagnostic()
                    val full = listOfNotNull(detail, diag).joinToString(" | ")
                    _uiState.update { it.copy(busy = false, progressLabel = null, error = full) }
                    return@launch
                }
                if (idx < count) delay(1_600L)
            }
            _uiState.update { it.copy(busy = false, progressLabel = null, error = null) }
        }
    }

    fun saveLabel(id: String, label: String) {
        repo.labelCaptchaSample(id, label)
    }

    fun readImageBytes(fileName: String): ByteArray? = repo.readCaptchaSampleBytes(fileName)

    fun exportZip(): Result<File> = repo.exportCaptchaDatasetZip()

    fun exportJson(): String = repo.exportCaptchaDatasetJson()

    fun clearAll() {
        repo.clearCaptchaDataset()
        _uiState.update { it.copy(error = null) }
    }
}
