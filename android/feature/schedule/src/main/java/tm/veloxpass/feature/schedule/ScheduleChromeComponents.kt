package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.MultimodalCorridorMapper
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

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
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, color = CyberPalette.TextMuted, style = MaterialTheme.typography.labelSmall)
                if (code.isNotBlank()) {
                    Text(
                        text = code,
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                text = value.ifBlank { code },
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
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
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(presets) { (date, tag) ->
            val iso = date.toString()
            val selected = iso == selectedDate
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = if (selected) CyberPalette.ElevatedSurface else Color(0xFF0C0F14),
                border = BorderStroke(
                    1.dp,
                    if (selected) CyberPalette.Cyan.copy(alpha = 0.65f) else CyberPalette.Hairline,
                ),
                modifier = Modifier.clickable { onSelectDate(iso) },
            ) {
                Text(
                    text = "${formatShortDate(iso)} · $tag",
                    color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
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
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(if (selected) CyberPalette.ElevatedSurface else Color.Transparent)
            .then(
                if (selected) {
                    Modifier.border(1.dp, CyberPalette.BorderStrong, RoundedCornerShape(7.dp))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun EmptySearchSniperPrompt(
    state: ScheduleUiState,
    emptyResults: String,
    promptRes: Int,
    snipeLabel: String,
    onSnipe: () -> Unit,
    onSwitchCorridor: () -> Unit,
) {
    if (!state.hasSearched) {
        EmptyResultsCard(emptyResults)
        return
    }
    val crossCorridor = MultimodalCorridorMapper.findCrossModeCorridor(
        currentMode = state.mode,
        originId = state.originId,
        destinationId = state.destinationId,
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        EmptyResultsCard(emptyResults)
        if (crossCorridor != null) {
            val switchRes = if (crossCorridor.targetMode == TransportVertical.RAIL) {
                R.string.schedule_try_rail_corridor
            } else {
                R.string.schedule_try_air_corridor
            }
            TacticalSecondaryButton(
                text = stringResource(switchRes),
                onClick = onSwitchCorridor,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        TacticalPrimaryButton(
            text = stringResource(promptRes, snipeLabel),
            onClick = onSnipe,
            icon = CyberIcons.Bolt,
            containerColor = CyberPalette.Amber,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
