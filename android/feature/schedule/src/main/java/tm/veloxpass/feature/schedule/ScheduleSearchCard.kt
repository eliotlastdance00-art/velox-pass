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
import tm.veloxpass.core.designsystem.CyberStatusChip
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
        RouteSelectorRow(
            state = state,
            strings = strings,
            onOpenOriginPicker = onOpenOriginPicker,
            onOpenDestinationPicker = onOpenDestinationPicker,
            onSwapLocations = onSwapLocations,
        )
        TravelDateRow(
            travelDateIso = state.travelDateIso,
            language = language,
            mode = state.mode,
            isInternationalAir = state.isInternationalAir,
            onOpenDatePicker = onOpenDatePicker,
        )
        QuickDateStrip(
            today = todayIso,
            selectedDate = state.travelDateIso,
            mode = state.mode,
            onSelectDate = onSelectDate,
        )
        if (state.mode == TransportVertical.AIR && state.tab == ScheduleTabKind.AVAILABILITY) {
            ReturnDateSelectorRow(
                returnDateIso = state.returnDateIso,
                language = language,
                closeLabel = strings.closeLabel,
                onOpenReturnDatePicker = onOpenReturnDatePicker,
                onClearReturnDate = onClearReturnDate,
            )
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

@Composable
private fun RouteSelectorRow(
    state: ScheduleUiState,
    strings: ScheduleStrings,
    onOpenOriginPicker: () -> Unit,
    onOpenDestinationPicker: () -> Unit,
    onSwapLocations: () -> Unit,
) {
    val isAir = state.mode == TransportVertical.AIR
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RouteConnectorTrack(isAir = isAir)
        Column(modifier = Modifier.weight(1f)) {
            RouteEndpointSlot(
                overline = strings.originLabel.uppercase(),
                label = state.originLabel.ifBlank { state.originId },
                code = if (isAir) state.originId else "",
                onClick = onOpenOriginPicker,
            )
            HorizontalDivider(color = CyberPalette.Hairline, modifier = Modifier.padding(vertical = 3.dp))
            RouteEndpointSlot(
                overline = strings.destinationLabel.uppercase(),
                label = state.destinationLabel.ifBlank { state.destinationId },
                code = if (isAir) state.destinationId else "",
                onClick = onOpenDestinationPicker,
            )
        }
        TacticalIconButton(
            icon = CyberIcons.Swap,
            contentDescription = null,
            onClick = onSwapLocations,
            tint = CyberPalette.TextPrimary,
            borderColor = CyberPalette.BorderStrong,
        )
    }
}

@Composable
private fun RouteConnectorTrack(isAir: Boolean) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.height(86.dp).padding(vertical = 8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (isAir) CyberPalette.SkyAccent else CyberPalette.Cyan),
        )
        Canvas(modifier = Modifier.weight(1f).width(2.dp).padding(vertical = 4.dp)) {
            drawLine(
                color = CyberPalette.BorderStrong,
                start = Offset(size.width / 2f, 0f),
                end = Offset(size.width / 2f, size.height),
                strokeWidth = 2.5f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f),
            )
        }
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(CyberPalette.Emerald),
        )
    }
}

@Composable
private fun RouteEndpointSlot(
    overline: String,
    label: String,
    code: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp, horizontal = 4.dp),
    ) {
        Text(
            text = overline,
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
                text = label,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 6.dp),
            )
            if (code.isNotBlank()) {
                Text(
                    text = code,
                    color = CyberPalette.SkyAccent,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun TravelDateRow(
    travelDateIso: String,
    language: AppLanguage,
    mode: TransportVertical,
    isInternationalAir: Boolean,
    onOpenDatePicker: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDatePicker),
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
                    text = formatDisplayDateWithWeekday(travelDateIso, language),
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (mode == TransportVertical.AIR) {
                CyberStatusChip(
                    label = stringResource(
                        if (isInternationalAir) R.string.schedule_scope_intl else R.string.schedule_scope_domestic,
                    ),
                    color = if (isInternationalAir) CyberPalette.SkyAccent else CyberPalette.Emerald,
                )
            } else {
                Text(
                    text = stringResource(R.string.schedule_change_btn),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun ReturnDateSelectorRow(
    returnDateIso: String,
    language: AppLanguage,
    closeLabel: String,
    onOpenReturnDatePicker: () -> Unit,
    onClearReturnDate: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenReturnDatePicker),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (returnDateIso.isNotBlank()) {
                    formatDisplayDateWithWeekday(returnDateIso, language)
                } else {
                    stringResource(R.string.schedule_return_date_optional)
                },
                color = if (returnDateIso.isNotBlank()) CyberPalette.SkyAccent else CyberPalette.TextSecondary,
                fontFamily = if (returnDateIso.isNotBlank()) FontFamily.Monospace else FontFamily.Default,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
            if (returnDateIso.isNotBlank()) {
                IconButton(onClick = onClearReturnDate, modifier = Modifier.size(24.dp)) {
                    Icon(
                        Icons.Outlined.Close,
                        closeLabel,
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
