package tm.veloxpass.core.security

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.VaultBankKind

@RunWith(AndroidJUnit4::class)
class SecureVaultInstrumentationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private val testCardId = "smoke-test-card-1"

    @After
    fun tearDown() {
        val vault = SecureVault(context)
        vault.deleteCard(testCardId)
        vault.setRailCookiesJson(null)
        vault.setRailMobileTokensJson(null)
        vault.setAirCustomerToken(null)
    }

    @Test
    fun encryptedSharedPreferencesActivatesAndPersistsCardsAndSessionSecrets() {
        val vault = SecureVault(context)
        assertTrue(
            "Expected Android Keystore EncryptedSharedPreferences to be active, warning=${vault.storageWarning}",
            vault.isEncryptedStorageActive,
        )
        assertNull(vault.storageWarning)

        val card = SavedCardProfile(
            id = testCardId,
            label = "Smoke Test Card",
            bank = VaultBankKind.ALTYN_ASYR,
            pan = "9934123456789012",
            month = "12",
            year = "29",
            cardholder = "TEST USER",
            cvc = "123",
        )
        assertTrue(vault.upsertCard(card))
        assertTrue(vault.setRailCookiesJson("""[{"name":"rws_access","value":"tok"}]"""))
        assertTrue(vault.setRailMobileTokensJson("""{"access_token":"m1","refresh_token":"r1"}"""))
        assertTrue(vault.setAirCustomerToken("air-tok-1"))

        val reloaded = SecureVault(context)
        assertTrue(reloaded.isEncryptedStorageActive)
        val loadedCard = reloaded.getCardById(testCardId)
        assertEquals(card.pan, loadedCard?.pan)
        assertEquals(card.cvc, loadedCard?.cvc)
        assertEquals("""[{"name":"rws_access","value":"tok"}]""", reloaded.getRailCookiesJson())
        assertEquals("""{"access_token":"m1","refresh_token":"r1"}""", reloaded.getRailMobileTokensJson())
        assertEquals("air-tok-1", reloaded.getAirCustomerToken())

        assertTrue(reloaded.deleteCard(testCardId))
        assertNull(reloaded.getCardById(testCardId))
    }
}
