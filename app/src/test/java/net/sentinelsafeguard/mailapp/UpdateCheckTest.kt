package net.sentinelsafeguard.mailapp

import net.sentinelsafeguard.mailapp.data.UpdateCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The versions-feed update check (1.3.0): parsing follows the
 * site's real feed contract (slug "mail", Android editions,
 * nullable versionCode = no signal), and evaluation never
 * guesses — a missing code on either side is NoSignal, not a
 * version-name comparison.
 */
class UpdateCheckTest {

    private val feed = """
        {"schema": 1,
         "productsPage": "https://sentinelsafeguard.net/products",
         "apps": {
           "mail": {"name": "Sentinel Mail App",
                    "package": "net.sentinelsafeguard.mailapp",
                    "versionName": "1.3.0", "versionCode": 8,
                    "apkUrl": "https://sentinelsafeguard.net/static/downloads/Sentinel-Mail-App-1.3.0.apk",
                    "file": "Sentinel-Mail-App-1.3.0.apk",
                    "size": 2706027, "sha256": "abc",
                    "notes": "Premium release.", "date": "2026-11-30"},
           "hermes": {"name": "Hermes", "package": "net.sentinelsafeguard.hermes",
                      "versionName": "1.0.6", "versionCode": 7}
         }}
    """.trimIndent()

    @Test
    fun parsesTheMailEntry() {
        val entry = UpdateCheck.parseFeed(feed)
        assertEquals("1.3.0", entry?.versionName)
        assertEquals(8L, entry?.versionCode)
        assertEquals("https://sentinelsafeguard.net/products", entry?.productsPage)
    }

    @Test
    fun foreignPackageUnderOurSlugIsNotASignal() {
        val hostile = feed.replace(
            "net.sentinelsafeguard.mailapp", "com.example.other",
        )
        assertNull(UpdateCheck.parseFeed(hostile))
    }

    @Test
    fun missingEntryOrGarbageParsesToNull() {
        assertNull(UpdateCheck.parseFeed("""{"schema": 1, "apps": {}}"""))
        assertNull(UpdateCheck.parseFeed("not json"))
        assertNull(UpdateCheck.parseFeed("""{"apps": {"mail": 42}}"""))
    }

    @Test
    fun newerFeedCodeIsAvailable() {
        val entry = UpdateCheck.parseFeed(feed)
        val result = UpdateCheck.evaluate(entry, myVersionCode = 7L)
        assertTrue(result is UpdateCheck.Result.Available)
        assertEquals(
            "1.3.0",
            (result as UpdateCheck.Result.Available).versionName,
        )
    }

    @Test
    fun sameOrOlderFeedCodeIsCurrent() {
        val entry = UpdateCheck.parseFeed(feed)
        assertEquals(
            UpdateCheck.Result.Current,
            UpdateCheck.evaluate(entry, myVersionCode = 8L),
        )
        assertEquals(
            UpdateCheck.Result.Current,
            UpdateCheck.evaluate(entry, myVersionCode = 9L),
        )
    }

    @Test
    fun nullFeedCodeIsNoSignal() {
        val noCode = feed.replace("\"versionCode\": 8", "\"versionCode\": null")
        val entry = UpdateCheck.parseFeed(noCode)
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(entry, myVersionCode = 7L),
        )
    }

    @Test
    fun desktopBuildHasNoSignal() {
        // The feed carries Android editions only; a desktop
        // build (null code) must never be told the Android
        // number means anything about it.
        val entry = UpdateCheck.parseFeed(feed)
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(entry, myVersionCode = null),
        )
        assertEquals(
            UpdateCheck.Result.NoSignal,
            UpdateCheck.evaluate(null, myVersionCode = 7L),
        )
    }
}
