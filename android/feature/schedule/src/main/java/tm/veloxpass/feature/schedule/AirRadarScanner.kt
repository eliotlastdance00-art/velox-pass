package tm.veloxpass.feature.schedule

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical

private val PRICE_TMT_RE = Regex("(\\d+)\\s+TMT")
private val SEATS_COUNT_RE = Regex("(\\d+)\\s+seats")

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
    val liveByDate = mutableMapOf<String, ScheduleEntryDomain>()
    val monthSeeds = dates.distinctBy { it.take(7) }
    for (seedDate in monthSeeds) {
        if (!currentCoroutineContext().isActive) return
        val monthRes = withTimeoutOrNull(18_000L) {
            repo.searchSchedules(
                mode = TransportVertical.AIR,
                origin = originId,
                destination = destinationId,
                departureDate = seedDate,
            )
        }
        monthRes?.onSuccess { entries ->
            for (entry in entries) {
                if (entry.summaryNote != null && entry.departureTime.length >= 10) {
                    liveByDate[entry.departureTime.take(10)] = entry
                }
            }
        }
    }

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

    val verifyIndices = mutableListOf<Int>()
    for ((idx, dateIso) in dates.withIndex()) {
        val entry = liveByDate[dateIso]
        if (entry == null) {
            onDayUpdate(idx, SeatRadarDay(dateIso = dateIso, loading = false, hasSeats = false, totalSeats = 0), false)
        } else {
            val note = entry.summaryNote.orEmpty()
            val price = PRICE_TMT_RE.find(note)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val seats = SEATS_COUNT_RE.find(note)?.groupValues?.getOrNull(1)?.toIntOrNull()
            onDayUpdate(
                idx,
                SeatRadarDay(
                    dateIso = dateIso,
                    loading = true,
                    hasSeats = (seats ?: 1) > 0,
                    totalSeats = seats,
                    minPriceTmt = price,
                ),
                false,
            )
            verifyIndices += idx
        }
    }

    for (idx in verifyIndices) {
        if (!currentCoroutineContext().isActive) break
        val dateIso = dates[idx]
        val entry = liveByDate[dateIso]
        val res = withTimeoutOrNull(18_000L) {
            repo.searchAvailability(
                mode = TransportVertical.AIR,
                origin = originId,
                destination = destinationId,
                travelDate = dateIso,
            )
        } ?: Result.failure(IllegalStateException("timeout"))

        var abort = false
        val day = res.fold(
            onSuccess = { offers ->
                val hasSeats = offers.isNotEmpty()
                val minPriceTmt = offers
                    .filter { it.minPriceDirham > 0L }
                    .minOfOrNull { it.minPriceDirham.toDouble() / 100.0 }
                val totalSeats = offers.sumOf { it.availableCount }.takeIf { offers.isNotEmpty() } ?: 0
                SeatRadarDay(
                    dateIso = dateIso,
                    loading = false,
                    hasSeats = hasSeats,
                    totalSeats = totalSeats,
                    minPriceTmt = minPriceTmt,
                )
            },
            onFailure = { err ->
                val code = classifyFfiError(err).code
                if (code == AppErrorCode.RATE_LIMITED ||
                    code == AppErrorCode.OFFLINE ||
                    code == AppErrorCode.SESSION_EXPIRED ||
                    code == AppErrorCode.CAPTCHA_REQUIRED
                ) {
                    abort = true
                }
                val note = entry?.summaryNote.orEmpty()
                val price = PRICE_TMT_RE.find(note)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
                val seats = SEATS_COUNT_RE.find(note)?.groupValues?.getOrNull(1)?.toIntOrNull()
                SeatRadarDay(
                    dateIso = dateIso,
                    loading = false,
                    hasSeats = (seats ?: 0) > 0,
                    totalSeats = seats,
                    minPriceTmt = price,
                    failed = seats == null,
                )
            },
        )
        onDayUpdate(idx, day, abort)
        if (abort) break
    }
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
            repo.searchAvailability(
                mode = mode,
                origin = originId,
                destination = destinationId,
                travelDate = dateIso,
            )
        } ?: Result.failure(IllegalStateException("timeout"))

        var abortRemaining = false
        val day = res.fold(
            onSuccess = { offers ->
                val hasSeats = offers.isNotEmpty()
                val minPriceTmt = offers
                    .filter { it.minPriceDirham > 0L }
                    .minOfOrNull { it.minPriceDirham.toDouble() / 100.0 }
                val totalSeats = if (mode == TransportVertical.AIR && offers.isNotEmpty()) {
                    offers.sumOf { it.availableCount }
                } else if (hasSeats) {
                    null
                } else {
                    0
                }
                SeatRadarDay(
                    dateIso = dateIso,
                    loading = false,
                    hasSeats = hasSeats,
                    totalSeats = totalSeats,
                    minPriceTmt = minPriceTmt,
                )
            },
            onFailure = { err ->
                val code = classifyFfiError(err).code
                if (code == AppErrorCode.RATE_LIMITED ||
                    code == AppErrorCode.OFFLINE ||
                    code == AppErrorCode.SESSION_EXPIRED ||
                    code == AppErrorCode.CAPTCHA_REQUIRED
                ) {
                    abortRemaining = true
                }
                SeatRadarDay(dateIso = dateIso, loading = false, failed = true)
            },
        )
        onDayUpdate(idx, day, abortRemaining)
        if (abortRemaining) break
    }
}
