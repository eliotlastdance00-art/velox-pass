package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.TransportVertical

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StepCriteriaContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    CyberCard {
        if (state.mode == TransportVertical.RAIL) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.sniper_rail_prefs), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { vm.setShowWagonMap(true) }) {
                    Text("Seat Map", color = CyberPalette.Cyan)
                }
            }
            val selectedList = state.railWagonTypes.toList()
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    2L to stringResource(R.string.sniper_coupe),
                    3L to stringResource(R.string.sniper_plazkart),
                    4L to stringResource(R.string.sniper_lux),
                    5L to "VIP",
                ).forEach { (code, label) ->
                    val priorityIdx = selectedList.indexOf(code)
                    val chipText = if (priorityIdx >= 0) "#${priorityIdx + 1} $label" else label
                    FilterChip(
                        selected = priorityIdx >= 0,
                        onClick = { vm.toggleRailWagonType(code) },
                        label = { Text(chipText) },
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    BerthPreferenceDomain.ANY to stringResource(R.string.sniper_berth_any),
                    BerthPreferenceDomain.LOWER_PREFERRED to stringResource(R.string.sniper_berth_lower_pref),
                    BerthPreferenceDomain.LOWER_ONLY to stringResource(R.string.sniper_berth_lower_only),
                ).forEach { (pref, label) ->
                    FilterChip(
                        selected = state.railBerthPref == pref,
                        onClick = { vm.setBerthPref(pref) },
                        label = { Text(label) },
                    )
                }
            }
            OutlinedTextField(
                value = state.allowedWagonNumbersText,
                onValueChange = vm::updateAllowedWagons,
                label = { Text("Allowed Wagon #s (optional, e.g. 3, 4)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.railSameCompartment, onCheckedChange = vm::setSameCompartment)
                Text(stringResource(R.string.sniper_same_compartment), color = CyberPalette.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.preferMiddleCompartments, onCheckedChange = vm::setPreferMiddle)
                Text("Prefer middle compartments (away from toilets)", color = CyberPalette.TextPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.departureTimeMin,
                    onValueChange = vm::updateTimeMin,
                    label = { Text("Dep >= HH:MM") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.departureTimeMax,
                    onValueChange = vm::updateTimeMax,
                    label = { Text("Dep <= HH:MM") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            OutlinedTextField(
                value = state.maxTotalTmtText,
                onValueChange = vm::updateMaxBudgetTmt,
                label = { Text("Max Total Budget (TMT, optional)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Text(stringResource(R.string.sniper_air_prefs), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    AirCabinDomain.ECONOMY to stringResource(R.string.sniper_cabin_economy),
                    AirCabinDomain.COMFORT to stringResource(R.string.sniper_cabin_comfort),
                    AirCabinDomain.BUSINESS to stringResource(R.string.sniper_cabin_business),
                ).forEach { (cabin, label) ->
                    FilterChip(
                        selected = state.airCabinPriority.contains(cabin),
                        onClick = { vm.toggleAirCabin(cabin) },
                        label = { Text(label) },
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.airDirectOnly, onCheckedChange = vm::setAirDirectOnly)
                Text(stringResource(R.string.sniper_air_direct), color = CyberPalette.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.airRequireBaggage, onCheckedChange = vm::setAirBaggage)
                Text(stringResource(R.string.sniper_air_baggage), color = CyberPalette.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.airRefundableOnly, onCheckedChange = vm::setAirRefundable)
                Text(stringResource(R.string.sniper_air_refundable), color = CyberPalette.TextPrimary)
            }
        }
    }
}
