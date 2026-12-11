package tm.veloxpass.core.model

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class CheckInWindowInfo(
    val isDomesticAir: Boolean,
    val leadHours: Int,
    val closeMinutesBefore: Int,
    val opensAtMs: Long,
    val closesAtMs: Long,
    val departureAtMs: Long,
)

data class AirRefundEstimate(
    val feePercent: Int,
    val feeDirham: Long,
    val netDirham: Long,
)

object TravelDayCompanion {
    private val ashgabatZone = ZoneId.of("Asia/Ashgabat")
    // Kerki is KEA (verified against GetInternalPorts on 2026-12-10, #150).
    // "LBZ" is only kept as a legacy alias so an old saved search still resolves.
    private val domesticCodes = setOf("ASB", "KRW", "TAZ", "CRZ", "MYP", "KEA", "BKN", "LBZ")
    private val domesticHints = listOf(
        "ASHGABAT", "AŞGABAT", "TURKMENBASHI", "TÜRKMENBAŞY",
        "DASHOGUZ", "DAŞOGUZ", "TURKMENABAT", "TÜRKMENABAT",
        "MARY", "KERKI", "BALKANABAT",
    )
    private val localDateTimeFormats = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"),
    )
    private val icsUtcFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)

    fun isDomesticAirTicket(ticket: TicketPassDomain): Boolean {
        if (ticket.mode != TransportVertical.AIR) return false
        return isDomesticEndpoint(ticket.origin) && isDomesticEndpoint(ticket.destination)
    }

    fun parseDepartureEpochMs(raw: String, zone: ZoneId = ashgabatZone): Long? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        runCatching { Instant.parse(trimmed) }.getOrNull()?.let { return it.toEpochMilli() }
        for (fmt in localDateTimeFormats) {
            val ldt = runCatching { LocalDateTime.parse(trimmed, fmt) }.getOrNull()
            if (ldt != null) {
                return ldt.atZone(zone).toInstant().toEpochMilli()
            }
        }
        return null
    }

    fun computeCheckInWindow(
        ticket: TicketPassDomain,
        zone: ZoneId = ashgabatZone,
    ): CheckInWindowInfo? {
        val depMs = parseDepartureEpochMs(ticket.departureAt, zone) ?: return null
        val domestic = isDomesticAirTicket(ticket)
        val leadHours = when {
            ticket.mode == TransportVertical.RAIL -> 1
            domestic -> 2
            else -> 3
        }
        val closeMin = if (ticket.mode == TransportVertical.AIR) 40 else 5
        return CheckInWindowInfo(
            isDomesticAir = domestic,
            leadHours = leadHours,
            closeMinutesBefore = closeMin,
            opensAtMs = depMs - leadHours * 3_600_000L,
            closesAtMs = depMs - closeMin * 60_000L,
            departureAtMs = depMs,
        )
    }

    fun estimateAirRefund(
        ticket: TicketPassDomain,
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ashgabatZone,
    ): AirRefundEstimate? {
        if (ticket.mode != TransportVertical.AIR || ticket.totalDirham <= 0L) return null
        val depMs = parseDepartureEpochMs(ticket.departureAt, zone) ?: return null
        val hoursRemaining = (depMs - nowMs).toDouble() / 3_600_000.0
        val feePct = when {
            hoursRemaining >= 24.0 -> 0
            hoursRemaining >= 3.0 -> 10
            else -> 25
        }
        val fee = (ticket.totalDirham * feePct) / 100L
        return AirRefundEstimate(
            feePercent = feePct,
            feeDirham = fee,
            netDirham = (ticket.totalDirham - fee).coerceAtLeast(0L),
        )
    }

    fun buildTicketIcs(
        ticket: TicketPassDomain,
        zone: ZoneId = ashgabatZone,
    ): String? {
        val depMs = parseDepartureEpochMs(ticket.departureAt, zone) ?: return null
        val arrMs = parseDepartureEpochMs(ticket.arrivalAt, zone)
            ?.takeIf { it > depMs }
            ?: (depMs + 7_200_000L)
        val domestic = isDomesticAirTicket(ticket)
        val reminderMinutes = when {
            ticket.mode == TransportVertical.RAIL -> 45
            domestic -> 120
            else -> 180
        }
        val summary = escapeIcs("${ticket.serviceNumber} ${ticket.origin} -> ${ticket.destination}")
        val desc = escapeIcs(
            "PNR: ${ticket.bookingReference} | ${ticket.passengerName} | ${ticket.unitAssignment}",
        )
        val uid = "${ticket.bookingReference.ifBlank { ticket.ticketId }}@veloxpass.tm"
        return buildString {
            appendLine("BEGIN:VCALENDAR")
            appendLine("VERSION:2.0")
            appendLine("PRODID:-//VeloxPass//TravelCompanion//EN")
            appendLine("BEGIN:VEVENT")
            appendLine("UID:$uid")
            appendLine("DTSTAMP:${icsUtcFmt.format(Instant.now())}")
            appendLine("DTSTART:${icsUtcFmt.format(Instant.ofEpochMilli(depMs))}")
            appendLine("DTEND:${icsUtcFmt.format(Instant.ofEpochMilli(arrMs))}")
            appendLine("SUMMARY:$summary")
            appendLine("LOCATION:${escapeIcs(ticket.origin)}")
            appendLine("DESCRIPTION:$desc")
            appendLine("BEGIN:VALARM")
            appendLine("TRIGGER:-PT${reminderMinutes}M")
            appendLine("ACTION:DISPLAY")
            appendLine("DESCRIPTION:Check-in / Boarding Reminder")
            appendLine("END:VALARM")
            appendLine("END:VEVENT")
            appendLine("END:VCALENDAR")
        }
    }

    fun buildShareSummary(ticket: TicketPassDomain, cloak: Boolean): String {
        val pnr = if (cloak) "••••••" else ticket.bookingReference
        val pax = if (cloak) "••••••" else ticket.passengerName.ifBlank { "-" }
        return buildString {
            appendLine("${ticket.serviceNumber} · ${ticket.origin} → ${ticket.destination}")
            appendLine("Departure: ${ticket.departureAt}")
            if (ticket.arrivalAt.isNotBlank()) appendLine("Arrival: ${ticket.arrivalAt}")
            appendLine("PNR: $pnr")
            appendLine("Passenger: $pax")
            if (ticket.unitAssignment.isNotBlank()) appendLine("Seat/Unit: ${ticket.unitAssignment}")
        }.trim()
    }

    private fun isDomesticEndpoint(raw: String): Boolean {
        val upper = raw.trim().uppercase()
        if (upper in domesticCodes) return true
        if (domesticCodes.any { upper.contains("($it)") || upper.endsWith(" $it") }) return true
        return domesticHints.any { upper.contains(it) }
    }

    private fun escapeIcs(value: String): String =
        value.replace("\\", "\\\\")
            .replace(";", "\\;")
            .replace(",", "\\,")
            .replace("\n", "\\n")
}
