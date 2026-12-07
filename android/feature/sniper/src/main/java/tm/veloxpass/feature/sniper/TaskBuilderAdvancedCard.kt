package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@Composable
fun TaskBuilderAdvancedCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
    language: AppLanguage,
) {
    var showReturnDatePicker by remember { mutableStateOf(false) }

    if (showReturnDatePicker) {
        ReturnDatePickerDialog(
            seedIso = state.returnDateIso.takeIf { it.isNotBlank() } ?: state.travelDateIso,
            onPicked = vm::updateReturnDate,
            onDismiss = { showReturnDatePicker = false },
        )
    }

    CyberCard {
        if (state.mode == TransportVertical.AIR) {
            ReturnDateBox(
                returnDateIso = state.returnDateIso,
                language = language,
                onOpenPicker = { showReturnDatePicker = true },
                onClear = { vm.updateReturnDate("") },
            )
        }
        CyberField(
            value = state.serviceFilter,
            onValueChange = vm::updateServiceFilter,
            label = stringResource(
                if (state.mode == TransportVertical.RAIL) {
                    R.string.sniper_train_filter
                } else {
                    R.string.sniper_flight_filter
                },
            ),
            monospace = true,
        )
        Text(
            text = stringResource(R.string.task_dep_window_title),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CyberField(
                value = state.departureTimeMin,
                onValueChange = vm::updateTimeMin,
                label = stringResource(R.string.task_dep_from_hint),
                placeholder = "16:00",
                monospace = true,
                modifier = Modifier.weight(1f),
            )
            CyberField(
                value = state.departureTimeMax,
                onValueChange = vm::updateTimeMax,
                label = stringResource(R.string.task_dep_to_hint),
                placeholder = "22:30",
                monospace = true,
                modifier = Modifier.weight(1f),
            )
        }
        if (state.mode == TransportVertical.RAIL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                CyberField(
                    value = state.allowedWagonNumbersText,
                    onValueChange = vm::updateAllowedWagons,
                    label = stringResource(R.string.task_allowed_wagons),
                    monospace = true,
                    modifier = Modifier.weight(1f),
                )
                TacticalSecondaryButton(
                    text = stringResource(R.string.task_seat_map),
                    onClick = { vm.setShowWagonMap(true) },
                )
            }
        }
        BudgetAndPollRow(state = state, vm = vm)
        AdvancedSwitchesSection(state = state, vm = vm)
    }
}

@Composable
private fun ReturnDateBox(
    returnDateIso: String,
    language: AppLanguage,
    onOpenPicker: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenPicker),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.task_return_date),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = if (returnDateIso.isBlank()) stringResource(R.string.task_one_way)
                    else formatDisplayDateWithWeekday(returnDateIso, language),
                    color = if (returnDateIso.isBlank()) CyberPalette.TextSecondary else CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (returnDateIso.isNotBlank()) {
                IconButton(onClick = onClear) {
                    Icon(Icons.Outlined.Close, null, tint = CyberPalette.Coral, modifier = Modifier.size(18.dp))
                }
            } else {
                Icon(
                    Icons.Outlined.CalendarMonth,
                    null,
                    tint = CyberPalette.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun BudgetAndPollRow(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    val budgetRes = if (state.mode == TransportVertical.AIR && state.isInternationalAir) {
        R.string.task_max_budget_intl
    } else {
        R.string.task_max_budget
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CyberField(
            value = state.maxTotalTmtText,
            onValueChange = vm::updateMaxBudgetTmt,
            label = stringResource(budgetRes),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
        if (state.triggerChoice != TriggerChoice.MIDNIGHT_RELEASE) {
            CyberField(
                value = state.pollIntervalSec.toString(),
                onValueChange = vm::updatePollIntervalSec,
                label = stringResource(R.string.task_poll_interval),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                monospace = true,
                modifier = Modifier.weight(0.85f),
            )
        }
    }
}

@Composable
private fun AdvancedSwitchesSection(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    if (state.mode == TransportVertical.AIR && state.isInternationalAir) {
        LabeledSwitchRow(
            title = stringResource(R.string.sniper_air_resident_label),
            subtitle = stringResource(R.string.sniper_air_resident_hint),
            checked = state.airResident,
            onCheckedChange = vm::setAirResident,
        )
    }
    if (state.mode == TransportVertical.RAIL) {
        LabeledSwitchRow(
            title = stringResource(R.string.sniper_same_compartment),
            checked = state.railSameCompartment,
            onCheckedChange = vm::setSameCompartment,
        )
        LabeledSwitchRow(
            title = stringResource(R.string.task_prefer_middle),
            checked = state.preferMiddleCompartments,
            onCheckedChange = vm::setPreferMiddle,
        )
        LabeledSwitchRow(
            title = stringResource(R.string.task_extras_minimal),
            checked = state.extrasMinimal,
            onCheckedChange = vm::setExtrasMinimal,
        )
    }
    LabeledSwitchRow(
        title = stringResource(R.string.sniper_dry_run),
        checked = state.dryRun,
        onCheckedChange = vm::setDryRun,
        dimTitle = true,
    )
}

@Composable
private fun LabeledSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String = "",
    dimTitle: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                color = if (dimTitle) CyberPalette.TextSecondary else CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodySmall,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = CyberPalette.TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReturnDatePickerDialog(
    seedIso: String,
    onPicked: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val initMs = runCatching {
        LocalDate.parse(seedIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }.getOrNull()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = initMs,
        selectableDates = FutureOrTodaySelectableDates,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    picker.selectedDateMillis?.let { ms ->
                        val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        onPicked(picked.toString())
                    }
                    onDismiss()
                },
            ) {
                Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    ) {
        DatePicker(state = picker)
    }
}
