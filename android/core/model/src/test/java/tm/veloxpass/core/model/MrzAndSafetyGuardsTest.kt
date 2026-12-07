package tm.veloxpass.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MrzAndSafetyGuardsTest {

    private data class Td3Fixture(
        val country: String,
        val surname: String,
        val given: String,
        val docNumber: String,
        val nationality: String,
        val dobYyMmDd: String,
        val sex: Char,
        val expYyMmDd: String,
    )

    private fun buildTd3Mrz(spec: Td3Fixture): String {
        val nameField = "${spec.surname}<<${spec.given}".padEnd(39, '<').take(39)
        val line1 = "P<${spec.country}$nameField"
        val docField = spec.docNumber.padEnd(9, '<').take(9)
        val docCheck = MrzPassportParser.checkDigit(docField)
        val dobCheck = MrzPassportParser.checkDigit(spec.dobYyMmDd)
        val expCheck = MrzPassportParser.checkDigit(spec.expYyMmDd)
        val personal = "<<<<<<<<<<<<<<"
        val personalCheck = MrzPassportParser.checkDigit(personal)
        val compositeInput = "$docField$docCheck${spec.nationality}${spec.dobYyMmDd}$dobCheck" +
            "${spec.expYyMmDd}$expCheck$personal$personalCheck"
        val compositeCheck = MrzPassportParser.checkDigit(
            "$docField$docCheck${spec.dobYyMmDd}$dobCheck${spec.expYyMmDd}$expCheck$personal$personalCheck",
        )
        assertEquals(44, line1.length)
        val line2 = "$docField$docCheck${spec.nationality}${spec.dobYyMmDd}$dobCheck${spec.sex}" +
            "${spec.expYyMmDd}$expCheck$personal$personalCheck$compositeCheck"
        assertEquals(44, line2.length)
        assertTrue(compositeInput.isNotEmpty())
        return "$line1\n$line2"
    }

    @Test
    fun parsesValidTurkmenTd3PassportMrz() {
        val mrz = buildTd3Mrz(
            Td3Fixture(
                country = "TKM",
                surname = "AMANOW",
                given = "MYRAT",
                docNumber = "A1234567",
                nationality = "TKM",
                dobYyMmDd = "940315",
                sex = 'M',
                expYyMmDd = "320810",
            ),
        )
        val parsed = MrzPassportParser.parseTd3(mrz, LocalDate.of(2026, 11, 23))
        val p = checkNotNull(parsed)
        assertEquals("AMANOW", p.surname)
        assertEquals("MYRAT", p.givenNames)
        assertEquals("A1234567", p.documentNumber)
        assertEquals("TM", p.nationalityAlpha2)
        assertEquals("1994-03-15", p.dobIso)
        assertEquals("male", p.gender)
        assertEquals("2032-08-10", p.expiryIso)
        assertTrue(p.checksumValid)
    }

    @Test
    fun flagsInvalidCheckDigitWhileStillParsingFields() {
        val mrz = buildTd3Mrz(
            Td3Fixture(
                country = "TUR",
                surname = "YILMAZ",
                given = "AYSE",
                docNumber = "U9988776",
                nationality = "TUR",
                dobYyMmDd = "010520",
                sex = 'F',
                expYyMmDd = "291201",
            ),
        ).replace('9', '8')
        val parsed = checkNotNull(MrzPassportParser.parseTd3(mrz, LocalDate.of(2026, 11, 23)))
        assertFalse(parsed.checksumValid)
    }

    @Test
    fun validatesSixMonthInternationalPassportRuleAgainstTravelDate() {
        val travel = LocalDate.of(2026, 12, 20)
        assertFalse(MrzPassportParser.isExpirySatisfyingSixMonths("2027-06-19", travel))
        assertTrue(MrzPassportParser.isExpirySatisfyingSixMonths("2027-06-20", travel))
        assertTrue(MrzPassportParser.isExpirySatisfyingSixMonths("2030-01-01", travel))
    }

    @Test
    fun detectsDuplicateActiveTaskForSamePassengerRouteAndDate() {
        val pax = PassengerDraft(
            id = "p1",
            name = "Myrat",
            surname = "Amanow",
            identityPrefix = "I-AS",
            identityNumber = "123456",
        )
        val existing = SniperTaskDomain(
            id = 42L,
            name = "Air ASB->IST",
            mode = TransportVertical.AIR,
            originId = "ASB",
            destinationId = "IST",
            travelDates = listOf("2026-12-20"),
            passengers = listOf(pax),
            status = TaskStatusDomain.RUNNING,
        )

        assertNotNull(
            DuplicateBookingGuard.findConflictingTask(
                listOf(existing),
                TransportVertical.AIR,
                "ASB",
                "IST",
                listOf("2026-12-20"),
                listOf(pax.copy(id = "other")),
            ),
        )

        // Cancelled task or non-overlapping date should not block
        assertNull(
            DuplicateBookingGuard.findConflictingTask(
                listOf(existing.copy(status = TaskStatusDomain.CANCELLED)),
                TransportVertical.AIR,
                "ASB",
                "IST",
                listOf("2026-12-20"),
                listOf(pax),
            ),
        )
        assertNull(
            DuplicateBookingGuard.findConflictingTask(
                listOf(existing),
                TransportVertical.AIR,
                "ASB",
                "IST",
                listOf("2026-12-21"),
                listOf(pax),
            ),
        )
    }
}
