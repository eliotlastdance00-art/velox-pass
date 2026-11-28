package tm.veloxpass.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R

@Composable
internal fun RailAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    vm: AuthViewModel,
) {
    val digits = state.railPhone.filter(Char::isDigit).takeLast(8)
    val phoneReady = digits.length == 8

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.railOtpSent) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = CyberPalette.Cyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.3f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.auth_otp_sent_to, digits.ifBlank { state.railPhone }),
                        color = CyberPalette.Cyan,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = vm::resetRailOtp, enabled = !state.busy) {
                        Text(stringResource(R.string.auth_change_phone), color = CyberPalette.Amber)
                    }
                }
            }

            OutlinedTextField(
                value = state.railOtp,
                onValueChange = vm::updateRailOtp,
                label = { Text(strings.otpHint) },
                placeholder = { Text("000000") },
                trailingIcon = {
                    if (state.railOtp.length == 6) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = CyberPalette.Emerald)
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = vm::requestRailOtp,
                    enabled = !state.busy && phoneReady,
                    border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.auth_resend_otp), color = CyberPalette.Cyan, maxLines = 1)
                }
                Button(
                    onClick = vm::verifyRailOtp,
                    enabled = !state.busy && state.railOtp.length >= 4,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberPalette.Emerald,
                        contentColor = CyberPalette.Obsidian,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    if (state.busy) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = CyberPalette.Obsidian)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(strings.verifyOtp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        } else {
            OutlinedTextField(
                value = state.railPhone,
                onValueChange = vm::updateRailPhone,
                label = { Text(strings.phoneHint) },
                prefix = { Text("+993 ", color = CyberPalette.Cyan, fontWeight = FontWeight.SemiBold) },
                placeholder = { Text("63XXXXXX") },
                trailingIcon = {
                    if (phoneReady) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = CyberPalette.Emerald)
                    } else if (state.railPhone.isNotEmpty()) {
                        IconButton(onClick = { vm.updateRailPhone("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = null, tint = CyberPalette.TextSecondary)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = vm::requestRailOtp,
                enabled = !state.busy && phoneReady,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyberPalette.Cyan,
                    contentColor = CyberPalette.Obsidian,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.busy) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = CyberPalette.Obsidian)
                    Spacer(Modifier.width(6.dp))
                }
                Text(strings.requestOtp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun AirAuthFields(
    state: AuthUiState,
    strings: AuthStrings,
    vm: AuthViewModel,
) {
    var passwordVisible by remember { mutableStateOf(false) }
    val phoneReady = state.airPhone.filter(Char::isDigit).takeLast(8).length == 8

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.airPhone,
            onValueChange = vm::updateAirPhone,
            label = { Text(strings.phoneHint) },
            prefix = { Text("+993 ", color = CyberPalette.SkyAccent, fontWeight = FontWeight.SemiBold) },
            placeholder = { Text("63XXXXXX") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.airPassword,
            onValueChange = vm::updateAirPassword,
            label = { Text(strings.passwordHint) },
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                    )
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = vm::loginAir,
            enabled = !state.busy && phoneReady && state.airPassword.isNotBlank(),
            colors = ButtonDefaults.buttonColors(
                containerColor = CyberPalette.SkyAccent,
                contentColor = CyberPalette.Obsidian,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state.busy) {
                CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp, color = CyberPalette.Obsidian)
                Spacer(Modifier.width(6.dp))
            }
            Text(strings.signIn, fontWeight = FontWeight.Bold)
        }
    }
}
