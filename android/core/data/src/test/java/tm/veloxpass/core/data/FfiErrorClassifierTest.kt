package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tm.veloxpass.core.model.AppErrorCode
import tm.veloxpass.core.model.VaultBankKind
import uniffi.velox_app_ffi.FfiBankKind
import uniffi.velox_app_ffi.FfiException

class FfiErrorClassifierTest {
    @Test
    fun classifiesTechnicalNetworkErrorsAsOfflineTokenWithoutRawLeaks() {
        val err = RuntimeException("error sending request for url (https://railway.gov.tm/api): dns error")
        val info = classifyFfiError(err)

        assertEquals(AppErrorCode.OFFLINE, info.code)
        assertEquals("@err:OFFLINE", info.message)
        assertFalse(info.message.contains("http"))
        assertFalse(info.message.contains("dns"))
    }

    @Test
    fun classifiesFfiExceptionVariantsIntoSanitizedTokens() {
        val rateLimited = classifyFfiError(FfiException.RateLimited(25uL, "Too many requests"))
        assertEquals(AppErrorCode.RATE_LIMITED, rateLimited.code)
        assertEquals(25L, rateLimited.rateLimitSeconds)
        assertEquals("@err:RATE_LIMITED:25", rateLimited.message)

        val sessionExpired = classifyFfiError(FfiException.SessionExpired("raw 401 token expired"))
        assertEquals(AppErrorCode.SESSION_EXPIRED, sessionExpired.code)
        assertTrue(sessionExpired.isAuthRequired)
        assertEquals("@err:SESSION_EXPIRED", sessionExpired.message)

        val paymentErr = classifyFfiError(FfiException.PaymentException("internal gateway trace"))
        assertEquals(AppErrorCode.PAYMENT_FAILED, paymentErr.code)
        assertEquals("@err:PAYMENT_FAILED", paymentErr.message)

        val protocolErr = classifyFfiError(FfiException.Protocol("unexpected HTML 502 Bad Gateway"))
        assertEquals(AppErrorCode.SERVICE_UNAVAILABLE, protocolErr.code)
        assertEquals("@err:SERVICE_UNAVAILABLE", protocolErr.message)
        assertFalse(protocolErr.message.contains("502"))

        val midnightErr = classifyFfiError(FfiException.MidnightWindowExpired("window elapsed"))
        assertEquals(AppErrorCode.MIDNIGHT_WINDOW_EXPIRED, midnightErr.code)
        assertEquals("@err:MIDNIGHT_WINDOW_EXPIRED", midnightErr.message)
    }

    @Test
    fun mapsInvalidFormSubreasonsWithoutExposingBackendWording() {
        val sameRoute = classifyFfiError(FfiException.InvalidForm("origin and destination must differ"))
        assertEquals(AppErrorCode.ROUTE_SAME, sameRoute.code)
        assertEquals("@err:ROUTE_SAME", sameRoute.message)

        val badPax = classifyFfiError(FfiException.InvalidForm("passenger document invalid"))
        assertEquals(AppErrorCode.PASSENGER_INCOMPLETE, badPax.code)
        assertEquals("@err:PASSENGER_INCOMPLETE", badPax.message)
    }

    @Test
    fun mapsVisaAndOtherCardsToAltynAsyrFfiGateway() {
        assertEquals(FfiBankKind.ALTYN_ASYR, VaultBankKind.VISA.toFfi())
        assertEquals(FfiBankKind.ALTYN_ASYR, VaultBankKind.OTHER.toFfi())
        assertEquals(FfiBankKind.SENAGAT_BANK, VaultBankKind.SENAGAT_BANK.toFfi())
    }
}
