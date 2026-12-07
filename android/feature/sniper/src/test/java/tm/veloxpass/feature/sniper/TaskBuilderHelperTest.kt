package tm.veloxpass.feature.sniper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class TaskBuilderHelperTest {
    private val today = LocalDate.of(2026, 11, 23)
    private val zone = ZoneId.of("Asia/Ashgabat")

    private fun validPassenger(docType: String = "passport"): PassengerDraft = PassengerDraft(
        id = "p1",
        name = "Aman",
        surname = "Myradow",
        dobIso = "15.05.1992",
        gender = "male",
        identityType = docType,
        identityPrefix = if (docType == "birth_certificate") "" else "I-AS",
        identityNumber = "123456",
        passportExpiryIso = "01.01.2030",
    )

    @Test
    fun parseTmtToDirhamSupportsDecimalTengeValues() {
        assertEquals(15000L, TaskBuilderHelper.parseTmtToDirham("150"))
        assertEquals(12550L, TaskBuilderHelper.parseTmtToDirham("125.50"))
        assertEquals(9995L, TaskBuilderHelper.parseTmtToDirham("99,95"))
        assertNull(TaskBuilderHelper.parseTmtToDirham("0"))
        assertNull(TaskBuilderHelper.parseTmtToDirham("-10"))
        assertNull(TaskBuilderHelper.parseTmtToDirham("abc"))
    }

    @Test
    fun validateRouteStepCatchesSameRoutePastDateAndInvalidReturn() {
        val base = TaskBuilderUiState(
            originId = "17",
            destinationId = "4",
            travelDateIso = "2026-11-25",
        )
        assertNull(TaskBuilderHelper.validateRouteStep(base, today))

        assertEquals(
            errorToken(AppErrorCode.ROUTE_SAME),
            TaskBuilderHelper.validateRouteStep(base.copy(destinationId = "17"), today),
        )
        assertEquals(
            errorToken(AppErrorCode.PAST_TRAVEL_DATE),
            TaskBuilderHelper.validateRouteStep(base.copy(travelDateIso = "2026-11-22"), today),
        )
        assertEquals(
            errorToken(AppErrorCode.INVALID_RETURN_DATE),
            TaskBuilderHelper.validateRouteStep(base.copy(returnDateIso = "2026-11-24"), today),
        )
        assertNull(
            TaskBuilderHelper.validateRouteStep(base.copy(returnDateIso = "25.11.2026"), today),
        )
    }

    @Test
    fun validatePassengersStepAllowsBirthCertificateWithoutSeriesPrefix() {
        val st = TaskBuilderUiState(
            mode = TransportVertical.RAIL,
            passengers = listOf(validPassenger("birth_certificate")),
        )
        assertNull(TaskBuilderHelper.validatePassengersStep(st, phoneValid = true, today = today))
        assertEquals(
            errorToken(AppErrorCode.CONTACT_PHONE_INVALID),
            TaskBuilderHelper.validatePassengersStep(st, phoneValid = false, today = today),
        )
    }

    @Test
    fun validatePassengersStepEnforcesAirEmailAndInfantAdultRule() {
        val infantOnly = validPassenger("birth_certificate").copy(dobIso = "2024-06-01")
        val airNoEmail = TaskBuilderUiState(
            mode = TransportVertical.AIR,
            passengers = listOf(validPassenger()),
            contactEmail = "bad-email",
        )
        assertEquals(
            errorToken(AppErrorCode.CONTACT_EMAIL_INVALID),
            TaskBuilderHelper.validatePassengersStep(airNoEmail, phoneValid = true, today = today),
        )
        val airInfantAlone = TaskBuilderUiState(
            mode = TransportVertical.AIR,
            passengers = listOf(infantOnly),
            contactEmail = "ali@example.tm",
        )
        assertEquals(
            errorToken(AppErrorCode.AIR_INFANT_NEEDS_ADULT),
            TaskBuilderHelper.validatePassengersStep(airInfantAlone, phoneValid = true, today = today),
        )
        val airAdultAndTwoInfants = TaskBuilderUiState(
            mode = TransportVertical.AIR,
            passengers = listOf(validPassenger(), infantOnly, infantOnly.copy(id = "p2")),
            contactEmail = "ali@example.tm",
        )
        assertNull(TaskBuilderHelper.validatePassengersStep(airAdultAndTwoInfants, phoneValid = true, today = today))
        assertEquals(
            listOf(
                tm.veloxpass.core.model.AirEffectiveTariff.ADULT,
                tm.veloxpass.core.model.AirEffectiveTariff.INFANT_FREE,
                tm.veloxpass.core.model.AirEffectiveTariff.INFANT_OVERFLOW_CHILD_HALF,
            ),
            tm.veloxpass.core.model.PassengerRules.airEffectiveTariffs(airAdultAndTwoInfants.passengers, today),
        )
    }

    @Test
    fun validateTriggerAndCriteriaEnforcesTimeOrderScheduledFutureAndAutoPayCard() {
        val now = ZonedDateTime.of(2026, 11, 23, 10, 0, 0, 0, zone).toInstant()
        val base = TaskBuilderUiState(
            triggerChoice = TriggerChoice.IMMEDIATE,
            departureTimeMin = "08:00",
            departureTimeMax = "20:00",
        )
        assertNull(TaskBuilderHelper.validateTriggerAndCriteriaStep(base, now))

        assertEquals(
            errorToken(AppErrorCode.INVALID_TIME_RANGE),
            TaskBuilderHelper.validateTriggerAndCriteriaStep(
                base.copy(departureTimeMin = "21:00", departureTimeMax = "09:00"),
                now,
            ),
        )
        assertEquals(
            errorToken(AppErrorCode.AUTOPAY_CARD_REQUIRED),
            TaskBuilderHelper.validateTriggerAndCriteriaStep(
                base.copy(paymentChoice = PaymentPolicyKind.AUTO_PAY, selectedCardId = ""),
                now,
            ),
        )
        assertEquals(
            errorToken(AppErrorCode.PAST_SCHEDULED_TIME),
            TaskBuilderHelper.validateTriggerAndCriteriaStep(
                base.copy(
                    triggerChoice = TriggerChoice.SCHEDULED_AT,
                    scheduledDateIso = "2026-11-23",
                    scheduledTimeHm = "09:30",
                ),
                now,
            ),
        )

        val validScheduled = base.copy(
            triggerChoice = TriggerChoice.SCHEDULED_AT,
            scheduledDateIso = "23.11.2026",
            scheduledTimeHm = "23:55",
        )
        assertNull(TaskBuilderHelper.validateTriggerAndCriteriaStep(validScheduled, now))
        val rfc = TaskBuilderHelper.buildScheduledRfc3339(validScheduled)
        assertNotNull(rfc)
        assertEquals(
            ZonedDateTime.of(2026, 11, 23, 23, 55, 0, 0, zone).toInstant(),
            Instant.parse(rfc),
        )
    }

    @Test
    fun buildRequestNormalizesDatesTimesDecimalBudgetAndClearsBirthCertPrefix() {
        val card = SavedCardProfile(
            id = "c1",
            label = "Main",
            bank = VaultBankKind.SENAGAT_BANK,
            pan = "9930000000000001",
            month = "12",
            year = "2029",
            cardholder = "AMAN",
            cvc = "123",
        )
        val st = TaskBuilderUiState(
            mode = TransportVertical.RAIL,
            originId = "17",
            originLabel = "Aşgabat",
            destinationId = "4",
            destinationLabel = "Türkmenbaşy",
            travelDateIso = "25.11.2026",
            extraDates = listOf("26.11.2026", "2026-11-25"),
            returnDateIso = "30.11.2026",
            passengers = listOf(validPassenger("birth_certificate").copy(identityPrefix = "I-AS")),
            departureTimeMin = "8:5",
            departureTimeMax = "22:30",
            maxTotalTmtText = "125.50",
            pollIntervalSec = 15L,
            extrasMinimal = false,
            paymentChoice = PaymentPolicyKind.AUTO_PAY,
            savedCards = listOf(card),
            selectedCardId = "c1",
        )

        val req = TaskBuilderHelper.buildRequest(st, "+99363123456", null)
        assertEquals(listOf("2026-11-25", "2026-11-26"), req.travelDates)
        assertEquals("2026-11-30", req.returnDateIso)
        assertEquals("1992-05-15", req.passengers.first().dobIso)
        assertEquals("", req.passengers.first().identityPrefix)
        assertEquals("08:05", req.departureTimeMin)
        assertEquals("22:30", req.departureTimeMax)
        assertEquals(12550L, req.maxTotalDirham)
        assertEquals(15L, req.pollIntervalSec)
        assertEquals(false, req.extrasMinimal)
        assertEquals(VaultBankKind.SENAGAT_BANK, req.preferredBank)
        assertNull(req.airResident)
    }

    @Test
    fun internationalAirRequiresPassportExpiryAndStripsMilitaryCardOnAirMode() {
        val noExpiry = validPassenger().copy(passportExpiryIso = "")
        val domAir = TaskBuilderUiState(
            mode = TransportVertical.AIR,
            isInternationalAir = false,
            passengers = listOf(noExpiry),
            contactEmail = "a@b.tm",
        )
        assertNull(TaskBuilderHelper.validatePassengersStep(domAir, phoneValid = true, today = today))

        val intlAir = domAir.copy(isInternationalAir = true)
        assertEquals(
            errorToken(AppErrorCode.PASSENGER_INVALID_PASSPORT_EXPIRY),
            TaskBuilderHelper.validatePassengersStep(intlAir, phoneValid = true, today = today),
        )

        val soonExpiring = intlAir.copy(
            travelDateIso = "2026-12-20",
            passengers = listOf(validPassenger().copy(passportExpiryIso = "2027-04-01")),
        )
        assertEquals(
            errorToken(AppErrorCode.PASSENGER_PASSPORT_EXPIRING_SOON),
            TaskBuilderHelper.validatePassengersStep(soonExpiring, phoneValid = true, today = today),
        )

        val milPax = validPassenger("military_card")
        val normalizedAir = TaskBuilderPrefillMapper.normalizePassengerTariff(milPax, TransportVertical.AIR)
        assertEquals("passport", normalizedAir.identityType)
        assertEquals("I-AS", normalizedAir.identityPrefix)

        val intlReq = TaskBuilderHelper.buildRequest(
            intlAir.copy(
                passengers = listOf(validPassenger().copy(nationality = "tr")),
                airResident = false,
            ),
            "+99363123456",
            null,
        )
        assertEquals(false, intlReq.airResident)
        assertEquals("TR", intlReq.passengers.first().nationality)
    }
}
