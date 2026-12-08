package tm.veloxpass.core.designsystem

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import tm.veloxpass.core.model.AppErrorCode

private val staticErrorResMap: Map<AppErrorCode, Int> = mapOf(
    AppErrorCode.OFFLINE to R.string.err_offline_desc,
    AppErrorCode.SESSION_EXPIRED to R.string.err_auth_desc,
    AppErrorCode.USER_NOT_FOUND to R.string.err_user_not_found,
    AppErrorCode.INVALID_CREDENTIALS to R.string.err_invalid_credentials,
    AppErrorCode.SERVICE_UNAVAILABLE to R.string.err_service_desc,
    AppErrorCode.INTERNAL_ERROR to R.string.err_internal,
    AppErrorCode.BAD_PHONE to R.string.err_bad_phone,
    AppErrorCode.BAD_OPERATOR_CODE to R.string.err_bad_operator,
    AppErrorCode.WRONG_OTP to R.string.err_wrong_otp,
    AppErrorCode.OTP_REQUIRED to R.string.err_otp_required,
    AppErrorCode.PASSWORD_REQUIRED to R.string.err_password_required,
    AppErrorCode.CAPTCHA_REQUIRED to R.string.err_captcha_required,
    AppErrorCode.INVALID_CAPTCHA to R.string.err_invalid_captcha,
    AppErrorCode.ROUTE_SAME to R.string.err_route_same,
    AppErrorCode.ROUTE_REQUIRED to R.string.err_route_required,
    AppErrorCode.INVALID_TRAVEL_DATE to R.string.err_invalid_travel_date,
    AppErrorCode.PAST_TRAVEL_DATE to R.string.err_past_travel_date,
    AppErrorCode.INVALID_RETURN_DATE to R.string.err_invalid_return_date,
    AppErrorCode.PASSENGER_REQUIRED to R.string.err_passenger_required,
    AppErrorCode.PASSENGER_INCOMPLETE to R.string.err_passenger_incomplete,
    AppErrorCode.PASSENGER_INVALID_DOB to R.string.err_passenger_invalid_dob,
    AppErrorCode.PASSENGER_INVALID_PASSPORT_EXPIRY to R.string.err_passenger_invalid_passport_expiry,
    AppErrorCode.PASSENGER_PASSPORT_EXPIRING_SOON to R.string.err_passenger_passport_expiring_soon,
    AppErrorCode.DUPLICATE_ACTIVE_BOOKING_RISK to R.string.err_duplicate_active_booking_risk,
    AppErrorCode.CONTACT_PHONE_INVALID to R.string.err_contact_phone_invalid,
    AppErrorCode.CONTACT_EMAIL_INVALID to R.string.err_contact_email_invalid,
    AppErrorCode.AIR_INFANT_NEEDS_ADULT to R.string.err_air_infant_needs_adult,
    AppErrorCode.INVALID_TIME_RANGE to R.string.err_invalid_time_range,
    AppErrorCode.INVALID_SCHEDULED_TIME to R.string.err_invalid_scheduled_time,
    AppErrorCode.PAST_SCHEDULED_TIME to R.string.err_past_scheduled_time,
    AppErrorCode.AUTOPAY_CARD_REQUIRED to R.string.err_autopay_card_required,
    AppErrorCode.BUDGET_INVALID to R.string.err_budget_invalid,
    AppErrorCode.INVENTORY_TAKEN to R.string.err_inventory_taken,
    AppErrorCode.INVENTORY_MISMATCH to R.string.err_inventory_mismatch,
    AppErrorCode.MIDNIGHT_WINDOW_EXPIRED to R.string.err_midnight_window_expired,
    AppErrorCode.TRIP_DEPARTED to R.string.err_trip_departed,
    AppErrorCode.PRICE_LIMIT_EXCEEDED to R.string.err_price_limit_exceeded,
    AppErrorCode.CARD_LUHN_INVALID to R.string.err_card_luhn_invalid,
    AppErrorCode.CARD_FIELDS_REQUIRED to R.string.err_card_fields_required,
    AppErrorCode.CARD_NOT_SELECTED to R.string.err_card_not_selected,
    AppErrorCode.CVC_REQUIRED to R.string.err_cvc_required,
    AppErrorCode.OTP_CODE_REQUIRED to R.string.err_otp_code_required,
    AppErrorCode.INSUFFICIENT_FUNDS to R.string.err_insufficient_funds,
    AppErrorCode.CARD_EXPIRED to R.string.err_card_expired,
    AppErrorCode.INVALID_CARD to R.string.err_invalid_card,
    AppErrorCode.CARD_DECLINED to R.string.err_card_declined,
    AppErrorCode.PAYMENT_EXPIRED to R.string.err_payment_expired,
    AppErrorCode.PAYMENT_UNCONFIRMED to R.string.err_payment_unconfirmed,
    AppErrorCode.ORDER_ALREADY_PAID to R.string.err_order_already_paid,
    AppErrorCode.OTP_ATTEMPTS_EXCEEDED to R.string.err_otp_attempts_exceeded,
    AppErrorCode.PAYMENT_FAILED to R.string.err_payment_failed,
    AppErrorCode.CANCELLED to R.string.err_cancelled,
    AppErrorCode.VAULT_ENCRYPTION_UNAVAILABLE to R.string.err_vault_encryption_unavailable,
)

private val knownPhraseResPairs: List<Pair<List<String>, Int>> = listOf(
    listOf("insufficient", "not enough funds") to R.string.err_insufficient_funds,
    listOf("card declined", "declined") to R.string.err_card_declined,
    listOf("card expired") to R.string.err_card_expired,
    listOf("payment expired") to R.string.err_payment_expired,
    listOf("inventory taken", "places are taken") to R.string.err_inventory_taken,
    listOf("midnight release window") to R.string.err_midnight_window_expired,
    listOf("departed", "sales closed") to R.string.err_trip_departed,
    listOf("price limit") to R.string.err_price_limit_exceeded,
    listOf("wrong otp", "incorrect otp") to R.string.err_wrong_otp,
)

private val offlineSignals = listOf(
    "error sending request", "dns", "failed to lookup", "connection refused",
    "connection reset", "network", "unreachable", "broken pipe", "socket", "eof",
)

private val rateLimitSignals = listOf(
    "too many", "rate limit", "429", "çäklendirildi", "örän köp synanyşyk", "слишком много",
)

private val authSignals = listOf(
    "401", "403", "unauthorized", "unauthenticated", "session expired", "sessiýa", "сессия истекла",
)

private val technicalSignals = listOf(
    "protocol error", "internal error", "reqwest", "serde", "json", "http ",
    "502", "503", "504", "500", "not claimable", "join failed", "sqlite",
    "exception", "callback", "panic", "stack", "railway", "http://",
    "https://", "schedule fetch failed", "not found in securevault",
)

fun errorToken(code: AppErrorCode, arg: String? = null): String =
    if (arg.isNullOrBlank()) "@err:${code.name}" else "@err:${code.name}:$arg"

fun resolveAppErrorCode(context: Context, code: AppErrorCode, arg: String? = null): String {
    if (code == AppErrorCode.RATE_LIMITED) {
        val sec = arg?.toLongOrNull()
        return if (sec != null && sec > 0L) {
            context.getString(R.string.err_rate_limit_wait_fmt, sec)
        } else {
            context.getString(R.string.err_rate_limit_desc)
        }
    }
    val resId = staticErrorResMap[code] ?: R.string.err_service_desc
    return context.getString(resId)
}

fun parseErrorToken(rawMessage: String?): Pair<AppErrorCode, String?>? {
    val raw = rawMessage?.trim() ?: return null
    if (!raw.startsWith("@err:")) return null
    val parts = raw.removePrefix("@err:").split(':', limit = 2)
    val code = runCatching { AppErrorCode.valueOf(parts[0]) }.getOrNull() ?: return null
    return code to parts.getOrNull(1)
}

fun formatErrorBannerText(context: Context, rawMessage: String?): String =
    parseErrorToken(rawMessage)?.let { (code, arg) -> resolveAppErrorCode(context, code, arg) }
        ?: classifyUiMessage(context, rawMessage).description

fun isDeviceOnline(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        hasActiveNetworkTransport(caps)
}

private fun hasActiveNetworkTransport(caps: NetworkCapabilities): Boolean =
    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)

fun classifyUiMessage(context: Context, rawMessage: String?): UiErrorInfo {
    parseErrorToken(rawMessage)?.let { (code, arg) ->
        return buildTokenErrorInfo(context, code, arg)
    }
    val raw = rawMessage.orEmpty()
    val lower = raw.lowercase()
    return when {
        isOfflineMessage(context, lower) -> UiErrorInfo(
            kind = UiErrorKind.OFFLINE,
            title = context.getString(R.string.err_offline_title),
            description = context.getString(R.string.err_offline_desc),
        )
        rateLimitSignals.any { lower.contains(it) } -> UiErrorInfo(
            kind = UiErrorKind.RATE_LIMITED,
            title = context.getString(R.string.err_rate_limit_title),
            description = context.getString(R.string.err_rate_limit_desc),
        )
        authSignals.any { lower.contains(it) } -> UiErrorInfo(
            kind = UiErrorKind.AUTH,
            title = context.getString(R.string.err_auth_title),
            description = context.getString(R.string.err_auth_desc),
        )
        else -> buildServiceErrorInfo(context, raw, lower)
    }
}

private fun buildTokenErrorInfo(context: Context, code: AppErrorCode, arg: String?): UiErrorInfo {
    val kind = when (code) {
        AppErrorCode.OFFLINE -> UiErrorKind.OFFLINE
        AppErrorCode.RATE_LIMITED -> UiErrorKind.RATE_LIMITED
        AppErrorCode.SESSION_EXPIRED,
        AppErrorCode.USER_NOT_FOUND,
        AppErrorCode.INVALID_CREDENTIALS, -> UiErrorKind.AUTH
        else -> UiErrorKind.SERVICE
    }
    val titleRes = when (kind) {
        UiErrorKind.OFFLINE -> R.string.err_offline_title
        UiErrorKind.RATE_LIMITED -> R.string.err_rate_limit_title
        UiErrorKind.AUTH -> R.string.err_auth_title
        UiErrorKind.SERVICE -> R.string.err_service_title
    }
    return UiErrorInfo(
        kind = kind,
        title = context.getString(titleRes),
        description = resolveAppErrorCode(context, code, arg),
    )
}

private fun isOfflineMessage(context: Context, lower: String): Boolean {
    val isSessionTimeout = lower.contains("сесси") ||
        lower.contains("session timed out") ||
        lower.contains("3 min") ||
        lower.contains("3 minut") ||
        lower.contains("3 мин")
    val hasTimeout = !isSessionTimeout && (lower.contains("timed out") || lower.contains("timeout"))
    return !isDeviceOnline(context) || hasTimeout || offlineSignals.any { lower.contains(it) }
}

private fun buildServiceErrorInfo(context: Context, raw: String, lower: String): UiErrorInfo {
    val mappedRes = knownPhraseResPairs.firstOrNull { (keys, _) ->
        keys.any { lower.contains(it) }
    }?.second
    val description = when {
        mappedRes != null -> context.getString(mappedRes)
        technicalSignals.any { lower.contains(it) } -> context.getString(R.string.err_service_desc)
        else -> raw.trim().takeIf { it.isNotBlank() } ?: context.getString(R.string.err_service_desc)
    }
    return UiErrorInfo(
        kind = UiErrorKind.SERVICE,
        title = context.getString(R.string.err_service_title),
        description = description,
    )
}
