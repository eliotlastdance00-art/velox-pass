package tm.veloxpass.core.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import tm.veloxpass.core.model.AcsHiddenFieldDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CreateSniperTaskRequest
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentOutcomeDomain
import tm.veloxpass.core.model.PaymentSessionInfoDomain
import tm.veloxpass.core.model.RailLiveTripAvailabilityDomain
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.ScheduleEntryDomain
import tm.veloxpass.core.model.SniperTaskDomain
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TaskLogDomain
import tm.veloxpass.core.model.TicketPassDomain
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.TripOfferDomain
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.model.WagonLayoutDomain
import tm.veloxpass.core.security.RedactionHelper
import tm.veloxpass.core.security.SecureVault
import tm.veloxpass.core.security.SettingsStore
import uniffi.velox_app_ffi.FfiSessionSecrets
import uniffi.velox_app_ffi.VeloxEngine
import uniffi.velox_app_ffi.getAirTimetable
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
    private val settings: SettingsStore,
    val captchaBridge: DynamicCaptchaBridge,
) {
    private val engineLock = Any()

    @Volatile
    private var engineRef: VeloxEngine? = null

    private fun requireEngine(): VeloxEngine {
        engineRef?.let { return it }
        synchronized(engineLock) {
            engineRef?.let { return it }
            val dbFile = File(context.filesDir, "velox_engine.db")
            val created = VeloxEngine(
                dbPath = dbFile.absolutePath,
                railwayBaseUrl = null,
                aviationBaseUrl = null,
            ).also { eng ->
                migrateAndHydrateSessionSecrets(eng)
                eng.setCaptchaSolver(captchaBridge)
                val state = configureLicense(eng)
                _licenseState.value = state
            }
            engineRef = created
            return created
        }
    }

    private val _language = MutableStateFlow(AppLanguage.TK)
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _ghostCloak = MutableStateFlow(false)
    val ghostCloak: StateFlow<Boolean> = _ghostCloak.asStateFlow()

    private val _railAlive = MutableStateFlow(false)
    val railAlive: StateFlow<Boolean> = _railAlive.asStateFlow()

    private val _airAlive = MutableStateFlow(false)
    val airAlive: StateFlow<Boolean> = _airAlive.asStateFlow()

    private val _licenseState = MutableStateFlow(LicenseUiState())
    val licenseState: StateFlow<LicenseUiState> = _licenseState.asStateFlow()

    private val _startupError = MutableStateFlow<String?>(null)
    val startupError: StateFlow<String?> = _startupError.asStateFlow()

    private val _serverLatencyMs = MutableStateFlow<Long?>(null)
    val serverLatencyMs: StateFlow<Long?> = _serverLatencyMs.asStateFlow()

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

    fun rateLimitCooldownSec(): Long = engineRef?.rateLimitCooldownSec()?.toLong() ?: 0L

    fun estimatedServerNowMs(): Long = engineRef?.estimatedServerNowMs() ?: System.currentTimeMillis()

    fun hasRailAuthCookies(): Boolean = engineRef?.hasRailAuthCookies() == true

    fun hasRailMobileSession(): Boolean = engineRef?.hasRailMobileSession() == true

    fun normalizePhoneNumber(raw: String): Result<String> = runCatching { normalizePhone(raw) }

    fun isValidLuhn(pan: String): Boolean = validateLuhnPan(pan)

    fun allStations(): List<StationItem> = runCatching {
        getAllStations().map { it.toDomain() }
    }.getOrDefault(emptyList())

    fun allAirports(): List<AirportItem> = cachedRemoteAirports ?: runCatching {
        getAirports().map { it.toDomain() }
    }.getOrDefault(emptyList())

    @Volatile
    private var cachedRemoteAirports: List<AirportItem>? = null

    suspend fun refreshAirports(): Result<List<AirportItem>> = runFfiCatching {
        val list = requireEngine().refreshAirports(_language.value.toFfi()).map { it.toDomain() }
        if (list.isNotEmpty()) cachedRemoteAirports = list
        list
    }

    fun getAirTimetable(origin: String, destination: String, dateIso: String? = null): List<ScheduleEntryDomain> =
        runCatching {
            getAirTimetable(origin, destination, dateIso, _language.value.toFfi()).map { it.toDomain() }
        }.getOrDefault(emptyList())

    fun getWagonLayoutByCode(code: String): WagonLayoutDomain? = runCatching {
        getWagonLayout(code)?.toDomain()
    }.getOrNull()

    suspend fun checkSession(mode: TransportVertical): Boolean {
        val startedNs = System.nanoTime()
        val result = runFfiCatching {
            val eng = requireEngine()
            if (mode == TransportVertical.AIR) {
                eng.checkBookingSessionAlive(mode.toFfi(), _language.value.toFfi())
            } else {
                eng.checkSessionAlive(mode.toFfi(), _language.value.toFfi())
            }
        }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceIn(1L, 9999L)
        val alive = result.getOrDefault(false)
        if (result.isSuccess) {
            _serverLatencyMs.value = elapsedMs
        }
        if (mode == TransportVertical.RAIL) _railAlive.value = alive else _airAlive.value = alive
        engineRef?.let(::syncSessionSecretsToVault)
        return alive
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

    private fun syncSessionSecretsToVault(eng: VeloxEngine) {
        val secrets = eng.exportSessionSecrets()
        vault.setRailCookiesJson(secrets.railCookiesJson)
        vault.setRailMobileTokensJson(secrets.railMobileTokensJson)
        vault.setAirCustomerToken(secrets.airCustomerToken)
    }

    suspend fun refreshAllSessions() {
        checkSession(TransportVertical.RAIL)
        checkSession(TransportVertical.AIR)
    }

    suspend fun requestOtp(mode: TransportVertical, phoneDigits: String): Result<Unit> = runFfiCatching {
        requireEngine().requestOtp(mode.toFfi(), phoneDigits, _language.value.toFfi())
    }

    suspend fun verifyLogin(
        mode: TransportVertical,
        phoneDigits: String,
        secretOrOtp: String,
    ): Result<Unit> = runFfiCatching {
        val eng = requireEngine()
        eng.verifyLogin(mode.toFfi(), phoneDigits, secretOrOtp, _language.value.toFfi())
        syncSessionSecretsToVault(eng)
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
        val eng = requireEngine()
        eng.logout(mode.toFfi(), _language.value.toFfi())
        syncSessionSecretsToVault(eng)
        if (mode == TransportVertical.RAIL) _railAlive.value = false else _airAlive.value = false
    }

    suspend fun requestRailMobileOtp(phoneDigits: String): Result<Unit> = runFfiCatching {
        requireEngine().requestRailMobileOtp(phoneDigits, _language.value.toFfi())
    }

    suspend fun verifyRailMobileOtp(phoneDigits: String, otp: String): Result<Unit> = runFfiCatching {
        val eng = requireEngine()
        eng.verifyRailMobileOtp(phoneDigits, otp, _language.value.toFfi())
        syncSessionSecretsToVault(eng)
        vault.setRailPhone(phoneDigits)
    }

    suspend fun logoutRailMobile(): Result<Unit> = runFfiCatching {
        val eng = requireEngine()
        eng.logoutRailMobile(_language.value.toFfi())
        syncSessionSecretsToVault(eng)
    }

    suspend fun searchSchedules(
        mode: TransportVertical,
        origin: String,
        destination: String,
        departureDate: String,
        returnDate: String? = null,
    ): Result<List<ScheduleEntryDomain>> = runFfiCatching {
        requireEngine().searchSchedules(
            mode = mode.toFfi(),
            origin = origin,
            destination = destination,
            departureDate = departureDate,
            returnDate = returnDate,
            locale = _language.value.toFfi(),
        ).map { it.toDomain() }
    }

    suspend fun checkRailLiveAvailability(
        sourceId: Long,
        destinationId: Long,
        date: String,
    ): Result<List<RailLiveTripAvailabilityDomain>> = runFfiCatching {
        requireEngine().checkRailLiveAvailability(
            sourceId = sourceId.toULong(),
            destinationId = destinationId.toULong(),
            date = date,
            locale = _language.value.toFfi(),
        ).map { it.toDomain() }
    }

    suspend fun listRailSavedPassengers(): Result<List<PassengerDraft>> = runFfiCatching {
        requireEngine().listRailSavedPassengers(_language.value.toFfi())
            .map { it.toPassengerDraft() }
    }

    suspend fun downloadRailTicketPdf(pdfUrl: String): Result<ByteArray> = runFfiCatching {
        requireEngine().downloadRailTicketPdf(pdfUrl, _language.value.toFfi())
    }

    suspend fun searchAvailability(
        mode: TransportVertical,
        origin: String,
        destination: String,
        travelDate: String,
        returnDate: String? = null,
        adultCount: Int = 1,
        childCount: Int = 0,
        infantCount: Int = 0,
    ): Result<List<TripOfferDomain>> = runFfiCatching {
        requireEngine().searchAvailability(
            mode = mode.toFfi(),
            origin = origin,
            destination = destination,
            travelDate = travelDate,
            returnDate = returnDate?.takeIf { it.isNotBlank() },
            adultCount = adultCount.toUByte(),
            childCount = childCount.toUByte(),
            infantCount = infantCount.toUByte(),
            locale = _language.value.toFfi(),
        ).map { it.toDomain() }
    }

    suspend fun createTask(request: CreateSniperTaskRequest): Result<SniperTaskDomain> = runFfiCatching {
        val cfg = request.toFfiConfig(_language.value)
        requireEngine().createTask(request.name, cfg).toDomain()
    }

    suspend fun listTasks(): Result<List<SniperTaskDomain>> = runFfiCatching {
        requireEngine().listTasks().map { it.toDomain() }
    }

    suspend fun getTask(taskId: Long): Result<SniperTaskDomain?> = runFfiCatching {
        requireEngine().getTask(taskId)?.toDomain()
    }

    suspend fun runTask(
        taskId: Long,
        host: TaskRunnerHostBridge,
        sink: TaskRunnerEventSink,
    ): Result<Unit> = runFfiCatching {
        val eng = requireEngine()
        coroutineScope {
            try {
                eng.runTask(taskId, host.toFfi(this), sink.toFfi())
            } finally {
                syncSessionSecretsToVault(eng)
            }
        }
    }

    suspend fun resumeLockedPayment(
        taskId: Long,
        host: TaskRunnerHostBridge,
        sink: TaskRunnerEventSink,
    ): Result<Unit> = runFfiCatching {
        val eng = requireEngine()
        coroutineScope {
            try {
                eng.resumeLockedPayment(taskId, host.toFfi(this), sink.toFfi())
            } finally {
                syncSessionSecretsToVault(eng)
            }
        }
    }

    fun signalCancelTask(taskId: Long): Boolean = engineRef?.signalCancelTask(taskId) ?: false

    suspend fun cancelTask(taskId: Long): Result<Unit> = runFfiCatching {
        requireEngine().cancelTask(taskId)
    }

    suspend fun retryTask(taskId: Long): Boolean = withContext(Dispatchers.IO) {
        engineRef?.retryTask(taskId) ?: false
    }

    suspend fun deleteTask(taskId: Long): Boolean = withContext(Dispatchers.IO) {
        engineRef?.deleteTask(taskId) ?: false
    }

    suspend fun getTaskLogs(taskId: Long, limit: Int = 100): List<TaskLogDomain> = withContext(Dispatchers.IO) {
        runCatching {
            requireEngine().getTaskLogs(taskId, limit.toUInt()).map { entry ->
                val domain = entry.toDomain()
                domain.copy(message = RedactionHelper.redact(domain.message))
            }
        }.getOrDefault(emptyList())
    }

    suspend fun appendTaskLog(taskId: Long, message: String) {
        runCatching { requireEngine().appendTaskLog(taskId, RedactionHelper.redact(message)) }
    }

    suspend fun listTickets(mode: TransportVertical): Result<List<TicketPassDomain>> = runFfiCatching {
        requireEngine().listTickets(mode.toFfi(), _language.value.toFfi()).map { it.toDomain() }
    }

    suspend fun cancelHold(mode: TransportVertical, hold: BookingHoldDomain): Result<Unit> = runFfiCatching {
        requireEngine().cancelBookingHold(mode.toFfi(), hold.toFfi(), _language.value.toFfi())
    }

    suspend fun submitCardPayment(
        hold: BookingHoldDomain,
        card: SavedCardProfile,
    ): Result<PaymentOutcomeDomain> = runFfiCatching {
        requireEngine().submitCardPayment(hold.toFfi(), card.toFfiCredentials(), _language.value.toFfi()).toDomain()
    }

    suspend fun submitAcsOtp(
        bank: VaultBankKind,
        actionUrl: String,
        hiddenFields: List<AcsHiddenFieldDomain>,
        otpFieldName: String,
        otpCode: String,
    ): Result<PaymentOutcomeDomain> = runFfiCatching {
        requireEngine().submitAcsOtp(
            bank = bank.toFfi(),
            actionUrl = actionUrl,
            hiddenFields = hiddenFields.map { it.toFfi() },
            otpFieldName = otpFieldName,
            otpCode = otpCode,
        ).toDomain()
    }

    suspend fun getPaymentSessionInfo(
        bank: VaultBankKind,
        mdOrder: String,
    ): Result<PaymentSessionInfoDomain> = runFfiCatching {
        requireEngine().getPaymentSessionInfo(bank.toFfi(), mdOrder, _language.value.toFfi()).toDomain()
    }
}
