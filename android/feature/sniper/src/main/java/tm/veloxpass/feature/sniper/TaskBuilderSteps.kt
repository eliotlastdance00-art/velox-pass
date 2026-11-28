package tm.veloxpass.feature.sniper

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StepRouteContent(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
    language: AppLanguage,
    railLabel: String,
    airLabel: String,
) {
    val today = vm.todayAshgabat()
    val lead = if (state.mode == TransportVertical.RAIL) 14L else 30L
    val datePresets = listOf(
        today.plusDays(1),
        today.plusDays(2),
        today.plusDays(3),
        today.plusDays(7),
        today.plusDays(lead),
    )
    var showTravelDatePicker by remember { mutableStateOf(false) }

    if (showTravelDatePicker) {
        val initMs = runCatching {
            LocalDate.parse(state.travelDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val picker = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { showTravelDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            vm.updateDate(picked.toString())
                        }
                        showTravelDatePicker = false
                    },
                ) {
                    Text("OK", color = CyberPalette.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showTravelDatePicker = false }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        ) {
            DatePicker(state = picker)
        }
    }

    CyberCard {
        TransportModeSwitcher(
            selected = state.mode,
            railLabel = railLabel,
            airLabel = airLabel,
            onSelect = vm::selectMode,
        )

        val modeRecents = state.recentRoutes.filter { it.mode == state.mode }
        if (modeRecents.isNotEmpty()) {
            Text(
                text = stringResource(R.string.task_recent_routes),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                modeRecents.forEach { r ->
                    val current = state.originId == r.originId && state.destinationId == r.destinationId
                    FilterChip(
                        selected = current,
                        onClick = { vm.applyRecentRoute(r) },
                        label = { Text("${r.originLabel} → ${r.destinationLabel}", maxLines = 1) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
                    .clickable { vm.openPicker("origin") }
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.task_label_from),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = state.originLabel,
                        color = CyberPalette.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = vm::swapLocations, modifier = Modifier.size(36.dp)) {
                Icon(CyberIcons.Swap, contentDescription = null, tint = CyberPalette.Cyan)
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
                    .clickable { vm.openPicker("destination") }
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.task_label_to),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = state.destinationLabel,
                        color = CyberPalette.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (state.serviceFilter.isNotBlank()) {
            FilterChip(
                selected = true,
                onClick = { vm.updateServiceFilter("") },
                label = { Text("#${state.serviceFilter} ×") },
            )
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = androidx.compose.foundation.BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showTravelDatePicker = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.sniper_travel_date),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = formatDisplayDateWithWeekday(state.travelDateIso, language),
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(20.dp))
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(datePresets) { d ->
                val iso = d.toString()
                FilterChip(
                    selected = state.travelDateIso == iso,
                    onClick = { vm.updateDate(iso) },
                    label = { Text(formatShortDate(iso)) },
                )
            }
        }

        Text(
            text = stringResource(R.string.task_backup_dates),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(datePresets) { d ->
                val iso = d.toString()
                if (iso != state.travelDateIso) {
                    FilterChip(
                        selected = state.extraDates.contains(iso),
                        onClick = { vm.toggleExtraDate(iso) },
                        label = { Text("+ ${formatShortDate(iso)}") },
                    )
                }
            }
        }
    }
}
