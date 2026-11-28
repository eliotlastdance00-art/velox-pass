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
import tm.veloxpass.core.designsystem.errorToken
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppErrorCode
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
import java.time.ZonedDateTime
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

    private fun normalizePassengerTariff(p: PassengerDraft, mode: TransportVertical): PassengerDraft {
        val autoChild = PassengerRules.isChildForMode(p.dobIso, mode)
        return if (autoChild != null) {
            p.copy(tariff = if (autoChild) "child" else "adult")
        } else {
            p
        }
    }

    private fun initialState(): TaskBuilderUiState {
        val cards = vault.getCards()
        val savedP = vault.getSavedPassengers()
        val groups = vault.getPassengerGroups()
        val phone = vault.getRailPhone().ifBlank { vault.getAirPhone() }
        val rail = TaskBuilderHelper.defaultRailRoute(stations, repo.language.value)
        val initialPassengers = if (savedP.isNotEmpty()) {
            listOf(normalizePassengerTariff(savedP.first(), TransportVertical.RAIL))
        } else {
            listOf(PassengerDraft(id = UUID.randomUUID().toString()))
        }
        return TaskBuilderUiState(
            originId = rail[0],
            originLabel = rail[1],
            destinationId = rail[2],
            destinationLabel = rail[3],
            recentRoutes = vault.getRecentRoutes(),
            savedPassengers = savedP,
            passengerGroups = groups,
            passengers = initialPassengers,
            contactPhone = phone,
            contactEmail = vault.getContactEmail(),
            savedCards = cards,
            selectedCardId = cards.firstOrNull()?.id.orEmpty(),
        )
    }

    fun applyPrefill(prefill: SchedulePrefill) {
        _uiState.update { st ->
            val modePhone = if (prefill.mode == TransportVertical.AIR) {
                vault.getAirPhone().ifBlank { st.contactPhone }
            } else {
                vault.getRailPhone().ifBlank { st.contactPhone }
            }
            val nextPassengers = if (prefill.passengers.isNotEmpty()) {
                prefill.passengers.map { normalizePassengerTariff(it, prefill.mode) }
            } else {
                st.passengers.map { normalizePassengerTariff(it, prefill.mode) }
            }
            val parsedSched = prefill.scheduledRunAtRfc3339?.let { rfc ->
                runCatching {
                    Instant.parse(rfc.trim()).atZone(TaskBuilderHelper.ASHGABAT_ZONE)
                }.getOrNull()
            }
            val triggerChoice = when {
                prefill.isMidnightRelease -> TriggerChoice.MIDNIGHT_RELEASE
                parsedSched != null -> TriggerChoice.SCHEDULED_AT
                else -> if (prefill.isClone) TriggerChoice.IMMEDIATE else st.triggerChoice
            }
            val budgetText = prefill.maxTotalDirham?.takeIf { it > 0L }?.let { dirham ->
                if (dirham % 100L == 0L) (dirham / 100L).toString()
                else "${dirham / 100L}.${(dirham % 100L).toString().padStart(2, '0')}"
            } ?: if (prefill.isClone) "" else st.maxTotalTmtText

            st.copy(
                step = 0,
                mode = prefill.mode,
                originId = prefill.originId.ifBlank { st.originId },
                originLabel = prefill.originLabel.ifBlank { st.originLabel },
                destinationId = prefill.destinationId.ifBlank { st.destinationId },
                destinationLabel = prefill.destinationLabel.ifBlank { st.destinationLabel },
                travelDateIso = prefill.travelDateIso.ifBlank { st.travelDateIso },
                extraDates = if (prefill.isClone) prefill.extraDates else emptyList(),
                returnDateIso = prefill.returnDateIso.ifBlank { if (prefill.isClone) "" else st.returnDateIso },
                serviceFilter = prefill.serviceNumber,
                prefillDepartureTime = prefill.departureTime.trim(),
                passengers = nextPassengers,
                contactPhone = prefill.contactPhone.ifBlank { modePhone },
                contactEmail = prefill.contactEmail.ifBlank { st.contactEmail },
                railWagonTypes = prefill.railWagonTypes.ifEmpty { st.railWagonTypes },
                allowedWagonNumbersText = if (prefill.allowedWagonNumbers.isNotEmpty()) {
                    prefill.allowedWagonNumbers.joinToString(", ")
                } else if (prefill.isClone) {
                    ""
                } else {
                    st.allowedWagonNumbersText
                },
                railBerthPref = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) prefill.railBerthPref else st.railBerthPref,
                railSameCompartment = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) prefill.railSameCompartment else st.railSameCompartment,
                preferMiddleCompartments = if (prefill.isClone || prefill.railWagonTypes.isNotEmpty()) prefill.preferMiddleCompartments else st.preferMiddleCompartments,
                extrasMinimal = if (prefill.isClone) prefill.extrasMinimal else st.extrasMinimal,
                airCabinPriority = prefill.airCabins.ifEmpty { st.airCabinPriority },
                airDirectOnly = if (prefill.isClone) prefill.airDirectOnly else st.airDirectOnly,
                airRequireBaggage = if (prefill.isClone) prefill.airRequireBaggage else st.airRequireBaggage,
                airRefundableOnly = if (prefill.isClone) prefill.airRefundableOnly else st.airRefundableOnly,
                departureTimeMin = if (prefill.isClone) prefill.departureTimeMin else st.departureTimeMin,
                departureTimeMax = if (prefill.isClone) prefill.departureTimeMax else st.departureTimeMax,
                maxTotalTmtText = budgetText,
                bank = if (prefill.isClone || prefill.autoPayCardId.isNotBlank()) prefill.preferredBank else st.bank,
                triggerChoice = triggerChoice,
                scheduledDateIso = parsedSched?.toLocalDate()?.toString() ?: st.scheduledDateIso,
                scheduledTimeHm = parsedSched?.format(DateTimeFormatter.ofPattern("HH:mm")) ?: st.scheduledTimeHm,
                pollIntervalSec = if (prefill.isClone) prefill.pollIntervalSec.coerceIn(3L, 300L) else st.pollIntervalSec,
                midnightWindowSec = if (prefill.isClone) prefill.midnightWindowSec else st.midnightWindowSec,
                paymentChoice = if (prefill.isClone || prefill.autoPayCardId.isNotBlank()) prefill.paymentPolicyMode else st.paymentChoice,
                selectedCardId = prefill.autoPayCardId.ifBlank { st.selectedCardId },
                dryRun = if (prefill.isClone) prefill.dryRun else st.dryRun,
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
        val err = TaskBuilderHelper.validateRouteStep(_uiState.value, todayAshgabat()) ?: return true
        _uiState.update { it.copy(errorMessage = err) }
        return false
    }

    private fun validateStep1(): Boolean {
        val st = _uiState.value
        val err = TaskBuilderHelper.validatePassengersStep(
            st = st,
            phoneValid = repo.normalizePhoneNumber(st.contactPhone).isSuccess,
            today = todayAshgabat(),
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
        _uiState.update { st ->
            st.copy(
                mode = mode,
                originId = route[0],
                originLabel = route[1],
                destinationId = route[2],
                destinationLabel = route[3],
                passengers = st.passengers.map { normalizePassengerTariff(it, mode) },
                contactPhone = phone.ifBlank { st.contactPhone },
                errorMessage = null,
            )
        }
    }

    fun applyRecentRoute(route: RecentRouteRecord) {
        _uiState.update { st ->
            st.copy(
                mode = route.mode,
                originId = route.originId,
                originLabel = route.originLabel,
                destinationId = route.destinationId,
                destinationLabel = route.destinationLabel,
                passengers = st.passengers.map { normalizePassengerTariff(it, route.mode) },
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

    fun updateDate(iso: String) {
        _uiState.update { st ->
            st.copy(
                travelDateIso = iso,
                extraDates = st.extraDates.filter { it != iso },
                errorMessage = null,
            )
        }
    }

    fun toggleExtraDate(iso: String) {
        _uiState.update { st ->
            if (iso == st.travelDateIso) return@update st
            val next = if (st.extraDates.contains(iso)) st.extraDates - iso
            else if (st.extraDates.size < 6) st.extraDates + iso else st.extraDates
            st.copy(extraDates = next)
        }
    }

    fun updateReturnDate(iso: String) = _uiState.update { it.copy(returnDateIso = iso, errorMessage = null) }
    fun updateServiceFilter(v: String) = _uiState.update { it.copy(serviceFilter = v) }
    fun openPicker(target: String) = _uiState.update { it.copy(pickerTarget = target) }
    fun closePicker() = _uiState.update { it.copy(pickerTarget = null) }

    fun selectLocation(choice: LocationChoice) {
        val t = _uiState.value.pickerTarget ?: return
        _uiState.update {
            if (t == "origin") it.copy(originId = choice.id, originLabel = choice.title, pickerTarget = null, errorMessage = null)
            else it.copy(destinationId = choice.id, destinationLabel = choice.title, pickerTarget = null, errorMessage = null)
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
                updated[index] = normalizePassengerTariff(next, st.mode)
            }
            st.copy(passengers = updated, errorMessage = null)
        }
    }

    fun addPassengerFromTemplate(template: PassengerDraft) {
        _uiState.update { st ->
            if (st.passengers.size >= 5) return@update st
            val copy = normalizePassengerTariff(
                template.copy(id = UUID.randomUUID().toString()),
                st.mode,
            )
            st.copy(passengers = st.passengers + copy, errorMessage = null)
        }
    }

    fun savePassengerToVault(index: Int): Boolean {
        val st = _uiState.value
        val p = st.passengers.getOrNull(index) ?: return false
        val needsPrefix = p.identityType != "birth_certificate"
        if (p.name.isBlank() || p.surname.isBlank() || p.identityNumber.isBlank() ||
            (needsPrefix && p.identityPrefix.isBlank()) ||
            !PassengerRules.isDobValid(p.dobIso, todayAshgabat())
        ) {
            _uiState.update { it.copy(errorMessage = errorToken(AppErrorCode.PASSENGER_INCOMPLETE)) }
            return false
        }
        val normDob = PassengerRules.normalizeToIsoDate(p.dobIso) ?: p.dobIso
        val clean = p.copy(
            id = p.id.ifBlank { UUID.randomUUID().toString() },
            name = p.name.trim(),
            surname = p.surname.trim(),
            dobIso = normDob,
            identityPrefix = if (needsPrefix) p.identityPrefix.trim() else "",
            identityNumber = p.identityNumber.trim(),
            passportExpiryIso = PassengerRules.normalizeToIsoDate(p.passportExpiryIso).orEmpty(),
        )
        val existing = vault.getSavedPassengers().toMutableList()
        val matchIdx = existing.indexOfFirst {
            it.identityNumber.equals(clean.identityNumber, ignoreCase = true) &&
                it.name.equals(clean.name, ignoreCase = true)
        }
        if (matchIdx >= 0) existing[matchIdx] = clean.copy(id = existing[matchIdx].id)
        else existing.add(clean)
        vault.savePassengers(existing)
        _uiState.update { it.copy(savedPassengers = existing, errorMessage = null) }
        return true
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
            val normDob = PassengerRules.normalizeToIsoDate(p.dobIso) ?: p.dobIso
            val match = existing.firstOrNull { it.identityNumber.equals(p.identityNumber, ignoreCase = true) }
            val savedId = match?.id ?: p.id.ifBlank { UUID.randomUUID().toString() }
            if (match == null) existing.add(p.copy(id = savedId, dobIso = normDob))
            ids.add(savedId)
        }
        if (ids.isEmpty()) return
        vault.savePassengers(existing)
        vault.upsertPassengerGroup(PassengerGroupRecord(UUID.randomUUID().toString(), clean, ids))
        _uiState.update { it.copy(savedPassengers = existing, passengerGroups = vault.getPassengerGroups()) }
    }

    fun applyPassengerGroup(group: PassengerGroupRecord) {
        val byId = _uiState.value.savedPassengers.associateBy { it.id }
        val mode = _uiState.value.mode
        val loaded = group.passengerIds.mapNotNull { byId[it] }
            .take(5)
            .map { normalizePassengerTariff(it, mode) }
        if (loaded.isNotEmpty()) _uiState.update { it.copy(passengers = loaded, errorMessage = null) }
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
            val next = st.railWagonTypes.toMutableList()
            if (next.contains(code)) {
                if (next.size > 1) next.remove(code)
            } else {
                next.add(code)
            }
            st.copy(railWagonTypes = next)
        }
    }

    fun updateAllowedWagons(v: String) = _uiState.update { it.copy(allowedWagonNumbersText = v) }
    fun setBerthPref(pref: BerthPreferenceDomain) = _uiState.update { it.copy(railBerthPref = pref) }
    fun setSameCompartment(v: Boolean) = _uiState.update { it.copy(railSameCompartment = v) }
    fun setPreferMiddle(v: Boolean) = _uiState.update { it.copy(preferMiddleCompartments = v) }
    fun setExtrasMinimal(v: Boolean) = _uiState.update { it.copy(extrasMinimal = v) }
    fun updateTimeMin(v: String) = _uiState.update { it.copy(departureTimeMin = v, errorMessage = null) }
    fun updateTimeMax(v: String) = _uiState.update { it.copy(departureTimeMax = v, errorMessage = null) }
    fun updateMaxBudgetTmt(v: String) {
        val filtered = buildString {
            var seenDot = false
            for (ch in v.replace(',', '.')) {
                if (ch.isDigit()) append(ch)
                else if (ch == '.' && !seenDot) {
                    seenDot = true
                    append(ch)
                }
            }
        }
        _uiState.update { it.copy(maxTotalTmtText = filtered, errorMessage = null) }
    }

    fun updatePollIntervalSec(raw: String) {
        val digits = raw.filter(Char::isDigit)
        val sec = digits.toLongOrNull()?.coerceIn(3L, 300L) ?: 10L
        _uiState.update { it.copy(pollIntervalSec = sec) }
    }

    fun setMidnightWindowSec(sec: Long) = _uiState.update { it.copy(midnightWindowSec = sec) }

    fun toggleAirCabin(cabin: AirCabinDomain) {
        _uiState.update { st ->
            val next = st.airCabinPriority.toMutableList()
            if (next.contains(cabin)) {
                if (next.size > 1) next.remove(cabin)
            } else {
                next.add(cabin)
            }
            st.copy(airCabinPriority = next)
        }
    }

    fun setAirDirectOnly(v: Boolean) = _uiState.update { it.copy(airDirectOnly = v) }
    fun setAirBaggage(v: Boolean) = _uiState.update { it.copy(airRequireBaggage = v) }
    fun setAirRefundable(v: Boolean) = _uiState.update { it.copy(airRefundableOnly = v) }
    fun setTriggerChoice(c: TriggerChoice) = _uiState.update { it.copy(triggerChoice = c, errorMessage = null) }
    fun updateScheduledDate(v: String) = _uiState.update { it.copy(scheduledDateIso = v, errorMessage = null) }
    fun updateScheduledTime(v: String) = _uiState.update { it.copy(scheduledTimeHm = v, errorMessage = null) }
    fun setPaymentChoice(c: PaymentPolicyKind) = _uiState.update { it.copy(paymentChoice = c, errorMessage = null) }
    fun setBank(b: VaultBankKind) = _uiState.update { it.copy(bank = b) }
    fun setCardId(id: String) = _uiState.update { it.copy(selectedCardId = id, errorMessage = null) }
    fun setDryRun(v: Boolean) = _uiState.update { it.copy(dryRun = v) }
    fun setContactPhone(v: String) = _uiState.update { it.copy(contactPhone = v, errorMessage = null) }
    fun setContactEmail(v: String) = _uiState.update { it.copy(contactEmail = v) }

    fun midnightReleasePreview(): String? {
        val st = _uiState.value
        val dates = TaskBuilderHelper.normalizedTravelDates(st)
        val ms = alarmScheduler.computeMidnightReleaseEpochMs(
            mode = st.mode,
            travelDates = dates,
            prewarmLeadSeconds = ExactTaskAlarmScheduler.PREWARM_LEAD_SECONDS,
        ) ?: return null
        val fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(TaskBuilderHelper.ASHGABAT_ZONE)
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
        val step2Err = TaskBuilderHelper.validateTriggerAndCriteriaStep(st)
        if (step2Err != null) {
            _uiState.update { it.copy(errorMessage = step2Err) }
            return
        }
        val scheduledRfc = TaskBuilderHelper.buildScheduledRfc3339(st)
        val phone = repo.normalizePhoneNumber(st.contactPhone).getOrElse {
            _uiState.update { s -> s.copy(step = 1, errorMessage = errorToken(AppErrorCode.CONTACT_PHONE_INVALID)) }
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
