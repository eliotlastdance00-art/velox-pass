package tm.veloxpass.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.VaultBankKind

class SecurityUnitTest {
    @Test
    fun redactionMasksSensitiveValues() {
        val raw = "pan=1234567890123456 Bearer secret_token_12345 password=mysecret " +
            "\"cvc\":\"777\" mdOrder=ord-9988-xyz +99363123456"
        val masked = RedactionHelper.redact(raw)
        assertFalse(masked.contains("56789012"))
        assertFalse(masked.contains("secret_token_12345"))
        assertFalse(masked.contains("mysecret"))
        assertFalse(masked.contains("777"))
        assertFalse(masked.contains("ord-9988-xyz"))
        assertFalse(masked.contains("6312"))
    }

    @Test
    fun otpExtractionIgnoresMaskedCardSuffix() {
        val msg = "Altyn Asyr: *4321 kartynyzdan 120 TMT toleg ucin 3DS kod: 849201"
        assertEquals("849201", OtpCaptureBus.extractBankOtp(VaultBankKind.ALTYN_ASYR, "Halkbank", msg))
    }

    @Test
    fun otpExtractionSupportsVisaCardsAndCustomAlarmPreset() {
        val visaMsg = "VISA *9012 toleg tassyklamak ucin OTP: 654321"
        assertEquals("654321", OtpCaptureBus.extractBankOtp(VaultBankKind.VISA, "Altyn Asyr", visaMsg))
        assertEquals(AlarmSoundPreset.CUSTOM, AlarmSoundPreset.fromId("custom"))
        assertEquals(AlarmSoundPreset.CYBER_PULSE, AlarmSoundPreset.fromId("unknown_id"))
    }
}
