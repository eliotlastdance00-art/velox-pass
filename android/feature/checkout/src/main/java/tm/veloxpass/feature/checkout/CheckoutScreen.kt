package tm.veloxpass.feature.checkout

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.formatDirhamAsTmt
import tm.veloxpass.core.security.BiometricHelper
import tm.veloxpass.core.security.TicketAlarmPlayer

@Composable
fun CheckoutScreen(
    hold: BookingHoldDomain,
    onCompleted: () -> Unit,
    onBack: () -> Unit,
    viewModel: CheckoutViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val activity = ctx as? FragmentActivity
    val bioTitle = stringResource(R.string.biometric_title)
    val bioSub = stringResource(R.string.biometric_subtitle)
    SecureScreenEffect(alwaysSecure = true)

    val webLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        viewModel.refreshPaymentStatus()
    }

    LaunchedEffect(hold.holdId) {
        TicketAlarmPlayer.stopAlarm(ctx)
        viewModel.attachHold(hold)
    }

    LaunchedEffect(state.completed) {
        if (state.completed) {
            onCompleted()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CyberCard(borderColor = CyberPalette.Emerald.copy(alpha = 0.5f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${hold.summary.serviceNumber} · ${hold.summary.origin} → ${hold.summary.destination}",
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
                CyberStatusChip(formatDirhamAsTmt(hold.totalDirham), CyberPalette.Emerald)
            }
            Text(
                text = "${hold.summary.departureAt} · ${hold.summary.unitLabel}",
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            state.remainingSecs?.let { secs ->
                Text(
                    text = stringResource(R.string.checkout_timer, formatCountdownMmSs(secs)),
                    color = CyberPalette.Amber,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        if (state.busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan)
        }
        state.errorMessage?.let { ErrorBanner(it) }

        if (state.fallbackUrl != null) {
            InAppThreeDsWebCard(
                url = state.fallbackUrl.orEmpty(),
                onOpenFullScreen = {
                    webLauncher.launch(AcsFallbackWebViewActivity.createIntent(ctx, state.fallbackUrl.orEmpty()))
                },
                onVerifyStatus = viewModel::refreshPaymentStatus,
            )
        } else if (state.acsChallenge != null) {
            CyberCard(borderColor = CyberPalette.Cyan) {
                Text(stringResource(R.string.checkout_3ds_sms), color = CyberPalette.Cyan, fontWeight = FontWeight.Bold)
                state.acsChallenge?.maskedPhone?.let {
                    Text(
                        text = stringResource(R.string.checkout_sent_to, it),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedTextField(
                    value = state.otpCode,
                    onValueChange = viewModel::updateOtp,
                    label = { Text(stringResource(R.string.checkout_otp_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = viewModel::submitOtp,
                    enabled = !state.busy,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.checkout_confirm_3ds), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            }
        } else {
            CyberCard {
                Text(stringResource(R.string.checkout_select_card), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                if (state.cards.isEmpty()) {
                    Text(stringResource(R.string.checkout_no_cards), color = CyberPalette.Amber)
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.cards) { card ->
                            FilterChip(
                                selected = state.selectedCardId == card.id,
                                onClick = { viewModel.selectCard(card.id) },
                                label = { Text("${card.label} ${card.maskedPan()}") },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = state.cvcOverride,
                        onValueChange = viewModel::updateCvc,
                        label = { Text(stringResource(R.string.checkout_cvc)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            if (state.biometricRequired && activity != null) {
                                BiometricHelper.authenticate(
                                    activity = activity,
                                    title = bioTitle,
                                    subtitle = bioSub,
                                    onSuccess = viewModel::pay,
                                    onFailure = viewModel::setError,
                                )
                            } else {
                                viewModel.pay()
                            }
                        },
                        enabled = !state.busy,
                        colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.checkout_pay_amount, formatDirhamAsTmt(hold.totalDirham)),
                            color = CyberPalette.Obsidian,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.sniper_back), color = CyberPalette.TextSecondary)
            }
            OutlinedButton(
                onClick = { viewModel.cancelHold(onBack) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(stringResource(R.string.checkout_cancel_hold), color = CyberPalette.Coral)
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InAppThreeDsWebCard(
    url: String,
    onOpenFullScreen: () -> Unit,
    onVerifyStatus: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Amber) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.checkout_3ds_webview),
                color = CyberPalette.Amber,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            OutlinedButton(onClick = onOpenFullScreen) {
                Text(stringResource(R.string.btn_fullscreen), color = CyberPalette.Cyan)
            }
        }
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val next = request?.url?.toString().orEmpty()
                            if (next.contains("finish", ignoreCase = true) ||
                                next.contains("success", ignoreCase = true)
                            ) {
                                onVerifyStatus()
                            }
                            return false
                        }
                    }
                    loadUrl(url)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp),
        )
        Button(
            onClick = onVerifyStatus,
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.checkout_verify_status), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
        }
    }
}
