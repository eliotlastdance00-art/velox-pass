package tm.veloxpass.feature.auth

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.http.SslError
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tm.veloxpass.core.designsystem.VeloxPassTheme
import tm.veloxpass.core.model.AppLanguage

enum class AirPortalMode {
    REGISTER,
    LOGIN_OR_RESET,
}

class AirPortalActivity : ComponentActivity() {

    private var webViewRef: WebView? = null
    private var pageProgress by mutableIntStateOf(10)
    private var isLoading by mutableStateOf(true)
    private var activeMode by mutableStateOf(AirPortalMode.REGISTER)
    private var langSegment: String = "tm"

    @Volatile
    private var capturedToken: String? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        langSegment = intent.getStringExtra(EXTRA_LANG_SEG)?.takeIf { it in setOf("tm", "ru", "en") } ?: "tm"
        activeMode = runCatching {
            AirPortalMode.valueOf(intent.getStringExtra(EXTRA_PORTAL_MODE).orEmpty())
        }.getOrDefault(AirPortalMode.REGISTER)

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    val wv = webViewRef
                    if (wv != null && wv.canGoBack()) wv.goBack() else finishWithResult()
                }
            },
        )

        setContent {
            VeloxPassTheme {
                AirPortalContent(
                    activeMode = activeMode,
                    isLoading = isLoading,
                    pageProgress = pageProgress,
                    onBack = {
                        val wv = webViewRef
                        if (wv != null && wv.canGoBack()) wv.goBack() else finishWithResult()
                    },
                    onReload = { webViewRef?.reload() },
                    onSwitchMode = { nextMode ->
                        activeMode = nextMode
                        webViewRef?.loadUrl(portalUrl(langSegment, nextMode))
                    },
                    onDone = { probeTokenAndFinish() },
                    onCreateWebView = { ctx -> createPortalWebView(ctx) },
                )
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPortalWebView(ctx: Context): WebView = WebView(ctx).apply {
        webViewRef = this
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        CookieManager.getInstance().setAcceptCookie(true)
        addJavascriptInterface(PortalJsBridge(), JS_BRIDGE_NAME)
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                pageProgress = newProgress.coerceIn(5, 100)
                isLoading = newProgress < 100
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?,
            ): Boolean = !isAllowedPortalUrl(request?.url)

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isLoading = false
                view?.evaluateJavascript(PORTAL_TOKEN_PROBE_JS, null)
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?,
            ) {
                handler?.cancel()
            }
        }
        loadUrl(portalUrl(langSegment, activeMode))
    }

    private fun probeTokenAndFinish() {
        val wv = webViewRef ?: return finishWithResult()
        wv.evaluateJavascript(PORTAL_TOKEN_PROBE_JS) { raw ->
            val clean = raw?.trim()?.trim('"')
            if (!clean.isNullOrBlank() && clean != "null" && clean.length >= 16) {
                capturedToken = clean
            }
            finishWithResult()
        }
    }

    private fun finishWithResult() {
        val tok = capturedToken?.trim().orEmpty()
        if (tok.isNotEmpty()) {
            setResult(Activity.RESULT_OK, Intent().putExtra(EXTRA_CAPTURED_TOKEN, tok))
        } else {
            setResult(Activity.RESULT_CANCELED)
        }
        finish()
    }

    override fun onDestroy() {
        webViewRef?.apply {
            stopLoading()
            removeJavascriptInterface(JS_BRIDGE_NAME)
            destroy()
        }
        webViewRef = null
        super.onDestroy()
    }

    private inner class PortalJsBridge {
        @JavascriptInterface
        fun onTokenCaptured(token: String?) {
            val clean = token?.trim().orEmpty()
            if (clean.length >= 16) capturedToken = clean
        }
    }

    companion object {
        private const val EXTRA_LANG_SEG = "extra_lang_seg"
        private const val EXTRA_PORTAL_MODE = "extra_portal_mode"
        const val EXTRA_CAPTURED_TOKEN = "extra_captured_token"
        private const val JS_BRIDGE_NAME = "VeloxAirPortalBridge"
        private const val PORTAL_HOST = "turkmenistanairlines.tm"

        fun createIntent(
            context: Context,
            language: AppLanguage,
            mode: AirPortalMode,
        ): Intent {
            val langSeg = when (language) {
                AppLanguage.TK -> "tm"
                AppLanguage.RU -> "ru"
                AppLanguage.EN -> "en"
            }
            return Intent(context, AirPortalActivity::class.java)
                .putExtra(EXTRA_LANG_SEG, langSeg)
                .putExtra(EXTRA_PORTAL_MODE, mode.name)
        }

        private fun portalUrl(langSeg: String, mode: AirPortalMode): String {
            val path = when (mode) {
                AirPortalMode.REGISTER -> "auth/register"
                AirPortalMode.LOGIN_OR_RESET -> "auth/login"
            }
            return "https://$PORTAL_HOST/$langSeg/$path"
        }

        private fun isAllowedPortalUrl(uri: Uri?): Boolean {
            if (uri == null || !uri.scheme.equals("https", ignoreCase = true)) return false
            val host = uri.host?.lowercase() ?: return false
            return host == PORTAL_HOST || host.endsWith(".$PORTAL_HOST")
        }

        private const val PORTAL_TOKEN_PROBE_JS = """
            (function() {
              try {
                function tryExtractJson(raw) {
                  try {
                    var j = JSON.parse(raw);
                    var d = j && j.data;
                    var t = (j && (j.token || j.access_token || j.customer_token))
                      || (d && (d.token || d.access_token || d.customer_token)) || '';
                    if (typeof t === 'string' && t.length >= 16 && window.VeloxAirPortalBridge) {
                      window.VeloxAirPortalBridge.onTokenCaptured(t);
                    }
                  } catch (e) {}
                }
                if (!window.__veloxHooked) {
                  window.__veloxHooked = true;
                  var origFetch = window.fetch;
                  if (origFetch) {
                    window.fetch = function() {
                      return origFetch.apply(this, arguments).then(function(resp) {
                        try {
                          var url = (resp && resp.url) || '';
                          if (url.indexOf('/auth/') !== -1 || url.indexOf('/customers/') !== -1) {
                            resp.clone().text().then(tryExtractJson).catch(function(){});
                          }
                        } catch (e) {}
                        return resp;
                      });
                    };
                  }
                  var origOpen = XMLHttpRequest.prototype.open;
                  var origSend = XMLHttpRequest.prototype.send;
                  XMLHttpRequest.prototype.open = function(m, url) {
                    this.__veloxUrl = url || '';
                    return origOpen.apply(this, arguments);
                  };
                  XMLHttpRequest.prototype.send = function() {
                    this.addEventListener('load', function() {
                      try {
                        var u = this.__veloxUrl || '';
                        if ((u.indexOf('/auth/') !== -1 || u.indexOf('/customers/') !== -1) && this.responseText) {
                          tryExtractJson(this.responseText);
                        }
                      } catch (e) {}
                    });
                    return origSend.apply(this, arguments);
                  };
                }
                var keys = ['customer_token', 'token', 'access_token', 'auth_token', 'jwt', 'auth._token.local'];
                for (var i = 0; i < keys.length; i++) {
                  var v = localStorage.getItem(keys[i]) || sessionStorage.getItem(keys[i]);
                  if (v && v.length >= 16) {
                    var clean = v.replace(/^Bearer\s+/i, '').replace(/^"|"$/g, '');
                    if (clean.length >= 16) {
                      if (window.VeloxAirPortalBridge) window.VeloxAirPortalBridge.onTokenCaptured(clean);
                      return clean;
                    }
                  }
                }
              } catch (e) {}
              return null;
            })();
        """
    }
}
