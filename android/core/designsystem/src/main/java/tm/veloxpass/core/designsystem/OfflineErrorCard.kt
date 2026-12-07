package tm.veloxpass.core.designsystem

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
import androidx.compose.ui.graphics.Color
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

@Composable
fun OfflineErrorCard(
    error: UiErrorInfo,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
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
            OfflineErrorBadge(kind = error.kind, accent = accent)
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
            onRetry?.let { retry -> OfflineErrorRetryButton(onRetry = retry) }
        }
    }
}

@Composable
private fun OfflineErrorBadge(kind: UiErrorKind, accent: Color) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.14f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = if (kind == UiErrorKind.RATE_LIMITED) {
                Icons.Outlined.Speed
            } else {
                Icons.Outlined.CloudOff
            },
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun OfflineErrorRetryButton(onRetry: () -> Unit) {
    val ctx = LocalContext.current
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
