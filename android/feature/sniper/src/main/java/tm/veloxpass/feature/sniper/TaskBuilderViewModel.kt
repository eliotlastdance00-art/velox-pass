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
import tm.veloxpass.core.designsystem.LocationChoice
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import tm.veloxpass.core.model.WagonLayoutDomain
import tm.veloxpass.core.security.SecureVault
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject

@HiltViewModel
class TaskBuilderViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: VeloxRepository,
    private val vault: SecureVault,
    private val alarmScheduler: ExactTaskAlarmScheduler,
) : ViewModel() {

    private val stations: List<StationItem> by lazy { repo.allStations() }
    private val airports: List<AirportItem> by lazy { repo.allAirports() }

    private val _uiState = MutableStateFlow(initialState())
    val uiState: StateFlow<TaskBuilderUiState> = _uiState.asStateFlow()
    val language: StateFlow<AppLanguage> = repo.language

    fun currentServerNowMs(): Long = repo.estimatedServerNowMs()

    private fun initialState(): TaskBuilderUiState {
        val cards = vault.getCards()
        val savedP = vault.getSavedPassengers()
        val groups = vault.getPassengerGroups()
        val phone = vault.getRailPhone().ifBlank { vault.getAirPhone() }
        val rail = TaskBuilderHelper.defaultRailRoute(stations, repo.language.value)
        return TaskBuilderUiState(
            originId = rail[0],
            originLabel = rail[1],
            destinationId = rail[2],
            destinationLabel = rail[3],
            recentRoutes = vault.getRecentRoutes(),
            savedPassengers = savedP,
            passengerGroups = groups,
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
                originId = prefill.originId.ifBlank { it.originId },
                originLabel = prefill.originLabel.ifBlank { it.originLabel },
                destinationId = prefill.destinationId.ifBlank { it.destinationId },
                destinationLabel = prefill.destinationLabel.ifBlank { it.destinationLabel },
                travelDateIso = prefill.travelDateIso.ifBlank { it.travelDateIso },
                serviceFilter = prefill.serviceNumber,
                errorMessage = null,
            )
        }
    }

    fun todayAshgabat(): LocalDate = LocalDate.now(TaskBuilderHelper.ASHGABAT_ZONE)
    fun loadWagonLayout(code: String): WagonLayoutDomain? = repo.getWagonLayoutByCode(code)
    fun setShowWagonMap(show: Boolean) = _uiState.update { it.copy(showWagonMap = show) }
    fun toggleShowAdvanced() = _uiState.update { it.copy(showAdvanced = !it.showAdvanced) }

    fun setStep(step: Int) {
        val target = step.coerceIn(0, 2)
        val cur = _uiState.value.step
        if (target <= cur) {
            _uiState.update { it.copy(step = target, errorMessage = null) }
            return
        }
        if (cur == 0 && !validateStep0()) return
        if (target == 2 && !validateStep1()) return
        _uiState.update { it.copy(step = target, errorMessage = null) }
    }

    private fun validateStep0(): Boolean {
        val err = TaskBuilderHelper.validateRouteStep(_uiState.value) ?: return true
        _uiState.update { it.copy(errorMessage = err) }
        return false
    }

    private fun validateStep1(): Boolean {
        val st = _uiState.value
        val err = TaskBuilderHelper.validatePassengersStep(
            st,
            repo.normalizePhoneNumber(st.contactPhone).isSuccess,
        ) ?: return true
        _uiState.update { it.copy(errorMessage = err) }
        return false
    }

    fun selectMode(mode: TransportVertical) {
        if (_uiState.value.mode == mode) return
        val lang = repo.language.value
        val route = if (mode == TransportVertical.AIR) {
            TaskBuilderHelper.defaultAirRoute(airports, lang)
        } else {
            TaskBuilderHelper.defaultRailRoute(stations, lang)
        }
        val phone = if (mode == TransportVertical.AIR) vault.getAirPhone() else vault.getRailPhone()
        _uiState.update {
            it.copy(
                mode = mode,
                originId = route[0],
                originLabel = route[1],
                destinationId = route[2],
                destinationLabel = route[3],
                contactPhone = phone.ifBlank { it.contactPhone },
                errorMessage = null,
            )
        }
    }

    fun applyRecentRoute(route: RecentRouteRecord) {
        _uiState.update {
            it.copy(
                mode = route.mode,
                originId = route.originId,
                originLabel = route.originLabel,
                destinationId = route.destinationId,
                destinationLabel = route.destinationLabel,
                errorMessage = null,
            )
        }
    }

    fun swapLocations() {
        _uiState.update {
            it.copy(
                originId = it.destinationId,
                originLabel = it.destinationLabel,
                destinationId = it.originId,
                destinationLabel = it.originLabel,
                errorMessage = null,
            )
        }
    }

    fun updateDate(iso: String) = _uiState.update { it.copy(travelDateIso = iso, errorMessage = null) }
    fun toggleExtraDate(iso: String) {
        _uiState.update { st ->
            if (iso == st.travelDateIso) return@update st
            val next = if (st.extraDates.contains(iso)) st.extraDates - iso
            else if (st.extraDates.size < 6) st.extraDates + iso else st.extraDates
            st.copy(extraDates = next)
        }
    }
    fun updateReturnDate(iso: String) = _uiState.update { it.copy(returnDateIso = iso) }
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
            stations.map { LocationChoice(it.id.toString(), it.localizedTitle(lang), it.titleEn) }
        } else {
            airports.map { LocationChoice(it.code, it.localizedLabel(lang), it.cityEn) }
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

    fun syncCloudPassengers() {
        viewModelScope.launch {
            _uiState.update { it.copy(syncingCloudPassengers = true, errorMessage = null) }
            repo.listRailSavedPassengers()
                .onSuccess { cloudList ->
                    val existing = vault.getSavedPassengers().toMutableList()
                    cloudList.forEach { cp ->
                        val dup = existing.any {
                            it.identityNumber.equals(cp.identityNumber, ignoreCase = true) &&
                                it.name.equals(cp.name, ignoreCase = true)
                        }
                        if (!dup) existing.add(cp)
                    }
                    vault.savePassengers(existing)
                    _uiState.update { it.copy(syncingCloudPassengers = false, savedPassengers = existing) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(syncingCloudPassengers = false, errorMessage = classifyFfiError(err).message)
                    }
                }
        }
    }

    fun saveCurrentAsGroup(groupName: String) {
        val clean = groupName.trim()
        if (clean.isBlank()) return
        val st = _uiState.value
        val existing = vault.getSavedPassengers().toMutableList()
        val ids = mutableListOf<String>()
        st.passengers.forEach { p ->
            if (p.name.isBlank() || p.identityNumber.isBlank()) return@forEach
            val match = existing.firstOrNull { it.identityNumber.equals(p.identityNumber, ignoreCase = true) }
            val savedId = match?.id ?: p.id.ifBlank { UUID.randomUUID().toString() }
            if (match == null) existing.add(p.copy(id = savedId))
            ids.add(savedId)
        }
        if (ids.isEmpty()) return
        vault.savePassengers(existing)
        vault.upsertPassengerGroup(PassengerGroupRecord(UUID.randomUUID().toString(), clean, ids))
        _uiState.update { it.copy(savedPassengers = existing, passengerGroups = vault.getPassengerGroups()) }
    }

    fun applyPassengerGroup(group: PassengerGroupRecord) {
        val byId = _uiState.value.savedPassengers.associateBy { it.id }
        val loaded = group.passengerIds.mapNotNull { byId[it] }.take(5)
        if (loaded.isNotEmpty()) _uiState.update { it.copy(passengers = loaded) }
    }

    fun deletePassengerGroup(groupId: String) {
        vault.deletePassengerGroup(groupId)
        _uiState.update { it.copy(passengerGroups = vault.getPassengerGroups()) }
    }

    fun addBlankPassenger() {
        _uiState.update { st ->
            if (st.passengers.size >= 5) st else st.copy(passengers = st.passengers + PassengerDraft(id = UUID.randomUUID().toString()))
        }
    }

    fun removePassenger(index: Int) {
        _uiState.update { st ->
            if (st.passengers.size <= 1) st else st.copy(passengers = st.passengers.filterIndexed { i, _ -> i != index })
        }
    }

    fun toggleRailWagonType(code: Long) {
        _uiState.update { st ->
            val next = st.railWagonTypes.toMutableSet()
            if (!next.add(code) && next.size > 1) next.remove(code)
            st.copy(railWagonTypes = next)
        }
    }

    fun updateAllowedWagons(v: String) = _uiState.update { it.copy(allowedWagonNumbersText = v) }
    fun setBerthPref(pref: BerthPreferenceDomain) = _uiState.update { it.copy(railBerthPref = pref) }
    fun setSameCompartment(v: Boolean) = _uiState.update { it.copy(railSameCompartment = v) }
    fun setPreferMiddle(v: Boolean) = _uiState.update { it.copy(preferMiddleCompartments = v) }
    fun updateTimeMin(v: String) = _uiState.update { it.copy(departureTimeMin = v) }
    fun updateTimeMax(v: String) = _uiState.update { it.copy(departureTimeMax = v) }
    fun updateMaxBudgetTmt(v: String) = _uiState.update { it.copy(maxTotalTmtText = v.filter(Char::isDigit)) }
    fun updatePollIntervalSec(raw: String) {
        val sec = raw.filter(Char::isDigit).toLongOrNull()?.coerceIn(3L, 300L) ?: 10L
        _uiState.update { it.copy(pollIntervalSec = sec) }
    }
    fun setMidnightWindowSec(sec: Long) = _uiState.update { it.copy(midnightWindowSec = sec) }

    fun toggleAirCabin(cabin: AirCabinDomain) {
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
    fun updateScheduledDate(v: String) = _uiState.update { it.copy(scheduledDateIso = v) }
    fun updateScheduledTime(v: String) = _uiState.update { it.copy(scheduledTimeHm = v) }
    fun setPaymentChoice(c: PaymentPolicyKind) = _uiState.update { it.copy(paymentChoice = c) }
    fun setBank(b: VaultBankKind) = _uiState.update { it.copy(bank = b) }
    fun setCardId(id: String) = _uiState.update { it.copy(selectedCardId = id) }
    fun setDryRun(v: Boolean) = _uiState.update { it.copy(dryRun = v) }
    fun setContactPhone(v: String) = _uiState.update { it.copy(contactPhone = v, errorMessage = null) }
    fun setContactEmail(v: String) = _uiState.update { it.copy(contactEmail = v) }

    fun midnightReleasePreview(): String? {
        val st = _uiState.value
        val ms = alarmScheduler.computeMidnightReleaseEpochMs(st.mode, st.travelDateIso, st.midnightWindowSec)
            ?: return null
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(TaskBuilderHelper.ASHGABAT_ZONE)
        return fmt.format(Instant.ofEpochMilli(ms))
    }

    fun submitTask(onCreated: () -> Unit) {
        if (!validateStep0()) {
            _uiState.update { it.copy(step = 0) }
            return
        }
        if (!validateStep1()) {
            _uiState.update { it.copy(step = 1) }
            return
        }
        val st = _uiState.value
        val scheduledRfc = TaskBuilderHelper.buildScheduledRfc3339(st)
        if (st.triggerChoice == TriggerChoice.SCHEDULED_AT && scheduledRfc == null) {
            _uiState.update { it.copy(errorMessage = "Valid YYYY-MM-DD and HH:MM schedule required") }
            return
        }
        if (st.paymentChoice == PaymentPolicyKind.AUTO_PAY && st.selectedCardId.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Select a card in Vault for AutoPay") }
            return
        }
        val phone = repo.normalizePhoneNumber(st.contactPhone).getOrElse {
            _uiState.update { s -> s.copy(step = 1, errorMessage = "Valid +993 contact phone required") }
            return
        }
        vault.setContactEmail(st.contactEmail)
        vault.pushRecentRoute(RecentRouteRecord(st.mode, st.originId, st.originLabel, st.destinationId, st.destinationLabel))

        val request = TaskBuilderHelper.buildRequest(st, phone, scheduledRfc)
        viewModelScope.launch {
            _uiState.update { it.copy(saving = true, errorMessage = null) }
            repo.createTask(request)
                .onSuccess { task ->
                    TaskBuilderHelper.scheduleAlarms(context, alarmScheduler, task.id, st, scheduledRfc)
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
}
