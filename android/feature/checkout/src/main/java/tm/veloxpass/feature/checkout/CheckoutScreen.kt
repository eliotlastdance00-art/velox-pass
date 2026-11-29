package tm.veloxpass.feature.checkout

import android.net.Uri
import android.net.http.SslError
import android.annotation.SuppressLint
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        // Stitch Gateway Header Bar
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = CyberPalette.CardSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                        contentDescription = stringResource(R.string.sniper_back),
                        tint = CyberPalette.TextPrimary,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.checkout_bank_web_title),
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Emerald),
                        )
                    }
                    Text(
                        text = stringResource(R.string.checkout_in_app_gateway),
                        color = CyberPalette.Cyan,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                    )
                }
                state.remainingSecs?.let { secs ->
                    val timerColor = if (secs <= 60L) CyberPalette.Coral else CyberPalette.Amber
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = timerColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, timerColor.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Outlined.Timer, contentDescription = null, tint = timerColor, modifier = Modifier.size(13.dp))
                            Text(
                                text = formatCountdownMmSs(secs),
                                color = timerColor,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                if (state.fallbackUrl != null) {
                    Button(
                        onClick = viewModel::refreshPaymentStatus,
                        colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = CyberPalette.Obsidian, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.checkout_verify_short),
                            color = CyberPalette.Obsidian,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Trip & Price Summary Card
        CyberCard(borderColor = CyberPalette.Emerald.copy(alpha = 0.45f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "${hold.summary.serviceNumber} · ${hold.summary.origin} → ${hold.summary.destination}",
                        color = CyberPalette.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${hold.summary.departureAt} · ${hold.summary.unitLabel}",
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                CyberStatusChip(formatDirhamAsTmt(hold.totalDirham), CyberPalette.Emerald)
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
                // 6-box segmented OTP visual display
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(6) { idx ->
                        val ch = state.otpCode.getOrNull(idx)
                        val filled = ch != null
                        val active = idx == state.otpCode.length
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CyberPalette.Obsidian)
                                .border(
                                    width = if (active || filled) 1.5.dp else 1.dp,
                                    color = when {
                                        active -> CyberPalette.Cyan
                                        filled -> CyberPalette.Emerald
                                        else -> CyberPalette.Hairline
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = ch?.toString() ?: "•",
                                color = if (filled) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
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
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, tint = CyberPalette.Obsidian, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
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
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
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
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.cards.forEach { card ->
                            val selected = state.selectedCardId == card.id
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) CyberPalette.Cyan.copy(alpha = 0.1f) else CyberPalette.ElevatedSurface,
                                border = BorderStroke(1.dp, if (selected) CyberPalette.Cyan else CyberPalette.Hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.selectCard(card.id) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CyberPalette.Cyan.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Outlined.CreditCard, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(18.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = card.label.ifBlank { card.bank.name },
                                            color = CyberPalette.TextPrimary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = card.maskedPan(),
                                            color = CyberPalette.TextSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    RadioButton(
                                        selected = selected,
                                        onClick = { viewModel.selectCard(card.id) },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = CyberPalette.Cyan,
                                            unselectedColor = CyberPalette.TextSecondary,
                                        ),
                                    )
                                }
                            }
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
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = CyberPalette.Obsidian, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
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
                            shape = RoundedCornerShape(12.dp),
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
    val displayHost = remember(url) {
        runCatching { Uri.parse(url).host }.getOrNull().orEmpty().ifBlank { "bank-gateway" }
    }

    CyberCard(borderColor = CyberPalette.Cyan.copy(alpha = 0.6f)) {
        // HTTPS URL Bar with Lock + Reload + Fullscreen
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.Obsidian,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = CyberPalette.Emerald,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "https://$displayHost/...",
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(CyberPalette.Emerald.copy(alpha = 0.14f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "TLS",
                        color = CyberPalette.Emerald,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = { webViewRef?.reload() }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = onOpenFullScreen, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Outlined.OpenInFull, contentDescription = stringResource(R.string.btn_fullscreen), tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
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
