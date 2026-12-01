package tm.veloxpass.feature.auth

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton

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
            RailOtpEntry(state = state, strings = strings, digits = digits, phoneReady = phoneReady, vm = vm)
        } else {
            RailPhoneEntry(state = state, strings = strings, phoneReady = phoneReady, vm = vm)
        }
    }
}

@Composable
private fun RailOtpEntry(
    state: AuthUiState,
    strings: AuthStrings,
    digits: String,
    phoneReady: Boolean,
    vm: AuthViewModel,
) {
    RailOtpSentBanner(
        phoneDisplay = digits.ifBlank { state.railPhone },
        enabled = !state.busy,
        onChangePhone = vm::resetRailOtp,
    )
    CyberField(
        value = state.railOtp,
        onValueChange = vm::updateRailOtp,
        label = strings.otpHint,
        placeholder = "000000",
        monospace = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = {
            if (state.railOtp.length == 6) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = CyberPalette.Emerald,
                    modifier = Modifier.size(18.dp),
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TacticalSecondaryButton(
            text = stringResource(R.string.auth_resend_otp),
            onClick = vm::requestRailOtp,
            enabled = !state.busy && phoneReady,
            modifier = Modifier.weight(1f),
        )
        TacticalPrimaryButton(
            text = strings.verifyOtp,
            onClick = vm::verifyRailOtp,
            enabled = !state.busy && state.railOtp.length >= 4,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun RailPhoneEntry(
    state: AuthUiState,
    strings: AuthStrings,
    phoneReady: Boolean,
    vm: AuthViewModel,
) {
    CyberField(
        value = state.railPhone,
        onValueChange = vm::updateRailPhone,
        label = strings.phoneHint,
        prefix = "+993 ",
        placeholder = "63XXXXXX",
        monospace = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        trailingIcon = {
            if (phoneReady) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = CyberPalette.Emerald,
                    modifier = Modifier.size(18.dp),
                )
            } else if (state.railPhone.isNotEmpty()) {
                IconButton(onClick = { vm.updateRailPhone("") }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    TacticalPrimaryButton(
        text = strings.requestOtp,
        onClick = vm::requestRailOtp,
        enabled = !state.busy && phoneReady,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun RailOtpSentBanner(
    phoneDisplay: String,
    enabled: Boolean,
    onChangePhone: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.Cyan.copy(alpha = 0.08f),
        border = BorderStroke(0.75.dp, CyberPalette.Cyan.copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.auth_otp_sent_to, phoneDisplay),
                color = CyberPalette.Cyan,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onChangePhone, enabled = enabled) {
                Text(stringResource(R.string.auth_change_phone), color = CyberPalette.Amber)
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
    val context = LocalContext.current
    var passwordVisible by remember { mutableStateOf(false) }
    val phoneReady = state.airPhone.filter(Char::isDigit).takeLast(8).length == 8

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CyberField(
            value = state.airPhone,
            onValueChange = vm::updateAirPhone,
            label = strings.phoneHint,
            prefix = "+993 ",
            placeholder = "63XXXXXX",
            monospace = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        CyberField(
            value = state.airPassword,
            onValueChange = vm::updateAirPassword,
            label = strings.passwordHint,
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                autoCorrectEnabled = false,
            ),
            trailingIcon = {
                IconButton(onClick = { passwordVisible = !passwordVisible }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        TacticalPrimaryButton(
            text = strings.signIn,
            onClick = vm::loginAir,
            enabled = !state.busy && phoneReady && state.airPassword.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        val lang by vm.language.collectAsStateWithLifecycle()
        val portalLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.StartActivityForResult(),
        ) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val tok = result.data?.getStringExtra(AirPortalActivity.EXTRA_CAPTURED_TOKEN).orEmpty()
                if (tok.isNotBlank()) vm.onPortalTokenCaptured(tok)
            }
        }
        AirCreateAccountSection(
            onRegister = {
                portalLauncher.launch(AirPortalActivity.createIntent(context, lang, AirPortalMode.REGISTER))
            },
            onResetPassword = {
                portalLauncher.launch(AirPortalActivity.createIntent(context, lang, AirPortalMode.LOGIN_OR_RESET))
            },
        )
    }
}

@Composable
private fun AirCreateAccountSection(
    onRegister: () -> Unit,
    onResetPassword: () -> Unit,
) {
    TacticalSecondaryButton(
        text = stringResource(R.string.auth_air_create_account),
        icon = Icons.Outlined.PersonAdd,
        onClick = onRegister,
        modifier = Modifier.fillMaxWidth(),
    )
    TacticalSecondaryButton(
        text = stringResource(R.string.auth_air_forgot_password),
        icon = Icons.Outlined.LockReset,
        onClick = onResetPassword,
        modifier = Modifier.fillMaxWidth(),
    )
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.SkyAccent.copy(alpha = 0.08f),
        border = BorderStroke(0.75.dp, CyberPalette.SkyAccent.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.auth_air_hint),
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}
