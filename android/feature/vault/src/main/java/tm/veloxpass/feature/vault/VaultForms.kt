package tm.veloxpass.feature.vault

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.VaultBankKind

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddCardBottomSheet(
    vm: VaultViewModel,
    errorMessage: String?,
    onAuthorize: (() -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var label by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf(VaultBankKind.ALTYN_ASYR) }
    var pan by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var cvc by remember { mutableStateOf("") }

    val previewPan = remember(pan) {
        val clean = pan.filter(Char::isDigit).padEnd(16, '•').take(16)
        clean.chunked(4).joinToString(" ")
    }
    val previewExpiry = "${month.ifBlank { "••" }}/${year.ifBlank { "••" }}"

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
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.vault_add_card),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.btn_close),
                        tint = CyberPalette.TextSecondary,
                    )
                }
            }

            // 3-way equal-width bank/scheme selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(CyberPalette.CardSurface)
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(
                    VaultBankKind.ALTYN_ASYR to stringResource(R.string.vault_bank_altyn_asyr),
                    VaultBankKind.SENAGAT_BANK to stringResource(R.string.vault_bank_senagat),
                    VaultBankKind.VISA to stringResource(R.string.vault_bank_visa),
                ).forEach { (kind, title) ->
                    val selected = bank == kind
                    val accent = bankAccentColor(kind)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) accent.copy(alpha = 0.2f) else Color.Transparent)
                            .then(
                                if (selected) {
                                    Modifier.border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                                } else {
                                    Modifier
                                },
                            )
                            .clickable { bank = kind }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            color = if (selected) accent else CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            AuthenticBankCardFace(
                bank = bank,
                label = label,
                panDisplay = previewPan,
                expiryDisplay = previewExpiry,
                holderDisplay = holder.uppercase(),
                compact = true,
            )

            errorMessage?.let { ErrorBanner(it) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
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
                            onDismiss()
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberPalette.Cyan,
                    contentColor = CyberPalette.Obsidian,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.vault_save_card),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddPassengerBottomSheet(
    vm: VaultViewModel,
    errorMessage: String?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf("") }
    var surname by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("male") }
    var docType by remember { mutableStateOf("passport") }
    var prefix by remember { mutableStateOf("I-AS") }
    var number by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }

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
                    fontWeight = FontWeight.Bold,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.btn_close),
                        tint = CyberPalette.TextSecondary,
                    )
                }
            }

            errorMessage?.let { ErrorBanner(it) }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.sniper_name)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = surname,
                    onValueChange = { surname = it },
                    label = { Text(stringResource(R.string.sniper_surname)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = gender == "male",
                    onClick = { gender = "male" },
                    label = { Text(stringResource(R.string.sniper_gender_male)) },
                )
                FilterChip(
                    selected = gender == "female",
                    onClick = { gender = "female" },
                    label = { Text(stringResource(R.string.sniper_gender_female)) },
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilterChip(
                    selected = docType == "passport",
                    onClick = { docType = "passport" },
                    label = { Text(stringResource(R.string.sniper_doc_passport)) },
                )
                FilterChip(
                    selected = docType == "birth_certificate",
                    onClick = { docType = "birth_certificate" },
                    label = { Text(stringResource(R.string.sniper_doc_birth)) },
                )
                FilterChip(
                    selected = docType == "military_card",
                    onClick = { docType = "military_card" },
                    label = { Text(stringResource(R.string.sniper_doc_military)) },
                )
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
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberPalette.Cyan,
                    contentColor = CyberPalette.Obsidian,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.vault_save_passenger_btn),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                )
            }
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
