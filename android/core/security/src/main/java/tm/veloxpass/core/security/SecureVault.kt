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
class SecureVault @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val appContext = context.applicationContext
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Volatile
    var isEncryptedStorageActive: Boolean = true
        private set

    @Volatile
    var storageWarning: String? = null
        private set

    private val prefs: SharedPreferences by lazy { openEncryptedPrefs() }

    private fun openEncryptedPrefs(): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse { err ->
            isEncryptedStorageActive = false
            storageWarning = "Encrypted vault fallback active: ${err.javaClass.simpleName}"
            appContext.getSharedPreferences(FALLBACK_PREFS_NAME, Context.MODE_PRIVATE)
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

    fun getAirPassword(): String = prefs.getString(KEY_AIR_PASSWORD, "") ?: ""
    fun setAirPassword(password: String) = prefs.edit().putString(KEY_AIR_PASSWORD, password).apply()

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
        val raw = prefs.getString(KEY_CARDS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<SavedCardProfile>>(raw) }
            .getOrDefault(emptyList())
    }

    fun getCardById(id: String): SavedCardProfile? = getCards().firstOrNull { it.id == id }

    fun saveCards(cards: List<SavedCardProfile>) {
        prefs.edit().putString(KEY_CARDS, json.encodeToString(cards)).apply()
    }

    fun upsertCard(card: SavedCardProfile) {
        val list = getCards().filterNot { it.id == card.id } + card
        saveCards(list)
    }

    fun deleteCard(cardId: String) {
        saveCards(getCards().filterNot { it.id == cardId })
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

    private companion object {
        const val PREFS_NAME = "velox_secure_vault"
        const val FALLBACK_PREFS_NAME = "velox_vault_fallback"
        const val KEY_LANGUAGE = "lang"
        const val KEY_RAIL_PHONE = "rail_phone"
        const val KEY_AIR_PHONE = "air_phone"
        const val KEY_AIR_PASSWORD = "air_password"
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
    }
}
