package tm.veloxpass.core.model

import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class ParsedPassportMrz(
    val surname: String,
    val givenNames: String,
    val documentNumber: String,
    val nationalityAlpha2: String,
    val dobIso: String,
    val gender: String,
    val expiryIso: String,
    val checksumValid: Boolean,
)

/**
 * Pure-Kotlin offline ICAO 9303 TD3 (2 lines x 44 chars) passport MRZ parser.
 */
object MrzPassportParser {
    private val alpha3ToAlpha2: Map<String, String> = mapOf(
        "TKM" to "TM", "TUR" to "TR", "RUS" to "RU", "UZB" to "UZ",
        "KAZ" to "KZ", "KGZ" to "KG", "TJK" to "TJ", "AZE" to "AZ",
        "GEO" to "GE", "BLR" to "BY", "UKR" to "UA", "ARE" to "AE",
        "SAU" to "SA", "DEU" to "DE", "GBR" to "GB", "ITA" to "IT",
        "FRA" to "FR", "USA" to "US", "CHN" to "CN", "IND" to "IN",
        "THA" to "TH", "MYS" to "MY", "VNM" to "VN", "KOR" to "KR",
        "JPN" to "JP", "IRN" to "IR", "AFG" to "AF", "PAK" to "PK",
    )

    fun parseTd3(rawText: String, referenceDate: LocalDate = LocalDate.now()): ParsedPassportMrz? {
        val (line1, line2) = extractTd3Lines(rawText) ?: return null
        if (!line1.startsWith("P")) return null
        val nameParts = line1.substring(5, 44).split("<<", limit = 2)
        val surname = cleanNamePart(nameParts.getOrNull(0).orEmpty())
        val givenNames = cleanNamePart(nameParts.getOrNull(1).orEmpty())
        return if (surname.isEmpty() || givenNames.isEmpty()) {
            null
        } else {
            buildParsedPassport(surname, givenNames, line2, referenceDate)
        }
    }

    private fun buildParsedPassport(
        surname: String,
        givenNames: String,
        line2: String,
        referenceDate: LocalDate,
    ): ParsedPassportMrz? {
        val docRaw = line2.substring(0, 9)
        val dobRaw = line2.substring(13, 19)
        val expRaw = line2.substring(21, 27)
        val dobIso = parseMrzDate(dobRaw, referenceDate, allowFuture = false)
        val expiryIso = parseMrzDate(expRaw, referenceDate, allowFuture = true)
        val docNumber = docRaw.replace("<", "").trim()
        val validDatesAndDoc = dobIso != null && expiryIso != null && docNumber.isNotEmpty()
        return if (!validDatesAndDoc) {
            null
        } else {
            val docCheck = line2[9]
            val dobCheck = line2[19]
            val expCheck = line2[27]
            val personal = line2.substring(28, 43)
            val checksumValid = verifyDigit(docRaw, docCheck) &&
                verifyDigit(dobRaw, dobCheck) &&
                verifyDigit(expRaw, expCheck) &&
                verifyDigit(docRaw + docCheck + dobRaw + dobCheck + expRaw + expCheck + personal, line2[43])
            ParsedPassportMrz(
                surname = surname,
                givenNames = givenNames,
                documentNumber = docNumber,
                nationalityAlpha2 = mapNationality(line2.substring(10, 13)),
                dobIso = checkNotNull(dobIso),
                gender = if (line2[20] == 'F') "female" else "male",
                expiryIso = checkNotNull(expiryIso),
                checksumValid = checksumValid,
            )
        }
    }

    fun isExpirySatisfyingSixMonths(expiryIso: String, travelDate: LocalDate): Boolean {
        val normalized = PassengerRules.normalizeToIsoDate(expiryIso) ?: return false
        val exp = PassengerRules.parseIsoDate(normalized) ?: return false
        return !exp.isBefore(travelDate.plusMonths(6))
    }

    internal fun checkDigit(field: String): Int {
        val weights = intArrayOf(7, 3, 1)
        var sum = 0
        for (i in field.indices) {
            val ch = field[i]
            val value = when {
                ch in '0'..'9' -> ch - '0'
                ch in 'A'..'Z' -> ch - 'A' + 10
                else -> 0
            }
            sum += value * weights[i % 3]
        }
        return sum % 10
    }

    private fun verifyDigit(field: String, expected: Char): Boolean {
        if (expected !in '0'..'9') return false
        return checkDigit(field) == (expected - '0')
    }

    private fun extractTd3Lines(rawText: String): Pair<String, String>? {
        val cleaned = rawText
            .uppercase()
            .lines()
            .map { line -> line.filter { it in 'A'..'Z' || it in '0'..'9' || it == '<' } }
            .filter { it.length >= 44 }
        if (cleaned.size >= 2) {
            for (i in 0 until cleaned.size - 1) {
                if (cleaned[i].startsWith("P")) {
                    return cleaned[i].take(44) to cleaned[i + 1].take(44)
                }
            }
        }
        val compact = rawText.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' || it == '<' }
        return if (compact.length >= 88 && compact.startsWith("P")) {
            compact.substring(0, 44) to compact.substring(44, 88)
        } else {
            null
        }
    }

    private fun cleanNamePart(raw: String): String =
        raw.replace('<', ' ')
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    private fun parseMrzDate(
        yyMmDd: String,
        referenceDate: LocalDate,
        allowFuture: Boolean,
    ): String? {
        if (yyMmDd.length != 6 || !yyMmDd.all(Char::isDigit)) return null
        val yy = yyMmDd.substring(0, 2).toInt()
        val mm = yyMmDd.substring(2, 4).toInt()
        val dd = yyMmDd.substring(4, 6).toInt()
        val year = if (allowFuture) {
            val base = 2000 + yy
            if (base < referenceDate.year - 20) base + 100 else base
        } else {
            val currentYY = referenceDate.year % 100
            if (yy <= currentYY) 2000 + yy else 1900 + yy
        }
        val parsed = runCatching { LocalDate.of(year, mm, dd) }.getOrNull() ?: return null
        return parsed.format(DateTimeFormatter.ISO_LOCAL_DATE)
    }

    private fun mapNationality(alpha3: String): String {
        val clean = alpha3.replace("<", "").trim()
        return alpha3ToAlpha2[clean] ?: if (clean.length >= 2) clean.take(2) else "TM"
    }
}
