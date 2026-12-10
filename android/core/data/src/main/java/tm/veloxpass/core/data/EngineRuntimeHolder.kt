package tm.veloxpass.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.SettingsStore
import uniffi.velox_app_ffi.FfiSessionSecrets
import uniffi.velox_app_ffi.VeloxEngine
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class EngineRuntimeHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: SecureVault,
    private val settings: SettingsStore,
    val captchaBridge: DynamicCaptchaBridge,
) {
    private val engineLock = Any()

    @Volatile
    private var engineRef: VeloxEngine? = null

    private val _language = MutableStateFlow(AppLanguage.TK)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _ghostCloak = MutableStateFlow(false)
    val ghostCloak: StateFlow<Boolean> = _ghostCloak.asStateFlow()

    private val _licenseState = MutableStateFlow(LicenseUiState())
    val licenseState: StateFlow<LicenseUiState> = _licenseState.asStateFlow()

    private val _startupError = MutableStateFlow<String?>(null)
    val startupError: StateFlow<String?> = _startupError.asStateFlow()

    internal val appContext: Context get() = context

    internal fun engineOrNull(): VeloxEngine? = engineRef

    internal fun requireEngine(): VeloxEngine {
        engineRef?.let { return it }
        synchronized(engineLock) {
            engineRef?.let { return it }
            val dbFile = File(context.filesDir, "velox_engine.db")
            val created = VeloxEngine(
                dbPath = dbFile.absolutePath,
                fieldKey = vault.getOrCreateDbFieldKey(),
                railwayBaseUrl = null,
                aviationBaseUrl = null,
            ).also { eng ->
                migrateAndHydrateSessionSecrets(eng)
                eng.setCaptchaSolver(captchaBridge)
                eng.setNativeHttpTransport(AndroidNativeHttpBridge)
                _licenseState.value = configureLicense(eng)
            }
            engineRef = created
            return created
        }
    }

    suspend fun initEngineAsync(): Result<LicenseUiState> = withContext(Dispatchers.IO) {
        runCatching {
            _language.value = settings.getLanguage()
            _ghostCloak.value = settings.isGhostCloakEnabled()
            val eng = requireEngine()
            val state = eng.getLicenseState().toUi()
            _licenseState.value = state
            _startupError.value = null
            state
        }.onFailure { err ->
            _startupError.value = classifyFfiError(err).toUiToken()
        }
    }

    fun setLanguage(lang: AppLanguage) {
        settings.setLanguage(lang)
        _language.value = lang
    }

    fun toggleGhostCloak() {
        val next = !_ghostCloak.value
        settings.setGhostCloakEnabled(next)
        _ghostCloak.value = next
    }

    suspend fun refreshLicenseRemote(): Result<LicenseUiState> = runFfiCatching {
        withContext(Dispatchers.IO) {
            val eng = requireEngine()
            val updated = runCatching {
                eng.checkLicenseRemote(8_000uL).toUi()
            }.getOrElse {
                // Fallback through Android's HttpURLConnection so VPN/proxy tunnels work reliably.
                val req = eng.prepareLicenseCheckRequest()
                val raw = LicenseHttpFallback.postJson(req.url, req.bodyJson)
                eng.completeLicenseCheck(req.nonce, raw).toUi()
            }
            _licenseState.value = updated
            updated
        }
    }

    internal fun syncSessionSecretsToVault(eng: VeloxEngine) {
        val secrets = eng.exportSessionSecrets()
        vault.setRailCookiesJson(secrets.railCookiesJson)
        vault.setRailMobileTokensJson(secrets.railMobileTokensJson)
        vault.setAirCustomerToken(secrets.airCustomerToken)
    }

    @SuppressLint("HardwareIds")
    private fun configureLicense(eng: VeloxEngine): LicenseUiState {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf { it.isNotBlank() } ?: "unknown-device"
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
        return eng.configureDeviceLicense(
            rawAndroidId = androidId,
            model = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            androidSdk = Build.VERSION.SDK_INT.toString(),
            appVersion = versionName,
        ).toUi()
    }

    private fun migrateAndHydrateSessionSecrets(eng: VeloxEngine) {
        val legacy = eng.exportSessionSecrets()
        val vaultRailCookies = vault.getRailCookiesJson()
        val vaultMobileTokens = vault.getRailMobileTokensJson()
        val vaultAirToken = vault.getAirCustomerToken()

        val merged = FfiSessionSecrets(
            railCookiesJson = vaultRailCookies ?: legacy.railCookiesJson,
            railMobileTokensJson = vaultMobileTokens ?: legacy.railMobileTokensJson,
            airCustomerToken = vaultAirToken ?: legacy.airCustomerToken,
        )
        eng.importSessionSecrets(merged)
        if (vaultRailCookies == null && legacy.railCookiesJson != null) {
            vault.setRailCookiesJson(legacy.railCookiesJson)
        }
        if (vaultMobileTokens == null && legacy.railMobileTokensJson != null) {
            vault.setRailMobileTokensJson(legacy.railMobileTokensJson)
        }
        if (vaultAirToken == null && legacy.airCustomerToken != null) {
            vault.setAirCustomerToken(legacy.airCustomerToken)
        }
        eng.clearLegacyKvSecrets()
    }
}
