package tm.veloxpass.feature.sniper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Payment
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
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
import tm.veloxpass.core.designsystem.formatCountdownMmSs
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.designsystem.formatShortDate
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

private enum class LogFilter {
    ALL,
    SUCCESS,
    ERRORS,
}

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

@Composable
private fun MonitorTaskCard(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskLogsModalBottomSheet(
    task: SniperTaskDomain,
    logs: List<TaskLogDomain>,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filter by remember(task.id) { mutableStateOf(LogFilter.ALL) }
    var copiedNotice by remember(task.id) { mutableStateOf(false) }

    val badgeColor = when (task.status) {
        TaskStatusDomain.COMPLETED, TaskStatusDomain.BOOKING_LOCKED -> CyberPalette.Emerald
        TaskStatusDomain.RUNNING, TaskStatusDomain.PAYING -> CyberPalette.Cyan
        TaskStatusDomain.FAILED -> CyberPalette.Coral
        else -> CyberPalette.Amber
    }

    val resolvedLogs = remember(logs, filter, ctx) {
        logs.map { entry ->
            val msg = if (entry.message.startsWith("@err:")) {
                formatErrorBannerText(ctx, entry.message)
            } else {
                entry.message
            }
            val lower = msg.lowercase()
            val isError = entry.message.startsWith("@err:") ||
                lower.contains("error") || lower.contains("fail") || lower.contains("expired") ||
                lower.contains("säwlik") || lower.contains("сбой")
            val isSuccess = lower.contains("locked") || lower.contains("paid") ||
                lower.contains("success") || lower.contains("bron")
            Triple(entry.id, msg, Pair(isError, isSuccess))
        }.filter { (_, _, flags) ->
            when (filter) {
                LogFilter.ALL -> true
                LogFilter.ERRORS -> flags.first
                LogFilter.SUCCESS -> flags.second
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CyberPalette.ElevatedSurface,
        contentColor = CyberPalette.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.sniper_logs_title, task.id),
                        color = CyberPalette.TextPrimary,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = task.name,
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CyberStatusChip(localizedTaskStatus(task.status), badgeColor)
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.btn_close),
                            tint = CyberPalette.TextSecondary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    FilterChip(
                        selected = filter == LogFilter.ALL,
                        onClick = { filter = LogFilter.ALL },
                        label = {
                            Text(
                                text = stringResource(R.string.sniper_logs_filter_all),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    FilterChip(
                        selected = filter == LogFilter.SUCCESS,
                        onClick = { filter = LogFilter.SUCCESS },
                        label = {
                            Text(
                                text = stringResource(R.string.sniper_logs_filter_success),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                    FilterChip(
                        selected = filter == LogFilter.ERRORS,
                        onClick = { filter = LogFilter.ERRORS },
                        label = {
                            Text(
                                text = stringResource(R.string.sniper_logs_filter_error),
                                maxLines = 1,
                                softWrap = false,
                            )
                        },
                    )
                }
                IconButton(
                    onClick = {
                        val payload = resolvedLogs.joinToString("\n") { it.second }
                        clipboard.setText(AnnotatedString(payload))
                        copiedNotice = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.sniper_logs_copy),
                        tint = CyberPalette.Cyan,
                    )
                }
            }

            if (copiedNotice) {
                Text(
                    text = stringResource(R.string.sniper_logs_copied),
                    color = CyberPalette.Emerald,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(CyberPalette.Emerald),
                )
                Text(
                    text = stringResource(R.string.sniper_logs_stream_live),
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                )
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(12.dp),
                color = CyberPalette.Obsidian,
                border = BorderStroke(1.dp, CyberPalette.Hairline),
            ) {
                if (resolvedLogs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sniper_no_logs),
                            color = CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(resolvedLogs, key = { it.first }) { (_, msg, flags) ->
                            val lower = msg.lowercase()
                            val (color, levelTag) = when {
                                flags.first -> CyberPalette.Coral to "ERR"
                                lower.contains("429") || lower.contains("warn") || lower.contains("cooldown") ||
                                    lower.contains("çäklendirme") || lower.contains("пауза") -> CyberPalette.Amber to "WARN"
                                flags.second -> CyberPalette.Emerald to "OK"
                                lower.contains("00:00") || lower.contains("burst") || lower.contains("hüjüm") ||
                                    lower.contains("импульс") -> CyberPalette.Cyan to "BURST"
                                else -> CyberPalette.Cyan to "INFO"
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = CyberPalette.CardSurface,
                                border = BorderStroke(1.dp, color.copy(alpha = 0.28f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(color.copy(alpha = 0.16f))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = levelTag,
                                            color = color,
                                            fontFamily = FontFamily.Monospace,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = msg,
                                        color = if (flags.first || flags.second) color else CyberPalette.TextPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = CyberPalette.Hairline)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onRefresh,
                    border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = CyberPalette.Cyan,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.btn_refresh),
                        color = CyberPalette.Cyan,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberPalette.CardSurface,
                        contentColor = CyberPalette.TextPrimary,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.btn_close),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
