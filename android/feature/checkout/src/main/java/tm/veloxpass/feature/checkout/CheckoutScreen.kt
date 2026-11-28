package tm.veloxpass.feature.checkout

import android.annotation.SuppressLint
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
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

    val hasBankPageUrl = BankWebViewConfig.resolveSafeHttpsUrl(hold.checkoutUrl) != null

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
                hasSavedCards = state.cards.isNotEmpty(),
                onSwitchToSavedCards = viewModel::switchToSavedCards,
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
                    Text(
                        text = stringResource(R.string.checkout_confirm_3ds),
                        color = CyberPalette.Obsidian,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        } else {
            CyberCard {
                Text(stringResource(R.string.checkout_select_card), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                if (state.cards.isEmpty()) {
                    Text(stringResource(R.string.checkout_no_cards), color = CyberPalette.Amber)
                    if (hasBankPageUrl) {
                        Button(
                            onClick = viewModel::openBankCheckoutPage,
                            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.checkout_pay_bank_web),
                                color = CyberPalette.Obsidian,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.cards) { card ->
                            FilterChip(
                                selected = state.selectedCardId == card.id,
                                onClick = { viewModel.selectCard(card.id) },
                                label = { Text("${card.label} ${card.maskedPan()}", maxLines = 1, softWrap = false) },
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
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    if (hasBankPageUrl) {
                        OutlinedButton(
                            onClick = viewModel::openBankCheckoutPage,
                            border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = stringResource(R.string.checkout_pay_bank_web),
                                color = CyberPalette.Cyan,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.sniper_back),
                    color = CyberPalette.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            OutlinedButton(
                onClick = { viewModel.cancelHold(onBack) },
                enabled = !state.busy,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = stringResource(R.string.checkout_cancel_hold),
                    color = CyberPalette.Coral,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun InAppThreeDsWebCard(
    url: String,
    hasSavedCards: Boolean,
    onSwitchToSavedCards: () -> Unit,
    onOpenFullScreen: () -> Unit,
    onVerifyStatus: () -> Unit,
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var loadingProgress by remember { mutableStateOf(15) }
    var isLoading by remember { mutableStateOf(true) }

    CyberCard(borderColor = CyberPalette.Cyan.copy(alpha = 0.6f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.checkout_bank_web_title),
                color = CyberPalette.Cyan,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { webViewRef?.reload() }) {
                    Text("↻", color = CyberPalette.Cyan, maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = onOpenFullScreen) {
                    Text(
                        text = stringResource(R.string.btn_fullscreen),
                        color = CyberPalette.Cyan,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (isLoading && loadingProgress < 100) {
            LinearProgressIndicator(
                progress = { (loadingProgress / 100f).coerceIn(0.1f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = CyberPalette.Cyan,
            )
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(440.dp)
                .clip(RoundedCornerShape(10.dp)),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, CyberPalette.Hairline),
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        BankWebViewConfig.configureResponsiveWebView(this)
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadingProgress = newProgress
                                if (newProgress >= 95) isLoading = false
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                loadingProgress = 100
                                BankWebViewConfig.injectResponsiveViewportAndCss(view)
                                if (BankWebViewConfig.isPaymentSuccessUrl(url)) {
                                    onVerifyStatus()
                                }
                            }

                            override fun onReceivedSslError(
                                view: WebView?,
                                handler: SslErrorHandler?,
                                error: SslError?,
                            ) {
                                handler?.cancel()
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val next = request?.url?.toString().orEmpty()
                                if (BankWebViewConfig.isPaymentSuccessUrl(next)) {
                                    onVerifyStatus()
                                    return true
                                }
                                return request?.url?.scheme != "https"
                            }
                        }
                        loadUrl(url)
                    }
                },
                update = { view ->
                    if (view.url != url && url.isNotBlank()) {
                        view.loadUrl(url)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        Button(
            onClick = onVerifyStatus,
            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.checkout_verify_status),
                color = CyberPalette.Obsidian,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
            )
        }

        if (hasSavedCards) {
            OutlinedButton(
                onClick = onSwitchToSavedCards,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.checkout_choose_saved_card),
                    color = CyberPalette.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
