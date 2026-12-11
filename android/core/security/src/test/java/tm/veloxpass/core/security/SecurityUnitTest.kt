package tm.veloxpass.core.security

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind
import java.security.GeneralSecurityException

class SecurityUnitTest {

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = apply {
                pending[key] = values?.toSet()
            }

            override fun putInt(key: String, value: Int): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = apply {
                pending[key] = value
            }

            override fun remove(key: String): SharedPreferences.Editor = apply {
                pending[key] = null
            }

            override fun clear(): SharedPreferences.Editor = apply {
                clearAll = true
                pending.clear()
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) data.clear()
                for ((k, v) in pending) {
                    if (v == null) data.remove(k) else data[k] = v
                }
            }
        }
    }

    private fun sampleCard(id: String = "c1"): SavedCardProfile = SavedCardProfile(
        id = id,
        label = "Altyn Asyr",
        bank = VaultBankKind.ALTYN_ASYR,
        pan = "9934123456789012",
        month = "12",
        year = "29",
        cardholder = "AMAN MYRADOW",
        cvc = "777",
    )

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
    fun redactionRemovesABareOtpFromADebugSentence() {
        val raw = "Altyn Asyr: 3DS kod: 849201 · toleg 120 TMT"
        val masked = RedactionHelper.redact(raw)
        assertFalse("OTP digits leaked: $masked", masked.contains("849201"))
        // The rest of the sentence survives, so the log stays useful.
        assertTrue("code word lost: $masked", masked.contains("kod"))
        assertTrue("amount lost: $masked", masked.contains("120"))
    }

    @Test
    fun redactionHandlesOtherLanguagesAndWords() {
        assertFalse(RedactionHelper.redact("Ваш код: 4815").contains("4815"))
        assertFalse(RedactionHelper.redact("code 556677 for payment").contains("556677"))
        assertFalse(RedactionHelper.redact("tassyk kody 998812").contains("998812"))
    }

    @Test
    fun redactionKeepsOrdinaryNumbers() {
        // A train number and a price must not be mangled.
        val kept = RedactionHelper.redact("Train 16 · 120 TMT · seat 7")
        assertEquals("Train 16 · 120 TMT · seat 7", kept)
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

    @Test
    fun encryptedVaultPersistsCardsPasswordsAndSessionTokens() {
        val encrypted = InMemorySharedPreferences()
        val fallback = InMemorySharedPreferences()
        val vault = SecureVault(
            encryptedPrefsOpener = { encrypted },
            fallbackPrefsOpener = { fallback },
        )

        assertTrue(vault.isEncryptedStorageActive)
        assertNull(vault.storageWarning)
        assertTrue(vault.upsertCard(sampleCard()))
        assertTrue(vault.setAirPassword("s3cr3t!"))
        assertTrue(vault.setRailCookiesJson("[{\"name\":\"rws_access\"}]"))
        assertTrue(vault.setAirCustomerToken("tok-air-1"))

        assertEquals(1, vault.getCards().size)
        assertEquals("s3cr3t!", vault.getAirPassword())
        assertEquals("[{\"name\":\"rws_access\"}]", vault.getRailCookiesJson())
        assertEquals("tok-air-1", vault.getAirCustomerToken())
        assertTrue(fallback.all.isEmpty())
    }

    @Test
    fun fallbackModeBlocksPlaintextDiskPersistenceAndPurgesLegacySecrets() {
        val fallback = InMemorySharedPreferences()
        // Pre-populate legacy plaintext secrets to verify scrub on startup.
        fallback.edit()
            .putString(SecureVault.KEY_CARDS, "[{\"pan\":\"1234\"}]")
            .putString(SecureVault.KEY_AIR_PASSWORD, "old-plaintext-pass")
            .putString(SecureVault.KEY_AIR_CUSTOMER_TOKEN, "old-plaintext-tok")
            .apply()

        val vault = SecureVault(
            encryptedPrefsOpener = { throw GeneralSecurityException("Keystore locked") },
            fallbackPrefsOpener = { fallback },
        )

        assertFalse(vault.isEncryptedStorageActive)
        assertNotNull(vault.storageWarning)
        assertFalse(fallback.contains(SecureVault.KEY_CARDS))
        assertFalse(fallback.contains(SecureVault.KEY_AIR_PASSWORD))
        assertFalse(fallback.contains(SecureVault.KEY_AIR_CUSTOMER_TOKEN))

        // Cards must fail closed and never write PAN/CVC to plaintext prefs.
        assertFalse(vault.upsertCard(sampleCard()))
        assertFalse(vault.saveCards(listOf(sampleCard())))
        assertTrue(vault.getCards().isEmpty())
        assertFalse(fallback.contains(SecureVault.KEY_CARDS))

        // Passwords and tokens stay in volatile RAM only, never in plaintext XML.
        assertFalse(vault.setAirPassword("ram-only-pass"))
        assertEquals("ram-only-pass", vault.getAirPassword())
        assertFalse(fallback.contains(SecureVault.KEY_AIR_PASSWORD))

        assertFalse(vault.setRailCookiesJson("[{\"name\":\"rws_access\"}]"))
        assertFalse(vault.setAirCustomerToken("ram-only-tok"))
        assertFalse(fallback.contains(SecureVault.KEY_RAIL_COOKIES))
        assertFalse(fallback.contains(SecureVault.KEY_AIR_CUSTOMER_TOKEN))

        // Fresh SecureVault instance does not recover volatile RAM-only secrets.
        val nextInstance = SecureVault(
            encryptedPrefsOpener = { throw GeneralSecurityException("Keystore locked") },
            fallbackPrefsOpener = { fallback },
        )
        assertEquals("", nextInstance.getAirPassword())
        assertNull(nextInstance.getRailCookiesJson())
        assertNull(nextInstance.getAirCustomerToken())
    }

    @Test
    fun dbFieldKeyIsStableAcrossRestartsAndThirtyTwoBytes() {
        val encrypted = InMemorySharedPreferences()
        val vault = SecureVault(
            encryptedPrefsOpener = { encrypted },
            fallbackPrefsOpener = { InMemorySharedPreferences() },
        )

        val first = requireNotNull(vault.getOrCreateDbFieldKey()) {
            "a keyed vault must always yield a key"
        }
        assertEquals(SecureVault.DB_FIELD_KEY_BYTES, first.size)

        // A second engine start must reuse the same key, never rotate it.
        val again = vault.getOrCreateDbFieldKey()
        assertArrayEquals(first, requireNotNull(again))

        val nextStart = SecureVault(
            encryptedPrefsOpener = { encrypted },
            fallbackPrefsOpener = { InMemorySharedPreferences() },
        )
        assertArrayEquals(first, requireNotNull(nextStart.getOrCreateDbFieldKey()))

        // Stored as base64 (44 chars for 32 bytes), never as raw bytes.
        val stored = requireNotNull(encrypted.getString(SecureVault.KEY_DB_FIELD_KEY, null))
        assertEquals(44, stored.length)
        assertEquals(
            first.toList(),
            java.util.Base64.getDecoder().decode(stored).toList(),
        )
    }

    @Test
    fun dbFieldKeyIsRefusedWhenTheEncryptedVaultIsUnavailable() {
        val vault = SecureVault(
            encryptedPrefsOpener = { throw GeneralSecurityException("Keystore locked") },
            fallbackPrefsOpener = { InMemorySharedPreferences() },
        )
        assertNull(vault.getOrCreateDbFieldKey())
    }

    @Test
    fun settingsStorePersistsPreferencesAndMigratesLegacyFallbackSettings() {
        val settingsPrefs = InMemorySharedPreferences()
        val legacyFallback = InMemorySharedPreferences()
        legacyFallback.edit()
            .putString(SettingsStore.KEY_LANGUAGE, AppLanguage.EN.tag)
            .putBoolean(SettingsStore.KEY_GHOST_CLOAK, true)
            .putString(SettingsStore.KEY_ALARM_PRESET, AlarmSoundPreset.RAIL_BELL.id)
            .apply()

        val store = SettingsStore(
            prefsOpener = { settingsPrefs },
            legacyFallbackPrefsOpener = { legacyFallback },
        )

        assertEquals(AppLanguage.EN, store.getLanguage())
        assertTrue(store.isGhostCloakEnabled())
        assertEquals(AlarmSoundPreset.RAIL_BELL, store.getAlarmPreset())

        store.setLanguage(AppLanguage.RU)
        store.setAutoOtpEnabled(false)
        assertEquals(AppLanguage.RU, store.getLanguage())
        assertFalse(store.isAutoOtpEnabled())
    }
}
