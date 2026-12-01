package tm.veloxpass.feature.vault

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.PermissionItemUi
import tm.veloxpass.core.designsystem.PermissionsChecklist
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.ReadinessStatus

@Composable
internal fun VaultReadinessCard(
    status: ReadinessStatus,
    onRefresh: () -> Unit,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var expanded by rememberSaveable { mutableStateOf(!status.allCoreReady) }

    fun triggerRefresh() {
        onRefresh()
        scope.launch {
            delay(250L)
            onRefresh()
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) triggerRefresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val statusColor by animateColorAsState(
        targetValue = when {
            status.allReady -> CyberPalette.Emerald
            status.allCoreReady -> CyberPalette.Cyan
            else -> CyberPalette.Amber
        },
        label = "readinessChipColor",
    )
    val items = rememberVaultReadinessItems(status = status, onTriggerRefresh = ::triggerRefresh)

    CyberCard(borderColor = CyberPalette.Hairline) {
        ReadinessHeaderRow(
            readyCount = status.grantedCount,
            statusColor = statusColor,
            expanded = expanded,
            onToggleExpand = { expanded = !expanded },
        )
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(color = CyberPalette.Hairline)
                PermissionsChecklist(
                    items = items,
                    optionalHeader = stringResource(R.string.vault_readiness_optional_hdr),
                    allowLabel = stringResource(R.string.vault_readiness_enable),
                    statusColor = statusColor,
                )
            }
        }
    }
}

@Composable
private fun rememberVaultReadinessItems(
    status: ReadinessStatus,
    onTriggerRefresh: () -> Unit,
): List<PermissionItemUi> {
    val ctx = LocalContext.current
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { onTriggerRefresh() }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val needSettings = !granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            PermissionStatusHelper.shouldOpenSettingsForPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
        if (needSettings) settingsLauncher.launch(PermissionStatusHelper.notificationSettingsIntent(ctx))
        else onTriggerRefresh()
    }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val needSettings = !granted &&
            PermissionStatusHelper.shouldOpenSettingsForPermission(ctx, Manifest.permission.RECEIVE_SMS)
        if (needSettings) settingsLauncher.launch(PermissionStatusHelper.appDetailsIntent(ctx))
        else onTriggerRefresh()
    }
    return buildReadinessItems(
        status = status,
        onGrantNotifications = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                settingsLauncher.launch(PermissionStatusHelper.notificationSettingsIntent(ctx))
            }
        },
        onGrantExactAlarms = { settingsLauncher.launch(PermissionStatusHelper.exactAlarmIntent(ctx)) },
        onGrantBattery = { settingsLauncher.launch(PermissionStatusHelper.batteryOptimizationIntent(ctx)) },
        onGrantSms = { smsLauncher.launch(Manifest.permission.RECEIVE_SMS) },
        onGrantNotifListener = { settingsLauncher.launch(PermissionStatusHelper.notificationListenerIntent()) },
    )
}

@Composable
private fun buildReadinessItems(
    status: ReadinessStatus,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantSms: () -> Unit,
    onGrantNotifListener: () -> Unit,
): List<PermissionItemUi> = listOf(
    PermissionItemUi(
        key = "notif",
        title = stringResource(R.string.vault_readiness_notif),
        icon = Icons.Outlined.Notifications,
        granted = status.notificationsGranted,
        onGrant = onGrantNotifications,
    ),
    PermissionItemUi(
        key = "exact",
        title = stringResource(R.string.vault_readiness_exact_alarm),
        icon = Icons.Outlined.Alarm,
        granted = status.exactAlarmsAllowed,
        onGrant = onGrantExactAlarms,
    ),
    PermissionItemUi(
        key = "battery",
        title = stringResource(R.string.vault_readiness_battery),
        icon = Icons.Outlined.BatterySaver,
        granted = status.batteryUnrestricted,
        onGrant = onGrantBattery,
    ),
    PermissionItemUi(
        key = "sms",
        title = stringResource(R.string.vault_readiness_sms),
        icon = Icons.Outlined.Sms,
        granted = status.receiveSmsGranted,
        optional = true,
        onGrant = onGrantSms,
    ),
    PermissionItemUi(
        key = "listener",
        title = stringResource(R.string.vault_readiness_notif_listener),
        icon = Icons.Outlined.MarkEmailRead,
        granted = status.notifListenerEnabled,
        optional = true,
        onGrant = onGrantNotifListener,
    ),
)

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
