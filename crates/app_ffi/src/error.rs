use velox_domain::error::DomainError;
use velox_domain::model::transport::Locale;

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("{detail}")]
    BadPhone { detail: String },
    #[error("{detail}")]
    BadOperatorCode { detail: String },
    #[error("{detail}")]
    WrongOtp { detail: String },
    #[error("{detail}")]
    CaptchaRequired { kind: String, detail: String },
    #[error("{detail}")]
    InvalidCaptcha { detail: String },
    #[error("{detail}")]
    RateLimited {
        retry_after_sec: Option<u64>,
        detail: String,
    },
    #[error("{detail}")]
    SessionExpired { detail: String },
    #[error("{detail}")]
    UserNotFound { detail: String },
    #[error("{detail}")]
    InvalidCredentials { detail: String },
    #[error("{detail}")]
    InventoryTaken { detail: String },
    #[error("{detail}")]
    InventoryMismatch { detail: String },
    #[error("{detail}")]
    MidnightWindowExpired { detail: String },
    #[error("{detail}")]
    TripDeparted { detail: String },
    #[error("{detail}")]
    InvalidForm { detail: String },
    #[error("{detail}")]
    PriceLimitExceeded {
        actual_dirham: u64,
        max_dirham: u64,
        detail: String,
    },
    #[error("{detail}")]
    InsufficientFunds { detail: String },
    #[error("{detail}")]
    CardExpired { detail: String },
    #[error("{detail}")]
    InvalidCard { detail: String },
    #[error("{detail}")]
    CardDeclined { detail: String },
    #[error("{detail}")]
    PaymentExpired { detail: String },
    #[error("{detail}")]
    OrderAlreadyPaid { detail: String },
    #[error("{detail}")]
    OtpAttemptsExceeded { detail: String },
    #[error("{detail}")]
    PaymentError { detail: String },
    #[error("{detail}")]
    ProviderNotRegistered { detail: String },
    #[error("{detail}")]
    Cancelled { detail: String },
    #[error("{detail}")]
    Protocol { detail: String },
    #[error("{detail}")]
    Internal { detail: String },
}

impl FfiError {
    pub fn from_domain(err: DomainError, locale: Locale) -> Self {
        let detail = localized_domain_message(&err, locale);
        match err {
            DomainError::BadPhone => Self::BadPhone { detail },
            DomainError::BadOperatorCode => Self::BadOperatorCode { detail },
            DomainError::WrongOtp => Self::WrongOtp { detail },
            DomainError::CaptchaRequired { kind } => Self::CaptchaRequired { kind, detail },
            DomainError::InvalidCaptcha => Self::InvalidCaptcha { detail },
            DomainError::RateLimited { retry_after_sec } => Self::RateLimited {
                retry_after_sec,
                detail,
            },
            DomainError::SessionExpired => Self::SessionExpired { detail },
            DomainError::UserNotFound => Self::UserNotFound { detail },
            DomainError::InvalidCredentials => Self::InvalidCredentials { detail },
            DomainError::InventoryTaken => Self::InventoryTaken { detail },
            DomainError::InventoryMismatch => Self::InventoryMismatch { detail },
            DomainError::MidnightWindowExpired => Self::MidnightWindowExpired { detail },
            DomainError::TripDeparted => Self::TripDeparted { detail },
            DomainError::InvalidForm(_) => Self::InvalidForm { detail },
            DomainError::PriceLimitExceeded {
                actual_dirham,
                max_dirham,
            } => Self::PriceLimitExceeded {
                actual_dirham,
                max_dirham,
                detail,
            },
            DomainError::InsufficientFunds => Self::InsufficientFunds { detail },
            DomainError::CardExpired => Self::CardExpired { detail },
            DomainError::InvalidCard => Self::InvalidCard { detail },
            DomainError::CardDeclined => Self::CardDeclined { detail },
            DomainError::PaymentExpired => Self::PaymentExpired { detail },
            DomainError::OrderAlreadyPaid => Self::OrderAlreadyPaid { detail },
            DomainError::OtpAttemptsExceeded => Self::OtpAttemptsExceeded { detail },
            DomainError::PaymentError(_) => Self::PaymentError { detail },
            DomainError::ProviderNotRegistered(_) => Self::ProviderNotRegistered { detail },
            DomainError::Cancelled => Self::Cancelled { detail },
            DomainError::Protocol(_) => Self::Protocol { detail },
            DomainError::Internal(_) => Self::Internal { detail },
        }
    }
}

impl From<DomainError> for FfiError {
    fn from(err: DomainError) -> Self {
        Self::from_domain(err, Locale::En)
    }
}

impl From<uniffi::UnexpectedUniFFICallbackError> for FfiError {
    fn from(err: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Internal {
            detail: format!("callback error: {}", err.reason),
        }
    }
}

pub fn localized_domain_message(err: &DomainError, locale: Locale) -> String {
    match (err, locale) {
        (DomainError::BadPhone, Locale::Tk) => {
            "Telefon belgi nädogry (+993 XX XXXXXX görnüşde giriziň)".into()
        }
        (DomainError::BadPhone, Locale::Ru) => {
            "Неверный номер телефона (введите 8 цифр после +993)".into()
        }
        (DomainError::BadPhone, Locale::En) => {
            "Invalid phone number (enter 8 digits after +993)".into()
        }
        (DomainError::BadOperatorCode, Locale::Tk) => {
            "Operator kody nädogry (61–65 ýa-da 71 bolmaly)".into()
        }
        (DomainError::BadOperatorCode, Locale::Ru) => {
            "Неверный код оператора (допустимы 61–65 или 71)".into()
        }
        (DomainError::BadOperatorCode, Locale::En) => {
            "Unsupported operator code (use 61–65 or 71)".into()
        }
        (DomainError::WrongOtp, Locale::Tk) => "SMS kod nädogry ýa-da möhleti gutardy".into(),
        (DomainError::WrongOtp, Locale::Ru) => "Неверный или просроченный SMS-код".into(),
        (DomainError::WrongOtp, Locale::En) => "Incorrect or expired SMS code".into(),
        (DomainError::CaptchaRequired { .. }, Locale::Tk) => {
            "Howpsuzlyk suratyndaky (CAPTCHA) sanlary giriziň".into()
        }
        (DomainError::CaptchaRequired { .. }, Locale::Ru) => {
            "Введите символы с картинки (CAPTCHA)".into()
        }
        (DomainError::CaptchaRequired { .. }, Locale::En) => {
            "Enter the security verification code (CAPTCHA)".into()
        }
        (DomainError::InvalidCaptcha, Locale::Tk) => "CAPTCHA kody nädogry".into(),
        (DomainError::InvalidCaptcha, Locale::Ru) => "Неверный код CAPTCHA".into(),
        (DomainError::InvalidCaptcha, Locale::En) => "Incorrect CAPTCHA code".into(),
        (DomainError::RateLimited { retry_after_sec }, Locale::Tk) => match retry_after_sec {
            Some(sec) => format!("Serwer wagtlaýyn çäklendirdi ({sec} sek garaşyň)"),
            None => "Serwer wagtlaýyn çäklendirdi, biraz garaşyň".into(),
        },
        (DomainError::RateLimited { retry_after_sec }, Locale::Ru) => match retry_after_sec {
            Some(sec) => format!("Слишком много запросов — подождите {sec} сек"),
            None => "Слишком много запросов — повторите чуть позже".into(),
        },
        (DomainError::RateLimited { retry_after_sec }, Locale::En) => match retry_after_sec {
            Some(sec) => format!("Too many requests — please wait {sec}s"),
            None => "Too many requests — please wait a moment".into(),
        },
        (DomainError::SessionExpired, Locale::Tk) => "Sessiýa gutardy — täzeden giriň".into(),
        (DomainError::SessionExpired, Locale::Ru) => {
            "Сессия истекла — выполните вход заново".into()
        }
        (DomainError::SessionExpired, Locale::En) => {
            "Session expired — please sign in again".into()
        }
        (DomainError::UserNotFound, Locale::Tk) => "Bu belgili ulanyjy tapylmady".into(),
        (DomainError::UserNotFound, Locale::Ru) => "Пользователь с этим номером не найден".into(),
        (DomainError::UserNotFound, Locale::En) => "Account not found for this phone number".into(),
        (DomainError::InvalidCredentials, Locale::Tk) => {
            "Telefon ýa-da açar söz nädogry, ýa-da turkmenistanairlines.tm hasaby döredilmedik"
                .into()
        }
        (DomainError::InvalidCredentials, Locale::Ru) => {
            "Неверный телефон или пароль, либо аккаунт turkmenistanairlines.tm не создан".into()
        }
        (DomainError::InvalidCredentials, Locale::En) => {
            "Invalid phone or password, or account not registered on turkmenistanairlines.tm".into()
        }
        (DomainError::InventoryTaken, Locale::Tk) => {
            "Saýlanan ýerler ýaňy alyndy, täzeden gözlenýär".into()
        }
        (DomainError::InventoryTaken, Locale::Ru) => {
            "Выбранные места только что заняли, продолжаем поиск".into()
        }
        (DomainError::InventoryTaken, Locale::En) => {
            "Selected seats were just taken — retrying search".into()
        }
        (DomainError::InventoryMismatch, Locale::Tk) => {
            "Boş ýerleriň sany ýolagçy sanyna gabat gelmedi".into()
        }
        (DomainError::InventoryMismatch, Locale::Ru) => {
            "Количество доступных мест не соответствует числу пассажиров".into()
        }
        (DomainError::InventoryMismatch, Locale::En) => {
            "Available seats did not match the passenger count".into()
        }
        (DomainError::MidnightWindowExpired, Locale::Tk) => {
            "00:00 penjiresi tamamlandy, laýyk ýer tapylmady".into()
        }
        (DomainError::MidnightWindowExpired, Locale::Ru) => {
            "Окно 00:00 истекло, подходящих мест не найдено".into()
        }
        (DomainError::MidnightWindowExpired, Locale::En) => {
            "Midnight release window ended with no matching seats".into()
        }
        (DomainError::TripDeparted, Locale::Tk) => {
            "Bu gatnaw eýýäm ugrady ýa-da satuwy ýapyldy".into()
        }
        (DomainError::TripDeparted, Locale::Ru) => "Рейс уже отправился или продажи закрыты".into(),
        (DomainError::TripDeparted, Locale::En) => {
            "This departure has already left or sales closed".into()
        }
        (DomainError::InvalidForm(msg), _) => localized_invalid_form_message(msg, locale),
        (
            DomainError::PriceLimitExceeded {
                actual_dirham,
                max_dirham,
            },
            Locale::Tk,
        ) => format!(
            "Bilet bahasy ({:.2} TMT) bellenen çäkden ({:.2} TMT) ýokary",
            *actual_dirham as f64 / 100.0,
            *max_dirham as f64 / 100.0
        ),
        (
            DomainError::PriceLimitExceeded {
                actual_dirham,
                max_dirham,
            },
            Locale::Ru,
        ) => format!(
            "Цена ({:.2} TMT) превышает лимит ({:.2} TMT)",
            *actual_dirham as f64 / 100.0,
            *max_dirham as f64 / 100.0
        ),
        (
            DomainError::PriceLimitExceeded {
                actual_dirham,
                max_dirham,
            },
            Locale::En,
        ) => format!(
            "Fare ({:.2} TMT) exceeds your limit ({:.2} TMT)",
            *actual_dirham as f64 / 100.0,
            *max_dirham as f64 / 100.0
        ),
        (DomainError::InsufficientFunds, Locale::Tk) => "Kartda ýeterlik serişde ýok".into(),
        (DomainError::InsufficientFunds, Locale::Ru) => "Недостаточно средств на карте".into(),
        (DomainError::InsufficientFunds, Locale::En) => {
            "Insufficient funds on the selected card".into()
        }
        (DomainError::CardExpired, Locale::Tk) => "Kartyň möhleti gutarypdyr".into(),
        (DomainError::CardExpired, Locale::Ru) => "Срок действия карты истёк".into(),
        (DomainError::CardExpired, Locale::En) => "Bank card has expired".into(),
        (DomainError::InvalidCard, Locale::Tk) => "Kart maglumatlary nädogry".into(),
        (DomainError::InvalidCard, Locale::Ru) => "Неверные данные банковской карты".into(),
        (DomainError::InvalidCard, Locale::En) => "Invalid bank card details".into(),
        (DomainError::CardDeclined, Locale::Tk) => "Bank karty ret etdi".into(),
        (DomainError::CardDeclined, Locale::Ru) => "Оплата отклонена банком".into(),
        (DomainError::CardDeclined, Locale::En) => "Card payment declined by the bank".into(),
        (DomainError::PaymentExpired, Locale::Tk) => {
            "Töleg möhleti gutardy — täzeden bronlaň".into()
        }
        (DomainError::PaymentExpired, Locale::Ru) => {
            "Время на оплату истекло — создайте бронь заново".into()
        }
        (DomainError::PaymentExpired, Locale::En) => {
            "Reservation payment window expired — please book again".into()
        }
        (DomainError::OrderAlreadyPaid, Locale::Tk) => "Bu sargyt eýýäm tölendi".into(),
        (DomainError::OrderAlreadyPaid, Locale::Ru) => "Этот заказ уже оплачен".into(),
        (DomainError::OrderAlreadyPaid, Locale::En) => "This order has already been paid".into(),
        (DomainError::OtpAttemptsExceeded, Locale::Tk) => {
            "SMS kod synanyşyk sany gutardy — täze töleg başladyň".into()
        }
        (DomainError::OtpAttemptsExceeded, Locale::Ru) => {
            "Превышено число попыток ввода SMS-кода".into()
        }
        (DomainError::OtpAttemptsExceeded, Locale::En) => {
            "Too many incorrect SMS code attempts".into()
        }
        (DomainError::PaymentError(_), Locale::Tk) => {
            "Töleg amalynda näsazlyk ýüze çykdy — kart maglumatlaryny barlaň".into()
        }
        (DomainError::PaymentError(_), Locale::Ru) => {
            "Не удалось провести оплату — проверьте данные карты".into()
        }
        (DomainError::PaymentError(_), Locale::En) => {
            "Payment could not be completed — check your card details".into()
        }
        (DomainError::ProviderNotRegistered(_), Locale::Tk) => {
            "Bu ugur boýunça hyzmat häzir elýeterli däl".into()
        }
        (DomainError::ProviderNotRegistered(_), Locale::Ru) => {
            "Служба этого направления сейчас недоступна".into()
        }
        (DomainError::ProviderNotRegistered(_), Locale::En) => {
            "Transport service is unavailable".into()
        }
        (DomainError::Cancelled, Locale::Tk) => "Amal ýatyryldy".into(),
        (DomainError::Cancelled, Locale::Ru) => "Операция отменена".into(),
        (DomainError::Cancelled, Locale::En) => "Operation cancelled".into(),
        (DomainError::Protocol(_), Locale::Tk) => {
            "Serwer bilen baglanyşykda näsazlyk — birazdan gaýtadan synanyşyň".into()
        }
        (DomainError::Protocol(_), Locale::Ru) => {
            "Сбой связи с сервером — попробуйте чуть позже".into()
        }
        (DomainError::Protocol(_), Locale::En) => {
            "Server communication error — please try again shortly".into()
        }
        (DomainError::Internal(_), Locale::Tk) => {
            "Içerki näsazlyk ýüze çykdy — täzeden synanyşyň".into()
        }
        (DomainError::Internal(_), Locale::Ru) => "Внутренняя ошибка — повторите попытку".into(),
        (DomainError::Internal(_), Locale::En) => "Something went wrong — please try again".into(),
    }
}

fn localized_invalid_form_message(raw: &str, locale: Locale) -> String {
    let low = raw.to_ascii_lowercase();
    if low.contains("origin and destination must differ") {
        return match locale {
            Locale::Tk => "Ugraýan we barýan nokatlar tapawutly bolmaly".into(),
            Locale::Ru => "Пункты отправления и назначения должны различаться".into(),
            Locale::En => "Origin and destination must differ".into(),
        };
    }
    if low.contains("origin and destination are required") {
        return match locale {
            Locale::Tk => "Ugraýan we barýan nokatlary saýlaň".into(),
            Locale::Ru => "Выберите пункты отправления и назначения".into(),
            Locale::En => "Origin and destination are required".into(),
        };
    }
    if low.contains("travel date") {
        return match locale {
            Locale::Tk => "Dogry gidiş senesini saýlaň".into(),
            Locale::Ru => "Укажите корректную дату поездки".into(),
            Locale::En => "Enter a valid travel date".into(),
        };
    }
    if low.contains("return date") {
        return match locale {
            Locale::Tk => "Gaýdyş senesi gidiş senesinden öň bolup bilmez".into(),
            Locale::Ru => "Дата возвращения не может быть раньше даты выезда".into(),
            Locale::En => "Return date cannot be earlier than travel date".into(),
        };
    }
    if low.contains("passenger") {
        return match locale {
            Locale::Tk => "Ýolagçy maglumatlaryny doly we dogry giriziň".into(),
            Locale::Ru => "Проверьте корректность данных пассажиров".into(),
            Locale::En => "Check passenger details and fill all required fields".into(),
        };
    }
    if low.contains("departure time") || low.contains("scheduled timestamp") {
        return match locale {
            Locale::Tk => "Wagt görkezijisini HH:MM görnüşinde dogry giriziň".into(),
            Locale::Ru => "Укажите корректное время в формате ЧЧ:ММ".into(),
            Locale::En => "Enter a valid time in HH:MM format".into(),
        };
    }
    match locale {
        Locale::Tk => "Girizilen maglumatlary barlaň".into(),
        Locale::Ru => "Проверьте введённые данные".into(),
        Locale::En => "Please check the entered form details".into(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn localized_messages_cover_all_locales_without_raw_technical_leaks() {
        let errs = [
            DomainError::RateLimited {
                retry_after_sec: Some(45),
            },
            DomainError::TripDeparted,
            DomainError::InsufficientFunds,
            DomainError::CardDeclined,
            DomainError::Protocol("HTTP 502 serde_json raw trace".into()),
            DomainError::Internal("tokio join panic at foo.rs:42".into()),
            DomainError::InvalidForm("origin and destination must differ".into()),
        ];

        for err in &errs {
            for loc in [Locale::Tk, Locale::Ru, Locale::En] {
                let msg = localized_domain_message(err, loc);
                assert!(!msg.trim().is_empty());
                assert!(!msg.contains("serde_json"));
                assert!(!msg.contains("tokio"));
                assert!(!msg.contains("foo.rs"));
            }
        }
    }
}
