package tm.veloxpass.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.security.SecureVault
import uniffi.velox_app_ffi.FfiAirport
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiBookingHold
import uniffi.velox_app_ffi.FfiCheckoutHost
import uniffi.velox_app_ffi.FfiPaymentOutcome
import uniffi.velox_app_ffi.FfiPaymentSessionInfo
import uniffi.velox_app_ffi.FfiScheduleEntry
import uniffi.velox_app_ffi.FfiSniperTask
import uniffi.velox_app_ffi.FfiSniperTaskConfig
import uniffi.velox_app_ffi.FfiStation
import uniffi.velox_app_ffi.FfiTaskEventListener
import uniffi.velox_app_ffi.FfiTaskLogEntry
import uniffi.velox_app_ffi.FfiTaskOutcome
import uniffi.velox_app_ffi.FfiTicketPass
import uniffi.velox_app_ffi.FfiTripOffer
import uniffi.velox_app_ffi.FfiWagonLayout
import uniffi.velox_app_ffi.VeloxEngine
import uniffi.velox_app_ffi.getAirports
import uniffi.velox_app_ffi.getAllStations
import uniffi.velox_app_ffi.getWagonLayout
import uniffi.velox_app_ffi.normalizePhone
import uniffi.velox_app_ffi.validateLuhnPan
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VeloxRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: SecureVault,
    val captchaBridge: DynamicCaptchaBridge,
) {
    val engine: VeloxEngine by lazy {
        val dbFile = File(context.filesDir, "velox_engine.db")
        VeloxEngine(
            dbPath = dbFile.absolutePath,
            railwayBaseUrl = null,
            aviationBaseUrl = null,
        ).also { eng ->
            eng.setCaptchaSolver(captchaBridge)
            val state = configureLicense(eng)
            _licenseState.value = state
        }
    }

    private val _language = MutableStateFlow(vault.getLanguage())
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _ghostCloak = MutableStateFlow(vault.isGhostCloakEnabled())
    val ghostCloak: StateFlow<Boolean> = _ghostCloak.asStateFlow()

    private val _railAlive = MutableStateFlow(false)
    val railAlive: StateFlow<Boolean> = _railAlive.asStateFlow()

    private val _airAlive = MutableStateFlow(false)
    val airAlive: StateFlow<Boolean> = _airAlive.asStateFlow()

    private val _licenseState = MutableStateFlow(LicenseUiState())
    val licenseState: StateFlow<LicenseUiState> = _licenseState.asStateFlow()

    fun setLanguage(lang: AppLanguage) {
        vault.setLanguage(lang)
        _language.value = lang
    }

    fun toggleGhostCloak() {
        val next = !_ghostCloak.value
        vault.setGhostCloakEnabled(next)
        _ghostCloak.value = next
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

    fun initEngine(): LicenseUiState {
        val state = engine.getLicenseState().toUi()
        _licenseState.value = state
        return state
    }

    suspend fun refreshLicenseRemote(): Result<LicenseUiState> = runFfiCatching {
        val updated = engine.checkLicenseRemote(8_000uL).toUi()
        _licenseState.value = updated
        updated
    }

    fun rateLimitCooldownSec(): Long = engine.rateLimitCooldownSec().toLong()

    fun normalizePhoneNumber(raw: String): Result<String> = runCatching { normalizePhone(raw) }

    fun isValidLuhn(pan: String): Boolean = validateLuhnPan(pan)

    fun allStations(): List<FfiStation> = getAllStations()

    fun allAirports(): List<FfiAirport> = getAirports()

    fun wagonLayout(code: String): FfiWagonLayout? = getWagonLayout(code)

    suspend fun refreshAirports(): Result<List<FfiAirport>> = runFfiCatching {
        engine.refreshAirports(_language.value.toFfi())
    }

    suspend fun checkSession(mode: TransportVertical): Boolean {
        val alive = runFfiCatching {
            engine.checkSessionAlive(mode.toFfi(), _language.value.toFfi())
        }.getOrDefault(false)
        if (mode == TransportVertical.RAIL) _railAlive.value = alive else _airAlive.value = alive
        return alive
    }

    suspend fun refreshAllSessions() {
        checkSession(TransportVertical.RAIL)
        checkSession(TransportVertical.AIR)
    }

    suspend fun requestOtp(mode: TransportVertical, phoneDigits: String): Result<Unit> = runFfiCatching {
        engine.requestOtp(mode.toFfi(), phoneDigits, _language.value.toFfi())
    }

    suspend fun verifyLogin(
        mode: TransportVertical,
        phoneDigits: String,
        secretOrOtp: String,
    ): Result<Unit> = runFfiCatching {
        engine.verifyLogin(mode.toFfi(), phoneDigits, secretOrOtp, _language.value.toFfi())
        if (mode == TransportVertical.RAIL) {
            vault.setRailPhone(phoneDigits)
            _railAlive.value = true
        } else {
            vault.setAirPhone(phoneDigits)
            vault.setAirPassword(secretOrOtp)
            _airAlive.value = true
        }
    }

    suspend fun logout(mode: TransportVertical): Result<Unit> = runFfiCatching {
        engine.logout(mode.toFfi(), _language.value.toFfi())
        if (mode == TransportVertical.RAIL) {
            _railAlive.value = false
        } else {
            _airAlive.value = false
        }
    }

    suspend fun searchSchedules(
        mode: TransportVertical,
        origin: String,
        destination: String,
        departureDate: String,
        returnDate: String? = null,
    ): Result<List<FfiScheduleEntry>> = runFfiCatching {
        engine.searchSchedules(
            mode = mode.toFfi(),
            origin = origin,
            destination = destination,
            departureDate = departureDate,
            returnDate = returnDate,
            locale = _language.value.toFfi(),
        )
    }

    suspend fun searchAvailability(
        mode: TransportVertical,
        origin: String,
        destination: String,
        travelDate: String,
        adultCount: UByte = 1u,
        childCount: UByte = 0u,
        infantCount: UByte = 0u,
    ): Result<List<FfiTripOffer>> = runFfiCatching {
        engine.searchAvailability(
            mode = mode.toFfi(),
            origin = origin,
            destination = destination,
            travelDate = travelDate,
            returnDate = null,
            adultCount = adultCount,
            childCount = childCount,
            infantCount = infantCount,
            locale = _language.value.toFfi(),
        )
    }

    suspend fun createTask(name: String, config: FfiSniperTaskConfig): Result<FfiSniperTask> =
        runFfiCatching { engine.createTask(name, config) }

    suspend fun listTasks(): Result<List<FfiSniperTask>> =
        runFfiCatching { engine.listTasks() }

    suspend fun getTask(taskId: Long): Result<FfiSniperTask?> =
        runFfiCatching { engine.getTask(taskId) }

    suspend fun runTask(
        taskId: Long,
        host: FfiCheckoutHost,
        listener: FfiTaskEventListener,
    ): Result<FfiTaskOutcome> = runFfiCatching {
        engine.runTask(taskId, host, listener)
    }

    fun signalCancelTask(taskId: Long): Boolean = engine.signalCancelTask(taskId)

    suspend fun cancelTask(taskId: Long): Result<Unit> =
        runFfiCatching { engine.cancelTask(taskId) }

    fun retryTask(taskId: Long): Boolean = engine.retryTask(taskId)

    fun deleteTask(taskId: Long): Boolean = engine.deleteTask(taskId)

    fun getTaskLogs(taskId: Long, limit: UInt = 100u): List<FfiTaskLogEntry> =
        engine.getTaskLogs(taskId, limit)

    suspend fun listTickets(mode: TransportVertical): Result<List<FfiTicketPass>> = runFfiCatching {
        engine.listTickets(mode.toFfi(), _language.value.toFfi())
    }

    suspend fun cancelHold(mode: TransportVertical, hold: FfiBookingHold): Result<Unit> = runFfiCatching {
        engine.cancelBookingHold(mode.toFfi(), hold, _language.value.toFfi())
    }

    suspend fun submitCardPayment(
        hold: FfiBookingHold,
        cardCredentials: uniffi.velox_app_ffi.FfiCardCredentials,
    ): Result<FfiPaymentOutcome> = runFfiCatching {
        engine.submitCardPayment(hold, cardCredentials, _language.value.toFfi())
    }

    suspend fun submitAcsOtp(
        bank: FfiBankKind,
        actionUrl: String,
        hiddenFields: List<uniffi.velox_app_ffi.FfiAcsHiddenField>,
        otpFieldName: String,
        otpCode: String,
    ): Result<FfiPaymentOutcome> = runFfiCatching {
        engine.submitAcsOtp(bank, actionUrl, hiddenFields, otpFieldName, otpCode)
    }

    suspend fun getPaymentSessionInfo(
        bank: FfiBankKind,
        mdOrder: String,
    ): Result<FfiPaymentSessionInfo> = runFfiCatching {
        engine.getPaymentSessionInfo(bank, mdOrder, _language.value.toFfi())
    }
}
