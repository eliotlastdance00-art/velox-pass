package tm.veloxpass.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test
    fun normalizesIsoAndDotAndSlashDatesRejectingInvalidCalendarDates() {
        assertEquals("2026-11-30", PassengerRules.normalizeToIsoDate("2026-11-30"))
        assertEquals("1995-03-07", PassengerRules.normalizeToIsoDate("07.03.1995"))
        assertEquals("2027-01-05", PassengerRules.normalizeToIsoDate("5/1/2027"))
        // Feb 30 does not exist
        assertNull(PassengerRules.normalizeToIsoDate("30.02.2026"))
        assertNull(PassengerRules.normalizeToIsoDate("2026-13-01"))
        assertNull(PassengerRules.normalizeToIsoDate("not-a-date"))
    }

    @Test
    fun normalizesTimeHmStrictly() {
        assertEquals("00:05", PassengerRules.normalizeTimeHm("0:5"))
        assertEquals("23:55", PassengerRules.normalizeTimeHm("23:55"))
        assertNull(PassengerRules.normalizeTimeHm("24:00"))
        assertNull(PassengerRules.normalizeTimeHm("12:60"))
        assertNull(PassengerRules.normalizeTimeHm("abc"))
    }

    @Test
    fun validatesDobAndPassportExpiryAcrossFormats() {
        val today = LocalDate.of(2026, 11, 23)
        assertTrue(PassengerRules.isDobValid("15.05.1990", today))
        assertFalse(PassengerRules.isDobValid("24.11.2026", today))
        assertFalse(PassengerRules.isDobValid("1890-01-01", today))

        assertTrue(PassengerRules.isPassportExpiryValid("", required = false, referenceDate = today))
        assertFalse(PassengerRules.isPassportExpiryValid("", required = true, referenceDate = today))
        assertFalse(PassengerRules.isPassportExpiryValid("22.11.2026", required = true, referenceDate = today))
        assertTrue(PassengerRules.isPassportExpiryValid("23.11.2026", required = true, referenceDate = today))
    }
}
