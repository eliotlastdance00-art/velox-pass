package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StepPassengersContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var groupNameInput by remember { mutableStateOf("") }
    var lastSavedIndex by remember { mutableStateOf<Int?>(null) }

    if (showGroupDialog) {
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            containerColor = CyberPalette.CardSurface,
            title = {
                Text(
                    text = stringResource(R.string.task_save_group_title),
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                OutlinedTextField(
                    value = groupNameInput,
                    onValueChange = { groupNameInput = it },
                    label = { Text(stringResource(R.string.task_group_name_hint)) },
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
                    Text(stringResource(R.string.btn_ok), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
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
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.mode == TransportVertical.RAIL) {
                OutlinedButton(
                    onClick = vm::syncCloudPassengers,
                    enabled = !state.syncingCloudPassengers,
                ) {
                    if (state.syncingCloudPassengers) {
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyberPalette.Cyan)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(R.string.task_sync_pax),
                        color = CyberPalette.Cyan,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            OutlinedButton(onClick = { showGroupDialog = true }) {
                Text(
                    text = stringResource(R.string.task_save_group),
                    color = CyberPalette.Emerald,
                    textAlign = TextAlign.Center,
                )
            }
        }

        if (state.passengerGroups.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.passengerGroups, key = { it.id }) { grp ->
                    FilterChip(
                        selected = false,
                        onClick = { vm.applyPassengerGroup(grp) },
                        label = { Text("${grp.name} (${grp.passengerIds.size})") },
                        trailingIcon = {
                            IconButton(
                                onClick = { vm.deletePassengerGroup(grp.id) },
                                modifier = Modifier.size(18.dp),
                            ) {
                                Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                            }
                        },
                    )
                }
            }
        }

        if (state.savedPassengers.isNotEmpty()) {
            Text(
                text = stringResource(R.string.task_saved_pax_label),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(state.savedPassengers) { tpl ->
                    FilterChip(
                        selected = state.passengers.any {
                            it.identityNumber.equals(tpl.identityNumber, ignoreCase = true) && it.identityNumber.isNotBlank()
                        },
                        onClick = { vm.addPassengerFromTemplate(tpl) },
                        label = { Text("+ ${tpl.name} ${tpl.surname}") },
                    )
                }
            }
        }

        state.passengers.forEachIndexed { idx, p ->
            val ageGroup = PassengerRules.airAgeGroup(p.dobIso)
            val isChildRail = PassengerRules.isChildForMode(p.dobIso, TransportVertical.RAIL)
            val isBirthCert = p.identityType == "birth_certificate"

            CyberCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.sniper_passenger_n, idx + 1),
                        color = CyberPalette.TextPrimary,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.mode == TransportVertical.AIR && ageGroup != null) {
                            val badgeText = when (ageGroup) {
                                tm.veloxpass.core.model.AirAgeGroup.INFANT ->
                                    stringResource(R.string.sniper_tariff_child_fmt, 5)
                                tm.veloxpass.core.model.AirAgeGroup.CHILD ->
                                    stringResource(R.string.sniper_tariff_child_fmt, 12)
                                tm.veloxpass.core.model.AirAgeGroup.ADULT ->
                                    stringResource(R.string.sniper_tariff_adult)
                            }
                            CyberStatusChip(badgeText, CyberPalette.SkyAccent)
                        } else if (state.mode == TransportVertical.RAIL && isChildRail != null) {
                            CyberStatusChip(
                                label = if (isChildRail) stringResource(R.string.sniper_tariff_child_fmt, 10)
                                else stringResource(R.string.sniper_tariff_adult),
                                color = CyberPalette.Cyan,
                            )
                        }
                        IconButton(
                            onClick = {
                                if (vm.savePassengerToVault(idx)) lastSavedIndex = idx
                            },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = if (lastSavedIndex == idx) Icons.Outlined.CheckCircle else Icons.Outlined.BookmarkAdd,
                                contentDescription = stringResource(R.string.sniper_save_pax_quick),
                                tint = if (lastSavedIndex == idx) CyberPalette.Emerald else CyberPalette.Cyan,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (state.passengers.size > 1) {
                            IconButton(onClick = { vm.removePassenger(idx) }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = null, tint = CyberPalette.Coral, modifier = Modifier.size(18.dp))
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
                            onClick = {
                                vm.updatePassenger(idx) {
                                    it.copy(
                                        identityType = "passport",
                                        identityPrefix = it.identityPrefix.ifBlank { "I-AS" },
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.sniper_doc_passport)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = p.identityType == "birth_certificate",
                            onClick = { vm.updatePassenger(idx) { it.copy(identityType = "birth_certificate", identityPrefix = "") } },
                            label = { Text(stringResource(R.string.sniper_doc_birth)) },
                        )
                    }
                    item {
                        FilterChip(
                            selected = p.identityType == "military_card",
                            onClick = {
                                vm.updatePassenger(idx) {
                                    it.copy(
                                        identityType = "military_card",
                                        identityPrefix = it.identityPrefix.ifBlank { "I-AS" },
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.sniper_doc_military)) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isBirthCert) {
                        OutlinedTextField(
                            value = p.identityPrefix,
                            onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityPrefix = v) } },
                            label = { Text(stringResource(R.string.sniper_doc_series)) },
                            placeholder = { Text("I-AS") },
                            singleLine = true,
                            modifier = Modifier.weight(0.45f),
                        )
                    }
                    OutlinedTextField(
                        value = p.identityNumber,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(identityNumber = v) } },
                        label = { Text(stringResource(R.string.sniper_doc_number)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = p.dobIso,
                    onValueChange = { v -> vm.updatePassenger(idx) { it.copy(dobIso = v) } },
                    label = { Text(stringResource(R.string.sniper_dob)) },
                    placeholder = { Text(stringResource(R.string.sniper_date_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.mode == TransportVertical.AIR) {
                    OutlinedTextField(
                        value = p.passportExpiryIso,
                        onValueChange = { v -> vm.updatePassenger(idx) { it.copy(passportExpiryIso = v) } },
                        label = { Text(stringResource(R.string.sniper_passport_expiry)) },
                        placeholder = { Text(stringResource(R.string.sniper_date_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        OutlinedButton(onClick = vm::addBlankPassenger, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.sniper_add_passenger), color = CyberPalette.Cyan)
        }

        CyberCard {
            Text(
                text = stringResource(R.string.sniper_contact_header),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                value = state.contactPhone,
                onValueChange = vm::setContactPhone,
                label = { Text(stringResource(R.string.sniper_contact_phone)) },
                prefix = { Text("+993 ", color = CyberPalette.Cyan, fontWeight = FontWeight.SemiBold) },
                placeholder = { Text("63XXXXXX") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
