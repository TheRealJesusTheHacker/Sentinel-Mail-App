package net.sentinelsafeguard.mailapp.data

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import kotlinx.coroutines.CoroutineExceptionHandler

/**
 * On-device crash capture (1.3.0 / desktop 1.1.0) — the Hermes
 * 1.0.6 dual-layer pattern, carried to Mail on both platforms:
 *
 * - A default uncaught-exception handler, installed before
 *   anything else can fail (Android: `MailApplication.onCreate`;
 *   desktop: `main`), writes a report and then chains to the
 *   previous handler, so the process dies exactly as it would
 *   have — with evidence.
 * - A [CoroutineExceptionHandler] on the view model's root scope
 *   routes coroutine failures into the same report writer.
 * - The stored report surfaces in Settings → Diagnostics, where
 *   the user can read it, share/save it, or clear it. Sharing is
 *   user-mediated only: nothing is uploaded, sent, or fetched,
 *   ever. Stated rule (Hermes'): sharing clears the report once
 *   the share/save hand-off fires; dismissing keeps it.
 *
 * A report carries the stack trace and device/app metadata only —
 * never passwords, tokens, message content, or any account data;
 * this class never sees them. Every operation is best-effort and
 * never throws: the capture machinery must not become a crash
 * source itself.
 *
 * Pure JVM (the desktop module compiles this same file): the
 * platform facts arrive through [CrashDeviceInfo], the storage
 * through the [CrashReportStorage] seam.
 */

/** Device/app facts stamped into every report. [systemLabel] is
 *  the platform line ("Android 15 (API 35)" / "Windows 11
 *  (amd64)"); [deviceLabel] names the hardware where the
 *  platform offers one, else the OS family. */
data class CrashDeviceInfo(
    val deviceLabel: String,
    val systemLabel: String,
    val appVersionName: String,
    val appVersionCode: Long,
)

/** Where the single stored report lives. One slot: the latest
 *  crash is the diagnostic that matters. */
interface CrashReportStorage {
    fun write(text: String)
    fun read(): String?
    fun clear()
}

/** In-memory storage — the JVM tests' seam, and a safe stand-in
 *  wherever a file makes no sense. */
class MemoryCrashReportStorage : CrashReportStorage {
    @Volatile private var text: String? = null
    override fun write(text: String) {
        this.text = text
    }
    override fun read(): String? = text
    override fun clear() {
        text = null
    }
}

/** The report as a plain file in app-private storage (Android:
 *  filesDir; desktop: the per-user config dir). */
class FileCrashReportStorage(private val file: File) : CrashReportStorage {
    override fun write(text: String) {
        file.parentFile?.mkdirs()
        file.writeText(text)
    }
    override fun read(): String? = if (file.isFile) file.readText() else null
    override fun clear() {
        file.delete()
    }
}

class CrashCapture(
    private val storage: CrashReportStorage,
    private val info: () -> CrashDeviceInfo,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val log: (Throwable) -> Unit = {},
) {

    /** Format + store a report for [error]. Never throws. */
    fun record(error: Throwable, threadName: String, origin: String) {
        try {
            log(error)
        } catch (_: Throwable) {
            // The log seam is diagnostic garnish; it must not be
            // able to take the writer down with it.
        }
        try {
            storage.write(formatReport(error, threadName, origin, info(), nowMillis()))
        } catch (_: Throwable) {
            // Best-effort by design: a device that cannot persist
            // the report still dies (or carries on) exactly as it
            // would have without capture installed.
        }
    }

    /**
     * Install the default uncaught-exception handler: record the
     * crash, then chain to the previously installed handler so the
     * process dies normally. Returns the installed handler.
     */
    fun installDefaultHandler(): Thread.UncaughtExceptionHandler {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        lateinit var handler: Thread.UncaughtExceptionHandler
        handler = Thread.UncaughtExceptionHandler { thread, error ->
            record(error, thread.name, ORIGIN_UNCAUGHT)
            if (previous != null && previous !== handler) {
                previous.uncaughtException(thread, error)
            }
        }
        Thread.setDefaultUncaughtExceptionHandler(handler)
        return handler
    }

    /**
     * The handler for a root scope: a failure the scope would
     * otherwise have delivered to the default handler (process
     * death, no evidence) is written to the report store instead —
     * the report IS the record of the failure.
     */
    fun coroutineExceptionHandler(): CoroutineExceptionHandler =
        CoroutineExceptionHandler { _, error ->
            record(error, Thread.currentThread().name, ORIGIN_COROUTINE)
        }

    /** The stored report, if one is waiting. */
    fun pendingReport(): String? = try {
        storage.read()?.takeIf { it.isNotBlank() }
    } catch (_: Throwable) {
        null
    }

    /** Stated rule: once the share/save hand-off has fired, the
     *  report has been handed over — clear it. */
    fun onShared() {
        try {
            storage.clear()
        } catch (_: Throwable) {
            // Nothing sensible to do about a failed clear; the
            // worst case is the report still showing next launch.
        }
    }

    /** The user cleared the report from Diagnostics. */
    fun clear() {
        try {
            storage.clear()
        } catch (_: Throwable) {
            // Same shrug as onShared.
        }
    }

    companion object {
        const val REPORT_FILE_NAME = "last-crash-report.txt"
        const val ORIGIN_UNCAUGHT = "uncaught exception"
        const val ORIGIN_COROUTINE = "coroutine exception"

        /** The report text. Pure: stack trace + metadata, nothing
         *  else — in particular no passwords, tokens, or message
         *  data, which this class never sees. */
        fun formatReport(
            error: Throwable,
            threadName: String,
            origin: String,
            info: CrashDeviceInfo,
            timestampMillis: Long,
        ): String {
            val trace = StringWriter()
            error.printStackTrace(PrintWriter(trace))
            return buildString {
                appendLine("Sentinel Mail crash report")
                appendLine("App: Sentinel Mail ${info.appVersionName} (versionCode ${info.appVersionCode})")
                appendLine("Device: ${info.deviceLabel}")
                appendLine("System: ${info.systemLabel}")
                appendLine("Time: ${Instant.ofEpochMilli(timestampMillis)} ($timestampMillis)")
                appendLine("Thread: $threadName")
                appendLine("Source: $origin")
                appendLine()
                append(trace.toString())
            }
        }
    }
}
