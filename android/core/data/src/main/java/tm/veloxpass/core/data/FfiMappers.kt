package tm.veloxpass.core.data

import tm.veloxpass.core.model.AcsChallengeDomain
import tm.veloxpass.core.model.AcsHiddenFieldDomain
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AirCabinOptionDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CreateSniperTaskRequest
import tm.veloxpass.core.model.HoldSummaryDomain
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentOutcomeDomain
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.PaymentSessionInfoDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.VaultBankKind
import uniffi.velox_app_ffi.FfiAcsChallenge
import uniffi.velox_app_ffi.FfiAcsHiddenField
import uniffi.velox_app_ffi.FfiAirCabinClass
import uniffi.velox_app_ffi.FfiAirCabinOption
import uniffi.velox_app_ffi.FfiAirCriteria
import uniffi.velox_app_ffi.FfiAirport
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiBerthPreference
import uniffi.velox_app_ffi.FfiBookingCriteria
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiCardCredentials
import uniffi.velox_app_ffi.FfiContactInfo
import uniffi.velox_app_ffi.FfiGender
import uniffi.velox_app_ffi.FfiHoldSummary
import uniffi.velox_app_ffi.FfiIdentityType
import uniffi.velox_app_ffi.FfiLicenseState
import uniffi.velox_app_ffi.FfiLicenseStatus
import uniffi.velox_app_ffi.FfiLocale
import uniffi.velox_app_ffi.FfiPassengerInput
import uniffi.velox_app_ffi.FfiPaymentOutcome
import uniffi.velox_app_ffi.FfiPaymentPolicy
import uniffi.velox_app_ffi.FfiPaymentSessionInfo
import uniffi.velox_app_ffi.FfiRailCriteria
import uniffi.velox_app_ffi.FfiScheduleEntry
import uniffi.velox_app_ffi.FfiSniperTask
import uniffi.velox_app_ffi.FfiSniperTaskConfig
import uniffi.velox_app_ffi.FfiStation
import uniffi.velox_app_ffi.FfiTariff
import uniffi.velox_app_ffi.FfiTaskLogEntry
import uniffi.velox_app_ffi.FfiTaskStatus
import uniffi.velox_app_ffi.FfiTicketPass
import uniffi.velox_app_ffi.FfiTransportMode
import uniffi.velox_app_ffi.FfiTriggerMode
import uniffi.velox_app_ffi.FfiTripOffer

fun AppLanguage.toFfi(): FfiLocale = when (this) {
    AppLanguage.TK -> FfiLocale.TK
    AppLanguage.RU -> FfiLocale.RU
    AppLanguage.EN -> FfiLocale.EN
}

fun FfiLocale.toDomain(): AppLanguage = when (this) {
    FfiLocale.TK -> AppLanguage.TK
    FfiLocale.RU -> AppLanguage.RU
    FfiLocale.EN -> AppLanguage.EN
}

fun TransportVertical.toFfi(): FfiTransportMode = when (this) {
    TransportVertical.RAIL -> FfiTransportMode.RAIL
    TransportVertical.AIR -> FfiTransportMode.AIR
}

fun FfiTransportMode.toDomain(): TransportVertical = when (this) {
    FfiTransportMode.RAIL -> TransportVertical.RAIL
    FfiTransportMode.AIR -> TransportVertical.AIR
}

fun VaultBankKind.toFfi(): FfiBankKind = when (this) {
    VaultBankKind.ALTYN_ASYR -> FfiBankKind.ALTYN_ASYR
    VaultBankKind.SENAGAT_BANK -> FfiBankKind.SENAGAT_BANK
}

fun FfiBankKind.toVault(): VaultBankKind = when (this) {
    FfiBankKind.ALTYN_ASYR -> VaultBankKind.ALTYN_ASYR
    FfiBankKind.SENAGAT_BANK -> VaultBankKind.SENAGAT_BANK
}

fun SavedCardProfile.toFfiCredentials(): FfiCardCredentials = FfiCardCredentials(
    bank = bank.toFfi(),
    pan = pan,
    expiryMonth = month,
    expiryYear = year,
    cardholder = cardholder,
    cvc = cvc,
)

fun PassengerDraft.toFfi(): FfiPassengerInput = FfiPassengerInput(
    name = name.trim(),
    surname = surname.trim(),
    dob = dobIso.trim(),
    gender = if (gender == "female") FfiGender.FEMALE else FfiGender.MALE,
    tariff = if (tariff == "child") FfiTariff.CHILD else FfiTariff.ADULT,
    identityType = when (identityType) {
        "birth_certificate" -> FfiIdentityType.BIRTH_CERTIFICATE
        "military_card" -> FfiIdentityType.MILITARY_CARD
        else -> FfiIdentityType.PASSPORT
    },
    identityPrefix = identityPrefix.trim(),
    identityNumber = identityNumber.trim(),
    nationality = "TM",
    passportExpiry = passportExpiryIso.trim().takeIf { it.isNotEmpty() },
)

fun FfiLicenseState.toUi(): LicenseUiState = LicenseUiState(
    deviceId = deviceId,
    status = when (status) {
        FfiLicenseStatus.UNREGISTERED -> LicenseStatusKind.UNREGISTERED
        FfiLicenseStatus.PENDING -> LicenseStatusKind.PENDING
        FfiLicenseStatus.ACTIVE -> LicenseStatusKind.ACTIVE
        FfiLicenseStatus.BLOCKED -> LicenseStatusKind.BLOCKED
        FfiLicenseStatus.EXPIRED -> LicenseStatusKind.EXPIRED
    },
    expiresAtUnix = expiresAt,
    issuedAtUnix = issuedAt,
    detail = detail,
)

fun FfiStation.toDomain(): StationItem = StationItem(
    id = id.toLong(),
    titleTm = titleTm,
    titleRu = titleRu,
    titleEn = titleEn,
)

fun FfiAirport.toDomain(): AirportItem = AirportItem(
    code = code,
    titleTk = titleTk,
    titleRu = titleRu,
    titleEn = titleEn,
    cityTk = cityTk,
    cityRu = cityRu,
    cityEn = cityEn,
)

fun FfiScheduleEntry.toDomain(): ScheduleEntryDomain = ScheduleEntryDomain(
    mode = mode.toDomain(),
    serviceNumber = serviceNumber,
    originLabel = originLabel,
    destinationLabel = destinationLabel,
    departureTime = departureTime,
    arrivalTime = arrivalTime,
    durationLabel = durationLabel,
    operatingDays = operatingDays,
    summaryNote = summaryNote,
)

fun FfiAirCabinOption.toDomain(): AirCabinOptionDomain = AirCabinOptionDomain(
    fareId = fareId,
    cabin = when (cabin) {
        FfiAirCabinClass.ECONOMY -> AirCabinDomain.ECONOMY
        FfiAirCabinClass.COMFORT -> AirCabinDomain.COMFORT
        FfiAirCabinClass.BUSINESS -> AirCabinDomain.BUSINESS
    },
    priceDirham = priceDirham.toLong(),
    seatsLeft = seatsLeft.toInt(),
    baggageKg = baggageKg.toInt(),
    refundable = refundable,
)

fun FfiTripOffer.toDomain(): TripOfferDomain = TripOfferDomain(
    offerId = offerId,
    mode = mode.toDomain(),
    serviceNumber = serviceNumber,
    travelDate = travelDate,
    departureTime = departureTime,
    arrivalTime = arrivalTime,
    originLabel = originLabel,
    destinationLabel = destinationLabel,
    minPriceDirham = minPriceDirham.toLong(),
    availableCount = availableCount.toInt(),
    railWagonClasses = railWagonClasses,
    airCabins = airCabins.map { it.toDomain() },
)

fun FfiHoldSummary.toDomain(): HoldSummaryDomain = HoldSummaryDomain(
    mode = mode.toDomain(),
    serviceNumber = serviceNumber,
    origin = origin,
    destination = destination,
    departureAt = departureAt,
    arrivalAt = arrivalAt,
    unitLabel = unitLabel,
    totalDirham = totalDirham.toLong(),
    pnrOrBookingCode = pnrOrBookingCode,
)

fun HoldSummaryDomain.toFfi(): FfiHoldSummary = FfiHoldSummary(
    mode = mode.toFfi(),
    serviceNumber = serviceNumber,
    origin = origin,
    destination = destination,
    departureAt = departureAt,
    arrivalAt = arrivalAt,
    unitLabel = unitLabel,
    totalDirham = totalDirham.toULong(),
    pnrOrBookingCode = pnrOrBookingCode,
)

fun FfiBookingHold.toDomain(): BookingHoldDomain = BookingHoldDomain(
    holdId = holdId,
    checkoutUrl = checkoutUrl,
    bank = bank.toVault(),
    mdOrder = mdOrder,
    totalDirham = totalDirham.toLong(),
    expiresAtUnix = expiresAtUnix,
    summary = summary.toDomain(),
)

fun BookingHoldDomain.toFfi(): FfiBookingHold = FfiBookingHold(
    holdId = holdId,
    checkoutUrl = checkoutUrl,
    bank = bank.toFfi(),
    mdOrder = mdOrder,
    totalDirham = totalDirham.toULong(),
    expiresAtUnix = expiresAtUnix,
    summary = summary.toFfi(),
)

fun FfiTicketPass.toDomain(): TicketPassDomain = TicketPassDomain(
    ticketId = ticketId,
    bookingReference = bookingReference,
    mode = mode.toDomain(),
    serviceNumber = serviceNumber,
    origin = origin,
    destination = destination,
    departureAt = departureAt,
    arrivalAt = arrivalAt,
    passengerName = passengerName,
    unitAssignment = unitAssignment,
    totalDirham = totalDirham.toLong(),
    qrPayload = qrPayload,
    statusLabel = statusLabel,
)

fun FfiTaskStatus.toDomain(): TaskStatusDomain = when (this) {
    FfiTaskStatus.PENDING -> TaskStatusDomain.PENDING
    FfiTaskStatus.RUNNING -> TaskStatusDomain.RUNNING
    FfiTaskStatus.BOOKING_LOCKED -> TaskStatusDomain.BOOKING_LOCKED
    FfiTaskStatus.PAYING -> TaskStatusDomain.PAYING
    FfiTaskStatus.COMPLETED -> TaskStatusDomain.COMPLETED
    FfiTaskStatus.FAILED -> TaskStatusDomain.FAILED
    FfiTaskStatus.CANCELLED -> TaskStatusDomain.CANCELLED
}

fun FfiTaskLogEntry.toDomain(): TaskLogDomain = TaskLogDomain(
    id = id,
    taskId = taskId,
    timestampUnix = ts,
    message = message,
)

fun FfiSniperTask.toDomain(): SniperTaskDomain = SniperTaskDomain(
    id = id,
    name = name,
    mode = config.mode.toDomain(),
    travelDates = config.travelDates,
    status = status.toDomain(),
    bookingHold = bookingHold?.toDomain(),
    lastError = lastError,
)

fun CreateSniperTaskRequest.toFfiConfig(locale: AppLanguage): FfiSniperTaskConfig {
    val criteria = if (mode == TransportVertical.RAIL) {
        FfiBookingCriteria.Rail(
            FfiRailCriteria(
                allowedTrainNumbers = allowedServiceNumbers,
                wagonTypePriority = railWagonTypes,
                allowedWagonNumbers = emptyList(),
                berthPreference = when (railBerthPref) {
                    BerthPreferenceDomain.ANY -> FfiBerthPreference.ANY
                    BerthPreferenceDomain.LOWER_ONLY -> FfiBerthPreference.LOWER_ONLY
                    BerthPreferenceDomain.UPPER_ONLY -> FfiBerthPreference.UPPER_ONLY
                    BerthPreferenceDomain.LOWER_PREFERRED -> FfiBerthPreference.LOWER_PREFERRED
                },
                requireSameCompartment = railSameCompartment,
                preferMiddleCompartments = true,
                preferredBank = preferredBank.toFfi(),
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
            ),
        )
    }
    val trigger = if (isMidnightRelease) {
        FfiTriggerMode.MidnightRelease(midnightWindowSec.toULong())
    } else {
        FfiTriggerMode.Immediate(pollIntervalSec.toULong())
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
        returnDate = null,
        passengers = passengers.map { it.toFfi() },
        contact = FfiContactInfo(phoneDigits = contactPhoneDigits, email = contactEmail),
        criteria = criteria,
        departureTimeMin = null,
        departureTimeMax = null,
        maxTotalDirham = null,
        trigger = trigger,
        paymentPolicy = paymentPolicy,
        locale = locale.toFfi(),
        dryRun = dryRun,
    )
}

fun FfiAcsChallenge.toDomain(): AcsChallengeDomain = AcsChallengeDomain(
    bank = bank.toVault(),
    actionUrl = actionUrl,
    maskedPhone = maskedPhone,
    hiddenFields = hiddenFields.map { AcsHiddenFieldDomain(it.name, it.value) },
    otpFieldName = otpFieldName,
    errorMessage = errorMessage,
)

fun AcsHiddenFieldDomain.toFfi(): FfiAcsHiddenField = FfiAcsHiddenField(name = name, value = value)

fun FfiPaymentOutcome.toDomain(): PaymentOutcomeDomain = when (this) {
    is FfiPaymentOutcome.Completed -> PaymentOutcomeDomain.Completed
    is FfiPaymentOutcome.Redirected -> PaymentOutcomeDomain.Redirected(targetUrl)
    is FfiPaymentOutcome.AcsOtpRequired -> PaymentOutcomeDomain.AcsOtpRequired(challenge.toDomain())
    is FfiPaymentOutcome.AcsFallbackRequired -> PaymentOutcomeDomain.AcsFallbackRequired(actionUrl)
}

fun FfiPaymentSessionInfo.toDomain(): PaymentSessionInfoDomain = PaymentSessionInfoDomain(
    remainingSecs = remainingSecs,
    isPaid = isPaid,
)
