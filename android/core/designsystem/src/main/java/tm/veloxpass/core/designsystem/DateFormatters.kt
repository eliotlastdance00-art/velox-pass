package tm.veloxpass.core.designsystem

import tm.veloxpass.core.model.AppLanguage
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val ASHGABAT_ZONE: ZoneId = ZoneId.of("Asia/Ashgabat")
private val DMY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val SHORT_DM_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")
private val HMS_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ASHGABAT_ZONE)

fun formatDisplayDateWithWeekday(isoDate: String, language: AppLanguage): String {
    val date = runCatching { LocalDate.parse(isoDate.trim()) }.getOrNull() ?: return isoDate
    val wd = localizedWeekdayShort(date.dayOfWeek, language)
    return "${DMY_FMT.format(date)} ($wd)"
}

fun formatShortDate(isoDate: String): String {
    val date = runCatching { LocalDate.parse(isoDate.trim()) }.getOrNull() ?: return isoDate
    return SHORT_DM_FMT.format(date)
}

fun formatServerClockHms(serverNowMs: Long): String =
    "${HMS_FMT.format(Instant.ofEpochMilli(serverNowMs))} TMT"

fun formatCountdownMmSs(seconds: Long): String {
    val clamped = seconds.coerceAtLeast(0L)
    val mins = clamped / 60L
    val secs = clamped % 60L
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

fun isDateTodayOrFutureAshgabat(utcTimeMillis: Long): Boolean {
    val picked = Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()
    val todayAshgabat = LocalDate.now(ASHGABAT_ZONE)
    return !picked.isBefore(todayAshgabat)
}

fun localizedWeekdayShort(dow: DayOfWeek, language: AppLanguage): String = when (language) {
    AppLanguage.TK -> when (dow) {
        DayOfWeek.MONDAY -> "Duş"
        DayOfWeek.TUESDAY -> "Siş"
        DayOfWeek.WEDNESDAY -> "Çar"
        DayOfWeek.THURSDAY -> "Pen"
        DayOfWeek.FRIDAY -> "Ann"
        DayOfWeek.SATURDAY -> "Şen"
        DayOfWeek.SUNDAY -> "Ýek"
    }
    AppLanguage.RU -> when (dow) {
        DayOfWeek.MONDAY -> "Пн"
        DayOfWeek.TUESDAY -> "Вт"
        DayOfWeek.WEDNESDAY -> "Ср"
        DayOfWeek.THURSDAY -> "Чт"
        DayOfWeek.FRIDAY -> "Пт"
        DayOfWeek.SATURDAY -> "Сб"
        DayOfWeek.SUNDAY -> "Вс"
    }
    AppLanguage.EN -> when (dow) {
        DayOfWeek.MONDAY -> "Mon"
        DayOfWeek.TUESDAY -> "Tue"
        DayOfWeek.WEDNESDAY -> "Wed"
        DayOfWeek.THURSDAY -> "Thu"
        DayOfWeek.FRIDAY -> "Fri"
        DayOfWeek.SATURDAY -> "Sat"
        DayOfWeek.SUNDAY -> "Sun"
    }
}
