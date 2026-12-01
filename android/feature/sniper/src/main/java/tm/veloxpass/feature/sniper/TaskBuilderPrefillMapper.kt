package tm.veloxpass.feature.sniper

import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import java.time.Instant
import java.time.format.DateTimeFormatter

internal object TaskBuilderPrefillMapper {

    fun normalizePassengerTariff(p: PassengerDraft, mode: TransportVertical): PassengerDraft {
        val docNormalized = if (mode == TransportVertical.AIR && p.identityType == "military_card") {
            p.copy(identityType = "passport", identityPrefix = p.identityPrefix.ifBlank { "I-AS" })
        } else {
            p
        }
        val autoChild = PassengerRules.isChildForMode(docNormalized.dobIso, mode)
        return if (autoChild != null) {
            docNormalized.copy(tariff = if (autoChild) "child" else "adult")
        } else {
            docNormalized
        }
    }

    fun applyPrefill(
        st: TaskBuilderUiState,
        prefill: SchedulePrefill,
        railPhone: String,
        airPhone: String,
    ): TaskBuilderUiState {
        val modePhone = if (prefill.mode == TransportVertical.AIR) {
            airPhone.ifBlank { st.contactPhone }
        } else {
            railPhone.ifBlank { st.contactPhone }
        }
        val nextPassengers = if (prefill.passengers.isNotEmpty()) {
            prefill.passengers.map { normalizePassengerTariff(it, prefill.mode) }
        } else {
            st.passengers.map { normalizePassengerTariff(it, prefill.mode) }
        }
        val parsedSched = prefill.scheduledRunAtRfc3339?.let { rfc ->
            runCatching {
                Instant.parse(rfc.trim()).atZone(TaskBuilderHelper.ASHGABAT_ZONE)
            }.getOrNull()
        }
        val triggerChoice = when {
            prefill.isMidnightRelease -> TriggerChoice.MIDNIGHT_RELEASE
            parsedSched != null -> TriggerChoice.SCHEDULED_AT
            else -> if (prefill.isClone) TriggerChoice.IMMEDIATE else st.triggerChoice
        }
        val budgetText = formatBudgetDirham(prefill.maxTotalDirham)
            ?: if (prefill.isClone) "" else st.maxTotalTmtText

        return st.copy(
            step = 0,
            mode = prefill.mode,
            originId = prefill.originId.ifBlank { st.originId },
            originLabel = prefill.originLabel.ifBlank { st.originLabel },
            destinationId = prefill.destinationId.ifBlank { st.destinationId },
            destinationLabel = prefill.destinationLabel.ifBlank { st.destinationLabel },
            travelDateIso = prefill.travelDateIso.ifBlank { st.travelDateIso },
            extraDates = if (prefill.isClone) prefill.extraDates else emptyList(),
            returnDateIso = prefill.returnDateIso.ifBlank { if (prefill.isClone) "" else st.returnDateIso },
            serviceFilter = prefill.serviceNumber,
            prefillDepartureTime = prefill.departureTime.trim(),
            passengers = nextPassengers,
            contactPhone = prefill.contactPhone.ifBlank { modePhone },
            contactEmail = prefill.contactEmail.ifBlank { st.contactEmail },
            railWagonTypes = prefill.railWagonTypes.ifEmpty { st.railWagonTypes },
            allowedWagonNumbersText = resolveAllowedWagonsText(prefill, st.allowedWagonNumbersText),
            railBerthPref = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) {
                prefill.railBerthPref
            } else {
                st.railBerthPref
            },
            railSameCompartment = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) {
                prefill.railSameCompartment
            } else {
                st.railSameCompartment
            },
            preferMiddleCompartments = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) {
                prefill.preferMiddleCompartments
            } else {
                st.preferMiddleCompartments
            },
            extrasMinimal = if (prefill.isClone) prefill.extrasMinimal else st.extrasMinimal,
            airCabinPriority = prefill.airCabins.ifEmpty { st.airCabinPriority },
            airDirectOnly = if (prefill.isClone) prefill.airDirectOnly else st.airDirectOnly,
            airRequireBaggage = if (prefill.isClone) prefill.airRequireBaggage else st.airRequireBaggage,
            airRefundableOnly = if (prefill.isClone) prefill.airRefundableOnly else st.airRefundableOnly,
            departureTimeMin = if (prefill.isClone) prefill.departureTimeMin else st.departureTimeMin,
            departureTimeMax = if (prefill.isClone) prefill.departureTimeMax else st.departureTimeMax,
            maxTotalTmtText = budgetText,
            bank = if (prefill.isClone || prefill.autoPayCardId.isNotBlank()) prefill.preferredBank else st.bank,
            triggerChoice = triggerChoice,
            scheduledDateIso = parsedSched?.toLocalDate()?.toString() ?: st.scheduledDateIso,
            scheduledTimeHm = parsedSched?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: st.scheduledTimeHm,
            pollIntervalSec = if (prefill.isClone) prefill.pollIntervalSec.coerceIn(3L, 300L) else st.pollIntervalSec,
            midnightWindowSec = if (prefill.isClone) prefill.midnightWindowSec else st.midnightWindowSec,
            paymentChoice = if (prefill.isClone || prefill.autoPayCardId.isNotBlank()) {
                prefill.paymentPolicyMode
            } else {
                st.paymentChoice
            },
            selectedCardId = prefill.autoPayCardId.ifBlank { st.selectedCardId },
            dryRun = if (prefill.isClone) prefill.dryRun else st.dryRun,
            errorMessage = null,
        )
    }

    private fun formatBudgetDirham(maxTotalDirham: Long?): String? {
        val dirham = maxTotalDirham?.takeIf { it > 0L } ?: return null
        return if (dirham % 100L == 0L) {
            (dirham / 100L).toString()
        } else {
            "${dirham / 100L}.${(dirham % 100L).toString().padStart(2, '0')}"
        }
    }

    private fun resolveAllowedWagonsText(prefill: SchedulePrefill, fallback: String): String =
        when {
            prefill.allowedWagonNumbers.isNotEmpty() -> prefill.allowedWagonNumbers.joinToString(", ")
            prefill.isClone -> ""
            else -> fallback
        }
}
