package tm.veloxpass.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.PermissionStatusHelper

data class AuthStrings(
    val railLabel: String,
    val airLabel: String,
    val sessionActive: String,
    val sessionOffline: String,
    val phoneHint: String,
    val requestOtp: String,
    val otpHint: String,
    val verifyOtp: String,
    val passwordHint: String,
    val signIn: String,
    val signOut: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthAccountCard(
    strings: AuthStrings,
    viewModel: AuthViewModel = hiltViewModel(),
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val railAlive by viewModel.railAlive.collectAsStateWithLifecycle()
    val airAlive by viewModel.airAlive.collectAsStateWithLifecycle()
    val cloak = LocalGhostCloak.current
    val ctx = LocalContext.current
    val guardReady = remember(ctx, state.mode) {
        PermissionStatusHelper.evaluate(ctx).allCoreReady
    }
    var editNameOpen by remember { mutableStateOf(false) }

    if (editNameOpen) {
        var draftName by remember(state.displayName) { mutableStateOf(state.displayName) }
        AlertDialog(
            onDismissRequest = { editNameOpen = false },
            containerColor = CyberPalette.CardSurface,
            title = {
                Text(
                    text = stringResource(R.string.auth_edit_name_title),
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it },
                    label = { Text(stringResource(R.string.auth_display_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.updateDisplayName(draftName)
                        editNameOpen = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                ) {
                    Text(stringResource(R.string.btn_save), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editNameOpen = false }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        )
    }

    val isCurrentAlive = if (state.mode == TransportVertical.RAIL) railAlive else airAlive
    val accent = if (isCurrentAlive) CyberPalette.Emerald else CyberPalette.Cyan

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = CyberPalette.CardSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accent),
            )
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.auth_terminal_mode),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )
                TransportModeSwitcher(
                    selected = state.mode,
                    railLabel = strings.railLabel,
                    airLabel = strings.airLabel,
                    onSelect = viewModel::selectMode,
                )

                AuthCardHeader(
                    mode = state.mode,
                    isAlive = isCurrentAlive,
                    displayName = state.displayName,
                    phone = if (state.mode == TransportVertical.RAIL) state.railPhone else state.airPhone,
                    guardReady = guardReady,
                    cloak = cloak,
                    strings = strings,
                    onEditName = { editNameOpen = true },
                )

                state.errorMessage?.let { raw ->
                    ErrorBanner(raw)
                }

                if (isCurrentAlive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.verifySession(state.mode) },
                            enabled = !state.busy,
                            border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            if (state.busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = CyberPalette.Cyan,
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Text(
                                text = stringResource(R.string.sniper_verify_session),
                                color = CyberPalette.Cyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.logout(state.mode) },
                            enabled = !state.busy,
                            border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.45f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = strings.signOut,
                                color = CyberPalette.Coral,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val statusText = when (state.statusKind) {
                        AuthStatusKind.OTP_SENT -> stringResource(R.string.auth_otp_sent_to, state.statusPhone)
                        AuthStatusKind.RAIL_ACTIVE -> stringResource(R.string.auth_status_rail_active)
                        AuthStatusKind.AIR_ACTIVE -> stringResource(R.string.auth_status_air_active)
                        AuthStatusKind.VERIFIED -> stringResource(R.string.auth_status_verified)
                        AuthStatusKind.SIGNED_OUT -> stringResource(R.string.auth_status_signed_out)
                        null -> null
                    }
                    statusText?.let {
                        Text(it, color = CyberPalette.Emerald, style = MaterialTheme.typography.bodySmall)
                    }
                } else if (state.mode == TransportVertical.RAIL) {
                    RailAuthFields(state, strings, viewModel)
                } else {
                    AirAuthFields(state, strings, viewModel)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuthCardHeader(
    mode: TransportVertical,
    isAlive: Boolean,
    displayName: String,
    phone: String,
    guardReady: Boolean,
    cloak: Boolean,
    strings: AuthStrings,
    onEditName: () -> Unit,
) {
    val accent = if (isAlive) CyberPalette.Emerald else CyberPalette.Cyan
    val resolvedName = when {
        cloak -> "••••••••"
        displayName.isNotBlank() -> displayName
        else -> stringResource(R.string.auth_account_default_name)
    }
    val initials = resolvedName
        .split(' ')
        .filter { it.isNotBlank() }
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "VP" }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Box(modifier = Modifier.size(50.dp)) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.14f))
                            .border(1.5.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isAlive && !cloak) {
                            Text(
                                text = initials,
                                color = accent,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        } else {
                            Icon(
                                imageVector = if (mode == TransportVertical.RAIL) CyberIcons.Rail else CyberIcons.Air,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    if (isAlive) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(18.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Emerald)
                                .border(2.dp, CyberPalette.CardSurface, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = null,
                                tint = CyberPalette.Obsidian,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isAlive) {
                            resolvedName
                        } else {
                            stringResource(if (mode == TransportVertical.RAIL) R.string.auth_rail_brand else R.string.auth_air_brand)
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
                            clean.length == 8 -> "+993 ${clean.take(2)} ${clean.substring(2, 4)} ${clean.substring(4, 6)} ${clean.takeLast(2)}"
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
            if (isAlive) {
                IconButton(onClick = onEditName) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.btn_edit),
                        tint = CyberPalette.Cyan,
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Spacer(Modifier.width(8.dp))
                CyberStatusChip(
                    label = strings.sessionOffline,
                    color = CyberPalette.Coral,
                )
            }
        }

        if (isAlive) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CyberStatusChip(
                    label = stringResource(
                        if (mode == TransportVertical.RAIL) R.string.auth_rail_brand else R.string.auth_air_brand,
                    ),
                    color = CyberPalette.Cyan,
                )
                CyberStatusChip(
                    label = stringResource(
                        if (guardReady) R.string.auth_midnight_guard_on else R.string.auth_midnight_guard_off,
                    ),
                    color = if (guardReady) CyberPalette.Emerald else CyberPalette.Amber,
                )
            }
        }
    }
}
