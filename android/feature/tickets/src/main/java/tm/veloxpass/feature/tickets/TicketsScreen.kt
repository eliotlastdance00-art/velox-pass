package tm.veloxpass.feature.tickets

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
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
                    Text("↻ $refreshLabel", color = CyberPalette.Cyan)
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stringResource(R.string.tickets_next_dep_fmt, eta), color = CyberPalette.Emerald, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            Text("#${pass.serviceNumber} · ${pass.origin} → ${pass.destination}", color = CyberPalette.TextPrimary, fontWeight = FontWeight.Bold)
                            Text("${pass.departureAt} · ${pass.unitAssignment}", color = CyberPalette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        CyberStatusChip(eta, CyberPalette.Emerald)
                    }
                }
            }
        }

        if (state.loading) {
            item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = CyberPalette.Cyan) }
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
    CyberCard(
        modifier = Modifier.clickable(onClick = onOpenQr),
        borderColor = CyberPalette.Cyan.copy(alpha = 0.4f),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${pass.serviceNumber} · ${pass.origin} → ${pass.destination}",
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            CyberStatusChip(pass.statusLabel, CyberPalette.Emerald)
        }
        Text(
            text = "${pass.departureAt} → ${pass.arrivalAt}",
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (cloak) "PASSENGER HIDDEN" else pass.passengerName,
                color = CyberPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = pass.unitAssignment,
                color = CyberPalette.Cyan,
                fontWeight = FontWeight.Bold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (cloak) "REF: ••••••" else "REF: ${pass.bookingReference}",
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
            )
            Text(
                text = formatDirhamAsTmt(pass.totalDirham),
                color = CyberPalette.Emerald,
                fontWeight = FontWeight.Bold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = onOpenQr) {
                Text("QR", color = CyberPalette.Cyan)
            }
            if (onOpenPdf != null) {
                OutlinedButton(onClick = onOpenPdf) {
                    Text("PDF", color = CyberPalette.Emerald)
                }
            }
            OutlinedButton(onClick = onBookReturn, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.tickets_book_return), color = CyberPalette.Amber)
            }
        }
    }
}

@Composable
private fun TicketPdfViewerDialog(
    ticket: TicketPassDomain,
    pages: List<Bitmap>,
    loading: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = "PDF · ${ticket.bookingReference}",
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (loading) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = CyberPalette.Cyan)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(pages) { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Ticket PDF Page",
                            contentScale = ContentScale.FillWidth,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onSave, enabled = !loading && pages.isNotEmpty()) {
                    Text(stringResource(R.string.tickets_save), color = CyberPalette.Emerald)
                }
                TextButton(onClick = onShare, enabled = !loading && pages.isNotEmpty()) {
                    Text(stringResource(R.string.tickets_share), color = CyberPalette.Cyan)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.TextSecondary)
            }
        },
    )
}

@Composable
private fun TicketQrDialog(
    ticket: TicketPassDomain,
    cloak: Boolean,
    onDismiss: () -> Unit,
) {
    val qrBitmap = remember(ticket.qrPayload) {
        generateQrBitmap(ticket.qrPayload.ifBlank { ticket.bookingReference })
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CyberPalette.CardSurface,
        title = {
            Text(
                text = "${ticket.serviceNumber} · ${ticket.origin} → ${ticket.destination}",
                color = CyberPalette.TextPrimary,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = androidx.compose.ui.graphics.Color.White,
                    border = BorderStroke(2.dp, CyberPalette.Cyan),
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "Boarding QR",
                            modifier = Modifier
                                .padding(12.dp)
                                .size(210.dp),
                        )
                    }
                }
                Text(
                    text = if (cloak) "••••••" else "${ticket.passengerName} · ${ticket.unitAssignment}",
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = ticket.departureAt,
                    color = CyberPalette.Cyan,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.sniper_cancel), color = CyberPalette.Cyan)
            }
        },
    )
}

private fun generateQrBitmap(payload: String, sizePx: Int = 512): Bitmap? {
    return runCatching {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}
