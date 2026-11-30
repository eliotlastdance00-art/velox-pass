package tm.veloxpass.feature.vault

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.ReadinessStatus

@Composable
internal fun VaultReadinessCard(
    status: ReadinessStatus,
    onRefresh: () -> Unit,
) {
    val ctx = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { onRefresh() }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { onRefresh() }

    val readyCount = listOf(
        status.notificationsGranted,
        status.exactAlarmsAllowed,
        status.batteryUnrestricted,
        status.receiveSmsGranted,
        status.notifListenerEnabled,
    ).count { it }
    val statusColor = if (status.allCoreReady) CyberPalette.Emerald else CyberPalette.Amber

    CyberCard(borderColor = CyberPalette.Hairline) {
        ReadinessHeaderRow(
            readyCount = readyCount,
            statusColor = statusColor,
            expanded = expanded,
            onToggleExpand = { expanded = !expanded },
        )

        AnimatedVisibility(visible = expanded) {
            ReadinessExpandedBody(
                status = status,
                statusColor = statusColor,
                onGrantNotifications = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        PermissionStatusHelper.openAppDetailsSettings(ctx)
                    }
                },
                onGrantExactAlarms = { PermissionStatusHelper.openExactAlarmSettings(ctx) },
                onGrantBattery = { PermissionStatusHelper.openBatteryOptimizationSettings(ctx) },
                onGrantSms = { smsLauncher.launch(Manifest.permission.RECEIVE_SMS) },
                onGrantNotifListener = { PermissionStatusHelper.openNotificationListenerSettings(ctx) },
                onRefresh = onRefresh,
            )
        }
    }
}

@Composable
private fun ReadinessHeaderRow(
    readyCount: Int,
    statusColor: Color,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onToggleExpand)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.Bolt,
                contentDescription = null,
                tint = statusColor,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.vault_readiness_title),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CyberStatusChip(
                label = stringResource(R.string.vault_readiness_count_fmt, readyCount),
                color = statusColor,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                contentDescription = null,
                tint = CyberPalette.TextSecondary,
            )
        }
    }
}

@Composable
private fun ReadinessExpandedBody(
    status: ReadinessStatus,
    statusColor: Color,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantSms: () -> Unit,
    onGrantNotifListener: () -> Unit,
    onRefresh: () -> Unit,
) {
    val badgeRes = if (status.allCoreReady) R.string.vault_readiness_armed else R.string.vault_readiness_check
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalDivider(color = CyberPalette.Hairline)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CyberStatusChip(label = stringResource(badgeRes), color = statusColor)
            TacticalIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = stringResource(R.string.btn_refresh),
                onClick = onRefresh,
                tint = CyberPalette.TextSecondary,
            )
        }
        ReadinessRow(stringResource(R.string.vault_readiness_notif), status.notificationsGranted, onGrantNotifications)
        ReadinessRow(
            stringResource(R.string.vault_readiness_exact_alarm),
            status.exactAlarmsAllowed,
            onGrantExactAlarms,
        )
        ReadinessRow(stringResource(R.string.vault_readiness_battery), status.batteryUnrestricted, onGrantBattery)
        ReadinessRow(stringResource(R.string.vault_readiness_sms), status.receiveSmsGranted, onGrantSms)
        ReadinessRow(
            stringResource(R.string.vault_readiness_notif_listener),
            status.notifListenerEnabled,
            onGrantNotifListener,
        )
    }
}

@Composable
private fun ReadinessRow(
    label: String,
    ok: Boolean,
    onFix: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        if (ok) {
            CyberStatusChip(stringResource(R.string.btn_ok), CyberPalette.Emerald)
        } else {
            TacticalSecondaryButton(
                text = stringResource(R.string.vault_readiness_enable),
                onClick = onFix,
                modifier = Modifier.height(34.dp),
            )
        }
    }
}
