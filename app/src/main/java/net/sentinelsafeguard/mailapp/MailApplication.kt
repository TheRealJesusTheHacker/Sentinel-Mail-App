package net.sentinelsafeguard.mailapp

import android.app.Application
import android.os.Build
import java.io.File
import net.sentinelsafeguard.mailapp.data.CrashCapture
import net.sentinelsafeguard.mailapp.data.CrashDeviceInfo
import net.sentinelsafeguard.mailapp.data.FileCrashReportStorage
import net.sentinelsafeguard.mailapp.notify.NewMailWorker
import net.sentinelsafeguard.mailapp.notify.Notifier

/** The process-wide crash capture, installed first in
 * [MailApplication.onCreate] — before the session, the stores,
 * or any UI exist — so the view-model holder can hand the same
 * instance to the view model's root scope. */
object AppCrashLog {
    lateinit var capture: CrashCapture
    val isInstalled: Boolean get() = ::capture.isInitialized
}

class MailApplication : Application() {
    override fun onCreate() {
        // Crash capture installs FIRST (the Hermes 1.0.6
        // discipline): a default uncaught-exception handler that
        // records, then chains — the process dies as it would
        // have, with evidence in Settings → Diagnostics. Nothing
        // is uploaded, ever.
        val capture = CrashCapture(
            storage = FileCrashReportStorage(
                File(filesDir, CrashCapture.REPORT_FILE_NAME),
            ),
            info = {
                CrashDeviceInfo(
                    deviceLabel = Build.MODEL ?: "unknown",
                    systemLabel = "Android ${Build.VERSION.RELEASE ?: "?"} (API ${Build.VERSION.SDK_INT})",
                    appVersionName = BuildConfig.VERSION_NAME,
                    appVersionCode = BuildConfig.VERSION_CODE.toLong(),
                )
            },
            log = { it.printStackTrace() },
        )
        AppCrashLog.capture = capture
        capture.installDefaultHandler()
        super.onCreate()
        Notifier.ensureChannel(this)
        // Keep the periodic check aligned with the saved setting
        // across restarts and updates.
        NewMailWorker.reschedule(this)
    }
}
