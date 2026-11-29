package tm.veloxpass.feature.tickets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.LocalGhostCloak
import tm.veloxpass.core.designsystem.OfflineErrorCard
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.SecureScreenEffect
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.designsystem.TransportModeSwitcher
import tm.veloxpass.core.designsystem.classifyUiMessage
import tm.veloxpass.core.model.SchedulePrefill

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
                TacticalSecondaryButton(
                    text = refreshLabel,
                    onClick = viewModel::refresh,
                    icon = Icons.Outlined.Refresh,
                    modifier = Modifier.weight(1f).height(38.dp),
                )
                TacticalSecondaryButton(
                    text = stringResource(
                        if (state.sortOrder == TicketSortOrder.SOONEST) {
                            R.string.tickets_sort_soonest
                        } else {
                            R.string.tickets_sort_latest
                        },
                    ),
                    onClick = viewModel::toggleSortOrder,
                    modifier = Modifier.height(38.dp),
                )
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(TicketDateFilter.entries) { filter ->
                    val labelRes = when (filter) {
                        TicketDateFilter.ALL -> R.string.tickets_filter_all
                        TicketDateFilter.UPCOMING -> R.string.tickets_filter_upcoming
                        TicketDateFilter.TODAY -> R.string.tickets_filter_today
                        TicketDateFilter.YESTERDAY -> R.string.tickets_filter_yesterday
                    }
                    val selected = state.dateFilter == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) CyberPalette.ElevatedSurface else Color(0xFF0C0F14))
                            .border(
                                1.dp,
                                if (selected) CyberPalette.BorderStrong else CyberPalette.Hairline,
                                RoundedCornerShape(7.dp),
                            )
                            .clickable { viewModel.setDateFilter(filter) }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(labelRes),
                            color = if (selected) CyberPalette.TextPrimary else CyberPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (nextTrip != null) {
            item {
                val (pass, eta) = nextTrip
                CyberCard(borderColor = CyberPalette.Hairline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(CyberPalette.ElevatedSurface),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Timer,
                                contentDescription = null,
                                tint = CyberPalette.Emerald,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.tickets_next_dep_fmt, eta),
                                color = CyberPalette.Emerald,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "#${pass.serviceNumber} · ${pass.origin} → ${pass.destination}",
                                color = CyberPalette.TextPrimary,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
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
