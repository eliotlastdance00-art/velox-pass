package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.TransportVertical

@Composable
fun StepRouteContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel, railLabel: String, airLabel: String) {
    val today = vm.todayAshgabat()
    val lead = if (state.mode == TransportVertical.RAIL) 14L else 30L
    val datePresets = listOf(
        today.plusDays(1),
        today.plusDays(2),
        today.plusDays(3),
        today.plusDays(7),
        today.plusDays(lead),
    )

    CyberCard {
        TransportModeSwitcher(
            selected = state.mode,
            railLabel = railLabel,
            airLabel = airLabel,
            onSelect = vm::selectMode,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.openPicker("origin") },
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(state.originId, color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(state.originLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = vm::swapLocations) {
                Icon(CyberIcons.Swap, contentDescription = "Swap", tint = CyberPalette.Cyan)
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.openPicker("destination") },
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(state.destinationId, color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(state.destinationLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
        }
        OutlinedTextField(
            value = state.travelDateIso,
            onValueChange = vm::updateDate,
            label = { Text(stringResource(R.string.sniper_travel_date)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(datePresets) { d ->
                val iso = d.toString()
                FilterChip(
                    selected = state.travelDateIso == iso,
                    onClick = { vm.updateDate(iso) },
                    label = { Text(iso) },
                )
            }
        }
        Text(
            text = "Backup Dates (optional fallback)",
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(datePresets) { d ->
                val iso = d.toString()
                if (iso != state.travelDateIso) {
                    FilterChip(
                        selected = state.extraDates.contains(iso),
                        onClick = { vm.toggleExtraDate(iso) },
                        label = { Text("+ ${iso.takeLast(5)}") },
                    )
                }
            }
        }
        OutlinedTextField(
            value = state.returnDateIso,
            onValueChange = vm::updateReturnDate,
            label = { Text("Return Date (optional YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.serviceFilter,
            onValueChange = vm::updateServiceFilter,
            label = {
                Text(
                    stringResource(
                        if (state.mode == TransportVertical.RAIL) R.string.sniper_train_filter else R.string.sniper_flight_filter,
                    ),
                )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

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
            // Correct Rail Wagon Type IDs: 2=Kupe, 3=Plaskart, 4=SW, 5=VIP
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    2L to stringResource(R.string.sniper_coupe),
                    3L to stringResource(R.string.sniper_plazkart),
                    4L to stringResource(R.string.sniper_lux),
                    5L to "VIP",
                ).forEach { (code, label) ->
                    FilterChip(
                        selected = state.railWagonTypes.contains(code),
                        onClick = { vm.toggleRailWagonType(code) },
                        label = { Text(label) },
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
