package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocationPickerDialog
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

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
    viewModel: ScheduleViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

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
            )
        }

        item {
            CyberCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LocationChipButton(
                        title = strings.originLabel,
                        value = state.originLabel,
                        code = state.originId,
                        onClick = { viewModel.openPicker(PickerTarget.ORIGIN) },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = viewModel::swapLocations) {
                        Icon(CyberIcons.Swap, contentDescription = "Swap", tint = CyberPalette.Cyan)
                    }
                    LocationChipButton(
                        title = strings.destinationLabel,
                        value = state.destinationLabel,
                        code = state.destinationId,
                        onClick = { viewModel.openPicker(PickerTarget.DESTINATION) },
                        modifier = Modifier.weight(1f),
                    )
                }

                QuickDateStrip(
                    selectedDate = state.travelDateIso,
                    mode = state.mode,
                    onSelectDate = viewModel::updateDate,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = viewModel::search,
                        enabled = !state.loading,
                        colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(strings.searchBtn, color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = { onCreateSniperFromSchedule(viewModel.buildPrefill()) },
                    ) {
                        Icon(CyberIcons.Bolt, contentDescription = null, tint = CyberPalette.Emerald, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.snipeBtn, color = CyberPalette.Emerald)
                    }
                }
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

        state.errorMessage?.let { msg ->
            item { ErrorBanner(msg) }
        }

        if (state.tab == ScheduleTabKind.AVAILABILITY) {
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

@Composable
private fun LocationChipButton(
    title: String,
    value: String,
    code: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(title, color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text(
                text = value.ifBlank { code },
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun QuickDateStrip(
    selectedDate: String,
    mode: TransportVertical,
    onSelectDate: (String) -> Unit,
) {
    val today = LocalDate.now()
    val lead = if (mode == TransportVertical.RAIL) 14L else 30L
    val presets = listOf(
        today.plusDays(1) to "+1d",
        today.plusDays(3) to "+3d",
        today.plusDays(7) to "+7d",
        today.plusDays(lead) to "+${lead}d",
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(presets) { (date, tag) ->
            val iso = date.toString()
            val selected = iso == selectedDate
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (selected) CyberPalette.Cyan.copy(alpha = 0.16f) else CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
                modifier = Modifier.clickable { onSelectDate(iso) },
            ) {
                Text(
                    text = "$iso ($tag)",
                    color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun TabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) CyberPalette.Cyan.copy(alpha = 0.15f) else CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
    ) {
        Text(
            text = label,
            color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp),
        )
    }
}
