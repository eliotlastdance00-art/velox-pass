package tm.veloxpass.feature.sniper

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import tm.veloxpass.core.designsystem.R
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.TaskStatusDomain
import tm.veloxpass.core.model.VaultBankKind

@Composable
internal fun localizedTaskStatus(status: TaskStatusDomain): String = when (status) {
    TaskStatusDomain.PENDING -> stringResource(R.string.sniper_status_pending)
    TaskStatusDomain.RUNNING -> stringResource(R.string.sniper_status_running)
    TaskStatusDomain.BOOKING_LOCKED -> stringResource(R.string.sniper_status_booking_locked)
    TaskStatusDomain.PAYING -> stringResource(R.string.sniper_status_paying)
    TaskStatusDomain.COMPLETED -> stringResource(R.string.sniper_status_completed)
    TaskStatusDomain.FAILED -> stringResource(R.string.sniper_status_failed)
    TaskStatusDomain.CANCELLED -> stringResource(R.string.sniper_status_cancelled)
}

@Composable
internal fun localizedPaymentPolicy(policy: PaymentPolicyKind): String = when (policy) {
    PaymentPolicyKind.NOTIFY_ONLY -> stringResource(R.string.sniper_policy_notify)
    PaymentPolicyKind.RESERVE_ONLY -> stringResource(R.string.sniper_policy_reserve)
    PaymentPolicyKind.AUTO_PAY -> stringResource(R.string.sniper_policy_autopay)
}

@Composable
internal fun localizedBankLabel(bank: VaultBankKind): String = when (bank) {
    VaultBankKind.ALTYN_ASYR -> stringResource(R.string.vault_bank_altyn_asyr)
    VaultBankKind.SENAGAT_BANK -> stringResource(R.string.vault_bank_senagat)
    VaultBankKind.OTHER -> stringResource(R.string.vault_bank_other)
    VaultBankKind.VISA -> stringResource(R.string.vault_bank_visa)
}
