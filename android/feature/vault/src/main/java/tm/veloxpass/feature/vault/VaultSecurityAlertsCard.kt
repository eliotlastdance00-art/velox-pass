package tm.veloxpass.feature.vault

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.TacticalSectionLabel
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.security.PermissionStatusHelper

@Composable
internal fun VaultSecurityAlertsCard(
    state: VaultUiState,
    vm: VaultViewModel,
) {
    val ctx = LocalContext.current
    var expanded by rememberSaveable { mutableStateOf(false) }

    val settingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { vm.refreshReadiness() }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (!granted &&
            PermissionStatusHelper.shouldOpenSettingsForPermission(ctx, Manifest.permission.RECEIVE_SMS)
        ) {
            settingsLauncher.launch(PermissionStatusHelper.appDetailsIntent(ctx))
        } else {
            vm.refreshReadiness()
        }
    }
    val audioPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.setCustomAlarmSound(uri) }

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
        SecurityHeaderRow(
            presetLabel = currentPresetLabel,
            expanded = expanded,
            onToggleExpand = { expanded = !expanded },
        )

        AnimatedVisibility(visible = expanded) {
            SecurityAlertsExpandedBody(
                state = state,
                vm = vm,
                onRequestSms = { smsLauncher.launch(Manifest.permission.RECEIVE_SMS) },
                onPickCustomAudio = { audioPickerLauncher.launch(arrayOf("audio/*")) },
            )
        }
    }
}

@Composable
private fun SecurityAlertsExpandedBody(
    state: VaultUiState,
    vm: VaultViewModel,
    onRequestSms: () -> Unit,
    onPickCustomAudio: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(color = CyberPalette.Hairline)
        SecurityToggleRow(
            label = stringResource(R.string.vault_auto_otp),
            checked = state.autoOtpEnabled,
            onCheckedChange = { enabled ->
                vm.setAutoOtp(enabled)
                if (enabled) onRequestSms()
            },
        )
        SecurityToggleRow(
            label = stringResource(R.string.vault_biometric_lock),
            checked = state.biometricEnabled,
            onCheckedChange = vm::setBiometric,
        )
        HorizontalDivider(color = CyberPalette.Hairline)
        TacticalSectionLabel(text = stringResource(R.string.vault_alarm_sounds_hdr))
        AlarmPresetGrid(selectedPreset = state.alarmPreset, onSelect = vm::setAlarmPreset)
        CustomAlarmRow(state = state, onSelectCustom = { vm.setAlarmPreset(AlarmSoundPreset.CUSTOM) })
        TacticalSecondaryButton(
            text = stringResource(R.string.vault_alarm_pick_custom),
            onClick = onPickCustomAudio,
            icon = Icons.Outlined.AudioFile,
            modifier = Modifier.fillMaxWidth(),
        )
        SecurityToggleRow(
            label = stringResource(R.string.vault_alarm_on_lock),
            checked = state.alarmSoundEnabled,
            onCheckedChange = vm::setAlarmSoundEnabled,
        )
        SecurityToggleRow(
            label = stringResource(R.string.vault_alarm_vibrate),
            checked = state.alarmVibrateEnabled,
            onCheckedChange = vm::setAlarmVibrateEnabled,
        )
        SecurityToggleRow(
            label = stringResource(R.string.vault_alarm_on_hold),
            checked = state.alarmOnHoldEnabled,
            onCheckedChange = vm::setAlarmOnHoldEnabled,
        )
        TacticalPrimaryButton(
            text = stringResource(R.string.vault_test_siren),
            onClick = vm::testAlarm,
            icon = Icons.AutoMirrored.Outlined.VolumeUp,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SecurityHeaderRow(
    presetLabel: String,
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
            CyberStatusChip(presetLabel, CyberPalette.Cyan)
            val arrow = if (expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown
            Icon(imageVector = arrow, contentDescription = null, tint = CyberPalette.TextSecondary)
        }
    }
}

@Composable
private fun SecurityToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = CyberPalette.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AlarmPresetGrid(
    selectedPreset: AlarmSoundPreset,
    onSelect: (AlarmSoundPreset) -> Unit,
) {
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
                    AlarmPresetCell(
                        label = label,
                        subtitle = sub,
                        selected = selectedPreset == preset,
                        onClick = { onSelect(preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlarmPresetCell(
    label: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg = if (selected) CyberPalette.Cyan.copy(alpha = 0.08f) else CyberPalette.ElevatedSurface
    val borderColor = if (selected) CyberPalette.Cyan.copy(alpha = 0.55f) else CyberPalette.Hairline
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(width = 1.dp, color = borderColor),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (selected) CyberPalette.Cyan else CyberPalette.CardSurface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    tint = if (selected) CyberPalette.Obsidian else CyberPalette.TextSecondary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    color = CyberPalette.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun CustomAlarmRow(
    state: VaultUiState,
    onSelectCustom: () -> Unit,
) {
    if (state.customAlarmUri.isNullOrBlank()) return
    val customSelected = state.alarmPreset == AlarmSoundPreset.CUSTOM
    val bg = if (customSelected) CyberPalette.Cyan.copy(alpha = 0.08f) else CyberPalette.ElevatedSurface
    val borderColor = if (customSelected) CyberPalette.Cyan.copy(alpha = 0.55f) else CyberPalette.Hairline
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelectCustom),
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
                modifier = Modifier.size(16.dp),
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
