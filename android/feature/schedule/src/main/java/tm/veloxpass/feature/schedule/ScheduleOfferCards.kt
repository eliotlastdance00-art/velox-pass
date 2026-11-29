package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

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

    CyberCard(borderColor = CyberPalette.Hairline) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(CyberPalette.ElevatedSurface)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "#${trip.trainRunNumber}",
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Column {
                    Text(
                        text = "${trip.departureTime.takeLast(5)} → ${trip.arrivalTime.takeLast(5)}",
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${trip.source} → ${trip.destination} · ${trip.travelTimeMin / 60}s ${trip.travelTimeMin % 60}m",
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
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

        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val lowerWord = stringResource(R.string.schedule_lower_short)
            val upperWord = stringResource(R.string.schedule_upper_short)
            trip.wagonClasses.forEach { wc ->
                val accent = when {
                    wc.availableSeats == 0 -> CyberPalette.Coral
                    wc.lowerSeats > 0 -> CyberPalette.Emerald
                    else -> CyberPalette.Amber
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = CyberPalette.ElevatedSurface,
                    border = BorderStroke(1.dp, CyberPalette.Hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = wc.wagonTypeTitle,
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${wc.priceTmt.toInt()} TMT",
                                color = CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = stringResource(R.string.schedule_seats_count_fmt, wc.availableSeats),
                                color = accent,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${wc.lowerSeats} $lowerWord · ${wc.upperSeats} $upperWord",
                                color = CyberPalette.TextMuted,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }

        if (soldOut) {
            TacticalPrimaryButton(
                text = stringResource(R.string.schedule_sold_out_snipe, snipeLabel),
                onClick = onSnipe,
                containerColor = CyberPalette.Amber,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            TacticalSecondaryButton(
                text = snipeLabel,
                onClick = onSnipe,
                modifier = Modifier.fillMaxWidth(),
            )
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
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.BorderStrong),
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .clickable { if (scanning) onCancelScan() else onScan() },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (scanning) {
                        CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = CyberPalette.Cyan)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(
                            if (scanning) R.string.schedule_radar_scanning else R.string.schedule_radar_scan_btn,
                        ),
                        color = CyberPalette.TextPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
        if (days.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                days.take(5).forEach { day ->
                    val selected = day.dateIso == selectedDate
                    val available = day.hasSeats || (day.totalSeats ?: 0) > 0
                    val minPrice = day.minPriceTmt
                    val accent = when {
                        day.loading -> CyberPalette.Cyan
                        day.failed -> CyberPalette.TextMuted
                        available -> CyberPalette.Emerald
                        else -> CyberPalette.Coral
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) CyberPalette.SurfaceHover else CyberPalette.ElevatedSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) CyberPalette.Cyan.copy(alpha = 0.65f) else CyberPalette.Hairline,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectDate(day.dateIso) },
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = formatShortDate(day.dateIso),
                                color = CyberPalette.TextPrimary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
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
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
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
    CyberCard(borderColor = CyberPalette.Hairline) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "${offer.serviceNumber} · ${offer.departureTime} → ${offer.arrivalTime}",
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${offer.originLabel} → ${offer.destinationLabel}",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                color = if (offer.mode == TransportVertical.AIR) CyberPalette.SkyAccent else CyberPalette.TextSecondary,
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
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
            )
            TacticalSecondaryButton(
                text = snipeLabel,
                onClick = onSnipe,
            )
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
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "${entry.serviceNumber} · ${entry.departureTime} → ${entry.arrivalTime}",
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${entry.originLabel} → ${entry.destinationLabel} · ${entry.durationLabel}",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TacticalSecondaryButton(
                text = snipeLabel,
                onClick = onSnipe,
            )
        }
        if (entry.operatingDays.isNotEmpty()) {
            Text(
                text = entry.operatingDays.joinToString(", "),
                color = CyberPalette.TextMuted,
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
