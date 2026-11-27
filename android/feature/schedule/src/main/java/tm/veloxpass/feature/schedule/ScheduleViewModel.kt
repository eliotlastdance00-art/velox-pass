package tm.veloxpass.feature.schedule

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
import tm.veloxpass.core.designsystem.LocationChoice
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SecureVault
import uniffi.velox_app_ffi.FfiAirport
import uniffi.velox_app_ffi.FfiScheduleEntry
import uniffi.velox_app_ffi.FfiStation
import uniffi.velox_app_ffi.FfiTripOffer
import java.time.LocalDate
import javax.inject.Inject

enum class ScheduleTabKind {
    AVAILABILITY,
    TIMETABLE,
}

data class ScheduleUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val tab: ScheduleTabKind = ScheduleTabKind.AVAILABILITY,
    val originId: String = "",
    val originLabel: String = "",
    val destinationId: String = "",
    val destinationLabel: String = "",
    val travelDateIso: String = LocalDate.now().plusDays(1).toString(),
    val recentRoutes: List<RecentRouteRecord> = emptyList(),
    val schedules: List<FfiScheduleEntry> = emptyList(),
    val offers: List<FfiTripOffer> = emptyList(),
    val loading: Boolean = false,
    val errorMessage: String? = null,
    val pickerTarget: PickerTarget? = null,
)

enum class PickerTarget {
    ORIGIN,
    DESTINATION,
}

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
) : ViewModel() {

    private val stations: List<FfiStation> by lazy { repo.allStations() }
    private var airports: List<FfiAirport> = repo.allAirports()

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()

    private fun createInitialState(): ScheduleUiState {
        val recent = vault.getRecentRoutes()
        val firstRail = recent.firstOrNull { it.mode == TransportVertical.RAIL }
        return if (firstRail != null) {
            ScheduleUiState(
                mode = TransportVertical.RAIL,
                originId = firstRail.originId,
                originLabel = firstRail.originLabel,
                destinationId = firstRail.destinationId,
                destinationLabel = firstRail.destinationLabel,
                recentRoutes = recent,
            )
        } else {
            val ash = stations.firstOrNull { it.id == 1uL }
            val turk = stations.firstOrNull { it.titleEn.contains("Turkmenabat", ignoreCase = true) }
            ScheduleUiState(
                mode = TransportVertical.RAIL,
                originId = ash?.id?.toString() ?: "1",
                originLabel = ash?.let { stationName(it, repo.language.value) } ?: "Aşgabat",
                destinationId = turk?.id?.toString() ?: "2",
                destinationLabel = turk?.let { stationName(it, repo.language.value) } ?: "Türkmenabat",
                recentRoutes = recent,
            )
        }
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        val recent = vault.getRecentRoutes()
        val saved = recent.firstOrNull { it.mode == mode }
        if (saved != null) {
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = saved.originId,
                    originLabel = saved.originLabel,
                    destinationId = saved.destinationId,
                    destinationLabel = saved.destinationLabel,
                    schedules = emptyList(),
                    offers = emptyList(),
                    errorMessage = null,
                )
            }
        } else if (mode == TransportVertical.AIR) {
            val asb = airports.firstOrNull { it.code == "ASB" } ?: airports.firstOrNull()
            val krw = airports.firstOrNull { it.code == "KRW" } ?: airports.lastOrNull()
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = asb?.code ?: "ASB",
                    originLabel = asb?.let { a -> airportName(a, repo.language.value) } ?: "Aşgabat (ASB)",
                    destinationId = krw?.code ?: "KRW",
                    destinationLabel = krw?.let { a -> airportName(a, repo.language.value) } ?: "Türkmenbaşy (KRW)",
                    schedules = emptyList(),
                    offers = emptyList(),
                    errorMessage = null,
                )
            }
        } else {
            val ash = stations.firstOrNull { it.id == 1uL }
            val turk = stations.firstOrNull { it.titleEn.contains("Turkmenabat", ignoreCase = true) }
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = ash?.id?.toString() ?: "1",
                    originLabel = ash?.let { s -> stationName(s, repo.language.value) } ?: "Aşgabat",
                    destinationId = turk?.id?.toString() ?: "2",
                    destinationLabel = turk?.let { s -> stationName(s, repo.language.value) } ?: "Türkmenabat",
                    schedules = emptyList(),
                    offers = emptyList(),
                    errorMessage = null,
                )
            }
        }
    }

    fun selectTab(tab: ScheduleTabKind) {
        _uiState.update { it.copy(tab = tab, errorMessage = null) }
    }

    fun updateDate(isoDate: String) {
        _uiState.update { it.copy(travelDateIso = isoDate, errorMessage = null) }
    }

    fun swapLocations() {
        _uiState.update {
            it.copy(
                originId = it.destinationId,
                originLabel = it.destinationLabel,
                destinationId = it.originId,
                destinationLabel = it.originLabel,
                errorMessage = null,
            )
        }
    }

    fun openPicker(target: PickerTarget) {
        _uiState.update { it.copy(pickerTarget = target) }
    }

    fun closePicker() {
        _uiState.update { it.copy(pickerTarget = null) }
    }

    fun selectLocation(choice: LocationChoice) {
        val target = _uiState.value.pickerTarget ?: return
        _uiState.update {
            when (target) {
                PickerTarget.ORIGIN -> it.copy(
                    originId = choice.id,
                    originLabel = choice.title,
                    pickerTarget = null,
                )
                PickerTarget.DESTINATION -> it.copy(
                    destinationId = choice.id,
                    destinationLabel = choice.title,
                    pickerTarget = null,
                )
            }
        }
    }

    fun applyRecentRoute(route: RecentRouteRecord) {
        _uiState.update {
            it.copy(
                mode = route.mode,
                originId = route.originId,
                originLabel = route.originLabel,
                destinationId = route.destinationId,
                destinationLabel = route.destinationLabel,
                errorMessage = null,
            )
        }
    }

    fun getLocationChoices(): List<LocationChoice> {
        val lang = repo.language.value
        return if (_uiState.value.mode == TransportVertical.RAIL) {
            stations.map { s ->
                LocationChoice(
                    id = s.id.toString(),
                    title = stationName(s, lang),
                    subtitle = s.titleEn,
                )
            }
        } else {
            airports.map { a ->
                LocationChoice(
                    id = a.code,
                    title = airportName(a, lang),
                    subtitle = a.cityEn,
                )
            }
        }
    }

    fun search() {
        val s = _uiState.value
        if (s.originId.isBlank() || s.destinationId.isBlank()) return
        if (s.originId == s.destinationId) {
            _uiState.update { it.copy(errorMessage = "Origin and destination must differ") }
            return
        }
        vault.pushRecentRoute(
            RecentRouteRecord(
                mode = s.mode,
                originId = s.originId,
                originLabel = s.originLabel,
                destinationId = s.destinationId,
                destinationLabel = s.destinationLabel,
            ),
        )
        _uiState.update {
            it.copy(
                loading = true,
                errorMessage = null,
                recentRoutes = vault.getRecentRoutes(),
            )
        }
        viewModelScope.launch {
            if (s.tab == ScheduleTabKind.AVAILABILITY) {
                repo.searchAvailability(
                    mode = s.mode,
                    origin = s.originId,
                    destination = s.destinationId,
                    travelDate = s.travelDateIso,
                ).onSuccess { list ->
                    _uiState.update { it.copy(loading = false, offers = list) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(loading = false, errorMessage = classifyFfiError(err).message)
                    }
                }
            } else {
                repo.searchSchedules(
                    mode = s.mode,
                    origin = s.originId,
                    destination = s.destinationId,
                    departureDate = s.travelDateIso,
                ).onSuccess { list ->
                    _uiState.update { it.copy(loading = false, schedules = list) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(loading = false, errorMessage = classifyFfiError(err).message)
                    }
                }
            }
        }
    }

    fun buildPrefill(serviceNumber: String = "", departureTime: String = ""): SchedulePrefill {
        val s = _uiState.value
        return SchedulePrefill(
            mode = s.mode,
            originId = s.originId,
            originLabel = s.originLabel,
            destinationId = s.destinationId,
            destinationLabel = s.destinationLabel,
            travelDateIso = s.travelDateIso,
            serviceNumber = serviceNumber,
            departureTime = departureTime,
        )
    }

    private fun stationName(s: FfiStation, lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> s.titleTm.ifBlank { s.titleEn }
        AppLanguage.RU -> s.titleRu.ifBlank { s.titleEn }
        AppLanguage.EN -> s.titleEn.ifBlank { s.titleTm }
    }

    private fun airportName(a: FfiAirport, lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> "${a.cityTk.ifBlank { a.titleTk }} (${a.code})"
        AppLanguage.RU -> "${a.cityRu.ifBlank { a.titleRu }} (${a.code})"
        AppLanguage.EN -> "${a.cityEn.ifBlank { a.titleEn }} (${a.code})"
    }
}
