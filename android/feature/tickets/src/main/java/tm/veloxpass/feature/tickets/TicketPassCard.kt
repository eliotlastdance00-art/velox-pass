package tm.veloxpass.feature.tickets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.formatMoneyAmount

@Composable
internal fun TicketPassCard(
    pass: TicketPassDomain,
    cloak: Boolean,
    onOpenQr: () -> Unit,
    onOpenPdf: (() -> Unit)?,
    onBookReturn: () -> Unit,
) {
    val depClock = remember(pass.departureAt) { pass.departureAt.trim().takeLast(5).ifBlank { pass.departureAt } }
    val arrClock = remember(pass.arrivalAt) { pass.arrivalAt.trim().takeLast(5).ifBlank { pass.arrivalAt } }
    val depDate = remember(pass.departureAt) { pass.departureAt.trim().dropLast(5).trim() }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CyberPalette.CardSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenQr),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.ic_vpass_mask),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(if (cloak) CyberPalette.Emerald else CyberPalette.TextSecondary),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 18.dp, bottom = 36.dp)
                    .size(92.dp)
                    .alpha(if (cloak) 0.08f else 0.045f),
            )
            Column(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BoardingPassHeader(pass = pass, cloak = cloak)
                    BoardingPassTimeline(depClock, arrClock, depDate, pass.origin, pass.destination)
                    BoardingPassStubBox(pass = pass, cloak = cloak)
                }
                BoardingPassPerforation()
                BoardingPassActions(onOpenQr = onOpenQr, onOpenPdf = onOpenPdf, onBookReturn = onBookReturn)
            }
        }
    }
}

@Composable
private fun BoardingPassHeader(
    pass: TicketPassDomain,
    cloak: Boolean,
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
                    .background(CyberPalette.ElevatedSurface)
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            ) {
                Text(
                    text = "#${pass.serviceNumber}",
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Column {
                Text(
                    text = "${pass.origin} → ${pass.destination}",
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (cloak) "PNR: ••••••" else "PNR: ${pass.bookingReference}",
                    color = CyberPalette.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CyberStatusChip(pass.statusLabel, CyberPalette.Emerald)
    }
}

@Composable
private fun BoardingPassTimeline(
    depClock: String,
    arrClock: String,
    depDate: String,
    origin: String,
    destination: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BoardingPassEndpoint(clock = depClock, place = origin, alignment = Alignment.Start)

        Column(
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            if (depDate.isNotBlank()) {
                Text(
                    text = depDate,
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
                val y = size.height / 2f
                drawCircle(color = CyberPalette.TextSecondary, radius = 3.5f, center = Offset(4f, y))
                drawLine(
                    color = CyberPalette.Hairline,
                    start = Offset(10f, y),
                    end = Offset(size.width - 10f, y),
                    strokeWidth = 2.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f),
                )
                drawCircle(color = CyberPalette.Emerald, radius = 3.5f, center = Offset(size.width - 4f, y))
            }
            Text(
                text = stringResource(R.string.tickets_direct_trip),
                color = CyberPalette.TextMuted,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.5.sp,
            )
        }

        BoardingPassEndpoint(clock = arrClock, place = destination, alignment = Alignment.End)
    }
}

@Composable
private fun BoardingPassEndpoint(
    clock: String,
    place: String,
    alignment: Alignment.Horizontal,
) {
    Column(horizontalAlignment = alignment) {
        Text(
            text = clock,
            color = CyberPalette.TextPrimary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
        )
        Text(
            text = place,
            color = CyberPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BoardingPassStubBox(
    pass: TicketPassDomain,
    cloak: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.ElevatedSurface.copy(alpha = 0.88f),
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.tickets_passenger_label),
                    color = CyberPalette.TextMuted,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = if (cloak) stringResource(R.string.tickets_passenger_hidden) else pass.passengerName,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = pass.unitAssignment,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = formatMoneyAmount(pass.totalDirham, pass.currency, pass.displayAmountMinor),
                    color = CyberPalette.Emerald,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun BoardingPassPerforation() {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp),
    ) {
        val y = size.height / 2f
        val notchRadius = 7.dp.toPx()
        val strokePx = 0.75.dp.toPx()

        drawLine(
            color = CyberPalette.Hairline,
            start = Offset(notchRadius + 4.dp.toPx(), y),
            end = Offset(size.width - notchRadius - 4.dp.toPx(), y),
            strokeWidth = 1.25.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f),
        )
        drawCircle(
            color = CyberPalette.Obsidian,
            radius = notchRadius,
            center = Offset(0f, y),
        )
        drawCircle(
            color = CyberPalette.Hairline,
            radius = notchRadius,
            center = Offset(0f, y),
            style = Stroke(width = strokePx),
        )
        drawCircle(
            color = CyberPalette.Obsidian,
            radius = notchRadius,
            center = Offset(size.width, y),
        )
        drawCircle(
            color = CyberPalette.Hairline,
            radius = notchRadius,
            center = Offset(size.width, y),
            style = Stroke(width = strokePx),
        )
    }
}

@Composable
private fun BoardingPassActions(
    onOpenQr: () -> Unit,
    onOpenPdf: (() -> Unit)?,
    onBookReturn: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TacticalSecondaryButton(
            text = stringResource(R.string.tickets_qr_btn),
            onClick = onOpenQr,
            icon = Icons.Outlined.QrCode2,
            modifier = Modifier.weight(1f).height(36.dp),
        )
        if (onOpenPdf != null) {
            TacticalSecondaryButton(
                text = stringResource(R.string.tickets_pdf_btn),
                onClick = onOpenPdf,
                icon = Icons.Outlined.PictureAsPdf,
                modifier = Modifier.weight(1f).height(36.dp),
            )
        }
        TacticalSecondaryButton(
            text = stringResource(R.string.tickets_book_return),
            onClick = onBookReturn,
            icon = Icons.Outlined.SwapHoriz,
            modifier = Modifier.weight(1f).height(36.dp),
        )
    }
}
