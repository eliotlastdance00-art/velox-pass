package tm.veloxpass.feature.schedule

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.designsystem.CyberCard
import tm.veloxpass.core.designsystem.CyberPalette
import tm.veloxpass.core.designsystem.CyberStatusChip
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.designsystem.TacticalPrimaryButton
import tm.veloxpass.core.designsystem.TacticalSecondaryButton
import tm.veloxpass.core.model.AirCabinOptionDomain
import tm.veloxpass.core.model.CurrencyDomain
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.RailWagonAvailabilityDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.formatMoneyAmount

@Composable
fun RailLiveTripCard(
    trip: RailLiveTripAvailabilityDomain,
    seatsLeftLabel: String,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    val totalSeats = trip.wagonClasses.sumOf { it.availableSeats }
    val soldOut = totalSeats == 0
    val minPrice = trip.wagonClasses
        .filter { it.availableSeats > 0 && it.priceTmt > 0.0 }
        .minOfOrNull { it.priceTmt }

    CyberCard(borderColor = CyberPalette.Hairline) {
        RailLiveTripHeader(
            trip = trip,
            totalSeats = totalSeats,
            soldOut = soldOut,
            minPrice = minPrice,
            seatsLeftLabel = seatsLeftLabel,
        )
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            val lowerWord = stringResource(R.string.schedule_lower_short)
            val upperWord = stringResource(R.string.schedule_upper_short)
            trip.wagonClasses.forEach { wc ->
                RailWagonClassRow(wc = wc, lowerWord = lowerWord, upperWord = upperWord)
            }
        }
        if (soldOut) {
            TacticalPrimaryButton(
                text = stringResource(R.string.schedule_sold_out_snipe, snipeLabel),
                onClick = onSnipe,
                containerColor = CyberPalette.Amber,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            TacticalSecondaryButton(
                text = snipeLabel,
                onClick = onSnipe,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun RailLiveTripHeader(
    trip: RailLiveTripAvailabilityDomain,
    totalSeats: Int,
    soldOut: Boolean,
    minPrice: Double?,
    seatsLeftLabel: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ServiceCodeBadge(code = "#${trip.trainRunNumber}", isAir = false)
            Column {
                Text(
                    text = "${trip.departureTime.takeLast(5)} → ${trip.arrivalTime.takeLast(5)}",
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val dur = stringResource(
                    R.string.schedule_duration_hm_fmt,
                    trip.travelTimeMin / 60,
                    trip.travelTimeMin % 60,
                )
                Text(
                    text = "${trip.source} → ${trip.destination} · $dur",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (minPrice != null) {
            CyberStatusChip(label = "${minPrice.toInt()} TMT+", color = CyberPalette.Emerald)
        } else {
            val badgeLabel = if (soldOut) stringResource(R.string.schedule_sold_out) else "$totalSeats $seatsLeftLabel"
            CyberStatusChip(label = badgeLabel, color = if (soldOut) CyberPalette.Coral else CyberPalette.Amber)
        }
    }
}

@Composable
private fun ServiceCodeBadge(code: String, isAir: Boolean) {
    val accent = if (isAir) CyberPalette.SkyAccent else CyberPalette.Cyan
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.35f)),
    ) {
        Text(
            text = code,
            color = accent,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RailWagonClassRow(
    wc: RailWagonAvailabilityDomain,
    lowerWord: String,
    upperWord: String,
) {
    val accent = when {
        wc.availableSeats == 0 -> CyberPalette.Coral
        wc.lowerSeats > 0 -> CyberPalette.Emerald
        else -> CyberPalette.Amber
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = wc.wagonTypeTitle,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${wc.priceTmt.toInt()} TMT",
                    color = CyberPalette.TextSecondary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(R.string.schedule_seats_count_fmt, wc.availableSeats),
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${wc.lowerSeats} $lowerWord · ${wc.upperSeats} $upperWord",
                    color = CyberPalette.TextMuted,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
fun TripOfferCard(
    offer: TripOfferDomain,
    seatsLeftLabel: String,
    snipeLabel: String,
    onSnipe: () -> Unit,
) {
    val isAir = offer.mode == TransportVertical.AIR
    CyberCard(borderColor = CyberPalette.Hairline) {
        TripOfferHeader(offer = offer, isAir = isAir)
        if (offer.airCabins.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                offer.airCabins.forEach { cabin ->
                    AirCabinOptionRow(
                        option = cabin,
                        currency = offer.currency,
                        seatsLeftLabel = seatsLeftLabel,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${offer.availableCount} $seatsLeftLabel",
                color = CyberPalette.TextSecondary,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
            )
            TacticalSecondaryButton(
                text = snipeLabel,
                onClick = onSnipe,
            )
        }
    }
}

@Composable
private fun TripOfferHeader(
    offer: TripOfferDomain,
    isAir: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ServiceCodeBadge(code = offer.serviceNumber, isAir = isAir)
            Column {
                Text(
                    text = "${offer.departureTime} → ${offer.arrivalTime}",
                    color = CyberPalette.TextPrimary,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${offer.originLabel} → ${offer.destinationLabel}",
                    color = CyberPalette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        CyberStatusChip(
            label = formatMoneyAmount(
                offer.minPriceDirham,
                offer.currency,
                offer.displayAmountMinor,
            ),
            color = CyberPalette.Emerald,
        )
    }
}

@Composable
private fun AirCabinOptionRow(
    option: AirCabinOptionDomain,
    currency: CurrencyDomain,
    seatsLeftLabel: String,
) {
    val accent = if (option.seatsLeft > 0) CyberPalette.SkyAccent else CyberPalette.Coral
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = CyberPalette.ElevatedSurface,
        border = BorderStroke(0.75.dp, CyberPalette.Hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = option.cabin.name,
                    color = CyberPalette.TextPrimary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (option.baggageKg > 0) {
                    Text(
                        text = stringResource(R.string.schedule_baggage_kg_fmt, option.baggageKg),
                        color = CyberPalette.TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (option.refundable) {
                    Box(
                        modifier = Modifier.size(6.dp).clip(CircleShape).background(CyberPalette.Emerald),
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${option.seatsLeft} $seatsLeftLabel",
                    color = accent,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = formatMoneyAmount(option.priceDirham, currency, option.displayAmountMinor),
                    color = CyberPalette.Emerald,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
