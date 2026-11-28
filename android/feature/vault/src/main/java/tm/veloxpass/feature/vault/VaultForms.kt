package tm.veloxpass.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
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
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.VaultBankKind

@Composable
internal fun AddCardForm(vm: VaultViewModel, onAuthorize: (() -> Unit) -> Unit) {
    var label by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf(VaultBankKind.ALTYN_ASYR) }
    var pan by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var cvc by remember { mutableStateOf("") }

    CyberCard {
        Text(stringResource(R.string.vault_add_card), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = bank == VaultBankKind.ALTYN_ASYR,
                onClick = { bank = VaultBankKind.ALTYN_ASYR },
                label = { Text(stringResource(R.string.vault_bank_altyn_asyr)) },
            )
            FilterChip(
                selected = bank == VaultBankKind.SENAGAT_BANK,
                onClick = { bank = VaultBankKind.SENAGAT_BANK },
                label = { Text(stringResource(R.string.vault_bank_senagat)) },
            )
        }
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text(stringResource(R.string.vault_card_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = pan,
            onValueChange = { pan = it.filter(Char::isDigit).take(19) },
            label = { Text(stringResource(R.string.vault_card_pan)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = month,
                onValueChange = { month = it.filter(Char::isDigit).take(2) },
                label = { Text("MM") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = year,
                onValueChange = { year = it.filter(Char::isDigit).take(4) },
                label = { Text("YY/YYYY") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = cvc,
                onValueChange = { cvc = it.filter(Char::isDigit).take(4) },
                label = { Text(stringResource(R.string.checkout_cvc)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        OutlinedTextField(
            value = holder,
            onValueChange = { holder = it },
            label = { Text(stringResource(R.string.vault_card_holder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                onAuthorize {
                    if (vm.addCard(label, bank, pan, month, year, holder, cvc)) {
                        label = ""; pan = ""; month = ""; year = ""; holder = ""; cvc = ""
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.vault_save_card), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddPassengerForm(vm: VaultViewModel) {
    var name by remember { mutableStateOf("") }
    var surname by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("male") }
    var docType by remember { mutableStateOf("passport") }
    var prefix by remember { mutableStateOf("I-AS") }
    var number by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }

    CyberCard {
        Text(stringResource(R.string.vault_save_passenger_title), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.sniper_name)) }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = surname, onValueChange = { surname = it }, label = { Text(stringResource(R.string.sniper_surname)) }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = gender == "male", onClick = { gender = "male" }, label = { Text(stringResource(R.string.sniper_gender_male)) })
            FilterChip(selected = gender == "female", onClick = { gender = "female" }, label = { Text(stringResource(R.string.sniper_gender_female)) })
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = docType == "passport", onClick = { docType = "passport" }, label = { Text(stringResource(R.string.sniper_doc_passport)) })
            FilterChip(selected = docType == "birth_certificate", onClick = { docType = "birth_certificate" }, label = { Text(stringResource(R.string.sniper_doc_birth)) })
            FilterChip(selected = docType == "military_card", onClick = { docType = "military_card" }, label = { Text(stringResource(R.string.sniper_doc_military)) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = dob,
                onValueChange = { dob = it },
                label = { Text(stringResource(R.string.sniper_dob)) },
                placeholder = { Text(stringResource(R.string.sniper_date_hint)) },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            if (docType != "birth_certificate") {
                OutlinedTextField(
                    value = prefix,
                    onValueChange = { prefix = it },
                    label = { Text(stringResource(R.string.sniper_doc_series)) },
                    singleLine = true,
                    modifier = Modifier.weight(0.55f),
                )
            }
        }
        OutlinedTextField(
            value = number,
            onValueChange = { number = it },
            label = { Text(stringResource(R.string.sniper_doc_number)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = expiry,
            onValueChange = { expiry = it },
            label = { Text(stringResource(R.string.sniper_passport_expiry)) },
            placeholder = { Text(stringResource(R.string.sniper_date_hint)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = {
                if (vm.addPassenger(name, surname, dob, gender, docType, prefix, number, expiry)) {
                    name = ""; surname = ""; dob = ""; number = ""; expiry = ""
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.vault_save_passenger_btn), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EditPassengerDialog(
    passenger: PassengerDraft,
    vm: VaultViewModel,
    onDismiss: () -> Unit,
) {
    var name by remember(passenger.id) { mutableStateOf(passenger.name) }
    var surname by remember(passenger.id) { mutableStateOf(passenger.surname) }
    var dob by remember(passenger.id) { mutableStateOf(passenger.dobIso) }
    var gender by remember(passenger.id) { mutableStateOf(passenger.gender) }
    var docType by remember(passenger.id) { mutableStateOf(passenger.identityType) }
    var prefix by remember(passenger.id) { mutableStateOf(passenger.identityPrefix.ifBlank { "I-AS" }) }
    var number by remember(passenger.id) { mutableStateOf(passenger.identityNumber) }
    var expiry by remember(passenger.id) { mutableStateOf(passenger.passportExpiryIso) }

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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.sniper_name)) }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = surname, onValueChange = { surname = it }, label = { Text(stringResource(R.string.sniper_surname)) }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = gender == "male", onClick = { gender = "male" }, label = { Text(stringResource(R.string.sniper_gender_male)) })
                    FilterChip(selected = gender == "female", onClick = { gender = "female" }, label = { Text(stringResource(R.string.sniper_gender_female)) })
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilterChip(selected = docType == "passport", onClick = { docType = "passport" }, label = { Text(stringResource(R.string.sniper_doc_passport)) })
                    FilterChip(selected = docType == "birth_certificate", onClick = { docType = "birth_certificate" }, label = { Text(stringResource(R.string.sniper_doc_birth)) })
                    FilterChip(selected = docType == "military_card", onClick = { docType = "military_card" }, label = { Text(stringResource(R.string.sniper_doc_military)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dob,
                        onValueChange = { dob = it },
                        label = { Text(stringResource(R.string.sniper_dob)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    if (docType != "birth_certificate") {
                        OutlinedTextField(
                            value = prefix,
                            onValueChange = { prefix = it },
                            label = { Text(stringResource(R.string.sniper_doc_series)) },
                            singleLine = true,
                            modifier = Modifier.weight(0.6f),
                        )
                    }
                }
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text(stringResource(R.string.sniper_doc_number)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = expiry,
                    onValueChange = { expiry = it },
                    label = { Text(stringResource(R.string.sniper_passport_expiry)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (vm.updatePassenger(passenger.id, name, surname, dob, gender, docType, prefix, number, expiry)) {
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            ) {
                Text(stringResource(R.string.btn_save), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}
