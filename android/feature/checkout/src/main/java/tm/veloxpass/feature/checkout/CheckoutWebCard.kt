package tm.veloxpass.feature.checkout

import android.annotation.SuppressLint
import android.net.Uri
import android.net.http.SslError
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun InAppThreeDsWebCard(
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
