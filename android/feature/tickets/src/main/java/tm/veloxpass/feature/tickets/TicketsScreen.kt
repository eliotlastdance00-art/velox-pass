package tm.veloxpass.feature.tickets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.formatDirhamAsTmt

@Composable
fun TicketsScreen(
    railLabel: String,
    airLabel: String,
    emptyMessage: String,
    refreshLabel: String,
    onBookReturn: (SchedulePrefill) -> Unit = {},
    viewModel: TicketsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val cloak = LocalGhostCloak.current
    SecureScreenEffect(alwaysSecure = true)

    state.selectedTicket?.let { ticket ->
        TicketQrDialog(ticket = ticket, cloak = cloak, onDismiss = viewModel::closeQrModal)
    }

    state.pdfTicket?.let { ticket ->
        TicketPdfViewerDialog(
            ticket = ticket,
            pages = state.pdfPages,
            loading = state.pdfLoading,
            onSave = viewModel::saveCurrentPdf,
            onShare = viewModel::shareCurrentPdf,
            onDismiss = viewModel::closePdf,
        )
    }

    val visibleTickets = remember(state.tickets, state.dateFilter, state.sortOrder) {
        viewModel.filteredTickets(state)
    }
    val nextTrip = remember(state.tickets) {
        viewModel.nextUpcomingCountdown(state)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            TransportModeSwitcher(
                selected = state.mode,
                railLabel = railLabel,
                airLabel = airLabel,
                onSelect = viewModel::selectMode,
            )
        }
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::refresh, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        tint = CyberPalette.Cyan,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(refreshLabel, color = CyberPalette.Cyan)
                }
                OutlinedButton(onClick = viewModel::toggleSortOrder) {
                    Text(
                        text = stringResource(
                            if (state.sortOrder == TicketSortOrder.SOONEST) {
                                R.string.tickets_sort_soonest
                            } else {
                                R.string.tickets_sort_latest
                            },
                        ),
                        color = CyberPalette.Amber,
                    )
                }
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TicketDateFilter.entries) { filter ->
                    val labelRes = when (filter) {
                        TicketDateFilter.ALL -> R.string.tickets_filter_all
                        TicketDateFilter.UPCOMING -> R.string.tickets_filter_upcoming
                        TicketDateFilter.TODAY -> R.string.tickets_filter_today
                        TicketDateFilter.YESTERDAY -> R.string.tickets_filter_yesterday
                    }
                    FilterChip(
                        selected = state.dateFilter == filter,
                        onClick = { viewModel.setDateFilter(filter) },
                        label = { Text(stringResource(labelRes)) },
                    )
                }
            }
        }

        if (nextTrip != null) {
            item {
                val (pass, eta) = nextTrip
                CyberCard(borderColor = CyberPalette.Emerald.copy(alpha = 0.6f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.Emerald.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = CyberPalette.Emerald,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.tickets_next_dep_fmt, eta),
                                color = CyberPalette.Emerald,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "#${pass.serviceNumber} · ${pass.origin} → ${pass.destination}",
                                color = CyberPalette.TextPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${pass.departureAt} · ${pass.unitAssignment}",
                                color = CyberPalette.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        CyberStatusChip(eta, CyberPalette.Emerald)
                    }
                }
            }
        }

        if (state.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan) }
        }
        if (state.isCachedOffline && visibleTickets.isNotEmpty()) {
            item {
                CyberCard(borderColor = CyberPalette.Amber.copy(alpha = 0.5f)) {
                    Text(
                        text = stringResource(R.string.tickets_cached_offline),
                        color = CyberPalette.Amber,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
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

        if (visibleTickets.isEmpty() && !state.loading) {
            item {
                CyberCard {
                    Text(emptyMessage, color = CyberPalette.TextSecondary)
                }
            }
        } else {
            items(visibleTickets, key = { it.ticketId }) { pass ->
                TicketPassCard(
                    pass = pass,
                    cloak = cloak,
                    onOpenQr = { viewModel.openQrModal(pass) },
                    onOpenPdf = if (!pass.pdfUrl.isNullOrBlank()) ({ viewModel.openPdf(pass) }) else null,
                    onBookReturn = { onBookReturn(viewModel.buildReturnPrefill(pass)) },
                )
            }
        }
    }
}

@Composable
private fun TicketPassCard(
    pass: TicketPassDomain,
    cloak: Boolean,
    onOpenQr: () -> Unit,
    onOpenPdf: (() -> Unit)?,
    onBookReturn: () -> Unit,
) {
    val depClock = remember(pass.departureAt) {
        pass.departureAt.trim().takeLast(5).ifBlank { pass.departureAt }
    }
    val arrClock = remember(pass.arrivalAt) {
        pass.arrivalAt.trim().takeLast(5).ifBlank { pass.arrivalAt }
    }
    val depDate = remember(pass.departureAt) {
        pass.departureAt.trim().dropLast(5).trim()
    }

    CyberCard(
        modifier = Modifier.clickable(onClick = onOpenQr),
        borderColor = CyberPalette.Cyan.copy(alpha = 0.45f),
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
                        .clip(RoundedCornerShape(7.dp))
                        .background(CyberPalette.Cyan.copy(alpha = 0.16f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "#${pass.serviceNumber}",
                        color = CyberPalette.Cyan,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Column {
                    Text(
                        text = "${pass.origin} → ${pass.destination}",
                        color = CyberPalette.TextPrimary,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (cloak) "PNR: ••••••" else "PNR: ${pass.bookingReference}",
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            CyberStatusChip("● ${pass.statusLabel}", CyberPalette.Emerald)
        }

        // Boarding-Pass Time Split Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = depClock,
                    color = CyberPalette.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = pass.origin,
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (depDate.isNotBlank()) {
                    Text(
                        text = depDate,
                        color = CyberPalette.Cyan,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
                    val y = size.height / 2f
                    drawCircle(color = CyberPalette.Cyan, radius = 4f, center = Offset(4f, y))
                    drawLine(
                        color = CyberPalette.Hairline,
                        start = Offset(10f, y),
                        end = Offset(size.width - 10f, y),
                        strokeWidth = 3f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                    )
                    drawCircle(color = CyberPalette.Emerald, radius = 4f, center = Offset(size.width - 4f, y))
                }
                Text(
                    text = stringResource(R.string.tickets_direct_trip),
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = arrClock,
                    color = CyberPalette.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = pass.destination,
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Inner Passenger / Seat / Price Box
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.tickets_passenger_label),
                        color = CyberPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                    Text(
                        text = if (cloak) stringResource(R.string.tickets_passenger_hidden) else pass.passengerName,
                        color = CyberPalette.TextPrimary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = pass.unitAssignment,
                        color = CyberPalette.Cyan,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = formatDirhamAsTmt(pass.totalDirham),
                        color = CyberPalette.Emerald,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Dashed Perforation Divider
        Canvas(modifier = Modifier.fillMaxWidth().height(10.dp)) {
            val y = size.height / 2f
            drawLine(
                color = CyberPalette.Hairline,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(
                onClick = onOpenQr,
                border = BorderStroke(1.dp, CyberPalette.Cyan.copy(alpha = 0.5f)),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.QrCode2, contentDescription = null, tint = CyberPalette.Cyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.tickets_qr_btn),
                    color = CyberPalette.Cyan,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onOpenPdf != null) {
                OutlinedButton(
                    onClick = onOpenPdf,
                    border = BorderStroke(1.dp, CyberPalette.Emerald.copy(alpha = 0.5f)),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = CyberPalette.Emerald, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.tickets_pdf_btn),
                        color = CyberPalette.Emerald,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            OutlinedButton(
                onClick = onBookReturn,
                border = BorderStroke(1.dp, CyberPalette.Amber.copy(alpha = 0.5f)),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = CyberPalette.Amber, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.tickets_book_return),
                    color = CyberPalette.Amber,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
