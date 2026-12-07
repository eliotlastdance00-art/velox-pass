package tm.veloxpass.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberIcons
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.HudTelemetry

internal enum class TopRoute(val route: String, val icon: ImageVector, val labelRes: Int) {
    SCHEDULE("schedule", CyberIcons.Schedule, R.string.nav_schedule),
    SNIPER("sniper", CyberIcons.Tasks, R.string.nav_sniper),
    TICKETS("tickets", CyberIcons.Tickets, R.string.nav_tickets),
    VAULT("vault", CyberIcons.VaultMask, R.string.nav_vault),
}

@Composable
internal fun VeloxBottomNavBar(
    currentRoute: String?,
    hudTelemetry: HudTelemetry,
    onNavigate: (TopRoute) -> Unit,
) {
    val taskBadgeCount = hudTelemetry.activeTasks + hudTelemetry.lockedTasks
    Column {
        HorizontalDivider(color = CyberPalette.Hairline)
        NavigationBar(
            containerColor = CyberPalette.Obsidian,
            tonalElevation = 0.dp,
        ) {
            TopRoute.entries.forEach { dest ->
                NavigationBarItem(
                    selected = currentRoute == dest.route,
                    onClick = { onNavigate(dest) },
                    icon = {
                        if (dest == TopRoute.SNIPER && taskBadgeCount > 0) {
                            BadgedBox(
                                badge = {
                                    val badgeColor = if (hudTelemetry.lockedTasks > 0) {
                                        CyberPalette.Emerald
                                    } else {
                                        CyberPalette.Cyan
                                    }
                                    Badge(
                                        containerColor = badgeColor,
                                        contentColor = CyberPalette.Obsidian,
                                    ) {
                                        Text("$taskBadgeCount")
                                    }
                                },
                            ) {
                                Icon(dest.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                        } else {
                            Icon(dest.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    },
                    label = {
                        Text(
                            text = stringResource(dest.labelRes),
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = CyberPalette.TextPrimary,
                        selectedTextColor = CyberPalette.TextPrimary,
                        unselectedIconColor = CyberPalette.TextMuted,
                        unselectedTextColor = CyberPalette.TextMuted,
                        indicatorColor = CyberPalette.ElevatedSurface,
                    ),
                )
            }
        }
    }
}
