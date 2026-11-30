package tm.veloxpass.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Schedule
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.model.AppLanguage

@Composable
fun VeloxBrandHeader(
    railAlive: Boolean,
    airAlive: Boolean,
    telemetry: HudTelemetry,
    hudOpen: Boolean,
    hudLabels: HudLabels,
    currentLanguage: AppLanguage,
    ghostCloak: Boolean,
    authOfflineLabel: String,
    onToggleHud: () -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onAuthBadgeClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var langMenuOpen by remember { mutableStateOf(false) }
    val authed = railAlive || airAlive
    val pillColor = if (authed) CyberPalette.Emerald else CyberPalette.Coral
    val statusPillText = if (authed) {
        telemetry.latencyMs?.let { "$it ms" } ?: "— ms"
    } else {
        authOfflineLabel
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(CyberPalette.Obsidian)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VeloxMaskBrandTitle(
            telemetry = telemetry,
            ghostCloak = ghostCloak,
            hudOpen = hudOpen,
            labels = hudLabels,
            onToggleHud = onToggleHud,
            modifier = Modifier.weight(1f),
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(CyberPalette.CardSurface)
                        .border(0.85.dp, CyberPalette.Hairline, RoundedCornerShape(8.dp))
                        .clickable { langMenuOpen = true }
                        .padding(start = 8.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = currentLanguage.tag.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = CyberPalette.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Icon(
                        imageVector = Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                DropdownMenu(
                    expanded = langMenuOpen,
                    onDismissRequest = { langMenuOpen = false },
                    containerColor = CyberPalette.CardSurface,
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val selected = lang == currentLanguage
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = lang.label,
                                    color = if (selected) CyberPalette.Cyan else CyberPalette.TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            trailingIcon = if (selected) {
                                {
                                    Icon(
                                        Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = CyberPalette.Cyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else null,
                            onClick = {
                                langMenuOpen = false
                                onLanguageChange(lang)
                            },
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .border(0.85.dp, CyberPalette.Hairline, RoundedCornerShape(8.dp))
                    .clickable(enabled = !authed, onClick = onAuthBadgeClick)
                    .padding(
                        start = 8.dp,
                        end = if (!authed) 5.dp else 9.dp,
                        top = 5.dp,
                        bottom = 5.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(pillColor),
                )
                Text(
                    text = statusPillText,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = if (authed) FontFamily.Monospace else FontFamily.Default,
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
                if (!authed) {
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = CyberPalette.TextSecondary,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ServerClockPill(
    serverNowMs: Long,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                tint = CyberPalette.TextSecondary,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = formatServerClockHms(serverNowMs),
                color = CyberPalette.TextPrimary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
