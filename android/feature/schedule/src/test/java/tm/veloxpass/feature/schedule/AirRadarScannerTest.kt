package tm.veloxpass.feature.schedule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AirRadarScannerTest {
    @Test
    fun parsesPriceAndSeatCountsFromMonthMatrixSummaryNote() {
        val full = parseRadarNote("256 TMT · 12 seats")
        assertEquals(256.0, full.minPriceTmt ?: 0.0, 0.01)
        assertEquals(12, full.seats)

        val seatsOnly = parseRadarNote("4 seats")
        assertNull(seatsOnly.minPriceTmt)
        assertEquals(4, seatsOnly.seats)

        val empty = parseRadarNote(null)
        assertNull(empty.minPriceTmt)
        assertNull(empty.seats)
    }
}
