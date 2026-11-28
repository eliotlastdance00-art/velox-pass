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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import tm.veloxpass.core.designsystem.classifyUiMessage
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
    val ctx = LocalContext.current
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (state.mode == TransportVertical.RAIL) CyberIcons.Rail else CyberIcons.Air,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column {
                            Text(
                                text = if (state.mode == TransportVertical.RAIL) "Türkmendemirýollary" else "Türkmenistan Airlines",
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            val activePhone = if (state.mode == TransportVertical.RAIL) state.railPhone else state.airPhone
                            if (activePhone.isNotBlank()) {
                                val clean = activePhone.filter(Char::isDigit).takeLast(8)
                                val masked = when {
                                    cloak -> "+993 •• •• •• ••"
                                    clean.length == 8 -> "+993 ${clean.take(2)} •••• ${clean.takeLast(2)}"
                                    else -> activePhone
                                }
                                Text(
                                    text = masked,
                                    color = CyberPalette.TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    CyberStatusChip(
                        label = if (isCurrentAlive) strings.sessionActive else strings.sessionOffline,
                        color = if (isCurrentAlive) CyberPalette.Emerald else CyberPalette.Coral,
                    )
                }

                TransportModeSwitcher(
                    selected = state.mode,
                    railLabel = strings.railLabel,
                    airLabel = strings.airLabel,
                    onSelect = viewModel::selectMode,
                )

                if (state.busy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = CyberPalette.Cyan,
                    )
                }

                state.errorMessage?.let { raw ->
                    val info = classifyUiMessage(ctx, raw)
                    ErrorBanner("${info.title} · ${info.description}")
                }
                state.statusMessage?.let {
                    Text(
                        text = it,
                        color = CyberPalette.Emerald,
                        style = MaterialTheme.typography.bodySmall,
                    )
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
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = CyberPalette.Cyan)
                                Spacer(Modifier.size(6.dp))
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
private fun RailAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    vm: AuthViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.railPhone,
            onValueChange = vm::updateRailPhone,
            label = { Text(strings.phoneHint) },
            prefix = { Text("+993 ") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.railOtpSent) {
            OutlinedTextField(
                value = state.railOtp,
                onValueChange = vm::updateRailOtp,
                label = { Text(strings.otpHint) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Button(
            onClick = if (state.railOtpSent) vm::verifyRailOtp else vm::requestRailOtp,
            enabled = !state.busy,
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (state.railOtpSent) strings.verifyOtp else strings.requestOtp,
                color = CyberPalette.Obsidian,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AirAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    vm: AuthViewModel,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = state.airPhone,
            onValueChange = vm::updateAirPhone,
            label = { Text(strings.phoneHint) },
            prefix = { Text("+993 ") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.airPassword,
            onValueChange = vm::updateAirPassword,
            label = { Text(strings.passwordHint) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = vm::loginAir,
            enabled = !state.busy,
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.SkyAccent),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = strings.signIn,
                color = CyberPalette.Obsidian,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
