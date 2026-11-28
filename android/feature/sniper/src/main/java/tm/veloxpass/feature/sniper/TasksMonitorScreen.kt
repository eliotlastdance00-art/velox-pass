package tm.veloxpass.feature.sniper

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.ServerClockPill
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

@Composable
fun TasksMonitorScreen(
    emptyMessage: String,
    onCreateNew: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    viewModel: TasksMonitorViewModel = hiltViewModel(),
) {
    val ctx = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val runningIds by viewModel.runningTaskIds.collectAsStateWithLifecycle()
    val awaitingOtpId by viewModel.awaitingOtpTaskId.collectAsStateWithLifecycle()

    var otpInput by remember { mutableStateOf("") }
    var deleteCandidate by remember { mutableStateOf<SniperTaskDomain?>(null) }
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    var serverNowMs by remember { mutableLongStateOf(viewModel.currentServerNowMs()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            serverNowMs = viewModel.currentServerNowMs()
            delay(1_000L)
        }
    }

    deleteCandidate?.let { task ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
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
                        viewModel.deleteTask(task.id)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Coral),
                ) {
                    Text(stringResource(R.string.sniper_delete), color = CyberPalette.Obsidian, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
                }
            },
        )
    }

    Scaffold(
        containerColor = CyberPalette.Obsidian,
        floatingActionButton = {
            FloatingActionButton(
                onClick = onCreateNew,
                containerColor = CyberPalette.Cyan,
                contentColor = CyberPalette.Obsidian,
            ) {
                Icon(Icons.Outlined.Add, contentDescription = null)
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.task_list_title),
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            ServerClockPill(serverNowMs = serverNowMs)
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = CyberPalette.Cyan)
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

                state.errorMessage?.let { raw ->
                    item {
                        OfflineErrorCard(
                            error = classifyUiMessage(ctx, raw),
                            onRetry = viewModel::refresh,
                        )
                    }
                }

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
                        CyberCard(
                            modifier = Modifier.clickable { onOpenDetail(task.id) },
                            borderColor = badgeColor.copy(alpha = 0.45f),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(task.name, color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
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
                                }
                                CyberStatusChip(localizedTaskStatus(task.status), badgeColor)
                            }
                            task.lastError?.let { rawErr ->
                                Text(
                                    text = formatErrorBannerText(ctx, rawErr),
                                    color = CyberPalette.Coral,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            task.bookingHold?.let { hold ->
                                val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
                                val holdColor = if ((remSec ?: 999L) <= 60L) CyberPalette.Coral else CyberPalette.Emerald
                                Text(
                                    text = "${hold.summary.serviceNumber} · ${hold.summary.unitLabel} · ${formatDirhamAsTmt(hold.totalDirham)}",
                                    color = holdColor,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                if (remSec != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                                    Text(
                                        text = stringResource(R.string.sniper_hold_expires_in, formatCountdownMmSs(remSec)),
                                        color = if (remSec <= 60L) CyberPalette.Coral else CyberPalette.Amber,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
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
                                            Text(
                                                text = stringResource(if (task.status == TaskStatusDomain.PENDING) R.string.sniper_run else R.string.sniper_retry),
                                                color = CyberPalette.Cyan,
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
                                }
                                if (!isRunning) {
                                    IconButton(onClick = { deleteCandidate = task }) {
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
                }
            }
        }
    }
}
