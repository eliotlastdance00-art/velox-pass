package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Hotel
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Train
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.TransportVertical

private data class WagonPriorityOption(
    val code: Long,
    val title: String,
    val desc: String,
    val vip: Boolean,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskBuilderPreferencesCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
) {
    CyberCard {
        if (state.mode == TransportVertical.RAIL) {
            RailPreferencesContent(state = state, vm = vm)
        } else {
            AirPreferencesContent(state = state, vm = vm)
        }
    }
}

@Composable
private fun RailPreferencesContent(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
) {
    Text(
        text = stringResource(R.string.sniper_rail_prefs),
        color = CyberPalette.TextPrimary,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
    )
    Text(
        text = stringResource(R.string.sniper_wagon_priority_hint),
        color = CyberPalette.TextSecondary,
        style = MaterialTheme.typography.labelSmall,
    )
    val options = listOf(
        WagonPriorityOption(
            code = 3L,
            title = stringResource(R.string.sniper_plazkart),
            subtitle = stringResource(R.string.sniper_wagon_plazkart_desc),
            vip = false,
        ),
        WagonPriorityOption(
            code = 2L,
            title = stringResource(R.string.sniper_coupe),
            subtitle = stringResource(R.string.sniper_wagon_coupe_desc),
            vip = false,
        ),
        WagonPriorityOption(
            code = 4L,
            title = stringResource(R.string.sniper_lux),
            subtitle = stringResource(R.string.sniper_wagon_sw_desc),
            vip = true,
        ),
        WagonPriorityOption(5L, "VIP", stringResource(R.string.sniper_wagon_vip_desc), true),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { opt ->
            val priorityIdx = state.railWagonTypes.indexOf(opt.code)
            val selected = priorityIdx >= 0
            val accent = when {
                opt.vip -> CyberPalette.Amber
                selected -> CyberPalette.Cyan
                else -> CyberPalette.Hairline
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    selected && opt.vip -> CyberPalette.Amber.copy(alpha = 0.08f)
                    selected -> CyberPalette.Cyan.copy(alpha = 0.07f)
                    else -> CyberPalette.ElevatedSurface
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (selected) accent.copy(alpha = 0.65f) else CyberPalette.Hairline,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.toggleRailWagonType(opt.code) },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CyberPalette.CardSurface)
                            .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when {
                                opt.vip -> Icons.Outlined.Star
                                opt.code == 2L -> Icons.Outlined.Hotel
                                else -> Icons.Outlined.Train
                            },
                            contentDescription = null,
                            tint = when {
                                opt.vip -> CyberPalette.Amber
                                selected -> CyberPalette.Cyan
                                else -> CyberPalette.TextSecondary
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = opt.title,
                                color = if (opt.vip && selected) CyberPalette.Amber else CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (opt.vip) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(CyberPalette.Amber.copy(alpha = 0.2f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = "★ VIP",
                                        color = CyberPalette.Amber,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                        Text(
                            text = opt.desc,
                            color = CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(if (opt.vip) CyberPalette.Amber else CyberPalette.Cyan)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "#${priorityIdx + 1}",
                                color = CyberPalette.Obsidian,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
    }
    HorizontalDivider(color = CyberPalette.Hairline)
    Text(
        text = stringResource(R.string.sniper_berth_title),
        color = CyberPalette.TextSecondary,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0C0F14))
            .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(
            BerthPreferenceDomain.ANY to stringResource(R.string.sniper_berth_any),
            BerthPreferenceDomain.LOWER_PREFERRED to stringResource(R.string.sniper_berth_lower_pref),
            BerthPreferenceDomain.LOWER_ONLY to stringResource(R.string.sniper_berth_lower_only),
        ).forEach { (pref, label) ->
            val active = state.railBerthPref == pref
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (active) CyberPalette.ElevatedSurface else Color.Transparent)
                    .then(
                        if (active) {
                            Modifier.border(1.dp, CyberPalette.BorderStrong, RoundedCornerShape(7.dp))
                        } else {
                            Modifier
                        },
                    )
                    .clickable { vm.setBerthPref(pref) }
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (active) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AirPreferencesContent(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
) {
    Text(
        text = stringResource(R.string.sniper_air_prefs),
        color = CyberPalette.TextPrimary,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            AirCabinDomain.ECONOMY to stringResource(R.string.sniper_cabin_economy),
            AirCabinDomain.COMFORT to stringResource(R.string.sniper_cabin_comfort),
            AirCabinDomain.BUSINESS to stringResource(R.string.sniper_cabin_business),
        ).forEach { (cabin, label) ->
            val idx = state.airCabinPriority.indexOf(cabin)
            FilterChip(
                selected = idx >= 0,
                onClick = { vm.toggleAirCabin(cabin) },
                label = { Text(if (idx >= 0) "#${idx + 1} $label" else label) },
            )
        }
    }
    ClickableCheckRow(
        checked = state.airDirectOnly,
        label = stringResource(R.string.sniper_air_direct),
        onCheckedChange = vm::setAirDirectOnly,
    )
    ClickableCheckRow(
        checked = state.airRequireBaggage,
        label = stringResource(R.string.sniper_air_baggage),
        onCheckedChange = vm::setAirBaggage,
    )
    ClickableCheckRow(
        checked = state.airRefundableOnly,
        label = stringResource(R.string.sniper_air_refundable),
        onCheckedChange = vm::setAirRefundable,
    )
}

@Composable
private fun ClickableCheckRow(
    checked: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onCheckedChange)
        Text(
            text = label,
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
