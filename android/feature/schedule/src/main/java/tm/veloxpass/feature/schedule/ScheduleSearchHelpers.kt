package tm.veloxpass.feature.schedule

import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.ScheduleSourceDomain
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SettingsStore

internal data class RouteSeed(
    val originId: String,
    val originLabel: String,
    val destinationId: String,
    val destinationLabel: String,
)

internal fun defaultRailRoute(
    stations: List<StationItem>,
    lang: AppLanguage,
): RouteSeed {
    val ash = stations.firstOrNull { it.id == 17L }
        ?: stations.firstOrNull { it.titleEn.contains("Ashgabat", ignoreCase = true) }
    val tmb = stations.firstOrNull { it.id == 4L }
        ?: stations.firstOrNull { it.titleEn.contains("Turkmenbashy", ignoreCase = true) }
    val (fallbackOrigin, fallbackDest) = when (lang) {
        AppLanguage.RU -> "Ашхабад" to "Туркменбаши"
        AppLanguage.EN -> "Ashgabat" to "Turkmenbashy"
        AppLanguage.TK -> "Aşgabat" to "Türkmenbaşy"
    }
    return RouteSeed(
        originId = ash?.id?.toString() ?: "17",
        originLabel = ash?.localizedTitle(lang) ?: fallbackOrigin,
        destinationId = tmb?.id?.toString() ?: "4",
        destinationLabel = tmb?.localizedTitle(lang) ?: fallbackDest,
    )
}

internal fun defaultAirRoute(
    airports: List<AirportItem>,
    lang: AppLanguage,
): RouteSeed {
    val asb = airports.firstOrNull { it.code == "ASB" } ?: airports.firstOrNull()
    val krw = airports.firstOrNull { it.code == "KRW" } ?: airports.lastOrNull()
    val (fallbackOrigin, fallbackDest) = when (lang) {
        AppLanguage.RU -> "Ашхабад (ASB)" to "Туркменбаши (KRW)"
        AppLanguage.EN -> "Ashgabat (ASB)" to "Turkmenbashy (KRW)"
        AppLanguage.TK -> "Aşgabat (ASB)" to "Türkmenbaşy (KRW)"
    }
    return RouteSeed(
        originId = asb?.code ?: "ASB",
        originLabel = asb?.localizedLabel(lang) ?: fallbackOrigin,
        destinationId = krw?.code ?: "KRW",
        destinationLabel = krw?.localizedLabel(lang) ?: fallbackDest,
    )
}

internal suspend fun executeScheduleSearch(
    state: ScheduleUiState,
    repo: VeloxRepository,
    settings: SettingsStore,
    onDayLoaded: (
        dateIso: String,
        railTrips: List<tm.veloxpass.core.model.RailLiveTripAvailabilityDomain>?,
        offers: List<tm.veloxpass.core.model.TripOfferDomain>?,
    ) -> Unit = { _, _, _ -> },
    onUpdate: ((ScheduleUiState) -> ScheduleUiState) -> Unit,
) {
    when {
        state.tab == ScheduleTabKind.AVAILABILITY && state.mode == TransportVertical.RAIL ->
            searchRailLive(state, repo, onDayLoaded, onUpdate)
        state.tab == ScheduleTabKind.AVAILABILITY ->
            searchAvailabilityOffers(state, repo, onDayLoaded, onUpdate)
        state.mode == TransportVertical.AIR ->
            searchAirTimetableWithLive(state, repo, settings, onUpdate)
        else ->
            searchRailTimetableWithCache(state, repo, settings, onUpdate)
    }
}

private suspend fun searchRailLive(
    state: ScheduleUiState,
    repo: VeloxRepository,
    onDayLoaded: (
        dateIso: String,
        railTrips: List<tm.veloxpass.core.model.RailLiveTripAvailabilityDomain>?,
        offers: List<tm.veloxpass.core.model.TripOfferDomain>?,
    ) -> Unit,
    onUpdate: ((ScheduleUiState) -> ScheduleUiState) -> Unit,
) {
    val srcId = state.originId.toLongOrNull() ?: 17L
    val dstId = state.destinationId.toLongOrNull() ?: 4L
    repo.checkRailLiveAvailability(srcId, dstId, state.travelDateIso)
        .onSuccess { list ->
            onDayLoaded(state.travelDateIso, list, null)
            onUpdate { it.copy(loading = false, railLiveTrips = list, offers = emptyList()) }
        }
        .onFailure { err ->
            onUpdate { it.copy(loading = false, errorMessage = classifyFfiError(err).message) }
        }
}

private suspend fun searchAvailabilityOffers(
    state: ScheduleUiState,
    repo: VeloxRepository,
    onDayLoaded: (
        dateIso: String,
        railTrips: List<tm.veloxpass.core.model.RailLiveTripAvailabilityDomain>?,
        offers: List<tm.veloxpass.core.model.TripOfferDomain>?,
    ) -> Unit,
    onUpdate: ((ScheduleUiState) -> ScheduleUiState) -> Unit,
) {
    val returnDate = state.returnDateIso.takeIf { state.mode == TransportVertical.AIR && it.isNotBlank() }
    repo.searchAvailability(
        mode = state.mode,
        origin = state.originId,
        destination = state.destinationId,
        travelDate = state.travelDateIso,
        returnDate = returnDate,
    ).onSuccess { list ->
        if (returnDate == null) {
            onDayLoaded(state.travelDateIso, null, list)
        }
        onUpdate { it.copy(loading = false, offers = list, railLiveTrips = emptyList(), airDiagnostic = null) }
    }.onFailure { err ->
        val diag = if (state.mode == TransportVertical.AIR) repo.getAirDiagnostic() else null
        onUpdate {
            it.copy(
                loading = false,
                errorMessage = classifyFfiError(err).message,
                airDiagnostic = diag,
            )
        }
    }
}

private suspend fun searchAirTimetableWithLive(
    state: ScheduleUiState,
    repo: VeloxRepository,
    settings: SettingsStore,
    onUpdate: ((ScheduleUiState) -> ScheduleUiState) -> Unit,
) {
    val routeKey = "${state.mode.name}:${state.originId}:${state.destinationId}"
    // The bundled timetable is only ever a *fallback*, so it is tagged as such (#146).
    val timetable = repo.getAirTimetable(state.originId, state.destinationId, state.travelDateIso)
        .ifEmpty { repo.getAirTimetable(state.originId, state.destinationId, null) }
        .map { it.copy(source = ScheduleSourceDomain.STATIC) }
    repo.searchSchedules(
        mode = state.mode,
        origin = state.originId,
        destination = state.destinationId,
        departureDate = state.travelDateIso,
    ).onSuccess { liveList ->
        val liveRows = liveList.filter { it.source == ScheduleSourceDomain.LIVE }
        val dayNote = liveRows.firstOrNull { it.departureTime == state.travelDateIso }?.summaryNote
        // A live seat note may enrich a timetable row, but the row stays STATIC
        // until the provider actually returns it (#146).
        val merged = if (liveRows.isEmpty()) {
            timetable
        } else if (timetable.isNotEmpty()) {
            timetable.map { row -> if (dayNote != null) row.copy(summaryNote = dayNote) else row }
        } else {
            liveRows
        }
        settings.saveCachedSchedules(routeKey, merged)
        onUpdate { it.copy(loading = false, schedules = merged, isCachedOffline = false, airDiagnostic = null) }
    }.onFailure { err ->
        val fallback = timetable.ifEmpty { settings.getCachedSchedules(routeKey) }
        val showError = timetable.isEmpty()
        onUpdate {
            it.copy(
                loading = false,
                schedules = fallback,
                isCachedOffline = showError && fallback.isNotEmpty(),
                errorMessage = if (showError) classifyFfiError(err).message else null,
                airDiagnostic = if (showError) repo.getAirDiagnostic() else null,
            )
        }
    }
}

private suspend fun searchRailTimetableWithCache(
    state: ScheduleUiState,
    repo: VeloxRepository,
    settings: SettingsStore,
    onUpdate: ((ScheduleUiState) -> ScheduleUiState) -> Unit,
) {
    val routeKey = "${state.mode.name}:${state.originId}:${state.destinationId}"
    repo.searchSchedules(
        mode = state.mode,
        origin = state.originId,
        destination = state.destinationId,
        departureDate = state.travelDateIso,
    ).onSuccess { list ->
        settings.saveCachedSchedules(routeKey, list)
        onUpdate { it.copy(loading = false, schedules = list, isCachedOffline = false) }
    }.onFailure { err ->
        val cached = settings.getCachedSchedules(routeKey)
        onUpdate {
            it.copy(
                loading = false,
                schedules = cached,
                isCachedOffline = cached.isNotEmpty(),
                errorMessage = classifyFfiError(err).message,
            )
        }
    }
}
