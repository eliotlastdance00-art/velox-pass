package tm.veloxpass.feature.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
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

    val isCurrentAlive = if (state.mode == TransportVertical.RAIL) railAlive else airAlive

    CyberCard(
        modifier = modifier,
        borderColor = if (isCurrentAlive) CyberPalette.Emerald.copy(alpha = 0.5f) else CyberPalette.Hairline,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (state.mode == TransportVertical.RAIL) "Türkmendemirýollary" else "Türkmenistan Airlines",
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            CyberStatusChip(
                label = if (isCurrentAlive) strings.sessionActive else strings.sessionOffline,
                color = if (isCurrentAlive) CyberPalette.Emerald else CyberPalette.Amber,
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

        state.errorMessage?.let { ErrorBanner(it) }
        state.statusMessage?.let {
            Text(
                text = it,
                color = CyberPalette.Emerald,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        if (state.mode == TransportVertical.RAIL) {
            RailAuthFields(state, strings, isCurrentAlive, viewModel)
        } else {
            AirAuthFields(state, strings, isCurrentAlive, viewModel)
        }
    }
}

@Composable
private fun RailAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    isAlive: Boolean,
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = if (state.railOtpSent) vm::verifyRailOtp else vm::requestRailOtp,
                enabled = !state.busy,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = if (state.railOtpSent) strings.verifyOtp else strings.requestOtp,
                    color = CyberPalette.Obsidian,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (isAlive) {
                OutlinedButton(
                    onClick = { vm.logout(TransportVertical.RAIL) },
                    enabled = !state.busy,
                ) {
                    Text(strings.signOut, color = CyberPalette.Coral)
                }
            }
        }
    }
}

@Composable
private fun AirAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    isAlive: Boolean,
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
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = vm::loginAir,
                enabled = !state.busy,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.SkyAccent),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = strings.signIn,
                    color = CyberPalette.Obsidian,
                    fontWeight = FontWeight.Bold,
                )
            }
            if (isAlive) {
                OutlinedButton(
                    onClick = { vm.logout(TransportVertical.AIR) },
                    enabled = !state.busy,
                ) {
                    Text(strings.signOut, color = CyberPalette.Coral)
                }
            }
        }
    }
}
