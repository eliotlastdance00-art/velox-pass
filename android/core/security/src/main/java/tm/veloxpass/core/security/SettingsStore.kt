package tm.veloxpass.core.security

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import tm.veloxpass.core.model.AlarmSoundPreset
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Non-secret user preferences and offline UI caches (language, alarm settings,
 * Ghost Cloak, recent routes, cached schedules/tickets, onboarding flags).
 *
 * Sensitive secrets (cards, passwords, session cookies/tokens) belong strictly
 * in [SecureVault].
 */
@Singleton
class SettingsStore internal constructor(
    prefsOpener: () -> SharedPreferences,
    legacyFallbackPrefsOpener: (() -> SharedPreferences)? = null,
) {
    @Inject
    constructor(@ApplicationContext context: Context) : this(
        prefsOpener = {
            context.applicationContext.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
        },
        legacyFallbackPrefsOpener = {
            context.applicationContext.getSharedPreferences(
                SecureVault.FALLBACK_PREFS_NAME,
                Context.MODE_PRIVATE,
            )
        },
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences = prefsOpener().also { target ->
        if (!target.getBoolean(KEY_MIGRATED_FROM_FALLBACK, false) && legacyFallbackPrefsOpener != null) {
            runCatching { migrateLegacySettings(legacyFallbackPrefsOpener(), target) }
        }
    }

    private fun migrateLegacySettings(legacy: SharedPreferences, target: SharedPreferences) {
        val all = legacy.all
        if (all.isEmpty()) {
            target.edit().putBoolean(KEY_MIGRATED_FROM_FALLBACK, true).apply()
            return
        }
        val editor = target.edit()
        for (key in MIGRATABLE_EXACT_KEYS) {
            if (target.contains(key)) continue
            when (val value = all[key]) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
            }
        }
        for ((key, value) in all) {
            if (key.startsWith(KEY_CACHED_TICKETS_PREFIX) || key.startsWith(KEY_CACHED_SCHEDULES_PREFIX)) {
                if (!target.contains(key) && value is String) {
                    editor.putString(key, value)
                }
            }
        }
        editor.putBoolean(KEY_MIGRATED_FROM_FALLBACK, true).apply()
    }

    fun getLanguage(): AppLanguage =
        AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.TK.tag))

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, lang.tag).apply()
    }

    fun getAccountDisplayName(): String = prefs.getString(KEY_ACCOUNT_NAME, "") ?: ""
    fun setAccountDisplayName(name: String) =
        prefs.edit().putString(KEY_ACCOUNT_NAME, name.trim()).apply()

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

    fun getCustomAlarmUri(): String? =
        prefs.getString(KEY_CUSTOM_ALARM_URI, null)?.takeIf { it.isNotBlank() }

    fun setCustomAlarmUri(uri: String?) {
        if (uri.isNullOrBlank()) prefs.edit().remove(KEY_CUSTOM_ALARM_URI).apply()
        else prefs.edit().putString(KEY_CUSTOM_ALARM_URI, uri).apply()
    }

    fun getCustomAlarmLabel(): String = prefs.getString(KEY_CUSTOM_ALARM_LABEL, "") ?: ""
    fun setCustomAlarmLabel(label: String) =
        prefs.edit().putString(KEY_CUSTOM_ALARM_LABEL, label.trim()).apply()

    fun isAlarmSoundEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_SOUND, true)
    fun setAlarmSoundEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_ALARM_SOUND, enabled).apply()

    /**
     * Ring when a seat is *held* (booking locked) but not yet paid for.
     *
     * Off means: a 03:00 hold only vibrates. A real purchase always rings.
     */
    fun isAlarmOnHoldEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_ON_HOLD, true)

    fun setAlarmOnHoldEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_ALARM_ON_HOLD, enabled).apply()

    fun isAlarmVibrateEnabled(): Boolean = prefs.getBoolean(KEY_ALARM_VIBRATE, true)
    fun setAlarmVibrateEnabled(enabled: Boolean) =
        prefs.edit().putBoolean(KEY_ALARM_VIBRATE, enabled).apply()

    fun isPermissionsOnboardingAcked(): Boolean = prefs.getBoolean(KEY_PERMISSIONS_ACKED, false)
    fun setPermissionsOnboardingAcked(acked: Boolean) =
        prefs.edit().putBoolean(KEY_PERMISSIONS_ACKED, acked).apply()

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

    companion object {
        internal const val SETTINGS_PREFS_NAME = "velox_settings"
        private const val KEY_MIGRATED_FROM_FALLBACK = "_migrated_from_fallback"

        internal const val KEY_LANGUAGE = "lang"
        internal const val KEY_ACCOUNT_NAME = "account_display_name"
        internal const val KEY_AUTO_OTP = "auto_otp"
        internal const val KEY_BIOMETRIC_CARDS = "biometric_cards"
        internal const val KEY_GHOST_CLOAK = "ghost_cloak"
        internal const val KEY_ALARM_PRESET = "alarm_preset"
        internal const val KEY_CUSTOM_ALARM_URI = "custom_alarm_uri"
        internal const val KEY_CUSTOM_ALARM_LABEL = "custom_alarm_label"
        internal const val KEY_ALARM_SOUND = "alarm_sound_enabled"
        internal const val KEY_ALARM_VIBRATE = "alarm_vibrate_enabled"
        internal const val KEY_ALARM_ON_HOLD = "alarm_on_hold_enabled"
        internal const val KEY_PERMISSIONS_ACKED = "permissions_onboarding_acked"
        internal const val KEY_RECENT_ROUTES = "recent_routes_json"
        internal const val KEY_CACHED_TICKETS_PREFIX = "cached_tickets_"
        internal const val KEY_CACHED_SCHEDULES_PREFIX = "cached_schedules_"

        fun readSavedLanguage(context: Context): AppLanguage {
            val target = context.applicationContext ?: context
            val prefs = target.getSharedPreferences(SETTINGS_PREFS_NAME, Context.MODE_PRIVATE)
            return AppLanguage.fromTag(prefs.getString(KEY_LANGUAGE, AppLanguage.TK.tag))
        }

        private val MIGRATABLE_EXACT_KEYS = listOf(
            KEY_LANGUAGE,
            KEY_ACCOUNT_NAME,
            KEY_AUTO_OTP,
            KEY_BIOMETRIC_CARDS,
            KEY_GHOST_CLOAK,
            KEY_ALARM_PRESET,
            KEY_CUSTOM_ALARM_URI,
            KEY_CUSTOM_ALARM_LABEL,
            KEY_ALARM_SOUND,
            KEY_ALARM_VIBRATE,
            KEY_ALARM_ON_HOLD,
            KEY_PERMISSIONS_ACKED,
            KEY_RECENT_ROUTES,
        )
    }
}
