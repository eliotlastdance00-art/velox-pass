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
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.MultimodalCorridorMapper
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
    private val dayCache = ScheduleDayCache()
    private var radarJob: Job? = null
    private var searchJob: Job? = null
    private var radarScanSeq: Long = 0L

    private val _uiState = MutableStateFlow(
        buildInitialScheduleState(stations, settings, repo.language.value),
    )
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()
    val language: StateFlow<AppLanguage> = repo.language

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        cancelRadarScan()
        searchJob?.cancel()
        val recent = settings.getRecentRoutes()
        val saved = recent.firstOrNull { it.mode == mode }
        val lang = repo.language.value
        val ports = repo.allAirports()
        val seed = when {
            saved != null -> RouteSeed(saved.originId, saved.originLabel, saved.destinationId, saved.destinationLabel)
            mode == TransportVertical.AIR -> defaultAirRoute(ports, lang)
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
                loading = false,
                isCachedOffline = false,
                errorMessage = null,
                airDiagnostic = null,
                isInternationalAir = isAirRouteInternational(mode, seed.originId, seed.destinationId, ports),
            )
        }
        if (saved == null && mode == TransportVertical.AIR) {
            viewModelScope.launch { repo.refreshAirports() }
        }
    }

    fun selectTab(tab: ScheduleTabKind) {
        _uiState.update { it.copy(tab = tab, isCachedOffline = false, errorMessage = null, airDiagnostic = null) }
    }

    fun updateDate(isoDate: String) {
        _uiState.update { st -> applyDateUpdateToState(st, isoDate, dayCache) }
    }

    fun selectRadarDate(dateIso: String) {
        val st = _uiState.value
        val radarEntry = st.radarDays.firstOrNull { it.dateIso == dateIso }
        val cached = dayCache.find(st, dateIso, requireFresh = false)

        if (cached != null) {
            searchJob?.cancel()
            _uiState.update { cur ->
                cur.copy(
                    travelDateIso = dateIso,
                    railLiveTrips = cached.railLiveTrips.orEmpty(),
                    offers = cached.offers.orEmpty(),
                    hasSearched = true,
                    loading = false,
                    errorMessage = null,
                )
            }
            return
        }

        if (radarEntry?.loading == true) {
            searchJob?.cancel()
            _uiState.update { cur ->
                cur.copy(
                    travelDateIso = dateIso,
                    railLiveTrips = emptyList(),
                    offers = emptyList(),
                    hasSearched = true,
                    loading = true,
                    errorMessage = null,
                )
            }
            return
        }

        _uiState.update { it.copy(travelDateIso = dateIso, errorMessage = null) }
        launchSingleDateSearch(dateIso = dateIso, keepRadarActive = true)
    }

    fun updateReturnDate(isoDate: String) {
        _uiState.update { it.copy(returnDateIso = isoDate, errorMessage = null) }
    }

    fun swapLocations() {
        cancelRadarScan()
        searchJob?.cancel()
        val ports = repo.allAirports()
        _uiState.update {
            it.copy(
                originId = it.destinationId,
                originLabel = it.destinationLabel,
                destinationId = it.originId,
                destinationLabel = it.originLabel,
                radarDays = emptyList(),
                railLiveTrips = emptyList(),
                offers = emptyList(),
                hasSearched = false,
                loading = false,
                isInternationalAir = isAirRouteInternational(it.mode, it.destinationId, it.originId, ports),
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
        searchJob?.cancel()
        val ports = repo.allAirports()
        _uiState.update {
            val nextOrig = if (target == PickerTarget.ORIGIN) choice.id else it.originId
            val nextDest = if (target == PickerTarget.DESTINATION) choice.id else it.destinationId
            it.copy(
                originId = nextOrig,
                originLabel = if (target == PickerTarget.ORIGIN) choice.title else it.originLabel,
                destinationId = nextDest,
                destinationLabel = if (target == PickerTarget.DESTINATION) choice.title else it.destinationLabel,
                radarDays = emptyList(),
                railLiveTrips = emptyList(),
                offers = emptyList(),
                hasSearched = false,
                loading = false,
                pickerTarget = null,
                isInternationalAir = isAirRouteInternational(it.mode, nextOrig, nextDest, ports),
            )
        }
    }

    fun applyRecentRoute(route: RecentRouteRecord) {
        cancelRadarScan()
        searchJob?.cancel()
        val ports = repo.allAirports()
        _uiState.update {
            it.copy(
                mode = route.mode,
                originId = route.originId,
                originLabel = route.originLabel,
                destinationId = route.destinationId,
                destinationLabel = route.destinationLabel,
                radarDays = emptyList(),
                railLiveTrips = emptyList(),
                offers = emptyList(),
                hasSearched = false,
                loading = false,
                errorMessage = null,
                isInternationalAir = isAirRouteInternational(route.mode, route.originId, route.destinationId, ports),
            )
        }
    }

    fun getLocationChoices(): List<LocationChoice> {
        val lang = repo.language.value
        return if (_uiState.value.mode == TransportVertical.RAIL) {
            stations.map { LocationChoice(it.id.toString(), it.localizedTitle(lang), it.titleEn) }
        } else {
            repo.allAirports().map {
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
        val seededDays = dayCache.collectSeededDays(s, dates)
        radarJob?.cancel()
        val scanSeq = ++radarScanSeq
        _uiState.update {
            it.copy(
                radarScanning = true,
                radarDays = dates.map { d -> SeatRadarDay(dateIso = d, loading = d !in seededDays) },
            )
        }
        val scanRequest = RadarScanRequest(
            mode = s.mode,
            originId = s.originId,
            destinationId = s.destinationId,
            dates = dates,
            preferredDateIso = s.travelDateIso,
            seededDays = seededDays,
        )
        radarJob = viewModelScope.launch(Dispatchers.IO) {
            scanRadarDays(repo = repo, req = scanRequest) { idx, day, abortRemaining ->
                if (!isActive || scanSeq != radarScanSeq) return@scanRadarDays
                dayCache.put(s.mode, s.originId, s.destinationId, day.dateIso, day)
                _uiState.update { cur -> applyRadarDayToState(cur, idx, day, abortRemaining) }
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
        launchSingleDateSearch(dateIso = s.travelDateIso, keepRadarActive = false)
    }

    private fun launchSingleDateSearch(dateIso: String, keepRadarActive: Boolean) {
        val s = _uiState.value.copy(travelDateIso = dateIso)
        if (s.originId.isBlank() || s.destinationId.isBlank() || s.originId == s.destinationId) return
        settings.pushRecentRoute(
            RecentRouteRecord(s.mode, s.originId, s.originLabel, s.destinationId, s.destinationLabel),
        )
        _uiState.update {
            it.copy(
                travelDateIso = dateIso,
                loading = true,
                hasSearched = true,
                errorMessage = null,
                airDiagnostic = null,
                recentRoutes = settings.getRecentRoutes(),
            )
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            executeScheduleSearch(
                state = s,
                repo = repo,
                settings = settings,
                onDayLoaded = { loadedDate, railTrips, offers ->
                    val radarDay = toRadarDayFromResult(loadedDate, railTrips, offers) ?: return@executeScheduleSearch
                    dayCache.put(s.mode, s.originId, s.destinationId, loadedDate, radarDay)
                    _uiState.update { cur ->
                        if (cur.mode != s.mode || cur.originId != s.originId || cur.destinationId != s.destinationId) {
                            return@update cur
                        }
                        cur.copy(radarDays = cur.radarDays.map { if (it.dateIso == loadedDate) radarDay else it })
                    }
                },
                onUpdate = { transform ->
                    _uiState.update { cur ->
                        val updated = transform(cur)
                        if (!keepRadarActive || cur.travelDateIso == dateIso) updated else cur
                    }
                },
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

    fun switchToCrossModeCorridorAndSearch() {
        val s = _uiState.value
        val corridor = MultimodalCorridorMapper.findCrossModeCorridor(
            currentMode = s.mode,
            originId = s.originId,
            destinationId = s.destinationId,
        ) ?: return
        val lang = repo.language.value
        val ports = repo.allAirports()
        val (originLbl, destLbl) = if (corridor.targetMode == TransportVertical.RAIL) {
            val o = stations.firstOrNull { it.id.toString() == corridor.originId }?.localizedTitle(lang)
                ?: corridor.originId
            val d = stations.firstOrNull { it.id.toString() == corridor.destinationId }?.localizedTitle(lang)
                ?: corridor.destinationId
            o to d
        } else {
            val o = ports.firstOrNull { it.code == corridor.originId }?.localizedLabel(lang)
                ?: corridor.originId
            val d = ports.firstOrNull { it.code == corridor.destinationId }?.localizedLabel(lang)
                ?: corridor.destinationId
            o to d
        }
        cancelRadarScan()
        _uiState.update {
            it.copy(
                mode = corridor.targetMode,
                originId = corridor.originId,
                originLabel = originLbl,
                destinationId = corridor.destinationId,
                destinationLabel = destLbl,
                returnDateIso = "",
                isInternationalAir = false,
                radarDays = emptyList(),
                railLiveTrips = emptyList(),
                offers = emptyList(),
                errorMessage = null,
            )
        }
        search()
    }
}
