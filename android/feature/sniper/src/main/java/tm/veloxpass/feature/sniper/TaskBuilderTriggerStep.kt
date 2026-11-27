package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StepTriggerPaymentContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    CyberCard {
        Text(stringResource(R.string.sniper_trigger_pay), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.triggerChoice == TriggerChoice.IMMEDIATE,
                onClick = { vm.setTriggerChoice(TriggerChoice.IMMEDIATE) },
                label = { Text(stringResource(R.string.sniper_immediate)) },
            )
            FilterChip(
                selected = state.triggerChoice == TriggerChoice.SCHEDULED_AT,
                onClick = { vm.setTriggerChoice(TriggerChoice.SCHEDULED_AT) },
                label = { Text("Scheduled Time") },
            )
            FilterChip(
                selected = state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE,
                onClick = { vm.setTriggerChoice(TriggerChoice.MIDNIGHT_RELEASE) },
                label = {
                    val days = if (state.mode == TransportVertical.RAIL) "14d" else "30d"
                    Text(stringResource(R.string.sniper_midnight, days))
                },
            )
        }
        if (state.triggerChoice == TriggerChoice.SCHEDULED_AT) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.scheduledDateIso,
                    onValueChange = vm::updateScheduledDate,
                    label = { Text("Date (YYYY-MM-DD)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.scheduledTimeHm,
                    onValueChange = vm::updateScheduledTime,
                    label = { Text("Time (HH:MM TMT)") },
                    singleLine = true,
                    modifier = Modifier.weight(0.8f),
                )
            }
        }
        if (state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
            val preview = vm.midnightReleasePreview()
            Text(
                text = preview?.let { stringResource(R.string.sniper_alarm_scheduled, it) }
                    ?: stringResource(R.string.sniper_alarm_inside_window),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                selected = state.paymentChoice == PaymentPolicyKind.AUTO_PAY,
                onClick = { vm.setPaymentChoice(PaymentPolicyKind.AUTO_PAY) },
                label = { Text(stringResource(R.string.sniper_policy_autopay)) },
            )
        }
        if (state.paymentChoice == PaymentPolicyKind.AUTO_PAY) {
            if (state.savedCards.isEmpty()) {
                Text(stringResource(R.string.sniper_no_cards_autopay), color = CyberPalette.Coral, style = MaterialTheme.typography.bodySmall)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.savedCards) { card ->
                        FilterChip(
                            selected = state.selectedCardId == card.id,
                            onClick = { vm.setCardId(card.id) },
                            label = { Text("${card.label} ${card.maskedPan()}") },
                        )
                    }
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
        OutlinedTextField(
            value = state.contactPhone,
            onValueChange = vm::setContactPhone,
            label = { Text(stringResource(R.string.sniper_contact_phone)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.contactEmail,
            onValueChange = vm::setContactEmail,
            label = { Text("Contact Email (optional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.sniper_dry_run), color = CyberPalette.TextSecondary)
            Switch(checked = state.dryRun, onCheckedChange = vm::setDryRun)
        }
    }
}
