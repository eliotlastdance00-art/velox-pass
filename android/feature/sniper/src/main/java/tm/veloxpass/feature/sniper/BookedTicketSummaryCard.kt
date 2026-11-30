package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.model.formatMoneyAmount

@Composable
fun BookedTicketSummaryCard(
    hold: BookingHoldDomain,
    modifier: Modifier = Modifier,
) {
    val summary = hold.summary
    val bankLabel = when (hold.bank) {
        VaultBankKind.ALTYN_ASYR -> androidx.compose.ui.res.stringResource(R.string.vault_bank_altyn_asyr)
        VaultBankKind.SENAGAT_BANK -> androidx.compose.ui.res.stringResource(R.string.vault_bank_senagat)
        VaultBankKind.OTHER -> androidx.compose.ui.res.stringResource(R.string.vault_bank_other)
        VaultBankKind.VISA -> androidx.compose.ui.res.stringResource(R.string.vault_bank_visa)
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = CyberPalette.ElevatedSurface),
        border = BorderStroke(1.dp, CyberPalette.Emerald.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (summary.serviceNumber.isNotBlank()) {
                        CyberStatusChip("#${summary.serviceNumber}", CyberPalette.Cyan)
                    }
                    CyberStatusChip(bankLabel, CyberPalette.Amber)
                }
                CyberStatusChip(
                    formatMoneyAmount(hold.totalDirham, hold.currency, hold.displayAmountMinor),
                    CyberPalette.Emerald,
                )
            }

            Text(
                text = "${summary.origin} → ${summary.destination}",
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )

            HorizontalDivider(color = CyberPalette.Hairline)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = summary.departureAt,
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (summary.arrivalAt.isNotBlank()) {
                        Text(
                            text = "→ ${summary.arrivalAt}",
                            color = CyberPalette.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text(
                    text = summary.unitLabel,
                    color = CyberPalette.Cyan,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}
