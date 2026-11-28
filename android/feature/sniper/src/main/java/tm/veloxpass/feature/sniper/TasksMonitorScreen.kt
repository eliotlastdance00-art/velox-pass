package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import tm.veloxpass.core.designsystem.ErrorBanner
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.formatDirhamAsTmt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TasksMonitorScreen(
    createLabel: String,
    emptyMessage: String,
    closeLabel: String,
    onCreateNew: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onCloneTask: (SchedulePrefill) -> Unit = {},
    viewModel: TasksMonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val runningIds by viewModel.runningTaskIds.collectAsStateWithLifecycle()
    val awaitingOtpId by viewModel.awaitingOtpTaskId.collectAsStateWithLifecycle()
    var otpInput by remember { mutableStateOf("") }
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

    LaunchedEffect(state.tasks) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            delay(1_000L)
        }
    }

    state.selectedTaskForLogs?.let { task ->
        TaskDetailLogsDialog(
            task = task,
            logs = state.selectedLogs,
            closeLabel = closeLabel,
            onClone = {
                viewModel.closeLogs()
                onCloneTask(viewModel.buildClonePrefill(task))
            },
            onDismiss = viewModel::closeLogs,
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onCreateNew,
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Cyan),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("+ $createLabel", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(onClick = viewModel::refresh) {
                    Text("↻", color = CyberPalette.Cyan)
                }
            }
        }

        if (awaitingOtpId != null) {
            item {
                val tid = awaitingOtpId ?: 0L
                CyberCard(borderColor = CyberPalette.Amber) {
                    Text(
                        text = stringResource(R.string.sniper_otp_needed, tid),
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
                                if (viewModel.submitManualBankOtp(tid, otpInput)) otpInput = ""
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                        ) {
                            Text(stringResource(R.string.sniper_send), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        state.errorMessage?.let { item { ErrorBanner(it) } }

        if (state.tasks.isEmpty() && !state.loading) {
            item {
                CyberCard {
                    Text(emptyMessage, color = CyberPalette.TextSecondary)
                }
            }
        } else {
            items(state.tasks, key = { it.id }) { task ->
                val isRunning = runningIds.contains(task.id) || task.status == TaskStatusDomain.RUNNING
                val badgeColor = when (task.status) {
                    TaskStatusDomain.COMPLETED, TaskStatusDomain.BOOKING_LOCKED -> CyberPalette.Emerald
                    TaskStatusDomain.RUNNING, TaskStatusDomain.PAYING -> CyberPalette.Cyan
                    TaskStatusDomain.FAILED -> CyberPalette.Coral
                    else -> CyberPalette.Amber
                }
                CyberCard(borderColor = badgeColor.copy(alpha = 0.45f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(task.name, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${if (task.mode == TransportVertical.RAIL) "RAIL" else "AIR"} · ${task.travelDates.joinToString()} · ${task.passengers.size} pax",
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        CyberStatusChip(task.status.name, badgeColor)
                    }
                    task.lastError?.let {
                        Text(it, color = CyberPalette.Coral, style = MaterialTheme.typography.bodySmall)
                    }
                    task.bookingHold?.let { hold ->
                        val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
                        Text(
                            text = "${hold.summary.serviceNumber} · ${hold.summary.unitLabel} · ${formatDirhamAsTmt(hold.totalDirham)}" +
                                (remSec?.let { " · %02d:%02d".format(it / 60L, it % 60L) } ?: ""),
                            color = if ((remSec ?: 999L) <= 60L) CyberPalette.Coral else CyberPalette.Emerald,
                            fontFamily = FontFamily.Monospace,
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
                            OutlinedButton(onClick = {
                                if (task.status == TaskStatusDomain.PENDING) viewModel.startTask(task.id)
                                else viewModel.retryTask(task.id)
                            }) {
                                Text(stringResource(R.string.sniper_run), color = CyberPalette.Cyan)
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
                        OutlinedButton(onClick = { viewModel.openLogs(task) }) {
                            Text(stringResource(R.string.sniper_logs), color = CyberPalette.TextSecondary)
                        }
                        OutlinedButton(onClick = { onCloneTask(viewModel.buildClonePrefill(task)) }) {
                            Text("Clone", color = CyberPalette.Cyan)
                        }
                        if (!isRunning) {
                            OutlinedButton(onClick = { viewModel.deleteTask(task.id) }) {
                                Text(stringResource(R.string.sniper_delete), color = CyberPalette.Coral)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskDetailLogsDialog(
    task: SniperTaskDomain,
    logs: List<TaskLogDomain>,
    closeLabel: String,
    onClone: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.sniper_logs_title, task.id),
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "${task.name} · ${task.paymentPolicyMode.name}",
                    color = CyberPalette.Cyan,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(logs, key = { it.id }) { log ->
                    val lower = log.message.lowercase()
                    val color = when {
                        lower.contains("error") || lower.contains("fail") || lower.contains("expired") -> CyberPalette.Coral
                        lower.contains("429") || lower.contains("warn") || lower.contains("cooldown") -> CyberPalette.Amber
                        lower.contains("locked") || lower.contains("paid") || lower.contains("success") -> CyberPalette.Emerald
                        else -> CyberPalette.TextSecondary
                    }
                    Text(
                        text = "• ${log.message}",
                        color = color,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onClone) {
                Text("Clone", color = CyberPalette.Emerald)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(closeLabel, color = CyberPalette.Cyan)
            }
        },
    )
}
