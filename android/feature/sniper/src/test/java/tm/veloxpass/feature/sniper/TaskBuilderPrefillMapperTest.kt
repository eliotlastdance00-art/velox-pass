package tm.veloxpass.feature.sniper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.PassengerDraft
import tm.veloxpass.core.model.PaymentPolicyKind
import tm.veloxpass.core.model.SchedulePrefill
import tm.veloxpass.core.model.TransportVertical
import java.time.LocalDate

class TaskBuilderPrefillMapperTest {

    @Test
    fun applyPrefillMapsCloneMidnightBudgetAndPhoneFallback() {
        val base = TaskBuilderUiState(
            contactPhone = "",
            maxTotalTmtText = "500",
        )
        val prefill = SchedulePrefill(
            mode = TransportVertical.RAIL,
            originId = "17",
            originLabel = "Aşgabat",
            destinationId = "4",
            destinationLabel = "Türkmenbaşy",
            travelDateIso = "2026-12-01",
            serviceNumber = "601",
            isMidnightRelease = true,
            maxTotalDirham = 12550L,
            allowedWagonNumbers = listOf(3, 5),
            paymentPolicyMode = PaymentPolicyKind.AUTO_PAY,
            autoPayCardId = "card-1",
            isClone = true,
        )

        val mapped = TaskBuilderPrefillMapper.applyPrefill(
            st = base,
            prefill = prefill,
            railPhone = "+99361000001",
            airPhone = "+99362000002",
        )

        assertEquals(TriggerChoice.MIDNIGHT_RELEASE, mapped.triggerChoice)
        assertEquals("125.50", mapped.maxTotalTmtText)
        assertEquals("3, 5", mapped.allowedWagonNumbersText)
        assertEquals("+99361000001", mapped.contactPhone)
        assertEquals(PaymentPolicyKind.AUTO_PAY, mapped.paymentChoice)
        assertEquals("card-1", mapped.selectedCardId)
    }

    @Test
    fun passengerManagerDeduplicatesCloudSyncAndPreparesGroup() {
        val existing = listOf(
            PassengerDraft(
                id = "local-1",
                name = "Aman",
                surname = "Myradow",
                dobIso = "1992-05-15",
                identityPrefix = "I-AS",
                identityNumber = "123456",
            ),
        )
        val cloud = listOf(
            PassengerDraft(
                id = "cloud-dup",
                name = "aman",
                surname = "Myradow",
                dobIso = "1992-05-15",
                identityPrefix = "I-AS",
                identityNumber = "123456",
            ),
            PassengerDraft(
                id = "cloud-2",
                name = "Selbi",
                surname = "Myradowa",
                dobIso = "2018-03-10",
                identityType = "birth_certificate",
                identityNumber = "998877",
            ),
        )

        val merged = TaskBuilderPassengerManager.mergeCloudPassengers(existing, cloud)
        assertEquals(2, merged.size)

        val sanitized = TaskBuilderPassengerManager.validateAndSanitizeForVault(
            merged[1],
            LocalDate.of(2026, 11, 23),
        )
        assertNotNull(sanitized)
        assertFalse(sanitized!!.name.isBlank())

        val groupSave = TaskBuilderPassengerManager.prepareGroupSave(existing, merged, "Family")
        assertNotNull(groupSave)
        assertEquals(2, groupSave!!.first.size)
        assertTrue(groupSave.second.passengerIds.size == 2)
    }
}
