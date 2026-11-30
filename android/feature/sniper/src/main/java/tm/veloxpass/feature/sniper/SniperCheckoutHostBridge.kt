package tm.veloxpass.feature.sniper

import tm.veloxpass.core.data.SniperEventBus
import tm.veloxpass.core.data.TaskRunnerHostBridge
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.OtpCaptureBus
import tm.veloxpass.core.security.SecureVault

internal class SniperCheckoutHostBridge(
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val onOtpPromptRequested: (taskId: Long, bank: VaultBankKind, maskedPhone: String?) -> Unit,
) : TaskRunnerHostBridge {

    override fun loadCard(cardProfileId: String): SavedCardProfile {
        return vault.getCardById(cardProfileId)
            ?: throw IllegalStateException("Card '$cardProfileId' not found in SecureVault")
    }

    override suspend fun awaitBankOtp(
        taskId: Long,
        bank: VaultBankKind,
        maskedPhone: String?,
        timeoutSec: Long,
    ): String {
        SniperEventBus.setAwaitingOtp(taskId)
        onOtpPromptRequested(taskId, bank, maskedPhone)
        return try {
            OtpCaptureBus.awaitBankOtp(taskId, bank, timeoutSec * 1000L)
                ?: throw IllegalStateException("Bank 3DS OTP timed out")
        } finally {
            SniperEventBus.setAwaitingOtp(null)
        }
    }

    override suspend fun attemptAutoRelogin(taskId: Long, language: AppLanguage): Boolean {
        val task = repo.getTask(taskId).getOrNull() ?: return false
        if (task.mode != TransportVertical.AIR) {
            return false
        }
        val phone = vault.getAirPhone()
        val password = vault.getAirPassword()
        if (phone.isBlank() || password.isBlank()) return false
        return repo.verifyLogin(TransportVertical.AIR, phone, password).isSuccess
    }
}
