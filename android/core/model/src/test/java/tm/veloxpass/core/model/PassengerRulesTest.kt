package tm.veloxpass.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PassengerRulesTest {
    @Test
    fun railAndAirChildThresholdsMatchProtocol() {
        val today = LocalDate.of(2026, 11, 27)
        // 10 years old: Adult on Rail, Child on Air
        assertFalse(PassengerRules.isChildForMode("2016-11-26", TransportVertical.RAIL, today) == true)
        assertTrue(PassengerRules.isChildForMode("2016-11-26", TransportVertical.AIR, today) == true)
        assertEquals(AirAgeGroup.CHILD, PassengerRules.airAgeGroup("2016-11-26", today))

        // 4 years old: Infant on Air
        assertEquals(AirAgeGroup.INFANT, PassengerRules.airAgeGroup("2022-05-10", today))

        // 12 years old: Adult on Air
        assertEquals(AirAgeGroup.ADULT, PassengerRules.airAgeGroup("2014-11-27", today))
    }
}
