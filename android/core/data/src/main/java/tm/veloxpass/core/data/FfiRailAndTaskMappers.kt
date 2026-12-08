package tm.veloxpass.core.data

import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.CreateSniperTaskRequest
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.RailWagonAvailabilityDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.model.WagonLayoutDomain
import tm.veloxpass.core.model.WagonSeatCoordDomain
import uniffi.velox_app_ffi.FfiAirCabinClass
import uniffi.velox_app_ffi.FfiAirCriteria
import uniffi.velox_app_ffi.FfiBerthPreference
import uniffi.velox_app_ffi.FfiBookingCriteria
import uniffi.velox_app_ffi.FfiContactInfo
import uniffi.velox_app_ffi.FfiGender
import uniffi.velox_app_ffi.FfiIdentityType
import uniffi.velox_app_ffi.FfiPassengerInput
import uniffi.velox_app_ffi.FfiPaymentPolicy
import uniffi.velox_app_ffi.FfiRailCriteria
import uniffi.velox_app_ffi.FfiRailLiveTripAvailability
import uniffi.velox_app_ffi.FfiRailWagonAvailability
import uniffi.velox_app_ffi.FfiSavedPassenger
import uniffi.velox_app_ffi.FfiSniperTask
import uniffi.velox_app_ffi.FfiSniperTaskConfig
import uniffi.velox_app_ffi.FfiTariff
import uniffi.velox_app_ffi.FfiTriggerMode
import uniffi.velox_app_ffi.FfiWagonLayout

fun FfiRailWagonAvailability.toDomain(): RailWagonAvailabilityDomain = RailWagonAvailabilityDomain(
    wagonTypeId = wagonTypeId.toLong(),
    wagonTypeTitle = wagonTypeTitle,
    availableSeats = availableSeats.toInt(),
    lowerSeats = lowerSeats.toInt(),
    upperSeats = upperSeats.toInt(),
    priceTmt = priceTmt,
)

fun FfiRailLiveTripAvailability.toDomain(): RailLiveTripAvailabilityDomain = RailLiveTripAvailabilityDomain(
    tripId = tripId.toLong(),
    trainRunNumber = trainRunNumber,
    source = source,
    destination = destination,
    departureTime = departureTime,
    arrivalTime = arrivalTime,
    travelTimeMin = travelTimeMin.toInt(),
    distanceKm = distanceKm.toInt(),
    wagonClasses = wagonClasses.map { it.toDomain() },
)

fun FfiWagonLayout.toDomain(): WagonLayoutDomain = WagonLayoutDomain(
    code = code,
    width = width,
    height = height,
    seats = seats.map {
        WagonSeatCoordDomain(label = it.label, x = it.x, y = it.y, w = it.w, h = it.h)
    },
)

fun FfiSavedPassenger.toPassengerDraft(): PassengerDraft = PassengerDraft(
    id = "cloud_$id",
    name = name,
    surname = surname,
    dobIso = dob,
    gender = gender.lowercase(),
    tariff = "adult",
    identityType = identityType.lowercase(),
    identityPrefix = identityPrefix,
    identityNumber = identityNumber,
)

private fun FfiPassengerInput.toDraft(index: Int): PassengerDraft = PassengerDraft(
    id = "task_pax_$index",
    name = name,
    surname = surname,
    dobIso = dob,
    gender = if (gender == FfiGender.FEMALE) "female" else "male",
    tariff = if (tariff == FfiTariff.CHILD) "child" else "adult",
    identityType = when (identityType) {
        FfiIdentityType.BIRTH_CERTIFICATE -> "birth_certificate"
        FfiIdentityType.MILITARY_CARD -> "military_card"
        FfiIdentityType.PASSPORT -> "passport"
    },
    identityPrefix = identityPrefix,
    identityNumber = identityNumber,
    passportExpiryIso = passportExpiry ?: "",
    nationality = nationality?.trim()?.ifBlank { "TM" } ?: "TM",
)

private fun FfiBerthPreference.toDomain(): BerthPreferenceDomain = when (this) {
    FfiBerthPreference.ANY -> BerthPreferenceDomain.ANY
    FfiBerthPreference.LOWER_ONLY -> BerthPreferenceDomain.LOWER_ONLY
    FfiBerthPreference.UPPER_ONLY -> BerthPreferenceDomain.UPPER_ONLY
    FfiBerthPreference.LOWER_PREFERRED -> BerthPreferenceDomain.LOWER_PREFERRED
}

fun FfiSniperTask.toDomain(): SniperTaskDomain {
    val railCrit = (config.criteria as? FfiBookingCriteria.Rail)?.criteria
    val airCrit = (config.criteria as? FfiBookingCriteria.Air)?.criteria
    val allowedServices = railCrit?.allowedTrainNumbers ?: airCrit?.allowedFlightNumbers ?: emptyList()
    val preferredBank = railCrit?.preferredBank?.toVault()
        ?: airCrit?.preferredBank?.toVault()
        ?: VaultBankKind.ALTYN_ASYR
    val (isMidnight, scheduledAt, pollSec, windowSec) = when (val trig = config.trigger) {
        is FfiTriggerMode.Immediate -> Quadruple(false, null, trig.pollIntervalSec.toLong(), 240L)
        is FfiTriggerMode.MidnightRelease -> Quadruple(true, null, 2L, trig.windowSec.toLong())
        is FfiTriggerMode.ScheduledAt -> Quadruple(false, trig.runAtRfc3339, trig.pollIntervalSec.toLong(), 240L)
    }
    val (policyKind, cardId) = when (val pol = config.paymentPolicy) {
        FfiPaymentPolicy.NotifyOnly -> PaymentPolicyKind.NOTIFY_ONLY to ""
        is FfiPaymentPolicy.ReserveOnly -> PaymentPolicyKind.RESERVE_ONLY to ""
        is FfiPaymentPolicy.AutoPay -> PaymentPolicyKind.AUTO_PAY to pol.cardProfileId
    }
    val mappedAirCabins = airCrit?.cabinPriority?.map {
        when (it) {
            FfiAirCabinClass.ECONOMY -> AirCabinDomain.ECONOMY
            FfiAirCabinClass.COMFORT -> AirCabinDomain.COMFORT
            FfiAirCabinClass.BUSINESS -> AirCabinDomain.BUSINESS
        }
    } ?: emptyList()
    return SniperTaskDomain(
        id = id,
        name = name,
        mode = config.mode.toDomain(),
        originId = config.origin,
        destinationId = config.destination,
        travelDates = config.travelDates,
        returnDateIso = config.returnDate,
        passengers = config.passengers.mapIndexed { idx, p -> p.toDraft(idx) },
        contactPhoneDigits = config.contact.phoneDigits,
        contactEmail = config.contact.email,
        allowedServiceNumbers = allowedServices,
        railWagonTypes = railCrit?.wagonTypePriority ?: emptyList(),
        allowedWagonNumbers = railCrit?.allowedWagonNumbers ?: emptyList(),
        railBerthPref = railCrit?.berthPreference?.toDomain() ?: BerthPreferenceDomain.ANY,
        railSameCompartment = railCrit?.requireSameCompartment ?: false,
        preferMiddleCompartments = railCrit?.preferMiddleCompartments ?: true,
        extrasMinimal = railCrit?.extrasMinimal ?: true,
        airCabins = mappedAirCabins,
        airDirectOnly = airCrit?.directOnly ?: false,
        airRequireBaggage = airCrit?.requireBaggage ?: false,
        airRefundableOnly = airCrit?.refundableOnly ?: false,
        airResident = airCrit?.resident,
        departureTimeMin = config.departureTimeMin,
        departureTimeMax = config.departureTimeMax,
        preferredBank = preferredBank,
        isMidnightRelease = isMidnight,
        scheduledRunAtRfc3339 = scheduledAt,
        pollIntervalSec = pollSec,
        midnightWindowSec = windowSec,
        paymentPolicyMode = policyKind,
        autoPayCardId = cardId,
        maxTotalDirham = config.maxTotalDirham?.toLong(),
        dryRun = config.dryRun,
        status = status.toDomain(),
        // Attach the owning task id so payment reconcile can persist the verdict.
        bookingHold = bookingHold?.toDomain()?.copy(taskId = id),
        lastError = lastError,
    )
}

private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

fun CreateSniperTaskRequest.toFfiConfig(locale: AppLanguage): FfiSniperTaskConfig {
    val criteria = if (mode == TransportVertical.RAIL) {
        FfiBookingCriteria.Rail(
            FfiRailCriteria(
                allowedTrainNumbers = allowedServiceNumbers,
                wagonTypePriority = railWagonTypes,
                allowedWagonNumbers = allowedWagonNumbers,
                berthPreference = when (railBerthPref) {
                    BerthPreferenceDomain.ANY -> FfiBerthPreference.ANY
                    BerthPreferenceDomain.LOWER_ONLY -> FfiBerthPreference.LOWER_ONLY
                    BerthPreferenceDomain.UPPER_ONLY -> FfiBerthPreference.UPPER_ONLY
                    BerthPreferenceDomain.LOWER_PREFERRED -> FfiBerthPreference.LOWER_PREFERRED
                },
                requireSameCompartment = railSameCompartment,
                preferMiddleCompartments = preferMiddleCompartments,
                preferredBank = preferredBank.toFfi(),
                extrasMinimal = extrasMinimal,
            ),
        )
    } else {
        FfiBookingCriteria.Air(
            FfiAirCriteria(
                allowedFlightNumbers = allowedServiceNumbers,
                cabinPriority = airCabins.map {
                    when (it) {
                        AirCabinDomain.ECONOMY -> FfiAirCabinClass.ECONOMY
                        AirCabinDomain.COMFORT -> FfiAirCabinClass.COMFORT
                        AirCabinDomain.BUSINESS -> FfiAirCabinClass.BUSINESS
                    }
                },
                directOnly = airDirectOnly,
                requireBaggage = airRequireBaggage,
                refundableOnly = airRefundableOnly,
                preferredBank = preferredBank.toFfi(),
                resident = airResident,
            ),
        )
    }
    val sched = scheduledRunAtRfc3339?.takeIf { it.isNotBlank() }
    val trigger = when {
        isMidnightRelease -> FfiTriggerMode.MidnightRelease(midnightWindowSec.toULong())
        sched != null -> FfiTriggerMode.ScheduledAt(
            runAtRfc3339 = sched,
            pollIntervalSec = pollIntervalSec.coerceAtLeast(1L).toULong(),
        )
        else -> FfiTriggerMode.Immediate(pollIntervalSec.coerceAtLeast(1L).toULong())
    }
    val paymentPolicy = when (paymentPolicyMode) {
        PaymentPolicyKind.NOTIFY_ONLY -> FfiPaymentPolicy.NotifyOnly
        PaymentPolicyKind.RESERVE_ONLY -> FfiPaymentPolicy.ReserveOnly(preferredBank.toFfi())
        PaymentPolicyKind.AUTO_PAY -> FfiPaymentPolicy.AutoPay(autoPayCardId, preferredBank.toFfi())
    }
    return FfiSniperTaskConfig(
        mode = mode.toFfi(),
        origin = originId,
        destination = destinationId,
        travelDates = travelDates,
        returnDate = returnDateIso?.takeIf { it.isNotBlank() },
        passengers = passengers.map { it.toFfi() },
        contact = FfiContactInfo(phoneDigits = contactPhoneDigits, email = contactEmail),
        criteria = criteria,
        departureTimeMin = departureTimeMin?.takeIf { it.isNotBlank() },
        departureTimeMax = departureTimeMax?.takeIf { it.isNotBlank() },
        maxTotalDirham = maxTotalDirham?.takeIf { it > 0L }?.toULong(),
        trigger = trigger,
        paymentPolicy = paymentPolicy,
        locale = locale.toFfi(),
        dryRun = dryRun,
    )
}
