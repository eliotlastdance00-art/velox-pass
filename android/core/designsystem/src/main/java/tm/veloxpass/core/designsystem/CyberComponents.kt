package tm.veloxpass.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.model.TransportVertical

@Composable
fun CyberCard(
    modifier: Modifier = Modifier,
    borderColor: Color = CyberPalette.Hairline,
    containerColor: Color = CyberPalette.CardSurface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

@Composable
fun CyberStatusChip(
    label: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
    ) {
        Text(
            text = label,
            color = color,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun TransportModeSwitcher(
    selected: TransportVertical,
    railLabel: String,
    airLabel: String,
    onSelect: (TransportVertical) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CyberPalette.ElevatedSurface)
            .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ModeSegment(
            selected = selected == TransportVertical.RAIL,
            label = railLabel,
            icon = CyberIcons.Rail,
            accent = CyberPalette.Cyan,
            onClick = { onSelect(TransportVertical.RAIL) },
            modifier = Modifier.weight(1f),
        )
        ModeSegment(
            selected = selected == TransportVertical.AIR,
            label = airLabel,
            icon = CyberIcons.Air,
            accent = CyberPalette.SkyAccent,
            onClick = { onSelect(TransportVertical.AIR) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ModeSegment(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) accent.copy(alpha = 0.16f) else Color.Transparent
    val border = if (selected) accent.copy(alpha = 0.65f) else Color.Transparent
    val contentColor = if (selected) accent else CyberPalette.TextSecondary

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun SecureScreenEffect(alwaysSecure: Boolean = false) {
    val ghostCloak = LocalGhostCloak.current
    val enabled = alwaysSecure || ghostCloak
    val ctx = LocalContext.current
    DisposableEffect(ctx, enabled) {
        val activity = ctx.findActivity()
        if (enabled && activity != null) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (enabled && activity != null) {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val resolved = formatErrorBannerText(ctx, message)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.Coral.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.55f)),
    ) {
        Text(
            text = resolved,
            color = CyberPalette.Coral,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
object FutureOrTodaySelectableDates : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean =
        isDateTodayOrFutureAshgabat(utcTimeMillis)
}

@Composable
fun StepProgressHeader(
    currentStep: Int,
    stepLabels: List<String>,
    onStepClick: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            stepLabels.forEachIndexed { idx, label ->
                val active = idx == currentStep
                val passed = idx < currentStep
                val accent = when {
                    active -> CyberPalette.Cyan
                    passed -> CyberPalette.Emerald
                    else -> CyberPalette.TextSecondary
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (onStepClick != null && idx <= currentStep) {
                                Modifier.clickable { onStepClick(idx) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                when {
                                    active -> CyberPalette.Cyan
                                    passed -> CyberPalette.Emerald
                                    else -> CyberPalette.Hairline
                                },
                            ),
                    )
                    Text(
                        text = "${idx + 1}. $label",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
