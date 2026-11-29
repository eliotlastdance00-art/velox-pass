package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Payment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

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
    CyberCard(
        modifier = Modifier.clickable(onClick = onOpenLogs),
        borderColor = badgeColor.copy(alpha = 0.45f),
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
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeColor.copy(alpha = 0.14f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "#${task.id}",
                        color = badgeColor,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = task.name,
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CyberStatusChip(localizedTaskStatus(task.status), badgeColor)
        }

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
        )

        task.lastError?.let { rawErr ->
            Text(
                text = formatErrorBannerText(ctx, rawErr),
                color = CyberPalette.Coral,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        task.bookingHold?.let { hold ->
            val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
            val holdColor = if ((remSec ?: 999L) <= 60L) CyberPalette.Coral else CyberPalette.Amber
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = holdColor.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, holdColor.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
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
                            Icon(Icons.Outlined.Timer, contentDescription = null, tint = holdColor, modifier = Modifier.size(15.dp))
                            Text(
                                text = if (remSec != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                                    stringResource(R.string.sniper_hold_expires_in, formatCountdownMmSs(remSec))
                                } else {
                                    "${hold.summary.serviceNumber} · ${hold.summary.unitLabel}"
                                },
                                color = holdColor,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = formatDirhamAsTmt(hold.totalDirham),
                            color = CyberPalette.Emerald,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (remSec != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                        LinearProgressIndicator(
                            progress = { (remSec / 900f).coerceIn(0.04f, 1f) },
                            color = holdColor,
                            trackColor = CyberPalette.Obsidian,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(CyberPalette.ElevatedSurface.copy(alpha = 0.7f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Terminal,
                    contentDescription = null,
                    tint = CyberPalette.Cyan,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = stringResource(R.string.sniper_tap_for_logs),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = CyberPalette.Cyan,
                modifier = Modifier.size(16.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val hold = task.bookingHold
            if (hold != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                Button(
                    onClick = { onOpenCheckout(hold) },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Payment, contentDescription = null, tint = CyberPalette.Obsidian, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniper_pay_bank_card),
                        color = CyberPalette.Obsidian,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (isRunning) {
                OutlinedButton(
                    onClick = onStop,
                    border = BorderStroke(1.dp, CyberPalette.Coral.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.Pause, contentDescription = null, tint = CyberPalette.Coral, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.sniper_stop),
                        color = CyberPalette.Coral,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else if (task.status == TaskStatusDomain.PENDING || task.status == TaskStatusDomain.FAILED || task.status == TaskStatusDomain.CANCELLED) {
                OutlinedButton(
                    onClick = { if (task.status == TaskStatusDomain.PENDING) onStart() else onRetry() },
                    border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.55f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.PlayArrow, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(if (task.status == TaskStatusDomain.PENDING) R.string.sniper_run else R.string.sniper_retry),
                        color = CyberPalette.Cyan,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            IconButton(
                onClick = onOpenDetail,
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CyberPalette.ElevatedSurface)
                    .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(10.dp)),
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreHoriz,
                    contentDescription = stringResource(R.string.sniper_details_btn),
                    tint = CyberPalette.TextSecondary,
                )
            }
            if (!isRunning) {
                IconButton(
                    onClick = onRequestDelete,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CyberPalette.Coral.copy(alpha = 0.1f))
                        .border(1.dp, CyberPalette.Coral.copy(alpha = 0.35f), RoundedCornerShape(10.dp)),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.btn_delete),
                        tint = CyberPalette.Coral,
                    )
                }
            }
        }
    }
}
