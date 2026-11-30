package tm.veloxpass.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import tm.veloxpass.core.security.RedactionHelper
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

@HiltAndroidApp
class VeloxApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()
        System.loadLibrary("velox_app_ffi")
        initRustlsPlatformVerifier(applicationContext)
    }

    private external fun initRustlsPlatformVerifier(context: Context)

    private fun installCrashHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val trace = RedactionHelper.redact("Thread: ${thread.name}\n$sw")
                Log.e("VeloxCrash", trace)
                val intent = Intent(this, CrashReportActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    putExtra(CrashReportActivity.EXTRA_TRACE, trace.take(12_000))
                }
                startActivity(intent)
                Thread.sleep(250L)
            }.onFailure {
                defaultHandler?.uncaughtException(thread, throwable)
            }
            android.os.Process.killProcess(android.os.Process.myPid())
            exitProcess(10)
        }
    }
}
