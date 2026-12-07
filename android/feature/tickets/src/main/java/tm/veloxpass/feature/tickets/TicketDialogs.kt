package tm.veloxpass.feature.tickets

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TravelDayCompanion
import tm.veloxpass.core.model.formatMoneyAmount
import java.io.File

@Composable
internal fun TicketPdfViewerDialog(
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
                Text(stringResource(R.string.btn_close), color = CyberPalette.TextSecondary)
            }
        },
    )
}

@Composable
internal fun TicketQrDialog(
    ticket: TicketPassDomain,
    cloak: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    GateBrightnessEffect()
    val qrBitmap = remember(ticket.qrPayload) {
        generateQrBitmap(ticket.qrPayload.ifBlank { ticket.bookingReference })
    }
    val hasCalendarIcs = remember(ticket) { TravelDayCompanion.buildTicketIcs(ticket) != null }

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
            TicketQrBody(ticket = ticket, cloak = cloak, qrBitmap = qrBitmap)
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (hasCalendarIcs) {
                    TextButton(onClick = { exportTicketCalendar(context, ticket) }) {
                        Text(stringResource(R.string.tickets_calendar_ics_btn), color = CyberPalette.Emerald)
                    }
                }
                TextButton(onClick = { shareTicketSummary(context, ticket, cloak) }) {
                    Text(stringResource(R.string.tickets_share_summary_btn), color = CyberPalette.Cyan)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_close), color = CyberPalette.Cyan)
            }
        },
    )
}

@Composable
private fun TicketQrBody(
    ticket: TicketPassDomain,
    cloak: Boolean,
    qrBitmap: Bitmap?,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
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
                    modifier = Modifier.padding(12.dp).size(200.dp),
                )
            }
        }
        Text(
            text = stringResource(R.string.tickets_gate_bright_hint),
            color = CyberPalette.Emerald,
            style = MaterialTheme.typography.labelSmall,
        )
        Text(
            text = if (cloak) {
                stringResource(R.string.tickets_pnr_masked)
            } else {
                stringResource(R.string.tickets_pnr_fmt, ticket.bookingReference)
            },
            color = CyberPalette.Cyan,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
        )
        val label = if (cloak) {
            "••••••"
        } else {
            val name = ticket.passengerName.ifBlank { ticket.bookingReference }
            "$name · ${ticket.unitAssignment}"
        }
        Text(text = label, color = CyberPalette.TextPrimary, fontWeight = FontWeight.SemiBold)
        val amountText = formatMoneyAmount(
            ticket.totalDirham,
            ticket.currency,
            ticket.displayAmountMinor,
        )
        Text(
            text = "${ticket.departureAt} · $amountText",
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        if (ticket.mode == TransportVertical.AIR) {
            AirFareRulesCard(ticket = ticket)
        }
    }
}

@Composable
private fun GateBrightnessEffect() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        val prevBrightness = window?.attributes?.screenBrightness
        if (window != null) {
            val attrs = window.attributes
            attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            window.attributes = attrs
        }
        onDispose {
            if (window != null && prevBrightness != null) {
                val attrs = window.attributes
                attrs.screenBrightness = prevBrightness
                window.attributes = attrs
            }
        }
    }
}

@Composable
private fun AirFareRulesCard(ticket: TicketPassDomain) {
    val checkIn = remember(ticket) { TravelDayCompanion.computeCheckInWindow(ticket) }
    val refundEst = remember(ticket) { TravelDayCompanion.estimateAirRefund(ticket) }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(1.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.tickets_air_rules_hdr),
                color = CyberPalette.SkyAccent,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.tickets_air_baggage_rule),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = if (checkIn != null) {
                    stringResource(
                        R.string.tickets_checkin_window_fmt,
                        checkIn.leadHours,
                        checkIn.closeMinutesBefore,
                    )
                } else {
                    stringResource(R.string.tickets_air_checkin_rule)
                },
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.tickets_air_refund_rule),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.bodySmall,
            )
            if (refundEst != null) {
                val netStr = formatMoneyAmount(refundEst.netDirham, ticket.currency)
                Text(
                    text = stringResource(R.string.tickets_refund_est_fmt, netStr, refundEst.feePercent),
                    color = CyberPalette.Emerald,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun exportTicketCalendar(context: Context, ticket: TicketPassDomain) {
    val ics = TravelDayCompanion.buildTicketIcs(ticket) ?: return
    runCatching {
        val dir = File(context.cacheDir, "calendar").apply { mkdirs() }
        val safeId = ticket.bookingReference.ifBlank { ticket.ticketId }
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "trip_$safeId.ics")
        file.writeText(ics, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/calendar")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, ticket.serviceNumber))
    }
}

private fun shareTicketSummary(context: Context, ticket: TicketPassDomain, cloak: Boolean) {
    val summary = TravelDayCompanion.buildShareSummary(ticket, cloak)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "${ticket.serviceNumber} ${ticket.origin} -> ${ticket.destination}")
        putExtra(Intent.EXTRA_TEXT, summary)
    }
    context.startActivity(Intent.createChooser(intent, ticket.serviceNumber))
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
