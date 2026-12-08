use velox_domain::model::ticket::{
    AcsChallenge, BookingHold, CardCredentials, HoldSummary, PaymentOutcome, PaymentSessionInfo,
    TicketPass,
};

use crate::dto_common::{FfiBankKind, FfiCurrency, FfiTransportMode};

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCardCredentials {
    pub bank: FfiBankKind,
    pub pan: String,
    pub expiry_month: String,
    pub expiry_year: String,
    pub cardholder: String,
    pub cvc: String,
}

impl From<FfiCardCredentials> for CardCredentials {
    fn from(c: FfiCardCredentials) -> Self {
        Self {
            bank: c.bank.into(),
            pan: c.pan,
            expiry_month: c.expiry_month,
            expiry_year: c.expiry_year,
            cardholder: c.cardholder,
            cvc: c.cvc,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHoldSummary {
    pub mode: FfiTransportMode,
    pub service_number: String,
    pub origin: String,
    pub destination: String,
    pub departure_at: String,
    pub arrival_at: String,
    pub unit_label: String,
    pub total_dirham: u64,
    pub currency: FfiCurrency,
    pub display_amount_minor: Option<u64>,
    pub pnr_or_booking_code: Option<String>,
}

impl From<HoldSummary> for FfiHoldSummary {
    fn from(s: HoldSummary) -> Self {
        Self {
            mode: s.mode.into(),
            service_number: s.service_number,
            origin: s.origin,
            destination: s.destination,
            departure_at: s.departure_at,
            arrival_at: s.arrival_at,
            unit_label: s.unit_label,
            total_dirham: s.total_dirham,
            currency: s.currency.into(),
            display_amount_minor: s.display_amount_minor,
            pnr_or_booking_code: s.pnr_or_booking_code,
        }
    }
}

impl From<FfiHoldSummary> for HoldSummary {
    fn from(s: FfiHoldSummary) -> Self {
        Self {
            mode: s.mode.into(),
            service_number: s.service_number,
            origin: s.origin,
            destination: s.destination,
            departure_at: s.departure_at,
            arrival_at: s.arrival_at,
            unit_label: s.unit_label,
            total_dirham: s.total_dirham,
            currency: s.currency.into(),
            display_amount_minor: s.display_amount_minor,
            pnr_or_booking_code: s.pnr_or_booking_code,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiBookingHold {
    pub hold_id: String,
    pub checkout_url: String,
    pub bank: FfiBankKind,
    pub md_order: Option<String>,
    pub total_dirham: u64,
    pub currency: FfiCurrency,
    pub display_amount_minor: Option<u64>,
    pub expires_at_unix: Option<i64>,
    pub summary: FfiHoldSummary,
}

impl From<BookingHold> for FfiBookingHold {
    fn from(h: BookingHold) -> Self {
        Self {
            hold_id: h.hold_id,
            checkout_url: h.checkout_url,
            bank: h.bank.into(),
            md_order: h.md_order,
            total_dirham: h.total_dirham,
            currency: h.currency.into(),
            display_amount_minor: h.display_amount_minor,
            expires_at_unix: h.expires_at_unix,
            summary: h.summary.into(),
        }
    }
}

impl From<FfiBookingHold> for BookingHold {
    fn from(h: FfiBookingHold) -> Self {
        Self {
            hold_id: h.hold_id,
            checkout_url: h.checkout_url,
            bank: h.bank.into(),
            md_order: h.md_order,
            total_dirham: h.total_dirham,
            currency: h.currency.into(),
            display_amount_minor: h.display_amount_minor,
            expires_at_unix: h.expires_at_unix,
            summary: h.summary.into(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPaymentSessionInfo {
    pub remaining_secs: Option<i64>,
    /// Strictly the bank's `orderStatus == 2`.
    pub is_paid: bool,
    /// Intermediate bank page the customer may still have to finish.
    pub redirect_url: Option<String>,
    pub amount_dirham: Option<u64>,
}

impl From<PaymentSessionInfo> for FfiPaymentSessionInfo {
    fn from(s: PaymentSessionInfo) -> Self {
        Self {
            remaining_secs: s.remaining_secs,
            is_paid: s.is_paid,
            redirect_url: s.redirect_url,
            amount_dirham: s.amount_dirham,
        }
    }
}

/// Transport-agnostic verdict of a payment reconciliation round-trip.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPaymentReconcile {
    NotPayable,
    Pending {
        remaining_secs: Option<i64>,
        resume_url: Option<String>,
    },
    Paid,
    Expired,
}

impl FfiPaymentReconcile {
    pub fn is_paid(&self) -> bool {
        matches!(self, Self::Paid)
    }
}

impl From<velox_application::payment_reconcile::PaymentReconcile> for FfiPaymentReconcile {
    fn from(v: velox_application::payment_reconcile::PaymentReconcile) -> Self {
        use velox_application::payment_reconcile::PaymentReconcile;
        match v {
            PaymentReconcile::NotPayable => Self::NotPayable,
            PaymentReconcile::Paid => Self::Paid,
            PaymentReconcile::Expired => Self::Expired,
            PaymentReconcile::Pending {
                remaining_secs,
                resume_url,
            } => Self::Pending {
                remaining_secs,
                resume_url,
            },
        }
    }
}

/// One payment-recovery sweep: what was checked and what the bank said.
///
/// The sweep never charges; it only asks the bank about orders the app already
/// started and writes down the answer.
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct FfiRecoveryReport {
    /// `Paying` tasks that carry a bank order id.
    pub candidates: u32,
    /// Tasks actually asked about (capped per sweep).
    pub checked: u32,
    /// Bank confirmed the money — tasks moved to `Completed`.
    pub paid: u32,
    /// Bank still unsure — tasks stay `Paying`.
    pub still_pending: u32,
    /// Hold window closed without money — tasks moved to `Failed`.
    pub expired: u32,
    /// The governor asked us to slow down; the sweep stopped early.
    pub rate_limited: bool,
}

impl FfiRecoveryReport {
    /// Something the user must know about: money moved or a purchase died.
    pub fn is_noteworthy(&self) -> bool {
        self.paid > 0 || self.expired > 0
    }
}

impl From<velox_application::payment_recovery::RecoveryReport> for FfiRecoveryReport {
    fn from(r: velox_application::payment_recovery::RecoveryReport) -> Self {
        Self {
            candidates: r.candidates as u32,
            checked: r.checked as u32,
            paid: r.paid as u32,
            still_pending: r.still_pending as u32,
            expired: r.expired as u32,
            rate_limited: r.rate_limited,
        }
    }
}

/// One hold-lease sweep: inventory that nobody was going to pay for.
#[derive(Debug, Clone, Default, PartialEq, Eq, uniffi::Record)]
pub struct FfiHoldLeaseReport {
    /// Tasks whose hold expired.
    pub expired: u32,
    /// Holds actually released at the provider.
    pub released: u32,
    /// Tasks left alone because a payment may still land.
    pub skipped_paying: u32,
    /// The governor asked us to slow down.
    pub rate_limited: bool,
}

impl From<velox_application::hold_lease::HoldLeaseReport> for FfiHoldLeaseReport {
    fn from(r: velox_application::hold_lease::HoldLeaseReport) -> Self {
        Self {
            expired: r.expired as u32,
            released: r.released as u32,
            skipped_paying: r.skipped_paying as u32,
            rate_limited: r.rate_limited,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAcsHiddenField {
    pub name: String,
    pub value: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAcsChallenge {
    pub bank: FfiBankKind,
    pub action_url: String,
    pub masked_phone: Option<String>,
    pub hidden_fields: Vec<FfiAcsHiddenField>,
    pub otp_field_name: String,
    pub error_message: Option<String>,
}

impl From<AcsChallenge> for FfiAcsChallenge {
    fn from(c: AcsChallenge) -> Self {
        Self {
            bank: c.bank.into(),
            action_url: c.action_url,
            masked_phone: c.masked_phone,
            hidden_fields: c
                .hidden_fields
                .into_iter()
                .map(|(name, value)| FfiAcsHiddenField { name, value })
                .collect(),
            otp_field_name: c.otp_field_name,
            error_message: c.error_message,
        }
    }
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiPaymentOutcome {
    /// Bank confirmed payment.
    Completed,
    /// Customer still has a bank page to finish. **Not** a sale: the caller must
    /// reconcile with `reconcileTaskPayment` before showing "ticket bought".
    Redirected {
        target_url: String,
    },
    AcsOtpRequired {
        challenge: FfiAcsChallenge,
    },
    AcsFallbackRequired {
        action_url: String,
    },
}

impl From<PaymentOutcome> for FfiPaymentOutcome {
    fn from(o: PaymentOutcome) -> Self {
        match o {
            PaymentOutcome::Completed => Self::Completed,
            PaymentOutcome::Redirected { target_url } => Self::Redirected { target_url },
            PaymentOutcome::AcsOtpRequired { challenge } => Self::AcsOtpRequired {
                challenge: challenge.into(),
            },
            PaymentOutcome::AcsFallbackRequired { action_url } => {
                Self::AcsFallbackRequired { action_url }
            }
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTicketPass {
    pub ticket_id: String,
    pub booking_reference: String,
    pub mode: FfiTransportMode,
    pub service_number: String,
    pub origin: String,
    pub destination: String,
    pub departure_at: String,
    pub arrival_at: String,
    pub passenger_name: String,
    pub unit_assignment: String,
    pub total_dirham: u64,
    pub currency: FfiCurrency,
    pub display_amount_minor: Option<u64>,
    pub qr_payload: String,
    pub status_label: String,
    pub pdf_url: Option<String>,
}

impl From<TicketPass> for FfiTicketPass {
    fn from(t: TicketPass) -> Self {
        Self {
            ticket_id: t.ticket_id,
            booking_reference: t.booking_reference,
            mode: t.mode.into(),
            service_number: t.service_number,
            origin: t.origin,
            destination: t.destination,
            departure_at: t.departure_at,
            arrival_at: t.arrival_at,
            passenger_name: t.passenger_name,
            unit_assignment: t.unit_assignment,
            total_dirham: t.total_dirham,
            currency: t.currency.into(),
            display_amount_minor: t.display_amount_minor,
            qr_payload: t.qr_payload,
            status_label: t.status_label,
            pdf_url: t.pdf_url,
        }
    }
}
