package tm.veloxpass.feature.schedule

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.ScheduleSourceDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain

private val PRICE_TMT_RE = Regex("(\\d+)\\s+TMT")
private val SEATS_COUNT_RE = Regex("(\\d+)\\s+seats")
internal const val DAY_CACHE_TTL_MS = 90_000L

internal data class RadarNoteEstimate(
    val minPriceTmt: Double?,
    val seats: Int?,
)

internal data class CachedScheduleDay(
    val railLiveTrips: List<RailLiveTripAvailabilityDomain>? = null,
    val offers: List<TripOfferDomain>? = null,
    val totalSeats: Int? = null,
    val minPriceTmt: Double? = null,
    val cachedAtMs: Long = System.currentTimeMillis(),
) {
    fun isFresh(nowMs: Long = System.currentTimeMillis()): Boolean =
        (nowMs - cachedAtMs) <= DAY_CACHE_TTL_MS
}

internal fun parseRadarNote(note: String?): RadarNoteEstimate {
    val raw = note.orEmpty()
    return RadarNoteEstimate(
        minPriceTmt = PRICE_TMT_RE.find(raw)?.groupValues?.getOrNull(1)?.toDoubleOrNull(),
        seats = SEATS_COUNT_RE.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull(),
    )
}

internal fun buildRailRadarDay(
    dateIso: String,
    trips: List<RailLiveTripAvailabilityDomain>,
): SeatRadarDay {
    val totalSeats = trips.sumOf { trip -> trip.wagonClasses.sumOf { it.availableSeats } }
    val minPrice = trips
        .flatMap { it.wagonClasses }
        .filter { it.priceTmt > 0.0 }
        .minOfOrNull { it.priceTmt }
    return SeatRadarDay(
        dateIso = dateIso,
        loading = false,
        hasSeats = totalSeats > 0,
        totalSeats = totalSeats,
        minPriceTmt = minPrice,
        railLiveTrips = trips,
    )
}

internal fun prioritizedRadarIndices(
    dates: List<String>,
    preferredDateIso: String,
    seededDates: Set<String>,
): List<Int> {
    val unseeded = dates.indices.filter { dates[it] !in seededDates }
    val preferredIdx = unseeded.firstOrNull { dates[it] == preferredDateIso } ?: return unseeded
    return listOf(preferredIdx) + unseeded.filterNot { it == preferredIdx }
}

internal data class RadarScanRequest(
    val mode: TransportVertical,
    val originId: String,
    val destinationId: String,
    val dates: List<String>,
    val preferredDateIso: String,
    val seededDays: Map<String, CachedScheduleDay>,
)

internal suspend fun scanRadarDays(
    repo: VeloxRepository,
    req: RadarScanRequest,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    for ((idx, dateIso) in req.dates.withIndex()) {
        val cached = req.seededDays[dateIso]
        if (cached != null) {
            onDayUpdate(idx, cached.toRadarDay(dateIso), false)
        }
    }
    if (req.mode == TransportVertical.AIR) {
        scanAirRadarDays(repo, req, onDayUpdate)
    } else {
        scanRailRadarDays(repo, req, onDayUpdate)
    }
}

private fun CachedScheduleDay.toRadarDay(dateIso: String): SeatRadarDay =
    if (railLiveTrips != null) {
        buildRailRadarDay(dateIso, railLiveTrips)
    } else {
        val list = offers.orEmpty()
        SeatRadarDay(
            dateIso = dateIso,
            loading = false,
            hasSeats = list.isNotEmpty() || (totalSeats ?: 0) > 0,
            totalSeats = totalSeats,
            minPriceTmt = minPriceTmt,
            offers = list,
        )
    }

internal data class AirMonthMatrixResult(
    val entriesByDate: Map<String, ScheduleEntryDomain>,
    val authoritativeMonths: Set<String>,
    val aborted: Boolean = false,
)

private suspend fun scanAirRadarDays(
    repo: VeloxRepository,
    req: RadarScanRequest,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    val unseeded = req.dates.filter { it !in req.seededDays }
    if (unseeded.isEmpty()) return

    val matrix = fetchAirMonthMatrix(repo, req.originId, req.destinationId, unseeded)
    if (matrix.aborted) {
        for (idx in req.dates.indices) {
            if (req.dates[idx] !in req.seededDays) {
                onDayUpdate(idx, SeatRadarDay(dateIso = req.dates[idx], loading = false, failed = true), true)
                break
            }
        }
        return
    }
    if (matrix.authoritativeMonths.isEmpty()) {
        scanAirDirectDays(repo, req, onDayUpdate)
        return
    }

    val verifyIndices = seedAirMatrixDays(req.dates, matrix, req.seededDays.keys, req.preferredDateIso, onDayUpdate)
    for ((pos, idx) in verifyIndices.withIndex()) {
        if (!currentCoroutineContext().isActive) break
        if (pos > 0) delay(350L)
        val dateIso = req.dates[idx]
        val (day, abort) = verifyAirDate(repo, req.originId, req.destinationId, dateIso, matrix.entriesByDate[dateIso])
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
}

private suspend fun fetchAirMonthMatrix(
    repo: VeloxRepository,
    originId: String,
    destinationId: String,
    dates: List<String>,
): AirMonthMatrixResult {
    val liveByDate = mutableMapOf<String, ScheduleEntryDomain>()
    val authoritativeMonths = mutableSetOf<String>()
    for (seedDate in dates.distinctBy { it.take(7) }) {
        if (!currentCoroutineContext().isActive) break
        val monthRes = withTimeoutOrNull(18_000L) {
            repo.searchSchedules(TransportVertical.AIR, originId, destinationId, seedDate)
        }
        val err = monthRes?.exceptionOrNull()
        if (err != null && shouldAbortRadar(err)) {
            return AirMonthMatrixResult(liveByDate, authoritativeMonths, aborted = true)
        }
        val entries = monthRes?.getOrNull().orEmpty()
        // Only rows the provider actually returned may be treated as authoritative:
        // a bundled-timetable row says nothing about real seats (#146).
        val liveEntries = entries.filter {
            it.source == ScheduleSourceDomain.LIVE &&
                it.summaryNote != null &&
                it.departureTime.length >= 10
        }
        if (liveEntries.isNotEmpty() && !isStaticMatrix(entries)) {
            authoritativeMonths += seedDate.take(7)
            liveEntries.forEach { liveByDate[it.departureTime.take(10)] = it }
        }
    }
    return AirMonthMatrixResult(liveByDate, authoritativeMonths)
}

/** True when every row of a response came from the bundled timetable (#146). */
internal fun isStaticMatrix(entries: List<ScheduleEntryDomain>): Boolean =
    entries.isNotEmpty() && entries.all { it.source == ScheduleSourceDomain.STATIC }

internal fun seedAirMatrixDays(
    dates: List<String>,
    matrix: AirMonthMatrixResult,
    seededDates: Set<String>,
    preferredDateIso: String,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
): List<Int> {
    val verifyIndices = mutableListOf<Int>()
    for (idx in prioritizedRadarIndices(dates, preferredDateIso, seededDates)) {
        val dateIso = dates[idx]
        val entry = matrix.entriesByDate[dateIso]
        val monthKnown = dateIso.take(7) in matrix.authoritativeMonths
        if (entry == null && monthKnown) {
            val emptyDay = SeatRadarDay(
                dateIso = dateIso,
                loading = false,
                hasSeats = false,
                totalSeats = 0,
                offers = emptyList(),
            )
            onDayUpdate(idx, emptyDay, false)
        } else {
            val est = parseRadarNote(entry?.summaryNote)
            val shouldVerifyNow = !monthKnown || dateIso == preferredDateIso
            val seeded = SeatRadarDay(
                dateIso = dateIso,
                loading = shouldVerifyNow,
                // No seat number means "unknown", not "seats available" (#146).
                hasSeats = (est.seats ?: 0) > 0,
                totalSeats = est.seats,
                minPriceTmt = est.minPriceTmt,
            )
            onDayUpdate(idx, seeded, false)
            if (shouldVerifyNow) verifyIndices += idx
        }
    }
    return verifyIndices
}

private suspend fun verifyAirDate(
    repo: VeloxRepository,
    originId: String,
    destinationId: String,
    dateIso: String,
    matrixEntry: ScheduleEntryDomain?,
): Pair<SeatRadarDay, Boolean> {
    val res = withTimeoutOrNull(18_000L) {
        repo.searchAvailability(TransportVertical.AIR, originId, destinationId, dateIso)
    } ?: Result.failure(IllegalStateException("timeout"))

    return res.fold(
        onSuccess = { offers -> buildAirOfferRadarDay(dateIso, offers) to false },
        onFailure = { err ->
            val abort = shouldAbortRadar(err)
            val est = parseRadarNote(matrixEntry?.summaryNote)
            val fallbackDay = SeatRadarDay(
                dateIso = dateIso,
                loading = false,
                hasSeats = (est.seats ?: 0) > 0,
                totalSeats = est.seats,
                minPriceTmt = est.minPriceTmt,
                failed = est.seats == null,
            )
            fallbackDay to abort
        },
    )
}

private suspend fun scanAirDirectDays(
    repo: VeloxRepository,
    req: RadarScanRequest,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    val indices = prioritizedRadarIndices(req.dates, req.preferredDateIso, req.seededDays.keys)
    for ((pos, idx) in indices.withIndex()) {
        if (!currentCoroutineContext().isActive) break
        if (pos > 0) delay(350L)
        val dateIso = req.dates[idx]
        val res = withTimeoutOrNull(18_000L) {
            repo.searchAvailability(TransportVertical.AIR, req.originId, req.destinationId, dateIso)
        } ?: Result.failure(IllegalStateException("timeout"))

        var abort = false
        val day = res.fold(
            onSuccess = { offers -> buildAirOfferRadarDay(dateIso, offers) },
            onFailure = { err ->
                abort = shouldAbortRadar(err)
                SeatRadarDay(dateIso = dateIso, loading = false, failed = true)
            },
        )
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
}

private suspend fun scanRailRadarDays(
    repo: VeloxRepository,
    req: RadarScanRequest,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    val srcId = req.originId.toLongOrNull() ?: 17L
    val dstId = req.destinationId.toLongOrNull() ?: 4L
    for (idx in prioritizedRadarIndices(req.dates, req.preferredDateIso, req.seededDays.keys)) {
        if (!currentCoroutineContext().isActive) break
        val dateIso = req.dates[idx]
        val res = withTimeoutOrNull(35_000L) {
            repo.checkRailLiveAvailability(srcId, dstId, dateIso)
        } ?: Result.failure(IllegalStateException("timeout"))

        var abort = false
        val day = res.fold(
            onSuccess = { trips -> buildRailRadarDay(dateIso, trips) },
            onFailure = { err ->
                abort = shouldAbortRadar(err)
                SeatRadarDay(dateIso = dateIso, loading = false, failed = true)
            },
        )
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
}

internal fun buildAirOfferRadarDay(
    dateIso: String,
    offers: List<TripOfferDomain>,
): SeatRadarDay {
    val hasSeats = offers.isNotEmpty()
    val minPrice = offers
        .filter { it.minPriceDirham > 0L }
        .minOfOrNull { it.minPriceDirham.toDouble() / 100.0 }
    val seats = if (hasSeats) offers.sumOf { it.availableCount } else 0
    return SeatRadarDay(
        dateIso = dateIso,
        loading = false,
        hasSeats = hasSeats,
        totalSeats = seats,
        minPriceTmt = minPrice,
        offers = offers,
    )
}

private fun shouldAbortRadar(err: Throwable): Boolean =
    when (classifyFfiError(err).code) {
        AppErrorCode.RATE_LIMITED,
        AppErrorCode.OFFLINE,
        AppErrorCode.SESSION_EXPIRED,
        AppErrorCode.CAPTCHA_REQUIRED,
        AppErrorCode.INVALID_CAPTCHA,
        -> true
        else -> false
    }
