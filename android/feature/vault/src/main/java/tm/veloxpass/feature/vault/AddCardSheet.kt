package tm.veloxpass.feature.vault

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.UnifiedBankCardFace
import tm.veloxpass.core.designsystem.bankCardAccentColor
import tm.veloxpass.core.model.VaultBankKind

private class CardFormState {
    var label by mutableStateOf("")
    var bank by mutableStateOf(VaultBankKind.ALTYN_ASYR)
    var pan by mutableStateOf("")
    var month by mutableStateOf("")
    var year by mutableStateOf("")
    var holder by mutableStateOf("")
    var cvc by mutableStateOf("")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddCardBottomSheet(
    vm: VaultViewModel,
    errorMessage: String?,
    onAuthorize: (() -> Unit) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val form = remember { CardFormState() }
    val imeOpen = WindowInsets.isImeVisible
    val previewPan = remember(form.pan) {
        val clean = form.pan.filter(Char::isDigit).padEnd(16, '•').take(16)
        clean.chunked(4).joinToString(" ")
    }
    val previewExpiry = "${form.month.ifBlank { "••" }}/${form.year.ifBlank { "••" }}"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CyberPalette.ElevatedSurface,
        contentColor = CyberPalette.TextPrimary,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SheetHeaderRow(title = stringResource(R.string.vault_add_card), onDismiss = onDismiss)
            AddCardSheetScrollContent(
                form = form,
                imeOpen = imeOpen,
                previewPan = previewPan,
                previewExpiry = previewExpiry,
                errorMessage = errorMessage,
                modifier = Modifier.weight(1f, fill = false),
            )
            TacticalPrimaryButton(
                text = stringResource(R.string.vault_save_card),
                onClick = {
                    onAuthorize {
                        val saved = vm.addCard(
                            form.label,
                            form.bank,
                            form.pan,
                            form.month,
                            form.year,
                            form.holder,
                            form.cvc,
                        )
                        if (saved) onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun AddCardSheetScrollContent(
    form: CardFormState,
    imeOpen: Boolean,
    previewPan: String,
    previewExpiry: String,
    errorMessage: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        BankSchemeSelector(selected = form.bank, onSelect = { form.bank = it })
        AnimatedVisibility(visible = form.bank == VaultBankKind.OTHER) {
            Text(
                text = stringResource(R.string.vault_card_other_hint),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
        UnifiedBankCardFace(
            bank = form.bank,
            label = form.label,
            panDisplay = previewPan,
            expiryDisplay = previewExpiry,
            holderDisplay = form.holder.uppercase(),
            compact = imeOpen,
        )
        errorMessage?.let { ErrorBanner(it) }
        AddCardInputFields(form = form)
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
            .clip(RoundedCornerShape(10.dp))
            .background(CyberPalette.CardSurface)
            .border(0.75.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(
            VaultBankKind.ALTYN_ASYR to stringResource(R.string.vault_bank_altyn_asyr),
            VaultBankKind.SENAGAT_BANK to stringResource(R.string.vault_bank_senagat),
            VaultBankKind.OTHER to stringResource(R.string.vault_bank_other_short),
            VaultBankKind.VISA to stringResource(R.string.vault_bank_visa),
        ).forEach { (kind, title) ->
            val isSelected = selected == kind
            val accent = bankCardAccentColor(kind)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (isSelected) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .then(
                        if (isSelected) {
                            Modifier.border(0.75.dp, accent.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        } else {
                            Modifier
                        },
                    )
                    .clickable { onSelect(kind) }
                    .padding(vertical = 9.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = if (isSelected) accent else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AddCardInputFields(form: CardFormState) {
    CyberField(
        value = form.label,
        onValueChange = { form.label = it },
        label = stringResource(R.string.vault_card_label),
    )
    CyberField(
        value = form.pan,
        onValueChange = { form.pan = it.filter(Char::isDigit).take(19) },
        label = stringResource(R.string.vault_card_pan),
        placeholder = "9930 •••• •••• ••••",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        monospace = true,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CyberField(
            value = form.month,
            onValueChange = { form.month = it.filter(Char::isDigit).take(2) },
            label = stringResource(R.string.vault_card_expiry_mm),
            placeholder = "09",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
        CyberField(
            value = form.year,
            onValueChange = { form.year = it.filter(Char::isDigit).take(4) },
            label = stringResource(R.string.vault_card_expiry_yy),
            placeholder = "28",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
        CyberField(
            value = form.cvc,
            onValueChange = { form.cvc = it.filter(Char::isDigit).take(4) },
            label = stringResource(R.string.checkout_cvc),
            placeholder = "•••",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
    }
    CyberField(
        value = form.holder,
        onValueChange = { form.holder = it.uppercase() },
        label = stringResource(R.string.vault_card_holder),
        placeholder = stringResource(R.string.vault_card_holder_default),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        monospace = true,
    )
}
