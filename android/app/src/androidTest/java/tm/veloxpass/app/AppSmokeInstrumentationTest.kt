package tm.veloxpass.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import tm.veloxpass.core.data.ExactTaskAlarmScheduler
import tm.veloxpass.core.model.AppFeatureConfig
import tm.veloxpass.feature.sniper.SniperForegroundService
import tm.veloxpass.feature.sniper.SniperTaskAlarmReceiver
import uniffi.velox_app_ffi.VeloxEngine
import uniffi.velox_app_ffi.getAllStations
import uniffi.velox_app_ffi.validateLuhnPan
import java.io.File

@RunWith(AndroidJUnit4::class)
class AppSmokeInstrumentationTest {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface SmokeFeatureEntryPoint {
        fun appFeatureConfig(): AppFeatureConfig
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun applicationAndNativeRustFfiInitializeCleanly() {
        assertTrue(context is VeloxApplication)
        assertEquals("tm.veloxpass.app", BuildConfig.APPLICATION_ID)
        val featureConfig = EntryPointAccessors
            .fromApplication(context, SmokeFeatureEntryPoint::class.java)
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
}
