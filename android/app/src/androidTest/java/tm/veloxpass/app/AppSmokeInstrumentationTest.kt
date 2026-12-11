package tm.veloxpass.app

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import tm.veloxpass.core.data.CaptchaDatasetStore
import tm.veloxpass.core.data.CaptchaSolveStrictness
import tm.veloxpass.core.data.DynamicCaptchaBridge
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.data.TmCaptchaAutoSolver
import tm.veloxpass.feature.sniper.SniperForegroundService
import tm.veloxpass.feature.sniper.SniperTaskAlarmReceiver
import uniffi.velox_app_ffi.FfiCaptchaChallenge
import uniffi.velox_app_ffi.FfiCaptchaKind
import uniffi.velox_app_ffi.FfiException
import uniffi.velox_app_ffi.FfiLocale
import uniffi.velox_app_ffi.VeloxEngine
import uniffi.velox_app_ffi.getAllStations
import uniffi.velox_app_ffi.validateLuhnPan
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(AndroidJUnit4::class)
class AppSmokeInstrumentationTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun loadFixturePixels(name: String): Triple<IntArray, Int, Int> {
        val stream = checkNotNull(javaClass.classLoader?.getResourceAsStream(name)) {
            "Missing androidTest resource: $name"
        }
        val bytes = stream.use { it.readBytes() }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val w = buf.short.toInt() and 0xFFFF
        val h = buf.short.toInt() and 0xFFFF
        val pixels = IntArray(w * h) { buf.int }
        return Triple(pixels, w, h)
    }

    private fun encodePng(pixels: IntArray, w: Int, h: Int): ByteArray {
        val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        return try {
            ByteArrayOutputStream().use { out ->
                assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            }
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun applicationAndNativeRustFfiInitializeCleanly() {
        assertTrue(context is VeloxApplication)
        assertEquals("tm.veloxpass.app", BuildConfig.APPLICATION_ID)
        val featureConfig = EntryPointAccessors
            .fromApplication(context, VeloxAppModule.AppFeatureEntryPoint::class.java)
            .appFeatureConfig()
        assertEquals(BuildConfig.LICENSE_GATE_ENABLED, featureConfig.licenseGateEnabled)

        val stations = getAllStations()
        assertEquals(142, stations.size)
        assertTrue(validateLuhnPan("4111111111111111"))
        assertFalse(validateLuhnPan("4111111111111112"))

        val smokeDb = File(context.cacheDir, "smoke_velox_engine.db")
        smokeDb.delete()
        val engine = VeloxEngine(
            dbPath = smokeDb.absolutePath,
            fieldKey = null,
            railwayBaseUrl = null,
            aviationBaseUrl = null,
        )
        try {
            val tasks = runBlocking { engine.listTasks() }
            assertTrue(tasks.isEmpty())
            val secrets = engine.exportSessionSecrets()
            assertTrue(secrets.railCookiesJson == null)
        } finally {
            engine.close()
            smokeDb.delete()
        }
    }

    @Test
    fun alarmSchedulerAndSniperServiceIntentsWorkOnAndroidRuntime() {
        val scheduler = ExactTaskAlarmScheduler(context)
        val futureMs = System.currentTimeMillis() + 3_600_000L
        scheduler.scheduleExactWakeup(
            taskId = 9001L,
            triggerAtMs = futureMs,
            receiverClass = SniperTaskAlarmReceiver::class.java,
            action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
            extraTaskIdKey = SniperForegroundService.EXTRA_TASK_ID,
        )
        scheduler.cancelWakeup(
            taskId = 9001L,
            receiverClass = SniperTaskAlarmReceiver::class.java,
            action = SniperTaskAlarmReceiver.ACTION_MIDNIGHT_WAKEUP,
        )

        SniperForegroundService.stopTask(context, 9001L)
    }

    @Test
    fun crnnCaptchaAutoSolverDecodesPngsAndRejectsBadFramesOnAndroidRuntime() {
        assertTrue("Expected tm_captcha_crnn.bin to load on Android runtime", TmCaptchaAutoSolver.isCrnnReady(context))
        val fixtures = listOf(
            "tm_sample_44694.argb" to "44694",
            "tm_sample_29477.argb" to "29477",
            "tm_sample_38008.argb" to "38008",
        )
        for ((name, expected) in fixtures) {
            val (pixels, w, h) = loadFixturePixels(name)
            val png = encodePng(pixels, w, h)
            for (strictness in CaptchaSolveStrictness.entries) {
                assertEquals(
                    "Android CRNN solver failed on $name ($strictness)",
                    expected,
                    TmCaptchaAutoSolver.solve(context, png, strictness),
                )
            }
        }

        val blankPng = encodePng(IntArray(120 * 36) { 0xFFFFFFFF.toInt() }, 120, 36)
        assertNull(TmCaptchaAutoSolver.solve(context, blankPng, CaptchaSolveStrictness.STANDARD))

        val (pixels44694, w, h) = loadFixturePixels("tm_sample_44694.argb")
        val obscured = pixels44694.copyOf()
        for (y in 6 until 30) {
            for (x in 48 until 72) {
                obscured[y * w + x] = 0xFF000000.toInt()
            }
        }
        val obscuredPng = encodePng(obscured, w, h)
        assertNull(TmCaptchaAutoSolver.solve(context, obscuredPng, CaptchaSolveStrictness.STANDARD))
        assertNull(TmCaptchaAutoSolver.solve(context, obscuredPng, CaptchaSolveStrictness.STRICT))
    }

    @Test
    fun dynamicCaptchaBridgeEnforcesBackgroundSafetyAndInteractivePermitOnEmulator() {
        val bridge = DynamicCaptchaBridge(context, CaptchaDatasetStore(context))
        val (pixels44694, w, h) = loadFixturePixels("tm_sample_44694.argb")
        val cleanPng = encodePng(pixels44694, w, h)
        val obscured = pixels44694.copyOf()
        for (y in 6 until 30) {
            for (x in 48 until 72) {
                obscured[y * w + x] = 0xFF000000.toInt()
            }
        }
        val obscuredPng = encodePng(obscured, w, h)

        val autoSolved = bridge.solveCaptcha(
            FfiCaptchaChallenge(
                kind = FfiCaptchaKind.BOOKING,
                key = "k-clean",
                imagePngBytes = cleanPng,
                attempt = 0u,
            ),
            FfiLocale.EN,
        )
        assertEquals("44694", autoSolved)
        assertNull(bridge.activePrompt.value)

        // Background sniper task (no interactive permit) must NEVER open manual UI on low-confidence image.
        try {
            bridge.solveCaptcha(
                FfiCaptchaChallenge(
                    kind = FfiCaptchaKind.BOOKING,
                    key = "k-bg-obscured",
                    imagePngBytes = obscuredPng,
                    attempt = 2u,
                ),
                FfiLocale.EN,
            )
            fail("Expected FfiException.InvalidCaptcha in background mode")
        } catch (_: FfiException.InvalidCaptcha) {
            assertNull(bridge.activePrompt.value)
        }

        // Interactive session at attempt 0 rejects locally so Rust fetches a clean image first.
        verifyInteractiveCaptchaFlow(bridge, obscuredPng)
    }

    private fun verifyInteractiveCaptchaFlow(bridge: DynamicCaptchaBridge, obscuredPng: ByteArray) = runBlocking {
        bridge.withInteractivePermit {
            val att0Failed = runCatching {
                bridge.solveCaptcha(
                    FfiCaptchaChallenge(
                        kind = FfiCaptchaKind.BOOKING,
                        key = "k-int-att0",
                        imagePngBytes = obscuredPng,
                        attempt = 0u,
                    ),
                    FfiLocale.EN,
                )
            }.exceptionOrNull()
            assertTrue(att0Failed is FfiException.InvalidCaptcha)
            assertNull(bridge.activePrompt.value)

            val manualJob = async(kotlinx.coroutines.Dispatchers.IO) {
                bridge.solveCaptcha(
                    FfiCaptchaChallenge(
                        kind = FfiCaptchaKind.BOOKING,
                        key = "k-int-att2",
                        imagePngBytes = obscuredPng,
                        attempt = 2u,
                    ),
                    FfiLocale.EN,
                )
            }
            val waiter = launch { submitWhenPromptAppears(bridge, "44694") }
            assertEquals("44694", manualJob.await())
            waiter.join()
            assertNull(bridge.activePrompt.value)
        }
    }

    private suspend fun submitWhenPromptAppears(bridge: DynamicCaptchaBridge, code: String) {
        withTimeout(5_000L) {
            while (bridge.activePrompt.value == null) {
                delay(20)
            }
        }
        assertNotNull(bridge.activePrompt.value)
        bridge.submitSolution(code)
    }
}
