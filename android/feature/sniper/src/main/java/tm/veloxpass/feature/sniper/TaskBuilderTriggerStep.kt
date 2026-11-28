package tm.veloxpass.feature.sniper

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.ServerClockPill
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun StepTriggerPaymentContent(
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
        val picker = rememberDatePickerState(initialSelectedDateMillis = initMs)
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
                    Text("OK", color = CyberPalette.Cyan)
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CyberCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.sniper_trigger_pay), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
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
                            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
                        }
                    }
                    OutlinedTextField(
                        value = state.scheduledTimeHm,
                        onValueChange = vm::updateScheduledTime,
                        label = { Text("HH:MM TMT") },
                        singleLine = true,
                        modifier = Modifier.weight(0.75f),
                    )
                }
            }
            if (state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
                Text(
                    text = stringResource(R.string.task_midnight_window),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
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

        CyberCard {
            if (state.mode == TransportVertical.RAIL) {
                Text(stringResource(R.string.sniper_rail_prefs), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                val selectedList = state.railWagonTypes.toList()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        2L to stringResource(R.string.sniper_coupe),
                        3L to stringResource(R.string.sniper_plazkart),
                        4L to stringResource(R.string.sniper_lux),
                        5L to "VIP",
                    ).forEach { (code, label) ->
                        val priorityIdx = selectedList.indexOf(code)
                        val chipText = if (priorityIdx >= 0) "#${priorityIdx + 1} $label" else label
                        FilterChip(
                            selected = priorityIdx >= 0,
                            onClick = { vm.toggleRailWagonType(code) },
                            label = { Text(chipText) },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        BerthPreferenceDomain.ANY to stringResource(R.string.sniper_berth_any),
                        BerthPreferenceDomain.LOWER_PREFERRED to stringResource(R.string.sniper_berth_lower_pref),
                        BerthPreferenceDomain.LOWER_ONLY to stringResource(R.string.sniper_berth_lower_only),
                    ).forEach { (pref, label) ->
                        FilterChip(
                            selected = state.railBerthPref == pref,
                            onClick = { vm.setBerthPref(pref) },
                            label = { Text(label) },
                        )
                    }
                }
            } else {
                Text(stringResource(R.string.sniper_air_prefs), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AirCabinDomain.ECONOMY to stringResource(R.string.sniper_cabin_economy),
                        AirCabinDomain.COMFORT to stringResource(R.string.sniper_cabin_comfort),
                        AirCabinDomain.BUSINESS to stringResource(R.string.sniper_cabin_business),
                    ).forEach { (cabin, label) ->
                        FilterChip(
                            selected = state.airCabinPriority.contains(cabin),
                            onClick = { vm.toggleAirCabin(cabin) },
                            label = { Text(label) },
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.airDirectOnly, onCheckedChange = vm::setAirDirectOnly)
                    Text(stringResource(R.string.sniper_air_direct), color = CyberPalette.TextPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.airRequireBaggage, onCheckedChange = vm::setAirBaggage)
                    Text(stringResource(R.string.sniper_air_baggage), color = CyberPalette.TextPrimary)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.airRefundableOnly, onCheckedChange = vm::setAirRefundable)
                    Text(stringResource(R.string.sniper_air_refundable), color = CyberPalette.TextPrimary)
                }
            }
        }

        CyberCard {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.paymentChoice == PaymentPolicyKind.NOTIFY_ONLY,
                    onClick = { vm.setPaymentChoice(PaymentPolicyKind.NOTIFY_ONLY) },
                    label = { Text(stringResource(R.string.sniper_policy_notify)) },
                )
                FilterChip(
                    selected = state.paymentChoice == PaymentPolicyKind.RESERVE_ONLY,
                    onClick = { vm.setPaymentChoice(PaymentPolicyKind.RESERVE_ONLY) },
                    label = { Text(stringResource(R.string.sniper_policy_reserve)) },
                )
                FilterChip(
                    selected = state.paymentChoice == PaymentPolicyKind.AUTO_PAY && state.savedCards.isNotEmpty(),
                    enabled = state.savedCards.isNotEmpty(),
                    onClick = { if (state.savedCards.isNotEmpty()) vm.setPaymentChoice(PaymentPolicyKind.AUTO_PAY) },
                    label = { Text(stringResource(R.string.sniper_policy_autopay)) },
                )
            }
            if (state.savedCards.isEmpty()) {
                Text(stringResource(R.string.sniper_no_cards_autopay), color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
            }
            if (state.paymentChoice == PaymentPolicyKind.AUTO_PAY && state.savedCards.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.savedCards) { card ->
                        FilterChip(
                            selected = state.selectedCardId == card.id,
                            onClick = { vm.setCardId(card.id) },
                            label = { Text("${card.label} ${card.maskedPan()}") },
                        )
                    }
                }
            } else if (state.paymentChoice == PaymentPolicyKind.RESERVE_ONLY) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.bank == VaultBankKind.ALTYN_ASYR,
                        onClick = { vm.setBank(VaultBankKind.ALTYN_ASYR) },
                        label = { Text("Altyn Asyr") },
                    )
                    FilterChip(
                        selected = state.bank == VaultBankKind.SENAGAT_BANK,
                        onClick = { vm.setBank(VaultBankKind.SENAGAT_BANK) },
                        label = { Text("Senagat") },
                    )
                }
            }
        }

        OutlinedButton(
            onClick = vm::toggleShowAdvanced,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = "${stringResource(R.string.task_advanced_toggle)} ${if (state.showAdvanced) "▲" else "▼"}",
                color = CyberPalette.TextSecondary,
            )
        }

        AnimatedVisibility(visible = state.showAdvanced) {
            TaskBuilderAdvancedCard(state = state, vm = vm, language = language)
        }
    }
}
