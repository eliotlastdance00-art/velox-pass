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
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.MrzPassportParser
import tm.veloxpass.core.model.ParsedPassportMrz
import tm.veloxpass.core.model.PassengerDraft

private enum class TemplateScope {
    RAIL_DOMESTIC,
    AIR_INTL,
}

private class PassengerFormState(draft: PassengerDraft? = null) {
    val id: String = draft?.id.orEmpty()
    var scope by mutableStateOf(
        if (!draft?.passportExpiryIso.isNullOrBlank() ||
            (draft != null && !draft.nationality.equals("TM", ignoreCase = true) && draft.nationality.isNotBlank())
        ) {
            TemplateScope.AIR_INTL
        } else {
            TemplateScope.RAIL_DOMESTIC
        },
    )
    var name by mutableStateOf(draft?.name.orEmpty())
    var surname by mutableStateOf(draft?.surname.orEmpty())
    var dob by mutableStateOf(draft?.dobIso.orEmpty())
    var gender by mutableStateOf(draft?.gender ?: "male")
    var docType by mutableStateOf(draft?.identityType ?: "passport")
    var prefix by mutableStateOf(draft?.identityPrefix?.ifBlank { "I-AS" } ?: "I-AS")
    var number by mutableStateOf(draft?.identityNumber.orEmpty())
    var expiry by mutableStateOf(draft?.passportExpiryIso.orEmpty())
    var nationality by mutableStateOf(draft?.nationality?.ifBlank { "TM" } ?: "TM")
    var mrzWarning by mutableStateOf<String?>(null)

    fun selectScope(next: TemplateScope) {
        scope = next
        if (next == TemplateScope.AIR_INTL && docType == "military_card") {
            docType = "passport"
        }
    }

    fun applyMrz(parsed: ParsedPassportMrz, warnMsg: String) {
        scope = TemplateScope.AIR_INTL
        docType = "passport"
        name = parsed.givenNames
        surname = parsed.surname
        dob = parsed.dobIso
        gender = parsed.gender
        number = parsed.documentNumber
        expiry = parsed.expiryIso
        nationality = parsed.nationalityAlpha2
        mrzWarning = if (parsed.checksumValid) null else warnMsg
    }

    fun toDraft(): PassengerDraft = PassengerDraft(
        id = id,
        name = name,
        surname = surname,
        dobIso = dob,
        gender = gender,
        identityType = docType,
        identityPrefix = prefix,
        identityNumber = number,
        passportExpiryIso = if (scope == TemplateScope.AIR_INTL && docType == "passport") expiry else "",
        nationality = nationality,
    )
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
            PassengerSheetHeader(onDismiss = onDismiss)
            errorMessage?.let { ErrorBanner(it) }
            PassengerFormFields(form = form, showDateHints = true)
            TacticalPrimaryButton(
                text = stringResource(R.string.vault_save_passenger_btn),
                onClick = { if (vm.savePassenger(form.toDraft())) onDismiss() },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PassengerSheetHeader(onDismiss: () -> Unit) {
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
}

@Composable
internal fun EditPassengerDialog(
    passenger: PassengerDraft,
    errorMessage: String?,
    vm: VaultViewModel,
    onDismiss: () -> Unit,
) {
    val form = remember(passenger.id) { PassengerFormState(passenger) }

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
                errorMessage?.let { ErrorBanner(it) }
                PassengerFormFields(form = form, showDateHints = false)
            }
        },
        confirmButton = {
            TacticalPrimaryButton(
                text = stringResource(R.string.btn_save),
                onClick = { if (vm.savePassenger(form.toDraft())) onDismiss() },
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
private fun PassengerFormFields(
    form: PassengerFormState,
    showDateHints: Boolean,
) {
    var showMrzDialog by remember { mutableStateOf(false) }
    TemplateScopeSwitcher(selected = form.scope, onSelect = form::selectScope)
    TemplateScopeHintBanner(scope = form.scope)
    TacticalSecondaryButton(
        text = stringResource(R.string.vault_mrz_quickfill_btn),
        onClick = { showMrzDialog = true },
        modifier = Modifier.fillMaxWidth(),
    )
    form.mrzWarning?.let { ErrorBanner(it) }
    if (showMrzDialog) {
        MrzQuickFillDialog(
            onDismiss = { showMrzDialog = false },
            onApplied = { parsed, warnMsg ->
                form.applyMrz(parsed, warnMsg)
                showMrzDialog = false
            },
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CyberField(
            value = form.name,
            onValueChange = { form.name = it },
            label = stringResource(R.string.sniper_name),
            modifier = Modifier.weight(1f),
        )
        CyberField(
            value = form.surname,
            onValueChange = { form.surname = it },
            label = stringResource(R.string.sniper_surname),
            modifier = Modifier.weight(1f),
        )
    }
    PassengerChipSelectors(form = form)
    PassengerDocumentRow(form = form, showDateHints = showDateHints)
    if (form.scope == TemplateScope.AIR_INTL && form.docType == "passport") {
        PassengerAirIntlFields(form = form, showDateHints = showDateHints)
    }
}

@Composable
private fun PassengerDocumentRow(
    form: PassengerFormState,
    showDateHints: Boolean,
) {
    val dateHint = if (showDateHints) stringResource(R.string.sniper_date_hint) else ""
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (form.docType != "birth_certificate") {
            CyberField(
                value = form.prefix,
                onValueChange = { form.prefix = it },
                label = stringResource(R.string.sniper_doc_series),
                placeholder = "I-AS",
                monospace = true,
                modifier = Modifier.weight(0.45f),
            )
        }
        CyberField(
            value = form.number,
            onValueChange = { form.number = it },
            label = stringResource(R.string.sniper_doc_number),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
    }
    CyberField(
        value = form.dob,
        onValueChange = { form.dob = it },
        label = stringResource(R.string.sniper_dob),
        placeholder = dateHint,
        monospace = true,
    )
}

@Composable
private fun PassengerAirIntlFields(
    form: PassengerFormState,
    showDateHints: Boolean,
) {
    val dateHint = if (showDateHints) stringResource(R.string.sniper_date_hint) else ""
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CyberField(
            value = form.expiry,
            onValueChange = { form.expiry = it },
            label = stringResource(R.string.sniper_passport_expiry),
            placeholder = dateHint,
            monospace = true,
            modifier = Modifier.weight(1.4f),
        )
        CyberField(
            value = form.nationality,
            onValueChange = { form.nationality = it.uppercase().take(3) },
            label = stringResource(R.string.sniper_nationality_label),
            placeholder = "TM",
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            monospace = true,
            modifier = Modifier.weight(0.8f),
        )
    }
}

@Composable
private fun TemplateScopeSwitcher(
    selected: TemplateScope,
    onSelect: (TemplateScope) -> Unit,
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
            TemplateScope.RAIL_DOMESTIC to stringResource(R.string.vault_pax_scope_rail_domestic),
            TemplateScope.AIR_INTL to stringResource(R.string.vault_pax_scope_air_intl),
        ).forEach { (scope, label) ->
            val isSelected = selected == scope
            val accent = if (scope == TemplateScope.AIR_INTL) CyberPalette.SkyAccent else CyberPalette.Emerald
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(32.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (isSelected) accent.copy(alpha = 0.16f) else Color.Transparent)
                    .then(
                        if (isSelected) Modifier.border(0.75.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(7.dp))
                        else Modifier,
                    )
                    .clickable { onSelect(scope) }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    color = if (isSelected) accent else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun TemplateScopeHintBanner(scope: TemplateScope) {
    val accent = if (scope == TemplateScope.AIR_INTL) CyberPalette.SkyAccent else CyberPalette.Emerald
    val textRes = if (scope == TemplateScope.AIR_INTL) {
        R.string.vault_pax_hint_air_intl
    } else {
        R.string.vault_pax_hint_rail_domestic
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(textRes),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PassengerChipSelectors(form: PassengerFormState) {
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
        if (form.scope == TemplateScope.RAIL_DOMESTIC) {
            FilterChip(
                selected = form.docType == "military_card",
                onClick = { form.docType = "military_card" },
                label = { Text(stringResource(R.string.sniper_doc_military)) },
            )
        }
    }
}
