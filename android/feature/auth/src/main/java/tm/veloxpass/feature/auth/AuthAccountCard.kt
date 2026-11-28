package tm.veloxpass.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
                TransportModeSwitcher(
                    selected = state.mode,
                    railLabel = strings.railLabel,
                    airLabel = strings.airLabel,
                    onSelect = viewModel::selectMode,
                )

                AuthCardHeader(
                    mode = state.mode,
                    isAlive = isCurrentAlive,
                    phone = if (state.mode == TransportVertical.RAIL) state.railPhone else state.airPhone,
                    cloak = cloak,
                    strings = strings,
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
                            Text(stringResource(R.string.sniper_verify_session), color = CyberPalette.Cyan)
                        }
                        OutlinedButton(
                            onClick = { viewModel.logout(state.mode) },
                            enabled = !state.busy,
                            border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.45f)),
                        ) {
                            Text(strings.signOut, color = CyberPalette.Coral)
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

@Composable
private fun AuthCardHeader(
    mode: TransportVertical,
    isAlive: Boolean,
    phone: String,
    cloak: Boolean,
    strings: AuthStrings,
) {
    val accent = if (isAlive) CyberPalette.Emerald else CyberPalette.Cyan
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isAlive) CyberIcons.VaultMask else if (mode == TransportVertical.RAIL) CyberIcons.Rail else CyberIcons.Air,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (mode == TransportVertical.RAIL) R.string.auth_rail_brand else R.string.auth_air_brand,
                    ),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (isAlive && phone.isNotBlank()) {
                    val clean = phone.filter(Char::isDigit).takeLast(8)
                    val masked = when {
                        cloak -> "+993 •• •• •• ••"
                        clean.length == 8 -> "+993 ${clean.take(2)} •••• ${clean.takeLast(2)}"
                        else -> phone
                    }
                    Text(
                        text = masked,
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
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
        Spacer(Modifier.width(8.dp))
        CyberStatusChip(
            label = if (isAlive) strings.sessionActive else strings.sessionOffline,
            color = if (isAlive) CyberPalette.Emerald else CyberPalette.Coral,
        )
    }
}
