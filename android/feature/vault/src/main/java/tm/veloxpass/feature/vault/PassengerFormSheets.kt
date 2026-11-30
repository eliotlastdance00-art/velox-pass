package tm.veloxpass.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.model.PassengerDraft

private class PassengerFormState(
    initialName: String = "",
    initialSurname: String = "",
    initialDob: String = "",
    initialGender: String = "male",
    initialDocType: String = "passport",
    initialPrefix: String = "I-AS",
    initialNumber: String = "",
    initialExpiry: String = "",
) {
    var name by mutableStateOf(initialName)
    var surname by mutableStateOf(initialSurname)
    var dob by mutableStateOf(initialDob)
    var gender by mutableStateOf(initialGender)
    var docType by mutableStateOf(initialDocType)
    var prefix by mutableStateOf(initialPrefix)
    var number by mutableStateOf(initialNumber)
    var expiry by mutableStateOf(initialExpiry)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPassengerBottomSheet(
    vm: VaultViewModel,
    errorMessage: String?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val form = remember { PassengerFormState() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CyberPalette.ElevatedSurface,
        contentColor = CyberPalette.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.vault_save_passenger_title),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                TacticalIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.btn_close),
                    onClick = onDismiss,
                    tint = CyberPalette.TextSecondary,
                )
            }
            errorMessage?.let { ErrorBanner(it) }
            PassengerFormFields(form = form, showDateHints = true)
            TacticalPrimaryButton(
                text = stringResource(R.string.vault_save_passenger_btn),
                onClick = {
                    val saved = vm.addPassenger(
                        form.name,
                        form.surname,
                        form.dob,
                        form.gender,
                        form.docType,
                        form.prefix,
                        form.number,
                        form.expiry,
                    )
                    if (saved) onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun EditPassengerDialog(
    passenger: PassengerDraft,
    vm: VaultViewModel,
    onDismiss: () -> Unit,
) {
    val form = remember(passenger.id) {
        PassengerFormState(
            initialName = passenger.name,
            initialSurname = passenger.surname,
            initialDob = passenger.dobIso,
            initialGender = passenger.gender,
            initialDocType = passenger.identityType,
            initialPrefix = passenger.identityPrefix.ifBlank { "I-AS" },
            initialNumber = passenger.identityNumber,
            initialExpiry = passenger.passportExpiryIso,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.vault_edit_passenger_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PassengerFormFields(form = form, showDateHints = false)
            }
        },
        confirmButton = {
            TacticalPrimaryButton(
                text = stringResource(R.string.btn_save),
                onClick = {
                    val updated = vm.updatePassenger(
                        passenger.id,
                        form.name,
                        form.surname,
                        form.dob,
                        form.gender,
                        form.docType,
                        form.prefix,
                        form.number,
                        form.expiry,
                    )
                    if (updated) onDismiss()
                },
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PassengerFormFields(
    form: PassengerFormState,
    showDateHints: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = form.name,
            onValueChange = { form.name = it },
            label = { Text(stringResource(R.string.sniper_name)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = form.surname,
            onValueChange = { form.surname = it },
            label = { Text(stringResource(R.string.sniper_surname)) },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = form.gender == "male",
            onClick = { form.gender = "male" },
            label = { Text(stringResource(R.string.sniper_gender_male)) },
        )
        FilterChip(
            selected = form.gender == "female",
            onClick = { form.gender = "female" },
            label = { Text(stringResource(R.string.sniper_gender_female)) },
        )
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        FilterChip(
            selected = form.docType == "passport",
            onClick = { form.docType = "passport" },
            label = { Text(stringResource(R.string.sniper_doc_passport)) },
        )
        FilterChip(
            selected = form.docType == "birth_certificate",
            onClick = { form.docType = "birth_certificate" },
            label = { Text(stringResource(R.string.sniper_doc_birth)) },
        )
        FilterChip(
            selected = form.docType == "military_card",
            onClick = { form.docType = "military_card" },
            label = { Text(stringResource(R.string.sniper_doc_military)) },
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = form.dob,
            onValueChange = { form.dob = it },
            label = { Text(stringResource(R.string.sniper_dob)) },
            placeholder = if (showDateHints) {
                { Text(stringResource(R.string.sniper_date_hint)) }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        if (form.docType != "birth_certificate") {
            OutlinedTextField(
                value = form.prefix,
                onValueChange = { form.prefix = it },
                label = { Text(stringResource(R.string.sniper_doc_series)) },
                singleLine = true,
                modifier = Modifier.weight(0.55f),
            )
        }
    }
    OutlinedTextField(
        value = form.number,
        onValueChange = { form.number = it },
        label = { Text(stringResource(R.string.sniper_doc_number)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = form.expiry,
        onValueChange = { form.expiry = it },
        label = { Text(stringResource(R.string.sniper_passport_expiry)) },
        placeholder = if (showDateHints) {
            { Text(stringResource(R.string.sniper_date_hint)) }
        } else {
            null
        },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
