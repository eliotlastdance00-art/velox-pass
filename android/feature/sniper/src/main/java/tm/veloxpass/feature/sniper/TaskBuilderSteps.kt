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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import uniffi.velox_app_ffi.FfiAirCabinClass
import uniffi.velox_app_ffi.FfiBerthPreference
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { vm.openPicker("origin") },
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.ElevatedSurface,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text("Origin", color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(state.originLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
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
                    Text("Destination", color = CyberPalette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                    Text(state.destinationLabel, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                }
            }
        }
        OutlinedTextField(
            value = state.travelDateIso,
            onValueChange = vm::updateDate,
            label = { Text("YYYY-MM-DD") },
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
            label = { Text(if (state.mode == TransportVertical.RAIL) "Train # (optional)" else "Flight # (optional)") },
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
                    Text("Passenger #${idx + 1}", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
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
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = p.surname,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(surname = v) } },
                        label = { Text("Surname") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = p.dobIso,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(dobIso = v) } },
                        label = { Text("DOB (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = p.identityPrefix,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityPrefix = v) } },
                        label = { Text("Series") },
                        singleLine = true,
                        modifier = Modifier.weight(0.55f),
                    )
                }
                OutlinedTextField(
                    value = p.identityNumber,
                    onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityNumber = v) } },
                    label = { Text("Document Number") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.mode == TransportVertical.AIR) {
                    OutlinedTextField(
                        value = p.passportExpiryIso,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(passportExpiryIso = v) } },
                        label = { Text("Passport Expiry (YYYY-MM-DD, optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        OutlinedButton(onClick = vm::addBlankPassenger, modifier = Modifier.fillMaxWidth()) {
            Text("+ Add Passenger", color = CyberPalette.Cyan)
        }
    }
}

@Composable
fun StepCriteriaContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    CyberCard {
        if (state.mode == TransportVertical.RAIL) {
            Text("Rail Preferences", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(2L to "Plazkart", 3L to "Coupe", 4L to "SV/Lux").forEach { (code, label) ->
                    FilterChip(
                        selected = state.railWagonTypes.contains(code),
                        onClick = { vm.toggleRailWagonType(code) },
                        label = { Text(label) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    FfiBerthPreference.ANY to "Any",
                    FfiBerthPreference.LOWER_PREFERRED to "Lower Pref",
                    FfiBerthPreference.LOWER_ONLY to "Lower Only",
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
                Text("Prefer same compartment", color = CyberPalette.TextPrimary)
            }
        } else {
            Text("Aviation Preferences", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    FfiAirCabinClass.ECONOMY to "Economy",
                    FfiAirCabinClass.COMFORT to "Comfort",
                    FfiAirCabinClass.BUSINESS to "Business",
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
                Text("Direct flights only", color = CyberPalette.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.airRequireBaggage, onCheckedChange = vm::setAirBaggage)
                Text("Require checked baggage", color = CyberPalette.TextPrimary)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = state.airRefundableOnly, onCheckedChange = vm::setAirRefundable)
                Text("Refundable fares only", color = CyberPalette.TextPrimary)
            }
        }
    }
}

@Composable
fun StepTriggerPaymentContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    CyberCard {
        Text("Trigger & Payment", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.triggerChoice == TriggerChoice.IMMEDIATE,
                onClick = { vm.setTriggerChoice(TriggerChoice.IMMEDIATE) },
                label = { Text("Immediate") },
            )
            FilterChip(
                selected = state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE,
                onClick = { vm.setTriggerChoice(TriggerChoice.MIDNIGHT_RELEASE) },
                label = {
                    val days = if (state.mode == TransportVertical.RAIL) "14d" else "30d"
                    Text("Midnight ($days)")
                },
            )
        }
        if (state.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
            val preview = vm.midnightReleasePreview()
            Text(
                text = preview?.let { "Alarm scheduled: $it (Ashgabat)" } ?: "Date already inside release window",
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.paymentChoice == PaymentChoice.NOTIFY_ONLY,
                onClick = { vm.setPaymentChoice(PaymentChoice.NOTIFY_ONLY) },
                label = { Text("Notify") },
            )
            FilterChip(
                selected = state.paymentChoice == PaymentChoice.RESERVE_ONLY,
                onClick = { vm.setPaymentChoice(PaymentChoice.RESERVE_ONLY) },
                label = { Text("Reserve") },
            )
            FilterChip(
                selected = state.paymentChoice == PaymentChoice.AUTO_PAY,
                onClick = { vm.setPaymentChoice(PaymentChoice.AUTO_PAY) },
                label = { Text("AutoPay") },
            )
        }
        if (state.paymentChoice == PaymentChoice.AUTO_PAY) {
            if (state.savedCards.isEmpty()) {
                Text("Add a bank card in Vault first", color = CyberPalette.Coral, style = MaterialTheme.typography.bodySmall)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.savedCards) { card ->
                        FilterChip(
                            selected = state.selectedCardId == card.id,
                            onClick = { vm.setCardId(card.id) },
                            label = { Text("${card.label} ${card.maskedPan()}") },
                        )
                    }
                }
            }
        } else if (state.paymentChoice == PaymentChoice.RESERVE_ONLY) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.bank == VaultBankKind.ALTYN_ASYR,
                    onClick = { vm.setBank(VaultBankKind.ALTYN_ASYR) },
                    label = { Text("Altyn Asyr") },
                )
                FilterChip(
                    selected = state.bank == VaultBankKind.SENAGAT_BANK,
                    onClick = { vm.setBank(VaultBankKind.SENAGAT_BANK) },
                    label = { Text("Senagat") },
                )
            }
        }
        OutlinedTextField(
            value = state.contactPhone,
            onValueChange = vm::setContactPhone,
            label = { Text("Contact Phone (+993)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Dry Run (simulate without booking)", color = CyberPalette.TextSecondary)
            Switch(checked = state.dryRun, onCheckedChange = vm::setDryRun)
        }
    }
}
