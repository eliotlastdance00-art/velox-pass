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
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.designsystem.LocationChoice
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.security.SettingsStore
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

enum class ScheduleTabKind {
    AVAILABILITY,
    TIMETABLE,
}

data class SeatRadarDay(
    val dateIso: String,
    val loading: Boolean = false,
    val hasSeats: Boolean = false,
    val totalSeats: Int? = null,
    val minPriceTmt: Double? = null,
    val failed: Boolean = false,
)

data class ScheduleUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val tab: ScheduleTabKind = ScheduleTabKind.AVAILABILITY,
    val originId: String = "",
    val originLabel: String = "",
    val destinationId: String = "",
    val destinationLabel: String = "",
    val travelDateIso: String = LocalDate.now(ZoneId.of("Asia/Ashgabat")).plusDays(1).toString(),
    val returnDateIso: String = "",
    val recentRoutes: List<RecentRouteRecord> = emptyList(),
    val schedules: List<ScheduleEntryDomain> = emptyList(),
    val offers: List<TripOfferDomain> = emptyList(),
    val railLiveTrips: List<RailLiveTripAvailabilityDomain> = emptyList(),
    val radarDays: List<SeatRadarDay> = emptyList(),
    val radarScanning: Boolean = false,
    val hasSearched: Boolean = false,
    val loading: Boolean = false,
    val isCachedOffline: Boolean = false,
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
    private val settings: SettingsStore,
) : ViewModel() {

    private val ashgabatZone = ZoneId.of("Asia/Ashgabat")
    private val stations: List<StationItem> by lazy { repo.allStations() }
    private var radarJob: Job? = null

    private fun airports(): List<AirportItem> = repo.allAirports()

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()
    val language: StateFlow<AppLanguage> = repo.language

    private fun defaultRailRoute(): Quad {
        val ash = stations.firstOrNull { it.id == 17L }
            ?: stations.firstOrNull { it.titleEn.contains("Ashgabat", ignoreCase = true) }
        val tmb = stations.firstOrNull { it.id == 4L }
            ?: stations.firstOrNull { it.titleEn.contains("Turkmenbashy", ignoreCase = true) }
        val lang = repo.language.value
        return Quad(
            ash?.id?.toString() ?: "17",
            ash?.localizedTitle(lang) ?: "Aşgabat",
            tmb?.id?.toString() ?: "4",
            tmb?.localizedTitle(lang) ?: "Türkmenbaşy",
        )
    }

    private data class Quad(val a: String, val b: String, val c: String, val d: String)

    private fun createInitialState(): ScheduleUiState {
        val recent = settings.getRecentRoutes()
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
            val (oId, oLbl, dId, dLbl) = defaultRailRoute()
            ScheduleUiState(
                mode = TransportVertical.RAIL,
                originId = oId,
                originLabel = oLbl,
                destinationId = dId,
                destinationLabel = dLbl,
                recentRoutes = recent,
            )
        }
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        radarJob?.cancel()
        val recent = settings.getRecentRoutes()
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
                    railLiveTrips = emptyList(),
                    radarDays = emptyList(),
                    radarScanning = false,
                    hasSearched = false,
                    isCachedOffline = false,
                    errorMessage = null,
                )
            }
        } else if (mode == TransportVertical.AIR) {
            val currentAirports = airports()
            val asb = currentAirports.firstOrNull { it.code == "ASB" } ?: currentAirports.firstOrNull()
            val krw = currentAirports.firstOrNull { it.code == "KRW" } ?: currentAirports.lastOrNull()
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = asb?.code ?: "ASB",
                    originLabel = asb?.localizedLabel(repo.language.value) ?: "Aşgabat (ASB)",
                    destinationId = krw?.code ?: "KRW",
                    destinationLabel = krw?.localizedLabel(repo.language.value) ?: "Türkmenbaşy (KRW)",
                    schedules = emptyList(),
                    offers = emptyList(),
                    railLiveTrips = emptyList(),
                    radarDays = emptyList(),
                    radarScanning = false,
                    hasSearched = false,
                    isCachedOffline = false,
                    errorMessage = null,
                )
            }
            viewModelScope.launch { repo.refreshAirports() }
        } else {
            val (oId, oLbl, dId, dLbl) = defaultRailRoute()
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = oId,
                    originLabel = oLbl,
                    destinationId = dId,
                    destinationLabel = dLbl,
                    schedules = emptyList(),
                    offers = emptyList(),
                    railLiveTrips = emptyList(),
                    radarDays = emptyList(),
                    radarScanning = false,
                    hasSearched = false,
                    isCachedOffline = false,
                    errorMessage = null,
                )
            }
        }
    }

    fun selectTab(tab: ScheduleTabKind) {
        _uiState.update { it.copy(tab = tab, isCachedOffline = false, errorMessage = null) }
    }

    fun updateDate(isoDate: String) {
        _uiState.update { st ->
            val clearedReturn = if (st.returnDateIso.isNotBlank() && st.returnDateIso < isoDate) "" else st.returnDateIso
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
            when (target) {
                PickerTarget.ORIGIN -> it.copy(
                    originId = choice.id,
                    originLabel = choice.title,
                    radarDays = emptyList(),
                    pickerTarget = null,
                )
                PickerTarget.DESTINATION -> it.copy(
                    destinationId = choice.id,
                    destinationLabel = choice.title,
                    radarDays = emptyList(),
                    pickerTarget = null,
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
            )
        }
    }

    fun getLocationChoices(): List<LocationChoice> {
        val lang = repo.language.value
        return if (_uiState.value.mode == TransportVertical.RAIL) {
            stations.map { LocationChoice(it.id.toString(), it.localizedTitle(lang), it.titleEn) }
        } else {
            airports().map { LocationChoice(it.code, it.localizedLabel(lang), it.cityEn) }
        }
    }

    fun todayAshgabat(): LocalDate = LocalDate.now(ashgabatZone)

    fun cancelRadarScan() {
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
        if (s.mode != TransportVertical.RAIL) return
        if (s.originId.isBlank() || s.destinationId.isBlank() || s.originId == s.destinationId) return

        val baseDate = runCatching { LocalDate.parse(s.travelDateIso) }.getOrElse { todayAshgabat().plusDays(1) }
        val dates = (0L..4L).map { baseDate.plusDays(it).toString() }
        radarJob?.cancel()
        _uiState.update {
            it.copy(
                radarScanning = true,
                radarDays = dates.map { d -> SeatRadarDay(dateIso = d, loading = true) },
            )
        }
        radarJob = viewModelScope.launch(Dispatchers.IO) {
            for ((idx, dateIso) in dates.withIndex()) {
                if (!isActive) break
                val res = withTimeoutOrNull(18_000L) {
                    repo.searchAvailability(
                        mode = TransportVertical.RAIL,
                        origin = s.originId,
                        destination = s.destinationId,
                        travelDate = dateIso,
                    )
                } ?: Result.failure(IllegalStateException("timeout"))

                var abortRemaining = false
                _uiState.update { cur ->
                    val nextList = cur.radarDays.toMutableList()
                    if (idx in nextList.indices) {
                        nextList[idx] = res.fold(
                            onSuccess = { offers ->
                                val hasSeats = offers.isNotEmpty()
                                val minPriceTmt = offers
                                    .filter { it.minPriceDirham > 0L }
                                    .minOfOrNull { it.minPriceDirham.toDouble() / 100.0 }
                                SeatRadarDay(
                                    dateIso = dateIso,
                                    loading = false,
                                    hasSeats = hasSeats,
                                    totalSeats = if (hasSeats) null else 0,
                                    minPriceTmt = minPriceTmt,
                                )
                            },
                            onFailure = { err ->
                                val code = classifyFfiError(err).code
                                if (code == AppErrorCode.RATE_LIMITED ||
                                    code == AppErrorCode.OFFLINE ||
                                    code == AppErrorCode.SESSION_EXPIRED
                                ) {
                                    abortRemaining = true
                                }
                                SeatRadarDay(dateIso = dateIso, loading = false, failed = true)
                            },
                        )
                    }
                    if (abortRemaining) {
                        for (remIdx in (idx + 1) until nextList.size) {
                            nextList[remIdx] = nextList[remIdx].copy(loading = false, failed = true)
                        }
                    }
                    cur.copy(radarDays = nextList)
                }
                if (abortRemaining) break
            }
            _uiState.update { it.copy(radarScanning = false) }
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
            if (s.tab == ScheduleTabKind.AVAILABILITY && s.mode == TransportVertical.RAIL) {
                val srcId = s.originId.toLongOrNull() ?: 17L
                val dstId = s.destinationId.toLongOrNull() ?: 4L
                repo.checkRailLiveAvailability(srcId, dstId, s.travelDateIso)
                    .onSuccess { list ->
                        _uiState.update { it.copy(loading = false, railLiveTrips = list, offers = emptyList()) }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(loading = false, errorMessage = classifyFfiError(err).message)
                        }
                    }
            } else if (s.tab == ScheduleTabKind.AVAILABILITY) {
                repo.searchAvailability(
                    mode = s.mode,
                    origin = s.originId,
                    destination = s.destinationId,
                    travelDate = s.travelDateIso,
                    returnDate = s.returnDateIso.takeIf { s.mode == TransportVertical.AIR && it.isNotBlank() },
                ).onSuccess { list ->
                    _uiState.update { it.copy(loading = false, offers = list, railLiveTrips = emptyList()) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(loading = false, errorMessage = classifyFfiError(err).message)
                    }
                }
            } else if (s.mode == TransportVertical.AIR) {
                val routeKey = "${s.mode.name}:${s.originId}:${s.destinationId}"
                val timetable = repo.getAirTimetable(s.originId, s.destinationId, s.travelDateIso)
                    .ifEmpty { repo.getAirTimetable(s.originId, s.destinationId, null) }
                repo.searchSchedules(
                    mode = s.mode,
                    origin = s.originId,
                    destination = s.destinationId,
                    departureDate = s.travelDateIso,
                ).onSuccess { liveList ->
                    val dayNote = liveList.firstOrNull { it.departureTime == s.travelDateIso }?.summaryNote
                    val merged = if (timetable.isNotEmpty()) {
                        timetable.map { row ->
                            if (dayNote != null) row.copy(summaryNote = dayNote) else row
                        }
                    } else {
                        liveList
                    }
                    settings.saveCachedSchedules(routeKey, merged)
                    _uiState.update {
                        it.copy(loading = false, schedules = merged, isCachedOffline = false)
                    }
                }.onFailure { err ->
                    val fallback = timetable.ifEmpty { settings.getCachedSchedules(routeKey) }
                    _uiState.update {
                        it.copy(
                            loading = false,
                            schedules = fallback,
                            isCachedOffline = timetable.isEmpty() && fallback.isNotEmpty(),
                            errorMessage = if (timetable.isEmpty()) classifyFfiError(err).message else null,
                        )
                    }
                }
            } else {
                val routeKey = "${s.mode.name}:${s.originId}:${s.destinationId}"
                repo.searchSchedules(
                    mode = s.mode,
                    origin = s.originId,
                    destination = s.destinationId,
                    departureDate = s.travelDateIso,
                ).onSuccess { list ->
                    settings.saveCachedSchedules(routeKey, list)
                    _uiState.update {
                        it.copy(loading = false, schedules = list, isCachedOffline = false)
                    }
                }.onFailure { err ->
                    val cached = settings.getCachedSchedules(routeKey)
                    _uiState.update {
                        it.copy(
                            loading = false,
                            schedules = cached,
                            isCachedOffline = cached.isNotEmpty(),
                            errorMessage = classifyFfiError(err).message,
                        )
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
            returnDateIso = if (s.mode == TransportVertical.AIR) s.returnDateIso else "",
            serviceNumber = serviceNumber,
            departureTime = departureTime,
        )
    }
}
