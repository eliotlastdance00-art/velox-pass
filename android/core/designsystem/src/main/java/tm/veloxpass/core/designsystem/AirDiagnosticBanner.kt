package tm.veloxpass.core.designsystem

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

@Composable
fun AirDiagnosticBanner(
    diagnostic: String?,
    modifier: Modifier = Modifier,
) {
    val clean = diagnostic?.trim().orEmpty()
    if (clean.isEmpty()) return
    val ctx = LocalContext.current
    val copiedMsg = stringResource(R.string.auth_air_diag_copied)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable { copyDiagnosticText(ctx, clean, copiedMsg) },
        color = CyberPalette.Obsidian.copy(alpha = 0.72f),
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        shape = RoundedCornerShape(10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.auth_air_diag_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = CyberPalette.TextSecondary,
                )
                Text(
                    text = clean,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = CyberPalette.Amber,
                )
            }
            Icon(
                imageVector = Icons.Outlined.ContentCopy,
                contentDescription = copiedMsg,
                tint = CyberPalette.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

private fun copyDiagnosticText(ctx: Context, text: String, copiedToast: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("velox_air_diag", text))
    Toast.makeText(ctx, copiedToast, Toast.LENGTH_SHORT).show()
}
