package tm.veloxpass.feature.sniper

import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PassengerGroupRecord
import tm.veloxpass.core.model.PassengerRules
import java.time.LocalDate
import java.util.UUID

internal object TaskBuilderPassengerManager {

    fun validateAndSanitizeForVault(passenger: PassengerDraft, today: LocalDate): PassengerDraft? {
        val needsPrefix = passenger.identityType != "birth_certificate"
        if (passenger.name.isBlank() ||
            passenger.surname.isBlank() ||
            passenger.identityNumber.isBlank() ||
            (needsPrefix && passenger.identityPrefix.isBlank()) ||
            !PassengerRules.isDobValid(passenger.dobIso, today)
        ) {
            return null
        }
        val normDob = PassengerRules.normalizeToIsoDate(passenger.dobIso) ?: passenger.dobIso
        return passenger.copy(
            id = passenger.id.ifBlank { UUID.randomUUID().toString() },
            name = passenger.name.trim(),
            surname = passenger.surname.trim(),
            dobIso = normDob,
            identityPrefix = if (needsPrefix) passenger.identityPrefix.trim() else "",
            identityNumber = passenger.identityNumber.trim(),
            passportExpiryIso = PassengerRules.normalizeToIsoDate(passenger.passportExpiryIso).orEmpty(),
        )
    }

    fun upsertPassengerList(
        existing: List<PassengerDraft>,
        clean: PassengerDraft,
    ): List<PassengerDraft> {
        val next = existing.toMutableList()
        val matchIdx = next.indexOfFirst {
            it.identityNumber.equals(clean.identityNumber, ignoreCase = true) &&
                it.name.equals(clean.name, ignoreCase = true)
        }
        if (matchIdx >= 0) {
            next[matchIdx] = clean.copy(id = next[matchIdx].id)
        } else {
            next.add(clean)
        }
        return next
    }

    fun mergeCloudPassengers(
        existing: List<PassengerDraft>,
        cloudList: List<PassengerDraft>,
    ): List<PassengerDraft> {
        val merged = existing.toMutableList()
        cloudList.forEach { cp ->
            val dup = merged.any {
                it.identityNumber.equals(cp.identityNumber, ignoreCase = true) &&
                    it.name.equals(cp.name, ignoreCase = true)
            }
            if (!dup) merged.add(cp)
        }
        return merged
    }

    fun prepareGroupSave(
        existing: List<PassengerDraft>,
        passengers: List<PassengerDraft>,
        groupName: String,
    ): Pair<List<PassengerDraft>, PassengerGroupRecord>? {
        val clean = groupName.trim()
        if (clean.isBlank()) return null
        val updated = existing.toMutableList()
        val ids = mutableListOf<String>()
        passengers.forEach { p ->
            if (p.name.isBlank() || p.identityNumber.isBlank()) return@forEach
            val normDob = PassengerRules.normalizeToIsoDate(p.dobIso) ?: p.dobIso
            val match = updated.firstOrNull { it.identityNumber.equals(p.identityNumber, ignoreCase = true) }
            val savedId = match?.id ?: p.id.ifBlank { UUID.randomUUID().toString() }
            if (match == null) updated.add(p.copy(id = savedId, dobIso = normDob))
            ids.add(savedId)
        }
        if (ids.isEmpty()) return null
        return updated to PassengerGroupRecord(UUID.randomUUID().toString(), clean, ids)
    }
}
