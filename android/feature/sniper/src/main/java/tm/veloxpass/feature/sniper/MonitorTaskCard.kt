package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Payment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import tm.veloxpass.core.designsystem.TacticalDangerButton
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.formatMoneyAmount

@Composable
internal fun MonitorTaskCard(
    task: SniperTaskDomain,
    isRunning: Boolean,
    nowEpochSec: Long,
    onOpenLogs: () -> Unit,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onOpenDetail: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val ctx = LocalContext.current
    val badgeColor = when (task.status) {
        TaskStatusDomain.COMPLETED, TaskStatusDomain.BOOKING_LOCKED -> CyberPalette.Emerald
        TaskStatusDomain.RUNNING, TaskStatusDomain.PAYING -> CyberPalette.Cyan
        TaskStatusDomain.FAILED -> CyberPalette.Coral
        else -> CyberPalette.Amber
    }
    val hasActiveHold = task.bookingHold != null && task.status == TaskStatusDomain.BOOKING_LOCKED

    CyberCard(
        modifier = Modifier.clickable(onClick = onOpenLogs),
        borderColor = if (hasActiveHold) CyberPalette.Amber.copy(alpha = 0.40f) else CyberPalette.Hairline,
    ) {
        MonitorTaskHeader(task = task, badgeColor = badgeColor)
        MonitorTaskMetaSummary(task = task, ctx = ctx)
        task.bookingHold?.let { hold ->
            MonitorTaskHoldBox(
                hold = hold,
                isLocked = task.status == TaskStatusDomain.BOOKING_LOCKED,
                nowEpochSec = nowEpochSec,
            )
        }
        MonitorTaskActionBar(
            task = task,
            isRunning = isRunning,
            onOpenLogs = onOpenLogs,
            onStart = onStart,
            onRetry = onRetry,
            onStop = onStop,
            onOpenCheckout = onOpenCheckout,
            onOpenDetail = onOpenDetail,
            onRequestDelete = onRequestDelete,
        )
    }
}

@Composable
private fun MonitorTaskMetaSummary(
    task: SniperTaskDomain,
    ctx: android.content.Context,
) {
    val datesShort = task.travelDates.joinToString(", ") { formatShortDate(it) }
    val triggerTag = if (task.isMidnightRelease) {
        stringResource(R.string.sniper_trigger_midnight_short)
    } else {
        stringResource(R.string.sniper_trigger_immediate_fmt, task.pollIntervalSec)
    }
    val paxText = stringResource(R.string.sniper_pax_count_fmt, task.passengers.size)
    val policyText = localizedPaymentPolicy(task.paymentPolicyMode)
    Text(
        text = "$datesShort · $paxText · $triggerTag · $policyText",
        color = CyberPalette.TextSecondary,
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    task.lastError?.let { rawErr ->
        Text(
            text = formatErrorBannerText(ctx, rawErr),
            color = CyberPalette.Coral,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun MonitorTaskHeader(
    task: SniperTaskDomain,
    badgeColor: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(5.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                Text(
                    text = "#${task.id}",
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = task.name,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CyberStatusChip(localizedTaskStatus(task.status), badgeColor)
    }
}

@Composable
private fun MonitorTaskHoldBox(
    hold: BookingHoldDomain,
    isLocked: Boolean,
    nowEpochSec: Long,
) {
    val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
    val holdColor = if ((remSec ?: 999L) <= 60L) CyberPalette.Coral else CyberPalette.Amber
    val borderCol = if (isLocked) holdColor.copy(alpha = 0.35f) else CyberPalette.Hairline
    val holdLabel = if (remSec != null && isLocked) {
        stringResource(R.string.sniper_hold_expires_in, formatCountdownMmSs(remSec))
    } else {
        "${hold.summary.serviceNumber} · ${hold.summary.unitLabel}"
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, borderCol),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Timer, null, tint = holdColor, modifier = Modifier.size(14.dp))
                    Text(
                        text = holdLabel,
                        color = if (isLocked) holdColor else CyberPalette.TextPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = formatMoneyAmount(hold.totalDirham, hold.currency, hold.displayAmountMinor),
                    color = CyberPalette.Emerald,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (remSec != null && isLocked) {
                LinearProgressIndicator(
                    progress = { (remSec / 900f).coerceIn(0.04f, 1f) },
                    color = holdColor,
                    trackColor = CyberPalette.Obsidian,
                    modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                )
            }
        }
    }
}

@Composable
private fun MonitorTaskActionBar(
    task: SniperTaskDomain,
    isRunning: Boolean,
    onOpenLogs: () -> Unit,
    onStart: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onOpenDetail: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val hold = task.bookingHold
    val canRestart = task.status == TaskStatusDomain.PENDING ||
        task.status == TaskStatusDomain.FAILED ||
        task.status == TaskStatusDomain.CANCELLED
    val restartRes = if (task.status == TaskStatusDomain.PENDING) R.string.sniper_run else R.string.sniper_retry

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when {
            hold != null && task.status == TaskStatusDomain.BOOKING_LOCKED -> TacticalPrimaryButton(
                text = stringResource(R.string.sniper_pay_bank_card),
                onClick = { onOpenCheckout(hold) },
                icon = Icons.Outlined.Payment,
                containerColor = CyberPalette.Emerald,
                modifier = Modifier.weight(1f).height(40.dp),
            )
            // Hold created but the bank never confirmed: give the customer a way
            // back into the 3DS/bank page instead of a dead-end `Paying` task.
            hold != null && task.status == TaskStatusDomain.PAYING -> TacticalSecondaryButton(
                text = stringResource(R.string.sniper_continue_payment),
                onClick = { onOpenCheckout(hold) },
                icon = Icons.Outlined.Payment,
                modifier = Modifier.weight(1f).height(40.dp),
            )
            isRunning -> TacticalDangerButton(
                text = stringResource(R.string.sniper_stop),
                onClick = onStop,
                icon = Icons.Outlined.Pause,
                modifier = Modifier.weight(1f),
            )
            canRestart -> TacticalSecondaryButton(
                text = stringResource(restartRes),
                onClick = { if (task.status == TaskStatusDomain.PENDING) onStart() else onRetry() },
                icon = Icons.Outlined.PlayArrow,
                modifier = Modifier.weight(1f),
            )
            else -> Spacer(Modifier.weight(1f))
        }

        TacticalIconButton(Icons.Outlined.Terminal, stringResource(R.string.sniper_tap_for_logs), onOpenLogs)
        TacticalIconButton(Icons.Outlined.MoreHoriz, stringResource(R.string.sniper_details_btn), onOpenDetail)
        if (!isRunning) {
            TacticalIconButton(
                icon = Icons.Outlined.DeleteOutline,
                contentDescription = stringResource(R.string.btn_delete),
                onClick = onRequestDelete,
                tint = CyberPalette.Coral.copy(alpha = 0.85f),
                borderColor = CyberPalette.Coral.copy(alpha = 0.25f),
            )
        }
    }
}
