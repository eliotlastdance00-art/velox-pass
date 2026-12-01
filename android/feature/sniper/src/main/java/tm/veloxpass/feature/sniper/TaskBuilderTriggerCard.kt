package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.ServerClockPill
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskBuilderTriggerCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
    language: AppLanguage,
) {
    var serverNowMs by remember { mutableLongStateOf(vm.currentServerNowMs()) }
    var showSchedDatePicker by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            serverNowMs = vm.currentServerNowMs()
            delay(1_000L)
        }
    }

    if (showSchedDatePicker) {
        TriggerDatePickerDialog(
            seedIso = state.scheduledDateIso,
            onPicked = vm::updateScheduledDate,
            onDismiss = { showSchedDatePicker = false },
        )
    }

    CyberCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sniper_trigger_pay),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            ServerClockPill(serverNowMs = serverNowMs)
        }
        TriggerChoiceChips(state = state, vm = vm)
        if (state.triggerChoice == TriggerChoice.SCHEDULED_AT) {
            ScheduledAtRow(
                scheduledDateIso = state.scheduledDateIso,
                scheduledTimeHm = state.scheduledTimeHm,
                language = language,
                onOpenDatePicker = { showSchedDatePicker = true },
                onTimeChange = vm::updateScheduledTime,
            )
        }
        if (state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
            MidnightReleaseSection(state = state, vm = vm)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TriggerChoiceChips(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = state.triggerChoice == TriggerChoice.IMMEDIATE,
            onClick = { vm.setTriggerChoice(TriggerChoice.IMMEDIATE) },
            label = { Text(stringResource(R.string.sniper_immediate)) },
        )
        FilterChip(
            selected = state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE,
            onClick = { vm.setTriggerChoice(TriggerChoice.MIDNIGHT_RELEASE) },
            label = {
                val days = if (state.mode == TransportVertical.RAIL) "14d" else "30d"
                Text(stringResource(R.string.sniper_midnight, days))
            },
        )
        FilterChip(
            selected = state.triggerChoice == TriggerChoice.SCHEDULED_AT,
            onClick = { vm.setTriggerChoice(TriggerChoice.SCHEDULED_AT) },
            label = { Text(stringResource(R.string.task_scheduled_time)) },
        )
    }
}

@Composable
private fun ScheduledAtRow(
    scheduledDateIso: String,
    scheduledTimeHm: String,
    language: AppLanguage,
    onOpenDatePicker: () -> Unit,
    onTimeChange: (String) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(0.75.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
            modifier = Modifier.weight(1f).clickable(onClick = onOpenDatePicker),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatDisplayDateWithWeekday(scheduledDateIso, language),
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
                Icon(Icons.Outlined.CalendarMonth, null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
            }
        }
        CyberField(
            value = scheduledTimeHm,
            onValueChange = onTimeChange,
            label = "HH:MM TMT",
            placeholder = "23:55",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            monospace = true,
            modifier = Modifier.weight(0.75f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MidnightReleaseSection(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = stringResource(R.string.task_midnight_window),
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = stringResource(R.string.sniper_midnight_window_hint),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(240L to 4, 900L to 15, 1800L to 30, 3600L to 60).forEach { (sec, mins) ->
            FilterChip(
                selected = state.midnightWindowSec == sec,
                onClick = { vm.setMidnightWindowSec(sec) },
                label = { Text(stringResource(R.string.task_window_min_fmt, mins)) },
            )
        }
    }
    val preview = vm.midnightReleasePreview()
    Text(
        text = preview?.let { stringResource(R.string.sniper_alarm_scheduled, it) }
            ?: stringResource(R.string.sniper_alarm_inside_window),
        color = CyberPalette.Amber,
        style = MaterialTheme.typography.bodySmall,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TriggerDatePickerDialog(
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
