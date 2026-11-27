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
    InventoryTaken { detail: String },
    #[error("{detail}")]
    InventoryMismatch { detail: String },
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
            DomainError::InventoryTaken => Self::InventoryTaken { detail },
            DomainError::InventoryMismatch => Self::InventoryMismatch { detail },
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
        (DomainError::BadOperatorCode, Locale::Tk) => {
            "Operator kody nädogry (61–65 ýa-da 71 bolmaly)".into()
        }
        (DomainError::BadOperatorCode, Locale::Ru) => {
            "Неверный код оператора (допустимы 61–65 или 71)".into()
        }
        (DomainError::WrongOtp, Locale::Tk) => "SMS kod nädogry ýa-da möhleti gutardy".into(),
        (DomainError::WrongOtp, Locale::Ru) => "Неверный или просроченный SMS-код".into(),
        (DomainError::CaptchaRequired { .. }, Locale::Tk) => {
            "Howpsuzlyk suratyndaky (CAPTCHA) sanlary giriziň".into()
        }
        (DomainError::CaptchaRequired { .. }, Locale::Ru) => {
            "Введите символы с картинки (CAPTCHA)".into()
        }
        (DomainError::InvalidCaptcha, Locale::Tk) => "CAPTCHA kody nädogry".into(),
        (DomainError::InvalidCaptcha, Locale::Ru) => "Неверный код CAPTCHA".into(),
        (DomainError::SessionExpired, Locale::Tk) => "Sessiýa gutardy — täzeden giriň".into(),
        (DomainError::SessionExpired, Locale::Ru) => {
            "Сессия истекла — выполните вход заново".into()
        }
        (DomainError::InventoryTaken, Locale::Tk) => {
            "Saýlanan ýerler ýaňy alyndy, täzeden gözlenýär".into()
        }
        (DomainError::InventoryTaken, Locale::Ru) => {
            "Выбранные места только что заняли, продолжаем поиск".into()
        }
        (DomainError::InsufficientFunds, Locale::Tk) => "Kartda ýeterlik serişde ýok".into(),
        (DomainError::InsufficientFunds, Locale::Ru) => "Недостаточно средств на карте".into(),
        (DomainError::CardDeclined, Locale::Tk) => "Bank karty ret etdi".into(),
        (DomainError::CardDeclined, Locale::Ru) => "Оплата отклонена банком".into(),
        _ => err.to_string(),
    }
}
