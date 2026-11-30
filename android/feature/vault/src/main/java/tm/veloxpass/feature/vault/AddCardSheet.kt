package tm.veloxpass.feature.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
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
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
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
            SheetHeaderRow(title = stringResource(R.string.vault_add_card), onDismiss = onDismiss)
            BankSchemeSelector(selected = bank, onSelect = { bank = it })
            AuthenticBankCardFace(
                bank = bank,
                label = label,
                panDisplay = previewPan,
                expiryDisplay = previewExpiry,
                holderDisplay = holder.uppercase(),
                compact = true,
            )
            errorMessage?.let { ErrorBanner(it) }
            AddCardInputFields(
                label = label,
                onLabelChange = { label = it },
                pan = pan,
                onPanChange = { pan = it.filter(Char::isDigit).take(19) },
                month = month,
                onMonthChange = { month = it.filter(Char::isDigit).take(2) },
                year = year,
                onYearChange = { year = it.filter(Char::isDigit).take(4) },
                cvc = cvc,
                onCvcChange = { cvc = it.filter(Char::isDigit).take(4) },
                holder = holder,
                onHolderChange = { holder = it },
            )
            TacticalPrimaryButton(
                text = stringResource(R.string.vault_save_card),
                onClick = {
                    onAuthorize {
                        if (vm.addCard(label, bank, pan, month, year, holder, cvc)) {
                            onDismiss()
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SheetHeaderRow(
    title: String,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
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
}

@Composable
private fun BankSchemeSelector(
    selected: VaultBankKind,
    onSelect: (VaultBankKind) -> Unit,
) {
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
            val isSelected = selected == kind
            val accent = bankAccentColor(kind)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) accent.copy(alpha = 0.2f) else Color.Transparent)
                    .then(
                        if (isSelected) {
                            Modifier.border(1.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(kind) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = if (isSelected) accent else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AddCardInputFields(
    label: String,
    onLabelChange: (String) -> Unit,
    pan: String,
    onPanChange: (String) -> Unit,
    month: String,
    onMonthChange: (String) -> Unit,
    year: String,
    onYearChange: (String) -> Unit,
    cvc: String,
    onCvcChange: (String) -> Unit,
    holder: String,
    onHolderChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = label,
        onValueChange = onLabelChange,
        label = { Text(stringResource(R.string.vault_card_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = pan,
        onValueChange = onPanChange,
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
            onValueChange = onMonthChange,
            label = { Text("MM") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = year,
            onValueChange = onYearChange,
            label = { Text("YY/YYYY") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = cvc,
            onValueChange = onCvcChange,
            label = { Text(stringResource(R.string.checkout_cvc)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
    OutlinedTextField(
        value = holder,
        onValueChange = onHolderChange,
        label = { Text(stringResource(R.string.vault_card_holder)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
