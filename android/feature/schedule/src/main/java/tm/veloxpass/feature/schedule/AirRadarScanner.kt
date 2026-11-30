package tm.veloxpass.feature.schedule

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain

private val PRICE_TMT_RE = Regex("(\\d+)\\s+TMT")
private val SEATS_COUNT_RE = Regex("(\\d+)\\s+seats")

internal data class RadarNoteEstimate(
    val minPriceTmt: Double?,
    val seats: Int?,
)

internal fun parseRadarNote(note: String?): RadarNoteEstimate {
    val raw = note.orEmpty()
    return RadarNoteEstimate(
        minPriceTmt = PRICE_TMT_RE.find(raw)?.groupValues?.getOrNull(1)?.toDoubleOrNull(),
        seats = SEATS_COUNT_RE.find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull(),
    )
}

internal suspend fun scanRadarDays(
    repo: VeloxRepository,
    mode: TransportVertical,
    originId: String,
    destinationId: String,
    dates: List<String>,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    if (mode == TransportVertical.AIR) {
        scanAirRadarDays(repo, originId, destinationId, dates, onDayUpdate)
    } else {
        scanDirectAvailabilityDays(repo, mode, originId, destinationId, dates, onDayUpdate)
    }
}

private suspend fun scanAirRadarDays(
    repo: VeloxRepository,
    originId: String,
    destinationId: String,
    dates: List<String>,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    val liveByDate = fetchAirMonthMatrix(repo, originId, destinationId, dates)
    if (liveByDate.isEmpty()) {
        scanDirectAvailabilityDays(
            repo = repo,
            mode = TransportVertical.AIR,
            originId = originId,
            destinationId = destinationId,
            dates = dates,
            onDayUpdate = onDayUpdate,
        )
        return
    }

    val verifyIndices = seedAirMatrixDays(dates, liveByDate, onDayUpdate)
    for (idx in verifyIndices) {
        if (!currentCoroutineContext().isActive) break
        val dateIso = dates[idx]
        val (day, abort) = verifyAirDate(repo, originId, destinationId, dateIso, liveByDate[dateIso])
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
}

private suspend fun fetchAirMonthMatrix(
    repo: VeloxRepository,
    originId: String,
    destinationId: String,
    dates: List<String>,
): Map<String, ScheduleEntryDomain> {
    val liveByDate = mutableMapOf<String, ScheduleEntryDomain>()
    for (seedDate in dates.distinctBy { it.take(7) }) {
        if (!currentCoroutineContext().isActive) break
        val monthRes = withTimeoutOrNull(18_000L) {
            repo.searchSchedules(TransportVertical.AIR, originId, destinationId, seedDate)
        }
        monthRes?.onSuccess { entries ->
            entries.filter { it.summaryNote != null && it.departureTime.length >= 10 }
                .forEach { liveByDate[it.departureTime.take(10)] = it }
        }
    }
    return liveByDate
}

private fun seedAirMatrixDays(
    dates: List<String>,
    liveByDate: Map<String, ScheduleEntryDomain>,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
): List<Int> {
    val verifyIndices = mutableListOf<Int>()
    for ((idx, dateIso) in dates.withIndex()) {
        val entry = liveByDate[dateIso]
        if (entry == null) {
            val emptyDay = SeatRadarDay(
                dateIso = dateIso,
                loading = false,
                hasSeats = false,
                totalSeats = 0,
            )
            onDayUpdate(idx, emptyDay, false)
        } else {
            val est = parseRadarNote(entry.summaryNote)
            val seeded = SeatRadarDay(
                dateIso = dateIso,
                loading = true,
                hasSeats = (est.seats ?: 1) > 0,
                totalSeats = est.seats,
                minPriceTmt = est.minPriceTmt,
            )
            onDayUpdate(idx, seeded, false)
            verifyIndices += idx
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
        onSuccess = { offers -> buildOfferRadarDay(TransportVertical.AIR, dateIso, offers) to false },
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

private suspend fun scanDirectAvailabilityDays(
    repo: VeloxRepository,
    mode: TransportVertical,
    originId: String,
    destinationId: String,
    dates: List<String>,
    onDayUpdate: (index: Int, day: SeatRadarDay, abortRemaining: Boolean) -> Unit,
) {
    for ((idx, dateIso) in dates.withIndex()) {
        if (!currentCoroutineContext().isActive) break
        val res = withTimeoutOrNull(18_000L) {
            repo.searchAvailability(mode, originId, destinationId, dateIso)
        } ?: Result.failure(IllegalStateException("timeout"))

        var abort = false
        val day = res.fold(
            onSuccess = { offers -> buildOfferRadarDay(mode, dateIso, offers) },
            onFailure = { err ->
                abort = shouldAbortRadar(err)
                SeatRadarDay(dateIso = dateIso, loading = false, failed = true)
            },
        )
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
}

private fun buildOfferRadarDay(
    mode: TransportVertical,
    dateIso: String,
    offers: List<TripOfferDomain>,
): SeatRadarDay {
    val hasSeats = offers.isNotEmpty()
    val minPrice = offers
        .filter { it.minPriceDirham > 0L }
        .minOfOrNull { it.minPriceDirham.toDouble() / 100.0 }
    val seats = when {
        mode == TransportVertical.AIR && hasSeats -> offers.sumOf { it.availableCount }
        hasSeats -> null
        else -> 0
    }
    return SeatRadarDay(
        dateIso = dateIso,
        loading = false,
        hasSeats = hasSeats,
        totalSeats = seats,
        minPriceTmt = minPrice,
    )
}

private fun shouldAbortRadar(err: Throwable): Boolean =
    when (classifyFfiError(err).code) {
        AppErrorCode.RATE_LIMITED,
        AppErrorCode.OFFLINE,
        AppErrorCode.SESSION_EXPIRED,
        AppErrorCode.CAPTCHA_REQUIRED,
        -> true
        else -> false
    }
