package tm.veloxpass.core.designsystem

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import tm.veloxpass.core.model.AppErrorCode

enum class UiErrorKind {
    OFFLINE,
    AUTH,
    RATE_LIMITED,
    SERVICE,
}

data class UiErrorInfo(
    val kind: UiErrorKind,
    val title: String,
    val description: String,
)

fun errorToken(code: AppErrorCode, arg: String? = null): String =
    if (arg.isNullOrBlank()) "@err:${code.name}" else "@err:${code.name}:$arg"

fun resolveAppErrorCode(context: Context, code: AppErrorCode, arg: String? = null): String = when (code) {
    AppErrorCode.OFFLINE -> context.getString(R.string.err_offline_desc)
    AppErrorCode.RATE_LIMITED -> {
        val sec = arg?.toLongOrNull()
        if (sec != null && sec > 0L) {
            context.getString(R.string.err_rate_limit_wait_fmt, sec)
        } else {
            context.getString(R.string.err_rate_limit_desc)
        }
    }
    AppErrorCode.SESSION_EXPIRED -> context.getString(R.string.err_auth_desc)
    AppErrorCode.USER_NOT_FOUND -> context.getString(R.string.err_user_not_found)
    AppErrorCode.INVALID_CREDENTIALS -> context.getString(R.string.err_invalid_credentials)
    AppErrorCode.SERVICE_UNAVAILABLE -> context.getString(R.string.err_service_desc)
    AppErrorCode.INTERNAL_ERROR -> context.getString(R.string.err_internal)
    AppErrorCode.BAD_PHONE -> context.getString(R.string.err_bad_phone)
    AppErrorCode.BAD_OPERATOR_CODE -> context.getString(R.string.err_bad_operator)
    AppErrorCode.WRONG_OTP -> context.getString(R.string.err_wrong_otp)
    AppErrorCode.OTP_REQUIRED -> context.getString(R.string.err_otp_required)
    AppErrorCode.PASSWORD_REQUIRED -> context.getString(R.string.err_password_required)
    AppErrorCode.CAPTCHA_REQUIRED -> context.getString(R.string.err_captcha_required)
    AppErrorCode.INVALID_CAPTCHA -> context.getString(R.string.err_invalid_captcha)
    AppErrorCode.ROUTE_SAME -> context.getString(R.string.err_route_same)
    AppErrorCode.ROUTE_REQUIRED -> context.getString(R.string.err_route_required)
    AppErrorCode.INVALID_TRAVEL_DATE -> context.getString(R.string.err_invalid_travel_date)
    AppErrorCode.PAST_TRAVEL_DATE -> context.getString(R.string.err_past_travel_date)
    AppErrorCode.INVALID_RETURN_DATE -> context.getString(R.string.err_invalid_return_date)
    AppErrorCode.PASSENGER_REQUIRED -> context.getString(R.string.err_passenger_required)
    AppErrorCode.PASSENGER_INCOMPLETE -> context.getString(R.string.err_passenger_incomplete)
    AppErrorCode.PASSENGER_INVALID_DOB -> context.getString(R.string.err_passenger_invalid_dob)
    AppErrorCode.PASSENGER_INVALID_PASSPORT_EXPIRY ->
        context.getString(R.string.err_passenger_invalid_passport_expiry)
    AppErrorCode.PASSENGER_PASSPORT_EXPIRING_SOON ->
        context.getString(R.string.err_passenger_passport_expiring_soon)
    AppErrorCode.DUPLICATE_ACTIVE_BOOKING_RISK ->
        context.getString(R.string.err_duplicate_active_booking_risk)
    AppErrorCode.CONTACT_PHONE_INVALID -> context.getString(R.string.err_contact_phone_invalid)
    AppErrorCode.CONTACT_EMAIL_INVALID -> context.getString(R.string.err_contact_email_invalid)
    AppErrorCode.AIR_INFANT_NEEDS_ADULT -> context.getString(R.string.err_air_infant_needs_adult)
    AppErrorCode.INVALID_TIME_RANGE -> context.getString(R.string.err_invalid_time_range)
    AppErrorCode.INVALID_SCHEDULED_TIME -> context.getString(R.string.err_invalid_scheduled_time)
    AppErrorCode.PAST_SCHEDULED_TIME -> context.getString(R.string.err_past_scheduled_time)
    AppErrorCode.AUTOPAY_CARD_REQUIRED -> context.getString(R.string.err_autopay_card_required)
    AppErrorCode.BUDGET_INVALID -> context.getString(R.string.err_budget_invalid)
    AppErrorCode.INVENTORY_TAKEN -> context.getString(R.string.err_inventory_taken)
    AppErrorCode.INVENTORY_MISMATCH -> context.getString(R.string.err_inventory_mismatch)
    AppErrorCode.MIDNIGHT_WINDOW_EXPIRED -> context.getString(R.string.err_midnight_window_expired)
    AppErrorCode.TRIP_DEPARTED -> context.getString(R.string.err_trip_departed)
    AppErrorCode.PRICE_LIMIT_EXCEEDED -> context.getString(R.string.err_price_limit_exceeded)
    AppErrorCode.CARD_LUHN_INVALID -> context.getString(R.string.err_card_luhn_invalid)
    AppErrorCode.CARD_FIELDS_REQUIRED -> context.getString(R.string.err_card_fields_required)
    AppErrorCode.CARD_NOT_SELECTED -> context.getString(R.string.err_card_not_selected)
    AppErrorCode.CVC_REQUIRED -> context.getString(R.string.err_cvc_required)
    AppErrorCode.OTP_CODE_REQUIRED -> context.getString(R.string.err_otp_code_required)
    AppErrorCode.INSUFFICIENT_FUNDS -> context.getString(R.string.err_insufficient_funds)
    AppErrorCode.CARD_EXPIRED -> context.getString(R.string.err_card_expired)
    AppErrorCode.INVALID_CARD -> context.getString(R.string.err_invalid_card)
    AppErrorCode.CARD_DECLINED -> context.getString(R.string.err_card_declined)
    AppErrorCode.PAYMENT_EXPIRED -> context.getString(R.string.err_payment_expired)
    AppErrorCode.ORDER_ALREADY_PAID -> context.getString(R.string.err_order_already_paid)
    AppErrorCode.OTP_ATTEMPTS_EXCEEDED -> context.getString(R.string.err_otp_attempts_exceeded)
    AppErrorCode.PAYMENT_FAILED -> context.getString(R.string.err_payment_failed)
    AppErrorCode.CANCELLED -> context.getString(R.string.err_cancelled)
    AppErrorCode.VAULT_ENCRYPTION_UNAVAILABLE ->
        context.getString(R.string.err_vault_encryption_unavailable)
}

fun parseErrorToken(rawMessage: String?): Pair<AppErrorCode, String?>? {
    val raw = rawMessage?.trim() ?: return null
    if (!raw.startsWith("@err:")) return null
    val body = raw.removePrefix("@err:")
    val parts = body.split(':', limit = 2)
    val code = runCatching { AppErrorCode.valueOf(parts[0]) }.getOrNull() ?: return null
    return code to parts.getOrNull(1)
}

fun formatErrorBannerText(context: Context, rawMessage: String?): String {
    parseErrorToken(rawMessage)?.let { (code, arg) ->
        return resolveAppErrorCode(context, code, arg)
    }
    return classifyUiMessage(context, rawMessage).description
}

fun isDeviceOnline(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        (
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            )
}

fun classifyUiMessage(context: Context, rawMessage: String?): UiErrorInfo {
    parseErrorToken(rawMessage)?.let { (code, arg) ->
        val kind = when (code) {
            AppErrorCode.OFFLINE -> UiErrorKind.OFFLINE
            AppErrorCode.RATE_LIMITED -> UiErrorKind.RATE_LIMITED
            AppErrorCode.SESSION_EXPIRED,
            AppErrorCode.USER_NOT_FOUND,
            AppErrorCode.INVALID_CREDENTIALS, -> UiErrorKind.AUTH
            else -> UiErrorKind.SERVICE
        }
        val title = when (kind) {
            UiErrorKind.OFFLINE -> context.getString(R.string.err_offline_title)
            UiErrorKind.RATE_LIMITED -> context.getString(R.string.err_rate_limit_title)
            UiErrorKind.AUTH -> context.getString(R.string.err_auth_title)
            UiErrorKind.SERVICE -> context.getString(R.string.err_service_title)
        }
        return UiErrorInfo(
            kind = kind,
            title = title,
            description = resolveAppErrorCode(context, code, arg),
        )
    }

    val raw = rawMessage.orEmpty()
    val lower = raw.lowercase()
    val isSessionTimeout = lower.contains("сесси") ||
        lower.contains("session timed out") ||
        lower.contains("3 min") ||
        lower.contains("3 minut") ||
        lower.contains("3 мин")

    val offline = !isDeviceOnline(context) ||
        lower.contains("error sending request") ||
        lower.contains("dns") ||
        lower.contains("failed to lookup") ||
        (!isSessionTimeout && (lower.contains("timed out") || lower.contains("timeout"))) ||
        lower.contains("connection refused") ||
        lower.contains("connection reset") ||
        lower.contains("network") ||
        lower.contains("unreachable") ||
        lower.contains("broken pipe") ||
        lower.contains("socket") ||
        lower.contains("eof")

    if (offline) {
        return UiErrorInfo(
            kind = UiErrorKind.OFFLINE,
            title = context.getString(R.string.err_offline_title),
            description = context.getString(R.string.err_offline_desc),
        )
    }

    val isRateLimit = lower.contains("too many") ||
        lower.contains("rate limit") ||
        lower.contains("429") ||
        lower.contains("çäklendirildi") ||
        lower.contains("örän köp synanyşyk") ||
        lower.contains("слишком много")
    if (isRateLimit) {
        return UiErrorInfo(
            kind = UiErrorKind.RATE_LIMITED,
            title = context.getString(R.string.err_rate_limit_title),
            description = context.getString(R.string.err_rate_limit_desc),
        )
    }

    val isAuth = lower.contains("401") ||
        lower.contains("403") ||
        lower.contains("unauthorized") ||
        lower.contains("unauthenticated") ||
        lower.contains("session expired") ||
        lower.contains("sessiýa") ||
        lower.contains("сессия истекла")
    if (isAuth) {
        return UiErrorInfo(
            kind = UiErrorKind.AUTH,
            title = context.getString(R.string.err_auth_title),
            description = context.getString(R.string.err_auth_desc),
        )
    }

    val mappedKnown = when {
        lower.contains("insufficient") || lower.contains("not enough funds") ->
            context.getString(R.string.err_insufficient_funds)
        lower.contains("card declined") || lower.contains("declined") ->
            context.getString(R.string.err_card_declined)
        lower.contains("card expired") ->
            context.getString(R.string.err_card_expired)
        lower.contains("payment expired") ->
            context.getString(R.string.err_payment_expired)
        lower.contains("inventory taken") || lower.contains("places are taken") ->
            context.getString(R.string.err_inventory_taken)
        lower.contains("midnight release window") ->
            context.getString(R.string.err_midnight_window_expired)
        lower.contains("departed") || lower.contains("sales closed") ->
            context.getString(R.string.err_trip_departed)
        lower.contains("price limit") ->
            context.getString(R.string.err_price_limit_exceeded)
        lower.contains("wrong otp") || lower.contains("incorrect otp") ->
            context.getString(R.string.err_wrong_otp)
        else -> null
    }
    if (mappedKnown != null) {
        return UiErrorInfo(
            kind = UiErrorKind.SERVICE,
            title = context.getString(R.string.err_service_title),
            description = mappedKnown,
        )
    }

    // Never expose raw protocol, serde, SQLite, UniFFI, HTTP status, or stacktrace strings.
    val looksTechnical = lower.contains("protocol error") ||
        lower.contains("internal error") ||
        lower.contains("reqwest") ||
        lower.contains("serde") ||
        lower.contains("json") ||
        lower.contains("http ") ||
        lower.contains("502") ||
        lower.contains("503") ||
        lower.contains("504") ||
        lower.contains("500") ||
        lower.contains("not claimable") ||
        lower.contains("join failed") ||
        lower.contains("sqlite") ||
        lower.contains("exception") ||
        lower.contains("callback") ||
        lower.contains("panic") ||
        lower.contains("stack") ||
        lower.contains("railway") ||
        lower.contains("http://") ||
        lower.contains("https://") ||
        lower.contains("schedule fetch failed") ||
        lower.contains("not found in securevault")

    val safeText = if (looksTechnical) {
        context.getString(R.string.err_service_desc)
    } else {
        raw.trim().takeIf { it.isNotBlank() } ?: context.getString(R.string.err_service_desc)
    }

    return UiErrorInfo(
        kind = UiErrorKind.SERVICE,
        title = context.getString(R.string.err_service_title),
        description = safeText,
    )
}

@Composable
fun OfflineErrorCard(
    error: UiErrorInfo,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val accent = if (error.kind == UiErrorKind.OFFLINE) CyberPalette.Coral else CyberPalette.Amber
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = CyberPalette.CardSurface),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (error.kind == UiErrorKind.RATE_LIMITED) {
                        Icons.Outlined.Speed
                    } else {
                        Icons.Outlined.CloudOff
                    },
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = error.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = CyberPalette.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = error.description,
                style = MaterialTheme.typography.bodySmall,
                color = CyberPalette.TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (onRetry != null) {
                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyberPalette.Cyan,
                        contentColor = CyberPalette.Obsidian,
                    ),
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = ctx.getString(R.string.err_retry_btn),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}
