package tm.veloxpass.feature.sniper

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalIconButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.formatErrorBannerText
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain

private enum class LogFilter {
    ALL,
    SUCCESS,
    ERRORS,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TaskLogsModalBottomSheet(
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
        containerColor = CyberPalette.CardSurface,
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
                        fontWeight = FontWeight.SemiBold,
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
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CyberStatusChip(localizedTaskStatus(task.status), badgeColor)
                    TacticalIconButton(
                        icon = Icons.Outlined.Close,
                        contentDescription = stringResource(R.string.btn_close),
                        onClick = onDismiss,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(CyberPalette.Obsidian)
                        .border(1.dp, CyberPalette.Hairline, RoundedCornerShape(9.dp))
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    LogFilterSegment(
                        label = stringResource(R.string.sniper_logs_filter_all),
                        selected = filter == LogFilter.ALL,
                        onClick = { filter = LogFilter.ALL },
                        modifier = Modifier.weight(1f),
                    )
                    LogFilterSegment(
                        label = stringResource(R.string.sniper_logs_filter_success),
                        selected = filter == LogFilter.SUCCESS,
                        onClick = { filter = LogFilter.SUCCESS },
                        modifier = Modifier.weight(1f),
                    )
                    LogFilterSegment(
                        label = stringResource(R.string.sniper_logs_filter_error),
                        selected = filter == LogFilter.ERRORS,
                        onClick = { filter = LogFilter.ERRORS },
                        modifier = Modifier.weight(1f),
                    )
                }
                TacticalIconButton(
                    icon = Icons.Outlined.ContentCopy,
                    contentDescription = stringResource(R.string.sniper_logs_copy),
                    onClick = {
                        val payload = resolvedLogs.joinToString("\n") { it.second }
                        clipboard.setText(AnnotatedString(payload))
                        copiedNotice = true
                    },
                    tint = if (copiedNotice) CyberPalette.Emerald else CyberPalette.TextSecondary,
                )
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
                shape = RoundedCornerShape(10.dp),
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
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(resolvedLogs, key = { it.first }) { (_, msg, flags) ->
                            val lower = msg.lowercase()
                            val (color, levelTag) = when {
                                flags.first -> CyberPalette.Coral to "ERR"
                                lower.contains("429") || lower.contains("warn") || lower.contains("cooldown") ||
                                    lower.contains("çäklendirme") || lower.contains("пауза") -> {
                                    CyberPalette.Amber to "WARN"
                                }
                                flags.second -> CyberPalette.Emerald to "OK"
                                lower.contains("00:00") || lower.contains("burst") || lower.contains("hüjüm") ||
                                    lower.contains("импульс") -> CyberPalette.Cyan to "BURST"
                                else -> CyberPalette.TextSecondary to "INFO"
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(CyberPalette.CardSurface)
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = levelTag.padEnd(5, ' '),
                                    color = color,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = msg,
                                    color = if (flags.first) CyberPalette.Coral else CyberPalette.TextPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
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
                TacticalSecondaryButton(
                    text = stringResource(R.string.btn_refresh),
                    onClick = onRefresh,
                    icon = Icons.Outlined.Refresh,
                    modifier = Modifier.weight(1f),
                )
                TacticalSecondaryButton(
                    text = stringResource(R.string.btn_close),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun LogFilterSegment(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) CyberPalette.ElevatedSurface else Color.Transparent)
            .then(
                if (selected) Modifier.border(1.dp, CyberPalette.BorderStrong, RoundedCornerShape(6.dp))
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
