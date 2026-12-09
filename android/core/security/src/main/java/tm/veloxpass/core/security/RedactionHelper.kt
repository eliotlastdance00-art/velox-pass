package tm.veloxpass.core.security

object RedactionHelper {
    private val panRegex = Regex("\\b(\\d{4})\\d{4,11}(\\d{4})\\b")
    private val bearerRegex = Regex("(?i)(bearer\\s+)[A-Za-z0-9._\\-]{8,}")
    private val cookieRegex = Regex(
        "(?i)(cookie|authorization|session|token|password|cvc|otp)\\s*[:=]\\s*[^\\s,;\"']{3,}",
    )
    private val jsonSecretRegex = Regex(
        "(?i)(\"(?:pan|cvc|password|token|refresh_token|access_token|secret|otp)\"\\s*:\\s*\")[^\"]+\"",
    )
    private val mdOrderRegex = Regex("(?i)(mdOrder=)[^&\\s]+")
    private val tmPhoneRegex = Regex("(\\+?993)\\d{4}(\\d{4})\\b")

    /**
     * A bare code in a sentence, e.g. `3DS kod: 849201` or `code 4815`.
     *
     * Bank SMS texts are copied into logs by hand while debugging; a 4–8 digit run
     * that follows a code word is an OTP and must never reach a log file.
     */
    private val bareOtpRegex = Regex(
        "(?i)(\\b(?:kod|code|otp|пароль|код|tassyk)[^0-9]{0,12})(\\d{4,8})\\b",
    )

    fun redact(raw: String): String {
        var out = panRegex.replace(raw) { m -> "${m.groupValues[1]}********${m.groupValues[2]}" }
        out = bearerRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        out = cookieRegex.replace(out) { m -> "${m.groupValues[1]}=[REDACTED]" }
        out = jsonSecretRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]\"" }
        out = mdOrderRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        out = tmPhoneRegex.replace(out) { m -> "${m.groupValues[1]}****${m.groupValues[2]}" }
        out = bareOtpRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        return out
    }
}
