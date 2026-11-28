package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
                            modifier = Modifier.clickable { viewModel.openLogs(task) },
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
                                    Text(
                                        text = task.name,
                                        color = CyberPalette.TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(CyberPalette.ElevatedSurface.copy(alpha = 0.65f))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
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
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    if (isRunning) {
                                        OutlinedButton(onClick = { viewModel.stopTask(task.id) }) {
                                            Text(
                                                text = stringResource(R.string.sniper_stop),
                                                color = CyberPalette.Coral,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    } else if (task.status == TaskStatusDomain.PENDING || task.status == TaskStatusDomain.FAILED || task.status == TaskStatusDomain.CANCELLED) {
                                        OutlinedButton(onClick = {
                                            if (task.status == TaskStatusDomain.PENDING) viewModel.startTask(task.id)
                                            else viewModel.retryTask(task.id)
                                        }) {
                                            Text(
                                                text = stringResource(if (task.status == TaskStatusDomain.PENDING) R.string.sniper_run else R.string.sniper_retry),
                                                color = CyberPalette.Cyan,
                                                maxLines = 1,
                                                softWrap = false,
                                            )
                                        }
                                    }
                                    task.bookingHold?.let { hold ->
                                        if (task.status == TaskStatusDomain.BOOKING_LOCKED) {
                                            Button(
                                                onClick = { onOpenCheckout(hold) },
                                                colors = ButtonDefaults.buttonColors(containerColor = CyberPalette.Emerald),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.sniper_pay),
                                                    color = CyberPalette.Obsidian,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onOpenDetail(task.id) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.MoreHoriz,
                                            contentDescription = stringResource(R.string.sniper_details_btn),
                                            tint = CyberPalette.TextSecondary,
                                        )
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
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(resolvedLogs, key = { it.first }) { (_, msg, flags) ->
                            val lower = msg.lowercase()
                            val color = when {
                                flags.first -> CyberPalette.Coral
                                lower.contains("429") || lower.contains("warn") || lower.contains("cooldown") ||
                                    lower.contains("çäklendirme") || lower.contains("пауза") -> CyberPalette.Amber
                                flags.second -> CyberPalette.Emerald
                                lower.contains("00:00") || lower.contains("burst") || lower.contains("hüjüm") ||
                                    lower.contains("импульс") -> CyberPalette.Cyan
                                else -> CyberPalette.TextSecondary
                            }
                            Text(
                                text = "• $msg",
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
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
