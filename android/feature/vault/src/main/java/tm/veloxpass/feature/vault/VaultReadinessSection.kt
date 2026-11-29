package tm.veloxpass.feature.vault

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
    var readinessExpanded by rememberSaveable { mutableStateOf(false) }
    var securityExpanded by rememberSaveable { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.refreshReadiness() }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.refreshReadiness() }
    val audioPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            vm.setCustomAlarmSound(uri)
        }
    }

    ReadinessAccordionCard(
        status = state.readiness,
        expanded = readinessExpanded,
        onToggleExpand = { readinessExpanded = !readinessExpanded },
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

    val currentPresetLabel = when (state.alarmPreset) {
        AlarmSoundPreset.CYBER_PULSE -> stringResource(R.string.vault_alarm_cyber_pulse)
        AlarmSoundPreset.CHIME -> stringResource(R.string.vault_alarm_chime)
        AlarmSoundPreset.RAIL_BELL -> stringResource(R.string.vault_alarm_rail_bell)
        AlarmSoundPreset.SIREN -> stringResource(R.string.vault_alarm_siren)
        AlarmSoundPreset.CUSTOM -> state.customAlarmLabel.ifBlank {
            stringResource(R.string.vault_alarm_custom_selected)
        }
    }

    CyberCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { securityExpanded = !securityExpanded }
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
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = CyberPalette.Cyan,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.vault_security_alerts_title),
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CyberStatusChip(currentPresetLabel, CyberPalette.Cyan)
                Icon(
                    imageVector = if (securityExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                    contentDescription = null,
                    tint = CyberPalette.TextSecondary,
                )
            }
        }

        AnimatedVisibility(visible = securityExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HorizontalDivider(color = CyberPalette.Hairline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.vault_auto_otp),
                        color = CyberPalette.TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Switch(
                        checked = state.autoOtpEnabled,
                        onCheckedChange = { enabled ->
                            vm.setAutoOtp(enabled)
                            if (enabled) smsLauncher.launch(Manifest.permission.RECEIVE_SMS)
                        },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.vault_biometric_lock),
                        color = CyberPalette.TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Switch(checked = state.biometricEnabled, onCheckedChange = vm::setBiometric)
                }

                HorizontalDivider(color = CyberPalette.Hairline)

                Text(
                    text = stringResource(R.string.vault_alarm_sounds_hdr),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                )

                val presets = listOf(
                    Triple(
                        AlarmSoundPreset.CYBER_PULSE,
                        stringResource(R.string.vault_alarm_cyber_pulse),
                        stringResource(R.string.vault_alarm_cyber_sub),
                    ),
                    Triple(
                        AlarmSoundPreset.CHIME,
                        stringResource(R.string.vault_alarm_chime),
                        stringResource(R.string.vault_alarm_chime_sub),
                    ),
                    Triple(
                        AlarmSoundPreset.RAIL_BELL,
                        stringResource(R.string.vault_alarm_rail_bell),
                        stringResource(R.string.vault_alarm_rail_sub),
                    ),
                    Triple(
                        AlarmSoundPreset.SIREN,
                        stringResource(R.string.vault_alarm_siren),
                        stringResource(R.string.vault_alarm_siren_sub),
                    ),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { (preset, label, sub) ->
                                val selected = state.alarmPreset == preset
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) CyberPalette.Cyan.copy(alpha = 0.12f) else CyberPalette.ElevatedSurface,
                                    border = BorderStroke(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) CyberPalette.Cyan else CyberPalette.Hairline,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { vm.setAlarmPreset(preset) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (selected) CyberPalette.Cyan else CyberPalette.CardSurface,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.PlayArrow,
                                                contentDescription = null,
                                                tint = if (selected) CyberPalette.Obsidian else CyberPalette.TextSecondary,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = label,
                                                color = if (selected) CyberPalette.Cyan else CyberPalette.TextPrimary,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = sub,
                                                color = CyberPalette.TextSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (!state.customAlarmUri.isNullOrBlank()) {
                    val customSelected = state.alarmPreset == AlarmSoundPreset.CUSTOM
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (customSelected) CyberPalette.Cyan.copy(alpha = 0.14f) else CyberPalette.ElevatedSurface,
                        border = BorderStroke(1.dp, if (customSelected) CyberPalette.Cyan else CyberPalette.Hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.setAlarmPreset(AlarmSoundPreset.CUSTOM) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.AudioFile,
                                contentDescription = null,
                                tint = CyberPalette.Cyan,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = state.customAlarmLabel.ifBlank { stringResource(R.string.vault_alarm_custom_selected) },
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = { audioPickerLauncher.launch(arrayOf("audio/*")) },
                    border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AudioFile,
                        contentDescription = null,
                        tint = CyberPalette.Cyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.vault_alarm_pick_custom),
                        color = CyberPalette.Cyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.vault_alarm_on_lock),
                        color = CyberPalette.TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Switch(checked = state.alarmSoundEnabled, onCheckedChange = vm::setAlarmSoundEnabled)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.vault_alarm_vibrate),
                        color = CyberPalette.TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    Switch(checked = state.alarmVibrateEnabled, onCheckedChange = vm::setAlarmVibrateEnabled)
                }

                Button(
                    onClick = vm::testAlarm,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.VolumeUp,
                        contentDescription = null,
                        tint = CyberPalette.Obsidian,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.vault_test_siren),
                        color = CyberPalette.Obsidian,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadinessAccordionCard(
    status: ReadinessStatus,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onGrantNotifications: () -> Unit,
    onGrantExactAlarms: () -> Unit,
    onGrantBattery: () -> Unit,
    onGrantSms: () -> Unit,
    onGrantNotifListener: () -> Unit,
    onRefresh: () -> Unit,
) {
    val readyCount = listOf(
        status.notificationsGranted,
        status.exactAlarmsAllowed,
        status.batteryUnrestricted,
        status.receiveSmsGranted,
        status.notifListenerEnabled,
    ).count { it }
    val statusColor = if (status.allCoreReady) CyberPalette.Emerald else CyberPalette.Amber

    CyberCard(
        borderColor = statusColor.copy(alpha = 0.5f),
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
                    fontWeight = FontWeight.Bold,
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

        AnimatedVisibility(visible = expanded) {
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
                    CyberStatusChip(
                        label = stringResource(if (status.allCoreReady) R.string.vault_readiness_armed else R.string.vault_readiness_check),
                        color = statusColor,
                    )
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = stringResource(R.string.btn_refresh),
                            tint = CyberPalette.Cyan,
                        )
                    }
                }
                ReadinessRow(stringResource(R.string.vault_readiness_notif), status.notificationsGranted, onGrantNotifications)
                ReadinessRow(stringResource(R.string.vault_readiness_exact_alarm), status.exactAlarmsAllowed, onGrantExactAlarms)
                ReadinessRow(stringResource(R.string.vault_readiness_battery), status.batteryUnrestricted, onGrantBattery)
                ReadinessRow(stringResource(R.string.vault_readiness_sms), status.receiveSmsGranted, onGrantSms)
                ReadinessRow(stringResource(R.string.vault_readiness_notif_listener), status.notifListenerEnabled, onGrantNotifListener)
            }
        }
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
            OutlinedButton(onClick = onFix) {
                Text(
                    text = stringResource(R.string.vault_readiness_enable),
                    color = CyberPalette.Amber,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}
