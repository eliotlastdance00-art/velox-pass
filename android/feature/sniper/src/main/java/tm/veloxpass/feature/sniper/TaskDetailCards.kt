package tm.veloxpass.feature.sniper

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalDangerButton
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain

@Composable
internal fun TaskDeleteConfirmDialog(
    taskId: Long,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = stringResource(R.string.sniper_delete_confirm_title, taskId),
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.sniper_delete_confirm_desc),
                color = CyberPalette.TextSecondary,
            )
        },
        confirmButton = {
            TacticalDangerButton(text = stringResource(R.string.sniper_delete), onClick = onConfirm)
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}

@Composable
internal fun TaskDetailHeaderRow(
    task: SniperTaskDomain,
    statusColor: Color,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TacticalIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.sniper_back),
                onClick = onBack,
                tint = CyberPalette.TextPrimary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.sniper_detail_title, task.id),
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = task.name,
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CyberStatusChip(localizedTaskStatus(task.status), statusColor)
            TacticalIconButton(
                icon = Icons.Outlined.Refresh,
                contentDescription = stringResource(R.string.btn_refresh),
                onClick = onRefresh,
                tint = CyberPalette.TextSecondary,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TaskDetailActionCard(
    task: SniperTaskDomain,
    isRunning: Boolean,
    language: AppLanguage,
    ctx: Context,
    onStop: () -> Unit,
    onStartOrRetry: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onClone: () -> Unit,
    onBookReturn: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Hairline) {
        val datesText = task.travelDates.joinToString(", ") {
            formatDisplayDateWithWeekday(it, language)
        }
        val triggerTag = if (task.isMidnightRelease) {
            stringResource(R.string.sniper_trigger_midnight_short)
        } else {
            stringResource(R.string.sniper_trigger_immediate_fmt, task.pollIntervalSec)
        }
        val paxText = stringResource(R.string.sniper_pax_count_fmt, task.passengers.size)
        val policyText = localizedPaymentPolicy(task.paymentPolicyMode)
        Text(
            text = "$datesText · $paxText · $triggerTag · $policyText",
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        if (task.allowedServiceNumbers.isNotEmpty()) {
            Text(
                text = "#${task.allowedServiceNumbers.joinToString(", #")}",
                color = CyberPalette.Cyan,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        task.lastError?.let { rawErr ->
            Text(
                text = formatErrorBannerText(ctx, rawErr),
                color = CyberPalette.Coral,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        TaskDetailActionButtons(
            task = task,
            isRunning = isRunning,
            onStop = onStop,
            onStartOrRetry = onStartOrRetry,
            onOpenCheckout = onOpenCheckout,
            onClone = onClone,
            onBookReturn = onBookReturn,
            onRequestDelete = onRequestDelete,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TaskDetailActionButtons(
    task: SniperTaskDomain,
    isRunning: Boolean,
    onStop: () -> Unit,
    onStartOrRetry: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onClone: () -> Unit,
    onBookReturn: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val canRestart = task.status == TaskStatusDomain.PENDING ||
        task.status == TaskStatusDomain.FAILED ||
        task.status == TaskStatusDomain.CANCELLED
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isRunning) {
            TacticalDangerButton(text = stringResource(R.string.sniper_stop), onClick = onStop)
        } else if (canRestart) {
            val labelRes = if (task.status == TaskStatusDomain.PENDING) {
                R.string.sniper_run
            } else {
                R.string.sniper_retry
            }
            TacticalPrimaryButton(text = stringResource(labelRes), onClick = onStartOrRetry)
        }
        task.bookingHold?.let { hold ->
            if (task.status == TaskStatusDomain.BOOKING_LOCKED) {
                TacticalPrimaryButton(
                    text = stringResource(R.string.sniper_pay),
                    onClick = { onOpenCheckout(hold) },
                )
            }
        }
        TacticalSecondaryButton(text = stringResource(R.string.sniper_clone), onClick = onClone)
        TacticalSecondaryButton(
            text = stringResource(R.string.sniper_book_return),
            onClick = onBookReturn,
        )
        if (!isRunning) {
            TacticalDangerButton(
                text = stringResource(R.string.sniper_delete),
                onClick = onRequestDelete,
            )
        }
    }
}

@Composable
internal fun TaskDetailHoldTimerBanner(remSec: Long) {
    val accent = if (remSec <= 60L) CyberPalette.Coral else CyberPalette.Amber
    val formatted = "%02d:%02d".format(remSec / 60L, remSec % 60L)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(R.string.sniper_hold_expires_in, formatted),
            color = accent,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun TaskDetailOtpCard(
    taskId: Long,
    otpInput: String,
    onOtpChange: (String) -> Unit,
    onSubmitOtp: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Amber) {
        Text(
            text = stringResource(R.string.sniper_otp_needed, taskId),
            color = CyberPalette.Amber,
            fontWeight = FontWeight.Bold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = otpInput,
                onValueChange = onOtpChange,
                label = { Text("OTP") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TacticalPrimaryButton(text = stringResource(R.string.sniper_send), onClick = onSubmitOtp)
        }
    }
}

@Composable
internal fun TaskDetailLogRow(log: TaskLogDomain, ctx: Context) {
    val displayMsg = if (log.message.startsWith("@err:")) {
        formatErrorBannerText(ctx, log.message)
    } else {
        log.message
    }
    val (tag, color) = classifyLogBadge(log.message, displayMsg)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "[$tag]",
            color = color,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = displayMsg,
            color = if (tag == "INFO") CyberPalette.TextSecondary else CyberPalette.TextPrimary,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun classifyLogBadge(rawMessage: String, displayMsg: String): Pair<String, Color> {
    val lower = displayMsg.lowercase()
    return when {
        isErrorLog(rawMessage, lower) -> "ERR" to CyberPalette.Coral
        isWarnLog(lower) -> "WARN" to CyberPalette.Amber
        isSuccessLog(lower) -> "OK" to CyberPalette.Emerald
        isBurstLog(lower) -> "BURST" to CyberPalette.Cyan
        else -> "INFO" to CyberPalette.TextSecondary
    }
}

private fun isErrorLog(raw: String, lower: String): Boolean =
    raw.startsWith("@err:") ||
        listOf("error", "fail", "expired", "säwlik", "сбой").any { lower.contains(it) }

private fun isWarnLog(lower: String): Boolean =
    listOf("429", "warn", "cooldown", "çäklendirme", "пауза").any { lower.contains(it) }

private fun isSuccessLog(lower: String): Boolean =
    listOf("locked", "paid", "success", "bron").any { lower.contains(it) }

private fun isBurstLog(lower: String): Boolean =
    listOf("00:00", "burst", "hüjüm", "импульс").any { lower.contains(it) }
