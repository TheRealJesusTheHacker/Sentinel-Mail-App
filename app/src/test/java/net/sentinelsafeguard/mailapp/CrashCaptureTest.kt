package net.sentinelsafeguard.mailapp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import net.sentinelsafeguard.mailapp.data.CrashCapture
import net.sentinelsafeguard.mailapp.data.CrashDeviceInfo
import net.sentinelsafeguard.mailapp.data.CrashReportStorage
import net.sentinelsafeguard.mailapp.data.MemoryCrashReportStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Crash capture (1.3.0), the Hermes 1.0.6 pattern carried to
 * Mail: a crash is recorded with evidence, the process still
 * dies through the previous handler, coroutine failures land in
 * the same store, and the report carries metadata + trace only.
 */
class CrashCaptureTest {

    private val info = CrashDeviceInfo(
        deviceLabel = "Pixel Test",
        systemLabel = "Android 15 (API 35)",
        appVersionName = "1.3.0",
        appVersionCode = 8L,
    )

    private fun capture(storage: CrashReportStorage = MemoryCrashReportStorage()) =
        CrashCapture(storage, info = { info }, nowMillis = { 1_700_000_000_000L })

    @Test
    fun recordStoresAFormattedReport() {
        val storage = MemoryCrashReportStorage()
        capture(storage).record(
            IllegalStateException("boom"), "main", CrashCapture.ORIGIN_UNCAUGHT,
        )
        val report = storage.read()
        assertNotNull(report)
        assertTrue(report!!.contains("Sentinel Mail crash report"))
        assertTrue(report.contains("Sentinel Mail 1.3.0 (versionCode 8)"))
        assertTrue(report.contains("Pixel Test"))
        assertTrue(report.contains("Android 15 (API 35)"))
        assertTrue(report.contains("Source: uncaught exception"))
        assertTrue(report.contains("IllegalStateException: boom"))
    }

    @Test
    fun reportHeaderIsExactlyTheSevenLabeledLines() {
        // The formatter only ever sees the throwable + device
        // facts; pin the header shape: seven labeled lines,
        // then the trace — no account data can appear because
        // none is ever passed in.
        val text = CrashCapture.formatReport(
            RuntimeException("x"), "t", CrashCapture.ORIGIN_COROUTINE, info, 0L,
        )
        val header = text.lines().takeWhile { it.isNotBlank() }
        assertEquals(
            listOf(
                "Sentinel Mail crash report",
                "App: Sentinel Mail 1.3.0 (versionCode 8)",
                "Device: Pixel Test",
                "System: Android 15 (API 35)",
                "Time: 1970-01-01T00:00:00Z (0)",
                "Thread: t",
                "Source: coroutine exception",
            ),
            header,
        )
    }

    @Test
    fun defaultHandlerRecordsAndChains() {
        val storage = MemoryCrashReportStorage()
        val chained = mutableListOf<String>()
        val previous = Thread.UncaughtExceptionHandler { t, _ -> chained += t.name }
        val original = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(previous)
        try {
            val handler = capture(storage).installDefaultHandler()
            handler.uncaughtException(Thread.currentThread(), RuntimeException("die"))
            assertNotNull(storage.read())
            assertEquals(listOf(Thread.currentThread().name), chained)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(original)
        }
    }

    @Test
    fun coroutineHandlerRecords() = runBlocking {
        val storage = MemoryCrashReportStorage()
        val scope = CoroutineScope(
            Dispatchers.Default + capture(storage).coroutineExceptionHandler(),
        )
        val job = scope.launch { throw IllegalArgumentException("coroutine boom") }
        job.join()
        val report = storage.read()
        assertNotNull(report)
        assertTrue(report!!.contains("coroutine exception"))
        assertTrue(report.contains("IllegalArgumentException: coroutine boom"))
    }

    @Test
    fun shareClearsAndPendingReads() {
        val storage = MemoryCrashReportStorage()
        val cap = capture(storage)
        assertNull(cap.pendingReport())
        cap.record(RuntimeException("x"), "main", CrashCapture.ORIGIN_UNCAUGHT)
        assertNotNull(cap.pendingReport())
        cap.onShared()
        assertNull(cap.pendingReport())
    }

    @Test
    fun brokenStorageNeverThrows() {
        val broken = object : CrashReportStorage {
            override fun write(text: String) = throw RuntimeException("disk full")
            override fun read(): String? = throw RuntimeException("disk gone")
            override fun clear() = throw RuntimeException("disk gone")
        }
        val cap = capture(broken)
        cap.record(RuntimeException("x"), "main", CrashCapture.ORIGIN_UNCAUGHT)
        assertNull(cap.pendingReport())
        cap.onShared()
        cap.clear()
    }
}
