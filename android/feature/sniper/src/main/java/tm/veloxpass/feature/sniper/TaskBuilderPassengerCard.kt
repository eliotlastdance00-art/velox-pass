package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.model.AirEffectiveTariff
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical

@Composable
internal fun PassengerEditorCard(
    index: Int,
    totalCount: Int,
    passenger: PassengerDraft,
    mode: TransportVertical,
    isInternationalAir: Boolean,
    airTariff: AirEffectiveTariff?,
    justSaved: Boolean,
    onUpdate: ((PassengerDraft) -> PassengerDraft) -> Unit,
    onSaveToVault: () -> Unit,
    onRemove: () -> Unit,
) {
    val isBirthCert = passenger.identityType == "birth_certificate"
    CyberCard {
        PassengerCardHeader(
            index = index,
            totalCount = totalCount,
            dobIso = passenger.dobIso,
            mode = mode,
            airTariff = airTariff,
            justSaved = justSaved,
            onSaveToVault = onSaveToVault,
            onRemove = onRemove,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CyberField(
                value = passenger.name,
                onValueChange = { v -> onUpdate { it.copy(name = v) } },
                label = stringResource(R.string.sniper_name),
                modifier = Modifier.weight(1f),
            )
            CyberField(
                value = passenger.surname,
                onValueChange = { v -> onUpdate { it.copy(surname = v) } },
                label = stringResource(R.string.sniper_surname),
                modifier = Modifier.weight(1f),
            )
        }
        PassengerGenderAndDocRow(passenger = passenger, mode = mode, onUpdate = onUpdate)
        PassengerDocumentFields(
            passenger = passenger,
            isBirthCert = isBirthCert,
            showIntlFields = mode == TransportVertical.AIR && isInternationalAir,
            onUpdate = onUpdate,
        )
    }
}

@Composable
private fun PassengerDocumentFields(
    passenger: PassengerDraft,
    isBirthCert: Boolean,
    showIntlFields: Boolean,
    onUpdate: ((PassengerDraft) -> PassengerDraft) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isBirthCert) {
            CyberField(
                value = passenger.identityPrefix,
                onValueChange = { v -> onUpdate { it.copy(identityPrefix = v) } },
                label = stringResource(R.string.sniper_doc_series),
                placeholder = "I-AS",
                monospace = true,
                modifier = Modifier.weight(0.45f),
            )
        }
        CyberField(
            value = passenger.identityNumber,
            onValueChange = { v -> onUpdate { it.copy(identityNumber = v) } },
            label = stringResource(R.string.sniper_doc_number),
            monospace = true,
            modifier = Modifier.weight(1f),
        )
    }
    CyberField(
        value = passenger.dobIso,
        onValueChange = { v -> onUpdate { it.copy(dobIso = v) } },
        label = stringResource(R.string.sniper_dob),
        placeholder = stringResource(R.string.sniper_date_hint),
        monospace = true,
    )
    if (showIntlFields) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CyberField(
                value = passenger.passportExpiryIso,
                onValueChange = { v -> onUpdate { it.copy(passportExpiryIso = v) } },
                label = stringResource(R.string.sniper_passport_expiry_req),
                placeholder = stringResource(R.string.sniper_date_hint),
                monospace = true,
                modifier = Modifier.weight(1.4f),
            )
            CyberField(
                value = passenger.nationality,
                onValueChange = { v -> onUpdate { it.copy(nationality = v.uppercase().take(3)) } },
                label = stringResource(R.string.sniper_nationality_label),
                placeholder = "TM",
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                monospace = true,
                modifier = Modifier.weight(0.8f),
            )
        }
    }
}

@Composable
private fun PassengerCardHeader(
    index: Int,
    totalCount: Int,
    dobIso: String,
    mode: TransportVertical,
    airTariff: AirEffectiveTariff?,
    justSaved: Boolean,
    onSaveToVault: () -> Unit,
    onRemove: () -> Unit,
) {
    val isChildRail = PassengerRules.isChildForMode(dobIso, TransportVertical.RAIL)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.sniper_passenger_n, index + 1),
            color = CyberPalette.TextPrimary,
            fontWeight = FontWeight.Bold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (mode == TransportVertical.AIR && airTariff != null) {
                val (badgeText, badgeColor) = airTariffBadge(airTariff)
                CyberStatusChip(badgeText, badgeColor)
            } else if (mode == TransportVertical.RAIL && isChildRail != null) {
                CyberStatusChip(
                    label = if (isChildRail) stringResource(R.string.sniper_tariff_child_fmt, 10)
                    else stringResource(R.string.sniper_tariff_adult),
                    color = CyberPalette.Cyan,
                )
            }
            TacticalIconButton(
                icon = if (justSaved) Icons.Outlined.CheckCircle else Icons.Outlined.BookmarkAdd,
                contentDescription = stringResource(R.string.sniper_save_pax_quick),
                onClick = onSaveToVault,
                tint = if (justSaved) CyberPalette.Emerald else CyberPalette.TextSecondary,
            )
            if (totalCount > 1) {
                TacticalIconButton(
                    icon = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.btn_delete),
                    onClick = onRemove,
                    tint = CyberPalette.Coral.copy(alpha = 0.85f),
                    borderColor = CyberPalette.Coral.copy(alpha = 0.25f),
                )
            }
        }
    }
}

@Composable
private fun airTariffBadge(tariff: AirEffectiveTariff) = when (tariff) {
    AirEffectiveTariff.INFANT_FREE ->
        stringResource(R.string.sniper_tariff_infant_free) to CyberPalette.Emerald
    AirEffectiveTariff.INFANT_OVERFLOW_CHILD_HALF ->
        stringResource(R.string.sniper_tariff_child_half_fmt, "<5") to CyberPalette.Amber
    AirEffectiveTariff.CHILD_HALF ->
        stringResource(R.string.sniper_tariff_child_half_fmt, "5-12") to CyberPalette.SkyAccent
    AirEffectiveTariff.ADULT ->
        stringResource(R.string.sniper_tariff_adult) to CyberPalette.SkyAccent
}

@Composable
private fun PassengerGenderAndDocRow(
    passenger: PassengerDraft,
    mode: TransportVertical,
    onUpdate: ((PassengerDraft) -> PassengerDraft) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = passenger.gender == "male",
            onClick = { onUpdate { it.copy(gender = "male") } },
            label = { Text(stringResource(R.string.sniper_gender_male)) },
        )
        FilterChip(
            selected = passenger.gender == "female",
            onClick = { onUpdate { it.copy(gender = "female") } },
            label = { Text(stringResource(R.string.sniper_gender_female)) },
        )
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = passenger.identityType == "passport",
                onClick = {
                    onUpdate {
                        it.copy(identityType = "passport", identityPrefix = it.identityPrefix.ifBlank { "I-AS" })
                    }
                },
                label = { Text(stringResource(R.string.sniper_doc_passport)) },
            )
        }
        item {
            FilterChip(
                selected = passenger.identityType == "birth_certificate",
                onClick = { onUpdate { it.copy(identityType = "birth_certificate", identityPrefix = "") } },
                label = { Text(stringResource(R.string.sniper_doc_birth)) },
            )
        }
        if (mode == TransportVertical.RAIL) {
            item {
                FilterChip(
                    selected = passenger.identityType == "military_card",
                    onClick = {
                        onUpdate {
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
    }
}
