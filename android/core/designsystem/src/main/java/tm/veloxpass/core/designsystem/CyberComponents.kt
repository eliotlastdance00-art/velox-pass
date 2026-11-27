package tm.veloxpass.core.designsystem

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.model.AppLanguage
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
fun VeloxBrandHeader(
    railAlive: Boolean,
    airAlive: Boolean,
    rateCooldownSec: Long,
    currentLanguage: AppLanguage,
    ghostCloak: Boolean,
    onLanguageChange: (AppLanguage) -> Unit,
    onToggleGhostCloak: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var langMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(CyberPalette.Obsidian)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(CyberPalette.Cyan.copy(alpha = 0.15f))
                    .border(1.dp, CyberPalette.Cyan.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    CyberIcons.Bolt,
                    contentDescription = null,
                    tint = CyberPalette.Cyan,
                    modifier = Modifier.size(16.dp),
                )
            }
            Column {
                Text(
                    text = "V-PASS",
                    color = CyberPalette.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.2.sp,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SessionDot("RAIL", railAlive)
                    SessionDot("AIR", airAlive)
                    if (rateCooldownSec > 0L) {
                        Text(
                            text = "429 ${rateCooldownSec}s",
                            color = CyberPalette.Amber,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (ghostCloak) CyberPalette.Amber.copy(alpha = 0.16f) else CyberPalette.CardSurface,
                border = BorderStroke(
                    1.dp,
                    if (ghostCloak) CyberPalette.Amber else CyberPalette.Hairline,
                ),
                modifier = Modifier.clickable(onClick = onToggleGhostCloak),
            ) {
                Icon(
                    imageVector = if (ghostCloak) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "Ghost Cloak",
                    tint = if (ghostCloak) CyberPalette.Amber else CyberPalette.TextSecondary,
                    modifier = Modifier
                        .padding(6.dp)
                        .size(18.dp),
                )
            }

            Box {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = CyberPalette.CardSurface,
                    border = BorderStroke(1.dp, CyberPalette.Hairline),
                    modifier = Modifier.clickable { langMenuOpen = true },
                ) {
                    Text(
                        text = currentLanguage.tag.uppercase(),
                        color = CyberPalette.Cyan,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                DropdownMenu(
                    expanded = langMenuOpen,
                    onDismissRequest = { langMenuOpen = false },
                    containerColor = CyberPalette.CardSurface,
                ) {
                    AppLanguage.entries.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text(lang.label, color = CyberPalette.TextPrimary) },
                            onClick = {
                                langMenuOpen = false
                                onLanguageChange(lang)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SessionDot(label: String, active: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(if (active) CyberPalette.Emerald else CyberPalette.TextSecondary.copy(alpha = 0.45f)),
        )
        Text(
            text = label,
            color = if (active) CyberPalette.Emerald else CyberPalette.TextSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.Coral.copy(alpha = 0.12f),
        border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.55f)),
    ) {
        Text(
            text = message,
            color = CyberPalette.Coral,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
fun StepProgressHeader(
    currentStep: Int,
    stepLabels: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            stepLabels.forEachIndexed { idx, _ ->
                val doneOrActive = idx <= currentStep
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(
                            if (doneOrActive) CyberPalette.Cyan else CyberPalette.Hairline,
                        ),
                )
            }
        }
        if (currentStep in stepLabels.indices) {
            Text(
                text = "${currentStep + 1}/${stepLabels.size} · ${stepLabels[currentStep]}",
                color = CyberPalette.Cyan,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}
