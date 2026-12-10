package tm.veloxpass.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.SavedCardProfile
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hardware-backed encrypted vault (`EncryptedSharedPreferences`) for sensitive
 * secrets and account/passenger PII: saved payment cards, passwords, session
 * cookies/tokens, contact identifiers, and passenger documents.
 *
 * Non-secret preferences and UI caches live in [SettingsStore].
 */
@Singleton
class SecureVault internal constructor(
    encryptedPrefsOpener: () -> SharedPreferences,
    fallbackPrefsOpener: () -> SharedPreferences,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        encryptedPrefsOpener = { openHardwareEncryptedPrefs(context.applicationContext) },
        fallbackPrefsOpener = {
            context.applicationContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
        },
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    var isEncryptedStorageActive: Boolean = false
        private set

    @Volatile
    var storageWarning: String? = null
        private set

    // Volatile RAM-only fallback when hardware-backed Keystore encryption is unavailable.
    // Sensitive credentials are never written to plaintext SharedPreferences XML on disk.
    @Volatile
    private var volatileAirPassword: String = ""

    @Volatile
    private var volatileRailCookies: String? = null

    @Volatile
    private var volatileRailMobileTokens: String? = null

    @Volatile
    private var volatileAirCustomerToken: String? = null

    private val prefs: SharedPreferences

    init {
        prefs = runCatching {
            encryptedPrefsOpener().also {
                isEncryptedStorageActive = true
                storageWarning = null
            }
        }.getOrElse { err ->
            isEncryptedStorageActive = false
            storageWarning = "Encrypted vault unavailable (${err.javaClass.simpleName}); " +
                "sensitive secrets blocked from plaintext storage"
            fallbackPrefsOpener().also(::scrubSensitiveKeysFromFallback)
        }
    }

    private fun scrubSensitiveKeysFromFallback(fallbackPrefs: SharedPreferences) {
        val editor = fallbackPrefs.edit()
        var changed = false
        for (key in SENSITIVE_KEYS) {
            if (fallbackPrefs.contains(key)) {
                editor.remove(key)
                changed = true
            }
        }
        if (changed) {
            editor.apply()
        }
    }

    fun getRailPhone(): String = prefs.getString(KEY_RAIL_PHONE, "") ?: ""
    fun setRailPhone(phone: String) = prefs.edit().putString(KEY_RAIL_PHONE, phone).apply()

    fun getAirPhone(): String = prefs.getString(KEY_AIR_PHONE, "") ?: ""
    fun setAirPhone(phone: String) = prefs.edit().putString(KEY_AIR_PHONE, phone).apply()

    fun getContactEmail(): String = prefs.getString(KEY_CONTACT_EMAIL, "") ?: ""
    fun setContactEmail(email: String) = prefs.edit().putString(KEY_CONTACT_EMAIL, email).apply()

    fun getAirPassword(): String = if (isEncryptedStorageActive) {
        prefs.getString(KEY_AIR_PASSWORD, "") ?: ""
    } else {
        volatileAirPassword
    }

    fun setAirPassword(password: String): Boolean {
        if (!isEncryptedStorageActive) {
            volatileAirPassword = password
            prefs.edit().remove(KEY_AIR_PASSWORD).apply()
            return false
        }
        prefs.edit().putString(KEY_AIR_PASSWORD, password).apply()
        return true
    }

    fun getRailCookiesJson(): String? = if (isEncryptedStorageActive) {
        prefs.getString(KEY_RAIL_COOKIES, null)?.takeIf { it.isNotBlank() }
    } else {
        volatileRailCookies?.takeIf { it.isNotBlank() }
    }

    fun setRailCookiesJson(value: String?): Boolean {
        val clean = value?.takeIf { it.isNotBlank() && it.trim() != "[]" }
        if (!isEncryptedStorageActive) {
            volatileRailCookies = clean
            prefs.edit().remove(KEY_RAIL_COOKIES).apply()
            return false
        }
        prefs.edit().apply {
            if (clean == null) remove(KEY_RAIL_COOKIES) else putString(KEY_RAIL_COOKIES, clean)
        }.apply()
        return true
    }

    fun getRailMobileTokensJson(): String? = if (isEncryptedStorageActive) {
        prefs.getString(KEY_RAIL_MOBILE_TOKENS, null)?.takeIf { it.isNotBlank() }
    } else {
        volatileRailMobileTokens?.takeIf { it.isNotBlank() }
    }

    fun setRailMobileTokensJson(value: String?): Boolean {
        val clean = value?.takeIf { it.isNotBlank() }
        if (!isEncryptedStorageActive) {
            volatileRailMobileTokens = clean
            prefs.edit().remove(KEY_RAIL_MOBILE_TOKENS).apply()
            return false
        }
        prefs.edit().apply {
            if (clean == null) remove(KEY_RAIL_MOBILE_TOKENS) else putString(KEY_RAIL_MOBILE_TOKENS, clean)
        }.apply()
        return true
    }

    fun getAirCustomerToken(): String? = if (isEncryptedStorageActive) {
        prefs.getString(KEY_AIR_CUSTOMER_TOKEN, null)?.takeIf { it.isNotBlank() }
    } else {
        volatileAirCustomerToken?.takeIf { it.isNotBlank() }
    }

    fun setAirCustomerToken(value: String?): Boolean {
        val clean = value?.takeIf { it.isNotBlank() }
        if (!isEncryptedStorageActive) {
            volatileAirCustomerToken = clean
            prefs.edit().remove(KEY_AIR_CUSTOMER_TOKEN).apply()
            return false
        }
        prefs.edit().apply {
            if (clean == null) remove(KEY_AIR_CUSTOMER_TOKEN) else putString(KEY_AIR_CUSTOMER_TOKEN, clean)
        }.apply()
        return true
    }

    /**
     * 32-byte key that seals the passenger/passport columns of `velox_engine.db`.
     *
     * Generated once on first launch and kept inside the hardware-encrypted
     * preferences. Returns `null` when the encrypted vault is unavailable — the
     * engine then keeps writing plaintext rather than risking a lost key over
     * readable data.
     */
    fun getOrCreateDbFieldKey(): ByteArray? {
        if (!isEncryptedStorageActive) return null
        prefs.getString(KEY_DB_FIELD_KEY, null)?.let { stored ->
            runCatching { java.util.Base64.getDecoder().decode(stored) }
                .getOrNull()
                ?.takeIf { it.size == DB_FIELD_KEY_BYTES }
                ?.let { return it }
        }
        val fresh = ByteArray(DB_FIELD_KEY_BYTES)
        SecureRandom().nextBytes(fresh)
        val stored = java.util.Base64.getEncoder().encodeToString(fresh)
        val ok = prefs.edit().putString(KEY_DB_FIELD_KEY, stored).commit()
        return if (ok) fresh else null
    }

    fun getCards(): List<SavedCardProfile> {
        if (!isEncryptedStorageActive) return emptyList()
        val raw = prefs.getString(KEY_CARDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedCardProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    fun getCardById(id: String): SavedCardProfile? = getCards().firstOrNull { it.id == id }

    fun saveCards(cards: List<SavedCardProfile>): Boolean {
        if (!isEncryptedStorageActive) {
            prefs.edit().remove(KEY_CARDS).apply()
            return false
        }
        prefs.edit().putString(KEY_CARDS, json.encodeToString(cards)).apply()
        return true
    }

    fun upsertCard(card: SavedCardProfile): Boolean {
        if (!isEncryptedStorageActive) return false
        val list = getCards().filterNot { it.id == card.id } + card
        return saveCards(list)
    }

    fun deleteCard(cardId: String): Boolean {
        if (!isEncryptedStorageActive) return false
        return saveCards(getCards().filterNot { it.id == cardId })
    }

    fun getSavedPassengers(): List<PassengerDraft> {
        val raw = prefs.getString(KEY_PASSENGERS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PassengerDraft>>(raw) }
            .getOrDefault(emptyList())
    }

    fun savePassengers(list: List<PassengerDraft>) {
        prefs.edit().putString(KEY_PASSENGERS, json.encodeToString(list)).apply()
    }

    fun upsertPassenger(passenger: PassengerDraft) {
        val list = getSavedPassengers().filterNot { it.id == passenger.id } + passenger
        savePassengers(list)
    }

    fun deletePassenger(id: String) {
        savePassengers(getSavedPassengers().filterNot { it.id == id })
    }

    fun getPassengerGroups(): List<PassengerGroupRecord> {
        val raw = prefs.getString(KEY_PASSENGER_GROUPS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<PassengerGroupRecord>>(raw) }
            .getOrDefault(emptyList())
    }

    fun upsertPassengerGroup(group: PassengerGroupRecord) {
        val list = getPassengerGroups().filterNot { it.id == group.id } + group
        prefs.edit().putString(KEY_PASSENGER_GROUPS, json.encodeToString(list)).apply()
    }

    fun deletePassengerGroup(groupId: String) {
        val list = getPassengerGroups().filterNot { it.id == groupId }
        prefs.edit().putString(KEY_PASSENGER_GROUPS, json.encodeToString(list)).apply()
    }

    internal companion object {
        const val PREFS_NAME = "velox_secure_vault"
        const val DB_FIELD_KEY_BYTES = 32
        const val FALLBACK_PREFS_NAME = "velox_vault_fallback"
        const val KEY_RAIL_PHONE = "rail_phone"
        const val KEY_AIR_PHONE = "air_phone"
        const val KEY_CONTACT_EMAIL = "contact_email"
        const val KEY_AIR_PASSWORD = "air_password"
        const val KEY_RAIL_COOKIES = "rail_cookies_json"
        const val KEY_RAIL_MOBILE_TOKENS = "rail_mobile_tokens_json"
        const val KEY_AIR_CUSTOMER_TOKEN = "air_customer_token"
        const val KEY_CARDS = "cards_json"
        const val KEY_PASSENGERS = "passengers_json"
        const val KEY_PASSENGER_GROUPS = "passenger_groups_json"
        const val KEY_DB_FIELD_KEY = "db_field_key_b64"

        private val SENSITIVE_KEYS = listOf(
            KEY_CARDS,
            KEY_AIR_PASSWORD,
            KEY_RAIL_COOKIES,
            KEY_RAIL_MOBILE_TOKENS,
            KEY_AIR_CUSTOMER_TOKEN,
        )

        private fun openHardwareEncryptedPrefs(appContext: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }
    }
}
