package tm.veloxpass.core.designsystem

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

enum class UiErrorKind {
    OFFLINE,
    AUTH,
    RATE_LIMITED,
    SERVICE,
}

data class UiErrorInfo(
    val kind: UiErrorKind,
    val title: String,
    val description: String,
)

fun isDeviceOnline(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            )
}

fun classifyUiMessage(context: Context, rawMessage: String?): UiErrorInfo {
    val raw = rawMessage.orEmpty()
    val lower = raw.lowercase()
    val isSessionTimeout = lower.contains("сесси") ||
        lower.contains("session timed out") ||
        lower.contains("3 min") ||
        lower.contains("3 minut") ||
        lower.contains("3 мин")

    val offline = !isDeviceOnline(context) ||
        lower.contains("error sending request") ||
        lower.contains("dns") ||
        lower.contains("failed to lookup") ||
        (!isSessionTimeout && (lower.contains("timed out") || lower.contains("timeout"))) ||
        lower.contains("connection refused") ||
        lower.contains("connection reset") ||
        lower.contains("network") ||
        lower.contains("unreachable") ||
        lower.contains("broken pipe") ||
        lower.contains("socket") ||
        lower.contains("eof")

    if (offline) {
        return UiErrorInfo(
            kind = UiErrorKind.OFFLINE,
            title = context.getString(R.string.err_offline_title),
            description = context.getString(R.string.err_offline_desc),
        )
    }

    val isRateLimit = lower.contains("too many attempts") ||
        lower.contains("rate limit") ||
        lower.contains("429") ||
        lower.contains("çäklendirildi") ||
        lower.contains("örän köp synanyşyk") ||
        lower.contains("слишком много")
    if (isRateLimit) {
        return UiErrorInfo(
            kind = UiErrorKind.RATE_LIMITED,
            title = context.getString(R.string.err_rate_limit_title),
            description = context.getString(R.string.err_rate_limit_desc),
        )
    }

    val isAuth = lower.contains("401") ||
        lower.contains("403") ||
        lower.contains("unauthorized") ||
        lower.contains("unauthenticated") ||
        lower.contains("session expired") ||
        lower.contains("sessiýa")
    if (isAuth) {
        return UiErrorInfo(
            kind = UiErrorKind.AUTH,
            title = context.getString(R.string.err_auth_title),
            description = context.getString(R.string.err_auth_desc),
        )
    }

    val sanitized = raw
        .replace(Regex("https?://\\S+", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\brailway(?:\\.gov\\.tm)?\\b", RegexOption.IGNORE_CASE), "")
        .trim()
        .takeIf {
            it.isNotBlank() &&
                !it.lowercase().contains("error sending request") &&
                !it.lowercase().contains("schedule fetch failed") &&
                !it.lowercase().contains("reqwest")
        }

    return UiErrorInfo(
        kind = UiErrorKind.SERVICE,
        title = context.getString(R.string.err_service_title),
        description = sanitized ?: context.getString(R.string.err_offline_desc),
    )
}

@Composable
fun OfflineErrorCard(
    error: UiErrorInfo,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val accent = if (error.kind == UiErrorKind.OFFLINE) CyberPalette.Coral else CyberPalette.Amber
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CyberPalette.CardSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (error.kind == UiErrorKind.RATE_LIMITED) {
                        Icons.Outlined.Speed
                    } else {
                        Icons.Outlined.CloudOff
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = error.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = CyberPalette.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = CyberPalette.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (onRetry != null) {
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberPalette.Cyan,
                        contentColor = CyberPalette.Obsidian,
                    ),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = ctx.getString(R.string.err_retry_btn),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
