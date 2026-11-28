package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
    var showReturnDatePicker by remember { mutableStateOf(false) }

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

    if (showReturnDatePicker) {
        val initMs = runCatching {
            val base = state.returnDateIso.takeIf { it.isNotBlank() } ?: state.travelDateIso
            LocalDate.parse(base).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val picker = rememberDatePickerState(initialSelectedDateMillis = initMs)
        DatePickerDialog(
            onDismissRequest = { showReturnDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            vm.updateReturnDate(picked.toString())
                        }
                        showReturnDatePicker = false
                    },
                ) {
                    Text("OK", color = CyberPalette.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showReturnDatePicker = false }) {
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.openPicker("origin") },
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(state.originId, color = CyberPalette.Cyan, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    Text(state.originLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = vm::swapLocations) {
                Icon(CyberIcons.Swap, contentDescription = "Swap", tint = CyberPalette.Cyan)
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.openPicker("destination") },
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(state.destinationId, color = CyberPalette.Cyan, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                    Text(state.destinationLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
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
                    Text(stringResource(R.string.sniper_travel_date), color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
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
            text = "Backup Dates (optional fallback)",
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

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showReturnDatePicker = true },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Return Date (optional)", color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(
                        text = if (state.returnDateIso.isBlank()) "One-way" else formatDisplayDateWithWeekday(state.returnDateIso, language),
                        color = if (state.returnDateIso.isBlank()) CyberPalette.TextSecondary else CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (state.returnDateIso.isNotBlank()) {
                    IconButton(onClick = { vm.updateReturnDate("") }) {
                        Icon(Icons.Outlined.Close, contentDescription = null, tint = CyberPalette.Coral, modifier = Modifier.size(18.dp))
                    }
                } else {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CyberPalette.TextSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }

        OutlinedTextField(
            value = state.serviceFilter,
            onValueChange = vm::updateServiceFilter,
            label = {
                Text(
                    stringResource(
                        if (state.mode == TransportVertical.RAIL) R.string.sniper_train_filter else R.string.sniper_flight_filter,
                    ),
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
