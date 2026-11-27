package tm.veloxpass.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tm.veloxpass.core.model.VaultBankKind

class SecurityUnitTest {
    @Test
    fun redactionMasksSensitiveValues() {
        val raw = "pan=1234567890123456 Bearer secret_token_12345 password=mysecret"
        val masked = RedactionHelper.redact(raw)
        assertFalse(masked.contains("56789012"))
        assertFalse(masked.contains("secret_token_12345"))
        assertFalse(masked.contains("mysecret"))
    }

    @Test
    fun otpExtractionIgnoresMaskedCardSuffix() {
        val msg = "Altyn Asyr: *4321 kartynyzdan 120 TMT toleg ucin 3DS kod: 849201"
        assertEquals("849201", OtpCaptureBus.extractBankOtp(VaultBankKind.ALTYN_ASYR, "Halkbank", msg))
    }
}
