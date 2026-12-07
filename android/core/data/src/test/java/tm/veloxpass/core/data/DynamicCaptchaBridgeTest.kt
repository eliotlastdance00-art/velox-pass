package tm.veloxpass.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.velox_app_ffi.FfiCaptchaKind

class DynamicCaptchaBridgeTest {

    @Test
    fun backgroundSearchNeverEscalatesToManualPrompt() {
        for (attempt in 0..5) {
            assertFalse(
                CaptchaFallbackPolicy.shouldEscalateToManual(
                    autoSolveEnabled = true,
                    kind = FfiCaptchaKind.SEARCH,
                    attempt = attempt,
                    interactivePermitDepth = 0,
                ),
            )
            assertFalse(
                CaptchaFallbackPolicy.shouldEscalateToManual(
                    autoSolveEnabled = false,
                    kind = FfiCaptchaKind.SEARCH,
                    attempt = attempt,
                    interactivePermitDepth = 0,
                ),
            )
        }
    }

    @Test
    fun backgroundBookingNeverEscalatesToManualPromptSoSniperCannotCancel() {
        for (attempt in 0..5) {
            assertFalse(
                CaptchaFallbackPolicy.shouldEscalateToManual(
                    autoSolveEnabled = true,
                    kind = FfiCaptchaKind.BOOKING,
                    attempt = attempt,
                    interactivePermitDepth = 0,
                ),
            )
            assertFalse(
                CaptchaFallbackPolicy.shouldEscalateToManual(
                    autoSolveEnabled = false,
                    kind = FfiCaptchaKind.BOOKING,
                    attempt = attempt,
                    interactivePermitDepth = 0,
                ),
            )
        }
    }

    @Test
    fun interactiveSearchAutoRetriesBeforeManualFallback() {
        assertFalse(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.SEARCH,
                attempt = 0,
                interactivePermitDepth = 1,
            ),
        )
        assertFalse(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.SEARCH,
                attempt = 1,
                interactivePermitDepth = 1,
            ),
        )
        assertTrue(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.SEARCH,
                attempt = 2,
                interactivePermitDepth = 1,
            ),
        )
    }

    @Test
    fun interactiveBookingUsesAutoRetriesBeforeManualFallbackAndRespectsAutoToggle() {
        assertFalse(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.BOOKING,
                attempt = 0,
                interactivePermitDepth = 1,
            ),
        )
        assertFalse(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.BOOKING,
                attempt = 1,
                interactivePermitDepth = 1,
            ),
        )
        assertTrue(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = true,
                kind = FfiCaptchaKind.BOOKING,
                attempt = 2,
                interactivePermitDepth = 1,
            ),
        )
        assertTrue(
            CaptchaFallbackPolicy.shouldEscalateToManual(
                autoSolveEnabled = false,
                kind = FfiCaptchaKind.BOOKING,
                attempt = 0,
                interactivePermitDepth = 1,
            ),
        )
    }

    @Test
    fun strictnessPromotesBookingAndSearchRetriesToStrict() {
        assertEquals(
            CaptchaSolveStrictness.STANDARD,
            CaptchaFallbackPolicy.strictnessFor(FfiCaptchaKind.SEARCH, attempt = 0),
        )
        assertEquals(
            CaptchaSolveStrictness.STRICT,
            CaptchaFallbackPolicy.strictnessFor(FfiCaptchaKind.SEARCH, attempt = 1),
        )
        assertEquals(
            CaptchaSolveStrictness.STRICT,
            CaptchaFallbackPolicy.strictnessFor(FfiCaptchaKind.BOOKING, attempt = 0),
        )
        assertEquals(
            CaptchaSolveStrictness.STRICT,
            CaptchaFallbackPolicy.strictnessFor(FfiCaptchaKind.BOOKING, attempt = 2),
        )
    }
}
