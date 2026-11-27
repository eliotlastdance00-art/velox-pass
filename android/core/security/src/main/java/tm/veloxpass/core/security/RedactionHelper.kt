package tm.veloxpass.core.security

object RedactionHelper {
    private val panRegex = Regex("\\b(\\d{4})\\d{4,11}(\\d{4})\\b")
    private val bearerRegex = Regex("(?i)(bearer\\s+)[A-Za-z0-9._\\-]{8,}")
    private val cookieRegex = Regex("(?i)(cookie|session|token|password|cvc|otp)\\s*[:=]\\s*[^\\s,;]{3,}")

    fun redact(raw: String): String {
        var out = panRegex.replace(raw) { m -> "${m.groupValues[1]}********${m.groupValues[2]}" }
        out = bearerRegex.replace(out) { m -> "${m.groupValues[1]}[REDACTED]" }
        out = cookieRegex.replace(out) { m -> "${m.groupValues[1]}=[REDACTED]" }
        return out
    }
}
