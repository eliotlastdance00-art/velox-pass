package tm.veloxpass.feature.vault

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.security.PermissionStatusHelper
import tm.veloxpass.core.security.ReadinessStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun VaultReadinessAndAlarmCards(
    state: VaultUiState,
    vm: VaultViewModel,
) {
    val ctx = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.refreshReadiness() }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.refreshReadiness() }

    ReadinessCard(
        status = state.readiness,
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
        onRefresh = vm::refreshReadiness,
    )

    CyberCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.vault_alert_sound), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = vm::testAlarm) {
                Text(stringResource(R.string.vault_test_siren), color = CyberPalette.Emerald)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AlarmSoundPreset.entries.forEach { preset ->
                val labelRes = when (preset) {
                    AlarmSoundPreset.CYBER_PULSE -> R.string.vault_alarm_cyber_pulse
                    AlarmSoundPreset.SOFT_CHIME -> R.string.vault_alarm_chime
                    AlarmSoundPreset.RAIL_BELL -> R.string.vault_alarm_rail_bell
                    AlarmSoundPreset.LOUD_SIREN -> R.string.vault_alarm_siren
                }
                FilterChip(
                    selected = state.alarmPreset == preset,
                    onClick = { vm.setAlarmPreset(preset) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.vault_alarm_on_lock), color = CyberPalette.TextPrimary)
            Switch(checked = state.alarmSoundEnabled, onCheckedChange = vm::setAlarmSoundEnabled)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.vault_alarm_vibrate), color = CyberPalette.TextPrimary)
            Switch(checked = state.alarmVibrateEnabled, onCheckedChange = vm::setAlarmVibrateEnabled)
        }
    }
}

@Composable
private fun ReadinessCard(
    status: ReadinessStatus,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantSms: () -> Unit,
    onGrantNotifListener: () -> Unit,
    onRefresh: () -> Unit,
) {
    CyberCard(
        borderColor = if (status.allCoreReady) CyberPalette.Emerald.copy(alpha = 0.5f) else CyberPalette.Amber.copy(alpha = 0.6f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.vault_readiness_title), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CyberStatusChip(
                    label = stringResource(if (status.allCoreReady) R.string.vault_readiness_armed else R.string.vault_readiness_check),
                    color = if (status.allCoreReady) CyberPalette.Emerald else CyberPalette.Amber,
                )
                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = stringResource(R.string.btn_refresh),
                        tint = CyberPalette.Cyan,
                    )
                }
            }
        }
        ReadinessRow(stringResource(R.string.vault_readiness_notif), status.notificationsGranted, onGrantNotifications)
        ReadinessRow(stringResource(R.string.vault_readiness_exact_alarm), status.exactAlarmsAllowed, onGrantExactAlarms)
        ReadinessRow(stringResource(R.string.vault_readiness_battery), status.batteryUnrestricted, onGrantBattery)
        ReadinessRow(stringResource(R.string.vault_readiness_sms), status.receiveSmsGranted, onGrantSms)
        ReadinessRow(stringResource(R.string.vault_readiness_notif_listener), status.notifListenerEnabled, onGrantNotifListener)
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
            modifier = Modifier.weight(1f),
        )
        if (ok) {
            CyberStatusChip(stringResource(R.string.btn_ok), CyberPalette.Emerald)
        } else {
            OutlinedButton(onClick = onFix) {
                Text(stringResource(R.string.vault_readiness_enable), color = CyberPalette.Amber)
            }
        }
    }
}
