package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

@Composable
internal fun ScheduleSearchCard(
    state: ScheduleUiState,
    strings: ScheduleStrings,
    language: AppLanguage,
    todayIso: LocalDate,
    onOpenOriginPicker: () -> Unit,
    onOpenDestinationPicker: () -> Unit,
    onSwapLocations: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onSelectDate: (String) -> Unit,
    onSearch: () -> Unit,
    onCreateSniper: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Hairline) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.height(92.dp).padding(vertical = 8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(CyberPalette.Cyan),
                )
                Canvas(modifier = Modifier.weight(1f).width(2.dp).padding(vertical = 4.dp)) {
                    drawLine(
                        color = CyberPalette.Hairline,
                        start = Offset(size.width / 2f, 0f),
                        end = Offset(size.width / 2f, size.height),
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                    )
                }
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(CyberPalette.Emerald),
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenOriginPicker)
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                ) {
                    Text(
                        text = strings.originLabel.uppercase(),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.originLabel.ifBlank { state.originId },
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.mode == TransportVertical.AIR && state.originId.isNotBlank()) {
                            Text(
                                text = state.originId,
                                color = CyberPalette.Cyan,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }

                HorizontalDivider(color = CyberPalette.Hairline, modifier = Modifier.padding(vertical = 4.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenDestinationPicker)
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                ) {
                    Text(
                        text = strings.destinationLabel.uppercase(),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.destinationLabel.ifBlank { state.destinationId },
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.mode == TransportVertical.AIR && state.destinationId.isNotBlank()) {
                            Text(
                                text = state.destinationId,
                                color = CyberPalette.Emerald,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onSwapLocations,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(CyberPalette.ElevatedSurface)
                    .border(1.dp, CyberPalette.Cyan.copy(alpha = 0.35f), CircleShape),
            ) {
                Icon(CyberIcons.Swap, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(20.dp))
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenDatePicker),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CyberPalette.Cyan.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.CalendarMonth,
                            contentDescription = null,
                            tint = CyberPalette.Cyan,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Text(
                        text = formatDisplayDateWithWeekday(state.travelDateIso, language),
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = "${stringResource(R.string.schedule_change_btn)} ▾",
                    color = CyberPalette.Cyan,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        QuickDateStrip(
            today = todayIso,
            selectedDate = state.travelDateIso,
            mode = state.mode,
            onSelectDate = onSelectDate,
        )

        Button(
            onClick = onSearch,
            enabled = !state.loading,
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = CyberPalette.Obsidian,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = strings.searchBtn,
                color = CyberPalette.Obsidian,
                fontWeight = FontWeight.Bold,
            )
        }

        OutlinedButton(
            onClick = onCreateSniper,
            border = BorderStroke(1.dp, CyberPalette.Emerald.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) {
            Icon(CyberIcons.Bolt, contentDescription = null, tint = CyberPalette.Emerald, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.snipeBtn, color = CyberPalette.Emerald, fontWeight = FontWeight.SemiBold)
        }
    }
}
