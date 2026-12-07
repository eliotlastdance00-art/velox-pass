package tm.veloxpass.feature.auth

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.PermissionItemUi
import tm.veloxpass.core.designsystem.PermissionsChecklist
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.ReadinessStatus

@Composable
fun PermissionsOnboardingDialog(
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(PermissionStatusHelper.evaluate(ctx)) }

    fun refreshNow() {
        status = PermissionStatusHelper.evaluate(ctx)
        scope.launch {
            delay(250L)
            status = PermissionStatusHelper.evaluate(ctx)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshNow()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val items = rememberDialogPermissionItems(status = status, onRefresh = ::refreshNow)
    val statusColor by animateColorAsState(
        targetValue = when {
            status.allReady -> CyberPalette.Emerald
            status.allCoreReady -> CyberPalette.Cyan
            else -> CyberPalette.Amber
        },
        label = "dialogPermColor",
    )

    val hostContext = LocalContext.current
    val hostConfig = LocalConfiguration.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        CompositionLocalProvider(
            LocalContext provides hostContext,
            LocalConfiguration provides hostConfig,
        ) {
            PermissionsDialogBody(
                status = status,
                statusColor = statusColor,
                items = items,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun rememberDialogPermissionItems(
    status: ReadinessStatus,
    onRefresh: () -> Unit,
): List<PermissionItemUi> {
    val ctx = LocalContext.current
    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { onRefresh() }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val needSettings = !granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            PermissionStatusHelper.shouldOpenSettingsForPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
        if (needSettings) settingsLauncher.launch(PermissionStatusHelper.notificationSettingsIntent(ctx))
        else onRefresh()
    }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val needSettings = !granted &&
            PermissionStatusHelper.shouldOpenSettingsForPermission(ctx, Manifest.permission.RECEIVE_SMS)
        if (needSettings) settingsLauncher.launch(PermissionStatusHelper.appDetailsIntent(ctx))
        else onRefresh()
    }
    return buildDialogPermissionItems(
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
private fun PermissionsDialogBody(
    status: ReadinessStatus,
    statusColor: Color,
    items: List<PermissionItemUi>,
    onDismiss: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PermissionsDialogHeader(readyCount = status.grantedCount, statusColor = statusColor)
            PermissionsChecklist(
                items = items,
                optionalHeader = stringResource(R.string.vault_readiness_optional_hdr),
                allowLabel = stringResource(R.string.vault_readiness_enable),
                statusColor = statusColor,
            )
            if (status.allCoreReady) {
                TacticalPrimaryButton(
                    text = stringResource(R.string.perm_onboarding_done),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                TacticalSecondaryButton(
                    text = stringResource(R.string.perm_onboarding_later),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun PermissionsDialogHeader(
    readyCount: Int,
    statusColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(34.dp).clip(CircleShape).background(statusColor.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Bolt,
                    contentDescription = null,
                    tint = statusColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column {
                Text(
                    text = stringResource(R.string.perm_onboarding_title),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = stringResource(R.string.perm_onboarding_desc),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
        CyberStatusChip(
            label = stringResource(R.string.vault_readiness_count_fmt, readyCount),
            color = statusColor,
        )
    }
}

@Composable
private fun buildDialogPermissionItems(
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
