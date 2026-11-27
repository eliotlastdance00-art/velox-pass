package tm.veloxpass.core.data

import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.LicenseStatusKind
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiCardCredentials
import uniffi.velox_app_ffi.FfiGender
import uniffi.velox_app_ffi.FfiIdentityType
import uniffi.velox_app_ffi.FfiLicenseState
import uniffi.velox_app_ffi.FfiLicenseStatus
import uniffi.velox_app_ffi.FfiLocale
import uniffi.velox_app_ffi.FfiPassengerInput
import uniffi.velox_app_ffi.FfiTariff
import uniffi.velox_app_ffi.FfiTransportMode

fun AppLanguage.toFfi(): FfiLocale = when (this) {
    AppLanguage.TK -> FfiLocale.TK
    AppLanguage.RU -> FfiLocale.RU
    AppLanguage.EN -> FfiLocale.EN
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
