package tm.veloxpass.feature.schedule

import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain

internal class ScheduleDayCache {
    private val cache = mutableMapOf<String, CachedScheduleDay>()

    fun key(mode: TransportVertical, originId: String, destId: String, dateIso: String): String =
        "${mode.name}|$originId|$destId|$dateIso"

    fun find(st: ScheduleUiState, dateIso: String, requireFresh: Boolean): CachedScheduleDay? {
        val k = key(st.mode, st.originId, st.destinationId, dateIso)
        val fromMap = synchronized(cache) { cache[k] }
        if (fromMap != null && (!requireFresh || fromMap.isFresh())) return fromMap
        val fromRadar = st.radarDays.firstOrNull { it.dateIso == dateIso } ?: return null
        if (fromRadar.railLiveTrips == null && fromRadar.offers == null) return null
        return CachedScheduleDay(
            railLiveTrips = fromRadar.railLiveTrips,
            offers = fromRadar.offers,
            totalSeats = fromRadar.totalSeats,
            minPriceTmt = fromRadar.minPriceTmt,
        )
    }

    fun put(
        mode: TransportVertical,
        originId: String,
        destId: String,
        dateIso: String,
        day: SeatRadarDay,
    ) {
        if (day.loading || day.failed) return
        if (day.railLiveTrips == null && day.offers == null) return
        synchronized(cache) {
            cache[key(mode, originId, destId, dateIso)] = CachedScheduleDay(
                railLiveTrips = day.railLiveTrips,
                offers = day.offers,
                totalSeats = day.totalSeats,
                minPriceTmt = day.minPriceTmt,
            )
        }
    }

    fun collectSeededDays(s: ScheduleUiState, dates: List<String>): Map<String, CachedScheduleDay> {
        val out = mutableMapOf<String, CachedScheduleDay>()
        val nowMs = System.currentTimeMillis()
        synchronized(cache) {
            dates.forEach { d ->
                val cached = cache[key(s.mode, s.originId, s.destinationId, d)]
                if (cached != null && cached.isFresh(nowMs)) out[d] = cached
            }
        }
        val activeCanSeed = s.tab == ScheduleTabKind.AVAILABILITY &&
            s.travelDateIso in dates &&
            s.hasSearched &&
            s.errorMessage == null &&
            s.returnDateIso.isBlank() &&
            s.travelDateIso !in out
        if (!activeCanSeed) return out

        if (s.mode == TransportVertical.RAIL) {
            val day = buildRailRadarDay(s.travelDateIso, s.railLiveTrips)
            out[s.travelDateIso] = CachedScheduleDay(
                railLiveTrips = s.railLiveTrips,
                totalSeats = day.totalSeats,
                minPriceTmt = day.minPriceTmt,
                cachedAtMs = nowMs,
            )
        } else if (s.mode == TransportVertical.AIR) {
            val day = buildAirOfferRadarDay(s.travelDateIso, s.offers)
            out[s.travelDateIso] = CachedScheduleDay(
                offers = s.offers,
                totalSeats = day.totalSeats,
                minPriceTmt = day.minPriceTmt,
                cachedAtMs = nowMs,
            )
        }
        return out
    }
}

internal fun applyRadarDayToState(
    cur: ScheduleUiState,
    idx: Int,
    day: SeatRadarDay,
    abortRemaining: Boolean,
): ScheduleUiState {
    val nextList = cur.radarDays.toMutableList()
    if (idx in nextList.indices) nextList[idx] = day
    if (abortRemaining) {
        for (remIdx in (idx + 1) until nextList.size) {
            if (nextList[remIdx].loading) {
                nextList[remIdx] = nextList[remIdx].copy(loading = false, failed = true)
            }
        }
    }
    val canPopulate = cur.travelDateIso == day.dateIso &&
        !day.loading &&
        !day.failed &&
        (day.railLiveTrips != null || day.offers != null)
    return when {
        canPopulate -> cur.copy(
            radarDays = nextList,
            railLiveTrips = day.railLiveTrips ?: cur.railLiveTrips,
            offers = day.offers ?: cur.offers,
            hasSearched = true,
            loading = false,
            errorMessage = null,
        )
        cur.travelDateIso == day.dateIso && cur.loading && !day.loading ->
            cur.copy(radarDays = nextList, loading = false)
        else -> cur.copy(radarDays = nextList)
    }
}

internal fun buildInitialScheduleState(
    stations: List<tm.veloxpass.core.model.StationItem>,
    settings: tm.veloxpass.core.security.SettingsStore,
    lang: tm.veloxpass.core.model.AppLanguage,
): ScheduleUiState {
    val recent = settings.getRecentRoutes()
    val firstRail = recent.firstOrNull { it.mode == TransportVertical.RAIL }
    val seed = if (firstRail != null) {
        RouteSeed(firstRail.originId, firstRail.originLabel, firstRail.destinationId, firstRail.destinationLabel)
    } else {
        defaultRailRoute(stations, lang)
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

internal fun isAirRouteInternational(
    mode: TransportVertical,
    originId: String,
    destId: String,
    airports: List<tm.veloxpass.core.model.AirportItem>,
): Boolean {
    if (mode != TransportVertical.AIR) return false
    val orig = airports.firstOrNull { it.code.equals(originId, ignoreCase = true) }
    val dst = airports.firstOrNull { it.code.equals(destId, ignoreCase = true) }
    return (orig != null && !orig.isDomestic) || (dst != null && !dst.isDomestic)
}

internal fun applyDateUpdateToState(
    st: ScheduleUiState,
    isoDate: String,
    dayCache: ScheduleDayCache,
): ScheduleUiState {
    val clearedReturn = if (st.returnDateIso.isNotBlank() && st.returnDateIso < isoDate) {
        ""
    } else {
        st.returnDateIso
    }
    val cached = dayCache.find(st, isoDate, requireFresh = true)
    return when {
        st.tab == ScheduleTabKind.AVAILABILITY && cached != null -> st.copy(
            travelDateIso = isoDate,
            returnDateIso = clearedReturn,
            railLiveTrips = cached.railLiveTrips.orEmpty(),
            offers = cached.offers.orEmpty(),
            hasSearched = true,
            loading = false,
            errorMessage = null,
        )
        st.tab == ScheduleTabKind.AVAILABILITY && st.hasSearched -> st.copy(
            travelDateIso = isoDate,
            returnDateIso = clearedReturn,
            railLiveTrips = emptyList(),
            offers = emptyList(),
            hasSearched = false,
            loading = false,
            errorMessage = null,
        )
        else -> st.copy(travelDateIso = isoDate, returnDateIso = clearedReturn, errorMessage = null)
    }
}

internal fun toRadarDayFromResult(
    dateIso: String,
    railTrips: List<RailLiveTripAvailabilityDomain>?,
    offers: List<TripOfferDomain>?,
): SeatRadarDay? = when {
    railTrips != null -> buildRailRadarDay(dateIso, railTrips)
    offers != null -> buildAirOfferRadarDay(dateIso, offers)
    else -> null
}
