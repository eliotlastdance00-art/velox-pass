package tm.veloxpass.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class PermissionItemUi(
    val key: String,
    val title: String,
    val icon: ImageVector,
    val granted: Boolean,
    val optional: Boolean = false,
    val onGrant: () -> Unit,
)

@Composable
fun PermissionsChecklist(
    items: List<PermissionItemUi>,
    optionalHeader: String,
    allowLabel: String,
    statusColor: Color,
    modifier: Modifier = Modifier,
) {
    val grantedCount = items.count { it.granted }
    val progressTarget = if (items.isEmpty()) 0f else grantedCount.toFloat() / items.size.toFloat()
    val progress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(durationMillis = 280),
        label = "permProgress",
    )
    val barColor by animateColorAsState(
        targetValue = statusColor,
        animationSpec = tween(durationMillis = 280),
        label = "permBarColor",
    )
    val coreItems = items.filterNot { it.optional }
    val optionalItems = items.filter { it.optional }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(CyberPalette.Hairline),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(barColor),
            )
        }
        coreItems.forEach { item ->
            PermissionRowCard(item = item, allowLabel = allowLabel)
        }
        if (optionalItems.isNotEmpty()) {
            Text(
                text = optionalHeader,
                color = CyberPalette.TextMuted,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 2.dp),
            )
            optionalItems.forEach { item ->
                PermissionRowCard(item = item, allowLabel = allowLabel)
            }
        }
    }
}

@Composable
private fun PermissionRowCard(
    item: PermissionItemUi,
    allowLabel: String,
) {
    val bgColor by animateColorAsState(
        targetValue = if (item.granted) CyberPalette.Emerald.copy(alpha = 0.08f) else CyberPalette.ElevatedSurface,
        animationSpec = tween(durationMillis = 240),
        label = "permBg_${item.key}",
    )
    val borderColor by animateColorAsState(
        targetValue = if (item.granted) CyberPalette.Emerald.copy(alpha = 0.42f) else CyberPalette.Hairline,
        animationSpec = tween(durationMillis = 240),
        label = "permBorder_${item.key}",
    )
    val badgeBg by animateColorAsState(
        targetValue = if (item.granted) CyberPalette.Emerald.copy(alpha = 0.18f) else CyberPalette.CardSurface,
        animationSpec = tween(durationMillis = 240),
        label = "permIconBg_${item.key}",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            item.granted -> CyberPalette.Emerald
            item.optional -> CyberPalette.TextSecondary
            else -> CyberPalette.Amber
        },
        animationSpec = tween(durationMillis = 240),
        label = "permTint_${item.key}",
    )

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = !item.granted, onClick = item.onGrant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (item.granted) Icons.Outlined.Check else item.icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = item.title,
                color = if (item.granted) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (item.granted) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            PermissionTrailingBadge(
                granted = item.granted,
                optional = item.optional,
                allowLabel = allowLabel,
            )
        }
    }
}

@Composable
private fun PermissionTrailingBadge(
    granted: Boolean,
    optional: Boolean,
    allowLabel: String,
) {
    if (granted) {
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(CyberPalette.Emerald.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = CyberPalette.Emerald,
                modifier = Modifier.size(14.dp),
            )
        }
    } else {
        val pillTint = if (optional) CyberPalette.Cyan else CyberPalette.Amber
        Surface(
            shape = RoundedCornerShape(7.dp),
            color = pillTint.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, pillTint.copy(alpha = 0.38f)),
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = allowLabel,
                    color = pillTint,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = Icons.Outlined.ChevronRight,
                    contentDescription = null,
                    tint = pillTint,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
