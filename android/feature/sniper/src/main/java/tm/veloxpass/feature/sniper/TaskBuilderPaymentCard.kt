package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.VaultBankKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskBuilderPaymentCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
) {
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
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                FilterChip(
                    selected = state.bank == VaultBankKind.OTHER,
                    onClick = { vm.setBank(VaultBankKind.OTHER) },
                    label = { Text(stringResource(R.string.vault_bank_other)) },
                )
            }
        }
    }
}
