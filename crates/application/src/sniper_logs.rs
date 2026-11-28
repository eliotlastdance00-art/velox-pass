use velox_domain::model::transport::Locale;

pub(crate) fn log_armed(locale: Locale, secs: u64) -> String {
    match locale {
        Locale::Tk => format!("Taýýar; {secs}s soň pre-warm/gözleg başlar"),
        Locale::Ru => format!("Ожидание; через {secs}с старт прогрева и поиска"),
        Locale::En => format!("Armed; waiting {secs}s before pre-warm/poll"),
    }
}

pub(crate) fn log_prewarmed(locale: Locale) -> &'static str {
    match locale {
        Locale::Tk => "Sessiýa we TLS baglanyşyk öňünden gyzdyryldy (sagat deňlendi)",
        Locale::Ru => "Сессия и TLS-соединение прогреты (время синхронизировано)",
        Locale::En => "Session & TLS pre-warmed (server clock calibrated)",
    }
}

pub(crate) fn log_reauthed(locale: Locale) -> &'static str {
    match locale {
        Locale::Tk => "Sessiýa awtomatiki täzelendi",
        Locale::Ru => "Сессия автоматически обновлена перед стартом",
        Locale::En => "Session refreshed automatically before sniper burst",
    }
}

pub(crate) fn log_burst_armed(locale: Locale, ms: u64) -> String {
    match locale {
        Locale::Tk => format!("00:00 hüjüm taýýar; {ms}ms garaşylýar"),
        Locale::Ru => format!("00:00 импульс готов; старт через {ms}мс"),
        Locale::En => format!("00:00 burst armed; firing in {ms}ms"),
    }
}

pub(crate) fn log_rate_limited(locale: Locale, wait_s: u64) -> String {
    match locale {
        Locale::Tk => format!("Çäklendirme (429); {wait_s}s garaşylýar"),
        Locale::Ru => format!("Ограничение запросов (429); пауза {wait_s}с"),
        Locale::En => format!("Rate limited (429); pausing {wait_s}s"),
    }
}

pub(crate) fn log_transient_backoff(locale: Locale, wait_s: u64, err: &str) -> String {
    match locale {
        Locale::Tk => format!("Wagtlaýyn säwlik; {wait_s}s soň gaýtadan synanyşyk ({err})"),
        Locale::Ru => format!("Временный сбой; повтор через {wait_s}с ({err})"),
        Locale::En => format!("Transient error; backing off {wait_s}s ({err})"),
    }
}

pub(crate) fn log_price_skipped(
    locale: Locale,
    service: &str,
    date: &str,
    est: u64,
    max: u64,
) -> String {
    match locale {
        Locale::Tk => format!("{service} ({date}) geçildi: {est} > iň köp {max}"),
        Locale::Ru => format!("Пропущен {service} ({date}): {est} > лимит {max}"),
        Locale::En => format!("Skipped {service} ({date}): {est} > max {max}"),
    }
}

pub(crate) fn log_midnight_expired(locale: Locale) -> &'static str {
    match locale {
        Locale::Tk => "00:00 penjiresi tamamlandy, laýyk ýer tapylmady",
        Locale::Ru => "Окно 00:00 истекло, подходящих мест не найдено",
        Locale::En => "Midnight release window expired with no matching availability",
    }
}
