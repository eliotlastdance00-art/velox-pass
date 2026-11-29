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
import androidx.compose.material3.OutlinedTextField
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskBuilderAdvancedCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
    language: AppLanguage,
) {
    var showReturnDatePicker by remember { mutableStateOf(false) }

    if (showReturnDatePicker) {
        val initMs = runCatching {
            val base = state.returnDateIso.takeIf { it.isNotBlank() } ?: state.travelDateIso
            LocalDate.parse(base).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = initMs,
            selectableDates = FutureOrTodaySelectableDates,
        )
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
                    Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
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
                    Text(
                        text = stringResource(R.string.task_return_date),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = if (state.returnDateIso.isBlank()) {
                            stringResource(R.string.task_one_way)
                        } else {
                            formatDisplayDateWithWeekday(state.returnDateIso, language)
                        },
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

        Text(
            text = stringResource(R.string.task_dep_window_title),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.departureTimeMin,
                onValueChange = vm::updateTimeMin,
                label = { Text(stringResource(R.string.task_dep_from_hint)) },
                placeholder = { Text("16:00") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.departureTimeMax,
                onValueChange = vm::updateTimeMax,
                label = { Text(stringResource(R.string.task_dep_to_hint)) },
                placeholder = { Text("22:30") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }

        if (state.mode == TransportVertical.RAIL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.allowedWagonNumbersText,
                    onValueChange = vm::updateAllowedWagons,
                    label = { Text(stringResource(R.string.task_allowed_wagons)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                TacticalSecondaryButton(
                    text = stringResource(R.string.task_seat_map),
                    onClick = { vm.setShowWagonMap(true) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.maxTotalTmtText,
                onValueChange = vm::updateMaxBudgetTmt,
                label = { Text(stringResource(R.string.task_max_budget)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            if (state.triggerChoice != TriggerChoice.MIDNIGHT_RELEASE) {
                OutlinedTextField(
                    value = state.pollIntervalSec.toString(),
                    onValueChange = vm::updatePollIntervalSec,
                    label = { Text(stringResource(R.string.task_poll_interval)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.85f),
                )
            }
        }

        OutlinedTextField(
            value = state.contactEmail,
            onValueChange = vm::setContactEmail,
            label = { Text(stringResource(R.string.task_contact_email)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (state.mode == TransportVertical.RAIL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.sniper_same_compartment),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.railSameCompartment, onCheckedChange = vm::setSameCompartment)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.task_prefer_middle),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.preferMiddleCompartments, onCheckedChange = vm::setPreferMiddle)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.task_extras_minimal),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.extrasMinimal, onCheckedChange = vm::setExtrasMinimal)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sniper_dry_run),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            Switch(checked = state.dryRun, onCheckedChange = vm::setDryRun)
        }
    }
}
