package tm.veloxpass.core.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tm.veloxpass.core.model.AppErrorCode
import uniffi.velox_app_ffi.FfiException

data class UiErrorInfo(
    val code: AppErrorCode,
    val message: String,
    val isAuthRequired: Boolean = false,
    val rateLimitSeconds: Long = 0L,
) {
    /** Token prefix recognized by `classifyUiMessage` so ViewModels never leak raw English text. */
    fun toUiToken(): String = if (code == AppErrorCode.RATE_LIMITED && rateLimitSeconds > 0L) {
        "@err:RATE_LIMITED:$rateLimitSeconds"
    } else {
        "@err:${code.name}"
    }
}

suspend inline fun <T> runFfiCatching(crossinline block: suspend () -> T): Result<T> =
    withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

fun classifyFfiError(error: Throwable): UiErrorInfo {
    val raw = error.message.orEmpty()
    val lower = raw.lowercase()
    val isOffline = lower.contains("error sending request") ||
        lower.contains("failed to lookup") ||
        lower.contains("dns") ||
        lower.contains("connection refused") ||
        lower.contains("connection reset") ||
        lower.contains("network") ||
        lower.contains("unreachable") ||
        lower.contains("broken pipe") ||
        lower.contains("timed out") ||
        lower.contains("timeout")

    if (isOffline && error !is FfiException.SessionExpired) {
        return UiErrorInfo(
            code = AppErrorCode.OFFLINE,
            message = "@err:${AppErrorCode.OFFLINE.name}",
        )
    }

    val code = when (error) {
        is FfiException.BadPhone -> AppErrorCode.BAD_PHONE
        is FfiException.BadOperatorCode -> AppErrorCode.BAD_OPERATOR_CODE
        is FfiException.WrongOtp -> AppErrorCode.WRONG_OTP
        is FfiException.CaptchaRequired -> AppErrorCode.CAPTCHA_REQUIRED
        is FfiException.InvalidCaptcha -> AppErrorCode.INVALID_CAPTCHA
        is FfiException.RateLimited -> AppErrorCode.RATE_LIMITED
        is FfiException.SessionExpired -> AppErrorCode.SESSION_EXPIRED
        is FfiException.UserNotFound -> AppErrorCode.USER_NOT_FOUND
        is FfiException.InvalidCredentials -> AppErrorCode.INVALID_CREDENTIALS
        is FfiException.InventoryTaken -> AppErrorCode.INVENTORY_TAKEN
        is FfiException.InventoryMismatch -> AppErrorCode.INVENTORY_MISMATCH
        is FfiException.MidnightWindowExpired -> AppErrorCode.MIDNIGHT_WINDOW_EXPIRED
        is FfiException.TripDeparted -> AppErrorCode.TRIP_DEPARTED
        is FfiException.InvalidForm -> mapInvalidFormCode(lower)
        is FfiException.PriceLimitExceeded -> AppErrorCode.PRICE_LIMIT_EXCEEDED
        is FfiException.InsufficientFunds -> AppErrorCode.INSUFFICIENT_FUNDS
        is FfiException.CardExpired -> AppErrorCode.CARD_EXPIRED
        is FfiException.InvalidCard -> AppErrorCode.INVALID_CARD
        is FfiException.CardDeclined -> AppErrorCode.CARD_DECLINED
        is FfiException.PaymentExpired -> AppErrorCode.PAYMENT_EXPIRED
        is FfiException.OrderAlreadyPaid -> AppErrorCode.ORDER_ALREADY_PAID
        is FfiException.OtpAttemptsExceeded -> AppErrorCode.OTP_ATTEMPTS_EXCEEDED
        is FfiException.PaymentException -> AppErrorCode.PAYMENT_FAILED
        is FfiException.ProviderNotRegistered -> AppErrorCode.SERVICE_UNAVAILABLE
        is FfiException.Cancelled -> AppErrorCode.CANCELLED
        is FfiException.Protocol -> AppErrorCode.SERVICE_UNAVAILABLE
        is FfiException.Internal -> AppErrorCode.INTERNAL_ERROR
        else -> inferCodeFromMessage(lower)
    }

    val cooldown = if (error is FfiException.RateLimited) {
        error.retryAfterSec?.toLong() ?: 15L
    } else {
        0L
    }
    val isAuth = code == AppErrorCode.SESSION_EXPIRED || code == AppErrorCode.USER_NOT_FOUND
    val token = if (code == AppErrorCode.RATE_LIMITED && cooldown > 0L) {
        "@err:RATE_LIMITED:$cooldown"
    } else {
        "@err:${code.name}"
    }
    return UiErrorInfo(
        code = code,
        message = token,
        isAuthRequired = isAuth,
        rateLimitSeconds = cooldown,
    )
}

private fun mapInvalidFormCode(lower: String): AppErrorCode = when {
    lower.contains("email") -> AppErrorCode.CONTACT_EMAIL_INVALID
    lower.contains("infant") -> AppErrorCode.AIR_INFANT_NEEDS_ADULT
    lower.contains("differ") -> AppErrorCode.ROUTE_SAME
    lower.contains("origin") || lower.contains("destination") -> AppErrorCode.ROUTE_REQUIRED
    lower.contains("return") -> AppErrorCode.INVALID_RETURN_DATE
    lower.contains("travel date") -> AppErrorCode.INVALID_TRAVEL_DATE
    lower.contains("passenger") || lower.contains("document") || lower.contains("birth") ->
        AppErrorCode.PASSENGER_INCOMPLETE
    lower.contains("time") || lower.contains("schedule") -> AppErrorCode.INVALID_SCHEDULED_TIME
    else -> AppErrorCode.SERVICE_UNAVAILABLE
}

private fun inferCodeFromMessage(lower: String): AppErrorCode = when {
    lower.contains("429") || lower.contains("rate limit") || lower.contains("too many") ->
        AppErrorCode.RATE_LIMITED
    lower.contains("401") || lower.contains("403") || lower.contains("session expired") ||
        lower.contains("unauthorized") -> AppErrorCode.SESSION_EXPIRED
    lower.contains("not enough funds") || lower.contains("insufficient") ->
        AppErrorCode.INSUFFICIENT_FUNDS
    lower.contains("declined") -> AppErrorCode.CARD_DECLINED
    lower.contains("expired") -> AppErrorCode.PAYMENT_EXPIRED
    else -> AppErrorCode.SERVICE_UNAVAILABLE
}

fun formatDirhamTmt(dirham: ULong): String {
    val total = dirham.toLong()
    val manat = total / 100L
    val tenge = total % 100L
    return if (tenge == 0L) "$manat TMT" else "$manat.${tenge.toString().padStart(2, '0')} TMT"
}
