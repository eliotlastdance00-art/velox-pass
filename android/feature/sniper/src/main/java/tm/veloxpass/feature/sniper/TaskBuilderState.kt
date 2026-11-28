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
    val passengers: List<PassengerDraft> = listOf(PassengerDraft(id = "p1")),
    val savedPassengers: List<PassengerDraft> = emptyList(),
    val passengerGroups: List<PassengerGroupRecord> = emptyList(),
    val syncingCloudPassengers: Boolean = false,
    val contactPhone: String = "",
    val contactEmail: String = "",
    // Railway wagon type IDs: 2=Kupe, 3=Plaskart, 4=SW, 5=VIP
    val railWagonTypes: Set<Long> = setOf(2L, 3L),
    val allowedWagonNumbersText: String = "",
    val railBerthPref: BerthPreferenceDomain = BerthPreferenceDomain.LOWER_PREFERRED,
    val railSameCompartment: Boolean = true,
    val preferMiddleCompartments: Boolean = true,
    val departureTimeMin: String = "",
    val departureTimeMax: String = "",
    val maxTotalTmtText: String = "",
    val airCabinPriority: Set<AirCabinDomain> = setOf(AirCabinDomain.ECONOMY),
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
    val saving: Boolean = false,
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

    fun validateRouteStep(st: TaskBuilderUiState): String? {
        if (st.originId == st.destinationId) return "Origin and destination must differ"
        if (PassengerRules.parseIsoDate(st.travelDateIso) == null) return "Valid YYYY-MM-DD travel date required"
        return null
    }

    fun validatePassengersStep(
        st: TaskBuilderUiState,
        phoneValid: Boolean,
    ): String? {
        val invalidPassenger = st.passengers.any {
            it.name.isBlank() || it.surname.isBlank() ||
                PassengerRules.parseIsoDate(it.dobIso) == null || it.identityNumber.isBlank()
        }
        if (invalidPassenger) return "Complete all required passenger fields"
        if (!phoneValid) return "Valid +993 contact phone required"
        return null
    }

    fun buildScheduledRfc3339(st: TaskBuilderUiState): String? {
        if (st.triggerChoice != TriggerChoice.SCHEDULED_AT) return null
        val d = PassengerRules.parseIsoDate(st.scheduledDateIso) ?: return null
        val parts = st.scheduledTimeHm.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        return ZonedDateTime.of(d, LocalTime.of(h, m), ASHGABAT_ZONE).toInstant().toString()
    }

    fun buildRequest(
        st: TaskBuilderUiState,
        normalizedPhone: String,
        scheduledRfc: String?,
    ): CreateSniperTaskRequest {
        val services = st.serviceFilter.split(",", " ").map { it.trim() }.filter { it.isNotEmpty() }
        val allowedWagons = st.allowedWagonNumbersText.split(",", " ")
            .mapNotNull { it.trim().toIntOrNull() }
        val maxDirham = st.maxTotalTmtText.toLongOrNull()?.takeIf { it > 0L }?.let { it * 100L }
        val selectedCard = st.savedCards.firstOrNull { it.id == st.selectedCardId }
        val dates = (listOf(st.travelDateIso.trim()) + st.extraDates).distinct().take(7)

        return CreateSniperTaskRequest(
            name = "${if (st.mode == TransportVertical.RAIL) "Rail" else "Air"} · ${st.originLabel} → ${st.destinationLabel}",
            mode = st.mode,
            originId = st.originId,
            destinationId = st.destinationId,
            travelDates = dates,
            returnDateIso = st.returnDateIso.trim().takeIf { PassengerRules.parseIsoDate(it) != null },
            passengers = st.passengers,
            contactPhoneDigits = normalizedPhone,
            contactEmail = st.contactEmail.trim(),
            allowedServiceNumbers = services,
            railWagonTypes = st.railWagonTypes.toList(),
            allowedWagonNumbers = allowedWagons,
            railBerthPref = st.railBerthPref,
            railSameCompartment = st.railSameCompartment,
            preferMiddleCompartments = st.preferMiddleCompartments,
            departureTimeMin = st.departureTimeMin.trim().takeIf { it.contains(":") },
            departureTimeMax = st.departureTimeMax.trim().takeIf { it.contains(":") },
            maxTotalDirham = maxDirham,
            airCabins = st.airCabinPriority.toList(),
            airDirectOnly = st.airDirectOnly,
            airRequireBaggage = st.airRequireBaggage,
            airRefundableOnly = st.airRefundableOnly,
            preferredBank = selectedCard?.bank ?: st.bank,
            isMidnightRelease = st.triggerChoice == TriggerChoice.MIDNIGHT_RELEASE,
            scheduledRunAtRfc3339 = scheduledRfc,
            pollIntervalSec = st.pollIntervalSec,
            midnightWindowSec = st.midnightWindowSec,
            paymentPolicyMode = st.paymentChoice,
            autoPayCardId = st.selectedCardId,
            dryRun = st.dryRun,
        )
    }

    fun scheduleAlarms(
        context: Context,
        alarmScheduler: ExactTaskAlarmScheduler,
        taskId: Long,
        st: TaskBuilderUiState,
        scheduledRfc: String?,
    ) {
        when (st.triggerChoice) {
            TriggerChoice.MIDNIGHT_RELEASE -> {
                alarmScheduler.computeMidnightReleaseEpochMs(st.mode, st.travelDateIso, st.midnightWindowSec)
                    ?.let { wakeupMs ->
                        alarmScheduler.scheduleExactWakeup(
                            taskId = taskId,
                            triggerAtMs = wakeupMs,
                            receiverClass = SniperTaskAlarmReceiver::class.java,
                            action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
                            extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
                        )
                    }
                alarmScheduler.computePreMidnightTimeEpochMs(st.mode, st.travelDateIso, 23, 30)
                    ?.let { healthMs ->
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
}
