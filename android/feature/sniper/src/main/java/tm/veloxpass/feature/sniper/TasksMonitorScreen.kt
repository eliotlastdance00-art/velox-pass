package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain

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
    var showCompleted by remember { mutableStateOf(true) }
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
    var serverNowMs by remember { mutableLongStateOf(viewModel.currentServerNowMs()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            serverNowMs = viewModel.currentServerNowMs()
            delay(1_000L)
        }
    }

    state.selectedTaskForLogs?.let { taskForLogs ->
        TaskLogsModalBottomSheet(
            task = taskForLogs,
            logs = state.selectedLogs,
            onRefresh = { viewModel.openLogsById(taskForLogs.id) },
            onDismiss = viewModel::closeLogs,
        )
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
            ExtendedFloatingActionButton(
                onClick = onCreateNew,
                containerColor = CyberPalette.Cyan,
                contentColor = CyberPalette.Obsidian,
                shape = RoundedCornerShape(28.dp),
                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                text = {
                    Text(
                        text = stringResource(R.string.sniper_new_task),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                },
            )
        },
    ) { innerPadding ->
        val activeTasks = remember(state.tasks) {
            state.tasks.filter {
                it.status != TaskStatusDomain.COMPLETED && it.status != TaskStatusDomain.CANCELLED
            }
        }
        val completedTasks = remember(state.tasks) {
            state.tasks.filter {
                it.status == TaskStatusDomain.COMPLETED || it.status == TaskStatusDomain.CANCELLED
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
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
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(
                                text = stringResource(R.string.task_list_title),
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            ServerClockPill(serverNowMs = serverNowMs)
                        }
                        IconButton(onClick = viewModel::refresh) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, tint = CyberPalette.Cyan)
                        }
                    }
                }

                if (state.tasks.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.sniper_active_tasks_hdr, activeTasks.size),
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            CyberStatusChip(
                                label = "● ${stringResource(R.string.sniper_bot_online)}",
                                color = CyberPalette.Emerald,
                            )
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
                    items(activeTasks, key = { it.id }) { task ->
                        val isRunning = runningIds.contains(task.id) || task.status == TaskStatusDomain.RUNNING
                        MonitorTaskCard(
                            task = task,
                            isRunning = isRunning,
                            nowEpochSec = nowEpochSec,
                            onOpenLogs = { viewModel.openLogs(task) },
                            onStart = { viewModel.startTask(task.id) },
                            onRetry = { viewModel.retryTask(task.id) },
                            onStop = { viewModel.stopTask(task.id) },
                            onOpenCheckout = onOpenCheckout,
                            onOpenDetail = { onOpenDetail(task.id) },
                            onRequestDelete = { deleteCandidate = task },
                        )
                    }
                    if (completedTasks.isNotEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = CyberPalette.CardSurface,
                                border = BorderStroke(1.dp, CyberPalette.Hairline),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showCompleted = !showCompleted },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.sniper_completed_tasks_hdr, completedTasks.size),
                                        color = CyberPalette.TextSecondary,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Icon(
                                        imageVector = if (showCompleted) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                        contentDescription = null,
                                        tint = CyberPalette.TextSecondary,
                                    )
                                }
                            }
                        }
                        if (showCompleted) {
                            items(completedTasks, key = { it.id }) { task ->
                                MonitorTaskCard(
                                    task = task,
                                    isRunning = false,
                                    nowEpochSec = nowEpochSec,
                                    onOpenLogs = { viewModel.openLogs(task) },
                                    onStart = { viewModel.startTask(task.id) },
                                    onRetry = { viewModel.retryTask(task.id) },
                                    onStop = { viewModel.stopTask(task.id) },
                                    onOpenCheckout = onOpenCheckout,
                                    onOpenDetail = { onOpenDetail(task.id) },
                                    onRequestDelete = { deleteCandidate = task },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
