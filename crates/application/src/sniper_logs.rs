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

pub(crate) fn log_payment_unconfirmed(locale: Locale, service: &str) -> String {
    match locale {
        Locale::Tk => format!(
            "{service}: bank tassyklamady — sahypa açylmaly. \
             Töleg barlanýar (bilet \"alynan\" hasap edilmeýär)"
        ),
        Locale::Ru => format!(
            "{service}: банк не подтвердил оплату — нужна страница банка. \
             Статус проверяется (билет НЕ считается купленным)"
        ),
        Locale::En => format!(
            "{service}: bank did not confirm payment — customer page required. \
             Reconciling (ticket NOT marked as bought)"
        ),
    }
}

pub(crate) fn log_payment_confirmed(locale: Locale, service: &str) -> String {
    match locale {
        Locale::Tk => format!("{service}: töleg bank tarapyndan tassyklandy"),
        Locale::Ru => format!("{service}: оплата подтверждена банком"),
        Locale::En => format!("{service}: payment confirmed by bank"),
    }
}

pub(crate) fn log_payment_still_pending(locale: Locale) -> &'static str {
    match locale {
        Locale::Tk => "Bank entek tassyklamady; birazdan ýene barlarys",
        Locale::Ru => "Банк ещё не подтвердил; повторим проверку позже",
        Locale::En => "Bank has not confirmed yet; we will re-check shortly",
    }
}

pub(crate) fn log_cancelled_before_charge(locale: Locale) -> &'static str {
    match locale {
        Locale::Tk => "Tölegden öň saklandy: ýer goýberildi, töleg alynmady",
        Locale::Ru => "Отменено до списания: место освобождено, оплата не проводилась",
        Locale::En => "Cancelled before charge: hold released, no money taken",
    }
}

/// Explains a refusal from the sanity gate. The user must always know *why* the
/// app did not buy, with both values, in their own language.
pub(crate) fn log_sanity_violation(
    locale: Locale,
    service: &str,
    violation: &crate::sanity_gate::SanityViolation,
) -> String {
    use crate::sanity_gate::SanityViolation;
    match (locale, violation) {
        (
            Locale::Tk,
            SanityViolation::PriceAboveBudget {
                actual_dirham,
                max_dirham,
            },
        ) => format!("{service}: töleg saklandy — {actual_dirham} TMT, çäk {max_dirham} TMT"),
        (
            Locale::Ru,
            SanityViolation::PriceAboveBudget {
                actual_dirham,
                max_dirham,
            },
        ) => format!("{service}: оплата отменена — {actual_dirham} TMT, лимит {max_dirham} TMT"),
        (
            Locale::En,
            SanityViolation::PriceAboveBudget {
                actual_dirham,
                max_dirham,
            },
        ) => format!("{service}: charge blocked — {actual_dirham} TMT, limit {max_dirham} TMT"),
        (Locale::Tk, SanityViolation::DateNotRequested { got }) => {
            format!("{service}: {got} senesi saýlanmady — ýer goýberildi")
        }
        (Locale::Ru, SanityViolation::DateNotRequested { got }) => {
            format!("{service}: дата {got} не выбиралась — место освобождено")
        }
        (Locale::En, SanityViolation::DateNotRequested { got }) => {
            format!("{service}: {got} was not a requested date — hold released")
        }
        (Locale::Tk, SanityViolation::TimeOutsideWindow { got, min, max }) => {
            format!("{service}: {got} wagt aralykdan daşarda ({min:?}–{max:?}) — ýer goýberildi")
        }
        (Locale::Ru, SanityViolation::TimeOutsideWindow { got, min, max }) => {
            format!("{service}: время {got} вне окна ({min:?}–{max:?}) — место освобождено")
        }
        (Locale::En, SanityViolation::TimeOutsideWindow { got, min, max }) => format!(
            "{service}: departure {got} outside the window ({min:?}–{max:?}) — hold released"
        ),
        (Locale::Tk, SanityViolation::PassengerCountMismatch { expected, got }) => {
            format!("{service}: {expected} ýolagçy soraldy, {got} ýer bar — ýer goýberildi")
        }
        (Locale::Ru, SanityViolation::PassengerCountMismatch { expected, got }) => {
            format!("{service}: нужно мест: {expected}, доступно: {got} — место освобождено")
        }
        (Locale::En, SanityViolation::PassengerCountMismatch { expected, got }) => {
            format!("{service}: {expected} passengers requested, {got} seats held — hold released")
        }
    }
}
