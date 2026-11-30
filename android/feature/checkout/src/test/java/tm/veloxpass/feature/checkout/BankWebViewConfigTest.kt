package tm.veloxpass.feature.checkout

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BankWebViewConfigTest {
    @Test
    fun detectsRailAirAndMpiSuccessUrls() {
        assertTrue(BankWebViewConfig.isPaymentSuccessUrl("https://railway.gov.tm/me/tickets"))
        assertTrue(BankWebViewConfig.isPaymentSuccessUrl("https://turkmenistanairlines.tm/order/success?id=42"))
        assertTrue(BankWebViewConfig.isPaymentSuccessUrl("https://turkmenistanairlines.tm/tickets"))
        assertTrue(
            BankWebViewConfig.isPaymentSuccessUrl(
                "https://mpi.gov.tm/payment/finish?orderId=abc",
            ),
        )
        assertTrue(
            BankWebViewConfig.isPaymentSuccessUrl("https://mpi.gov.tm/pay?result=success"),
        )
        assertFalse(
            BankWebViewConfig.isPaymentSuccessUrl(
                "https://mpi.gov.tm/payment/merchants/tm/pay.html?mdOrder=abc",
            ),
        )
        assertFalse(BankWebViewConfig.isPaymentSuccessUrl(null))
    }
}
