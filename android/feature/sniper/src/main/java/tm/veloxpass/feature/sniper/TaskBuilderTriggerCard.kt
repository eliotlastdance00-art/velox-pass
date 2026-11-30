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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
        val initMs = runCatching {
            LocalDate.parse(state.scheduledDateIso).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrNull()
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = initMs,
            selectableDates = FutureOrTodaySelectableDates,
        )
        DatePickerDialog(
            onDismissRequest = { showSchedDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        picker.selectedDateMillis?.let { ms ->
                            val picked = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                            vm.updateScheduledDate(picked.toString())
                        }
                        showSchedDatePicker = false
                    },
                ) {
                    Text(stringResource(R.string.btn_ok), color = CyberPalette.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSchedDatePicker = false }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        ) {
            DatePicker(state = picker)
        }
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
        if (state.triggerChoice == TriggerChoice.SCHEDULED_AT) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = CyberPalette.ElevatedSurface,
                    border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showSchedDatePicker = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = formatDisplayDateWithWeekday(state.scheduledDateIso, language),
                            color = CyberPalette.TextPrimary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Icon(
                            Icons.Outlined.CalendarMonth,
                            contentDescription = null,
                            tint = CyberPalette.Cyan,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = state.scheduledTimeHm,
                    onValueChange = vm::updateScheduledTime,
                    label = { Text("HH:MM TMT") },
                    placeholder = { Text("23:55") },
                    singleLine = true,
                    modifier = Modifier.weight(0.75f),
                )
            }
        }
        if (state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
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
    }
}
