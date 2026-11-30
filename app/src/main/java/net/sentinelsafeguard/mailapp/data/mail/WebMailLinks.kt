package net.sentinelsafeguard.mailapp.data.mail

/**
 * Which URLs a rendered message may hand off to the platform's
 * own handler (1.3.0) — the same scheme rule [HtmlSanitizer]
 * applies when it lets a link keep its href (http, https,
 * mailto), restated as the view layer's gate: a tap or click on
 * a link in the formatted view opens ONLY these, in the user's
 * browser / mail app, never inside the mail view itself, and
 * anything else (a smuggled javascript:, a data: URL, a relative
 * path) goes nowhere at all.
 *
 * Pure, so both platforms' renderers and the suite share the
 * one rule.
 */
object WebMailLinks {

    fun isHandOff(url: String): Boolean {
        val u = url.trim().lowercase()
        return u.startsWith("http://") || u.startsWith("https://") ||
            u.startsWith("mailto:")
    }
}
