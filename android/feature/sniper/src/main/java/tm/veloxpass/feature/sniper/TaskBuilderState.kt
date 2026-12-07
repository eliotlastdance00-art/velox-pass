package tm.veloxpass.feature.sniper

import android.content.Context
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.model.AirCabinDomain
import tm.veloxpass.core.model.AirportItem
import tm.veloxpass.core.model.AppLanguage
import tm.veloxpass.core.model.BerthPreferenceDomain
import tm.veloxpass.core.model.CreateSniperTaskRequest
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.PassengerRules
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.RecentRouteRecord
import tm.veloxpass.core.model.SavedCardProfile
import tm.veloxpass.core.model.StationItem
import tm.veloxpass.core.model.TransportVertical
import tm.veloxpass.core.model.VaultBankKind
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class TriggerChoice {
    IMMEDIATE,
    SCHEDULED_AT,
    MIDNIGHT_RELEASE,
}

data class TaskBuilderUiState(
    val step: Int = 0,
    val mode: TransportVertical = TransportVertical.RAIL,
    val originId: String = "17",
    val originLabel: String = "Aşgabat",
    val destinationId: String = "4",
    val destinationLabel: String = "Türkmenbaşy",
    val recentRoutes: List<RecentRouteRecord> = emptyList(),
    val travelDateIso: String = LocalDate.now(ZoneId.of("Asia/Ashgabat")).plusDays(1).toString(),
    val extraDates: List<String> = emptyList(),
    val returnDateIso: String = "",
    val serviceFilter: String = "",
    val prefillDepartureTime: String = "",
    val passengers: List<PassengerDraft> = listOf(PassengerDraft(id = "p1")),
    val savedPassengers: List<PassengerDraft> = emptyList(),
    val passengerGroups: List<PassengerGroupRecord> = emptyList(),
    val syncingCloudPassengers: Boolean = false,
    val contactPhone: String = "",
    val contactEmail: String = "",
    // Ordered priority list — Railway wagon type IDs: 2=Kupe, 3=Plaskart, 4=SW, 5=VIP
    val railWagonTypes: List<Long> = listOf(2L, 3L),
    val allowedWagonNumbersText: String = "",
    val railBerthPref: BerthPreferenceDomain = BerthPreferenceDomain.LOWER_PREFERRED,
    val railSameCompartment: Boolean = true,
    val preferMiddleCompartments: Boolean = true,
    val extrasMinimal: Boolean = true,
    val departureTimeMin: String = "",
    val departureTimeMax: String = "",
    val maxTotalTmtText: String = "",
    val airCabinPriority: List<AirCabinDomain> = listOf(AirCabinDomain.ECONOMY),
    val airDirectOnly: Boolean = true,
    val airRequireBaggage: Boolean = false,
    val airRefundableOnly: Boolean = false,
    val triggerChoice: TriggerChoice = TriggerChoice.IMMEDIATE,
    val scheduledDateIso: String = LocalDate.now(ZoneId.of("Asia/Ashgabat")).toString(),
    val scheduledTimeHm: String = "23:55",
    val pollIntervalSec: Long = 10L,
    val midnightWindowSec: Long = 900L,
    val paymentChoice: PaymentPolicyKind = PaymentPolicyKind.RESERVE_ONLY,
    val bank: VaultBankKind = VaultBankKind.ALTYN_ASYR,
    val savedCards: List<SavedCardProfile> = emptyList(),
    val selectedCardId: String = "",
    val showAdvanced: Boolean = false,
    val dryRun: Boolean = false,
    val showWagonMap: Boolean = false,
    val pickerTarget: String? = null,
    val isInternationalAir: Boolean = false,
    val airResident: Boolean = true,
    val saving: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null,
)

internal object TaskBuilderHelper {
    val ASHGABAT_ZONE: ZoneId = ZoneId.of("Asia/Ashgabat")

    fun defaultRailRoute(stations: List<StationItem>, lang: AppLanguage): List<String> {
        val ash = stations.firstOrNull { it.id == 17L }
            ?: stations.firstOrNull { it.titleEn.contains("Ashgabat", ignoreCase = true) }
        val tmb = stations.firstOrNull { it.id == 4L }
            ?: stations.firstOrNull { it.titleEn.contains("Turkmenbashy", ignoreCase = true) }
        return listOf(
            ash?.id?.toString() ?: "17",
            ash?.localizedTitle(lang) ?: "Aşgabat",
            tmb?.id?.toString() ?: "4",
            tmb?.localizedTitle(lang) ?: "Türkmenbaşy",
        )
    }

    fun defaultAirRoute(airports: List<AirportItem>, lang: AppLanguage): List<String> {
        val asb = airports.firstOrNull { it.code == "ASB" } ?: airports.firstOrNull()
        val krw = airports.firstOrNull { it.code == "KRW" } ?: airports.lastOrNull()
        return listOf(
            asb?.code ?: "ASB",
            asb?.localizedLabel(lang) ?: "Aşgabat (ASB)",
            krw?.code ?: "KRW",
            krw?.localizedLabel(lang) ?: "Türkmenbaşy (KRW)",
        )
    }

    fun parseTmtToDirham(raw: String): Long? {
        val clean = raw.trim().replace(',', '.')
        if (clean.isEmpty()) return null
        val bd = runCatching { BigDecimal(clean) }.getOrNull() ?: return null
        if (bd <= BigDecimal.ZERO) return null
        return bd.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toLong()
    }

    fun validateRouteStep(
        st: TaskBuilderUiState,
        today: LocalDate = LocalDate.now(ASHGABAT_ZONE),
    ): String? = TaskBuilderValidators.validateRouteStep(st, today)

    fun validatePassengersStep(
        st: TaskBuilderUiState,
        phoneValid: Boolean,
        today: LocalDate = LocalDate.now(ASHGABAT_ZONE),
    ): String? = TaskBuilderValidators.validatePassengersStep(st, phoneValid, today)

    fun validateTriggerAndCriteriaStep(
        st: TaskBuilderUiState,
        nowInstant: Instant = Instant.now(),
    ): String? = TaskBuilderValidators.validateTriggerAndCriteriaStep(st, nowInstant)

    fun buildScheduledRfc3339(st: TaskBuilderUiState): String? {
        if (st.triggerChoice != TriggerChoice.SCHEDULED_AT) return null
        val iso = PassengerRules.normalizeToIsoDate(st.scheduledDateIso) ?: return null
        val d = PassengerRules.parseIsoDate(iso) ?: return null
        val hm = PassengerRules.normalizeTimeHm(st.scheduledTimeHm) ?: return null
        val parts = hm.split(':')
        val h = parts[0].toInt()
        val m = parts[1].toInt()
        return ZonedDateTime.of(d, LocalTime.of(h, m), ASHGABAT_ZONE).toInstant().toString()
    }

    internal fun latestTravelDate(st: TaskBuilderUiState, fallback: LocalDate): LocalDate {
        val returnIso = PassengerRules.normalizeToIsoDate(st.returnDateIso)
        val candidates = (normalizedTravelDates(st) + listOfNotNull(returnIso))
            .mapNotNull { PassengerRules.parseIsoDate(it) }
        return candidates.maxOrNull() ?: fallback
    }

    fun normalizedTravelDates(st: TaskBuilderUiState): List<String> {
        val primary = PassengerRules.normalizeToIsoDate(st.travelDateIso) ?: st.travelDateIso.trim()
        val extras = st.extraDates.mapNotNull { PassengerRules.normalizeToIsoDate(it) }
        return (listOf(primary) + extras).filter { it.isNotBlank() }.distinct().take(7)
    }

    fun buildRequest(
        st: TaskBuilderUiState,
        normalizedPhone: String,
        scheduledRfc: String?,
    ): CreateSniperTaskRequest {
        val services = st.serviceFilter.split(",", " ").map { it.trim() }.filter { it.isNotEmpty() }
        val allowedWagons = st.allowedWagonNumbersText.split(",", " ")
            .mapNotNull { it.trim().toIntOrNull() }
        val maxDirham = parseTmtToDirham(st.maxTotalTmtText)
        val selectedCard = st.savedCards.firstOrNull { it.id == st.selectedCardId }
        val dates = normalizedTravelDates(st)
        val normalizedReturn = PassengerRules.normalizeToIsoDate(st.returnDateIso)
        val normalizedPassengers = st.passengers.map { p ->
            val normDob = PassengerRules.normalizeToIsoDate(p.dobIso) ?: p.dobIso.trim()
            val normExp = PassengerRules.normalizeToIsoDate(p.passportExpiryIso).orEmpty()
            val prefix = if (p.identityType == "birth_certificate") "" else p.identityPrefix.trim()
            p.copy(
                name = p.name.trim(),
                surname = p.surname.trim(),
                dobIso = normDob,
                identityPrefix = prefix,
                identityNumber = p.identityNumber.trim(),
                passportExpiryIso = normExp,
                nationality = p.nationality.trim().uppercase().ifBlank { "TM" },
            )
        }

        val modeLabel = if (st.mode == TransportVertical.RAIL) "Rail" else "Air"
        return CreateSniperTaskRequest(
            name = "$modeLabel · ${st.originLabel} → ${st.destinationLabel}",
            mode = st.mode,
            originId = st.originId,
            destinationId = st.destinationId,
            travelDates = dates,
            returnDateIso = normalizedReturn,
            passengers = normalizedPassengers,
            contactPhoneDigits = normalizedPhone,
            contactEmail = st.contactEmail.trim(),
            allowedServiceNumbers = services,
            railWagonTypes = st.railWagonTypes,
            allowedWagonNumbers = allowedWagons,
            railBerthPref = st.railBerthPref,
            railSameCompartment = st.railSameCompartment,
            preferMiddleCompartments = st.preferMiddleCompartments,
            extrasMinimal = st.extrasMinimal,
            departureTimeMin = PassengerRules.normalizeTimeHm(st.departureTimeMin),
            departureTimeMax = PassengerRules.normalizeTimeHm(st.departureTimeMax),
            maxTotalDirham = maxDirham,
            airCabins = st.airCabinPriority,
            airDirectOnly = st.airDirectOnly,
            airRequireBaggage = st.airRequireBaggage,
            airRefundableOnly = st.airRefundableOnly,
            airResident = if (st.mode == TransportVertical.AIR && st.isInternationalAir) st.airResident else null,
            preferredBank = selectedCard?.bank ?: st.bank,
            isMidnightRelease = st.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE,
            scheduledRunAtRfc3339 = scheduledRfc,
            pollIntervalSec = st.pollIntervalSec.coerceIn(3L, 300L),
            midnightWindowSec = st.midnightWindowSec,
            paymentPolicyMode = st.paymentChoice,
            autoPayCardId = st.selectedCardId,
            dryRun = st.dryRun,
        )
    }
}

internal fun scheduleTaskAlarms(
    context: Context,
    alarmScheduler: ExactTaskAlarmScheduler,
    taskId: Long,
    st: TaskBuilderUiState,
    scheduledRfc: String?,
) {
    val travelDates = TaskBuilderHelper.normalizedTravelDates(st)
    when (st.triggerChoice) {
        TriggerChoice.MIDNIGHT_RELEASE -> scheduleMidnightAndPrewarmAlarms(alarmScheduler, taskId, st, travelDates)
        TriggerChoice.SCHEDULED_AT -> {
            scheduledRfc?.let { alarmScheduler.computeScheduledAtEpochMs(it) }?.let { wakeupMs ->
                alarmScheduler.scheduleExactWakeup(
                    taskId = taskId,
                    triggerAtMs = wakeupMs,
                    receiverClass = SniperTaskAlarmReceiver::class.java,
                    action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
                    extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                )
            }
        }
        TriggerChoice.IMMEDIATE -> SniperForegroundService.startTask(context, taskId)
    }
}

private fun scheduleMidnightAndPrewarmAlarms(
    alarmScheduler: ExactTaskAlarmScheduler,
    taskId: Long,
    st: TaskBuilderUiState,
    travelDates: List<String>,
) {
    alarmScheduler.computeMidnightReleaseEpochMs(
        mode = st.mode,
        travelDates = travelDates,
        prewarmLeadSeconds = ExactTaskAlarmScheduler.PREWARM_LEAD_SECONDS,
    )?.let { wakeupMs ->
        alarmScheduler.scheduleExactWakeup(
            taskId = taskId,
            triggerAtMs = wakeupMs,
            receiverClass = SniperTaskAlarmReceiver::class.java,
            action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
            extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
        )
    }
    alarmScheduler.computePreMidnightTimeEpochMs(st.mode, travelDates, 23, 30)?.let { healthMs ->
        alarmScheduler.scheduleExactWakeup(
            taskId = taskId,
            triggerAtMs = healthMs,
            receiverClass = SniperTaskAlarmReceiver::class.java,
            action = SniperTaskAlarmReceiver.ACTION_PRE_MIDNIGHT_HEALTH,
            extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
            requestCodeOffset = SniperTaskAlarmReceiver.HEALTH_OFFSET,
        )
    }
}
