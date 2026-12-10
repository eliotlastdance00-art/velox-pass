package tm.veloxpass.feature.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.RailWagonAvailabilityDomain

class AirRadarScannerTest {
    @Test
    fun parsesPriceAndSeatCountsFromMonthMatrixSummaryNote() {
        val full = parseRadarNote("256 TMT · 12 seats")
        assertEquals(256.0, full.minPriceTmt ?: 0.0, 0.01)
        assertEquals(12, full.seats)

        val seatsOnly = parseRadarNote("4 seats")
        assertNull(seatsOnly.minPriceTmt)
        assertEquals(4, seatsOnly.seats)

        val empty = parseRadarNote(null)
        assertNull(empty.minPriceTmt)
        assertNull(empty.seats)
    }

    @Test
    fun buildsRailRadarDayWithSeatSumMinPriceAndCachedTrips() {
        val trip = RailLiveTripAvailabilityDomain(
            tripId = 101L,
            trainRunNumber = "606",
            source = "Aşgabat",
            destination = "Türkmenbaşy",
            departureTime = "17:50",
            arrivalTime = "08:02",
            travelTimeMin = 852,
            distanceKm = 557,
            wagonClasses = listOf(
                RailWagonAvailabilityDomain(2L, "Kupe", 15, 0, 15, 63.0),
                RailWagonAvailabilityDomain(5L, "VIP Kupe", 32, 16, 16, 128.0),
            ),
        )
        val day = buildRailRadarDay("2026-12-03", listOf(trip))
        assertTrue(day.hasSeats)
        assertFalse(day.loading)
        assertEquals(47, day.totalSeats)
        assertEquals(63.0, day.minPriceTmt ?: 0.0, 0.01)
        assertEquals(1, day.railLiveTrips?.size)
    }

    @Test
    fun prioritizesSelectedDateAndSkipsSeededDates() {
        val dates = listOf("2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06")
        val order = prioritizedRadarIndices(
            dates = dates,
            preferredDateIso = "2026-12-04",
            seededDates = setOf("2026-12-03"),
        )
        assertEquals(listOf(2, 0, 3, 4), order)
    }

    @Test
    fun scheduleDayCacheReusesCurrentAvailabilityAndUpdatesSelectedState() {
        val trip = RailLiveTripAvailabilityDomain(
            tripId = 202L,
            trainRunNumber = "606",
            source = "Aşgabat",
            destination = "Türkmenbaşy",
            departureTime = "17:50",
            arrivalTime = "08:02",
            travelTimeMin = 852,
            distanceKm = 557,
            wagonClasses = listOf(RailWagonAvailabilityDomain(2L, "Kupe", 12, 0, 12, 63.0)),
        )
        val cache = ScheduleDayCache()
        val state = ScheduleUiState(
            tab = ScheduleTabKind.AVAILABILITY,
            originId = "17",
            destinationId = "4",
            travelDateIso = "2026-12-03",
            hasSearched = true,
            railLiveTrips = listOf(trip),
            radarDays = listOf(
                SeatRadarDay("2026-12-02", loading = true),
                SeatRadarDay("2026-12-03", loading = true),
            ),
        )
        val seeded = cache.collectSeededDays(state, listOf("2026-12-02", "2026-12-03"))
        assertEquals(setOf("2026-12-03"), seeded.keys)
        assertEquals(12, seeded["2026-12-03"]?.totalSeats)

        val day2 = buildRailRadarDay("2026-12-02", listOf(trip))
        val selectedState = state.copy(travelDateIso = "2026-12-02", railLiveTrips = emptyList(), loading = true)
        val updated = applyRadarDayToState(selectedState, idx = 0, day = day2, abortRemaining = false)
        assertFalse(updated.loading)
        assertEquals(1, updated.railLiveTrips.size)
        assertEquals(12, updated.radarDays[0].totalSeats)
    }

    @Test
    fun airMonthMatrixOnlyQueuesPreferredDateForPerDayVerification() {
        val dates = listOf("2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05", "2026-12-06")
        val entries = dates.associateWith { d ->
            tm.veloxpass.core.model.ScheduleEntryDomain(
                mode = tm.veloxpass.core.model.TransportVertical.AIR,
                serviceNumber = "T5-101",
                originLabel = "ASB",
                destinationLabel = "KRW",
                departureTime = "${d}T08:00:00",
                arrivalTime = "${d}T09:00:00",
                durationLabel = "1h",
                operatingDays = emptyList(),
                summaryNote = "250 TMT · 8 seats",
            )
        }
        val updates = mutableMapOf<Int, SeatRadarDay>()
        val verify = seedAirMatrixDays(
            dates = dates,
            matrix = AirMonthMatrixResult(entries, authoritativeMonths = setOf("2026-12")),
            seededDates = emptySet(),
            preferredDateIso = "2026-12-03",
            onDayUpdate = { idx, day, _ -> updates[idx] = day },
        )
        assertEquals(listOf(1), verify)
        assertTrue(updates[1]?.loading == true)
        assertFalse(updates[0]?.loading == true)
        assertEquals(8, updates[0]?.totalSeats)
        assertEquals(250.0, updates[2]?.minPriceTmt ?: 0.0, 0.01)
    }

    /** #146: a bundled-timetable row must never be seeded as "seats available". */
    @Test
    fun aStaticScheduleRowWithoutSeatCountIsNotSeedAsAvailable() {
        val staticRow = tm.veloxpass.core.model.ScheduleEntryDomain(
            mode = tm.veloxpass.core.model.TransportVertical.AIR,
            serviceNumber = "T5-101",
            originLabel = "ASB",
            destinationLabel = "KEA",
            departureTime = "2026-12-02T08:00:00",
            arrivalTime = "2026-12-02T09:00:00",
            durationLabel = "1h",
            operatingDays = listOf("Tue"),
            summaryNote = "T5",
            source = tm.veloxpass.core.model.ScheduleSourceDomain.STATIC,
        )
        val updates = mutableMapOf<Int, SeatRadarDay>()
        seedAirMatrixDays(
            dates = listOf("2026-12-02"),
            matrix = AirMonthMatrixResult(
                mapOf("2026-12-02" to staticRow),
                authoritativeMonths = setOf("2026-12"),
            ),
            seededDates = emptySet(),
            preferredDateIso = "2026-12-02",
            onDayUpdate = { idx, day, _ -> updates[idx] = day },
        )
        assertFalse(updates[0]?.hasSeats ?: true)
        assertTrue(isStaticMatrix(listOf(staticRow)))
    }
}
