package tm.veloxpass.feature.sniper

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalSectionLabel
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain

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
    var otpInput by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var nowEpochSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000L) }

    BackHandler(onBack = onBack)
    LaunchedEffect(taskId) { viewModel.openLogsById(taskId) }
    LaunchedEffect(taskId) {
        while (true) {
            nowEpochSec = System.currentTimeMillis() / 1000L
            delay(1_000L)
        }
    }

    val task = state.tasks.firstOrNull { it.id == taskId } ?: state.selectedTaskForLogs
    if (confirmDelete && task != null) {
        TaskDeleteConfirmDialog(
            taskId = task.id,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteTask(task.id)
                onBack()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (task == null) {
        TaskDetailEmptyScaffold(taskId = taskId, onBack = onBack)
        return
    }

    TaskDetailContentList(
        task = task,
        logs = state.selectedLogs,
        isRunning = runningIds.contains(task.id) || task.status == TaskStatusDomain.RUNNING,
        awaitingOtp = awaitingOtpId == task.id,
        nowEpochSec = nowEpochSec,
        language = language,
        otpInput = otpInput,
        onOtpChange = { otpInput = it.filter(Char::isDigit).take(8) },
        onSubmitOtp = { if (viewModel.submitManualBankOtp(task.id, otpInput)) otpInput = "" },
        onBack = onBack,
        onRefresh = { viewModel.openLogsById(task.id) },
        onStop = { viewModel.stopTask(task.id) },
        onStartOrRetry = {
            if (task.status == TaskStatusDomain.PENDING) {
                viewModel.startTask(task.id)
            } else {
                viewModel.retryTask(task.id)
            }
        },
        onOpenCheckout = onOpenCheckout,
        onClone = { onCloneTask(viewModel.buildClonePrefill(task)) },
        onBookReturn = { onBookReturn(viewModel.buildReturnPrefill(task)) },
        onRequestDelete = { confirmDelete = true },
    )
}

@Composable
private fun TaskDetailEmptyScaffold(taskId: Long, onBack: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TacticalIconButton(
                icon = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = stringResource(R.string.sniper_back),
                onClick = onBack,
                tint = CyberPalette.TextPrimary,
            )
            Text(
                text = stringResource(R.string.sniper_detail_title, taskId),
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun TaskDetailContentList(
    task: SniperTaskDomain,
    logs: List<TaskLogDomain>,
    isRunning: Boolean,
    awaitingOtp: Boolean,
    nowEpochSec: Long,
    language: AppLanguage,
    otpInput: String,
    onOtpChange: (String) -> Unit,
    onSubmitOtp: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onStop: () -> Unit,
    onStartOrRetry: () -> Unit,
    onOpenCheckout: (BookingHoldDomain) -> Unit,
    onClone: () -> Unit,
    onBookReturn: () -> Unit,
    onRequestDelete: () -> Unit,
) {
    val ctx = LocalContext.current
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
            TaskDetailHeaderRow(
                task = task,
                statusColor = statusColor,
                onBack = onBack,
                onRefresh = onRefresh,
            )
        }
        item {
            TaskDetailActionCard(
                task = task,
                isRunning = isRunning,
                language = language,
                ctx = ctx,
                onStop = onStop,
                onStartOrRetry = onStartOrRetry,
                onOpenCheckout = onOpenCheckout,
                onClone = onClone,
                onBookReturn = onBookReturn,
                onRequestDelete = onRequestDelete,
            )
        }
        task.bookingHold?.let { hold ->
            val remSec = hold.expiresAtUnix?.let { (it - nowEpochSec).coerceAtLeast(0L) }
            if (remSec != null && task.status == TaskStatusDomain.BOOKING_LOCKED) {
                item { TaskDetailHoldTimerBanner(remSec = remSec) }
            }
            item { BookedTicketSummaryCard(hold = hold) }
        }
        if (awaitingOtp) {
            item {
                TaskDetailOtpCard(
                    taskId = task.id,
                    otpInput = otpInput,
                    onOtpChange = onOtpChange,
                    onSubmitOtp = onSubmitOtp,
                )
            }
        }
        item { TacticalSectionLabel(text = stringResource(R.string.sniper_logs_title, task.id)) }
        if (logs.isEmpty()) {
            item {
                CyberCard {
                    Text(stringResource(R.string.sniper_no_logs), color = CyberPalette.TextSecondary)
                }
            }
        } else {
            items(logs, key = { it.id }) { log -> TaskDetailLogRow(log = log, ctx = ctx) }
        }
    }
}
