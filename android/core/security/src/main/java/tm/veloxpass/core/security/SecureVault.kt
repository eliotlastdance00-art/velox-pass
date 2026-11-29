package tm.veloxpass.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import javax.inject.Inject
import javax.inject.Singleton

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
            storageWarning =
                "Encrypted vault unavailable (${err.javaClass.simpleName}); sensitive secrets blocked from plaintext storage"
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

    fun getLanguage(): AppLanguage =
        AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.TK.tag))

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, lang.tag).apply()
    }

    fun getRailPhone(): String = prefs.getString(KEY_RAIL_PHONE, "") ?: ""
    fun setRailPhone(phone: String) = prefs.edit().putString(KEY_RAIL_PHONE, phone).apply()

    fun getAirPhone(): String = prefs.getString(KEY_AIR_PHONE, "") ?: ""
    fun setAirPhone(phone: String) = prefs.edit().putString(KEY_AIR_PHONE, phone).apply()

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

    fun getAccountDisplayName(): String = prefs.getString(KEY_ACCOUNT_NAME, "") ?: ""
    fun setAccountDisplayName(name: String) = prefs.edit().putString(KEY_ACCOUNT_NAME, name.trim()).apply()

    fun getContactEmail(): String = prefs.getString(KEY_CONTACT_EMAIL, "") ?: ""
    fun setContactEmail(email: String) = prefs.edit().putString(KEY_CONTACT_EMAIL, email).apply()

    fun isAutoOtpEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_OTP, true)
    fun setAutoOtpEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_AUTO_OTP, enabled).apply()

    fun isBiometricRequiredForCards(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_CARDS, true)
    fun setBiometricRequiredForCards(required: Boolean) =
        prefs.edit().putBoolean(KEY_BIOMETRIC_CARDS, required).apply()

    fun isGhostCloakEnabled(): Boolean = prefs.getBoolean(KEY_GHOST_CLOAK, false)
    fun setGhostCloakEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_GHOST_CLOAK, enabled).apply()

    fun getAlarmPreset(): AlarmSoundPreset =
        AlarmSoundPreset.fromId(prefs.getString(KEY_ALARM_PRESET, AlarmSoundPreset.CYBER_PULSE.id))

    fun setAlarmPreset(preset: AlarmSoundPreset) =
        prefs.edit().putString(KEY_ALARM_PRESET, preset.id).apply()

    fun getCustomAlarmUri(): String? = prefs.getString(KEY_CUSTOM_ALARM_URI, null)?.takeIf { it.isNotBlank() }
    fun setCustomAlarmUri(uri: String?) {
        if (uri.isNullOrBlank()) prefs.edit().remove(KEY_CUSTOM_ALARM_URI).apply()
        else prefs.edit().putString(KEY_CUSTOM_ALARM_URI, uri).apply()
    }

    fun getCustomAlarmLabel(): String = prefs.getString(KEY_CUSTOM_ALARM_LABEL, "") ?: ""
    fun setCustomAlarmLabel(label: String) = prefs.edit().putString(KEY_CUSTOM_ALARM_LABEL, label.trim()).apply()

    fun isAlarmSoundEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_SOUND, true)
    fun setAlarmSoundEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_ALARM_SOUND, enabled).apply()

    fun isAlarmVibrateEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_VIBRATE, true)
    fun setAlarmVibrateEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_ALARM_VIBRATE, enabled).apply()

    fun isPermissionsOnboardingAcked(): Boolean = prefs.getBoolean(KEY_PERMISSIONS_ACKED, false)
    fun setPermissionsOnboardingAcked(acked: Boolean) =
        prefs.edit().putBoolean(KEY_PERMISSIONS_ACKED, acked).apply()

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

    fun getRecentRoutes(): List<RecentRouteRecord> {
        val raw = prefs.getString(KEY_RECENT_ROUTES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<RecentRouteRecord>>(raw) }
            .getOrDefault(emptyList())
    }

    fun pushRecentRoute(route: RecentRouteRecord) {
        val updated = (listOf(route) + getRecentRoutes().filterNot {
            it.mode == route.mode &&
                it.originId == route.originId &&
                it.destinationId == route.destinationId
        }).take(6)
        prefs.edit().putString(KEY_RECENT_ROUTES, json.encodeToString(updated)).apply()
    }

    fun getCachedTickets(mode: TransportVertical): List<TicketPassDomain> {
        val raw = prefs.getString("${KEY_CACHED_TICKETS_PREFIX}${mode.name}", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<TicketPassDomain>>(raw) }
            .getOrDefault(emptyList())
    }

    fun saveCachedTickets(mode: TransportVertical, tickets: List<TicketPassDomain>) {
        prefs.edit()
            .putString("${KEY_CACHED_TICKETS_PREFIX}${mode.name}", json.encodeToString(tickets))
            .apply()
    }

    fun getCachedSchedules(routeKey: String): List<ScheduleEntryDomain> {
        val raw = prefs.getString("${KEY_CACHED_SCHEDULES_PREFIX}$routeKey", null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<ScheduleEntryDomain>>(raw) }
            .getOrDefault(emptyList())
    }

    fun saveCachedSchedules(routeKey: String, entries: List<ScheduleEntryDomain>) {
        prefs.edit()
            .putString("${KEY_CACHED_SCHEDULES_PREFIX}$routeKey", json.encodeToString(entries))
            .apply()
    }

    internal companion object {
        const val PREFS_NAME = "velox_secure_vault"
        const val FALLBACK_PREFS_NAME = "velox_vault_fallback"
        const val KEY_LANGUAGE = "lang"
        const val KEY_RAIL_PHONE = "rail_phone"
        const val KEY_AIR_PHONE = "air_phone"
        const val KEY_AIR_PASSWORD = "air_password"
        const val KEY_RAIL_COOKIES = "rail_cookies_json"
        const val KEY_RAIL_MOBILE_TOKENS = "rail_mobile_tokens_json"
        const val KEY_AIR_CUSTOMER_TOKEN = "air_customer_token"
        const val KEY_ACCOUNT_NAME = "account_display_name"
        const val KEY_CONTACT_EMAIL = "contact_email"
        const val KEY_AUTO_OTP = "auto_otp"
        const val KEY_BIOMETRIC_CARDS = "biometric_cards"
        const val KEY_GHOST_CLOAK = "ghost_cloak"
        const val KEY_ALARM_PRESET = "alarm_preset"
        const val KEY_CUSTOM_ALARM_URI = "custom_alarm_uri"
        const val KEY_CUSTOM_ALARM_LABEL = "custom_alarm_label"
        const val KEY_ALARM_SOUND = "alarm_sound_enabled"
        const val KEY_ALARM_VIBRATE = "alarm_vibrate_enabled"
        const val KEY_PERMISSIONS_ACKED = "permissions_onboarding_acked"
        const val KEY_CARDS = "cards_json"
        const val KEY_PASSENGERS = "passengers_json"
        const val KEY_PASSENGER_GROUPS = "passenger_groups_json"
        const val KEY_RECENT_ROUTES = "recent_routes_json"
        const val KEY_CACHED_TICKETS_PREFIX = "cached_tickets_"
        const val KEY_CACHED_SCHEDULES_PREFIX = "cached_schedules_"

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
