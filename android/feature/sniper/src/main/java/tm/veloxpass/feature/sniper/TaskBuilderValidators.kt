package tm.veloxpass.feature.sniper

import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AirAgeGroup
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.MrzPassportParser
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.LocalDate

internal object TaskBuilderValidators {
    fun validateRouteStep(
        st: TaskBuilderUiState,
        today: LocalDate = LocalDate.now(TaskBuilderHelper.ASHGABAT_ZONE),
    ): String? {
        val routeError = when {
            st.originId.isBlank() || st.destinationId.isBlank() -> errorToken(AppErrorCode.ROUTE_REQUIRED)
            st.originId == st.destinationId -> errorToken(AppErrorCode.ROUTE_SAME)
            else -> validateTravelAndReturnDates(st.travelDateIso, st.returnDateIso, today)
        }
        return routeError
    }

    private fun validateTravelAndReturnDates(
        travelDateIso: String,
        returnDateIso: String,
        today: LocalDate,
    ): String? {
        val travelIso = PassengerRules.normalizeToIsoDate(travelDateIso)
        val travelDate = travelIso?.let { PassengerRules.parseIsoDate(it) }
            ?: return errorToken(AppErrorCode.INVALID_TRAVEL_DATE)
        if (travelDate.isBefore(today)) {
            return errorToken(AppErrorCode.PAST_TRAVEL_DATE)
        }
        if (returnDateIso.isBlank()) return null
        val retIso = PassengerRules.normalizeToIsoDate(returnDateIso)
        val retDate = retIso?.let { PassengerRules.parseIsoDate(it) }
        val invalidReturn = retDate == null || retDate.isBefore(travelDate)
        return if (invalidReturn) errorToken(AppErrorCode.INVALID_RETURN_DATE) else null
    }

    fun validatePassengersStep(
        st: TaskBuilderUiState,
        phoneValid: Boolean,
        today: LocalDate = LocalDate.now(TaskBuilderHelper.ASHGABAT_ZONE),
    ): String? {
        if (st.passengers.isEmpty()) return errorToken(AppErrorCode.PASSENGER_REQUIRED)
        val paxError = st.passengers.firstNotNullOfOrNull { p -> validateSinglePassenger(p, st, today) }
        return paxError ?: validateContactAndAirRules(st, phoneValid, today)
    }

    private fun validateSinglePassenger(
        p: PassengerDraft,
        st: TaskBuilderUiState,
        today: LocalDate,
    ): String? {
        val needsPrefix = p.identityType != "birth_certificate"
        val incomplete = p.name.isBlank() ||
            p.surname.isBlank() ||
            p.identityNumber.isBlank() ||
            (needsPrefix && p.identityPrefix.isBlank())
        return when {
            incomplete -> errorToken(AppErrorCode.PASSENGER_INCOMPLETE)
            !PassengerRules.isDobValid(p.dobIso, today) -> errorToken(AppErrorCode.PASSENGER_INVALID_DOB)
            st.mode == TransportVertical.AIR -> validateAirPassport(p, st, today)
            else -> null
        }
    }

    private fun validateAirPassport(
        p: PassengerDraft,
        st: TaskBuilderUiState,
        today: LocalDate,
    ): String? {
        val expOk = PassengerRules.isPassportExpiryValid(
            raw = p.passportExpiryIso,
            required = st.isInternationalAir,
            referenceDate = today,
        )
        if (!expOk) return errorToken(AppErrorCode.PASSENGER_INVALID_PASSPORT_EXPIRY)
        if (!st.isInternationalAir) return null
        val maxTravel = TaskBuilderHelper.latestTravelDate(st, today)
        val sixMonthsOk = MrzPassportParser.isExpirySatisfyingSixMonths(p.passportExpiryIso, maxTravel)
        return if (sixMonthsOk) null else errorToken(AppErrorCode.PASSENGER_PASSPORT_EXPIRING_SOON)
    }

    private fun validateContactAndAirRules(
        st: TaskBuilderUiState,
        phoneValid: Boolean,
        today: LocalDate,
    ): String? {
        if (!phoneValid) return errorToken(AppErrorCode.CONTACT_PHONE_INVALID)
        if (st.mode != TransportVertical.AIR) return null
        if (!PassengerRules.isValidEmail(st.contactEmail)) {
            return errorToken(AppErrorCode.CONTACT_EMAIL_INVALID)
        }
        val groups = st.passengers.mapNotNull { PassengerRules.airAgeGroup(it.dobIso, today) }
        val infantWithoutAdult = groups.any { it == AirAgeGroup.INFANT } &&
            groups.none { it == AirAgeGroup.ADULT }
        return if (infantWithoutAdult) errorToken(AppErrorCode.AIR_INFANT_NEEDS_ADULT) else null
    }

    fun validateTriggerAndCriteriaStep(
        st: TaskBuilderUiState,
        nowInstant: Instant = Instant.now(),
    ): String? {
        val timeErr = validateTimeRange(st.departureTimeMin.trim(), st.departureTimeMax.trim())
        val budgetErr = if (st.maxTotalTmtText.isNotBlank() &&
            TaskBuilderHelper.parseTmtToDirham(st.maxTotalTmtText) == null
        ) {
            errorToken(AppErrorCode.BUDGET_INVALID)
        } else {
            null
        }
        val schedErr = validateScheduledTrigger(st, nowInstant)
        val autoPayErr = if (st.paymentChoice == PaymentPolicyKind.AUTO_PAY && st.selectedCardId.isBlank()) {
            errorToken(AppErrorCode.AUTOPAY_CARD_REQUIRED)
        } else {
            null
        }
        return timeErr ?: budgetErr ?: schedErr ?: autoPayErr
    }

    private fun validateTimeRange(minT: String, maxT: String): String? {
        val normMin = if (minT.isEmpty()) null else PassengerRules.normalizeTimeHm(minT)
        val normMax = if (maxT.isEmpty()) null else PassengerRules.normalizeTimeHm(maxT)
        val badFormat = (minT.isNotEmpty() && normMin == null) || (maxT.isNotEmpty() && normMax == null)
        val inverted = normMin != null && normMax != null && normMin > normMax
        return if (badFormat || inverted) errorToken(AppErrorCode.INVALID_TIME_RANGE) else null
    }

    private fun validateScheduledTrigger(st: TaskBuilderUiState, nowInstant: Instant): String? {
        if (st.triggerChoice != TriggerChoice.SCHEDULED_AT) return null
        val rfc = TaskBuilderHelper.buildScheduledRfc3339(st)
            ?: return errorToken(AppErrorCode.INVALID_SCHEDULED_TIME)
        val targetInstant = runCatching { Instant.parse(rfc) }.getOrNull()
            ?: return errorToken(AppErrorCode.INVALID_SCHEDULED_TIME)
        return if (!targetInstant.isAfter(nowInstant.minusSeconds(30L))) {
            errorToken(AppErrorCode.PAST_SCHEDULED_TIME)
        } else {
            null
        }
    }
}
