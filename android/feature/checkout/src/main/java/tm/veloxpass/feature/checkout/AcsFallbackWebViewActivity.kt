package tm.veloxpass.feature.checkout

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.VeloxPassTheme
import tm.veloxpass.core.security.TicketAlarmPlayer

class AcsFallbackWebViewActivity : AppCompatActivity() {

    private var webViewRef: WebView? = null
    private var pageProgress by mutableIntStateOf(10)
    private var isLoading by mutableStateOf(true)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        TicketAlarmPlayer.stopAlarm(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val rawUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        val safeUrl = resolveSafeHttpsUrl(rawUrl)

        setContent {
            VeloxPassTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(CyberPalette.Obsidian)
                        .systemBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(CyberPalette.CardSurface)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Bank 3D-Secure",
                            color = CyberPalette.TextPrimary,
                            fontWeight = FontWeight.Bold,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { webViewRef?.reload() }) {
                                Text("↻", color = CyberPalette.Cyan)
                            }
                            Button(
                                onClick = {
                                    setResult(Activity.RESULT_OK)
                                    finish()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                            ) {
                                Text("Done", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    if (isLoading && pageProgress < 100) {
                        LinearProgressIndicator(
                            progress = { (pageProgress / 100f).coerceIn(0.08f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                            color = CyberPalette.Cyan,
                        )
                    }

                    if (safeUrl == null) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("Invalid or insecure bank URL", color = CyberPalette.Coral)
                        }
                    } else {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    webViewRef = this
                                    val cm = CookieManager.getInstance()
                                    cm.setAcceptCookie(true)
                                    cm.setAcceptThirdPartyCookies(this, true)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    @Suppress("DEPRECATION")
                                    settings.saveFormData = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    settings.setSupportZoom(true)
                                    settings.builtInZoomControls = true
                                    settings.displayZoomControls = false

                                    webChromeClient = object : WebChromeClient() {
                                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                            pageProgress = newProgress
                                            if (newProgress >= 95) isLoading = false
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView?, url: String?) {
                                            isLoading = false
                                            pageProgress = 100
                                            if (isPaymentSuccessUrl(url)) {
                                                setResult(Activity.RESULT_OK)
                                                finish()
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
                                            val uri = request?.url ?: return true
                                            if (isPaymentSuccessUrl(uri.toString())) {
                                                setResult(Activity.RESULT_OK)
                                                finish()
                                                return true
                                            }
                                            return uri.scheme != "https"
                                        }
                                    }
                                    loadUrl(safeUrl)
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        runCatching {
            webViewRef?.apply {
                stopLoading()
                clearHistory()
                clearFormData()
                clearCache(true)
                destroy()
            }
            webViewRef = null
            CookieManager.getInstance().removeSessionCookies(null)
        }
        super.onDestroy()
    }

    private fun resolveSafeHttpsUrl(raw: String): String? {
        if (raw.isBlank()) return null
        val full = if (raw.startsWith("/")) "https://railway.gov.tm$raw" else raw
        val uri = runCatching { Uri.parse(full) }.getOrNull() ?: return null
        return if (uri.scheme == "https") full else null
    }

    private fun isPaymentSuccessUrl(url: String?): Boolean {
        val lower = url?.lowercase().orEmpty()
        if (lower.isBlank()) return false
        return (lower.contains("railway.gov.tm") &&
            (lower.contains("/me/tickets") || lower.contains("/booking/success"))) ||
            lower.contains("payment_status=success") ||
            lower.contains("status=paid")
    }

    companion object {
        private const val EXTRA_URL = "extra_payment_url"

        fun createIntent(context: Context, url: String): Intent =
            Intent(context, AcsFallbackWebViewActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
            }
    }
}
