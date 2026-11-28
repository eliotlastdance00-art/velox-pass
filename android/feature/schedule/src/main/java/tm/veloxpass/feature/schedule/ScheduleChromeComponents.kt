package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

@Composable
internal fun SitePingBadge(
    latencyMs: Long?,
    checking: Boolean,
    onClick: () -> Unit,
) {
    val accent = when {
        checking -> CyberPalette.Cyan
        latencyMs != null -> CyberPalette.Emerald
        else -> CyberPalette.Coral
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Text(
            text = when {
                checking -> "..."
                latencyMs != null -> "${latencyMs}ms"
                else -> "OFF"
            },
            color = accent,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
        )
    }
}

@Composable
internal fun LocationChipButton(
    title: String,
    value: String,
    code: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                if (code.isNotBlank()) {
                    Text(
                        text = code,
                        color = CyberPalette.Cyan,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                text = value.ifBlank { code },
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun QuickDateStrip(
    today: LocalDate,
    selectedDate: String,
    mode: TransportVertical,
    onSelectDate: (String) -> Unit,
) {
    val lead = if (mode == TransportVertical.RAIL) 14L else 30L
    val presets = listOf(
        today to "0d",
        today.plusDays(1) to "+1d",
        today.plusDays(2) to "+2d",
        today.plusDays(7) to "+7d",
        today.plusDays(lead) to "+${lead}d",
    )
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(presets) { (date, tag) ->
            val iso = date.toString()
            val selected = iso == selectedDate
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (selected) CyberPalette.Cyan.copy(alpha = 0.16f) else CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
                modifier = Modifier.clickable { onSelectDate(iso) },
            ) {
                Text(
                    text = "${formatShortDate(iso)} ($tag)",
                    color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
internal fun TabPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(9.dp),
        color = if (selected) CyberPalette.Cyan.copy(alpha = 0.16f) else CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp, horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) CyberPalette.Cyan else CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
    }
}
