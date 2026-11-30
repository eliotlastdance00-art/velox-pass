package tm.veloxpass.feature.tickets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tm.veloxpass.core.designsystem.CyberCard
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
        borderColor = CyberPalette.Hairline,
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.Start) {
                Text(
                    text = depClock,
                    color = CyberPalette.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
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
                        strokeWidth = 2.5f,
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

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = arrClock,
                    color = CyberPalette.TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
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

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = CyberPalette.ElevatedSurface,
            border = BorderStroke(1.dp, CyberPalette.Hairline),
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

        Canvas(modifier = Modifier.fillMaxWidth().height(8.dp)) {
            val y = size.height / 2f
            drawLine(
                color = CyberPalette.Hairline,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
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
}
