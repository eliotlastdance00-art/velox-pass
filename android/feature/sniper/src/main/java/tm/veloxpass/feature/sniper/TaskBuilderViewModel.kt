package tm.veloxpass.feature.sniper

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.VeloxRepository
import tm.veloxpass.core.data.classifyFfiError
import tm.veloxpass.core.data.toFfi
import tm.veloxpass.core.designsystem.LocationChoice
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.security.SecureVault
import uniffi.velox_app_ffi.FfiAirCabinClass
import uniffi.velox_app_ffi.FfiAirCriteria
import uniffi.velox_app_ffi.FfiAirport
import uniffi.velox_app_ffi.FfiBerthPreference
import uniffi.velox_app_ffi.FfiBookingCriteria
import uniffi.velox_app_ffi.FfiContactInfo
import uniffi.velox_app_ffi.FfiPaymentPolicy
import uniffi.velox_app_ffi.FfiRailCriteria
import uniffi.velox_app_ffi.FfiSniperTaskConfig
import uniffi.velox_app_ffi.FfiStation
import uniffi.velox_app_ffi.FfiTriggerMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject

enum class TriggerChoice {
    IMMEDIATE,
    MIDNIGHT_RELEASE,
}

enum class PaymentChoice {
    NOTIFY_ONLY,
    RESERVE_ONLY,
    AUTO_PAY,
}

data class TaskBuilderUiState(
    val step: Int = 0,
    val mode: TransportVertical = TransportVertical.RAIL,
    val originId: String = "1",
    val originLabel: String = "Aşgabat",
    val destinationId: String = "2",
    val destinationLabel: String = "Türkmenabat",
    val travelDateIso: String = LocalDate.now().plusDays(1).toString(),
    val serviceFilter: String = "",
    val passengers: List<PassengerDraft> = listOf(PassengerDraft(id = "p1")),
    val savedPassengers: List<PassengerDraft> = emptyList(),
    val contactPhone: String = "",
    val contactEmail: String = "",
    val railWagonTypes: Set<Long> = setOf(2L, 3L),
    val railBerthPref: FfiBerthPreference = FfiBerthPreference.ANY,
    val railSameCompartment: Boolean = true,
    val airCabinPriority: Set<FfiAirCabinClass> = setOf(FfiAirCabinClass.ECONOMY),
    val airDirectOnly: Boolean = true,
    val airRequireBaggage: Boolean = false,
    val airRefundableOnly: Boolean = false,
    val triggerChoice: TriggerChoice = TriggerChoice.IMMEDIATE,
    val pollIntervalSec: Long = 10L,
    val midnightWindowSec: Long = 120L,
    val paymentChoice: PaymentChoice = PaymentChoice.RESERVE_ONLY,
    val bank: VaultBankKind = VaultBankKind.ALTYN_ASYR,
    val savedCards: List<SavedCardProfile> = emptyList(),
    val selectedCardId: String = "",
    val dryRun: Boolean = false,
    val pickerTarget: String? = null,
    val saving: Boolean = false,
    val errorMessage: String? = null,
)

@HiltViewModel
class TaskBuilderViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val alarmScheduler: ExactTaskAlarmScheduler,
) : ViewModel() {

    private val stations: List<FfiStation> by lazy { repo.allStations() }
    private val airports: List<FfiAirport> by lazy { repo.allAirports() }

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<TaskBuilderUiState> = _uiState.asStateFlow()

    private fun initialState(): TaskBuilderUiState {
        val cards = vault.getCards()
        val savedP = vault.getSavedPassengers()
        val phone = vault.getRailPhone().ifBlank { vault.getAirPhone() }
        return TaskBuilderUiState(
            savedPassengers = savedP,
            passengers = if (savedP.isNotEmpty()) listOf(savedP.first()) else listOf(PassengerDraft(id = UUID.randomUUID().toString())),
            contactPhone = phone,
            contactEmail = vault.getContactEmail(),
            savedCards = cards,
            selectedCardId = cards.firstOrNull()?.id.orEmpty(),
        )
    }

    fun applyPrefill(prefill: SchedulePrefill) {
        _uiState.update {
            it.copy(
                step = 0,
                mode = prefill.mode,
                originId = prefill.originId,
                originLabel = prefill.originLabel,
                destinationId = prefill.destinationId,
                destinationLabel = prefill.destinationLabel,
                travelDateIso = prefill.travelDateIso.ifBlank { it.travelDateIso },
                serviceFilter = prefill.serviceNumber,
                errorMessage = null,
            )
        }
    }

    fun setStep(step: Int) {
        _uiState.update { it.copy(step = step.coerceIn(0, 3), errorMessage = null) }
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        if (mode == TransportVertical.AIR) {
            val asb = airports.firstOrNull { it.code == "ASB" } ?: airports.firstOrNull()
            val krw = airports.firstOrNull { it.code == "KRW" } ?: airports.lastOrNull()
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = asb?.code ?: "ASB",
                    originLabel = asb?.let { a -> airportName(a, repo.language.value) } ?: "Aşgabat (ASB)",
                    destinationId = krw?.code ?: "KRW",
                    destinationLabel = krw?.let { a -> airportName(a, repo.language.value) } ?: "Türkmenbaşy (KRW)",
                    contactPhone = vault.getAirPhone().ifBlank { it.contactPhone },
                    errorMessage = null,
                )
            }
        } else {
            val ash = stations.firstOrNull { it.id == 1uL }
            val turk = stations.firstOrNull { it.titleEn.contains("Turkmenabat", ignoreCase = true) }
            _uiState.update {
                it.copy(
                    mode = mode,
                    originId = ash?.id?.toString() ?: "1",
                    originLabel = ash?.let { s -> stationName(s, repo.language.value) } ?: "Aşgabat",
                    destinationId = turk?.id?.toString() ?: "2",
                    destinationLabel = turk?.let { s -> stationName(s, repo.language.value) } ?: "Türkmenabat",
                    contactPhone = vault.getRailPhone().ifBlank { it.contactPhone },
                    errorMessage = null,
                )
            }
        }
    }

    fun updateDate(iso: String) = _uiState.update { it.copy(travelDateIso = iso, errorMessage = null) }
    fun updateServiceFilter(v: String) = _uiState.update { it.copy(serviceFilter = v) }
    fun openPicker(target: String) = _uiState.update { it.copy(pickerTarget = target) }
    fun closePicker() = _uiState.update { it.copy(pickerTarget = null) }

    fun selectLocation(choice: LocationChoice) {
        val t = _uiState.value.pickerTarget ?: return
        _uiState.update {
            if (t == "origin") it.copy(originId = choice.id, originLabel = choice.title, pickerTarget = null)
            else it.copy(destinationId = choice.id, destinationLabel = choice.title, pickerTarget = null)
        }
    }

    fun getLocationChoices(): List<LocationChoice> {
        val lang = repo.language.value
        return if (_uiState.value.mode == TransportVertical.RAIL) {
            stations.map { LocationChoice(it.id.toString(), stationName(it, lang), it.titleEn) }
        } else {
            airports.map { LocationChoice(it.code, airportName(it, lang), it.cityEn) }
        }
    }

    fun updatePassenger(index: Int, transform: (PassengerDraft) -> PassengerDraft) {
        _uiState.update { st ->
            val updated = st.passengers.toMutableList()
            if (index in updated.indices) {
                val next = transform(updated[index])
                val autoChild = PassengerRules.isChildForMode(next.dobIso, st.mode)
                updated[index] = if (autoChild != null) {
                    next.copy(tariff = if (autoChild) "child" else "adult")
                } else {
                    next
                }
            }
            st.copy(passengers = updated, errorMessage = null)
        }
    }

    fun addPassengerFromTemplate(template: PassengerDraft) {
        _uiState.update { st ->
            if (st.passengers.size >= 5) return@update st
            val autoChild = PassengerRules.isChildForMode(template.dobIso, st.mode)
            val copy = template.copy(
                id = UUID.randomUUID().toString(),
                tariff = if (autoChild == true) "child" else "adult",
            )
            st.copy(passengers = st.passengers + copy)
        }
    }

    fun addBlankPassenger() {
        _uiState.update { st ->
            if (st.passengers.size >= 5) st else st.copy(passengers = st.passengers + PassengerDraft(id = UUID.randomUUID().toString()))
        }
    }

    fun removePassenger(index: Int) {
        _uiState.update { st ->
            if (st.passengers.size <= 1) st
            else st.copy(passengers = st.passengers.filterIndexed { i, _ -> i != index })
        }
    }

    fun toggleRailWagonType(code: Long) {
        _uiState.update { st ->
            val next = st.railWagonTypes.toMutableSet()
            if (!next.add(code) && next.size > 1) next.remove(code)
            st.copy(railWagonTypes = next)
        }
    }

    fun setBerthPref(pref: FfiBerthPreference) = _uiState.update { it.copy(railBerthPref = pref) }
    fun setSameCompartment(v: Boolean) = _uiState.update { it.copy(railSameCompartment = v) }

    fun toggleAirCabin(cabin: FfiAirCabinClass) {
        _uiState.update { st ->
            val next = st.airCabinPriority.toMutableSet()
            if (!next.add(cabin) && next.size > 1) next.remove(cabin)
            st.copy(airCabinPriority = next)
        }
    }

    fun setAirDirectOnly(v: Boolean) = _uiState.update { it.copy(airDirectOnly = v) }
    fun setAirBaggage(v: Boolean) = _uiState.update { it.copy(airRequireBaggage = v) }
    fun setAirRefundable(v: Boolean) = _uiState.update { it.copy(airRefundableOnly = v) }
    fun setTriggerChoice(c: TriggerChoice) = _uiState.update { it.copy(triggerChoice = c) }
    fun setPaymentChoice(c: PaymentChoice) = _uiState.update { it.copy(paymentChoice = c) }
    fun setBank(b: VaultBankKind) = _uiState.update { it.copy(bank = b) }
    fun setCardId(id: String) = _uiState.update { it.copy(selectedCardId = id) }
    fun setDryRun(v: Boolean) = _uiState.update { it.copy(dryRun = v) }
    fun setContactPhone(v: String) = _uiState.update { it.copy(contactPhone = v) }
    fun setContactEmail(v: String) = _uiState.update { it.copy(contactEmail = v) }

    fun midnightReleasePreview(): String? {
        val st = _uiState.value
        val ms = alarmScheduler.computeMidnightReleaseEpochMs(st.mode, st.travelDateIso, st.midnightWindowSec)
            ?: return null
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.of("Asia/Ashgabat"))
        return fmt.format(Instant.ofEpochMilli(ms))
    }

    fun submitTask(onCreated: () -> Unit) {
        val st = _uiState.value
        if (st.originId == st.destinationId) {
            _uiState.update { it.copy(errorMessage = "Origin and destination must differ") }
            return
        }
        val invalidPassenger = st.passengers.any {
            it.name.isBlank() || it.surname.isBlank() || it.dobIso.isBlank() || it.identityNumber.isBlank()
        }
        if (invalidPassenger) {
            _uiState.update { it.copy(step = 1, errorMessage = "Complete all required passenger fields") }
            return
        }
        if (st.paymentChoice == PaymentChoice.AUTO_PAY && st.selectedCardId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Select a card in Vault for AutoPay") }
            return
        }
        val phone = repo.normalizePhoneNumber(st.contactPhone).getOrElse {
            _uiState.update { s -> s.copy(errorMessage = "Valid +993 contact phone required") }
            return
        }
        vault.setContactEmail(st.contactEmail)

        val services = st.serviceFilter.split(",", " ").map { it.trim() }.filter { it.isNotEmpty() }
        val criteria = if (st.mode == TransportVertical.RAIL) {
            FfiBookingCriteria.Rail(
                FfiRailCriteria(
                    allowedTrainNumbers = services,
                    wagonTypePriority = st.railWagonTypes.toList(),
                    allowedWagonNumbers = emptyList(),
                    berthPreference = st.railBerthPref,
                    requireSameCompartment = st.railSameCompartment,
                    preferMiddleCompartments = true,
                    preferredBank = st.bank.toFfi(),
                ),
            )
        } else {
            FfiBookingCriteria.Air(
                FfiAirCriteria(
                    allowedFlightNumbers = services,
                    cabinPriority = st.airCabinPriority.toList(),
                    directOnly = st.airDirectOnly,
                    requireBaggage = st.airRequireBaggage,
                    refundableOnly = st.airRefundableOnly,
                    preferredBank = st.bank.toFfi(),
                ),
            )
        }

        val trigger = when (st.triggerChoice) {
            TriggerChoice.IMMEDIATE -> FfiTriggerMode.Immediate(st.pollIntervalSec.toULong())
            TriggerChoice.MIDNIGHT_RELEASE -> FfiTriggerMode.MidnightRelease(st.midnightWindowSec.toULong())
        }
        val selectedCard = st.savedCards.firstOrNull { it.id == st.selectedCardId }
        val effectiveBank = selectedCard?.bank ?: st.bank
        val paymentPolicy = when (st.paymentChoice) {
            PaymentChoice.NOTIFY_ONLY -> FfiPaymentPolicy.NotifyOnly
            PaymentChoice.RESERVE_ONLY -> FfiPaymentPolicy.ReserveOnly(effectiveBank.toFfi())
            PaymentChoice.AUTO_PAY -> FfiPaymentPolicy.AutoPay(st.selectedCardId, effectiveBank.toFfi())
        }

        val config = FfiSniperTaskConfig(
            mode = st.mode.toFfi(),
            origin = st.originId,
            destination = st.destinationId,
            travelDates = listOf(st.travelDateIso),
            returnDate = null,
            passengers = st.passengers.map { it.toFfi() },
            contact = FfiContactInfo(phoneDigits = phone, email = st.contactEmail.trim()),
            criteria = criteria,
            departureTimeMin = null,
            departureTimeMax = null,
            maxTotalDirham = null,
            trigger = trigger,
            paymentPolicy = paymentPolicy,
            locale = repo.language.value.toFfi(),
            dryRun = st.dryRun,
        )

        val taskName = "${if (st.mode == TransportVertical.RAIL) "Rail" else "Air"} · ${st.originLabel} → ${st.destinationLabel}"

        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null) }
            repo.createTask(taskName, config)
                .onSuccess { task ->
                    if (st.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE) {
                        val wakeupMs = alarmScheduler.computeMidnightReleaseEpochMs(
                            st.mode,
                            st.travelDateIso,
                            st.midnightWindowSec,
                        )
                        if (wakeupMs != null) {
                            alarmScheduler.scheduleExactWakeup(
                                taskId = task.id,
                                triggerAtMs = wakeupMs,
                                receiverClass = SniperTaskAlarmReceiver::class.java,
                                action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
                                extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                            )
                        }
                    } else {
                        SniperForegroundService.startTask(context, task.id)
                    }
                    _uiState.update { it.copy(saving = false) }
                    onCreated()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(saving = false, errorMessage = classifyFfiError(err).message)
                    }
                }
        }
    }

    private fun stationName(s: FfiStation, lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> s.titleTm.ifBlank { s.titleEn }
        AppLanguage.RU -> s.titleRu.ifBlank { s.titleEn }
        AppLanguage.EN -> s.titleEn.ifBlank { s.titleTm }
    }

    private fun airportName(a: FfiAirport, lang: AppLanguage): String = when (lang) {
        AppLanguage.TK -> "${a.cityTk.ifBlank { a.titleTk }} (${a.code})"
        AppLanguage.RU -> "${a.cityRu.ifBlank { a.titleRu }} (${a.code})"
        AppLanguage.EN -> "${a.cityEn.ifBlank { a.titleEn }} (${a.code})"
    }
}
