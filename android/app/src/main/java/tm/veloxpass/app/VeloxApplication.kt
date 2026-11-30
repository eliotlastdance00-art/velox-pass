package tm.veloxpass.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import tm.veloxpass.core.security.RedactionHelper
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

@HiltAndroidApp
class VeloxApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) {
            return
        }
        installCrashHandler()
        System.loadLibrary("velox_app_ffi")
        initRustlsPlatformVerifier(applicationContext)
    }

    private fun isCrashProcess(): Boolean {
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            runCatching {
                File("/proc/self/cmdline").readText().trim('\u0000')
            }.getOrDefault("")
        }
        return processName.endsWith(":crash")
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
