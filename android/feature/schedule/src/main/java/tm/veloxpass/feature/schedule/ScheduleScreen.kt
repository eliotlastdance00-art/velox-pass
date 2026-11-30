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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
import tm.veloxpass.core.designsystem.LocationPickerDialog
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.classifyUiMessage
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleScreen(
    strings: ScheduleStrings,
    onCreateSniperFromSchedule: (SchedulePrefill) -> Unit,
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
        val initialMs = runCatching {
            LocalDate.parse(state.travelDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMs,
            selectableDates = FutureOrTodaySelectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            viewModel.updateDate(picked.toString())
                        }
                        showDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(strings.closeLabel, color = CyberPalette.TextSecondary)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showReturnDatePicker) {
        val seedIso = state.returnDateIso.ifBlank { state.travelDateIso }
        val initialMs = runCatching {
            LocalDate.parse(seedIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialMs,
            selectableDates = FutureOrTodaySelectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { showReturnDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            val pickedIso = picked.toString()
                            if (pickedIso >= state.travelDateIso) {
                                viewModel.updateReturnDate(pickedIso)
                            }
                        }
                        showReturnDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showReturnDatePicker = false }) {
                    Text(strings.closeLabel, color = CyberPalette.TextSecondary)
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(androidx.compose.ui.graphics.Color(0xFF0C0F14))
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                TabPill(
                    label = strings.availabilityTab,
                    selected = state.tab == ScheduleTabKind.AVAILABILITY,
                    onClick = { viewModel.selectTab(ScheduleTabKind.AVAILABILITY) },
                    modifier = Modifier.weight(1f),
                )
                TabPill(
                    label = strings.timetableTab,
                    selected = state.tab == ScheduleTabKind.TIMETABLE,
                    onClick = { viewModel.selectTab(ScheduleTabKind.TIMETABLE) },
                    modifier = Modifier.weight(1f),
                )
            }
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
                    onSelectDate = { d ->
                        viewModel.updateDate(d)
                        viewModel.search()
                    },
                )
            }
        }

        if (state.recentRoutes.isNotEmpty()) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.recentRoutes) { rec ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = CyberPalette.ElevatedSurface,
                            border = BorderStroke(1.dp, CyberPalette.Hairline),
                            modifier = Modifier.clickable { viewModel.applyRecentRoute(rec) },
                        ) {
                            Text(
                                text = "${if (rec.mode == TransportVertical.RAIL) "R" else "A"} · ${rec.originLabel} → ${rec.destinationLabel}",
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        if (state.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan) }
        }

        if (state.isCachedOffline && state.tab == ScheduleTabKind.TIMETABLE && state.schedules.isNotEmpty()) {
            item {
                CyberCard(borderColor = CyberPalette.Amber.copy(alpha = 0.5f)) {
                    Text(
                        text = stringResource(R.string.schedule_cached_offline),
                        color = CyberPalette.Amber,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        state.errorMessage?.let { msg ->
            item {
                OfflineErrorCard(
                    error = classifyUiMessage(ctx, msg),
                    onRetry = viewModel::search,
                )
            }
        }

        if (state.tab == ScheduleTabKind.AVAILABILITY && state.mode == TransportVertical.RAIL) {
            if (!state.loading && state.railLiveTrips.isEmpty()) {
                item {
                    if (state.hasSearched) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            EmptyResultsCard(strings.emptyResults)
                            Button(
                                onClick = { onCreateSniperFromSchedule(viewModel.buildPrefill()) },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.schedule_no_trains_snipe, strings.snipeBtn),
                                    color = CyberPalette.Obsidian,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    } else {
                        EmptyResultsCard(strings.emptyResults)
                    }
                }
            } else {
                items(state.railLiveTrips, key = { it.tripId }) { trip ->
                    RailLiveTripCard(
                        trip = trip,
                        seatsLeftLabel = strings.seatsLeftLabel,
                        snipeLabel = strings.snipeBtn,
                        onSnipe = {
                            onCreateSniperFromSchedule(
                                viewModel.buildPrefill(
                                    serviceNumber = trip.trainRunNumber,
                                    departureTime = trip.departureTime,
                                ),
                            )
                        },
                    )
                }
            }
        } else if (state.tab == ScheduleTabKind.AVAILABILITY) {
            if (!state.loading && state.offers.isEmpty()) {
                item {
                    if (state.hasSearched) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            EmptyResultsCard(strings.emptyResults)
                            Button(
                                onClick = { onCreateSniperFromSchedule(viewModel.buildPrefill()) },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = stringResource(R.string.schedule_no_flights_snipe, strings.snipeBtn),
                                    color = CyberPalette.Obsidian,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    } else {
                        EmptyResultsCard(strings.emptyResults)
                    }
                }
            } else {
                items(state.offers, key = { it.offerId }) { offer ->
                    TripOfferCard(
                        offer = offer,
                        seatsLeftLabel = strings.seatsLeftLabel,
                        snipeLabel = strings.snipeBtn,
                        onSnipe = {
                            onCreateSniperFromSchedule(
                                viewModel.buildPrefill(
                                    serviceNumber = offer.serviceNumber,
                                    departureTime = offer.departureTime,
                                ),
                            )
                        },
                    )
                }
            }
        } else {
            if (!state.loading && state.schedules.isEmpty()) {
                item { EmptyResultsCard(strings.emptyResults) }
            } else {
                items(state.schedules, key = { "${it.serviceNumber}_${it.departureTime}" }) { entry ->
                    ScheduleTimetableCard(
                        entry = entry,
                        snipeLabel = strings.snipeBtn,
                        onSnipe = {
                            onCreateSniperFromSchedule(
                                viewModel.buildPrefill(
                                    serviceNumber = entry.serviceNumber,
                                    departureTime = entry.departureTime,
                                ),
                            )
                        },
                    )
                }
            }
        }
    }
}

