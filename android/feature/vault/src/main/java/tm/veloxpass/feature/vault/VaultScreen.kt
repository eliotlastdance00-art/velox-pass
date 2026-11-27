package tm.veloxpass.feature.vault

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.feature.auth.AuthAccountCard
import tm.veloxpass.feature.auth.AuthStrings

@Composable
fun VaultScreen(
    authStrings: AuthStrings,
    accountsLabel: String,
    cardsLabel: String,
    passengersLabel: String,
    viewModel: VaultViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val license by viewModel.licenseState.collectAsStateWithLifecycle()
    val cloak = LocalGhostCloak.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.section == VaultSection.ACCOUNTS,
                    onClick = { viewModel.selectSection(VaultSection.ACCOUNTS) },
                    label = { Text(accountsLabel) },
                )
                FilterChip(
                    selected = state.section == VaultSection.CARDS,
                    onClick = { viewModel.selectSection(VaultSection.CARDS) },
                    label = { Text(cardsLabel) },
                )
                FilterChip(
                    selected = state.section == VaultSection.PASSENGERS,
                    onClick = { viewModel.selectSection(VaultSection.PASSENGERS) },
                    label = { Text(passengersLabel) },
                )
            }
        }

        state.errorMessage?.let { item { ErrorBanner(it) } }

        when (state.section) {
            VaultSection.ACCOUNTS -> {
                item { AuthAccountCard(strings = authStrings) }
                item {
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("License", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                            CyberStatusChip(license.status.name, CyberPalette.Cyan)
                        }
                        Text(
                            text = if (cloak) "ID: ••••••••••" else "ID: ${license.deviceId}",
                            color = CyberPalette.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        OutlinedButton(onClick = viewModel::refreshLicense, modifier = Modifier.fillMaxWidth()) {
                            Text("Refresh License", color = CyberPalette.Cyan)
                        }
                    }
                }
                item {
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Auto-capture SMS OTP", color = CyberPalette.TextPrimary)
                            Switch(checked = state.autoOtpEnabled, onCheckedChange = viewModel::setAutoOtp)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Biometric card lock", color = CyberPalette.TextPrimary)
                            Switch(checked = state.biometricEnabled, onCheckedChange = viewModel::setBiometric)
                        }
                    }
                }
            }
            VaultSection.CARDS -> {
                items(state.cards, key = { it.id }) { card ->
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(card.label, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (cloak) "•••• ••••" else "${card.maskedPan()} · ${card.month}/${card.year}",
                                    color = CyberPalette.Cyan,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            OutlinedButton(onClick = { viewModel.deleteCard(card.id) }) {
                                Text("×", color = CyberPalette.Coral)
                            }
                        }
                    }
                }
                item { AddCardForm(viewModel) }
            }
            VaultSection.PASSENGERS -> {
                items(state.passengers, key = { it.id }) { p ->
                    CyberCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column {
                                Text(
                                    text = if (cloak) "PASSENGER HIDDEN" else "${p.name} ${p.surname}",
                                    color = CyberPalette.TextPrimary,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = "${p.dobIso} · ${p.identityPrefix} ${if (cloak) "••••" else p.identityNumber}",
                                    color = CyberPalette.TextSecondary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            OutlinedButton(onClick = { viewModel.deletePassenger(p.id) }) {
                                Text("×", color = CyberPalette.Coral)
                            }
                        }
                    }
                }
                item { AddPassengerForm(viewModel) }
            }
        }
    }
}

@Composable
private fun AddCardForm(vm: VaultViewModel) {
    var label by remember { mutableStateOf("") }
    var bank by remember { mutableStateOf(VaultBankKind.ALTYN_ASYR) }
    var pan by remember { mutableStateOf("") }
    var month by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var cvc by remember { mutableStateOf("") }

    CyberCard {
        Text("Add Bank Card", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = bank == VaultBankKind.ALTYN_ASYR,
                onClick = { bank = VaultBankKind.ALTYN_ASYR },
                label = { Text("Altyn Asyr") },
            )
            FilterChip(
                selected = bank == VaultBankKind.SENAGAT_BANK,
                onClick = { bank = VaultBankKind.SENAGAT_BANK },
                label = { Text("Senagat") },
            )
        }
        OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Card Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            value = pan,
            onValueChange = { pan = it.filter(Char::isDigit).take(19) },
            label = { Text("Card Number (PAN)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = month, onValueChange = { month = it.filter(Char::isDigit).take(2) }, label = { Text("MM") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = year, onValueChange = { year = it.filter(Char::isDigit).take(4) }, label = { Text("YY/YYYY") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = cvc, onValueChange = { cvc = it.filter(Char::isDigit).take(4) }, label = { Text("CVC") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        OutlinedTextField(value = holder, onValueChange = { holder = it }, label = { Text("Cardholder") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                if (vm.addCard(label, bank, pan, month, year, holder, cvc)) {
                    label = ""; pan = ""; month = ""; year = ""; holder = ""; cvc = ""
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save Card", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AddPassengerForm(vm: VaultViewModel) {
    var name by remember { mutableStateOf("") }
    var surname by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("I-AS") }
    var number by remember { mutableStateOf("") }
    var expiry by remember { mutableStateOf("") }

    CyberCard {
        Text("Save Passenger Template", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = surname, onValueChange = { surname = it }, label = { Text("Surname") }, singleLine = true, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = dob, onValueChange = { dob = it }, label = { Text("DOB YYYY-MM-DD") }, singleLine = true, modifier = Modifier.weight(1f))
            OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Series") }, singleLine = true, modifier = Modifier.weight(0.55f))
        }
        OutlinedTextField(value = number, onValueChange = { number = it }, label = { Text("Doc Number") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = expiry, onValueChange = { expiry = it }, label = { Text("Passport Expiry (Air)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                vm.addPassenger(name, surname, dob, prefix, number, expiry)
                name = ""; surname = ""; dob = ""; number = ""; expiry = ""
            },
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Save Passenger", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
        }
    }
}
