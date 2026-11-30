package tm.veloxpass.feature.checkout

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView

internal object BankWebViewConfig {

    fun resolveSafeHttpsUrl(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null
        val full = if (trimmed.startsWith("/")) "https://railway.gov.tm$trimmed" else trimmed
        val uri = runCatching { Uri.parse(full) }.getOrNull() ?: return null
        return if (uri.scheme.equals("https", ignoreCase = true)) full else null
    }

    fun isPaymentSuccessUrl(url: String?): Boolean {
        val lower = url?.lowercase().orEmpty()
        if (lower.isBlank()) return false
        return isRailSuccessUrl(lower) ||
            isAirSuccessUrl(lower) ||
            isMpiSuccessUrl(lower) ||
            lower.contains("payment_status=success") ||
            lower.contains("status=paid")
    }

    private fun isRailSuccessUrl(lower: String): Boolean =
        lower.contains("railway.gov.tm") &&
            (lower.contains("/me/tickets") || lower.contains("/booking/success"))

    private fun isAirSuccessUrl(lower: String): Boolean =
        lower.contains("turkmenistanairlines.tm") &&
            (
                lower.contains("/tickets") ||
                    lower.contains("/order/success") ||
                    lower.contains("/payment/success")
                )

    private fun isMpiSuccessUrl(lower: String): Boolean =
        lower.contains("/finish") ||
            (lower.contains("mpi.gov.tm") && lower.contains("result=success"))

    @SuppressLint("SetJavaScriptEnabled")
    fun configureResponsiveWebView(webView: WebView) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            saveFormData = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            layoutAlgorithm = WebSettings.LayoutAlgorithm.TEXT_AUTOSIZING
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        webView.isHorizontalScrollBarEnabled = false
        webView.setInitialScale(1)
    }

    fun injectResponsiveViewportAndCss(webView: WebView?) {
        webView ?: return
        val js = """
            (function() {
                try {
                    var head = document.head || document.getElementsByTagName('head')[0];
                    if (head) {
                        var meta = document.querySelector('meta[name="viewport"]');
                        if (!meta) {
                            meta = document.createElement('meta');
                            meta.name = 'viewport';
                            head.appendChild(meta);
                        }
                        meta.content = 'width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes';
                        if (!document.getElementById('velox-fit-css')) {
                            var style = document.createElement('style');
                            style.id = 'velox-fit-css';
                            style.textContent = [
                                'html, body { max-width: 100vw !important; overflow-x: hidden !important; box-sizing: border-box !important; }',
                                'body { margin: 0 auto !important; padding: 8px !important; }',
                                'table, form, div, section, main, header, footer, input, select, button { max-width: 100% !important; box-sizing: border-box !important; }',
                                'table { width: 100% !important; table-layout: auto !important; }',
                                'img { max-width: 100% !important; height: auto !important; }'
                            ].join(' ');
                            head.appendChild(style);
                        }
                    }
                } catch (e) {}
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }
}
