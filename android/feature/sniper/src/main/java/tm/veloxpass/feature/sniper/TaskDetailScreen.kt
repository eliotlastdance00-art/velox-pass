package tm.veloxpass.feature.sniper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.formatDisplayDateWithWeekday
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TaskStatusDomain

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TaskDetailScreen(
    taskId: Long,
    onBack: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onCloneTask: (SchedulePrefill) -> Unit,
    onBookReturn: (SchedulePrefill) -> Unit,
    viewModel: TasksMonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val runningIds by viewModel.runningTaskIds.collectAsStateWithLifecycle()
    val awaitingOtpId by viewModel.awaitingOtpTaskId.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    var otpInput by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

    BackHandler(onBack = onBack)

    LaunchedEffect(taskId) {
        viewModel.openLogsById(taskId)
    }

    LaunchedEffect(taskId) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            delay(1_000L)
        }
    }

    val task = state.tasks.firstOrNull { it.id == taskId } ?: state.selectedTaskForLogs

    if (confirmDelete && task != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CyberPalette.CardSurface,
            title = {
                Text(
                    text = stringResource(R.string.sniper_delete_confirm_title, task.id),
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
                Button(
                    onClick = {
                        confirmDelete = false
                        viewModel.deleteTask(task.id)
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Coral),
                ) {
                    Text(stringResource(R.string.sniper_delete), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        )
    }

    if (task == null) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = CyberPalette.Cyan)
                }
                Text(stringResource(R.string.sniper_detail_title, taskId), color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
            }
        }
        return
    }

    val isRunning = runningIds.contains(task.id) || task.status == TaskStatusDomain.RUNNING
    val statusColor = when (task.status) {
        TaskStatusDomain.COMPLETED, TaskStatusDomain.BOOKING_LOCKED -> CyberPalette.Emerald
        TaskStatusDomain.RUNNING, TaskStatusDomain.PAYING -> CyberPalette.Cyan
        TaskStatusDomain.FAILED -> CyberPalette.Coral
        else -> CyberPalette.Amber
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = null, tint = CyberPalette.Cyan)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.sniper_detail_title, task.id),
                            color = CyberPalette.TextPrimary,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = task.name,
                            color = CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CyberStatusChip(localizedTaskStatus(task.status), statusColor)
                    IconButton(onClick = { viewModel.openLogsById(task.id) }) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = CyberPalette.Cyan)
                    }
                }
            }
        }

        item {
            CyberCard(borderColor = statusColor.copy(alpha = 0.45f)) {
                val datesText = task.travelDates.joinToString(", ") { formatDisplayDateWithWeekday(it, language) }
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

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (isRunning) {
                        OutlinedButton(onClick = { viewModel.stopTask(task.id) }) {
                            Text(stringResource(R.string.sniper_stop), color = CyberPalette.Coral)
                        }
                    } else if (task.status == TaskStatusDomain.PENDING || task.status == TaskStatusDomain.FAILED || task.status == TaskStatusDomain.CANCELLED) {
                        Button(
                            onClick = {
                                if (task.status == TaskStatusDomain.PENDING) viewModel.startTask(task.id)
                                else viewModel.retryTask(task.id)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                        ) {
                            Text(
                                text = stringResource(if (task.status == TaskStatusDomain.PENDING) R.string.sniper_run else R.string.sniper_retry),
                                color = CyberPalette.Obsidian,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }

                    task.bookingHold?.let { hold ->
                        if (task.status == TaskStatusDomain.BOOKING_LOCKED) {
                            Button(
                                onClick = { onOpenCheckout(hold) },
                                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                            ) {
                                Text(stringResource(R.string.sniper_pay), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    OutlinedButton(onClick = { onCloneTask(viewModel.buildClonePrefill(task)) }) {
                        Text(stringResource(R.string.sniper_clone), color = CyberPalette.Cyan)
                    }
                    OutlinedButton(onClick = { onBookReturn(viewModel.buildReturnPrefill(task)) }) {
                        Text(stringResource(R.string.sniper_book_return), color = CyberPalette.Amber)
                    }
                    if (!isRunning) {
                        OutlinedButton(onClick = { confirmDelete = true }) {
                            Text(stringResource(R.string.sniper_delete), color = CyberPalette.Coral)
                        }
                    }
                }
            }
        }

        task.bookingHold?.let { hold ->
            val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
            if (remSec != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                item {
                    val urgent = remSec <= 60L
                    val accent = if (urgent) CyberPalette.Coral else CyberPalette.Amber
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.sniper_hold_expires_in, "%02d:%02d".format(remSec / 60L, remSec % 60L)),
                            color = accent,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }
            }
            item { BookedTicketSummaryCard(hold = hold) }
        }

        if (awaitingOtpId == task.id) {
            item {
                CyberCard(borderColor = CyberPalette.Amber) {
                    Text(
                        text = stringResource(R.string.sniper_otp_needed, task.id),
                        color = CyberPalette.Amber,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = otpInput,
                            onValueChange = { otpInput = it.filter(Char::isDigit).take(8) },
                            label = { Text("OTP") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                if (viewModel.submitManualBankOtp(task.id, otpInput)) otpInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                        ) {
                            Text(stringResource(R.string.sniper_send), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = stringResource(R.string.sniper_logs_title, task.id),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
            )
        }

        if (state.selectedLogs.isEmpty()) {
            item {
                CyberCard {
                    Text(stringResource(R.string.sniper_no_logs), color = CyberPalette.TextSecondary)
                }
            }
        } else {
            items(state.selectedLogs, key = { it.id }) { log ->
                val displayMsg = if (log.message.startsWith("@err:")) {
                    formatErrorBannerText(context, log.message)
                } else {
                    log.message
                }
                val lower = displayMsg.lowercase()
                val color = when {
                    log.message.startsWith("@err:") || lower.contains("error") || lower.contains("fail") || lower.contains("expired") || lower.contains("säwlik") || lower.contains("сбой") -> CyberPalette.Coral
                    lower.contains("429") || lower.contains("warn") || lower.contains("cooldown") || lower.contains("çäklendirme") || lower.contains("пауза") -> CyberPalette.Amber
                    lower.contains("locked") || lower.contains("paid") || lower.contains("success") || lower.contains("bron") -> CyberPalette.Emerald
                    lower.contains("00:00") || lower.contains("burst") || lower.contains("hüjüm") || lower.contains("импульс") -> CyberPalette.Cyan
                    else -> CyberPalette.TextSecondary
                }
                Text(
                    text = "• $displayMsg",
                    color = color,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
