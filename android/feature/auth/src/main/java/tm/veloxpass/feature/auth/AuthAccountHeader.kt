package tm.veloxpass.feature.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.model.TransportVertical

@Composable
internal fun EditDisplayNameDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var draftName by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.auth_edit_name_title),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            CyberField(
                value = draftName,
                onValueChange = { draftName = it },
                label = stringResource(R.string.auth_display_name_hint),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TacticalPrimaryButton(
                text = stringResource(R.string.btn_save),
                onClick = { onSave(draftName) },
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
internal fun AuthCardHeader(
    mode: TransportVertical,
    isAlive: Boolean,
    displayName: String,
    phone: String,
    guardReady: Boolean,
    cloak: Boolean,
    strings: AuthStrings,
    onEditName: () -> Unit,
) {
    val resolvedName = when {
        cloak -> "••••••••"
        displayName.isNotBlank() -> displayName
        else -> stringResource(R.string.auth_account_default_name)
    }
    val initials = resolvedName
        .split(' ').filter { it.isNotBlank() }.take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("").ifBlank { "VP" }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AuthAvatarBadge(mode = mode, isAlive = isAlive, cloak = cloak, initials = initials)
                AuthHeaderIdentity(
                    mode = mode,
                    isAlive = isAlive,
                    resolvedName = resolvedName,
                    phone = phone,
                    cloak = cloak,
                    modifier = Modifier.weight(1f),
                )
            }
            if (isAlive) {
                TacticalIconButton(
                    icon = Icons.Outlined.Edit,
                    contentDescription = stringResource(R.string.btn_edit),
                    onClick = onEditName,
                    tint = CyberPalette.TextSecondary,
                )
            } else {
                Spacer(Modifier.width(8.dp))
                CyberStatusChip(label = strings.sessionOffline, color = CyberPalette.Coral)
            }
        }

        if (isAlive) {
            CyberStatusChip(
                label = stringResource(
                    if (guardReady) R.string.auth_midnight_guard_on else R.string.auth_midnight_guard_off,
                ),
                color = if (guardReady) CyberPalette.Emerald else CyberPalette.Amber,
            )
        }
    }
}

@Composable
private fun AuthAvatarBadge(
    mode: TransportVertical,
    isAlive: Boolean,
    cloak: Boolean,
    initials: String,
) {
    Box(modifier = Modifier.size(44.dp)) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(CyberPalette.ElevatedSurface)
                .border(0.75.dp, CyberPalette.BorderStrong, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (isAlive && !cloak) {
                Text(
                    text = initials,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                Icon(
                    imageVector = if (mode == TransportVertical.RAIL) CyberIcons.Rail else CyberIcons.Air,
                    contentDescription = null,
                    tint = CyberPalette.TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (isAlive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(CyberPalette.Emerald)
                    .border(2.dp, CyberPalette.CardSurface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = CyberPalette.Obsidian,
                    modifier = Modifier.size(9.dp),
                )
            }
        }
    }
}

@Composable
private fun AuthHeaderIdentity(
    mode: TransportVertical,
    isAlive: Boolean,
    resolvedName: String,
    phone: String,
    cloak: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = if (isAlive) {
                resolvedName
            } else {
                stringResource(
                    if (mode == TransportVertical.RAIL) R.string.auth_rail_brand else R.string.auth_air_brand,
                )
            },
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (isAlive && phone.isNotBlank()) {
            val clean = phone.filter(Char::isDigit).takeLast(8)
            val masked = when {
                cloak -> "+993 •• •• •• ••"
                clean.length == 8 ->
                    "+993 ${clean.take(2)} ${clean.substring(2, 4)} ${clean.substring(4, 6)} ${clean.takeLast(2)}"
                else -> phone
            }
            Text(
                text = masked,
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else if (!isAlive) {
            Text(
                text = stringResource(
                    if (mode == TransportVertical.RAIL) R.string.auth_rail_subtitle else R.string.auth_air_subtitle,
                ),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
