package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberField
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.ServerClockPill
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSectionLabel
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.designsystem.SecureScreenEffect

@Composable
fun TasksMonitorScreen(
    emptyMessage: String,
    onCreateNew: () -> Unit,
    onOpenDetail: (Long) -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    viewModel: TasksMonitorViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val runningIds by viewModel.runningTaskIds.collectAsStateWithLifecycle()
    val awaitingOtpId by viewModel.awaitingOtpTaskId.collectAsStateWithLifecycle()

    // Task cards show passenger names and the OTP entry lives here.
    SecureScreenEffect(alwaysSecure = true)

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
        DeleteTaskConfirmDialog(
            taskId = task.id,
            onConfirm = { viewModel.deleteTask(task.id); deleteCandidate = null },
            onDismiss = { deleteCandidate = null },
        )
    }
    Scaffold(
        containerColor = CyberPalette.Obsidian,
        floatingActionButton = {
            TacticalPrimaryButton(stringResource(R.string.sniper_new_task), onCreateNew, icon = Icons.Outlined.Add)
        },
    ) { innerPadding ->
        TasksMonitorBody(
            modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
            state = state,
            runningIds = runningIds,
            awaitingOtpId = awaitingOtpId,
            otpInput = otpInput,
            onOtpInputChange = { otpInput = it.filter(Char::isDigit).take(8) },
            onSubmitOtp = { tid -> if (viewModel.submitManualBankOtp(tid, otpInput)) otpInput = "" },
            showCompleted = showCompleted,
            onToggleCompleted = { showCompleted = !showCompleted },
            nowEpochSec = nowEpochSec,
            serverNowMs = serverNowMs,
            emptyMessage = emptyMessage,
            viewModel = viewModel,
            onOpenDetail = onOpenDetail,
            onOpenCheckout = onOpenCheckout,
            onRequestDelete = { deleteCandidate = it },
        )
    }
}

@Composable
private fun TasksMonitorBody(
    modifier: Modifier,
    state: TasksMonitorUiState,
    runningIds: Set<Long>,
    awaitingOtpId: Long?,
    otpInput: String,
    onOtpInputChange: (String) -> Unit,
    onSubmitOtp: (Long) -> Unit,
    showCompleted: Boolean,
    onToggleCompleted: () -> Unit,
    nowEpochSec: Long,
    serverNowMs: Long,
    emptyMessage: String,
    viewModel: TasksMonitorViewModel,
    onOpenDetail: (Long) -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onRequestDelete: (SniperTaskDomain) -> Unit,
) {
    val ctx = LocalContext.current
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

    Box(modifier = modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { MonitorHeaderBar(serverNowMs = serverNowMs, onRefresh = viewModel::refresh) }
            if (state.tasks.isNotEmpty()) {
                item { TacticalSectionLabel(stringResource(R.string.sniper_active_tasks_hdr, activeTasks.size)) }
            }
            if (awaitingOtpId != null) {
                item { ManualBankOtpCard(awaitingOtpId, otpInput, onOtpInputChange) { onSubmitOtp(awaitingOtpId) } }
            }
            state.errorMessage?.let { raw ->
                item { OfflineErrorCard(error = classifyUiMessage(ctx, raw), onRetry = viewModel::refresh) }
            }
            if (state.tasks.isEmpty() && !state.loading) {
                item { CyberCard { Text(emptyMessage, color = CyberPalette.TextSecondary) } }
            } else {
                monitorTaskListItems(
                    activeTasks = activeTasks,
                    completedTasks = completedTasks,
                    runningIds = runningIds,
                    showCompleted = showCompleted,
                    onToggleCompleted = onToggleCompleted,
                    nowEpochSec = nowEpochSec,
                    viewModel = viewModel,
                    onOpenDetail = onOpenDetail,
                    onOpenCheckout = onOpenCheckout,
                    onRequestDelete = onRequestDelete,
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.monitorTaskListItems(
    activeTasks: List<SniperTaskDomain>,
    completedTasks: List<SniperTaskDomain>,
    runningIds: Set<Long>,
    showCompleted: Boolean,
    onToggleCompleted: () -> Unit,
    nowEpochSec: Long,
    viewModel: TasksMonitorViewModel,
    onOpenDetail: (Long) -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onRequestDelete: (SniperTaskDomain) -> Unit,
) {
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
            onRequestDelete = { onRequestDelete(task) },
        )
    }
    if (completedTasks.isNotEmpty()) {
        item { CompletedTasksToggleHeader(completedTasks.size, showCompleted, onToggleCompleted) }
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
                    onRequestDelete = { onRequestDelete(task) },
                )
            }
        }
    }
}

@Composable
private fun MonitorHeaderBar(
    serverNowMs: Long,
    onRefresh: () -> Unit,
) {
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
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            ServerClockPill(serverNowMs = serverNowMs)
        }
        TacticalIconButton(
            icon = Icons.Outlined.Refresh,
            contentDescription = stringResource(R.string.btn_refresh),
            onClick = onRefresh,
        )
    }
}

@Composable
private fun ManualBankOtpCard(
    taskId: Long,
    otpInput: String,
    onOtpInputChange: (String) -> Unit,
    onSubmit: () -> Unit,
) {
    CyberCard(borderColor = CyberPalette.Amber) {
        Text(
            text = stringResource(R.string.sniper_otp_needed, taskId),
            color = CyberPalette.Amber,
            fontWeight = FontWeight.Bold,
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            CyberField(
                value = otpInput,
                onValueChange = onOtpInputChange,
                label = "OTP",
                placeholder = "000000",
                monospace = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f),
            )
            TacticalPrimaryButton(
                text = stringResource(R.string.sniper_send),
                onClick = onSubmit,
                enabled = otpInput.length >= 4,
                containerColor = CyberPalette.Amber,
            )
        }
    }
}

@Composable
private fun CompletedTasksToggleHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sniper_completed_tasks_hdr, count),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Icon(
                imageVector = if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = CyberPalette.TextSecondary,
            )
        }
    }
}

@Composable
private fun DeleteTaskConfirmDialog(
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
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Coral),
            ) {
                Text(
                    text = stringResource(R.string.sniper_delete),
                    color = CyberPalette.Obsidian,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}
