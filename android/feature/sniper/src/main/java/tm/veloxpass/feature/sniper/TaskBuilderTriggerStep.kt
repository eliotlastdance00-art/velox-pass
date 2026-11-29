package tm.veloxpass.feature.sniper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.FutureOrTodaySelectableDates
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                            Icon(Icons.Outlined.CalendarMonth, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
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

        CyberCard {
            if (state.mode == TransportVertical.RAIL) {
                Text(
                    text = stringResource(R.string.sniper_rail_prefs),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.sniper_wagon_priority_hint),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    data class WagonOption(val code: Long, val title: String, val desc: String, val vip: Boolean)
                    val options = listOf(
                        WagonOption(3L, stringResource(R.string.sniper_plazkart), stringResource(R.string.sniper_wagon_plazkart_desc), false),
                        WagonOption(2L, stringResource(R.string.sniper_coupe), stringResource(R.string.sniper_wagon_coupe_desc), false),
                        WagonOption(4L, stringResource(R.string.sniper_lux), stringResource(R.string.sniper_wagon_sw_desc), true),
                        WagonOption(5L, "VIP", stringResource(R.string.sniper_wagon_vip_desc), true),
                    )
                    options.forEach { opt ->
                        val priorityIdx = state.railWagonTypes.indexOf(opt.code)
                        val selected = priorityIdx >= 0
                        val accent = when {
                            opt.vip -> CyberPalette.Amber
                            selected -> CyberPalette.Cyan
                            else -> CyberPalette.Hairline
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = when {
                                selected && opt.vip -> CyberPalette.Amber.copy(alpha = 0.14f)
                                selected -> CyberPalette.Cyan.copy(alpha = 0.12f)
                                opt.vip -> CyberPalette.Amber.copy(alpha = 0.06f)
                                else -> CyberPalette.ElevatedSurface
                            },
                            border = BorderStroke(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) accent else accent.copy(alpha = if (opt.vip) 0.45f else 1f),
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { vm.toggleRailWagonType(opt.code) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background((if (opt.vip) CyberPalette.Amber else CyberPalette.Cyan).copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = when {
                                            opt.vip -> Icons.Outlined.Star
                                            opt.code == 2L -> Icons.Outlined.Hotel
                                            else -> Icons.Outlined.Train
                                        },
                                        contentDescription = null,
                                        tint = if (opt.vip) CyberPalette.Amber else CyberPalette.Cyan,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = opt.title,
                                            color = if (opt.vip && selected) CyberPalette.Amber else CyberPalette.TextPrimary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (opt.vip) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(4.dp))
                                                    .background(CyberPalette.Amber.copy(alpha = 0.2f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            ) {
                                                Text(
                                                    text = "★ VIP",
                                                    color = CyberPalette.Amber,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = opt.desc,
                                        color = CyberPalette.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(if (opt.vip) CyberPalette.Amber else CyberPalette.Cyan)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = "#${priorityIdx + 1}",
                                            color = CyberPalette.Obsidian,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = CyberPalette.Hairline)
                Text(
                    text = stringResource(R.string.sniper_berth_title),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .background(CyberPalette.ElevatedSurface)
                        .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(11.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        BerthPreferenceDomain.ANY to stringResource(R.string.sniper_berth_any),
                        BerthPreferenceDomain.LOWER_PREFERRED to stringResource(R.string.sniper_berth_lower_pref),
                        BerthPreferenceDomain.LOWER_ONLY to stringResource(R.string.sniper_berth_lower_only),
                    ).forEach { (pref, label) ->
                        val active = state.railBerthPref == pref
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) CyberPalette.Cyan.copy(alpha = 0.16f) else Color.Transparent)
                                .then(
                                    if (active) {
                                        Modifier.border(1.dp, CyberPalette.Cyan.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                    } else {
                                        Modifier
                                    },
                                )
                                .clickable { vm.setBerthPref(pref) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = if (active) CyberPalette.Cyan else CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.sniper_air_prefs),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        AirCabinDomain.ECONOMY to stringResource(R.string.sniper_cabin_economy),
                        AirCabinDomain.COMFORT to stringResource(R.string.sniper_cabin_comfort),
                        AirCabinDomain.BUSINESS to stringResource(R.string.sniper_cabin_business),
                    ).forEach { (cabin, label) ->
                        val idx = state.airCabinPriority.indexOf(cabin)
                        FilterChip(
                            selected = idx >= 0,
                            onClick = { vm.toggleAirCabin(cabin) },
                            label = { Text(if (idx >= 0) "#${idx + 1} $label" else label) },
                        )
                    }
                }
                ClickableCheckRow(
                    checked = state.airDirectOnly,
                    label = stringResource(R.string.sniper_air_direct),
                    onCheckedChange = vm::setAirDirectOnly,
                )
                ClickableCheckRow(
                    checked = state.airRequireBaggage,
                    label = stringResource(R.string.sniper_air_baggage),
                    onCheckedChange = vm::setAirBaggage,
                )
                ClickableCheckRow(
                    checked = state.airRefundableOnly,
                    label = stringResource(R.string.sniper_air_refundable),
                    onCheckedChange = vm::setAirRefundable,
                )
            }
        }

        CyberCard {
            Text(
                text = stringResource(R.string.sniper_payment_policy_title),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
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
                Text(
                    text = stringResource(R.string.sniper_no_cards_autopay),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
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
                        label = { Text(stringResource(R.string.vault_bank_altyn_asyr)) },
                    )
                    FilterChip(
                        selected = state.bank == VaultBankKind.SENAGAT_BANK,
                        onClick = { vm.setBank(VaultBankKind.SENAGAT_BANK) },
                        label = { Text(stringResource(R.string.vault_bank_senagat)) },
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

@Composable
private fun ClickableCheckRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            text = label,
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
