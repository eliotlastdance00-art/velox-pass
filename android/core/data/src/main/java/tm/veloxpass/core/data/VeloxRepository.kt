package tm.veloxpass.core.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import tm.veloxpass.core.model.AcsHiddenFieldDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BookingHoldDomain
import tm.veloxpass.core.model.CaptchaKindUi
import tm.veloxpass.core.model.CaptchaSampleRecord
import tm.veloxpass.core.model.CreateSniperTaskRequest
import tm.veloxpass.core.model.LicenseUiState
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentOutcomeDomain
import tm.veloxpass.core.model.HoldLeaseReportDomain
import tm.veloxpass.core.model.LaneHealthDomain
import tm.veloxpass.core.model.PaymentRecoveryReportDomain
import tm.veloxpass.core.model.PaymentReconcileDomain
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
import uniffi.velox_app_ffi.FfiCaptchaKind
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
    private val runtime: EngineRuntimeHolder,
    private val auth: SessionAuthDelegate,
) {
    val captchaBridge: DynamicCaptchaBridge get() = runtime.captchaBridge
    val captchaSamples: StateFlow<List<CaptchaSampleRecord>> get() = runtime.captchaBridge.datasetStore.samples
    val autoCaptchaEnabled: StateFlow<Boolean> get() = runtime.captchaBridge.autoSolveEnabled
    val language: StateFlow<AppLanguage> get() = runtime.language
    val ghostCloak: StateFlow<Boolean> get() = runtime.ghostCloak
    val railAlive: StateFlow<Boolean> get() = auth.railAlive
    val airAlive: StateFlow<Boolean> get() = auth.airAlive
    val licenseState: StateFlow<LicenseUiState> get() = runtime.licenseState
    val startupError: StateFlow<String?> get() = runtime.startupError
    val serverLatencyMs: StateFlow<Long?> get() = auth.serverLatencyMs

    @Volatile
    private var cachedRemoteAirports: List<AirportItem>? = null

    suspend fun initEngineAsync(): Result<LicenseUiState> = runtime.initEngineAsync()

    fun setLanguage(lang: AppLanguage) = runtime.setLanguage(lang)

    fun toggleGhostCloak() = runtime.toggleGhostCloak()

    suspend fun refreshLicenseRemote(): Result<LicenseUiState> = runtime.refreshLicenseRemote()

    fun rateLimitCooldownSec(): Long = runtime.engineOrNull()?.rateLimitCooldownSec()?.toLong() ?: 0L

    fun estimatedServerNowMs(): Long = runtime.engineOrNull()?.estimatedServerNowMs() ?: System.currentTimeMillis()

    fun hasRailAuthCookies(): Boolean = auth.hasRailAuthCookies()

    fun hasRailMobileSession(): Boolean = auth.hasRailMobileSession()

    fun getAirDiagnostic(): String? = auth.getAirDiagnostic()

    fun setAutoCaptchaEnabled(enabled: Boolean) = captchaBridge.setAutoSolveEnabled(enabled)

    suspend fun fetchCaptchaSample(kind: CaptchaKindUi = CaptchaKindUi.SEARCH): Result<CaptchaSampleRecord> =
        runFfiCatching {
            val ffiKind = when (kind) {
                CaptchaKindUi.SEARCH -> FfiCaptchaKind.SEARCH
                CaptchaKindUi.BOOKING -> FfiCaptchaKind.BOOKING
            }
            val sample = runtime.requireEngine().fetchAirCaptchaSample(ffiKind, language.value.toFfi())
            val report = TmCaptchaAutoSolver.analyze(runtime.appContext, sample.imageBytes)
            captchaBridge.datasetStore.recordChallenge(
                source = "lab",
                kind = kind,
                key = sample.key,
                rawShape = sample.rawShape,
                imgPrefix = sample.imgPrefix,
                imageBytes = sample.imageBytes,
                report = report,
            )
        }

    fun labelCaptchaSample(id: String, label: String) =
        captchaBridge.datasetStore.updateManualLabel(id, label)

    fun readCaptchaSampleBytes(fileName: String): ByteArray? =
        captchaBridge.datasetStore.readImageBytes(fileName)

    fun exportCaptchaDatasetZip(): Result<File> = runCatching {
        captchaBridge.datasetStore.exportZipFile()
    }

    fun exportCaptchaDatasetJson(): String =
        captchaBridge.datasetStore.exportJsonSummary()

    fun clearCaptchaDataset() = captchaBridge.datasetStore.clearAll()

    suspend fun importAndVerifyAirToken(token: String, phoneDigits: String? = null): Result<Boolean> =
        auth.importAndVerifyAirToken(token, phoneDigits)

    fun normalizePhoneNumber(raw: String): Result<String> = runCatching { normalizePhone(raw) }

    fun isValidLuhn(pan: String): Boolean = validateLuhnPan(pan)

    fun allStations(): List<StationItem> = runCatching {
        getAllStations().map { it.toDomain() }
    }.getOrDefault(emptyList())

    fun allAirports(): List<AirportItem> = cachedRemoteAirports ?: runCatching {
        getAirports().map { it.toDomain() }
    }.getOrDefault(emptyList())

    suspend fun refreshAirports(): Result<List<AirportItem>> = runFfiCatching {
        val list = runtime.requireEngine().refreshAirports(language.value.toFfi()).map { it.toDomain() }
        if (list.isNotEmpty()) cachedRemoteAirports = list
        list
    }

    fun getAirTimetable(origin: String, destination: String, dateIso: String? = null): List<ScheduleEntryDomain> =
        runCatching {
            getAirTimetable(origin, destination, dateIso, language.value.toFfi()).map { it.toDomain() }
        }.getOrDefault(emptyList())

    fun getWagonLayoutByCode(code: String): WagonLayoutDomain? = runCatching {
        getWagonLayout(code)?.toDomain()
    }.getOrNull()

    suspend fun checkSession(mode: TransportVertical): Boolean = auth.checkSession(mode)

    suspend fun refreshAllSessions() = auth.refreshAllSessions()

    suspend fun requestOtp(mode: TransportVertical, phoneDigits: String): Result<Unit> =
        auth.requestOtp(mode, phoneDigits)

    suspend fun verifyLogin(
        mode: TransportVertical,
        phoneDigits: String,
        secretOrOtp: String,
    ): Result<Unit> = auth.verifyLogin(mode, phoneDigits, secretOrOtp)

    suspend fun logout(mode: TransportVertical): Result<Unit> = auth.logout(mode)

    suspend fun requestRailMobileOtp(phoneDigits: String): Result<Unit> =
        auth.requestRailMobileOtp(phoneDigits)

    suspend fun verifyRailMobileOtp(phoneDigits: String, otp: String): Result<Unit> =
        auth.verifyRailMobileOtp(phoneDigits, otp)

    suspend fun logoutRailMobile(): Result<Unit> = auth.logoutRailMobile()

    suspend fun searchSchedules(
        mode: TransportVertical,
        origin: String,
        destination: String,
        departureDate: String,
        returnDate: String? = null,
    ): Result<List<ScheduleEntryDomain>> = captchaBridge.withInteractivePermit {
        runFfiCatching {
            runtime.requireEngine().searchSchedules(
                mode = mode.toFfi(),
                origin = origin,
                destination = destination,
                departureDate = departureDate,
                returnDate = returnDate,
                locale = language.value.toFfi(),
            ).map { it.toDomain() }
        }
    }.onSuccess { captchaBridge.markCaptchaConfirmed() }
        .onFailure { err ->
            val code = classifyFfiError(err).code
            if (code == AppErrorCode.INVALID_CAPTCHA) captchaBridge.markCaptchaFailed("rejected_402")
            else if (code == AppErrorCode.RATE_LIMITED) captchaBridge.markCaptchaFailed("rate_429")
        }

    suspend fun checkRailLiveAvailability(
        sourceId: Long,
        destinationId: Long,
        date: String,
    ): Result<List<RailLiveTripAvailabilityDomain>> = runFfiCatching {
        runtime.requireEngine().checkRailLiveAvailability(
            sourceId = sourceId.toULong(),
            destinationId = destinationId.toULong(),
            date = date,
            locale = language.value.toFfi(),
        ).map { it.toDomain() }
    }

    suspend fun listRailSavedPassengers(): Result<List<PassengerDraft>> = runFfiCatching {
        runtime.requireEngine().listRailSavedPassengers(language.value.toFfi())
            .map { it.toPassengerDraft() }
    }

    suspend fun downloadRailTicketPdf(pdfUrl: String): Result<ByteArray> = runFfiCatching {
        runtime.requireEngine().downloadRailTicketPdf(pdfUrl, language.value.toFfi())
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
    ): Result<List<TripOfferDomain>> = captchaBridge.withInteractivePermit {
        runFfiCatching {
            runtime.requireEngine().searchAvailability(
                mode = mode.toFfi(),
                origin = origin,
                destination = destination,
                travelDate = travelDate,
                returnDate = returnDate?.takeIf { it.isNotBlank() },
                adultCount = adultCount.toUByte(),
                childCount = childCount.toUByte(),
                infantCount = infantCount.toUByte(),
                locale = language.value.toFfi(),
            ).map { it.toDomain() }
        }
    }.onSuccess { captchaBridge.markCaptchaConfirmed() }
        .onFailure { err ->
            val code = classifyFfiError(err).code
            if (code == AppErrorCode.INVALID_CAPTCHA) captchaBridge.markCaptchaFailed("rejected_402")
            else if (code == AppErrorCode.RATE_LIMITED) captchaBridge.markCaptchaFailed("rate_429")
        }

    suspend fun createTask(request: CreateSniperTaskRequest): Result<SniperTaskDomain> = runFfiCatching {
        val cfg = request.toFfiConfig(language.value)
        runtime.requireEngine().createTask(request.name, cfg).toDomain()
    }

    suspend fun listTasks(): Result<List<SniperTaskDomain>> = runFfiCatching {
        runtime.requireEngine().listTasks().map { it.toDomain() }
    }

    suspend fun getTask(taskId: Long): Result<SniperTaskDomain?> = runFfiCatching {
        runtime.requireEngine().getTask(taskId)?.toDomain()
    }

    suspend fun runTask(
        taskId: Long,
        host: TaskRunnerHostBridge,
        sink: TaskRunnerEventSink,
    ): Result<Unit> = runFfiCatching {
        val eng = runtime.requireEngine()
        coroutineScope {
            try {
                eng.runTask(taskId, host.toFfi(this), sink.toFfi())
            } finally {
                runtime.syncSessionSecretsToVault(eng)
            }
        }
    }

    suspend fun resumeLockedPayment(
        taskId: Long,
        host: TaskRunnerHostBridge,
        sink: TaskRunnerEventSink,
    ): Result<Unit> = runFfiCatching {
        val eng = runtime.requireEngine()
        coroutineScope {
            try {
                eng.resumeLockedPayment(taskId, host.toFfi(this), sink.toFfi())
            } finally {
                runtime.syncSessionSecretsToVault(eng)
            }
        }
    }

    fun signalCancelTask(taskId: Long): Boolean = runtime.engineOrNull()?.signalCancelTask(taskId) ?: false

    suspend fun cancelTask(taskId: Long): Result<Unit> = runFfiCatching {
        runtime.requireEngine().cancelTask(taskId)
    }

    suspend fun retryTask(taskId: Long): Boolean = withContext(Dispatchers.IO) {
        runtime.engineOrNull()?.retryTask(taskId) ?: false
    }

    suspend fun deleteTask(taskId: Long): Boolean = withContext(Dispatchers.IO) {
        runtime.engineOrNull()?.deleteTask(taskId) ?: false
    }

    suspend fun getTaskLogs(taskId: Long, limit: Int = 100): List<TaskLogDomain> = withContext(Dispatchers.IO) {
        runCatching {
            runtime.requireEngine().getTaskLogs(taskId, limit.toUInt()).map { entry ->
                val domain = entry.toDomain()
                domain.copy(message = RedactionHelper.redact(domain.message))
            }
        }.getOrDefault(emptyList())
    }

    suspend fun appendTaskLog(taskId: Long, message: String) {
        runCatching { runtime.requireEngine().appendTaskLog(taskId, RedactionHelper.redact(message)) }
    }

    suspend fun listTickets(mode: TransportVertical): Result<List<TicketPassDomain>> = runFfiCatching {
        runtime.requireEngine().listTickets(mode.toFfi(), language.value.toFfi()).map { it.toDomain() }
    }

    suspend fun cancelHold(mode: TransportVertical, hold: BookingHoldDomain): Result<Unit> = runFfiCatching {
        runtime.requireEngine().cancelBookingHold(mode.toFfi(), hold.toFfi(), language.value.toFfi())
    }

    suspend fun submitCardPayment(
        hold: BookingHoldDomain,
        card: SavedCardProfile,
    ): Result<PaymentOutcomeDomain> = runFfiCatching {
        runtime.requireEngine().submitCardPayment(
            hold.toFfi(),
            card.toFfiCredentials(),
            language.value.toFfi(),
        ).toDomain()
    }

    suspend fun submitAcsOtp(
        bank: VaultBankKind,
        actionUrl: String,
        hiddenFields: List<AcsHiddenFieldDomain>,
        otpFieldName: String,
        otpCode: String,
    ): Result<PaymentOutcomeDomain> = runFfiCatching {
        runtime.requireEngine().submitAcsOtp(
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
        runtime.requireEngine().getPaymentSessionInfo(
            bank.toFfi(),
            mdOrder,
            language.value.toFfi(),
        ).toDomain()
    }

    /**
     * Ask the bank whether a task was really paid and persist the verdict.
     * This is the only path that may report "ticket bought" for a fallback/3DS
     * flow — a URL redirect alone is not proof of payment.
     */
    /**
     * Ask the bank about every task stuck in `Paying`.
     *
     * **Never charges.** It settles payments the bank already accepted (for
     * example while the phone was asleep) and closes orders that quietly died.
     * Cheap enough to run on service start and on a timer.
     */
    suspend fun sweepUnconfirmedPayments(): Result<PaymentRecoveryReportDomain> =
        runFfiCatching {
            runtime.requireEngine().sweepUnconfirmedPayments(
                locale = language.value.toFfi(),
            ).toDomain()
        }

    /**
     * Release holds whose lease is over so a cancelled task never blocks a seat.
     *
     * Skips `Paying` tasks: a payment may still land there.
     */
    suspend fun sweepExpiredHolds(nowUnix: Long = System.currentTimeMillis() / 1000L): Result<HoldLeaseReportDomain> =
        runFfiCatching {
            runtime.requireEngine().sweepExpiredHolds(
                nowUnix = nowUnix,
                locale = language.value.toFfi(),
            ).toDomain()
        }

    /**
     * Read-only traffic health per lane. Nothing in the sniper acts on it: it is
     * the measurement that has to exist before pacing is tuned.
     */
    fun providerHealth(): List<LaneHealthDomain> =
        runCatching { runtime.requireEngine().providerHealth().map { it.toDomain() } }
            .getOrDefault(emptyList())

    suspend fun reconcileTaskPayment(
        taskId: Long,
        bank: VaultBankKind,
        mdOrder: String,
    ): Result<PaymentReconcileDomain> = runFfiCatching {
        runtime.requireEngine().reconcileTaskPayment(
            taskId = taskId,
            bank = bank.toFfi(),
            mdOrder = mdOrder,
            locale = language.value.toFfi(),
        ).toDomain()
    }
}
