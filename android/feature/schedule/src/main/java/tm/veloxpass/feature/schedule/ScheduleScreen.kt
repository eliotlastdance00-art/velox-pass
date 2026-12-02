package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
import tm.veloxpass.core.designsystem.LocationPickerDialog
import tm.veloxpass.core.designsystem.AirDiagnosticBanner
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class ScheduleStrings(
    val railLabel: String,
    val airLabel: String,
    val availabilityTab: String,
    val timetableTab: String,
    val originLabel: String,
    val destinationLabel: String,
    val searchBtn: String,
    val snipeBtn: String,
    val pickLocationTitle: String,
    val searchPlaceholder: String,
    val closeLabel: String,
    val emptyResults: String,
    val seatsLeftLabel: String,
)

@Composable
fun ScheduleScreen(
    strings: ScheduleStrings,
    onCreateSniperFromSchedule: (SchedulePrefill) -> Unit,
    onOpenCaptchaLab: (() -> Unit)? = null,
    viewModel: ScheduleViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }
    var showReturnDatePicker by remember { mutableStateOf(false) }

    state.pickerTarget?.let {
        LocationPickerDialog(
            title = strings.pickLocationTitle,
            searchHint = strings.searchPlaceholder,
            closeLabel = strings.closeLabel,
            items = viewModel.getLocationChoices(),
            onSelect = viewModel::selectLocation,
            onDismiss = viewModel::closePicker,
        )
    }

    if (showDatePicker) {
        ScheduleDatePickerDialog(
            seedIso = state.travelDateIso,
            minIso = null,
            closeLabel = strings.closeLabel,
            onPicked = viewModel::updateDate,
            onDismiss = { showDatePicker = false },
        )
    }

    if (showReturnDatePicker) {
        ScheduleDatePickerDialog(
            seedIso = state.returnDateIso.ifBlank { state.travelDateIso },
            minIso = state.travelDateIso,
            closeLabel = strings.closeLabel,
            onPicked = viewModel::updateReturnDate,
            onDismiss = { showReturnDatePicker = false },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TransportModeSwitcher(
                selected = state.mode,
                railLabel = strings.railLabel,
                airLabel = strings.airLabel,
                onSelect = viewModel::selectMode,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            ScheduleTabStrip(
                tab = state.tab,
                availabilityLabel = strings.availabilityTab,
                timetableLabel = strings.timetableTab,
                onSelect = viewModel::selectTab,
            )
        }
        item {
            ScheduleSearchCard(
                state = state,
                strings = strings,
                language = language,
                todayIso = viewModel.todayAshgabat(),
                onOpenOriginPicker = { viewModel.openPicker(PickerTarget.ORIGIN) },
                onOpenDestinationPicker = { viewModel.openPicker(PickerTarget.DESTINATION) },
                onSwapLocations = viewModel::swapLocations,
                onOpenDatePicker = { showDatePicker = true },
                onOpenReturnDatePicker = { showReturnDatePicker = true },
                onClearReturnDate = { viewModel.updateReturnDate("") },
                onSelectDate = viewModel::updateDate,
                onSearch = viewModel::search,
                onCreateSniper = { onCreateSniperFromSchedule(viewModel.buildPrefill()) },
            )
        }
        if (state.tab == ScheduleTabKind.AVAILABILITY) {
            item {
                FiveDaySeatRadarStrip(
                    days = state.radarDays,
                    selectedDate = state.travelDateIso,
                    scanning = state.radarScanning,
                    onScan = viewModel::scanFiveDayRadar,
                    onCancelScan = viewModel::cancelRadarScan,
                    onSelectDate = viewModel::selectRadarDate,
                )
            }
        }
        if (state.recentRoutes.isNotEmpty()) {
            item { RecentRoutesStrip(routes = state.recentRoutes, onApply = viewModel::applyRecentRoute) }
        }
        if (state.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan) }
        }
        if (state.isCachedOffline && state.tab == ScheduleTabKind.TIMETABLE && state.schedules.isNotEmpty()) {
            item { CachedOfflineBanner() }
        }
        state.errorMessage?.let { msg ->
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OfflineErrorCard(error = classifyUiMessage(ctx, msg), onRetry = viewModel::search)
                    if (state.mode == TransportVertical.AIR) {
                        AirDiagnosticBanner(diagnostic = state.airDiagnostic)
                        onOpenCaptchaLab?.let { openLab ->
                            TacticalSecondaryButton(
                                text = stringResource(R.string.captcha_lab_btn),
                                onClick = openLab,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
        scheduleResultsSection(
            state = state,
            strings = strings,
            onCreateSniper = { svc, dep ->
                onCreateSniperFromSchedule(viewModel.buildPrefill(serviceNumber = svc, departureTime = dep))
            },
        )
    }
}

@Composable
private fun ScheduleTabStrip(
    tab: ScheduleTabKind,
    availabilityLabel: String,
    timetableLabel: String,
    onSelect: (ScheduleTabKind) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0C0F14))
            .border(0.75.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        TabPill(
            label = availabilityLabel,
            selected = tab == ScheduleTabKind.AVAILABILITY,
            onClick = { onSelect(ScheduleTabKind.AVAILABILITY) },
            modifier = Modifier.weight(1f),
        )
        TabPill(
            label = timetableLabel,
            selected = tab == ScheduleTabKind.TIMETABLE,
            onClick = { onSelect(ScheduleTabKind.TIMETABLE) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RecentRoutesStrip(
    routes: List<RecentRouteRecord>,
    onApply: (RecentRouteRecord) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(routes) { rec ->
            val tag = if (rec.mode == TransportVertical.RAIL) "R" else "A"
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(0.75.dp, CyberPalette.Hairline),
                modifier = Modifier.clickable { onApply(rec) },
            ) {
                Text(
                    text = "$tag · ${rec.originLabel} → ${rec.destinationLabel}",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun CachedOfflineBanner() {
    CyberCard(borderColor = CyberPalette.Amber.copy(alpha = 0.5f)) {
        Text(
            text = stringResource(R.string.schedule_cached_offline),
            color = CyberPalette.Amber,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun LazyListScope.scheduleResultsSection(
    state: ScheduleUiState,
    strings: ScheduleStrings,
    onCreateSniper: (String, String) -> Unit,
) {
    when {
        state.tab == ScheduleTabKind.AVAILABILITY && state.mode == TransportVertical.RAIL ->
            railLiveResults(state, strings, onCreateSniper)
        state.tab == ScheduleTabKind.AVAILABILITY ->
            airOfferResults(state, strings, onCreateSniper)
        !state.loading && state.schedules.isEmpty() ->
            item { EmptyResultsCard(strings.emptyResults) }
        else ->
            items(state.schedules, key = { "${it.serviceNumber}_${it.departureTime}" }) { entry ->
                ScheduleTimetableCard(
                    entry = entry,
                    snipeLabel = strings.snipeBtn,
                    onSnipe = { onCreateSniper(entry.serviceNumber, entry.departureTime) },
                )
            }
    }
}

private fun LazyListScope.railLiveResults(
    state: ScheduleUiState,
    strings: ScheduleStrings,
    onCreateSniper: (String, String) -> Unit,
) {
    if (!state.loading && state.railLiveTrips.isEmpty()) {
        item {
            EmptySearchSniperPrompt(
                hasSearched = state.hasSearched,
                emptyResults = strings.emptyResults,
                promptRes = R.string.schedule_no_trains_snipe,
                snipeLabel = strings.snipeBtn,
                onSnipe = { onCreateSniper("", "") },
            )
        }
    } else {
        items(state.railLiveTrips, key = { it.tripId }) { trip ->
            RailLiveTripCard(
                trip = trip,
                seatsLeftLabel = strings.seatsLeftLabel,
                snipeLabel = strings.snipeBtn,
                onSnipe = { onCreateSniper(trip.trainRunNumber, trip.departureTime) },
            )
        }
    }
}

private fun LazyListScope.airOfferResults(
    state: ScheduleUiState,
    strings: ScheduleStrings,
    onCreateSniper: (String, String) -> Unit,
) {
    if (!state.loading && state.offers.isEmpty()) {
        item {
            EmptySearchSniperPrompt(
                hasSearched = state.hasSearched,
                emptyResults = strings.emptyResults,
                promptRes = R.string.schedule_no_flights_snipe,
                snipeLabel = strings.snipeBtn,
                onSnipe = { onCreateSniper("", "") },
            )
        }
    } else {
        items(state.offers, key = { it.offerId }) { offer ->
            TripOfferCard(
                offer = offer,
                seatsLeftLabel = strings.seatsLeftLabel,
                snipeLabel = strings.snipeBtn,
                onSnipe = { onCreateSniper(offer.serviceNumber, offer.departureTime) },
            )
        }
    }
}

@Composable
private fun EmptySearchSniperPrompt(
    hasSearched: Boolean,
    emptyResults: String,
    promptRes: Int,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    if (!hasSearched) {
        EmptyResultsCard(emptyResults)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EmptyResultsCard(emptyResults)
        TacticalPrimaryButton(
            text = stringResource(promptRes, snipeLabel),
            onClick = onSnipe,
            icon = CyberIcons.Bolt,
            containerColor = CyberPalette.Amber,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleDatePickerDialog(
    seedIso: String,
    minIso: String?,
    closeLabel: String,
    onPicked: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initialMs = runCatching {
        LocalDate.parse(seedIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialMs,
        selectableDates = FutureOrTodaySelectableDates,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        val pickedIso = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                        if (minIso == null || pickedIso >= minIso) onPicked(pickedIso)
                    }
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(closeLabel, color = CyberPalette.TextSecondary) }
        },
    ) {
        DatePicker(state = pickerState)
    }
}
