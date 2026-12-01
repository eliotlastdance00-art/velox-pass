package tm.veloxpass.feature.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.designsystem.LocationChoice
import tm.veloxpass.core.designsystem.LocationGroup
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SettingsStore
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

@HiltViewModel
class ScheduleViewModel @Inject constructor(
    private val repo: VeloxRepository,
    private val settings: SettingsStore,
) : ViewModel() {

    private val ashgabatZone = ZoneId.of("Asia/Ashgabat")
    private val stations: List<StationItem> by lazy { repo.allStations() }
    private var radarJob: Job? = null
    private var radarScanSeq: Long = 0L

    private fun airports(): List<AirportItem> = repo.allAirports()

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()
    val language: StateFlow<AppLanguage> = repo.language

    private fun createInitialState(): ScheduleUiState {
        val recent = settings.getRecentRoutes()
        val firstRail = recent.firstOrNull { it.mode == TransportVertical.RAIL }
        val seed = if (firstRail != null) {
            RouteSeed(
                firstRail.originId,
                firstRail.originLabel,
                firstRail.destinationId,
                firstRail.destinationLabel,
            )
        } else {
            defaultRailRoute(stations, repo.language.value)
        }
        return ScheduleUiState(
            mode = TransportVertical.RAIL,
            originId = seed.originId,
            originLabel = seed.originLabel,
            destinationId = seed.destinationId,
            destinationLabel = seed.destinationLabel,
            recentRoutes = recent,
        )
    }

    private fun isAirInternational(mode: TransportVertical, originId: String, destId: String): Boolean {
        if (mode != TransportVertical.AIR) return false
        val ports = airports()
        val orig = ports.firstOrNull { it.code.equals(originId, ignoreCase = true) }
        val dst = ports.firstOrNull { it.code.equals(destId, ignoreCase = true) }
        return (orig != null && !orig.isDomestic) || (dst != null && !dst.isDomestic)
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        cancelRadarScan()
        val recent = settings.getRecentRoutes()
        val saved = recent.firstOrNull { it.mode == mode }
        val lang = repo.language.value
        val seed = when {
            saved != null -> RouteSeed(
                saved.originId,
                saved.originLabel,
                saved.destinationId,
                saved.destinationLabel,
            )
            mode == TransportVertical.AIR -> defaultAirRoute(airports(), lang)
            else -> defaultRailRoute(stations, lang)
        }
        _uiState.update {
            it.copy(
                mode = mode,
                originId = seed.originId,
                originLabel = seed.originLabel,
                destinationId = seed.destinationId,
                destinationLabel = seed.destinationLabel,
                schedules = emptyList(),
                offers = emptyList(),
                railLiveTrips = emptyList(),
                radarDays = emptyList(),
                radarScanning = false,
                hasSearched = false,
                isCachedOffline = false,
                errorMessage = null,
                isInternationalAir = isAirInternational(mode, seed.originId, seed.destinationId),
            )
        }
        if (saved == null && mode == TransportVertical.AIR) {
            viewModelScope.launch { repo.refreshAirports() }
        }
    }

    fun selectTab(tab: ScheduleTabKind) {
        _uiState.update { it.copy(tab = tab, isCachedOffline = false, errorMessage = null) }
    }

    fun updateDate(isoDate: String) {
        _uiState.update { st ->
            val clearedReturn = if (st.returnDateIso.isNotBlank() && st.returnDateIso < isoDate) {
                ""
            } else {
                st.returnDateIso
            }
            st.copy(travelDateIso = isoDate, returnDateIso = clearedReturn, errorMessage = null)
        }
    }

    fun updateReturnDate(isoDate: String) {
        _uiState.update { it.copy(returnDateIso = isoDate, errorMessage = null) }
    }

    fun swapLocations() {
        cancelRadarScan()
        _uiState.update {
            it.copy(
                originId = it.destinationId,
                originLabel = it.destinationLabel,
                destinationId = it.originId,
                destinationLabel = it.originLabel,
                radarDays = emptyList(),
                isInternationalAir = isAirInternational(it.mode, it.destinationId, it.originId),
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
        cancelRadarScan()
        _uiState.update {
            val nextOrig = if (target == PickerTarget.ORIGIN) choice.id else it.originId
            val nextDest = if (target == PickerTarget.DESTINATION) choice.id else it.destinationId
            when (target) {
                PickerTarget.ORIGIN -> it.copy(
                    originId = choice.id,
                    originLabel = choice.title,
                    radarDays = emptyList(),
                    pickerTarget = null,
                    isInternationalAir = isAirInternational(it.mode, nextOrig, nextDest),
                )
                PickerTarget.DESTINATION -> it.copy(
                    destinationId = choice.id,
                    destinationLabel = choice.title,
                    radarDays = emptyList(),
                    pickerTarget = null,
                    isInternationalAir = isAirInternational(it.mode, nextOrig, nextDest),
                )
            }
        }
    }

    fun applyRecentRoute(route: RecentRouteRecord) {
        cancelRadarScan()
        _uiState.update {
            it.copy(
                mode = route.mode,
                originId = route.originId,
                originLabel = route.originLabel,
                destinationId = route.destinationId,
                destinationLabel = route.destinationLabel,
                radarDays = emptyList(),
                errorMessage = null,
                isInternationalAir = isAirInternational(route.mode, route.originId, route.destinationId),
            )
        }
    }

    fun getLocationChoices(): List<LocationChoice> {
        val lang = repo.language.value
        return if (_uiState.value.mode == TransportVertical.RAIL) {
            stations.map { LocationChoice(it.id.toString(), it.localizedTitle(lang), it.titleEn) }
        } else {
            airports().map {
                LocationChoice(
                    id = it.code,
                    title = it.localizedLabel(lang),
                    subtitle = it.cityEn,
                    group = if (it.isDomestic) LocationGroup.DOMESTIC else LocationGroup.INTERNATIONAL,
                )
            }
        }
    }

    fun todayAshgabat(): LocalDate = LocalDate.now(ashgabatZone)

    fun cancelRadarScan() {
        radarScanSeq++
        radarJob?.cancel()
        radarJob = null
        _uiState.update { cur ->
            if (!cur.radarScanning) {
                cur
            } else {
                cur.copy(
                    radarScanning = false,
                    radarDays = cur.radarDays.map { day ->
                        if (day.loading) day.copy(loading = false, failed = true) else day
                    },
                )
            }
        }
    }

    fun scanFiveDayRadar() {
        val s = _uiState.value
        if (s.originId.isBlank() || s.destinationId.isBlank() || s.originId == s.destinationId) return

        val baseDate = runCatching { LocalDate.parse(s.travelDateIso) }.getOrElse { todayAshgabat().plusDays(1) }
        val dates = (0L..4L).map { baseDate.plusDays(it).toString() }
        radarJob?.cancel()
        val scanSeq = ++radarScanSeq
        _uiState.update {
            it.copy(
                radarScanning = true,
                radarDays = dates.map { d -> SeatRadarDay(dateIso = d, loading = true) },
            )
        }
        radarJob = viewModelScope.launch(Dispatchers.IO) {
            scanRadarDays(
                repo = repo,
                mode = s.mode,
                originId = s.originId,
                destinationId = s.destinationId,
                dates = dates,
            ) { idx, day, abortRemaining ->
                if (!isActive || scanSeq != radarScanSeq) return@scanRadarDays
                _uiState.update { cur ->
                    val nextList = cur.radarDays.toMutableList()
                    if (idx in nextList.indices) nextList[idx] = day
                    if (abortRemaining) {
                        for (remIdx in (idx + 1) until nextList.size) {
                            if (nextList[remIdx].loading) {
                                nextList[remIdx] = nextList[remIdx].copy(loading = false, failed = true)
                            }
                        }
                    }
                    cur.copy(radarDays = nextList)
                }
            }
            if (isActive && scanSeq == radarScanSeq) {
                _uiState.update { it.copy(radarScanning = false) }
            }
        }
    }

    fun search() {
        val s = _uiState.value
        if (s.originId.isBlank() || s.destinationId.isBlank()) return
        if (s.originId == s.destinationId) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.ROUTE_SAME)) }
            return
        }
        cancelRadarScan()
        settings.pushRecentRoute(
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
                hasSearched = true,
                errorMessage = null,
                recentRoutes = settings.getRecentRoutes(),
            )
        }
        viewModelScope.launch {
            executeScheduleSearch(
                state = s,
                repo = repo,
                settings = settings,
                onUpdate = _uiState::update,
            )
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
            returnDateIso = if (s.mode == TransportVertical.AIR) s.returnDateIso else "",
            serviceNumber = serviceNumber,
            departureTime = departureTime,
        )
    }
}
