package tm.veloxpass.feature.schedule

import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import java.time.LocalDate
import java.time.ZoneId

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
    val railLiveTrips: List<RailLiveTripAvailabilityDomain>? = null,
    val offers: List<TripOfferDomain>? = null,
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
    val airDiagnostic: String? = null,
    val pickerTarget: PickerTarget? = null,
    val isInternationalAir: Boolean = false,
)

enum class PickerTarget {
    ORIGIN,
    DESTINATION,
}
