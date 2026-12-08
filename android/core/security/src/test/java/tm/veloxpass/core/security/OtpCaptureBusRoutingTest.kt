package tm.veloxpass.core.security

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import tm.veloxpass.core.model.VaultBankKind

/**
 * OTP routing per task (#126). One SMS must resolve exactly one waiter.
 */
class OtpCaptureBusRoutingTest {

    private val bankMsg = "Altyn Asyr: *4321 kartynyzdan 120 TMT toleg ucin 3DS kod: 849201"

    @Before
    fun setUp() = OtpCaptureBus.resetForTest()

    @After
    fun tearDown() = OtpCaptureBus.resetForTest()

    @Test
    fun twoArmedWaitersRouteAnSmsToTheNamedTask() = runBlocking {
        val taskA = CompletableDeferred<String?>()
        val taskB = CompletableDeferred<String?>()
        val a = launch { taskA.complete(OtpCaptureBus.awaitBankOtp(501L, VaultBankKind.ALTYN_ASYR, 5_000)) }
        val b = launch { taskB.complete(OtpCaptureBus.awaitBankOtp(502L, VaultBankKind.ALTYN_ASYR, 5_000)) }
        awaitArmed(2)

        val routed = OtpCaptureBus.routeBankOtp("Halkbank", OtpCaptureBus.withTaskReference(bankMsg, 502L))

        assertEquals(502L, routed)
        assertEquals("849201", withTimeout(1_000) { taskB.await() })
        assertFalse("task A must stay pending", taskA.isCompleted)

        // A second SMS without a reference now belongs to the only armed waiter.
        assertEquals(501L, OtpCaptureBus.routeBankOtp("Halkbank", bankMsg))
        assertEquals("849201", withTimeout(1_000) { taskA.await() })

        a.join()
        b.join()
        assertTrue(OtpCaptureBus.armedTaskIds().isEmpty())
    }

    @Test
    fun singleWaiterBehaviourIsUnchanged() = runBlocking {
        val result = CompletableDeferred<String?>()
        val job = launch { result.complete(OtpCaptureBus.awaitBankOtp(77L, VaultBankKind.ALTYN_ASYR, 5_000)) }
        awaitArmed(1)

        OtpCaptureBus.onIncomingMessage("Halkbank", bankMsg)

        assertEquals("849201", withTimeout(1_000) { result.await() })
        job.join()
    }

    @Test
    fun aCodeForAnotherTaskNeverResolvesThisWaiter() = runBlocking {
        val pending = CompletableDeferred<String?>()
        val job = launch { pending.complete(OtpCaptureBus.awaitBankOtp(601L, VaultBankKind.ALTYN_ASYR, 5_000)) }
        awaitArmed(1)

        assertFalse("wrong task id must be refused", OtpCaptureBus.deliverForTest(602L, "849201"))
        assertFalse("empty code must be refused", OtpCaptureBus.deliverForTest(601L, ""))
        assertFalse("a pending waiter stays pending", pending.isCompleted)

        assertTrue(OtpCaptureBus.deliverForTest(601L, "849201"))
        assertEquals("849201", withTimeout(1_000) { pending.await() })
        job.join()
    }

    @Test
    fun withoutAnyWaiterNothingIsConsumed() {
        assertNull(OtpCaptureBus.routeBankOtp("Halkbank", bankMsg))
        assertFalse(OtpCaptureBus.submitManualOtpForTask(1L, "849201"))
    }

    @Test
    fun taskReferenceIsReadFromTheMessageOnce() {
        val tagged = OtpCaptureBus.withTaskReference(bankMsg, 502L)
        assertEquals("502", OtpCaptureBus.taskReferenceHint(tagged))
        assertEquals(tagged, OtpCaptureBus.withTaskReference(tagged, 502L))
        assertNull(OtpCaptureBus.taskReferenceHint(bankMsg))
        assertNotNull(OtpCaptureBus.extractBankOtp(VaultBankKind.ALTYN_ASYR, "Halkbank", tagged))
    }

    private suspend fun awaitArmed(expected: Int) {
        val deadline = System.currentTimeMillis() + 2_000
        while (OtpCaptureBus.armedTaskIds().size < expected && System.currentTimeMillis() < deadline) {
            kotlinx.coroutines.delay(10)
        }
        assertEquals(expected, OtpCaptureBus.armedTaskIds().size)
    }
}
