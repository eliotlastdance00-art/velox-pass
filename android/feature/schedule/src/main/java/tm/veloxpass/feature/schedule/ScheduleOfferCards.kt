package tm.veloxpass.feature.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

@Composable
fun TripOfferCard(
    offer: TripOfferDomain,
    seatsLeftLabel: String,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    val accent = if (offer.mode == TransportVertical.RAIL) CyberPalette.Cyan else CyberPalette.SkyAccent
    CyberCard(borderColor = accent.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = "${offer.serviceNumber} · ${offer.departureTime} → ${offer.arrivalTime}",
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${offer.originLabel} → ${offer.destinationLabel}",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            CyberStatusChip(
                label = formatDirhamAsTmt(offer.minPriceDirham),
                color = CyberPalette.Emerald,
            )
        }

        if (offer.railWagonClasses.isNotEmpty()) {
            Text(
                text = offer.railWagonClasses.joinToString(" · "),
                color = CyberPalette.Cyan,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (offer.airCabins.isNotEmpty()) {
            Text(
                text = offer.airCabins.joinToString(" · ") {
                    "${it.cabin.name}: ${formatDirhamAsTmt(it.priceDirham)} (${it.seatsLeft})"
                },
                color = CyberPalette.SkyAccent,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${offer.availableCount} $seatsLeftLabel",
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.labelMedium,
            )
            OutlinedButton(onClick = onSnipe) {
                Text(snipeLabel, color = CyberPalette.Cyan)
            }
        }
    }
}

@Composable
fun ScheduleTimetableCard(
    entry: ScheduleEntryDomain,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    CyberCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${entry.serviceNumber} · ${entry.departureTime} → ${entry.arrivalTime}",
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${entry.originLabel} → ${entry.destinationLabel} (${entry.durationLabel})",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            OutlinedButton(onClick = onSnipe) {
                Text(snipeLabel, color = CyberPalette.Cyan)
            }
        }
        if (entry.operatingDays.isNotEmpty()) {
            Text(
                text = entry.operatingDays.joinToString(", "),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
fun EmptyResultsCard(message: String) {
    CyberCard {
        Text(
            text = message,
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
