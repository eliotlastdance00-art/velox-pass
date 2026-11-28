package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RailLiveTripCard(
    trip: RailLiveTripAvailabilityDomain,
    seatsLeftLabel: String,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    val totalSeats = trip.wagonClasses.sumOf { it.availableSeats }
    val soldOut = totalSeats == 0
    val minPrice = trip.wagonClasses
        .filter { it.availableSeats > 0 && it.priceTmt > 0.0 }
        .minOfOrNull { it.priceTmt }

    CyberCard(
        borderColor = if (soldOut) CyberPalette.Coral.copy(alpha = 0.4f) else CyberPalette.Cyan.copy(alpha = 0.4f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "#${trip.trainRunNumber} · ${trip.departureTime.takeLast(5)} → ${trip.arrivalTime.takeLast(5)}",
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${trip.source} → ${trip.destination} · ${trip.travelTimeMin / 60}h ${trip.travelTimeMin % 60}m",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (minPrice != null) {
                CyberStatusChip(label = "${minPrice.toInt()} TMT+", color = CyberPalette.Emerald)
            } else {
                CyberStatusChip(
                    label = if (soldOut) stringResource(R.string.schedule_sold_out) else "$totalSeats $seatsLeftLabel",
                    color = if (soldOut) CyberPalette.Coral else CyberPalette.Amber,
                )
            }
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            trip.wagonClasses.forEach { wc ->
                val accent = when {
                    wc.availableSeats == 0 -> CyberPalette.Coral
                    wc.lowerSeats > 0 -> CyberPalette.Emerald
                    else -> CyberPalette.Amber
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = accent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Text(
                            text = "${wc.wagonTypeTitle} · ${wc.priceTmt.toInt()} TMT",
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${wc.availableSeats} (${wc.lowerSeats}↓ / ${wc.upperSeats}↑)",
                            color = accent,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        if (soldOut) {
            Button(
                onClick = onSnipe,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.schedule_sold_out_snipe, snipeLabel),
                    color = CyberPalette.Obsidian,
                    fontWeight = FontWeight.Bold,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "$totalSeats $seatsLeftLabel",
                    color = CyberPalette.Emerald,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                OutlinedButton(onClick = onSnipe) {
                    Text(snipeLabel, color = CyberPalette.Cyan)
                }
            }
        }
    }
}

@Composable
fun FiveDaySeatRadarStrip(
    days: List<SeatRadarDay>,
    selectedDate: String,
    scanning: Boolean,
    onScan: () -> Unit,
    onCancelScan: () -> Unit,
    onSelectDate: (String) -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Hairline) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.schedule_radar_title),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            OutlinedButton(onClick = { if (scanning) onCancelScan() else onScan() }) {
                if (scanning) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyberPalette.Cyan)
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = stringResource(
                        if (scanning) R.string.schedule_radar_scanning else R.string.schedule_radar_scan_btn,
                    ),
                    color = CyberPalette.Cyan,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        if (days.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(days, key = { it.dateIso }) { day ->
                    val selected = day.dateIso == selectedDate
                    val available = day.hasSeats || (day.totalSeats ?: 0) > 0
                    val minPrice = day.minPriceTmt
                    val accent = when {
                        day.loading -> CyberPalette.Cyan
                        day.failed -> CyberPalette.TextSecondary
                        available -> CyberPalette.Emerald
                        else -> CyberPalette.Coral
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) accent.copy(alpha = 0.16f) else CyberPalette.ElevatedSurface,
                        border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else accent.copy(alpha = 0.45f)),
                        modifier = Modifier.clickable { onSelectDate(day.dateIso) },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = formatShortDate(day.dateIso),
                                color = CyberPalette.TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = when {
                                    day.loading -> "…"
                                    day.failed -> stringResource(R.string.schedule_radar_err)
                                    day.totalSeats != null -> stringResource(R.string.schedule_seats_count_fmt, day.totalSeats)
                                    day.hasSeats && minPrice != null && minPrice > 0.0 ->
                                        stringResource(R.string.schedule_radar_avail_fmt, minPrice.toInt())
                                    day.hasSeats -> stringResource(R.string.schedule_radar_has_seats)
                                    else -> stringResource(R.string.schedule_seats_count_fmt, 0)
                                },
                                color = accent,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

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
