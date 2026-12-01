package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical

@Composable
fun StepPassengersContent(state: TaskBuilderUiState, vm: TaskBuilderViewModel) {
    var showGroupDialog by remember { mutableStateOf(false) }
    var lastSavedIndex by remember { mutableStateOf<Int?>(null) }

    if (showGroupDialog) {
        SaveGroupDialog(
            onSave = { name ->
                vm.saveCurrentAsGroup(name)
                showGroupDialog = false
            },
            onDismiss = { showGroupDialog = false },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PassengerActionToolbar(
            isRail = state.mode == TransportVertical.RAIL,
            syncing = state.syncingCloudPassengers,
            onSync = vm::syncCloudPassengers,
            onSaveGroup = { showGroupDialog = true },
        )
        SavedGroupsAndTemplatesStrip(
            groups = state.passengerGroups,
            saved = state.savedPassengers,
            active = state.passengers,
            onApplyGroup = vm::applyPassengerGroup,
            onDeleteGroup = vm::deletePassengerGroup,
            onAddTemplate = vm::addPassengerFromTemplate,
        )

        val airEffective = if (state.mode == TransportVertical.AIR) {
            PassengerRules.airEffectiveTariffs(state.passengers)
        } else {
            emptyList()
        }
        state.passengers.forEachIndexed { idx, p ->
            PassengerEditorCard(
                index = idx,
                totalCount = state.passengers.size,
                passenger = p,
                mode = state.mode,
                isInternationalAir = state.isInternationalAir,
                airTariff = airEffective.getOrNull(idx),
                justSaved = lastSavedIndex == idx,
                onUpdate = { transform -> vm.updatePassenger(idx, transform) },
                onSaveToVault = { if (vm.savePassengerToVault(idx)) lastSavedIndex = idx },
                onRemove = { vm.removePassenger(idx) },
            )
        }

        TacticalSecondaryButton(
            text = stringResource(R.string.sniper_add_passenger),
            onClick = vm::addBlankPassenger,
            modifier = Modifier.fillMaxWidth(),
        )
        PassengerContactCard(state = state, vm = vm)
    }
}

@Composable
private fun SaveGroupDialog(
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var groupNameInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.task_save_group_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            CyberField(
                value = groupNameInput,
                onValueChange = { groupNameInput = it },
                label = stringResource(R.string.task_group_name_hint),
            )
        },
        confirmButton = {
            TacticalPrimaryButton(
                text = stringResource(R.string.btn_ok),
                onClick = { onSave(groupNameInput) },
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}

@Composable
private fun PassengerActionToolbar(
    isRail: Boolean,
    syncing: Boolean,
    onSync: () -> Unit,
    onSaveGroup: () -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isRail) {
            TacticalSecondaryButton(
                text = stringResource(R.string.task_sync_pax),
                onClick = onSync,
                enabled = !syncing,
                icon = if (syncing) null else Icons.Outlined.CloudSync,
                modifier = Modifier.weight(1f),
            )
        }
        TacticalSecondaryButton(
            text = stringResource(R.string.task_save_group),
            onClick = onSaveGroup,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SavedGroupsAndTemplatesStrip(
    groups: List<PassengerGroupRecord>,
    saved: List<PassengerDraft>,
    active: List<PassengerDraft>,
    onApplyGroup: (PassengerGroupRecord) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onAddTemplate: (PassengerDraft) -> Unit,
) {
    if (groups.isNotEmpty()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(groups, key = { it.id }) { grp ->
                FilterChip(
                    selected = false,
                    onClick = { onApplyGroup(grp) },
                    label = { Text("${grp.name} (${grp.passengerIds.size})") },
                    trailingIcon = {
                        IconButton(onClick = { onDeleteGroup(grp.id) }, modifier = Modifier.size(18.dp)) {
                            Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                    },
                )
            }
        }
    }
    if (saved.isNotEmpty()) {
        Text(
            text = stringResource(R.string.task_saved_pax_label),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(saved) { tpl ->
                val isSelected = active.any {
                    it.identityNumber.equals(tpl.identityNumber, ignoreCase = true) && it.identityNumber.isNotBlank()
                }
                FilterChip(
                    selected = isSelected,
                    onClick = { onAddTemplate(tpl) },
                    label = { Text("+ ${tpl.name} ${tpl.surname}") },
                )
            }
        }
    }
}

@Composable
private fun PassengerContactCard(
    state: TaskBuilderUiState,
    vm: TaskBuilderViewModel,
) {
    CyberCard {
        Text(
            text = stringResource(R.string.sniper_contact_header),
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
        )
        CyberField(
            value = state.contactPhone,
            onValueChange = vm::setContactPhone,
            label = stringResource(R.string.sniper_contact_phone),
            prefix = "+993",
            placeholder = "63XXXXXX",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            monospace = true,
        )
        if (state.mode == TransportVertical.AIR) {
            CyberField(
                value = state.contactEmail,
                onValueChange = vm::setContactEmail,
                label = stringResource(R.string.sniper_contact_email_req),
                placeholder = "name@example.com",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            )
        }
    }
}
