package net.sentinelsafeguard.mailapp.data

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * In-app update check (1.3.0 / desktop 1.1.0) against the site's
 * versions feed — the feed the site itself generates from the
 * hosted shelf bytes on every release
 * (https://sentinelsafeguard.net/api/versions.json, schema 1).
 *
 * The feed's contract, read from the site's own source: `apps`
 * is keyed by product slug ("mail" for this app) and carries
 * ANDROID editions only — name, package, versionName,
 * versionCode (NULLABLE: null means the site has no verified
 * code for the row, which this checker treats as "no signal",
 * never as a guess), apkUrl, file, size, sha256, notes, date —
 * plus a top-level productsPage URL, which is the download
 * hand-off: the app never downloads or installs anything itself.
 *
 * Consequences by platform:
 * - Android compares versionCodes — the only honest comparison.
 * - Desktop's edition is not in the feed, so its check honestly
 *   reports NO SIGNAL and offers the products page; it never
 *   pretends the Android version number says anything about the
 *   desktop build.
 *
 * The fetch is plain HTTPS with the platform's default TLS
 * (public data, no credentials, nothing about the user leaves
 * the device beyond the request itself). Parsing and evaluation
 * are pure and unit-tested; the network half is a thin shell.
 */
object UpdateCheck {

    const val FEED_URL = "https://sentinelsafeguard.net/api/versions.json"
    const val PRODUCT_SLUG = "mail"
    const val ANDROID_PACKAGE = "net.sentinelsafeguard.mailapp"

    /** The download hand-off when the feed itself is silent
     *  (the desktop NoSignal case): the products page is where
     *  every edition's current build lives. */
    const val PRODUCTS_PAGE_URL = "https://sentinelsafeguard.net/products"

    data class FeedEntry(
        val versionName: String?,
        val versionCode: Long?,
        val notes: String?,
        val date: String?,
        val productsPage: String?,
    )

    sealed interface Result {
        /** The feed carries a strictly newer build for this
         *  edition. [productsPage] is the hand-off target. */
        data class Available(
            val versionName: String?,
            val notes: String?,
            val productsPage: String?,
        ) : Result

        /** The feed's build is this build (or older). */
        data object Current : Result

        /** The feed has no usable signal for this edition (the
         *  desktop case today, or a null versionCode). */
        data object NoSignal : Result

        /** The check itself failed (network, malformed feed). */
        data class Failed(val reason: String) : Result
    }

    /** The Mail entry out of a feed document, or null when the
     *  document is not the feed / carries no Mail entry. Pure. */
    fun parseFeed(jsonText: String): FeedEntry? {
        val root = runCatching { Json.parseToJsonElement(jsonText).jsonObject }
            .getOrNull() ?: return null
        val apps = root["apps"] as? JsonObject ?: return null
        val entry = apps[PRODUCT_SLUG] as? JsonObject ?: return null
        // On Android the package must match this app — a feed
        // that names another package under our slug is not a
        // signal about us.
        val pkg = entry["package"]?.jsonPrimitive?.content
        if (pkg != null && pkg != ANDROID_PACKAGE) return null
        return FeedEntry(
            versionName = entry["versionName"]?.jsonPrimitive?.content,
            versionCode = entry["versionCode"]?.jsonPrimitive?.longOrNull,
            notes = entry["notes"]?.jsonPrimitive?.content,
            date = entry["date"]?.jsonPrimitive?.content,
            productsPage = root["productsPage"]?.jsonPrimitive?.content,
        )
    }

    /**
     * Feed entry + this build → verdict. Pure.
     *
     * [myVersionCode] is the Android versionCode on Android and
     * null on desktop (whose build numbers live on a different
     * line the feed does not carry) — with either side's code
     * missing there is no honest comparison, so: NoSignal.
     */
    fun evaluate(entry: FeedEntry?, myVersionCode: Long?): Result {
        if (entry == null) return Result.NoSignal
        val feedCode = entry.versionCode ?: return Result.NoSignal
        val mine = myVersionCode ?: return Result.NoSignal
        return if (feedCode > mine) {
            Result.Available(entry.versionName, entry.notes, entry.productsPage)
        } else {
            Result.Current
        }
    }

    /** Fetch + evaluate. Blocking; call off the main thread. */
    fun fetch(myVersionCode: Long?): Result {
        val text = try {
            val conn = (URL(FEED_URL).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
            }
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } catch (e: Exception) {
            return Result.Failed(e.message ?: e.javaClass.simpleName)
        }
        return evaluate(parseFeed(text), myVersionCode)
    }
}
