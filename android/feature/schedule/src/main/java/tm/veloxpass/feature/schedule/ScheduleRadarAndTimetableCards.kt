package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.ScheduleSourceDomain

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
        RadarHeaderRow(scanning = scanning, onScan = onScan, onCancelScan = onCancelScan)
        if (days.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                days.take(5).forEach { day ->
                    RadarDayCell(
                        day = day,
                        selected = day.dateIso == selectedDate,
                        onClick = { onSelectDate(day.dateIso) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun RadarHeaderRow(
    scanning: Boolean,
    onScan: () -> Unit,
    onCancelScan: () -> Unit,
) {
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
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = CyberPalette.Cyan,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                val btnTextRes = if (scanning) {
                    R.string.schedule_radar_scanning
                } else {
                    R.string.schedule_radar_scan_btn
                }
                Text(
                    text = stringResource(btnTextRes),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun RadarDayCell(
    day: SeatRadarDay,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val available = day.hasSeats || (day.totalSeats ?: 0) > 0
    val minPrice = day.minPriceTmt
    val accent = when {
        day.loading -> CyberPalette.Cyan
        day.failed -> CyberPalette.TextMuted
        !available -> CyberPalette.Coral
        (day.totalSeats ?: 6) <= 5 -> CyberPalette.Amber
        else -> CyberPalette.Emerald
    }
    val statusText = when {
        day.loading -> "…"
        day.failed -> stringResource(R.string.schedule_radar_err)
        day.totalSeats != null -> stringResource(R.string.schedule_seats_count_fmt, day.totalSeats)
        day.hasSeats && minPrice != null && minPrice > 0.0 ->
            stringResource(R.string.schedule_radar_avail_fmt, minPrice.toInt())
        day.hasSeats -> stringResource(R.string.schedule_radar_has_seats)
        else -> stringResource(R.string.schedule_seats_count_fmt, 0)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) CyberPalette.SurfaceHover else CyberPalette.ElevatedSurface,
        border = BorderStroke(
            1.dp,
            if (selected) CyberPalette.Cyan.copy(alpha = 0.65f) else CyberPalette.Hairline,
        ),
        modifier = modifier.clickable(onClick = onClick),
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
                text = statusText,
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
        val liveNote = entry.summaryNote?.trim()?.takeIf { it.isNotEmpty() }
        if (entry.operatingDays.isNotEmpty() || liveNote != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.operatingDays.isNotEmpty()) {
                    Text(
                        text = entry.operatingDays.joinToString(", "),
                        color = CyberPalette.TextMuted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
                if (liveNote != null) {
                    CyberStatusChip(
                        label = liveNote,
                        color = CyberPalette.Emerald,
                    )
                }
                // A row from the bundled timetable must never look live (#146).
                if (entry.source == ScheduleSourceDomain.STATIC) {
                    CyberStatusChip(
                        label = "STATIC",
                        color = CyberPalette.Amber,
                    )
                }
            }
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
