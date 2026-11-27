package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

@Composable
fun StepRouteContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel, railLabel: String, airLabel: String) {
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
        val today = LocalDate.now()
        val lead = if (state.mode == TransportVertical.RAIL) 14L else 30L
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(today.plusDays(1), today.plusDays(7), today.plusDays(lead))) { d ->
                val iso = d.toString()
                FilterChip(
                    selected = state.travelDateIso == iso,
                    onClick = { vm.updateDate(iso) },
                    label = { Text(iso) },
                )
            }
        }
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

@Composable
fun StepPassengersContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.savedPassengers.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.savedPassengers) { tpl ->
                    OutlinedButton(onClick = { vm.addPassengerFromTemplate(tpl) }) {
                        Text("+ ${tpl.name} ${tpl.surname}", color = CyberPalette.Cyan)
                    }
                }
            }
        }
        state.passengers.forEachIndexed { idx, p ->
            val ageGroup = PassengerRules.airAgeGroup(p.dobIso)
            val isChildRail = PassengerRules.isChildForMode(p.dobIso, TransportVertical.RAIL)
            CyberCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.sniper_passenger_n, idx + 1), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (state.mode == TransportVertical.AIR && ageGroup != null) {
                            CyberStatusChip(ageGroup.name, CyberPalette.SkyAccent)
                        } else if (state.mode == TransportVertical.RAIL && isChildRail != null) {
                            CyberStatusChip(if (isChildRail) "CHILD <10" else "ADULT", CyberPalette.Cyan)
                        }
                        if (state.passengers.size > 1) {
                            OutlinedButton(onClick = { vm.removePassenger(idx) }) {
                                Text("×", color = CyberPalette.Coral)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = p.name,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(name = v) } },
                        label = { Text(stringResource(R.string.sniper_name)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = p.surname,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(surname = v) } },
                        label = { Text(stringResource(R.string.sniper_surname)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = p.gender == "male",
                        onClick = { vm.updatePassenger(idx) { it.copy(gender = "male") } },
                        label = { Text(stringResource(R.string.sniper_gender_male)) },
                    )
                    FilterChip(
                        selected = p.gender == "female",
                        onClick = { vm.updatePassenger(idx) { it.copy(gender = "female") } },
                        label = { Text(stringResource(R.string.sniper_gender_female)) },
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = p.identityType == "passport",
                            onClick = { vm.updatePassenger(idx) { it.copy(identityType = "passport") } },
                            label = { Text(stringResource(R.string.sniper_doc_passport)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = p.identityType == "birth_certificate",
                            onClick = { vm.updatePassenger(idx) { it.copy(identityType = "birth_certificate") } },
                            label = { Text(stringResource(R.string.sniper_doc_birth)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = p.identityType == "military_card",
                            onClick = { vm.updatePassenger(idx) { it.copy(identityType = "military_card") } },
                            label = { Text(stringResource(R.string.sniper_doc_military)) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = p.dobIso,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(dobIso = v) } },
                        label = { Text(stringResource(R.string.sniper_dob)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = p.identityPrefix,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityPrefix = v) } },
                        label = { Text(stringResource(R.string.sniper_doc_series)) },
                        singleLine = true,
                        modifier = Modifier.weight(0.55f),
                    )
                }
                OutlinedTextField(
                    value = p.identityNumber,
                    onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityNumber = v) } },
                    label = { Text(stringResource(R.string.sniper_doc_number)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.mode == TransportVertical.AIR) {
                    OutlinedTextField(
                        value = p.passportExpiryIso,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(passportExpiryIso = v) } },
                        label = { Text(stringResource(R.string.sniper_passport_expiry)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        OutlinedButton(onClick = vm::addBlankPassenger, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sniper_add_passenger), color = CyberPalette.Cyan)
        }
    }
}

@Composable
fun StepCriteriaContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    CyberCard {
        if (state.mode == TransportVertical.RAIL) {
            Text(stringResource(R.string.sniper_rail_prefs), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    2L to stringResource(R.string.sniper_plazkart),
                    3L to stringResource(R.string.sniper_coupe),
                    4L to stringResource(R.string.sniper_lux),
                ).forEach { (code, label) ->
                    FilterChip(
                        selected = state.railWagonTypes.contains(code),
                        onClick = { vm.toggleRailWagonType(code) },
                        label = { Text(label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.railSameCompartment, onCheckedChange = vm::setSameCompartment)
                Text(stringResource(R.string.sniper_same_compartment), color = CyberPalette.TextPrimary)
            }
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
