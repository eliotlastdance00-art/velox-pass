package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
import tm.veloxpass.core.designsystem.LocationPickerDialog
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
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
                    .clip(RoundedCornerShape(11.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(11.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
            CyberCard(borderColor = CyberPalette.Hairline) {
                // Vertical glowing timeline rail (NIREDEN -> NIRÄ) + circular swap button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.height(92.dp).padding(vertical = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Cyan),
                        )
                        Canvas(modifier = Modifier.weight(1f).width(2.dp).padding(vertical = 4.dp)) {
                            drawLine(
                                color = CyberPalette.Hairline,
                                start = Offset(size.width / 2f, 0f),
                                end = Offset(size.width / 2f, size.height),
                                strokeWidth = 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Emerald),
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.openPicker(PickerTarget.ORIGIN) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = strings.originLabel.uppercase(),
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.originLabel.ifBlank { state.originId },
                                    color = CyberPalette.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.mode == TransportVertical.AIR && state.originId.isNotBlank()) {
                                    Text(
                                        text = state.originId,
                                        color = CyberPalette.Cyan,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        HorizontalDivider(color = CyberPalette.Hairline, modifier = Modifier.padding(vertical = 4.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { viewModel.openPicker(PickerTarget.DESTINATION) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                        ) {
                            Text(
                                text = strings.destinationLabel.uppercase(),
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = state.destinationLabel.ifBlank { state.destinationId },
                                    color = CyberPalette.TextPrimary,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (state.mode == TransportVertical.AIR && state.destinationId.isNotBlank()) {
                                    Text(
                                        text = state.destinationId,
                                        color = CyberPalette.Emerald,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }

                    IconButton(
                        onClick = viewModel::swapLocations,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(CyberPalette.ElevatedSurface)
                            .border(1.dp, CyberPalette.Cyan.copy(alpha = 0.35f), CircleShape),
                    ) {
                        Icon(CyberIcons.Swap, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(20.dp))
                    }
                }

                // Calendar row
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CyberPalette.ElevatedSurface,
                    border = BorderStroke(1.dp, CyberPalette.Hairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showDatePicker = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CyberPalette.Cyan.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Outlined.CalendarMonth,
                                    contentDescription = null,
                                    tint = CyberPalette.Cyan,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                text = formatDisplayDateWithWeekday(state.travelDateIso, language),
                                color = CyberPalette.TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            text = "${stringResource(R.string.schedule_change_btn)} ▾",
                            color = CyberPalette.Cyan,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                QuickDateStrip(
                    today = viewModel.todayAshgabat(),
                    selectedDate = state.travelDateIso,
                    mode = state.mode,
                    onSelectDate = viewModel::updateDate,
                )

                Button(
                    onClick = viewModel::search,
                    enabled = !state.loading,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = CyberPalette.Obsidian,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.searchBtn,
                        color = CyberPalette.Obsidian,
                        fontWeight = FontWeight.Bold,
                    )
                }

                OutlinedButton(
                    onClick = { onCreateSniperFromSchedule(viewModel.buildPrefill()) },
                    border = BorderStroke(1.dp, CyberPalette.Emerald.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp),
                ) {
                    Icon(CyberIcons.Bolt, contentDescription = null, tint = CyberPalette.Emerald, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.snipeBtn, color = CyberPalette.Emerald, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (state.mode == TransportVertical.RAIL && state.tab == ScheduleTabKind.AVAILABILITY) {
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
                item { EmptyResultsCard(strings.emptyResults) }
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

