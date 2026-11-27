package tm.veloxpass.core.data

import kotlinx.coroutines.CancellationException
import uniffi.velox_app_ffi.FfiException

data class UiErrorInfo(
    val message: String,
    val isAuthRequired: Boolean = false,
    val rateLimitSeconds: Long = 0L,
)

suspend inline fun <T> runFfiCatching(crossinline block: suspend () -> T): Result<T> {
    return try {
        Result.success(block())
    } catch (c: CancellationException) {
        throw c
    } catch (t: Throwable) {
        Result.failure(t)
    }
}

fun classifyFfiError(error: Throwable): UiErrorInfo {
    val msg = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    val isAuth = error is FfiException.SessionExpired ||
        error is FfiException.UserNotFound
    val cooldown = if (error is FfiException.RateLimited) {
        error.retryAfterSec?.toLong() ?: 15L
    } else {
        0L
    }
    return UiErrorInfo(
        message = msg,
        isAuthRequired = isAuth,
        rateLimitSeconds = cooldown,
    )
}

fun formatDirhamTmt(dirham: ULong): String {
    val total = dirham.toLong()
    val manat = total / 100L
    val tenge = total % 100L
    return if (tenge == 0L) "$manat TMT" else "$manat.${tenge.toString().padStart(2, '0')} TMT"
}
