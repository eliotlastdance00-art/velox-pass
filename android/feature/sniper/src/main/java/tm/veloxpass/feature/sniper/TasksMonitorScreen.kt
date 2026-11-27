package tm.veloxpass.feature.sniper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.data.formatDirhamTmt
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.ErrorBanner
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiTaskStatus
import uniffi.velox_app_ffi.FfiTransportMode

@Composable
fun TasksMonitorScreen(
    createLabel: String,
    emptyMessage: String,
    onCreateNew: () -> Unit,
    onOpenCheckout: (FfiBookingHold) -> Unit,
    viewModel: TasksMonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val runningIds by viewModel.runningTaskIds.collectAsStateWithLifecycle()
    val awaitingOtpId by viewModel.awaitingOtpTaskId.collectAsStateWithLifecycle()
    var otpInput by remember { mutableStateOf("") }

    state.selectedLogsTaskId?.let { taskId ->
        AlertDialog(
            onDismissRequest = viewModel::closeLogs,
            containerColor = CyberPalette.CardSurface,
            title = { Text("Task #$taskId Logs", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(state.selectedLogs, key = { it.id }) { log ->
                        Text(
                            text = "• ${log.message}",
                            color = CyberPalette.TextSecondary,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::closeLogs) {
                    Text("Close", color = CyberPalette.Cyan)
                }
            },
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
                    Text("Bank 3DS SMS Code Needed (Task #$tid)", color = CyberPalette.Amber, fontWeight = FontWeight.Bold)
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
                                if (viewModel.submitManualBankOtp(tid, otpInput)) {
                                    otpInput = ""
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Amber),
                        ) {
                            Text("Send", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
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
                val isRunning = runningIds.contains(task.id) || task.status == FfiTaskStatus.RUNNING
                val badgeColor = when (task.status) {
                    FfiTaskStatus.COMPLETED, FfiTaskStatus.BOOKING_LOCKED -> CyberPalette.Emerald
                    FfiTaskStatus.RUNNING, FfiTaskStatus.PAYING -> CyberPalette.Cyan
                    FfiTaskStatus.FAILED -> CyberPalette.Coral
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
                                text = "${if (task.config.mode == FfiTransportMode.RAIL) "RAIL" else "AIR"} · ${task.config.travelDates.joinToString()}",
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
                        Text(
                            text = "Hold: ${hold.summary.serviceNumber} · ${hold.summary.unitLabel} · ${formatDirhamTmt(hold.totalDirham)}",
                            color = CyberPalette.Emerald,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isRunning) {
                            OutlinedButton(onClick = { viewModel.stopTask(task.id) }) {
                                Text("Stop", color = CyberPalette.Coral)
                            }
                        } else if (task.status == FfiTaskStatus.PENDING || task.status == FfiTaskStatus.FAILED || task.status == FfiTaskStatus.CANCELLED) {
                            OutlinedButton(onClick = {
                                if (task.status == FfiTaskStatus.PENDING) viewModel.startTask(task.id)
                                else viewModel.retryTask(task.id)
                            }) {
                                Text("Run", color = CyberPalette.Cyan)
                            }
                        }
                        task.bookingHold?.let { hold ->
                            if (task.status == FfiTaskStatus.BOOKING_LOCKED) {
                                Button(
                                    onClick = { onOpenCheckout(hold) },
                                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                                ) {
                                    Text("Pay", color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        OutlinedButton(onClick = { viewModel.openLogs(task.id) }) {
                            Text("Logs", color = CyberPalette.TextSecondary)
                        }
                        if (!isRunning) {
                            OutlinedButton(onClick = { viewModel.deleteTask(task.id) }) {
                                Text("Del", color = CyberPalette.Coral)
                            }
                        }
                    }
                }
            }
        }
    }
}
