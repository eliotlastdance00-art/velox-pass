package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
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
    onOpenReturnDatePicker: () -> Unit,
    onClearReturnDate: () -> Unit,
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
                        color = CyberPalette.TextMuted,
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
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.mode == TransportVertical.AIR && state.originId.isNotBlank()) {
                            Text(
                                text = state.originId,
                                color = CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                HorizontalDivider(color = CyberPalette.Hairline, modifier = Modifier.padding(vertical = 3.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenDestinationPicker)
                        .padding(vertical = 5.dp, horizontal = 4.dp),
                ) {
                    Text(
                        text = strings.destinationLabel.uppercase(),
                        color = CyberPalette.TextMuted,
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
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (state.mode == TransportVertical.AIR && state.destinationId.isNotBlank()) {
                            Text(
                                text = state.destinationId,
                                color = CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }

            TacticalIconButton(
                icon = CyberIcons.Swap,
                contentDescription = null,
                onClick = onSwapLocations,
                tint = CyberPalette.TextPrimary,
                borderColor = CyberPalette.BorderStrong,
            )
        }

        Surface(
            shape = RoundedCornerShape(9.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenDatePicker),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Outlined.CalendarMonth,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = formatDisplayDateWithWeekday(state.travelDateIso, language),
                        color = CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = stringResource(R.string.schedule_change_btn),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        QuickDateStrip(
            today = todayIso,
            selectedDate = state.travelDateIso,
            mode = state.mode,
            onSelectDate = onSelectDate,
        )

        if (state.mode == TransportVertical.AIR && state.tab == ScheduleTabKind.AVAILABILITY) {
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenReturnDatePicker),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (state.returnDateIso.isNotBlank()) {
                            formatDisplayDateWithWeekday(state.returnDateIso, language)
                        } else {
                            stringResource(R.string.schedule_return_date_optional)
                        },
                        color = if (state.returnDateIso.isNotBlank()) {
                            CyberPalette.SkyAccent
                        } else {
                            CyberPalette.TextSecondary
                        },
                        fontFamily = if (state.returnDateIso.isNotBlank()) FontFamily.Monospace else FontFamily.Default,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.returnDateIso.isNotBlank()) {
                        IconButton(onClick = onClearReturnDate, modifier = Modifier.size(24.dp)) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = strings.closeLabel,
                                tint = CyberPalette.TextSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.schedule_one_way_tag),
                            color = CyberPalette.TextMuted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TacticalPrimaryButton(
                text = strings.searchBtn,
                onClick = onSearch,
                enabled = !state.loading,
                icon = Icons.Outlined.Search,
                modifier = Modifier.weight(1f),
            )
            TacticalSecondaryButton(
                text = strings.snipeBtn,
                onClick = onCreateSniper,
                icon = CyberIcons.Bolt,
                modifier = Modifier.weight(1f).height(42.dp),
            )
        }
    }
}
