package tm.veloxpass.feature.vault

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.TransportVertical

@Composable
internal fun VaultPassengerItemCard(
    passenger: PassengerDraft,
    cloak: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val initials = listOf(passenger.name, passenger.surname)
        .mapNotNull { it.trim().firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "P" }
    val isChild = PassengerRules.isChildForMode(passenger.dobIso, TransportVertical.RAIL) ?: (
        passenger.tariff.equals("child", ignoreCase = true) ||
            passenger.tariff.equals("infant", ignoreCase = true)
        )
    val tierColor = if (isChild) CyberPalette.Amber else CyberPalette.Emerald
    val tierLabel = stringResource(
        if (isChild) R.string.vault_pax_child_badge else R.string.vault_pax_adult_badge,
    )
    val docDisplay = listOf(passenger.identityPrefix, if (cloak) "••••" else passenger.identityNumber)
        .filter { it.isNotBlank() }
        .joinToString(" ")

    CyberCard(borderColor = CyberPalette.Hairline) {
        VaultPassengerCardHeader(
            passenger = passenger,
            initials = initials,
            tierLabel = tierLabel,
            tierColor = tierColor,
            cloak = cloak,
            onEdit = onEdit,
            onDelete = onDelete,
        )
        if (docDisplay.isNotBlank()) {
            VaultPassengerDocBar(
                passenger = passenger,
                docDisplay = docDisplay,
                cloak = cloak,
            )
        }
    }
}

@Composable
private fun VaultPassengerCardHeader(
    passenger: PassengerDraft,
    initials: String,
    tierLabel: String,
    tierColor: androidx.compose.ui.graphics.Color,
    cloak: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VaultPassengerIdentityRow(
            passenger = passenger,
            initials = initials,
            tierLabel = tierLabel,
            tierColor = tierColor,
            cloak = cloak,
            modifier = Modifier.weight(1f),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            TacticalIconButton(
                icon = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.btn_edit),
                onClick = onEdit,
                tint = CyberPalette.TextSecondary,
            )
            TacticalIconButton(
                icon = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.btn_delete),
                onClick = onDelete,
                tint = CyberPalette.Coral.copy(alpha = 0.85f),
                borderColor = CyberPalette.Coral.copy(alpha = 0.25f),
            )
        }
    }
}

@Composable
private fun VaultPassengerIdentityRow(
    passenger: PassengerDraft,
    initials: String,
    tierLabel: String,
    tierColor: androidx.compose.ui.graphics.Color,
    cloak: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(CyberPalette.ElevatedSurface)
                .border(1.dp, CyberPalette.BorderStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (cloak) "••" else initials,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (cloak) {
                        stringResource(R.string.tickets_passenger_hidden)
                    } else {
                        "${passenger.name} ${passenger.surname}"
                    },
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                CyberStatusChip(label = tierLabel, color = tierColor)
            }
            Text(
                text = passenger.dobIso,
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun VaultPassengerDocBar(
    passenger: PassengerDraft,
    docDisplay: String,
    cloak: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(7.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Badge,
                    contentDescription = null,
                    tint = CyberPalette.TextSecondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = docDisplay,
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (passenger.identityType == "military_card") {
                CyberStatusChip(
                    label = stringResource(R.string.vault_pax_rail_only),
                    color = CyberPalette.Cyan,
                )
            } else if (!cloak && passenger.passportExpiryIso.isNotBlank()) {
                val nat = passenger.nationality.ifBlank { "TM" }
                CyberStatusChip(
                    label = "${stringResource(R.string.vault_pax_exp_badge, passenger.passportExpiryIso)} · $nat",
                    color = CyberPalette.SkyAccent,
                )
            }
        }
    }
}
