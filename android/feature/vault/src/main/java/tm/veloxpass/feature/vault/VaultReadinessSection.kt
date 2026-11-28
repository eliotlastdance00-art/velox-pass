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
import androidx.compose.material3.FilterChip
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
                FilterChip(
                    selected = state.alarmPreset == preset,
                    onClick = { vm.setAlarmPreset(preset) },
                    label = { Text(preset.name.replace('_', ' ')) },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Play alarm on lock/purchase", color = CyberPalette.TextPrimary)
            Switch(checked = state.alarmSoundEnabled, onCheckedChange = vm::setAlarmSoundEnabled)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Vibrate on alert", color = CyberPalette.TextPrimary)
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
            Text("00:00 TMT Readiness", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                CyberStatusChip(
                    label = if (status.allCoreReady) "ARMED" else "CHECK",
                    color = if (status.allCoreReady) CyberPalette.Emerald else CyberPalette.Amber,
                )
                OutlinedButton(onClick = onRefresh) {
                    Text("↻", color = CyberPalette.Cyan)
                }
            }
        }
        ReadinessRow("Notifications", status.notificationsGranted, onGrantNotifications)
        ReadinessRow("Exact 00:00 Alarm", status.exactAlarmsAllowed, onGrantExactAlarms)
        ReadinessRow("Battery Unrestricted", status.batteryUnrestricted, onGrantBattery)
        ReadinessRow("SMS Auto-OTP (RECEIVE_SMS)", status.receiveSmsGranted, onGrantSms)
        ReadinessRow("Notification OTP Listener", status.notifListenerEnabled, onGrantNotifListener)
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
            CyberStatusChip("OK", CyberPalette.Emerald)
        } else {
            OutlinedButton(onClick = onFix) {
                Text("Enable", color = CyberPalette.Amber)
            }
        }
    }
}
