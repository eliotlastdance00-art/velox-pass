package tm.veloxpass.feature.tickets

import android.graphics.Bitmap
import android.graphics.Color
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.formatMoneyAmount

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
                Text(
                    text = label,
                    color = CyberPalette.TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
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
                    AirFareRulesCard()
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
private fun AirFareRulesCard() {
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
                text = stringResource(R.string.tickets_air_checkin_rule),
                color = CyberPalette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                text = stringResource(R.string.tickets_air_refund_rule),
                color = CyberPalette.Amber,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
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
