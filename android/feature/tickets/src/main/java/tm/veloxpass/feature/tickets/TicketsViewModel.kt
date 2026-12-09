package tm.veloxpass.feature.tickets

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SettingsStore
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import javax.inject.Inject

enum class TicketDateFilter {
    ALL,
    UPCOMING,
    TODAY,
    YESTERDAY,
}

enum class TicketSortOrder {
    SOONEST,
    LATEST,
}

data class TicketsUiState(
    val mode: TransportVertical = TransportVertical.RAIL,
    val tickets: List<TicketPassDomain> = emptyList(),
    val dateFilter: TicketDateFilter = TicketDateFilter.ALL,
    val sortOrder: TicketSortOrder = TicketSortOrder.SOONEST,
    val selectedTicket: TicketPassDomain? = null,
    val pdfTicket: TicketPassDomain? = null,
    val pdfPages: List<Bitmap> = emptyList(),
    val pdfFile: File? = null,
    val pdfLoading: Boolean = false,
    val loading: Boolean = false,
    val isCachedOffline: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class TicketsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val settings: SettingsStore,
) : ViewModel() {

    private val ashgabatZone = ZoneId.of("Asia/Ashgabat")
    private val stations: List<StationItem> by lazy { repo.allStations() }

    private val _uiState = MutableStateFlow(
        TicketsUiState(
            tickets = settings.getCachedTickets(TransportVertical.RAIL),
        ),
    )
    val uiState: StateFlow<TicketsUiState> = _uiState.asStateFlow()

    init {
        refresh()
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        val cached = settings.getCachedTickets(mode)
        _uiState.update {
            it.copy(
                mode = mode,
                tickets = cached,
                isCachedOffline = cached.isNotEmpty(),
                errorMessage = null,
            )
        }
        refresh()
    }

    fun setDateFilter(f: TicketDateFilter) = _uiState.update { it.copy(dateFilter = f) }

    fun toggleSortOrder() {
        _uiState.update {
            val next = if (it.sortOrder == TicketSortOrder.SOONEST) TicketSortOrder.LATEST else TicketSortOrder.SOONEST
            it.copy(sortOrder = next)
        }
    }

    fun refresh() {
        val mode = _uiState.value.mode
        viewModelScope.launch {
            _uiState.update { it.copy(loading = true, errorMessage = null) }
            repo.listTickets(mode)
                .onSuccess { list ->
                    settings.saveCachedTickets(mode, list)
                    _uiState.update {
                        it.copy(loading = false, tickets = list, isCachedOffline = false)
                    }
                    if (mode == TransportVertical.RAIL) {
                        preCacheRailPdfs(list)
                    }
                }
                .onFailure { err ->
                    val cached = _uiState.value.tickets.ifEmpty { settings.getCachedTickets(mode) }
                    // Offline is exactly when the PDF must already be on disk.
                    if (mode == TransportVertical.RAIL && cached.isNotEmpty()) {
                        preCacheRailPdfs(cached)
                    }
                    _uiState.update {
                        it.copy(
                            loading = false,
                            tickets = cached,
                            isCachedOffline = cached.isNotEmpty(),
                            errorMessage = classifyFfiError(err).message,
                        )
                    }
                }
        }
    }

    private companion object {
        /** Upper bound on offline ticket PDFs kept on the device. */
        const val MAX_OFFLINE_PDFS = 12
    }

    private fun preCacheRailPdfs(list: List<TicketPassDomain>) {
        viewModelScope.launch(Dispatchers.IO) {
            // A gate needs the file, not the network: keep every upcoming ticket.
            list.take(MAX_OFFLINE_PDFS).forEach { pass ->
                val url = pass.pdfUrl ?: return@forEach
                val file = TicketsPdfHelper.pdfCacheFile(context, pass.ticketId)
                if (!file.exists() || file.length() == 0L) {
                    repo.downloadRailTicketPdf(url).onSuccess { bytes ->
                        runCatching { file.writeBytes(bytes) }
                    }
                }
            }
        }
    }

    fun openPdf(ticket: TicketPassDomain) {
        val url = ticket.pdfUrl ?: return
        _uiState.update { it.copy(pdfTicket = ticket, pdfLoading = true, pdfPages = emptyList(), pdfFile = null) }
        viewModelScope.launch {
            val file = TicketsPdfHelper.pdfCacheFile(context, ticket.ticketId)
            val ready = withContext(Dispatchers.IO) {
                if (file.exists() && file.length() > 0L) {
                    Result.success(file)
                } else {
                    repo.downloadRailTicketPdf(url).mapCatching { bytes ->
                        file.writeBytes(bytes)
                        file
                    }
                }
            }
            ready.onSuccess { f ->
                val pages = withContext(Dispatchers.IO) {
                    runCatching { TicketsPdfHelper.renderPdfPages(f) }.getOrDefault(emptyList())
                }
                _uiState.update { it.copy(pdfLoading = false, pdfFile = f, pdfPages = pages) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(pdfTicket = null, pdfLoading = false, errorMessage = classifyFfiError(err).message)
                }
            }
        }
    }

    fun closePdf() {
        _uiState.update { it.copy(pdfTicket = null, pdfPages = emptyList(), pdfFile = null, pdfLoading = false) }
    }

    fun shareCurrentPdf() {
        val file = _uiState.value.pdfFile ?: return
        val ticket = _uiState.value.pdfTicket ?: return
        runCatching {
            TicketsPdfHelper.sharePdf(context, file, "VeloxPass ${ticket.bookingReference}")
        }
    }

    fun saveCurrentPdf() {
        val file = _uiState.value.pdfFile ?: return
        val ticket = _uiState.value.pdfTicket ?: return
        val name = "velox_${ticket.bookingReference}_${ticket.ticketId}.pdf"
        TicketsPdfHelper.saveToDownloads(context, file, name)
            .onSuccess { saved ->
                Toast.makeText(context, "Saved: $saved", Toast.LENGTH_SHORT).show()
            }
            .onFailure { err ->
                Toast.makeText(context, err.message ?: "Save failed", Toast.LENGTH_SHORT).show()
            }
    }

    fun openQrModal(ticket: TicketPassDomain) = _uiState.update { it.copy(selectedTicket = ticket) }
    fun closeQrModal() = _uiState.update { it.copy(selectedTicket = null) }

    fun filteredTickets(st: TicketsUiState): List<TicketPassDomain> {
        val today = LocalDate.now(ashgabatZone)
        val filtered = st.tickets.filter { pass ->
            val d = extractDate(pass.departureAt)
            when (st.dateFilter) {
                TicketDateFilter.ALL -> true
                TicketDateFilter.TODAY -> d == today
                TicketDateFilter.YESTERDAY -> d == today.minusDays(1)
                TicketDateFilter.UPCOMING -> d == null || !d.isBefore(today)
            }
        }
        val withSortKeys = filtered.map { pass ->
            pass to (parseDepartureDateTime(pass.departureAt) ?: LocalDateTime.MAX)
        }
        return when (st.sortOrder) {
            TicketSortOrder.SOONEST ->
                withSortKeys
                    .sortedWith(
                        compareBy<Pair<TicketPassDomain, LocalDateTime>> { it.second }
                            .thenBy { it.first.departureAt },
                    )
                    .map { it.first }
            TicketSortOrder.LATEST ->
                withSortKeys
                    .sortedWith(
                        compareByDescending<Pair<TicketPassDomain, LocalDateTime>> { it.second }
                            .thenByDescending { it.first.departureAt },
                    )
                    .map { it.first }
        }
    }

    fun nextUpcomingCountdown(st: TicketsUiState): Pair<TicketPassDomain, String>? {
        val now = LocalDateTime.now(ashgabatZone)
        val next = st.tickets.mapNotNull { t ->
            val dt = parseDepartureDateTime(t.departureAt)
            if (dt != null && dt.isAfter(now)) t to dt else null
        }.minByOrNull { it.second } ?: return null
        val mins = ChronoUnit.MINUTES.between(now, next.second).coerceAtLeast(0L)
        val label = if (mins >= 60L) "${mins / 60}h ${mins % 60}m" else "${mins}m"
        return next.first to label
    }

    fun buildReturnPrefill(ticket: TicketPassDomain): SchedulePrefill {
        val lang = repo.language.value
        val originStation = stations.firstOrNull {
            it.titleTm.equals(ticket.destination, true) ||
                it.titleRu.equals(ticket.destination, true) ||
                it.titleEn.equals(ticket.destination, true)
        }
        val destStation = stations.firstOrNull {
            it.titleTm.equals(ticket.origin, true) ||
                it.titleRu.equals(ticket.origin, true) ||
                it.titleEn.equals(ticket.origin, true)
        }
        val baseDate = extractDate(ticket.departureAt) ?: LocalDate.now(ashgabatZone)
        return SchedulePrefill(
            mode = ticket.mode,
            originId = originStation?.id?.toString() ?: "",
            originLabel = originStation?.localizedTitle(lang) ?: ticket.destination,
            destinationId = destStation?.id?.toString() ?: "",
            destinationLabel = destStation?.localizedTitle(lang) ?: ticket.origin,
            travelDateIso = baseDate.plusDays(1).toString(),
        )
    }

    private fun extractDate(departureAt: String): LocalDate? {
        val dateToken = departureAt.trim().split(' ', 'T').firstOrNull().orEmpty()
        val iso = PassengerRules.normalizeToIsoDate(dateToken) ?: return null
        return PassengerRules.parseIsoDate(iso)
    }

    private fun parseDepartureDateTime(departureAt: String): LocalDateTime? {
        val parts = departureAt.trim().split(Regex("\\s+|T"), limit = 2)
        val date = PassengerRules.normalizeToIsoDate(parts.getOrNull(0).orEmpty())
            ?.let(PassengerRules::parseIsoDate)
            ?: return null
        val hm = parts.getOrNull(1)?.take(5)?.let(PassengerRules::normalizeTimeHm)
        val time = hm?.let { runCatching { LocalTime.parse(it) }.getOrNull() } ?: LocalTime.MIDNIGHT
        return LocalDateTime.of(date, time)
    }
}
