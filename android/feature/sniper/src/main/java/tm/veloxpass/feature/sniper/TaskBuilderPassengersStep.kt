package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical

@Composable
fun StepPassengersContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var groupNameInput by remember { mutableStateOf("") }

    if (showGroupDialog) {
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            containerColor = CyberPalette.CardSurface,
            title = { Text("Save Passenger Group", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = groupNameInput,
                    onValueChange = { groupNameInput = it },
                    label = { Text("Group Name (e.g. Family)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.saveCurrentAsGroup(groupNameInput)
                        groupNameInput = ""
                        showGroupDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                ) {
                    Text("Save", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showGroupDialog = false }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.mode == TransportVertical.RAIL) {
                OutlinedButton(
                    onClick = vm::syncCloudPassengers,
                    enabled = !state.syncingCloudPassengers,
                    modifier = Modifier.weight(1f),
                ) {
                    if (state.syncingCloudPassengers) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyberPalette.Cyan)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Sync Railway Pax", color = CyberPalette.Cyan)
                }
            }
            OutlinedButton(
                onClick = { showGroupDialog = true },
                modifier = Modifier.weight(1f),
            ) {
                Text("Save Group", color = CyberPalette.Emerald)
            }
        }

        if (state.passengerGroups.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.passengerGroups, key = { it.id }) { grp ->
                    OutlinedButton(onClick = { vm.applyPassengerGroup(grp) }) {
                        Text("${grp.name} (${grp.passengerIds.size})", color = CyberPalette.Emerald)
                    }
                }
            }
        }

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
