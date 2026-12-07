package tm.veloxpass.feature.auth

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.AirDiagnosticBanner
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalDangerButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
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
    val lifecycleOwner = LocalLifecycleOwner.current
    var guardReady by remember(ctx) {
        mutableStateOf(PermissionStatusHelper.evaluate(ctx).allCoreReady)
    }
    DisposableEffect(lifecycleOwner, ctx) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                guardReady = PermissionStatusHelper.evaluate(ctx).allCoreReady
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var editNameOpen by remember { mutableStateOf(false) }

    if (editNameOpen) {
        EditDisplayNameDialog(
            initialName = state.displayName,
            onDismiss = { editNameOpen = false },
            onSave = { name ->
                viewModel.updateDisplayName(name)
                editNameOpen = false
            },
        )
    }

    val isCurrentAlive = if (state.mode == TransportVertical.RAIL) railAlive else airAlive
    val currentPhone = if (state.mode == TransportVertical.RAIL) state.railPhone else state.airPhone

    AuthAccountCardContent(
        modifier = modifier,
        state = state,
        isCurrentAlive = isCurrentAlive,
        currentPhone = currentPhone,
        guardReady = guardReady,
        cloak = cloak,
        strings = strings,
        viewModel = viewModel,
        onEditName = { editNameOpen = true },
    )
}

@Composable
private fun AuthAccountCardContent(
    modifier: Modifier,
    state: AuthUiState,
    isCurrentAlive: Boolean,
    currentPhone: String,
    guardReady: Boolean,
    cloak: Boolean,
    strings: AuthStrings,
    viewModel: AuthViewModel,
    onEditName: () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = CyberPalette.CardSurface),
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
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
                displayName = state.displayName,
                phone = currentPhone,
                guardReady = guardReady,
                cloak = cloak,
                strings = strings,
                onEditName = onEditName,
            )

            state.errorMessage?.let { ErrorBanner(it) }
            if (state.mode == TransportVertical.AIR && !state.airDiagnostic.isNullOrBlank()) {
                AirDiagnosticBanner(diagnostic = state.airDiagnostic)
            }

            when {
                isCurrentAlive -> AuthActiveSessionSection(
                    state = state,
                    strings = strings,
                    onVerify = { viewModel.verifySession(state.mode) },
                    onLogout = { viewModel.logout(state.mode) },
                )
                state.mode == TransportVertical.RAIL -> RailAuthFields(state, strings, viewModel)
                else -> AirAuthFields(state, strings, viewModel)
            }
            if (state.mode == TransportVertical.AIR) {
                AirCaptchaLabRow()
            }
        }
    }
}

@Composable
private fun AirCaptchaLabRow() {
    var labOpen by remember { mutableStateOf(false) }
    if (labOpen) {
        CaptchaLabDialog(onDismiss = { labOpen = false })
    }
    TacticalSecondaryButton(
        text = stringResource(R.string.captcha_lab_btn),
        onClick = { labOpen = true },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun AuthActiveSessionSection(
    state: AuthUiState,
    strings: AuthStrings,
    onVerify: () -> Unit,
    onLogout: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TacticalSecondaryButton(
            text = stringResource(R.string.sniper_verify_session),
            onClick = onVerify,
            enabled = !state.busy,
            modifier = Modifier.weight(1f),
        )
        TacticalDangerButton(
            text = strings.signOut,
            onClick = onLogout,
            enabled = !state.busy,
            modifier = Modifier.weight(1f),
        )
    }
    val statusText = when (state.statusKind) {
        AuthStatusKind.VERIFIED -> stringResource(R.string.auth_status_verified)
        AuthStatusKind.SIGNED_OUT -> stringResource(R.string.auth_status_signed_out)
        else -> null
    }
    statusText?.let {
        Text(it, color = CyberPalette.Emerald, style = MaterialTheme.typography.bodySmall)
    }
}
