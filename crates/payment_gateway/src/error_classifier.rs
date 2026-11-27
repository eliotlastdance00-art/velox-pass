use velox_domain::error::DomainError;

/// Classify raw RBS / Altyn Asyr / Senagat Bank payment gateway errors into structured `DomainError`.
pub fn classify_bank_payment_error(error_code: Option<&str>, message: &str) -> DomainError {
    let lower = message.to_lowercase();
    let code = error_code.map(str::trim).unwrap_or("");

    if lower.contains("недостаточно средств")
        || lower.contains("insufficient")
        || lower.contains("not enough")
        || lower.contains("превышен лимит")
        || lower.contains("exceeds withdrawal")
        || lower.contains("ýeterlik")
        || matches!(code, "116" | "51" | "100")
    {
        return DomainError::InsufficientFunds;
    }

    if lower.contains("уже оплачен") || lower.contains("already paid") {
        return DomainError::OrderAlreadyPaid;
    }

    if lower.contains("срок действия")
        || lower.contains("expired card")
        || lower.contains("card expired")
        || lower.contains("карта просрочена")
        || matches!(code, "54" | "33")
    {
        return DomainError::CardExpired;
    }

    if lower.contains("время сессии")
        || lower.contains("истекло время")
        || lower.contains("session timed out")
        || lower.contains("session expired")
        || lower.contains("order expired")
        || lower.contains("заказ не найден")
        || lower.contains("order not found")
        || matches!(code, "-100" | "6" | "10")
    {
        return DomainError::PaymentExpired;
    }

    if lower.contains("неверный номер")
        || lower.contains("неверно указан")
        || lower.contains("cvc")
        || lower.contains("cvv")
        || lower.contains("invalid card")
        || lower.contains("invalid pan")
        || lower.contains("карта не найдена")
        || lower.contains("реквизит")
        || matches!(code, "14" | "82" | "N7")
    {
        return DomainError::InvalidCard;
    }

    if lower.contains("отказ")
        || lower.contains("отклон")
        || lower.contains("declined")
        || lower.contains("запрещен")
        || lower.contains("заблокирован")
        || lower.contains("blocked")
        || lower.contains("restricted")
        || lower.contains("3ds")
        || lower.contains("3-d")
        || lower.contains("онлайн")
        || matches!(code, "5" | "57" | "62" | "63" | "105" | "2000" | "71015")
    {
        return DomainError::CardDeclined;
    }

    let detail = if message.trim().is_empty() {
        format!("bank error code {code}")
    } else {
        message.trim().to_string()
    };
    DomainError::PaymentError(detail)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn classifies_common_turkmen_bank_error_codes() {
        assert_eq!(
            classify_bank_payment_error(Some("116"), "Недостаточно средств"),
            DomainError::InsufficientFunds
        );
        assert_eq!(
            classify_bank_payment_error(Some("54"), ""),
            DomainError::CardExpired
        );
        assert_eq!(
            classify_bank_payment_error(Some("-100"), "Session timed out"),
            DomainError::PaymentExpired
        );
        assert_eq!(
            classify_bank_payment_error(Some("14"), "Неверный номер карты"),
            DomainError::InvalidCard
        );
        assert_eq!(
            classify_bank_payment_error(Some("57"), "Транзакция отклонена"),
            DomainError::CardDeclined
        );
    }
}
